// Local stand-in from Ollama's /api/chat contract. Fixtures do not perform LLM reasoning.
const http = require('http');
const fs = require('fs');
const path = require('path');
const cases = JSON.parse(fs.readFileSync(path.join(__dirname, 'cases.json'), 'utf8'));
const rag = JSON.parse(fs.readFileSync(path.join(__dirname, 'rag-cases.json'), 'utf8'));

http.createServer(async (req, res) => {
  if (req.method === 'GET' && req.url === '/api/tags') {
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({ models: [{ name: rag.model, digest: rag.digest }] }));
    return;
  }
  if (req.method !== 'POST' || !['/api/chat', '/api/embed'].includes(req.url)) {
    res.writeHead(501).end('Endpoint not modeled');
    return;
  }
  try {
    let request = req.body;
    if (!request) {
      const chunks = [];
      for await (const chunk of req) chunks.push(chunk);
      request = JSON.parse(Buffer.concat(chunks).toString('utf8'));
    }
    if (typeof request === 'string') request = JSON.parse(request);
    if (req.url === '/api/embed') {
      const fixture = rag.queries[request.input];
      if (!fixture || request.model !== rag.model || request.truncate !== false) {
        res.writeHead(501).end('Embedding fixture or request contract not modeled');
        return;
      }
      if (fixture.delayMs) await new Promise(resolve => setTimeout(resolve, fixture.delayMs));
      res.writeHead(fixture.httpStatus || 200, { 'Content-Type': 'application/json' });
      res.end(JSON.stringify(fixture.error ? { error: fixture.error } : { model: rag.model, embeddings: [fixture.vector], prompt_eval_count: 12 }));
      return;
    }
    const lastContent = request.messages[request.messages.length - 1].content;
    if (request.format?.properties?.answerable || request.format?.properties?.searchQuery || request.format?.properties?.people) {
      const input = JSON.parse(lastContent);
      const tracking = !!request.format?.properties?.people;
      const resolving = !!request.format?.properties?.referents;
      const rewriting = !resolving && !!request.format?.properties?.searchQuery;
      let fixture = tracking ? rag.focusUpdates?.[input.question] || {result:{action:'keep',people:[]}}
        : (resolving ? rag.resolutions : rewriting ? rag.rewrites : rag.answers)[resolving ? input.originalQuestion || input.question : input.question];
      if (resolving) {
        if (fixture?.requiresTopic && fixture.requiresTopic !== input.focus?.question) {
          res.writeHead(501).end('Required server conversation topic is missing'); return;
        }
        const explicit = fixture?.focusCases?.find(c => input.question.includes(c.when));
        if (explicit) fixture = {result:explicit.result};
        let focused = false;
        for (const turn of [...(input.history || [])].reverse()) {
          if (turn.role !== 'user') continue;
          const candidate = fixture?.focusCases?.find(c => turn.content.includes(c.when));
          if (candidate) { fixture = {result:candidate.result}; focused = true; break; }
        }
        if (!fixture && rag.queries[input.question]) fixture = {result:{searchQuery:input.question,referents:[]}};
      }
      if (!fixture || (!tracking && !rewriting && !resolving && (!Array.isArray(input.sources) || !input.sources.length)) || request.stream !== false) {
        res.writeHead(501).end('RAG answer fixture or request contract not modeled');
        return;
      }
      if (fixture.delayMs) await new Promise(resolve => setTimeout(resolve, fixture.delayMs));
      res.writeHead(fixture.httpStatus || 200, { 'Content-Type': 'application/json' });
      const generated = !rewriting && !resolving && input.interpretedQuestion && fixture.byInterpretation?.[input.interpretedQuestion]
        ? fixture.byInterpretation[input.interpretedQuestion]
        : !rewriting && input.interpretedQuestion && fixture.afterRewrite ? fixture.afterRewrite : fixture.result;
      res.end(fixture.raw || JSON.stringify({ model: request.model,
        message: { role: 'assistant', content: JSON.stringify(generated) }, done: true, done_reason: 'stop' }));
      return;
    }
    const input = request.stream === true ? { message: lastContent } : JSON.parse(lastContent);
    const fixture = cases[input.message];
    if (request.stream === true && typeof fixture?.chat === 'string') {
      res.writeHead(200, { 'Content-Type': 'application/x-ndjson' });
      res.end(JSON.stringify({ message: { role: 'assistant', content: fixture.chat }, done: true }) + '\n');
      return;
    }
    if (!fixture || request.stream !== false || request.format?.type !== 'object') {
      res.writeHead(501).end('Fixture or structured-output contract not modeled');
      return;
    }
    if (fixture.delayMs) await new Promise(resolve => setTimeout(resolve, fixture.delayMs));
    res.writeHead(fixture.httpStatus || 200, { 'Content-Type': 'application/json' });
    res.end(fixture.raw || (fixture.error ? JSON.stringify({ error: fixture.error }) : JSON.stringify({
      model: request.model,
      message: { role: 'assistant', content: JSON.stringify(fixture.classification || {}) },
      done: true,
      done_reason: 'stop'
    })));
  } catch (_) {
    res.writeHead(400).end('Malformed test request');
  }
}).listen(process.env.PORT || 4011);
