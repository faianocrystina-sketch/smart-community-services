# 邻里 · 智能社区服务平台

基于 Spring Boot 4、Vue 3 和 MySQL 8.4 的单小区课程设计。平台连接居民、物业工作人员与管理员，覆盖房屋认证、报修派单、投诉处理、社区公告、活动报名、知识库问答和业务统计。

“智能”包括有记录可核对的规则派单，以及显示知识来源的问答。关闭外部 AI 时，问答返回知识库检索结果，基础业务仍可完整运行。

## 快速启动

安装并启动 **Docker Desktop（Linux containers）**，在项目根目录执行：

```powershell
Copy-Item .env.example .env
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
| `staff` | `Community123!` | 物业工作人员 |
| `resident` | `Community123!` | 已认证居民 |
| `resident2` | `Community123!` | 另一位已认证居民，用于权限验证 |

新居民通过注册入口建立账号，再申请房屋认证。演示密码是公开值；实际部署必须停用 `demo` 并配置独立管理员及新密码，详见部署说明。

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

CI 在 Pull Request 与分支提交时运行后端验证和前端检查。实际执行证据及未验证项记录在 [测试报告](docs/test-report.md)，不把测试计划当作通过结果。

## 项目结构

```text
backend/              Spring Boot 接口、业务服务、数据库迁移和测试
frontend/             Vue 居民中心、物业工作台与管理后台
docs/                 课程需求、设计、接口、使用及验收材料
scripts/              Windows 启动、备份与独立恢复脚本
tests/                真实 HTTP、跨角色浏览器与性能验收
.github/              CI、Issue 和 Pull Request 模板
compose.yml           MySQL、后端、Nginx 前端的完整部署
.env.example          公开的本地演示配置示例
```

## 课程交付文档

| 材料 | 内容 |
|---|---|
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

本期不包含支付、停车收费、门禁硬件、多小区或移动端原生应用。
