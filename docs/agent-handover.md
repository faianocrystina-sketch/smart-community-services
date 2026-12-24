# 智能社区服务平台交接手册

本手册供接手开发的 Agent 使用。先阅读本页和仓库 `README.md`，再按任务查阅对应设计、接口与验收报告。记录基线为 **v2.0.0** 验收分支合入后状态（在原 `v1.3.0` 与 `db9eab0` 基础上完成模型提示词与兼容增强、独立评测、二期全 7 域备份恢复、新版性能压测与交付文档升级）。实际接手时先核对当前分支、提交和工作区状态。

## 项目现状

项目面向单个小区，使用 Spring Boot 4.1.1、Java 21、MyBatis-Plus 3.5.17、MySQL 8.4 和 Flyway（V1–V7）。前端使用 Vue 3.5、TypeScript 5.9、Vite 8、Element Plus、Pinia、Vue Router 和 ECharts。Docker Compose 启动 MySQL、后端和 Nginx 前端，可选 Qdrant（`vectors` profile）提供向量检索。

已实现的业务包括居民认证、房屋与家庭关系、报修及派单、投诉与回访、公告、活动、通知与统计，以及家庭账单、线下收款独立复核与冲正、设施台账与巡检复检、公共资源预约和候补、事件协同与运维预警。办事助手支持知识问答、授权业务查询和居民确认后的草稿办理，运营周报支持指标快照与人工修改发布。

模型验证现状：**已通过 `deepseek-chat` 验证真实在线文本能力**（`text: PASSED`，并完成 200+50+100+60 独立评测集，413 次调用全部成功）；视觉模型（`AI_VISION_MODEL`）与向量检索（`AI_EMBEDDING_MODEL` / `QDRANT_URL`）当前未配置外部真实服务，保持安全的降级文字办理与 MySQL `ngram` 检索基线。

## 接手后先做什么

在仓库根目录使用 PowerShell 查看状态：

```powershell
git status --short
git branch --show-current
git log -5 --oneline
git tag --sort=-version:refname
```

检查未提交改动并保留已有工作。优先查阅 [v2.0.0 综合验收报告](test-report-v2.0.md)、[v1.3.0 阶段交付](v1.3-delivery.md) 和 [二期路线图](v2-roadmap.md)。

## 启动与演示

安装并启动 Docker Desktop（Linux containers）。在项目根目录执行以下命令（保留已有 `.env`）：

```powershell
if (!(Test-Path -LiteralPath '.env')) { Copy-Item '.env.example' '.env' }
docker compose up -d --build
docker compose ps
docker compose logs --tail 80 backend
Invoke-RestMethod http://localhost:8088/api/v1/health
```

访问 `http://localhost:8088`。默认演示密码为 `Community123!`，账号包括 `admin`、`staff`、`staff2`、`finance`、`resident` 和 `resident2`。本机默认 JDK 若为 11，运行后端构建前必须显式切换 `.tools/jdk21`（见 `docs/deployment.md`）。

## 代码与文档导航

| 位置 | 用途 |
|---|---|
| `backend/src/main/java/com/community/` | 按业务划分 Controller、Service 和数据访问；核心包 `household`、`billing`、`repair`、`operations`、`reservation`、`assistant`、`knowledge` |
| `backend/src/main/resources/db/migration/` | Flyway V1 至 V7，已应用的迁移不要修改，后续结构调整新增 V8+ |
| `backend/src/test/` | 11 个测试类共 70 项单测与真实 MySQL/Qdrant Testcontainers 集成测试 |
| `frontend/src/views/` | 业务页面；路由 `router.ts`，权限 `permissions.ts`，会话 `stores/auth.ts`，接口 `api.ts` |
| `tests/`、`tests/eval/`、`frontend/src/**/*.test.ts` | HTTP 验收、Playwright 浏览器验收、二期备份恢复验证、9 接口性能基准、独立模型评测集与前端单测 |
| `docs/test-report-v2.0.md`、`docs/evidence/` | v2.0.0 实测证据（含后端、前端、浏览器、HTTP、模型连通、独立评测、恢复与性能 JSON） |
| `docs/api-contract.md`、`api-v2-*.md` | 一期与二期完整接口契约 |
| `docs/backup-restore.md`、`scripts/` | 数据库和附件一致备份、独立恢复、启动及证据收集脚本（已含 UTF-8 BOM 兼容 PowerShell 5.1） |

## 业务与安全约束

- 家庭邀请须审核生效，到期或退出立即失权；账单管理权单独授予。
- 账单按房屋、账期和项目防重，金额由后端 `BigDecimal` 计算；线下收款登记人与复核人必须不同，冲正保留完整记录。
- 巡检异常自动生成唯一关联报修，维修提交结果后必须由巡检人员复检合格才完成闭环。
- 预约容量、候补递补与取消在数据库锁边界内事务处理；草稿 15 分钟有效，确认时重新核验权限、状态与容量。
- `ModelGateway` 支持 `AI_DISABLE_THINKING`（兼容默认开启思考模式的提供方），限单进程并发 2、数据库按日次数限额；知识回答通过 `validCitations` 严格校验 `[ID]`，个人数据绝不进入公共知识索引。

## 验证与交付

```powershell
# 后端 70 项验证（需 JDK 21 与 Docker Engine）
$env:JAVA_HOME = (Resolve-Path '.tools/jdk21/jdk-21.0.12.1+1').Path
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
cd backend
.\mvnw.cmd verify

# 前端检查与构建
cd ..\frontend
npm ci
npm run typecheck
npm run test -- --run
npm run build
```

真实 HTTP、浏览器、性能基准、备份恢复及模型评测命令见 `README.md`。禁止将 `.env`、密钥、`backups/`、`output/`、`.tools/` 或构建产物提交入库。
