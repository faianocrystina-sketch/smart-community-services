import { test, expect } from '../frontend/node_modules/@playwright/test/index.mjs';
import { mkdir } from 'node:fs/promises';

async function login(page, username) {
  await page.goto('/login');
  await page.locator('input[name="username"]').fill(username);
  await page.locator('input[name="password"]').fill(process.env.DEMO_PASSWORD || 'Community123!');
  await page.getByRole('button', { name: '登录社区' }).click();
  await expect(page.getByRole('navigation', { name: '主导航' })).toBeVisible();
  await expect(page).toHaveURL(/\/$/);
}

test('居民可以提交真实报修并查看工单状态', async ({ page }) => {
  test.setTimeout(90000);
  const errors = []; page.on('pageerror', e => errors.push(e.message));
  await login(page, 'resident');
  await page.goto('/repairs/new');
  const title = `浏览器报修验收 ${Date.now()}`;
  await page.getByPlaceholder('例如：厨房水龙头持续漏水').fill(title);
  await page.getByPlaceholder('楼栋、房号或公共区域位置').fill('1号楼 1单元 101 厨房');
  await page.getByPlaceholder('请描述问题现象、出现时间，以及方便联系的时间。').fill('厨房水管漏水，水龙头持续滴水，今天下午方便联系。');
  await page.getByRole('button', { name: '提交报修', exact: true }).click();
  await expect(page).toHaveURL(/\/repairs\/\d+$/);
  await expect(page.getByRole('heading', { name: title })).toBeVisible();
  await expect(page.getByText('已分派', { exact: true }).first()).toBeVisible();
  await mkdir('output/playwright', { recursive: true });
  await page.screenshot({ path: 'output/playwright/resident-repair.png', fullPage: true });
  const repairUrl = page.url();
  const switchUser = async name => {
    await page.getByRole('button', { name: '退出登录', exact: true }).click();
    await expect(page).toHaveURL(/\/login/);
    await login(page, name);
    await page.goto(repairUrl);
    await expect(page.getByRole('heading', { name: title })).toBeVisible();
  };
  const perform = async (label, placeholder, value) => {
    await page.getByRole('button', { name: label, exact: true }).click();
    const dialog = page.getByRole('dialog');
    await expect(dialog).toBeVisible();
    if (placeholder) await dialog.getByPlaceholder(placeholder).fill(value);
    await dialog.locator('.el-dialog__footer .el-button--primary').click();
    await expect(dialog).toBeHidden();
  };
  await switchUser('staff');
  await perform('开始处理');
  await perform('提交处理结果', '请说明问题原因、处理方式及结果', '已更换水管接头，请居民检查。');
  await switchUser('resident');
  await perform('退回继续处理', '请说明还有哪些问题未解决', '接口仍有少量滴水，请复查。');
  await switchUser('staff');
  await perform('提交处理结果', '请说明问题原因、处理方式及结果', '已重新密封，确认不再漏水。');
  await switchUser('resident');
  await perform('确认完成');
  await perform('评价服务', '你的反馈会帮助我们改进社区服务', '谢谢师傅耐心处理。');
  await expect(page.getByRole('heading', { name: '本次服务评价' })).toBeVisible();
  await expect(page.getByText('谢谢师傅耐心处理。', { exact: true })).toBeVisible();
  expect(errors).toEqual([]);
});

test('社区问答展示检索来源并可展开原文', async ({ page }) => {
  await login(page, 'resident');
  await page.goto('/assistant');
  await page.getByRole('button', { name: '如何提交报修？' }).click();
  await expect(page.getByText(/^(知识库检索结果|模型建议)$/)).toBeVisible({ timeout: 35000 });
  await page.locator('.answer-sources button').first().click();
  await expect(page.getByRole('dialog', { name: '参考资料原文' })).toBeVisible();
  const source = page.getByRole('dialog', { name: '参考资料原文' });
  await expect(source.locator('.source-excerpt')).not.toBeEmpty();
  await source.getByText('展开完整原文', { exact: true }).click();
  await expect(source.locator('.el-collapse-item__content .prose-text')).toBeVisible();
  await expect(source.locator('.el-collapse-item__content .prose-text')).not.toBeEmpty();
});

for (const [username, screens] of [
  ['resident', [['/', '社区首页'], ['/repairs', '报事报修'], ['/complaints', '投诉建议'], ['/announcements', '社区公告'], ['/activities', '社区活动'], ['/assistant', '社区问答'], ['/profile', '个人中心'], ['/notifications', '消息中心']]],
  ['staff', [['/', '工作概览'], ['/repairs', '我的工单'], ['/announcements', '社区公告']]],
  ['admin', [['/', '管理概览'], ['/admin/bindings', '认证审核'], ['/admin/community', '基础资料'], ['/repairs', '工单调度'], ['/complaints', '投诉建议'], ['/announcements', '社区公告'], ['/activities', '社区活动'], ['/admin/knowledge', '知识库管理'], ['/admin/statistics', '业务统计']]],
]) {
  test(`${username} 的业务页面可加载且没有浏览器异常`, async ({ page }) => {
    const errors = []; page.on('pageerror', e => errors.push(e.message));
    page.on('response', r => { if (r.status() >= 500 && r.url().includes('/api/')) errors.push(`${r.status()} ${r.url()}`); });
    await login(page, username);
    for (const [path, title] of screens) {
      await page.goto(path);
      await expect(page.locator('main')).toBeVisible();
      if (path === '/') await expect(page.locator('.topbar')).toContainText(title);
      else await expect(page.getByRole('heading', { name: title, exact: true }).first()).toBeVisible();
      await expect(page.locator('.el-skeleton')).toHaveCount(0);
      await expect(page.getByRole('button', { name: '重试', exact: true })).toHaveCount(0);
      if (path === '/admin/statistics') await expect(page.locator('.chart canvas')).toHaveCount(2);
    }
    await mkdir('output/playwright', { recursive: true });
    await page.screenshot({ path: `output/playwright/${username}-desktop.png`, fullPage: true });
    expect(errors).toEqual([]);
  });
}

test('居民手机布局无横向溢出且导航可用', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto('/login');
  await page.locator('input[name="username"]').fill('resident');
  await page.locator('input[name="password"]').fill(process.env.DEMO_PASSWORD || 'Community123!');
  await page.getByRole('button', { name: '登录社区' }).click();
  await expect(page.locator('main')).toBeVisible();
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth + 1);
  expect(overflow).toBe(false);
  await page.getByRole('button', { name: '打开导航' }).click();
  await page.getByRole('navigation').getByRole('link', { name: '报事报修' }).click();
  await expect(page).toHaveURL(/\/repairs$/);
  await expect(page.getByRole('heading', { name: '报事报修' })).toBeVisible();
  await mkdir('output/playwright', { recursive: true });
  await page.screenshot({ path: 'output/playwright/resident-mobile.png', fullPage: true });
});
