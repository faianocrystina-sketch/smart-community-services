/**
 * V2.0.0 full-domain backup and independent restore verification.
 * Covers: repairs + attachments (read/write), households + bill permission,
 * bills (items, adjustments, reviewed payments, reversal), inspections + abnormal repair + recheck,
 * resources + reservations + waitlists, knowledge revisions/chunks + reindex idempotency,
 * and assistant sessions + drafts.
 */
import { request } from '../frontend/node_modules/@playwright/test/index.mjs';
import assert from 'node:assert/strict';
import { createHash, randomUUID } from 'node:crypto';
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import { createPngBuffer } from './eval/datasets.mjs';

const mode = process.argv[2];
assert.ok(['prepare', 'verify'].includes(mode), 'Usage: node tests/backup-verify-v2.mjs prepare|verify');

const baseURL = process.env.BACKUP_TEST_URL || (mode === 'prepare' ? 'http://localhost:8088' : 'http://localhost:18089');
const password = process.env.DEMO_PASSWORD || 'Community123!';
const prefix = '/api/v1';
const artifact = 'output/acceptance/backup-v2-fixture.json';
const sha = bytes => createHash('sha256').update(bytes).digest('hex');

async function loginClient(username) {
  const api = await request.newContext({ baseURL });
  let csrf = await (await api.get(`${prefix}/auth/csrf`)).json();
  const loginResp = await api.post(`${prefix}/auth/login`, {
    data: { username, password },
    headers: { [csrf.headerName]: csrf.token },
  });
  assert.ok(loginResp.ok(), `login ${username}: ${loginResp.status()} ${await loginResp.text()}`);
  csrf = await (await api.get(`${prefix}/auth/csrf`)).json();
  const headers = { [csrf.headerName]: csrf.token };
  const call = async (method, path, data, expected = 200) => {
    const resp = await api.fetch(`${prefix}${path}`, { method, data, headers });
    const allowed = Array.isArray(expected) ? expected : [expected];
    assert.ok(allowed.includes(resp.status()), `${username} ${method} ${path}: expected ${allowed}, got ${resp.status()}: ${await resp.text()}`);
    return resp.json();
  };
  return {
    api,
    headers,
    get: (p, exp) => call('GET', p, undefined, exp),
    post: (p, d = {}, exp) => call('POST', p, d, exp),
    put: (p, d = {}, exp) => call('PUT', p, d, exp),
    upload: async (filename, buf) => {
      const resp = await api.post(`${prefix}/attachments`, {
        headers,
        multipart: { file: { name: filename, mimeType: 'image/png', buffer: buf } },
      });
      assert.ok(resp.ok(), `upload ${filename}: ${resp.status()} ${await resp.text()}`);
      return resp.json();
    },
    getBytes: async (path) => {
      const resp = await api.get(`${prefix}${path}`);
      assert.ok(resp.ok(), `GET bytes ${path}: ${resp.status()}`);
      return Buffer.from(await resp.body());
    },
  };
}

const PNG_1 = createPngBuffer(10, 10, 30, 120, 200);
const PNG_2 = createPngBuffer(12, 12, 200, 80, 40);
const PNG_NEW = createPngBuffer(8, 8, 50, 180, 90);

