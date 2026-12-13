// Kiểm tài liệu AI: schema, ví dụ, mã đoạn, biến prompt.
// Chạy từ gốc repo: node docs/ai/check-ai-docs.mjs
// Cần ajv 8. Chưa có thì cài vào thư mục này (đã nằm trong .gitignore):
//   npm install --no-save --prefix docs/ai ajv@8
import { createRequire } from 'node:module';
import { readFileSync, readdirSync, existsSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = dirname(fileURLToPath(import.meta.url));
const require = createRequire(join(root, 'check-ai-docs.mjs'));
let Ajv;
try {
  Ajv = require('ajv');
} catch {
  console.error('Không tìm thấy ajv. Chạy: npm install --no-save --prefix docs/ai ajv@8');
  process.exit(2);
}

const errors = [];
const fail = (msg) => errors.push(msg);
const readJson = (p) => JSON.parse(readFileSync(join(root, p), 'utf8'));
const readText = (p) => readFileSync(join(root, p), 'utf8');

// 1. Schema hợp lệ
const ajv = new Ajv({ allErrors: true, allowUnionTypes: true, strict: true });
const schemaFiles = readdirSync(join(root, 'schemas')).filter((f) => f.endsWith('.schema.json'));
const validators = {};
for (const f of schemaFiles) {
  try {
    validators[f] = ajv.compile(readJson(`schemas/${f}`));
  } catch (e) {
    fail(`schemas/${f}: schema không hợp lệ: ${e.message}`);
  }
}
function validate(schemaFile, data, label) {
  const v = validators[schemaFile];
  if (!v) return fail(`${label}: thiếu schema ${schemaFile}`);
  if (!v(data)) {
    for (const e of v.errors) fail(`${label}: ${e.instancePath || '/'} ${e.message}`);
  }
}

// 2. Biến trong prompt phải có trong bảng biến của README
const readme = readText('README.md');
const documented = new Set([...readme.matchAll(/`\{\{(\w+)\}\}`/g)].map((m) => m[1]));
const promptFiles = readdirSync(join(root, 'prompts')).filter((f) => f.endsWith('.txt'));
for (const f of promptFiles) {
  for (const m of readText(`prompts/${f}`).matchAll(/\{\{(\w+)\}\}/g)) {
    if (!documented.has(m[1])) fail(`prompts/${f}: biến {{${m[1]}}} chưa có trong bảng biến của README`);
  }
}
// File prompt nhắc trong README phải tồn tại
for (const m of readme.matchAll(/`([\w.-]+\.(?:txt|schema\.json))`/g)) {
  const dir = m[1].endsWith('.txt') ? 'prompts' : 'schemas';
  if (!existsSync(join(root, dir, m[1]))) fail(`README nhắc ${dir}/${m[1]} nhưng file không có`);
}

// 3. Từng cuộc họp mẫu
const norm = (s) => s.normalize('NFC').toLowerCase().replace(/\s+/g, ' ').replace(/^[\s.,!?;:]+|[\s.,!?;:]+$/g, '');
const exampleDirs = readdirSync(join(root, 'examples'), { withFileTypes: true }).filter((d) => d.isDirectory());
for (const d of exampleDirs) {
  const base = `examples/${d.name}`;
  const segs = new Map();
  for (const line of readText(`${base}/transcript.txt`).trim().split(/\r?\n/)) {
    const m = line.match(/^\[(S\d{3,})\] \[(\d+:)?\d{2}:\d{2}\] ([^:]+): (.+)$/);
    if (!m) { fail(`${base}/transcript.txt: dòng sai định dạng: ${line.slice(0, 40)}`); continue; }
    segs.set(m[1], { speaker: m[3], text: m[4] });
  }
  const ctx = readJson(`${base}/context.json`);
  const people = new Set(ctx.participants.map((p) => p.code));
  const ctxCodes = new Set(ctx.segments.map((s) => s.code));
  for (const c of segs.keys()) if (!ctxCodes.has(c)) fail(`${base}: ${c} có trong transcript.txt nhưng thiếu trong context.json`);
  for (const c of ctxCodes) if (!segs.has(c)) fail(`${base}: ${c} có trong context.json nhưng thiếu trong transcript.txt`);
  const checkSeg = (codes, label) => { for (const c of codes || []) if (!segs.has(c)) fail(`${label}: mã đoạn ${c} không có trong phiên âm`); };
  const checkPerson = (codes, label) => { for (const c of codes || []) if (c !== null && !people.has(c)) fail(`${label}: mã người ${c} không có`); };

  if (existsSync(join(root, base, 'expected-summary.json'))) {
    const s = readJson(`${base}/expected-summary.json`);
    validate('summary-output.schema.json', s, `${base}/expected-summary.json`);
    s.topics.forEach((t, i) => {
      checkSeg(t.evidence, `${base}/expected-summary.json topics[${i}]`);
      t.points.forEach((p, j) => checkSeg(p.evidence, `${base}/expected-summary.json topics[${i}].points[${j}]`));
    });
    s.decisions.forEach((x, i) => checkSeg(x.evidence, `${base}/expected-summary.json decisions[${i}]`));
    s.openIssues.forEach((x, i) => checkPerson(x.mentioned, `${base}/expected-summary.json openIssues[${i}]`));
  }
  if (existsSync(join(root, base, 'expected-extraction.json'))) {
    const x = readJson(`${base}/expected-extraction.json`);
    validate('extraction-output.schema.json', x, `${base}/expected-extraction.json`);
    x.items.forEach((it, i) => {
      const label = `${base}/expected-extraction.json items[${i}]`;
      checkSeg(it.evidence, label);
      checkPerson([it.assignee], label);
      const ok = (it.evidence || []).some((c) => segs.has(c) && norm(segs.get(c).text).includes(norm(it.quote)));
      if (!ok) fail(`${label}: quote không nằm trong đoạn nào của evidence`);
      if (it.dueDate && Number.isNaN(Date.parse(`${it.dueDate}T00:00:00Z`))) fail(`${label}: dueDate không phải ngày hợp lệ`);
    });
  }
  if (existsSync(join(root, base, 'qa-cases.json'))) {
    readJson(`${base}/qa-cases.json`).cases.forEach((c, i) => {
      const label = `${base}/qa-cases.json cases[${i}]`;
      validate('qa-output.schema.json', c.expected, label);
      checkSeg(c.expected.sources, label);
      for (const w of c.mustMention || []) if (!c.expected.answer.includes(w)) fail(`${label}: câu trả lời mẫu thiếu "${w}"`);
    });
  }
  if (existsSync(join(root, base, 'gold.json'))) {
    const g = readJson(`${base}/gold.json`);
    for (const k of ['decisions', 'openIssues', 'tasks']) (g[k] || []).forEach((it) => checkSeg(it.evidence, `${base}/gold.json ${k}.${it.key}`));
    (g.tasks || []).forEach((t) => checkPerson([t.assignee], `${base}/gold.json tasks.${t.key}`));
    const outputs = ['expected-summary.json', 'expected-extraction.json']
      .filter((f) => existsSync(join(root, base, f)))
      .map((f) => readText(`${base}/${f}`).toLowerCase());
    for (const bad of g.mustNotContain || []) if (outputs.some((o) => o.includes(bad.toLowerCase()))) fail(`${base}: đầu ra mẫu chứa cụm cấm "${bad}"`);
  }
  console.log(`${base}: ${segs.size} đoạn`);
}

console.log(`schema: ${schemaFiles.length}, prompt: ${promptFiles.length}, cuộc họp mẫu: ${exampleDirs.length}`);
if (errors.length) {
  for (const e of errors) console.log(`LỖI ${e}`);
  process.exit(1);
}
console.log('OK');
