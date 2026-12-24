/** Seed 1,000 real repair orders and benchmark 20 independent sessions. */
import assert from 'node:assert/strict';
import { performance } from 'node:perf_hooks';
import { mkdir, writeFile } from 'node:fs/promises';
import os from 'node:os';

if (process.env.ALLOW_TEST_DATA !== 'true') {
  throw new Error('此脚本会创建至少 1,000 条验收工单，请针对独立演示数据库设置 ALLOW_TEST_DATA=true。');
}
const base = (process.env.TEST_BASE_URL || 'http://localhost:8080') + '/api/v1';
const password = process.env.DEMO_PASSWORD || 'Community123!';

async function session(username, register = false) {
  const cookies = new Map();
  let csrf;
  const request = async (method, path, body) => {
    const headers = { Cookie: [...cookies].map(([k, v]) => `${k}=${v}`).join('; ') };
    if (csrf && method !== 'GET') headers[csrf.headerName] = csrf.token;
    if (body) headers['Content-Type'] = 'application/json';
    const r = await fetch(base + path, { method, headers, body: body ? JSON.stringify(body) : undefined, signal: AbortSignal.timeout(20000) });
    for (const c of r.headers.getSetCookie()) { const pair = c.split(';')[0]; const i = pair.indexOf('='); cookies.set(pair.slice(0, i), pair.slice(i + 1)); }
    const result = await r.json();
    assert.ok(r.ok, `${method} ${path}: ${r.status} ${JSON.stringify(result)}`);
    return result;
  };
  csrf = await request('GET', '/auth/csrf');
  if (register) await request('POST', '/auth/register', { username, password, displayName: '性能验收居民', phone: '' });
  await request('POST', '/auth/login', { username, password });
  csrf = await request('GET', '/auth/csrf');
  return request;
}

const deadline = Date.now() + 90000;
while (Date.now() < deadline) {
  try {
    const r = await fetch(`${base}/health`, { signal: AbortSignal.timeout(5000) });
    if (r.ok && (await r.json())?.status === 'UP') break;
  } catch { /* wait for isolated backend startup */ }
  await new Promise(resolve => setTimeout(resolve, 2000));
}

const admin = await session('admin');
const before = await admin('GET', '/statistics');
const required = Math.max(0, 1000 - Number(before.totalRepairs));
assert.ok(required >= 900, '请使用新的独立 demo 数据库，避免已有大量工单让测试变成空列表查询。');
const suffix = Date.now().toString(36);
const house = await admin('POST', '/houses', { building: `性能验收楼${suffix}`, unit: '1', room: '101' });
const sessions = [];
for (let i = 0; i < 20; i++) {
  const request = await session(`perf_${suffix}_${i}`, true);
  const member = await request('POST', '/households/applications', { houseId: house.id, identity: 'OWNER' });
  await admin('POST', `/households/members/${member.id}/review`, { approved: true, canManageBills: true, reason: '性能测试虚构住户' });
  sessions.push(request);
}
let seeded = 0;
await Promise.all(sessions.map(async (request, index) => {
  const count = Math.floor(required / 20) + (index < required % 20 ? 1 : 0);
  for (let i = 0; i < count; i++) {
    await request('POST', '/repairs', { title: `性能验收事项 ${index}-${i}`, description: '请协助核实这项测试事项的具体情况。', location: '验收测试区域', attachmentIds: [] });
    if (++seeded % 200 === 0) console.log(`Seeded ${seeded}/${required}`);
  }
}));
const totalRepairs = Number((await admin('GET', '/statistics')).totalRepairs);
assert.ok(totalRepairs >= 1000);
const endpoints = ['/repairs', '/announcements', '/activities', '/notifications', '/bills', '/assets', '/resources', '/reservations', '/operations/todos'];
await Promise.all(sessions.map(async request => { for (const endpoint of endpoints) await request('GET', endpoint); }));
const samples = [];
const startedAt = performance.now();
await Promise.all(sessions.map(async request => {
  for (let i = 0; i < 54; i++) {
    const endpoint = endpoints[i % endpoints.length];
    const t = performance.now();
    await request('GET', endpoint);
    samples.push({ endpoint, ms: performance.now() - t });
  }
}));
const elapsedMs = performance.now() - startedAt;
const stats = values => {
  const sorted = values.slice().sort((a, b) => a - b);
  return { count: sorted.length, p50Ms: +sorted[Math.ceil(sorted.length * .5) - 1].toFixed(2), p95Ms: +sorted[Math.ceil(sorted.length * .95) - 1].toFixed(2), maxMs: +sorted.at(-1).toFixed(2) };
};
const result = { timestamp: new Date().toISOString(), databaseRepairCount: totalRepairs, concurrentSessions: 20, distinctAuthenticatedUsers: 20, ordersPerTestResident: `${Math.floor(required / 20)}-${Math.ceil(required / 20)}`, requestCount: samples.length, excludes: ['login', 'file upload', 'AI requests'], overall: stats(samples.map(x => x.ms)), perEndpoint: Object.fromEntries(endpoints.map(e => [e, stats(samples.filter(x => x.endpoint === e).map(x => x.ms))])), requestsPerSecond: +(samples.length * 1000 / elapsedMs).toFixed(2), host: { platform: os.platform(), release: os.release(), cpu: os.cpus()[0].model, cores: os.cpus().length, memoryGB: +(os.totalmem() / 2 ** 30).toFixed(1), node: process.version } };
await mkdir('output/acceptance', { recursive: true });
await writeFile('output/acceptance/performance.json', JSON.stringify(result, null, 2));
console.log(JSON.stringify(result, null, 2));
assert.ok(result.overall.p95Ms < 1000, `P95 ${result.overall.p95Ms}ms exceeds the 1s target`);