async function prepare() {
  const tag = Date.now().toString(36);
  const admin = await loginClient('admin');
  const finance = await loginClient('finance');
  const staff = await loginClient('staff');
  const resident = await loginClient('resident');
  const resident2 = await loginClient('resident2');

  try {
    // 1. V1 repair + attachment
    const att1 = await resident.upload(`v2-restore-${tag}.png`, PNG_1);
    const repair = await resident.post('/repairs', {
      title: `v2恢复验收工单-${tag}`,
      description: '厨房水龙头漏水恢复核对测试。',
      location: '1 号楼 1 单元 101 室',
      attachmentIds: [att1.id],
    });

    // 2. Household member & bill permission
    const memberUsername = `restore_hh_${tag}`;
    await admin.post('/auth/register', { username: memberUsername, password, displayName: '恢复验收租户', phone: '' }, [200, 201]);
    const hhUser = await loginClient(memberUsername);
    const meResident = await resident.get('/auth/me');
    const expiresAt = new Date(Date.now() + 7 * 86400000).toISOString().slice(0, 19);
    const appMember = await hhUser.post('/households/applications', {
      houseId: meResident.houseId,
      identity: 'TENANT',
      expiresAt,
    });
    await admin.post(`/households/members/${appMember.id}/review`, {
      approved: true,
      canManageBills: true,
      reason: 'v2恢复演练授权',
      expiresAt,
    });
    const hhCurrent = await hhUser.get('/households/current');

    // 3. Billing: rule -> preview -> publish -> adjust -> 2 payments (one approved, one approved+reversed)
    const rule = await finance.post('/billing/rules', {
      code: `RESTORE_${tag.toUpperCase()}`,
      name: `恢复演练收费-${tag}`,
      unit: '户',
      unitPrice: '100.00',
      quantity: '1.000',
      description: 'v2独立恢复测试收费规则',
      status: 'APPROVED',
    });
    const futureMonth = '2035-09';
    // Use unique period based on tag hash to avoid collisions if repeated on same DB
    const periodMonth = `${2030 + (parseInt(tag.slice(-3), 36) % 60)}-${String((parseInt(tag.slice(-2), 36) % 12) + 1).padStart(2, '0')}`;
    const preview = await finance.post('/billing/batches/preview', {
      period: periodMonth,
      dueDate: `${periodMonth}-28`,
      houseIds: [meResident.houseId],
      ruleIds: [rule.id],
    });
    const published = await finance.post(`/billing/batches/${preview.id}/publish`);
    const billId = published.bills[0].id;
    await finance.post(`/bills/${billId}/adjustments`, { amount: '-10.00', reason: '恢复测试优惠调整' });
    const nowIso = new Date(Date.now() - 60000).toISOString().slice(0, 19);
    const pay1 = await finance.post(`/bills/${billId}/payments`, {
      reference: `RST1-${tag.toUpperCase()}`,
      amount: '40.00',
      method: 'BANK_TRANSFER',
      receivedAt: nowIso,
      note: '恢复测试首笔收款',
    });
    await admin.post(`/billing/payments/${pay1.id}/review`, { approved: true, reason: '复核通过' });
    const pay2 = await finance.post(`/bills/${billId}/payments`, {
      reference: `RST2-${tag.toUpperCase()}`,
      amount: '50.00',
      method: 'CASH',
      receivedAt: nowIso,
      note: '恢复测试冲正收款',
    });
    await admin.post(`/billing/payments/${pay2.id}/review`, { approved: true, reason: '复核通过' });
    await admin.post(`/bills/${billId}/reversals`, { paymentId: pay2.id, reason: '演练冲正保留记录' });
    const billDetail = await resident.get(`/bills/${billId}`);

    // 4. Inspection + abnormal attachment + repair + resolve + recheck
    const asset = await admin.post('/assets', {
      code: `RST-AST-${tag}`,
      name: `恢复演练水泵-${tag}`,
      category: 'PLUMBING',
      location: '1 号楼水泵间',
      status: 'ACTIVE',
      description: '恢复演练设施',
    });
    const template = await admin.post('/inspections/templates', {
      name: `恢复巡检模板-${tag}`,
      items: [{ label: '外观渗漏检查', requiredPhoto: true }],
    });
    const assignees = await admin.get('/inspections/assignees');
    const staffUser = assignees.find(a => a.displayName.includes('陈')) || assignees[0];
    const today = new Date(Date.now() + 8 * 3600000).toISOString().slice(0, 10);
    const plan = await admin.post('/inspections/plans', {
      name: `恢复巡检计划-${tag}`,
      assetId: asset.id,
      templateId: template.id,
      assigneeId: staffUser.id,
      startDate: today,
      intervalDays: 7,
    });
    await admin.post('/inspections/generate');
    const pendingTasks = await staff.get('/inspections/tasks?status=PENDING&size=100');
    const inspTask = pendingTasks.items.find(t => t.planId === plan.id);
    assert.ok(inspTask, 'Inspection task generated');
    const att2 = await staff.upload(`v2-insp-${tag}.png`, PNG_2);
    const inspSubmit = await staff.post(`/inspections/tasks/${inspTask.id}/submit`, {
      results: [{ itemIndex: 0, outcome: 'ABNORMAL', note: '演练发现阀门渗漏', attachmentIds: [att2.id] }],
    });
    const inspRepairId = inspSubmit.results[0].repairId;
    await admin.post(`/repairs/${inspRepairId}/assign`, { assigneeId: staffUser.id, category: 'PLUMBING', reason: '演练指派' });
    await staff.post(`/repairs/${inspRepairId}/start`);
    await staff.post(`/repairs/${inspRepairId}/resolve`, { note: '演练完成维修' });
    const recheckTasks = await staff.get('/inspections/tasks?status=PENDING&size=100');
    const recheck = recheckTasks.items.find(t => t.sourceRepairId === inspRepairId && t.kind === 'RECHECK');
    assert.ok(recheck, 'Recheck task generated');
    const att3 = await staff.upload(`v2-recheck-${tag}.png`, PNG_NEW);
    await staff.post(`/inspections/tasks/${recheck.id}/submit`, {
      results: [{ itemIndex: 0, outcome: 'NORMAL', note: '复检合格', attachmentIds: [att3.id] }],
    });
    const assetDetail = await admin.get(`/assets/${asset.id}`);

    // 5. Resource + reservation + waitlist
    const resource = await admin.post('/resources', {
      name: `恢复演练场地-${tag}`,
      location: '邻里客厅二层',
      description: '恢复演练资源',
      peopleCapacity: 15,
      slotMinutes: 60,
      capacity: 1,
      openTime: '08:00',
      closeTime: '12:00',
      enabled: true,
    });
    const resDate = new Date(Date.now() + 3 * 86400000 + 8 * 3600000).toISOString().slice(0, 10);
    const slots = await resident.get(`/resources/${resource.id}/slots?date=${resDate}`);
    const slotIds = [slots[0].id];
    const reservation = await resident.post('/reservations', {
      resourceId: resource.id,
      slotIds,
      people: 4,
      purpose: `恢复预约-${tag}`,
    });
    const waitlist = await resident2.post('/reservations/waitlist', {
      resourceId: resource.id,
      slotIds,
      people: 2,
      purpose: `恢复候补-${tag}`,
    });

    // 6. Knowledge v2 revision + chunks
    const doc1 = await admin.post('/knowledge', {
      title: `恢复知识文档-${tag}`,
      keywords: `恢复演练 ${tag}`,
      content: `第一版内容 ${tag}。`,
      status: 'DRAFT',
      scope: '恢复验证社区',
    });
    const doc2 = await admin.put(`/knowledge/${doc1.id}`, {
      title: `恢复知识文档-${tag}`,
      keywords: `恢复演练 ${tag}`,
      content: `第二版正式生效内容，包含恢复演练关键标识 ${tag}。`,
      status: 'PUBLISHED',
      scope: '恢复验证社区',
    });
    const chunks = await admin.get(`/knowledge/${doc2.id}/chunks`);

    // 7. Assistant session + draft
    const draft = await resident.post('/assistant/drafts', {
      kind: 'REPAIR',
      payload: {
        title: `恢复草稿-${tag}`,
        description: '验证草稿是否随库恢复。',
        location: '1 号楼大堂',
        attachmentIds: [],
      },
    });
    const conv = await resident.post('/assistant/messages', {
      message: `查询我的报修记录 ${tag}`,
    });

    const fixture = {
      tag,
      preparedAt: new Date().toISOString(),
      sourceBaseURL: baseURL,
      repair: {
        id: repair.id,
        title: repair.title,
        attachmentId: att1.id,
        attachmentSha256: sha(PNG_1),
        ownerCount: (await resident.get('/repairs')).length,
      },
      household: {
        username: memberUsername,
        memberId: appMember.id,
        houseId: hhCurrent.membership.houseId,
        canManageBills: hhCurrent.membership.canManageBills,
        expiresAt: hhCurrent.membership.expiresAt,
      },
      billing: {
        billId,
        period: billDetail.period,
        originalAmount: billDetail.originalAmount,
        totalAmount: billDetail.totalAmount,
        paidAmount: billDetail.paidAmount,
        outstandingAmount: billDetail.outstandingAmount,
        status: billDetail.status,
        itemCount: billDetail.items.length,
        adjustmentCount: billDetail.adjustments.length,
        paymentCount: billDetail.payments.length,
      },
      inspection: {
        assetId: asset.id,
        taskId: inspTask.id,
        recheckId: recheck.id,
        repairId: inspRepairId,
        attachmentId: att2.id,
        attachmentSha256: sha(PNG_2),
        assetInspectionCount: assetDetail.inspections.length,
        assetRepairCount: assetDetail.repairs.length,
      },
      reservation: {
        resourceId: resource.id,
        date: resDate,
        slotId: slotIds[0],
        reservationId: reservation.id,
        waitlistId: waitlist.id,
      },
      knowledge: {
        id: doc2.id,
        version: doc2.version,
        chunkCount: chunks.length,
        keyword: tag,
      },
      assistant: {
        draftId: draft.id,
        sessionId: conv.sessionId,
      },
    };
    await mkdir('output/acceptance', { recursive: true });
    await writeFile(artifact, JSON.stringify(fixture, null, 2));
    console.log(`Prepared v2 restore fixture (${tag}): repair=${repair.id}, bill=${billId}, asset=${asset.id}, reservation=${reservation.id}, knowledge=${doc2.id}`);
  } finally {
    await Promise.all([admin.api.dispose(), finance.api.dispose(), staff.api.dispose(), resident.api.dispose(), resident2.api.dispose()]);
  }
}

