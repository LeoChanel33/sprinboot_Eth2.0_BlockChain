import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, mkdirSync, writeFileSync, rmSync } from 'node:fs';
import { join } from 'node:path';
import { tmpdir } from 'node:os';
import { chunkMarkdown, normalize, cosine, loadDocuments, CHUNKER, SECTION_CHUNKER } from './rag.mjs';

test('short Chinese document keeps heading and body; provenance footer stays outside chunks', () => {
  const content = normalize('\uFEFF# 節點\r\n\r\n節點會驗證交易。\r\n\r\n文件 ID：eth2-022\r\n參考來源：https://ethereum.org/\r\n');
  const chunks = chunkMarkdown(content);
  assert.equal(chunks.length, 1);
  assert.equal(chunks[0].content, '# 節點\n\n節點會驗證交易。');
  assert.equal(chunks[0].section_title, '節點');
  assert.equal(Array.from(content).slice(chunks[0].char_start, chunks[0].char_end).join(''), chunks[0].content);
  assert.ok(content.includes('參考來源'));
});

test('long documents preserve Unicode code point offsets, overlap, and all non-whitespace content', () => {
  const content = normalize('# 驗證 😀\n\n' + '第一段😀驗證交易。'.repeat(25) + '\n\n費用\n\n' + '第二段計算費用。'.repeat(25));
  const chunks = chunkMarkdown(content, 80, 12);
  const chars = Array.from(content);
  const coverage = new Set();
  assert.ok(chunks.length > 2);
  chunks.forEach((chunk, i) => {
    assert.equal(chars.slice(chunk.char_start, chunk.char_end).join(''), chunk.content);
    assert.ok(chunk.char_end - chunk.char_start <= 80);
    for (let j = chunk.char_start; j < chunk.char_end; j++) coverage.add(j);
    if (i) assert.ok(chunk.char_start > chunks[i - 1].char_start);
  });
  chars.forEach((char, i) => { if (!/\s/u.test(char)) assert.ok(coverage.has(i), `Missing code point ${i}`); });
  assert.equal(chunks.at(-1).char_end, chars.length);
});

test('H2 topics stay separate with exact Unicode offsets and exclude source notes', () => {
  const content = normalize('# 開發者 😀\n\n## AI 專長\n\nLeo 研究 RAG。\n\n## CAD 專長\n\nLeo 使用 Creo。\n\n---\n\n## 資料來源與使用說明\n\n履歷第 2 頁。');
  const chunks = chunkMarkdown(content);
  assert.deepEqual(chunks.map(c => c.section_title), ['AI 專長', 'CAD 專長']);
  assert.equal(chunks[0].content, '## AI 專長\n\nLeo 研究 RAG。');
  assert.equal(chunks[1].content, '## CAD 專長\n\nLeo 使用 Creo。');
  for (const chunk of chunks) {
    assert.equal(Array.from(content).slice(chunk.char_start, chunk.char_end).join(''), chunk.content);
    assert.ok(!chunk.content.includes('資料來源與使用說明'));
  }
});

test('H2 chunking retains meaningful preamble and splits long topics within bounds', () => {
  const content = '# 專案\n\n介紹內容。\n\n## 主題 😀\n\n' + '研究😀。'.repeat(60) + '\n\n## 下一題\n\n結尾。';
  const chunks = chunkMarkdown(content, 80, 12);
  const covered = new Set();
  for (const c of chunks) {
    assert.equal(Array.from(content).slice(c.char_start, c.char_end).join(''), c.content);
    assert.ok(c.char_end - c.char_start <= 80);
    for (let i = c.char_start; i < c.char_end; i++) covered.add(i);
  }
  Array.from(content).forEach((c, i) => { if (!/\s/u.test(c)) assert.ok(covered.has(i)); });
  assert.equal(chunks.at(-1).section_title, '下一題');
});

test('loader associates multiple corpus IDs with one Markdown without indexing JSONL twice', () => {
  const root = mkdtempSync(join(tmpdir(), 'rag-profile-test-'));
  try {
    const source = join(root, 'documents');
    mkdirSync(source);
    writeFileSync(join(source, 'developer-profile.md'), '# Leo\n\n## AI\n\nLeo 研究 RAG。\n\n## CAD\n\nLeo 使用 Creo。\n\n## 資料來源與使用說明\n\n說明。');
    writeFileSync(join(source, 'eth2-001.md'), '# 以太坊\n\n介紹。');
    writeFileSync(join(source, 'README.md'), 'do not index');
    writeFileSync(join(root, 'evaluation.jsonl'), 'do not index');
    const entries = [
      { id: 'developer-001', text: 'Leo 研究 RAG。', source_pages: [2], source_file: 'resume.pdf', document_path: 'documents/developer-profile.md' },
      { id: 'developer-002', text: 'Leo 使用 Creo。', source_pages: [7], source_file: 'resume.pdf', document_path: 'documents/developer-profile.md' },
    ];
    writeFileSync(join(root, 'corpus.jsonl'), entries.map(e => JSON.stringify(e)).join('\n'));
    const documents = loadDocuments(source);
    assert.equal(documents.length, 2);
    const profile = documents.find(d => d.source_key === 'developer-profile');
    assert.equal(profile.chunker_version, SECTION_CHUNKER);
    assert.equal(documents.find(d => d.source_key === 'eth2-001').chunker_version, CHUNKER);
    assert.deepEqual(profile.chunks.map(c => c.metadata.id), ['developer-001', 'developer-002']);
    assert.deepEqual(profile.chunks[1].metadata.source_pages, [7]);
    assert.equal(profile.metadata.corpus_sections.length, 2);
    assert.ok(profile.metadata.corpus_sections.every(e => !('text' in e)));
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
});

test('normalization is stable and splitter rejects invalid bounds', () => {
  assert.equal(normalize('e\u0301\r\n'), 'é');
  assert.equal(normalize(normalize(' a\r\nb ')), 'a\nb');
  assert.throws(() => chunkMarkdown('text', 80, 80));
  assert.deepEqual(chunkMarkdown(''), []);
});

test('cosine measures vector direction and rejects incompatible or zero vectors', () => {
  assert.equal(cosine([1, 0], [3, 0]), 1);
  assert.equal(cosine([1, 0], [0, 1]), 0);
  assert.equal(cosine([1, 0], [-1, 0]), -1);
  assert.throws(() => cosine([1], [1, 2]));
  assert.throws(() => cosine([0, 0], [1, 2]));
});
