/** Prepare and verify a database + binary attachment restore using real HTTP. */
import { request } from '../frontend/node_modules/@playwright/test/index.mjs';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { mkdir, readFile, writeFile } from 'node:fs/promises';

const mode = process.argv[2];
assert.ok(['prepare', 'verify'].includes(mode), 'Usage: node tests/backup-verify.mjs prepare|verify');
const baseURL = process.env.BACKUP_TEST_URL || (mode === 'prepare' ? 'http://localhost:8088' : 'http://localhost:18088');
const api = await request.newContext({ baseURL });
const prefix = '/api/v1';
let headers = {};
async function json(method, path, data) {
  const response = await api.fetch(prefix + path, { method, data, headers });
  assert.ok(response.ok(), `${method} ${path}: ${response.status()} ${await response.text()}`);
  return response.json();
}
async function csrf() { const token = await json('GET', '/auth/csrf'); headers = { [token.headerName]: token.token }; }
await csrf();
await json('POST', '/auth/login', { username: 'resident', password: process.env.DEMO_PASSWORD || 'Community123!' });
await csrf();
const sha = bytes => createHash('sha256').update(bytes).digest('hex');
const artifact = 'output/acceptance/backup-fixture.json';
try {
  if (mode === 'prepare') {
    const bytes = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/l9sAAAAASUVORK5CYII=', 'base64');
    const response = await api.post(prefix + '/attachments', { headers, multipart: { file: { name: 'restore-check.png', mimeType: 'image/png', buffer: bytes } } });
    assert.ok(response.ok(), await response.text());
    const attachment = await response.json();
    const repair = await json('POST', '/repairs', { title: '备份恢复验收：现场图片记录', description: '本条虚构工单用于确认数据库与现场图片能够一起恢复。', location: '社区服务中心', attachmentIds: [attachment.id] });
    const result = { attachmentId: attachment.id, repairId: repair.id, title: repair.title, sha256: sha(bytes), ownerRepairCount: (await json('GET', '/repairs')).length };
    await mkdir('output/acceptance', { recursive: true });
    await writeFile(artifact, JSON.stringify(result, null, 2));
    console.log(`Prepared restore fixture: repair ${repair.id}, attachment ${attachment.id}`);
  } else {
    const expected = JSON.parse(await readFile(artifact, 'utf8'));
    const repair = await json('GET', `/repairs/${expected.repairId}`);
    assert.equal(repair.title, expected.title);
    assert.ok(repair.attachments.some(a => a.id === expected.attachmentId));
    assert.equal((await json('GET', '/repairs')).length, expected.ownerRepairCount);
    const attachment = await api.get(prefix + `/attachments/${expected.attachmentId}`);
    assert.ok(attachment.ok());
    assert.equal(sha(await attachment.body()), expected.sha256);
    await writeFile('output/acceptance/backup-result.json', JSON.stringify({ timestamp: new Date().toISOString(), restoredBaseURL: baseURL, passed: true, checks: ['authenticated access', 'repair content', 'repair count', 'attachment association', 'attachment SHA-256'], ...expected }, null, 2));
    console.log('PASS restored database records and attachment bytes match the source');
  }
} finally { await api.dispose(); }