async function verify() {
  const expected = JSON.parse(await readFile(artifact, 'utf8'));
  const admin = await loginClient('admin');
  const staff = await loginClient('staff');
  const resident = await loginClient('resident');
  const resident2 = await loginClient('resident2');
  const hhUser = await loginClient(expected.household.username);

  try {
    const checks = {};

    // 1. V1 repair + attachment read AND new upload write check
    const repair = await resident.get(`/repairs/${expected.repair.id}`);
    assert.equal(repair.title, expected.repair.title);
    assert.ok(repair.attachments.some(a => a.id === expected.repair.attachmentId));
    assert.equal((await resident.get('/repairs')).length, expected.repair.ownerCount);
    const bytes1 = await resident.getBytes(`/attachments/${expected.repair.attachmentId}`);
    assert.equal(sha(bytes1), expected.repair.attachmentSha256);
    const newUpload = await resident.upload('post-restore-writable.png', PNG_NEW);
    assert.ok(newUpload.id > 0);
    checks.repairAndAttachments = { passed: true, newUploadId: newUpload.id };

    // 2. Household membership, expiration & bill permission
    const hhCurrent = await hhUser.get('/households/current');
    assert.equal(hhCurrent.membership.id, expected.household.memberId);
    assert.equal(hhCurrent.membership.houseId, expected.household.houseId);
    assert.equal(hhCurrent.membership.canManageBills, true);
    assert.equal(hhCurrent.membership.expiresAt, expected.household.expiresAt);
    const billAsHh = await hhUser.get(`/bills/${expected.billing.billId}`);
    assert.equal(billAsHh.id, expected.billing.billId);
    checks.householdAndPermissions = { passed: true, memberId: hhCurrent.membership.id };

    // 3. Billing amounts, adjustments, payments, reversals
    const bill = await resident.get(`/bills/${expected.billing.billId}`);
    assert.equal(bill.originalAmount, expected.billing.originalAmount);
    assert.equal(bill.totalAmount, expected.billing.totalAmount);
    assert.equal(bill.paidAmount, expected.billing.paidAmount);
    assert.equal(bill.outstandingAmount, expected.billing.outstandingAmount);
    assert.equal(bill.status, expected.billing.status);
    assert.equal(bill.items.length, expected.billing.itemCount);
    assert.equal(bill.adjustments.length, expected.billing.adjustmentCount);
    assert.equal(bill.payments.length, expected.billing.paymentCount);
    checks.billingAndFinance = {
      passed: true,
      billId: bill.id,
      totalAmount: bill.totalAmount,
      paidAmount: bill.paidAmount,
      outstandingAmount: bill.outstandingAmount,
      adjustments: bill.adjustments.length,
      payments: bill.payments.length,
    };

    // 4. Inspection, abnormal photo, repair link & recheck
    const asset = await admin.get(`/assets/${expected.inspection.assetId}`);
    assert.equal(asset.inspections.length, expected.inspection.assetInspectionCount);
    assert.equal(asset.repairs.length, expected.inspection.assetRepairCount);
    const inspRepair = await admin.get(`/repairs/${expected.inspection.repairId}`);
    assert.equal(inspRepair.status, 'COMPLETED');
    const bytes2 = await staff.getBytes(`/attachments/${expected.inspection.attachmentId}`);
    assert.equal(sha(bytes2), expected.inspection.attachmentSha256);
    checks.inspectionAndAsset = { passed: true, assetId: asset.id, linkedRepairStatus: inspRepair.status };

    // 5. Resource slots, reservation & waitlist
    const resDetail = await resident.get(`/reservations/${expected.reservation.reservationId}`);
    assert.equal(resDetail.status, 'CONFIRMED');
    const slots = await resident.get(`/resources/${expected.reservation.resourceId}/slots?date=${expected.reservation.date}`);
    const slot = slots.find(s => s.id === expected.reservation.slotId);
    assert.equal(slot.occupied, 1);
    const waits = await resident2.get('/reservations/waitlist');
    assert.ok(waits.some(w => w.id === expected.reservation.waitlistId && w.status === 'WAITING'));
    checks.reservationAndWaitlist = { passed: true, reservationId: resDetail.id, waitlistId: expected.reservation.waitlistId };

    // 6. Knowledge version, FULLTEXT retrieval, and reindex idempotency
    const doc = await admin.get(`/knowledge/${expected.knowledge.id}`);
    assert.equal(doc.version, expected.knowledge.version);
    const chunks = await admin.get(`/knowledge/${expected.knowledge.id}/chunks`);
    assert.equal(chunks.length, expected.knowledge.chunkCount);
    const askRes = await resident.post('/assistant/ask', { question: expected.knowledge.keyword });
    assert.ok(askRes.sources.some(s => s.id === expected.knowledge.id));
    const reqKey = randomUUID();
    const reindex1 = await admin.post(`/knowledge/${expected.knowledge.id}/reindex`, { requestKey: reqKey });
    const reindex2 = await admin.post(`/knowledge/${expected.knowledge.id}/reindex`, { requestKey: reqKey });
    assert.equal(reindex1.version, expected.knowledge.version);
    assert.equal(reindex1.reset, expected.knowledge.chunkCount);
    assert.equal(reindex2.reset, 0);
    assert.equal(reindex2.pending, expected.knowledge.chunkCount);
    checks.knowledgeAndReindex = { passed: true, docId: doc.id, version: doc.version, resetFirst: reindex1.reset, resetRetry: reindex2.reset };

    // 7. Assistant session & draft
    const draft = await resident.get(`/assistant/drafts/${expected.assistant.draftId}`);
    assert.equal(draft.id, expected.assistant.draftId);
    const conv = await resident.get(`/assistant/conversations/${expected.assistant.sessionId}`);
    assert.equal(conv.id, expected.assistant.sessionId);
    assert.ok(conv.messages.length >= 2);
    checks.assistantSessionAndDraft = { passed: true, sessionId: conv.id, draftId: draft.id };

    const report = {
      timestamp: new Date().toISOString(),
      restoredBaseURL: baseURL,
      tag: expected.tag,
      passed: true,
      checks,
    };
    await mkdir('output/acceptance', { recursive: true });
    await writeFile('output/acceptance/backup-v2-result.json', JSON.stringify(report, null, 2));
    console.log('PASS all v2 restored database records, permissions, and attachments match source');
  } finally {
    await Promise.all([admin.api.dispose(), staff.api.dispose(), resident.api.dispose(), resident2.api.dispose(), hhUser.api.dispose()]);
  }
}

async function waitForHealth(timeoutMs = 90000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    try {
      const resp = await fetch(`${baseURL}${prefix}/health`, { signal: AbortSignal.timeout(5000) });
      if (resp.ok) {
        const body = await resp.json();
        if (body?.status === 'UP') return;
      }
    } catch { /* wait for restored backend startup */ }
    await new Promise(resolve => setTimeout(resolve, 2000));
  }
  throw new Error(`Timed out waiting for ${baseURL}${prefix}/health`);
}

await waitForHealth();
if (mode === 'prepare') await prepare();
else await verify();
