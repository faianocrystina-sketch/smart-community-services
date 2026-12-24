/** Real HTTP acceptance tests. Run against an isolated demo database. */
import assert from 'node:assert/strict';
import { mkdir, writeFile } from 'node:fs/promises';
import { performance } from 'node:perf_hooks';
import os from 'node:os';

const base = (process.env.TEST_BASE_URL || 'http://localhost:8080').replace(/\/$/, '') + '/api/v1';
const password = process.env.DEMO_PASSWORD || 'Community123!';
const suffix = Date.now().toString(36);
const results = [];
let activeCase = '';

class Client {
  cookies = new Map();
  csrf;
  constructor(name) { this.name = name; }
  async request(method, path, body, expected = 200) {
    const headers = { Cookie: [...this.cookies].map(([k, v]) => `${k}=${v}`).join('; ') };
    if (this.csrf && method !== 'GET') headers[this.csrf.headerName] = this.csrf.token;
    const options = { method, headers, signal: AbortSignal.timeout(20000) };
    if (body instanceof FormData) options.body = body;
    else if (body !== undefined) { headers['Content-Type'] = 'application/json'; options.body = JSON.stringify(body); }
    const response = await fetch(base + path, options);
    for (const cookie of response.headers.getSetCookie()) {
      const [pair] = cookie.split(';');
      const sep = pair.indexOf('=');
      this.cookies.set(pair.slice(0, sep), pair.slice(sep + 1));
    }
    const isJson = response.headers.get('content-type')?.includes('json');
    const value = isJson ? await response.json() : Buffer.from(await response.arrayBuffer());
    const allowed = Array.isArray(expected) ? expected : [expected];
    assert.ok(allowed.includes(response.status), `${this.name} ${method} ${path}: expected ${allowed}, received ${response.status}: ${JSON.stringify(value).slice(0, 400)}`);
    return value;
  }
  get(path, expected) { return this.request('GET', path, undefined, expected); }
  post(path, body = {}, expected) { return this.request('POST', path, body, expected); }
  put(path, body = {}, expected) { return this.request('PUT', path, body, expected); }
  async token() { this.csrf = await this.get('/auth/csrf'); return this.csrf; }
  async login(username, secret = password) {
    await this.token();
    const user = await this.post('/auth/login', { username, password: secret });
    await this.token();
    return user;
  }
}

async function check(name, run) {
  activeCase = name;
  const start = performance.now();
  await run();
  results.push({ name, passed: true, durationMs: Math.round(performance.now() - start) });
  console.log(`PASS ${name}`);
}

