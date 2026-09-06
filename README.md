# 邻里 · 智能社区服务平台

基于 Spring Boot 4、Vue 3 和 MySQL 8.4 的单小区课程设计。当前为 **v1.3.0 阶段实现（二期前六周）**：保留认证、报修、投诉、公告、活动和统计，新增家庭账单、线下财务核对、设施巡检、公共资源预约、办事助手和运营报告。完整范围见 [阶段交付说明](docs/v1.3-delivery.md)。

助手查询真实业务数据，居民核对草稿后才提交报修、预约或账单异议。文字、视觉、embedding 与 Qdrant 均可配置；默认外部模型关闭，继续使用规则办理和知识检索。未配置密钥时，不把回退或模拟响应当作真实模型验证。

## 快速启动

安装并启动 **Docker Desktop（Linux containers）**，在项目根目录执行：

```powershell
if (!(Test-Path -LiteralPath '.env')) { Copy-Item -LiteralPath '.env.example' -Destination '.env' }
docker compose up -d --build
```

首次启动需要下载镜像、安装依赖并执行数据库迁移。等待后端启动完成后访问 **http://localhost:8088**。也可以运行自动等待服务就绪的脚本：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/Start-Platform.ps1
```

检查状态：

```powershell
docker compose ps
docker compose logs --tail 80 backend
Invoke-RestMethod http://localhost:8088/api/v1/health
```

本地演示账号只由 `demo` 配置初始化；所有资料均为虚构：

| 账号 | 密码 | 身份 |
|---|---|---|
| `admin` | `Community123!` | 管理员 |
| `staff` | `Community123!` | 维修工作人员、巡检岗位 |
| `staff2` | `Community123!` | 另一工作人员、巡检及资源岗位 |
| `finance` | `Community123!` | 财务岗位：账单与线下收款登记 |
| `resident` | `Community123!` | 已认证居民 |
| `resident2` | `Community123!` | 另一位已认证居民，用于权限验证 |

新居民通过注册入口建立账号，再申请房屋认证。演示密码是公开值；实际部署必须停用 `demo` 并配置独立管理员及新密码，详见部署说明。

二期页面入口：`/household` 家庭中心、`/bills` 家庭账单、`/finance` 财务工作台、`/assets` 设施台账、`/inspections` 巡检、`/resources` 公共资源、`/reservations` 预约、`/tasks` 待办、`/operations` 运维、`/assistant` 办事助手、`/reports` 报告。菜单与后端均检查岗位；财务登记由另一位财务或管理员复核。

## 开发与检查

本地开发需要 JDK 21、Node.js 24 和 Docker；Maven 通过 Wrapper 下载，无需全局安装。详细环境变量和双终端启动方式见 [部署与配置](docs/deployment.md)。

```powershell
# 后端；真实 MySQL 集成测试需要可用的 Docker Engine
cd backend
.\mvnw.cmd verify

# 前端；另开终端从项目根目录进入
cd frontend
npm ci
npm run typecheck
npm run test -- --run
npm run build
```

启动连接**独立演示数据库**的后端后，可在仓库根目录执行真实 HTTP 和浏览器验收；脚本会创建测试数据：

```powershell
# 默认 API http://localhost:8080；可用 TEST_BASE_URL 指向隔离服务
node tests/acceptance.mjs

# 默认页面 http://localhost:5173；容器演示改为 http://localhost:8088
$env:UI_BASE_URL = 'http://localhost:8088'
node frontend/node_modules/@playwright/test/cli.js test -c tests/playwright.config.mjs

# 性能脚本建立至少 1,000 条工单，只对隔离测试服务运行
$env:ALLOW_TEST_DATA = 'true'
node tests/performance.mjs
Remove-Item Env:ALLOW_TEST_DATA
```

首次浏览器验收需要安装 Playwright Chromium：`node frontend/node_modules/@playwright/test/cli.js install chromium`。API 地址使用 `TEST_BASE_URL` 覆盖，页面地址使用 `UI_BASE_URL` 覆盖。验收输出保存在 `output/`，性能样本按 20 个独立登录会话采集。

CI 在 Pull Request 与分支提交时运行后端验证和前端检查。[一期测试报告](docs/test-report.md) 保留 v1.0.0 证据；本阶段结果见 [v1.3.0 测试报告](docs/test-report-v1.3.md)。可用 `powershell -ExecutionPolicy Bypass -File scripts/Collect-TestEvidence.ps1` 收集最近 Surefire 摘要。上述一期 HTTP/浏览器脚本用于回归，不能单独证明所有新增业务通过。

## 项目结构

```text
backend/              Spring Boot 接口、业务服务、数据库迁移和测试
frontend/             Vue 居民中心、物业工作台与管理后台
docs/                 课程需求、设计、接口、使用及验收材料
scripts/              Windows 启动、备份与独立恢复脚本
tests/                真实 HTTP、跨角色浏览器与性能验收
.github/              CI、Issue 和 Pull Request 模板
compose.yml           MySQL、后端、Nginx 前端及可选 Qdrant profile
.env.example          公开的本地演示配置示例
```

## 课程交付文档

| 材料 | 内容 |
|---|---|
| [v1.3.0 阶段交付](docs/v1.3-delivery.md) | 二期前六周实现、三个演示、模型配置、Qdrant 重建与已知限制 |
| [v1.3.0 测试报告](docs/test-report-v1.3.md) | 本阶段逐类测试证据、真实数据库升级及未验证边界 |
| [二期路线图](docs/v2-roadmap.md) | 后续目标、未完成评测与 v2.0.0 交付条件 |
| [二期家庭与账单接口](docs/api-v2-billing.md) | 家庭授权、岗位、收费、收款复核和冲正 |
| [二期巡检与预约接口](docs/api-v2-operations.md) | 设施、巡检、资源日历、候补、事件与运维 |
| [二期助手接口](docs/api-v2-assistant.md) | 模型能力、会话、确认草稿、知识版本与报告 |
| [需求分析](docs/requirements.md) | 建设背景、角色权限、业务流程、功能和非功能验收要求 |
| [系统设计](docs/system-design.md) | 架构、ER 图、数据字典、事务、派单与问答设计 |
| [接口契约](docs/api-contract.md) | `/api/v1` 请求、响应、状态和角色约束 |
| [部署与配置](docs/deployment.md) | Docker / 本地启动、环境变量、故障排查、真实部署边界 |
| [用户手册](docs/user-manual.md) | 三种角色的实际使用步骤 |
| [演示脚本](docs/demo-script.md) | 课程答辩演示顺序、预期结果和准备工作 |
| [测试计划](docs/test-plan.md) | 业务、权限、并发、问答与性能验收场景 |
| [测试报告](docs/test-report.md) | 已执行检查的证据、环境与限制 |
| [备份与恢复](docs/backup-restore.md) | 数据库和附件的一致备份及独立项目恢复 |
| [Git 工作流](docs/git-workflow.md) | 分支、提交、Issue、PR、里程碑和版本标签 |

本期收款是线下凭据登记与人工复核，不包含真实在线支付、停车收费、门禁硬件、多小区或移动端原生应用。
