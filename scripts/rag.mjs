import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { readFileSync, readdirSync, mkdirSync, writeFileSync, existsSync } from 'node:fs';
import { resolve, dirname, basename, join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

export const CHUNKER = 'markdown-codepoints-v1:max1200:overlap160:footer-metadata';
export const SECTION_CHUNKER = 'markdown-h2-v2:max1200:overlap160:footer-metadata';
export const PREPROCESSING = 'nfc-lf-raw-no-prefix-v1';
const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const DEFAULT_SOURCE = 'C:/Users/Leo/Desktop/Rag_data/documents';
const hash = text => createHash('sha256').update(text, 'utf8').digest('hex');
export const normalize = text => text.replace(/^\uFEFF/, '').replace(/\r\n?/g, '\n').normalize('NFC').trim();
// Hex literals keep both document text and JSON independent of SQL quoting modes.
const literal = value => value == null ? 'NULL' : `CONVERT(0x${Buffer.from(String(value), 'utf8').toString('hex')} USING utf8mb4)`;
const jsonLiteral = value => literal(JSON.stringify(value));

function chunkBody(content, maxChars = 1200, overlap = 160) {
  if (!Number.isInteger(maxChars) || !Number.isInteger(overlap) || maxChars < 2 || overlap < 0 || overlap >= maxChars) {
    throw new Error('Require maxChars >= 2 and 0 <= overlap < maxChars');
  }
  // Keep the original footer in rag_document, but do not embed repeated provenance text.
  const footer = content.search(/\n\n文件 ID[：:]/u);
  const body = Array.from(footer < 0 ? content : content.slice(0, footer));
  const chunks = [];
  let start = 0;
  while (start < body.length) {
    while (start < body.length && /\s/u.test(body[start])) start++;
    if (start === body.length) break;
    let end = Math.min(start + maxChars, body.length);
    if (end < body.length) {
      const lower = start + Math.floor(maxChars * 0.6);
      const breaks = [];
      for (let i = lower; i < end; i++) {
        if (body[i] === '\n' && body[i - 1] === '\n') breaks.push(i + 1);
      }
      if (!breaks.length) {
        for (let i = lower; i < end; i++) if (/[。！？.!?\n]/u.test(body[i])) breaks.push(i + 1);
      }
      if (breaks.length) end = breaks.at(-1);
    }
    let trimmedEnd = end;
    while (trimmedEnd > start && /\s/u.test(body[trimmedEnd - 1])) trimmedEnd--;
    const text = body.slice(start, trimmedEnd).join('');
    const heading = [...body.slice(0, start).join('').matchAll(/^#{1,6}\s+(.+)$/gm)].at(-1)?.[1];
    const ownHeading = text.match(/^#{1,6}\s+(.+)$/m)?.[1];
    chunks.push({ content: text, char_start: start, char_end: trimmedEnd,
      section_title: (ownHeading || heading || '').slice(0, 500) || null, content_sha256: hash(text) });
    if (end === body.length) break;
    start = Math.max(start + 1, end - overlap);
  }
  return chunks;
}

export function chunkMarkdown(content, maxChars = 1200, overlap = 160) {
  // Preserve full source text in the document; management notes are not retrieval content.
  const footer = content.search(/\n(?:---\s*\n+)?##\s+資料來源與使用說明\s*$/mu);
  const body = footer < 0 ? content : content.slice(0, footer).trimEnd();
  const headings = [...body.matchAll(/^##\s+(.+)$/gm)];
  if (!headings.length) return chunkBody(body, maxChars, overlap);
  const boundaries = headings.map(h => h.index);
  const preamble = body.slice(0, boundaries[0]);
  // A standalone document title is retained in rag_document and its title column.
  if (preamble.replace(/^#\s+.+$/m, '').trim()) boundaries.unshift(0);
  return boundaries.flatMap((start, i) => {
    const end = boundaries[i + 1] ?? body.length;
    const section = body.slice(start, end).replace(/\n+---\s*$/, '').trimEnd();
    const offset = Array.from(body.slice(0, start)).length;
    return chunkBody(section, maxChars, overlap).map(chunk => ({ ...chunk,
      char_start: chunk.char_start + offset, char_end: chunk.char_end + offset }));
  });
}

export function loadDocuments(source) {
  const corpusPath = join(dirname(source), 'corpus.jsonl');
  const corpus = new Map();
  if (existsSync(corpusPath)) {
    for (const line of readFileSync(corpusPath, 'utf8').split(/\r?\n/).filter(line => line.trim())) {
      const entry = JSON.parse(line);
      if (corpus.has(entry.id)) throw new Error(`Duplicate corpus ID: ${entry.id}`);
      corpus.set(entry.id, entry);
    }
  }
  const files = readdirSync(source, { withFileTypes: true }).filter(f => f.isFile() && /\.md$/i.test(f.name) && !/^readme\.md$/i.test(f.name));
  const documents = files.sort((a, b) => a.name.localeCompare(b.name)).map(file => {
    const sourceKey = basename(file.name, '.md');
    const fullPath = resolve(source, file.name);
    const content = normalize(readFileSync(fullPath, 'utf8'));
    if (!content || sourceKey.length > 191) throw new Error(`Invalid document: ${file.name}`);
    const title = content.match(/^#\s+(.+)$/m)?.[1] || sourceKey;
    if (Array.from(title).length > 500) throw new Error(`Title too long: ${sourceKey}`);
    const metadata = { filename: file.name, document_path: `documents/${file.name}` };
    const entry = corpus.get(sourceKey);
    for (const key of ['id', 'title', 'language', 'document_path', 'topic', 'source_urls', 'source_checked_at', 'content_type', 'scope']) {
      if (entry?.[key] != null) metadata[key] = entry[key];
    }
    for (const [label, key] of [['核對日期', 'source_checked_at'], ['性質', 'content_type']]) {
      const value = content.match(new RegExp(`^${label}[：:]\\s*(.+)$`, 'm'))?.[1];
      if (value && metadata[key] == null) metadata[key] = value;
    }
    if (!metadata.source_urls) metadata.source_urls = [...content.matchAll(/^參考來源[：:]\s*(https?:\/\/\S+)/gm)].map(m => m[1]);
    const chunks = chunkMarkdown(content);
    const related = [...corpus.values()].filter(e => e.document_path?.replace(/\\/g, '/') === metadata.document_path);
    const sourceKeys = ['id', 'title', 'language', 'document_path', 'topic', 'source_urls', 'source_checked_at',
      'content_type', 'scope', 'source_file', 'source_pages', 'source_type', 'source_note', 'prepared_at'];
    const provenance = e => Object.fromEntries(sourceKeys.filter(key => e[key] != null).map(key => [key, e[key]]));
    if (related.length > 1) metadata.corpus_sections = related.map(provenance);
    for (const chunk of chunks) {
      const matches = related.filter(e => typeof e.text === 'string' && chunk.content.includes(normalize(e.text)));
      if (related.length > 1 && matches.length === 1) chunk.metadata = provenance(matches[0]);
    }
    if (!chunks.length) throw new Error(`No searchable content: ${sourceKey}`);
    return { source_key: sourceKey, title, content, content_sha256: hash(content),
      source_uri: pathToFileURL(fullPath).href, language: entry?.language || 'zh-TW', metadata, chunks,
      chunker_version: /^##\s+/m.test(content) ? SECTION_CHUNKER : CHUNKER };
  });
  if (!documents.length) throw new Error(`No Markdown documents in ${source}`);
  return documents;
}

function mysql(sql, options) {
  const output = execFileSync('docker', ['exec', '-i', options.container, 'sh', '-c',
    'export MYSQL_PWD="$MYSQL_PASSWORD"; exec mysql --default-character-set=utf8mb4 --batch --raw --skip-column-names --binary-mode=1 -u"$MYSQL_USER" "$MYSQL_DATABASE"'],
  { input: `SET NAMES utf8mb4; SET time_zone='+00:00';\n${sql}\n`, encoding: 'utf8', maxBuffer: 64 * 1024 * 1024, windowsHide: true });
  return output.trim().split('\n').filter(Boolean).map(line => JSON.parse(line));
}

async function api(options, endpoint, body) {
  const response = await fetch(`${options.ollama}/${endpoint}`, {
    method: body === undefined ? 'GET' : 'POST', headers: { 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body), signal: AbortSignal.timeout(300000),
  });
  if (!response.ok) throw new Error(`Ollama ${endpoint}: HTTP ${response.status}: ${(await response.text()).slice(0, 300)}`);
  return response.json();
}

async function modelInfo(options) {
  const tags = await api(options, 'api/tags');
  const model = tags.models.find(m => m.name === options.model || m.name === `${options.model}:latest`);
  if (!model) throw new Error(`Model missing; run: ollama pull ${options.model}`);
  const info = await api(options, 'api/show', { model: model.name });
  if (!info.capabilities?.includes('embedding')) throw new Error(`${model.name} is not an embedding model`);
  const arch = info.model_info['general.architecture'];
  const dimensions = info.model_info[`${arch}.embedding_length`];
  if (!Number.isInteger(dimensions) || dimensions < 1 || dimensions > 65536) throw new Error('Invalid model embedding dimensions');
  return { name: model.name, digest: model.digest, dimensions };
}

function validateVector(vector, dimensions) {
  if (!Array.isArray(vector) || vector.length !== dimensions || !vector.every(Number.isFinite) || !vector.some(v => v !== 0)) {
    throw new Error('Invalid, empty, non-finite, or dimension-mismatched vector');
  }
}

async function embed(text, model, options) {
  const response = await api(options, 'api/embed', { model: model.name, input: normalize(text), truncate: false, keep_alive: '5m' });
  if (response.embeddings?.length !== 1) throw new Error('Expected exactly one embedding');
  validateVector(response.embeddings[0], model.dimensions);
  return { vector: response.embeddings[0], token_count: Number.isInteger(response.prompt_eval_count) && response.prompt_eval_count > 0 ? response.prompt_eval_count : null };
}

function spaceFilter(model, alias = 'e') {
  return `${alias}.provider='ollama' AND ${alias}.model_digest=${literal(model.digest)} AND ${alias}.preprocessing_version=${literal(PREPROCESSING)} AND ${alias}.dimensions=${model.dimensions}`;
}

function matchingDocument(doc, model) {
  return `d.knowledge_base_id=@kb AND d.source_key=${literal(doc.source_key)} AND d.status='READY'
    AND d.content_sha256=${literal(doc.content_sha256)} AND d.chunker_version=${literal(doc.chunker_version)}
    AND (SELECT COUNT(*) FROM rag_chunk c WHERE c.document_id=d.id)=${doc.chunks.length}
    AND (SELECT COUNT(DISTINCT c.id) FROM rag_chunk c JOIN rag_embedding e ON e.chunk_id=c.id
      WHERE c.document_id=d.id AND ${spaceFilter(model)})=${doc.chunks.length}`;
}

async function ingest(options) {
  const documents = loadDocuments(options.source);
  console.log(`Prepared ${documents.length} documents / ${documents.reduce((n, d) => n + d.chunks.length, 0)} chunks`);
  if (!options.write) {
    console.log(JSON.stringify({ preview: true, knowledge_base: options.kb,
      chunker_versions: [...new Set(documents.map(d => d.chunker_version))],
      documents: documents.map(d => ({ source_key: d.source_key, title: d.title, chunks: d.chunks.length,
        chunker_version: d.chunker_version,
        content_codepoints: Array.from(d.content).length, chunk_codepoints: d.chunks.map(c => c.char_end - c.char_start) })) }, null, 2));
    return;
  }
  const model = await modelInfo(options);
  const existing = mysql(`SET @kb=(SELECT id FROM rag_knowledge_base WHERE code=${literal(options.kb)});
    ${documents.map(d => `SELECT JSON_OBJECT('source_key',${literal(d.source_key)},'ready',EXISTS(SELECT 1 FROM rag_document d WHERE ${matchingDocument(d, model)}));`).join('\n')}`, options);
  const pending = documents.filter(d => !existing.find(e => e.source_key === d.source_key)?.ready);
  for (const [index, doc] of pending.entries()) {
    for (const chunk of doc.chunks) Object.assign(chunk, await embed(chunk.content, model, options));
    console.log(`Embedded ${index + 1}/${pending.length}: ${doc.source_key}`);
  }
  if ((await modelInfo(options)).digest !== model.digest) throw new Error('Model changed while embedding; no database writes performed');
  const sql = ['START TRANSACTION;',
    `INSERT INTO rag_knowledge_base(code,name,description,access_scope) VALUES (${literal(options.kb)},${literal('ETH2.0 / Ethereum 教學資料')},${literal('本機 Markdown 教學摘要；保留來源資訊，評測題不加入索引。')},'PRIVATE') ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(id);`,
    `SET @kb=(SELECT id FROM rag_knowledge_base WHERE code=${literal(options.kb)} FOR UPDATE);`];
  for (const doc of pending) {
    sql.push(`SET @needed=NOT EXISTS(SELECT 1 FROM rag_document d WHERE ${matchingDocument(doc, model)});`,
      `SET @version=(SELECT COALESCE(MAX(version),0)+1 FROM rag_document WHERE knowledge_base_id=@kb AND source_key=${literal(doc.source_key)});`,
      `INSERT INTO rag_document(knowledge_base_id,source_key,version,title,source_type,source_uri,mime_type,language,content,content_sha256,status,chunker_version,metadata)
        SELECT @kb,${literal(doc.source_key)},@version,${literal(doc.title)},'FILE',${literal(doc.source_uri)},'text/markdown',${literal(doc.language)},${literal(doc.content)},${literal(doc.content_sha256)},'PROCESSING',${literal(doc.chunker_version)},${jsonLiteral(doc.metadata)} WHERE @needed;`,
      'SET @doc=IF(@needed,LAST_INSERT_ID(),NULL);');
    doc.chunks.forEach((chunk, i) => sql.push(
      `INSERT INTO rag_chunk(document_id,chunk_index,content,content_sha256,token_count,section_title,char_start,char_end,metadata)
        SELECT @doc,${i},${literal(chunk.content)},${literal(chunk.content_sha256)},${chunk.token_count ?? 'NULL'},${literal(chunk.section_title)},${chunk.char_start},${chunk.char_end},${jsonLiteral({ filename: doc.metadata.filename, ...chunk.metadata })} WHERE @needed;`,
      `SET @chunk=IF(@needed,LAST_INSERT_ID(),NULL);`,
      `INSERT INTO rag_embedding(chunk_id,provider,model_name,model_digest,preprocessing_version,dimensions,embedding)
        SELECT @chunk,'ollama',${literal(model.name)},${literal(model.digest)},${literal(PREPROCESSING)},${model.dimensions},${jsonLiteral(chunk.vector)} WHERE @needed;`));
    sql.push(`UPDATE rag_document SET status='ARCHIVED' WHERE @needed AND knowledge_base_id=@kb AND source_key=${literal(doc.source_key)} AND status='READY' AND id<>@doc;`,
      "UPDATE rag_document SET status='READY',indexed_at=CURRENT_TIMESTAMP(6),last_error=NULL WHERE id=@doc;",
      `SELECT JSON_OBJECT('source_key',${literal(doc.source_key)},'inserted',@needed,'version',@version);`);
  }
  sql.push('COMMIT;');
  const writes = mysql(sql.join('\n'), options);
  const verification = verify(documents, model, options);
  const report = { completed_at: new Date().toISOString(), source: options.source, knowledge_base: options.kb,
    model, preprocessing_version: PREPROCESSING, chunker_versions: [...new Set(documents.map(d => d.chunker_version))],
    inserted: writes.filter(w => w.inserted).length, skipped: documents.length - writes.filter(w => w.inserted).length, verification };
  saveReport('rag-import-report.json', report);
  console.log(JSON.stringify(report, null, 2));
}

function loadVectors(model, options) {
  return mysql(`SELECT JSON_OBJECT('source_key',d.source_key,'document_id',CAST(d.id AS CHAR),'title',d.title,
    'version',d.version,'source_uri',d.source_uri,'metadata',d.metadata,'document_content',d.content,
    'document_hash',d.content_sha256,'chunk_index',c.chunk_index,'chunk_id',CAST(c.id AS CHAR),
    'content',c.content,'chunk_hash',c.content_sha256,'char_start',c.char_start,'char_end',c.char_end,
    'token_count',c.token_count,'embedding',e.embedding,'chunk_metadata',c.metadata)
    FROM rag_knowledge_base k JOIN rag_document d ON d.knowledge_base_id=k.id
    JOIN rag_chunk c ON c.document_id=d.id JOIN rag_embedding e ON e.chunk_id=c.id
    WHERE k.code=${literal(options.kb)} AND k.enabled=1 AND d.status='READY' AND ${spaceFilter(model)}
    ORDER BY d.source_key,c.chunk_index;`, options);
}

function verify(documents, model, options) {
  const rows = loadVectors(model, options);
  for (const doc of documents) {
    const found = rows.filter(r => r.source_key === doc.source_key);
    if (found.length !== doc.chunks.length) throw new Error(`Verification: incomplete chunks for ${doc.source_key}`);
    for (const row of found) {
      const expected = doc.chunks[row.chunk_index];
      validateVector(row.embedding, model.dimensions);
      if (!expected || row.document_hash !== doc.content_sha256 || hash(row.document_content) !== row.document_hash
        || row.chunk_hash !== expected.content_sha256 || hash(row.content) !== row.chunk_hash
        || row.char_start !== expected.char_start || row.char_end !== expected.char_end
        || Array.from(row.document_content).slice(row.char_start, row.char_end).join('') !== row.content) {
        throw new Error(`Verification: content/hash/offset mismatch for ${doc.source_key}`);
      }
      for (const [key, value] of Object.entries(expected.metadata || {})) {
        if (JSON.stringify(row.chunk_metadata?.[key]) !== JSON.stringify(value)) {
          throw new Error(`Verification: chunk provenance mismatch for ${doc.source_key}/${row.chunk_index}/${key}`);
        }
      }
    }
  }
  return { documents: documents.length, chunks: documents.reduce((n, d) => n + d.chunks.length, 0),
    embeddings: rows.filter(r => documents.some(d => d.source_key === r.source_key)).length,
    integrity: 'passed: hashes, Unicode offsets, dimensions, finite nonzero vectors, READY status, chunk provenance' };
}

export function cosine(a, b) {
  if (a.length !== b.length) throw new Error('Cannot compare different dimensions');
  let dot = 0, aa = 0, bb = 0;
  for (let i = 0; i < a.length; i++) { dot += a[i] * b[i]; aa += a[i] ** 2; bb += b[i] ** 2; }
  if (!aa || !bb) throw new Error('Cannot compare zero vectors');
  return dot / Math.sqrt(aa * bb);
}

async function rank(query, model, rows, options) {
  const { vector } = await embed(query, model, options);
  return rows.map(row => ({ source_key: row.source_key, title: row.title, chunk_id: row.chunk_id,
    content: row.content, source_uri: row.source_uri, source_urls: row.metadata?.source_urls || [],
    score: cosine(vector, row.embedding) })).sort((a, b) => b.score - a.score).slice(0, options.topK);
}

async function search(options) {
  if (!options.query) throw new Error('search requires --query');
  const model = await modelInfo(options);
  const rows = loadVectors(model, options);
  if (!rows.length) throw new Error('No READY vectors in the selected model space');
  const results = await rank(options.query, model, rows, options);
  if ((await modelInfo(options)).digest !== model.digest) throw new Error('Model changed while querying');
  console.log(JSON.stringify({ query: options.query, model, results }, null, 2));
}

async function evaluate(options) {
  const path = options.evaluation || join(dirname(options.source), 'evaluation.jsonl');
  const cases = readFileSync(path, 'utf8').split(/\r?\n/).filter(line => line.trim()).map(line => JSON.parse(line));
  const model = await modelInfo(options);
  const rows = loadVectors(model, options);
  if (!rows.length) throw new Error('No READY vectors to evaluate');
  const results = [];
  for (const test of cases.filter(t => t.answerable)) {
    const matches = await rank(test.question, model, rows, options);
    const ids = new Set(matches.map(m => m.source_key));
    const expected = test.relevant_document_ids;
    if (!expected?.length) throw new Error(`Missing expected references: ${test.id}`);
    results.push({ id: test.id, question: test.question, expected, retrieved: matches.map(m => m.source_key),
      recall: expected.filter(id => ids.has(id)).length / expected.length });
    console.log(`Evaluated ${results.length}: ${test.id}`);
  }
  if (!results.length) throw new Error('No answerable evaluation cases');
  if ((await modelInfo(options)).digest !== model.digest) throw new Error('Model changed while evaluating');
  const report = { evaluated_at: new Date().toISOString(), model, knowledge_base: options.kb, top_k: options.topK,
    answerable_questions: results.length, excluded_unanswerable: cases.filter(t => !t.answerable).length,
    mean_recall: results.reduce((n, r) => n + r.recall, 0) / results.length,
    complete_reference_coverage: results.filter(r => r.recall === 1).length,
    note: 'Retrieval only; no answer generation or insufficient-evidence rejection was evaluated.', results };
  saveReport('rag-evaluation-report.json', report);
  console.log(JSON.stringify(report, null, 2));
}

function saveReport(filename, report) {
  const directory = join(ROOT, '.local');
  mkdirSync(directory, { recursive: true });
  writeFileSync(join(directory, filename), `${JSON.stringify(report, null, 2)}\n`, 'utf8');
}

async function main() {
  const [command, ...args] = process.argv.slice(2);
  const options = { source: DEFAULT_SOURCE, kb: 'eth2-teaching', model: 'bge-m3:latest', ollama: 'http://localhost:11434', container: 'mysql', topK: 5, write: false };
  const names = { '--source': 'source', '--kb': 'kb', '--model': 'model', '--ollama': 'ollama', '--container': 'container', '--query': 'query', '--top-k': 'topK', '--evaluation': 'evaluation' };
  for (let i = 0; i < args.length; i++) {
    if (args[i] === '--write') { options.write = true; continue; }
    const key = names[args[i]];
    if (!key || args[i + 1] == null) throw new Error(`Invalid option: ${args[i]}`);
    options[key] = args[++i];
  }
  options.source = resolve(options.source);
  options.topK = Number(options.topK);
  if (!Number.isInteger(options.topK) || options.topK < 1) throw new Error('--top-k must be a positive integer');
  if (!options.kb || options.kb.length > 64) throw new Error('--kb must contain 1..64 characters');
  const url = new URL(options.ollama);
  if (!['localhost', '127.0.0.1', '[::1]'].includes(url.hostname) || !['http:', 'https:'].includes(url.protocol) || url.username || url.password) {
    throw new Error('This local import tool requires a loopback Ollama URL without credentials');
  }
  options.ollama = options.ollama.replace(/\/$/, '');
  if (command === 'ingest') await ingest(options);
  else if (command === 'search') await search(options);
  else if (command === 'evaluate') await evaluate(options);
  else throw new Error('Usage: node scripts/rag.mjs ingest [--source PATH] [--write] | search --query TEXT | evaluate [--top-k 5]');
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main().catch(error => { console.error(error.message); process.exitCode = 1; });
}