async function main() {
  const guest = new Client('guest'), admin = new Client('admin'), staff = new Client('staff');
  const resident = new Client('resident'), other = new Client('resident2'), newcomer = new Client('newcomer');
  let adminUser, staffUser, residentUser, newUser, binding, repair, complaint, activity, attachment;

  await check('公开健康检查、未登录拦截及 CSRF 防护', async () => {
    assert.equal((await guest.get('/health')).status, 'UP');
    await guest.get('/auth/me', 401);
    await guest.post('/auth/register', { username: 'denied', password, displayName: '应拒绝', phone: '' }, 403);
  });
  await check('三角色登录及错误密码', async () => {
    adminUser = await admin.login('admin'); staffUser = await staff.login('staff');
    residentUser = await resident.login('resident'); await other.login('resident2');
    assert.equal(adminUser.role, 'ADMIN'); assert.equal(staffUser.role, 'STAFF'); assert.equal(residentUser.role, 'RESIDENT');
    await guest.token(); await guest.post('/auth/login', { username: 'admin', password: 'wrong-password' }, 401);
    await resident.get('/statistics', 403); await staff.get('/complaints', 403);
    await resident.post('/houses', { building: '越权楼栋', unit: '1', room: '101' }, 403);
  });
  await check('居民注册、未认证限制及资料修改', async () => {
    await newcomer.token();
    await newcomer.post('/auth/register', { username: `new_${suffix}`, password, displayName: '测试新居民', phone: '13800000001' }, [200, 201]);
    newUser = await newcomer.login(`new_${suffix}`);
    assert.equal(newUser.houseId, null);
    await newcomer.post('/repairs', { title: '水管漏水', description: '厨房水管漏水需要维修', location: '厨房', attachmentIds: [] }, 403);
    await newcomer.post('/complaints', { title: '小区建议', content: '测试建议内容' }, 403);
    const updated = await newcomer.put('/auth/profile', { displayName: '林小满', phone: '13800000002' });
    assert.equal(updated.displayName, '林小满');
  });
  await check('认证驳回、重提、批准及重复申请限制', async () => {
    const house = await admin.post('/houses', { building: `测试楼${suffix}`, unit: '1', room: '101' }, [200, 201]);
    binding = await newcomer.post('/bindings', { houseId: house.id }, [200, 201]);
    await newcomer.post('/bindings', { houseId: house.id }, [400, 409]);
    binding = await admin.post(`/bindings/${binding.id}/review`, { approved: false, reason: '请核实房屋资料' });
    assert.equal(binding.status, 'REJECTED');
    binding = await newcomer.post('/bindings', { houseId: house.id }, [200, 201]);
    await admin.post(`/bindings/${binding.id}/review`, { approved: true, reason: '资料已核实' });
    assert.equal((await newcomer.get('/auth/me')).houseId, house.id);
    await newcomer.post('/bindings', { houseId: house.id }, [400, 409]);
  });
  await check('图片内容校验及未绑定附件归属', async () => {
    const invalid = new FormData(); invalid.append('file', new Blob(['not an image'], { type: 'image/png' }), 'fake.png');
    await resident.post('/attachments', invalid, [400, 415]);
    const form = new FormData();
    const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/l9sAAAAASUVORK5CYII=', 'base64');
    form.append('file', new Blob([png], { type: 'image/png' }), 'leak.png');
    attachment = await resident.post('/attachments', form, [200, 201]);
    assert.ok(attachment.id);
    await other.get(`/attachments/${attachment.id}`, [403, 404]);
    await resident.post('/repairs', { title: '图片数量边界', description: '测试超过五张图片。', location: '厨房', attachmentIds: Array(6).fill(attachment.id) }, 400);
  });
  await check('规则自动派单、附件绑定与工单越权拦截', async () => {
    repair = await resident.post('/repairs', { title: `厨房水管漏水 ${suffix}`, description: '厨房水管漏水，水龙头一直滴水，请安排维修。', location: '厨房', attachmentIds: [attachment.id] }, [200, 201]);
    assert.equal(repair.category, 'PLUMBING'); assert.equal(repair.status, 'ASSIGNED'); assert.ok(repair.assigneeId);
    await other.get(`/repairs/${repair.id}`, [403, 404]);
    await other.post(`/repairs/${repair.id}/cancel`, {}, [403, 404]);
    await other.get(`/attachments/${attachment.id}`, [403, 404]);
    repair = await admin.post(`/repairs/${repair.id}/assign`, { assigneeId: staffUser.id, category: 'PLUMBING', reason: '验收指定维修人员' });
    await staff.get(`/attachments/${attachment.id}`);
    assert.ok((await resident.get(`/repairs/${repair.id}`)).attachments.length);
  });
  await check('报修处理、退回重修、确认与一次评价', async () => {
    await resident.post(`/repairs/${repair.id}/rate`, { score: 5, comment: '提前评价' }, [400, 409]);
    assert.equal((await staff.post(`/repairs/${repair.id}/start`)).status, 'PROCESSING');
    await staff.post(`/repairs/${repair.id}/start`, {}, [400, 409]);
    await resident.post(`/repairs/${repair.id}/cancel`, {}, [400, 409]);
    await staff.post(`/repairs/${repair.id}/resolve`, { note: '已更换水管接头并检查。' });
    await resident.post(`/repairs/${repair.id}/return`, { reason: '连接处仍有滴水，请再次检查。' });
    await staff.post(`/repairs/${repair.id}/resolve`, { note: '已重新密封，观察二十分钟无滴水。' });
    repair = await resident.post(`/repairs/${repair.id}/confirm`);
    assert.equal(repair.status, 'COMPLETED'); assert.ok(repair.completedAt);
    repair = await resident.post(`/repairs/${repair.id}/rate`, { score: 5, comment: '处理及时，感谢师傅。' });
    assert.equal(repair.rating.score, 5); assert.ok(repair.history.length >= 7);
    await resident.post(`/repairs/${repair.id}/rate`, { score: 4, comment: '重复评价' }, [400, 409]);
    await resident.post(`/repairs/${repair.id}/confirm`, {}, [400, 409]);
  });
  await check('无关键词保留待分派及居民撤销', async () => {
    const item = await resident.post('/repairs', { title: '一个待确认事项', description: '请协助核实这件事情的具体情况。', location: '小区', attachmentIds: [] }, [200, 201]);
    assert.equal(item.status, 'PENDING');
    assert.equal((await resident.post(`/repairs/${item.id}/cancel`)).status, 'CANCELLED');
  });
  await check('工作人员管理、禁用与权限归属', async () => {
    const member = await admin.post('/staff', { username: `staff_${suffix}`, password, displayName: '验收工作人员', phone: '', skills: ['PLUMBING'] }, [200, 201]);
    const worker = new Client('new staff'); await worker.login(`staff_${suffix}`);
    await worker.get(`/repairs/${repair.id}`, [403, 404]);
    await admin.put(`/staff/${member.id}`, { displayName: member.displayName, phone: '', skills: ['PLUMBING'], enabled: false });
    await worker.get('/auth/me', [401, 403]);
  });
  await check('投诉受理回复与隐私', async () => {
    complaint = await resident.post('/complaints', { title: `噪音建议 ${suffix}`, content: '希望提醒邻居在夜间减少噪音。' }, [200, 201]);
    assert.ok(!(await other.get('/complaints')).some(x => x.id === complaint.id));
    await admin.post(`/complaints/${complaint.id}/reply`, { reply: '尚未受理' }, [400, 409]);
    await admin.post(`/complaints/${complaint.id}/accept`);
    complaint = await admin.post(`/complaints/${complaint.id}/reply`, { reply: '已联系相关住户并发布文明生活提醒。' });
    assert.equal(complaint.status, 'CLOSED');
    await admin.post(`/complaints/${complaint.id}/reply`, { reply: '重复办结' }, [400, 409]);
  });
  await check('公告草稿、发布、置顶与撤下', async () => {
    let item = await admin.post('/announcements', { title: `公告验收 ${suffix}`, content: '本周六开展社区环境维护。', pinned: true, status: 'DRAFT' }, [200, 201]);
    await resident.get(`/announcements/${item.id}`, [403, 404]);
    item = await admin.put(`/announcements/${item.id}`, { title: item.title, content: item.content, pinned: true, status: 'PUBLISHED' });
    assert.equal((await resident.get(`/announcements/${item.id}`)).title, item.title);
    await admin.put(`/announcements/${item.id}`, { title: item.title, content: item.content, pinned: true, status: 'WITHDRAWN' });
    await resident.get(`/announcements/${item.id}`, [403, 404]);
  });
  await check('活动最后一个名额并发竞争及重复取消', async () => {
    const local = (days) => new Date(Date.now() + days * 86400000).toISOString().slice(0, 19);
    activity = await admin.post('/activities', { title: `邻里读书会 ${suffix}`, content: '带一本喜欢的书与邻居交流。', location: '社区活动室', startsAt: local(3), endsAt: local(4), registrationDeadline: local(2), capacity: 1, status: 'PUBLISHED' }, [200, 201]);
    const attempts = await Promise.all([resident, other].map(async c => {
      try { return { client: c, value: await c.post(`/activities/${activity.id}/register`, {}, [200, 409, 400]) }; }
      catch (error) { throw error; }
    }));
    assert.equal(attempts.filter(x => x.value.registered === true).length, 1, 'Exactly one concurrent registration may succeed');
    const winner = attempts.find(x => x.value.registered === true)?.client;
    assert.ok(winner, 'A user must win the last seat');
    assert.equal((await admin.get(`/activities/${activity.id}`)).registeredCount, 1);
    await winner.post(`/activities/${activity.id}/register`, {}, [200, 400, 409]);
    assert.equal((await admin.get(`/activities/${activity.id}`)).registeredCount, 1);
    await winner.post(`/activities/${activity.id}/unregister`);
    await winner.post(`/activities/${activity.id}/unregister`, {}, [200, 400, 409]);
    assert.equal((await admin.get(`/activities/${activity.id}`)).registeredCount, 0);
    await resident.post(`/activities/${activity.id}/register`);
    await admin.post(`/activities/${activity.id}/cancel`);
    await other.post(`/activities/${activity.id}/register`, {}, [400, 409]);
    assert.equal((await resident.get(`/activities/${activity.id}`)).status, 'CANCELLED');
  });
  await check('知识发布、中文检索来源、无密钥退化及无结果', async () => {
    const caps = await resident.get('/assistant/capabilities');
    const article = await admin.post('/knowledge', { title: '社区图书借阅办理指南', keywords: '图书 借阅 图书室', content: '社区图书室位于活动中心一层，居民凭认证账号办理借阅，每次可借两本书。', status: 'PUBLISHED' }, [200, 201]);
    const answer = await resident.post('/assistant/ask', { question: '图书借阅怎么办理' });
    if (caps.text?.configured) {
      assert.ok(['MODEL', 'RETRIEVAL'].includes(answer.mode), `Unexpected mode ${answer.mode}`);
      if (answer.mode === 'MODEL') {
        const ids = new Set(answer.sources.map(s => String(s.id)));
        const matches = [...answer.answer.matchAll(/\[([0-9]+)\]/g)].map(m => m[1]);
        assert.ok(matches.length > 0 && matches.every(id => ids.has(id)), `Invalid citations in ${answer.answer}`);
      }
    } else {
      assert.equal(answer.mode, 'RETRIEVAL');
    }
    assert.ok(answer.sources.length > 0 && answer.sources.length <= 3);
    assert.ok(answer.sources.some(s => s.id === article.id));
    const missing = await resident.post('/assistant/ask', { question: `zxqvkj${suffix}ptn` });
    assert.equal(missing.mode, 'NO_RESULT'); assert.equal(missing.sources.length, 0);
  });
  await check('站内通知已读、通知归属及统计', async () => {
    const notes = await resident.get('/notifications'); assert.ok(notes.length > 0);
    await other.post(`/notifications/${notes[0].id}/read`, {}, [403, 404]);
    await resident.post(`/notifications/${notes[0].id}/read`);
    assert.equal((await resident.get('/notifications')).find(n => n.id === notes[0].id).read, true);
    const stats = await admin.get('/statistics');
    assert.ok(stats.totalRepairs >= 2); assert.ok(stats.averageHours >= 0); assert.ok(stats.averageRating > 0);
    assert.equal(stats.categories.reduce((sum, x) => sum + Number(x.count), 0), stats.totalRepairs);
  });
  await check('修改密码验证原密码及新密码登录', async () => {
    await newcomer.put('/auth/password', { oldPassword: 'Wrong123!', newPassword: 'Updated123!' }, 400);
    await newcomer.put('/auth/password', { oldPassword: password, newPassword: 'Updated123!' });
    const renewed = new Client('changed password');
    await renewed.token();
    await renewed.post('/auth/login', { username: `new_${suffix}`, password }, 401);
    assert.equal((await renewed.login(`new_${suffix}`, 'Updated123!')).id, newUser.id);
  });
  await check('退出后 Session 失效', async () => {
    await newcomer.post('/auth/logout'); await newcomer.token(); await newcomer.get('/auth/me', 401);
  });
}

let failure;
try { await main(); }
catch (error) { failure = error; results.push({ name: activeCase, passed: false, error: error.message }); console.error(error); }
finally {
  await mkdir('output/acceptance', { recursive: true });
  await writeFile('output/acceptance/report.json', JSON.stringify({ timestamp: new Date().toISOString(), base, platform: `${os.platform()} ${os.release()}`, cpu: os.cpus()[0]?.model, ramGB: Math.round(os.totalmem() / 2 ** 30), results }, null, 2));
}
if (failure) process.exitCode = 1;
