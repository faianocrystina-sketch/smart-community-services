# 邻里 · 智能社区服务平台

基于 Spring Boot 4、Vue 3 和 MySQL 8.4 的单小区服务平台。当前已完成 **v2.0.0 全阶段验收**，在保留一期认证、报修、投诉、公告、活动和统计基础上，全面交付家庭授权、家庭账单与线下复核、设施台账与巡检复检、公共资源预约候补、事件协同与运维预警、智能办事助手（草稿确认制）、版本化知识库与运营周报，并完成真实在线文本模型（`deepseek-chat`）独立评测、二期全业务独立备份恢复演练与新版性能基准验证。

> [!NOTE]
> **实测模型边界说明**：本项目已使用 `deepseek-chat` 完成真实文本接口连通与 413 次独立评测（全部成功）；视觉模型（`AI_VISION_MODEL`）与向量检索（`AI_EMBEDDING_MODEL` / `QDRANT_URL`）为可选能力，本次验收保持未配置（`NOT_CONFIGURED`），图文报修通过安全降级文字建单验证、知识检索通过 MySQL `ngram` 与容器桩验证。详情见 [v2.0.0 综合验收报告](docs/test-report-v2.0.md)。

## 快速启动

安装并启动 **Docker Desktop（Linux containers）**，在项目根目录执行：

```powershell
if (!(Test-Path -LiteralPath '.env')) { Copy-Item -LiteralPath '.env.example' -Destination '.env' }
docker compose up -d --build
```

等待后端启动完成后访问 **http://localhost:8088**。也可运行自动检查并等待就绪的脚本：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/Start-Platform.ps1
```

检查状态：

```powershell
docker compose ps
docker compose logs --tail 80 backend
Invoke-RestMethod http://localhost:8088/api/v1/health
```

本地演示账号仅由 `demo` 配置初始化；所有资料均为虚构，统一密码 `Community123!`：

| 账号 | 密码 | 身份与岗位 |
|---|---|---|
| `admin` | `Community123!` | 管理员（全权限） |
| `staff` | `Community123!` | 维修工作人员、`INSPECTION` 巡检岗 |
| `staff2` | `Community123!` | 工作人员、`INSPECTION` 巡检岗 + `RESOURCE` 资源岗 |
| `finance` | `Community123!` | `FINANCE` 财务岗（收费规则、账单、线下收款登记） |
| `resident` | `Community123!` | 已认证业主（含账单管理权） |
| `resident2` | `Community123!` | 另一房屋已认证业主（权限隔离与预约竞争） |

实际部署必须停用 `demo` 并配置独立高强度密码，详见 [部署与配置](docs/deployment.md)。

## 开发、验收与独立评测

本地开发需要 JDK 21、Node.js 24 和 Docker；Maven 通过 Wrapper 下载。

```powershell
# 后端全量验证（需 JDK 21 与 Docker Engine；包含真实 MySQL 8.4 与 Qdrant Testcontainers）
$env:JAVA_HOME = (Resolve-Path '.tools/jdk21/jdk-21.0.12.1+1').Path
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
cd backend
.\mvnw.cmd verify

# 前端检查、单测与生产构建
cd ..\frontend
npm ci
npm run typecheck
npm run test -- --run
npm run build
```

针对独立演示环境可运行以下验收与评测脚本（会创建测试数据）：

```powershell
# 16 组真实 HTTP 验收（默认 http://localhost:8080；可用 TEST_BASE_URL 指定隔离端口）
node tests/acceptance.mjs

# 容器浏览器回归与二期端到端验收（16 个场景）
$env:UI_BASE_URL = 'http://localhost:8088'
node frontend/node_modules/@playwright/test/cli.js test -c tests/playwright.config.mjs
npm --prefix frontend run test:e2e:v2

# 模型提供方连通检查（读取本地配置，脱敏输出）
node tests/model-provider-smoke.mjs

# 独立模型评测集（200 报修 + 50 图降级 + 100 知识 + 60 多轮助手 + 安全对抗 + 20 并发）
$env:EVAL_BASE_URL = 'http://localhost:28080'
node tests/eval/run-eval.mjs --mode=MODEL   # 或 RULES / FAULT / ISSUE13

# 二期全 7 域备份与独立恢复验证（配合 scripts/Backup-Platform.ps1 与 Restore-Platform.ps1）
node tests/backup-verify-v2.mjs prepare
node tests/backup-verify-v2.mjs verify

# 新版 9 接口性能基准（20 会话 / >=1,000 工单 / 1,080 样本，仅限隔离测试服务）
$env:ALLOW_TEST_DATA = 'true'
node tests/performance.mjs
Remove-Item Env:ALLOW_TEST_DATA
```

首次运行浏览器测试需安装 Playwright Chromium：`node frontend/node_modules/@playwright/test/cli.js install chromium`。

## 项目结构

```text
backend/              Spring Boot 4.1.1 接口、业务服务、Flyway V1–V7 迁移与 70 项测试
frontend/             Vue 3 + TypeScript 居民中心、物业工作台与管理后台
docs/                 需求、系统设计、接口契约、操作与答辩手册、评测报告及 evidence/
scripts/              Windows 启动、备份、独立恢复与测试证据收集脚本
tests/                HTTP 验收、Playwright 端到端、二期恢复、性能压测及 eval/ 独立评测集
.github/              CI 工作流（backend + frontend）、Issue 与 Pull Request 模板
compose.yml           MySQL 8.4、后端、Nginx 前端及可选 Qdrant v1.18.2 profile
.env.example          公开的本地演示配置示例
```

## 交付文档与实测报告

| 材料 | 内容 |
|---|---|
| [v2.0.0 综合验收报告](docs/test-report-v2.0.md) | 70 项后端、20 项前端、16 浏览器场景、真实 `deepseek-chat` 评测、恢复演练与 9 接口性能基准 |
| [Agent 交接手册](docs/agent-handover.md) | 当前开发基线、启动方式、业务约束、模型配置与验证命令 |
| [演示脚本（v2.0.0）](docs/demo-script.md) | 课程答辩三段二期端到端演示顺序、降级展示与常见答辩问题 |
| [用户手册（v2.0.0）](docs/user-manual.md) | 六类账号、家庭账单、巡检复检、预约候补、办事助手与管理后台使用指引 |
| [二期家庭与账单接口](docs/api-v2-billing.md) | 家庭授权、岗位权限、收费规则、收款复核和冲正 |
| [二期巡检与预约接口](docs/api-v2-operations.md) | 设施台账、巡检复检、资源日历、候补、事件与运维预警 |
| [二期助手接口](docs/api-v2-assistant.md) | 模型能力、多轮会话、确认草稿、知识版本与周报 |
| [部署与配置](docs/deployment.md) | Docker / 本地启动、环境变量、Qdrant 向量配置与故障排查 |
| [备份与恢复](docs/backup-restore.md) | 数据库和附件一致备份、独立项目恢复及索引重建说明 |
| [v1.3.0 阶段交付](docs/v1.3-delivery.md) / [测试报告](docs/test-report-v1.3.md) | 二期前六周阶段交付记录与升级证据 |
| [二期路线图](docs/v2-roadmap.md) | 二期需求、架构规划与验收目标定义 |
| [需求分析](docs/requirements.md) / [系统设计](docs/system-design.md) / [接口契约](docs/api-contract.md) | 原业务一期需求、ER 与 `/api/v1` 基础契约 |
| [一期测试计划](docs/test-plan.md) / [一期测试报告](docs/test-report.md) | v1.0.0 阶段测试规划与基线证据 |
| [Git 工作流](docs/git-workflow.md) | 分支规范、提交格式、Issue、PR、CI 与版本标签 |

本期收款为线下凭据登记与独立人工复核，不包含真实在线支付、停车道闸、门禁硬件、多小区隔离或移动端原生应用。
