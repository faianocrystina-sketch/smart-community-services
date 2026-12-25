# 智能社区服务平台（邻里 · v2.0.0）项目说明书

> 本文档面向接手开发、课程答辩或本机调试的开发者，基于仓库当前已发布代码（`main` 分支 `v2.0.0`）编写，覆盖架构选型、代码地图、权限安全、数据库表结构、核心业务状态机、智能助手链路与本机非 Docker 运行指南。

---

## 1. 项目定位与版本演进

**邻里 · 智能社区服务平台**是一个面向单小区的全栈社区服务与物业协作系统，采用 **Spring Boot 4 + Vue 3 + MySQL 8** 前后端分离单体架构，按**居民、工作人员（分岗位权限）、管理员**三类主体组织业务。

### 1.1 版本演进里程碑

| 阶段 | 版本 | 核心交付内容 |
|---|---|---|
| 一期基线 | `v1.0.0` | 登录注册、房屋绑定认证、报事报修与关键词自动派单、图片附件、投诉建议、社区公告、活动报名、基础社区问答与业务统计 |
| 二期前半 | `v1.3.0` | 员工 4 类岗位权限、家庭成员授权与有效期、收费规则与批次账单、线下收款双人复核与冲正调整、设施台账与巡检复检闭环、公共资源预约候补与签到、事件协同与运维预警、待办中心 |
| 二期完结 | `v2.0.0` | 智能办事助手（多轮会话租约 + 15 分钟草稿确认制）、版本化知识库（修订 + 分段 + MySQL `ngram` / 可选 Qdrant 混合检索）、运营周报、异步调度器与真实 `deepseek-chat` 独立评测、二期全 7 域备份恢复及 9 接口性能基准 |

### 1.2 明确的边界与非目标

项目聚焦单小区闭环演示与工程可靠性验证，**刻意不包含**以下能力（详见 [需求文档](requirements.md) 与 [v2.0.0 综合验收报告](test-report-v2.0.md)）：
- 不接入真实在线支付（微信/支付宝/银联），仅支持物业**线下收款登记 + 第二人财务复核**。
- 不对接道闸、梯控、充电桩或门禁等真实物联网硬件，不提供多小区租户隔离或原生 iOS/Android 客户端。
- 视觉模型（`AI_VISION_MODEL`）与向量检索（`AI_EMBEDDING_MODEL`、`QDRANT_URL`）为**可选配置**；当前仓库已完成 `deepseek-chat` 在线文本模型真实评测，视觉与 Qdrant 语义路径目前处于未配置状态（通过安全降级与容器集成测试验证）。

---

## 2. 系统架构与技术栈

### 2.1 运行拓扑（本机直跑模式 vs Docker 模式）

系统支持**本机无 Docker 原生运行**与 **Docker Compose 容器交付**两种方式，核心原则都是**前后端同源访问**（分别由 Vite 代理或 Nginx 代理实现），以统一维护 Session Cookie 与 CSRF Token：

```mermaid
flowchart LR
    subgraph Local["本机原生开发运行（无 Docker）"]
        U1["浏览器 http://localhost:5173"] --> V["Vite Dev Server :5173"]
        V -->|"/api 代理转发"| B1["Spring Boot :8080 (JDK 21)"]
        B1 -->|"JDBC 127.0.0.1:3307"| M1[("本机 MySQL 8.0.23")]
        B1 --> F1["本地目录 uploads/"]
    end

    subgraph Compose["Docker Compose 部署架构"]
        U2["浏览器 http://localhost:8088"] --> N["Nginx :8088 (Vue dist + 反代)"]
        N -->|"/api 代理转发"| B2["Backend 容器 :8080"]
        B2 -->|"JDBC mysql:3306"| M2[("MySQL 8.4 容器")]
        B2 --> F2["持久化卷 uploads"]
        B2 -.->|"profiles: vectors"| Q[("Qdrant v1.18.2 :6333")]
    end

    B1 -.->|"AI_ENABLED=true 超时15s"| LLM["外部 OpenAI 兼容模型 (deepseek-chat)"]
    B2 -.->|"AI_ENABLED=true 超时15s"| LLM
```

### 2.2 精确技术栈清单

| 层级 | 技术与精确版本（源自 `pom.xml` / `package.json`） | 用途与说明 |
|---|---|---|
| 后端运行时 | JDK `21`（项目内置 `.tools/jdk21/jdk-21.0.12.1+1`） | 不可使用系统旧版 JDK 11 编译或运行 |
| 后端框架 | Spring Boot `4.1.1`、Spring WebMVC、Spring Security、Validation | 提供 REST API、HttpSession 认证与 CSRF 防护 |
| 数据访问与迁移 | MyBatis-Plus `3.5.17`（Boot 4 starter）、MySQL Connector/J、Flyway | 执行 `V1`–`V7` SQL 迁移及参数化 SQL 查询 |
| 数据库 | MySQL `8.0.23`（本机原生）/ `8.4`（Docker） | InnoDB、`utf8mb4`、`ngram_token_size=2`、严格东八区 `+08:00` |
| 辅助组件 | springdoc-openapi `3.1.0`、TwelveMonkeys WebP `3.13.1` | 管理员接口文档 `/api-docs`、后端安全图片解码校验 |
| 前端框架 | Vue `3.5.42`、TypeScript `5.9.3`、Vite `8.2.2` | SPA 组合式 API、开发代理与生产构建 |
| 前端生态 | Vue Router `4.6.4`、Pinia `3.0.4`、Element Plus `2.14.5`、Axios `1.13.2`、ECharts `6.0.0` | 路由守卫、登录态、工作台 UI 组件、统计图表 |
| 测试体系 | JUnit 5、Testcontainers `1.21.4`（MySQL + Qdrant）、Vitest `5.0.0`、Playwright `1.58.0` | 70 项后端集成/单测、20 项前端单测、16 场景端到端回归 |

### 2.3 后端核心架构风格（新人阅读关键）

如果不先了解本项目的持久化风格，初读代码很容易在 `backend/` 里找不到传统的 `Entity`、`DTO`、`VO` 文件夹：

1. **轻量 Map 持久化与自动驼峰转换**：全库通过 [Db.java](../backend/src/main/java/com/community/persistence/Db.java) 包装 [DataMapper.java](../backend/src/main/java/com/community/persistence/DataMapper.java) 执行原生 SQL。查询结果会自动把数据库下划线字段名转为驼峰 key（如 `created_at` → `createdAt`），并把 `Timestamp` / `Date` / `Time` 转换为 `LocalDateTime` / `LocalDate` / `LocalTime`。SQL 模板中仅后端常量 SQL 字符串使用 `${sql}`，所有参数严格通过 `#{p.xxx}` 预编译占位符传入。
2. **统一入参校验**：各 Service 不依赖零散表单 DTO，而是直接接收 `Map<String, Object>`，统一调用 [Input.java](../backend/src/main/java/com/community/common/Input.java) 的静态校验方法（`text`、`optional`、`number`、`bool`、`choice`、`date`、`changed` 等）进行严格类型与范围检查。
3. **全局统一中文异常响应**：业务校验失败抛出 [ApiException.java](../backend/src/main/java/com/community/common/ApiException.java)，由 [Errors.java](../backend/src/main/java/com/community/common/Errors.java)（`@RestControllerAdvice`）统一转换为标准 JSON `{"message": "中文说明"}`，精准区分 `400` 参数错误、`401` 未登录、`403` 无权限、`404` 不存在、`409` 状态冲突或并发锁冲突、`500` 服务异常。
4. **统一东八区时间基线**：[CommunityApplication.java](../backend/src/main/java/com/community/CommunityApplication.java) 启动即锁定 JVM 默认时区为 `Asia/Shanghai`，同时 `application.yml` 通过 `connection-init-sql: "SET time_zone = '+08:00'"` 与 JDBC 参数双重锁定数据库连接时区。

---

## 3. 代码结构与模块地图

### 3.1 仓库顶层目录

```text
Smart Community Services/
├── backend/                  Spring Boot 4.1.1 后端源码、Flyway V1–V7、70 项测试与 Dockerfile
├── frontend/                 Vue 3 + TypeScript 前端工程、25 个路由视图与 Vitest 单测
├── docs/                     需求、设计、API 契约、操作/答辩手册、本说明书及 evidence/ 验收证据
├── scripts/                  Windows 一键启停（容器与本机）、备份恢复与证据收集脚本
├── tests/                    HTTP 验收、Playwright 浏览器测试、独立模型评测 eval/、性能压测
├── .github/workflows/        GitHub Actions CI（backend + frontend）
├── .tools/                   本地工具链与运行态产物（JDK 21、Maven、日志与 PID，已 gitignore）
├── uploads/                  本机运行时的图片附件保存目录（已 gitignore）
├── compose.yml               Docker Compose 编排文件（含可选 vectors profile）
└── .env.example              环境变量配置模板（实际密钥置于本地 .env，严禁提交）
```

### 3.2 后端包与模块总览（`backend/src/main/java/com/community/`）

| 包名 | 核心类文件 | 负责的接口前缀与业务职责 |
|---|---|---|
| `（根包）` | `CommunityApplication` | 启动入口、固定东八区时区、`@MapperScan` |
| `auth` | `SecurityConfig`, `AuthController`, `Actor`, `Access` | Session+CSRF 安全链、登录/注册/资料/改密、三层鉴权与岗位边界 |
| `common` | `ApiException`, `Errors`, `Input`, `Notifications` | 统一中文错误、入参强校验、站内通知写入工具 |
| `persistence` | `Db`, `DataMapper` | 参数化 SQL 访问、下划线→驼峰归一化、自增主键回填 |
| `community` | `CommunityController`, `CommunityService` | `/houses` 房屋档案、`/bindings` 居民认证申请审核、`/staff` 员工与技能/岗位维护 |
| `household` | `HouseholdController`, `HouseholdService`, `Pages`, `HouseholdBillingDemo` | `/households/**` 家庭成员申请、邀请/接受、权限设置、成员退出与审计历史 |
| `billing` | `BillingController`, `BillingRuleService`, `BillingService`, `Money` | `/billing/**` & `/bills/**` 收费规则、批次预览/发布、往期对比、线下收款登记/复核/冲正、调账与异议 |
| `repair` | `RepairController`, `RepairService`, `AttachmentController`, `RepairClassifier`, `AutoAssignment`, `DispatchPolicy` | `/repairs/**` & `/attachments/**` 报修流转与工时计算、关键词分类、排班负载派单、图片安全校验 |
| `operations` | `InspectionController`, `InspectionService`, `OperationsController`, `OperationsService`, `ComplaintRecordsController`, `OperationsRules`, `OperationsScheduler`, `RepairSimilarity` | `/assets/**` 设施、`/inspections/**` 巡检复检、`/operations/**` 事件/预警/规则/排班/待办、`/complaints/{id}/*` 补充与回访 |
| `reservation` | `ReservationController`, `ReservationService` | `/resources/**` & `/reservations/**` 场地时段日历、占座预约、限时候补递补、签到与临时关闭 |
| `activity` | `ActivityController`, `ActivityService` | `/activities/**` 社区活动创建、编辑、取消、名额锁定报名与退报 |
| `content` | `ContentController`, `ContentService` | `/complaints`, `/announcements`, `/knowledge`, `/notifications`, `/statistics` 基础业务模块 |
| `knowledge` | `KnowledgeController`, `KnowledgeManagementController`, `KnowledgeCatalog`, `KnowledgeRetrieval`, `ModelClient`, `VectorIndex`, `KnowledgeIndexScheduler` | `/assistant/ask`、`/knowledge/{id}/*` 版本修订/分段/导入/重建、MySQL `ngram` 与可选 Qdrant 检索及引用护栏 |
| `assistant` | `AssistantController`, `AssistantService`, `DraftService`, `IntentParser`, `ModelGateway`, `ReportController`, `ReportService`, `BackgroundJobs`, `IntelligentDemo` | `/assistant/**` 多轮会话、规则/模型意图解析、草稿创建与确认落库、调用监控 `ai_runs`、`/operations/reports/**` 周报、后台任务租约 |
| `demo` | `DemoData` | `@Profile("demo")` 一期基础账号与演示数据初始化 |

### 3.3 前端目录与页面路由映射（`frontend/src/`）

- **全局请求与状态**：
  - [api.ts](../frontend/src/api.ts)：创建 `baseURL: '/api/v1'` 的 Axios 实例（`withCredentials: true`、`timeout: 25000`），在所有非 `GET/HEAD/OPTIONS` 请求前自动获取并注入 CSRF Header；收到 `401` 时广播 `session-expired` 事件跳转登录。
  - [stores/auth.ts](../frontend/src/stores/auth.ts)：维护 `user` 与 `verified`，登录前后强制刷新 CSRF Token（`refreshCsrf()`）。
  - [permissions.ts](../frontend/src/permissions.ts)：提供 `hasPermission(user, perm)` 与 `canReadBills(user)` 视图辅助判断（最终授权仍由后端二次校验）。
  - [domain.ts](../frontend/src/domain.ts)：集中定义各类状态枚举的中文文案、标签映射及 `Asia/Shanghai` 时间格式化。
- **核心复用组件（`frontend/src/components/`）**：
  `PageHeading.vue`（页头）、`LoadState.vue`（加载/错误重试骨架）、`VerifyHint.vue`（未认证居民引导）、`StatusBadge.vue`（状态胶囊）、`ActionDialog.vue`（统一确认弹窗）、`TaskPreview.vue`（首页前 3 条待办预览）、`BillComparisonPanel.vue`（账单对比表）、`ResourceOccupancyField.vue`（资源占用时间轴）、`ComplaintHistory.vue`（投诉补充/回访记录）、`AssistantRunsPanel.vue` & `BackgroundJobsPanel.vue`（管理员运维弹窗）。

**全部 25 条页面路由**（定义于 [router.ts](../frontend/src/router.ts)）：

| 路由路径 | 视图组件 | 权限要求 | 页面说明 |
|---|---|---|---|
| `/login` | `LoginView.vue` | 公开 | 登录与居民自助注册入口 |
| `/` | `HomeView.vue` | 已登录 | 居民首页 / 工作人员工作概览 / 管理员管理概览 |
| `/tasks` | `TasksView.vue` | 已登录 | 待办中心（按紧迫度 `due_at` 聚合展示与分类筛选） |
| `/repairs` | `RepairsView.vue` | 已登录 | 报事报修（居民看自己、员工看分派任务、调度/管理员看全局） |
| `/repairs/new` | `RepairNewView.vue` | 居民 | 发起报修与多图上传（最多 5 张） |
| `/repairs/:id` | `RepairDetailView.vue` | 已登录（归属校验） | 工单详情、流转记录、工时/暂停、相似单、评分与退回 |
| `/household` | `HouseholdView.vue` | 居民 / 管理员 | 家庭成员管理、邀请与加入审核 |
| `/bills`, `/bills/:id` | `BillsView.vue` | 账单管理权或财务岗 | 家庭账单列表、明细、往期对比与发起异议 |
| `/finance` | `FinanceView.vue` | `FINANCE` 岗 / 管理员 | 收费规则、批次账单生成、线下收款复核、冲正调账、异议答复 |
| `/assets` | `AssetsView.vue` | 已登录 | 社区公共设施台账、状态与公开检修记录 |
| `/inspections` | `InspectionsView.vue` | `INSPECTION` 岗 / 管理员 | 巡检模板、计划、任务执行、异常关联报修与复检 |
| `/resources` | `ResourcesView.vue` | 已登录 | 公共场地目录与日历时段实时占用视图 |
| `/reservations` | `ReservationsView.vue` | 居民 / `RESOURCE` 岗 / 管理员 | 我的预约与候补队列 / 管理员与资源岗预约签到管理 |
| `/complaints` | `ComplaintsView.vue` | 居民 / 管理员 | 投诉建议提交、办结、居民补充与物业回访 |
| `/activities` | `ActivitiesView.vue` | 居民 / 管理员 | 社区活动发布、报名与名额释放取消 |
| `/announcements` | `ContentView.vue` | 已登录 | 社区公告阅读与管理员发布/置顶/撤回 |
| `/assistant` | `AssistantHubView.vue` | 已登录 | 社区问答与智能办事助手（多轮对话、草稿确认、能力诊断） |
| `/operations` | `OperationsView.vue` | 已登录（居民仅见公开事件） | 公共事件协同、运维预警（重复报修/超期/漏检）、排班与后台任务 |
| `/reports`, `/reports/:id` | `ReportsView.vue` | 管理员 / 员工（单篇详情） | 运营周报生成、指标与来源追溯及发布 |
| `/profile` | `ProfileView.vue` | 已登录 | 个人资料、修改密码、提交房屋认证绑定 |
| `/notifications` | `NotificationsView.vue` | 已登录 | 个人站内通知中心与标记已读 |
| `/admin/bindings` | `BindingsView.vue` | 管理员 | 居民房屋认证审核队列 |
| `/admin/community` | `CommunityView.vue` | 管理员 | 楼栋房屋档案、员工账号、报修技能与岗位权限分配 |
| `/admin/knowledge` | `ContentView.vue` | 管理员 | 知识库编辑、版本修订、索引重建、批量导入 |
| `/admin/statistics` | `StatisticsView.vue` | 管理员 | ECharts 业务指标分布图表 |

> 注：[AssistantView.vue](../frontend/src/views/AssistantView.vue) 为早期单轮问答保留组件，当前主入口 `/assistant` 已全面使用集成办事与会话管理的 [AssistantHubView.vue](../frontend/src/views/AssistantHubView.vue)。

---

## 4. 认证、权限模型与安全设计

### 4.1 Session + CSRF 认证闭环

1. **安全链路**（[SecurityConfig.java](../backend/src/main/java/com/community/auth/SecurityConfig.java)）：采用基于 `HttpSession` 的无弹窗 JSON 认证（禁用 `formLogin` 和 `httpBasic`）。仅 `/api/v1/health`、`/api/v1/auth/csrf`、`/api/v1/auth/login`、`/api/v1/auth/register`、`/error` 匿名放行；Swagger/OpenAPI 仅 `ROLE_ADMIN` 可访问；其余全部要求已登录。
2. **CSRF 双态保护**：所有修改类 HTTP 请求均须携带 `X-XSRF-TOKEN`（或服务端约定的 headerName），登录时执行 `request.changeSessionId()` 防止会话固定攻击，登录成功及退出后均主动清空并刷新 CSRF Token。
3. **防用户名枚举计时保护**：[AuthController.java](../backend/src/main/java/com/community/auth/AuthController.java) 构造时预生成一个 `dummyHash`，账号不存在时同样执行一次 BCrypt 校验，保持响应耗时均衡。

### 4.2 三层权限控制边界

```text
第 1 层：主体角色 (users.role) ──► RESIDENT（居民） | STAFF（员工） | ADMIN（管理员）
第 2 层：员工岗位 (staff_permissions) ──► FINANCE | INSPECTION | RESOURCE | DISPATCH
第 3 层：数据归属与实时授权 ──► household_members.can_manage_bills / resident_id / assignee_id / owner_id
```

- **房屋认证实时校验**：[Actor.java](../backend/src/main/java/com/community/auth/Actor.java) 每次请求都实时查询 `household_members` 中状态为 `ACTIVE` 且未过期的记录，动态注入 `houseId`、`canManageBills`、`householdIdentity` 和 `permissions`。一旦管理员撤销某成员的账单权限、或租户到期、或成员退出，**无需重新登录，下一次 API 请求立即生效拦截**。
- **员工岗位隔离**：[Access.java](../backend/src/main/java/com/community/auth/Access.java) 明确约束岗位边界：例如 `FINANCE` 可核对账单和收款，但无权审批居民认证；非 `DISPATCH` 员工只能查看和流转分派给自己的工单，不能越权调度他人单据。

### 4.3 业务纵深安全护栏

1. **财务双人复核禁止自审**：登记收款人 `registered_by` 与复核人 `reviewed_by` 不能为同一账号，必须由另一位具备 `FINANCE` 权限或管理员复核通过才计入账单实收；已发布账单禁止直接覆盖数字，只能通过调账 `bill_adjustments` 与冲正留痕修正。
2. **图片上传与访问隔离**：上传时使用 Java `ImageIO`（配合 TwelveMonkeys WebP）真实解码验证图片像素与格式，拒绝伪造扩展名或超过 `5 MB` 的文件；磁盘落地采用随机 UUID 命名（完全脱离用户原文件名，避免路径穿越）；下载 `/api/v1/attachments/{id}` 时校验本人上传者或对应工单/巡检可读权限。
3. **AI 隔离与草稿确认制**：外部模型零直接写库工具；提示词与检索原文均作为不可信数据隔离，模型响应中的 `[ID]` 必须经 [ModelClient.java](../backend/src/main/java/com/community/knowledge/ModelClient.java) `validCitations` 正则核对；业务操作一律先落 `action_drafts`（有效期 15 分钟），用户点确认时在数据库悲观锁事务内**重验账号权限、房屋状态、草稿版本号与场地名额**。

---

## 5. 数据库设计与 Flyway 演进（V1–V7）

数据库共有 **58 张表**，全部由 Flyway 按顺序严格迁移维护：

| 迁移版本 | 文件名 | 核心内容 |
|---|---|---|
| `V1` | [V1__schema.sql](../backend/src/main/resources/db/migration/V1__schema.sql) | 一期基础结构：房屋、用户、员工技能、认证绑定、报修及历史评价、附件、投诉、公告、活动、知识库（含 `ngram` 全文索引）、通知 |
| `V2` | [V2__household_billing.sql](../backend/src/main/resources/db/migration/V2__household_billing.sql) | 员工岗位权限表、家庭成员授权/邀请/历史及生成列唯一约束、收费规则/批次锁/账单明细/收款/调账/异议 |
| `V3` | [V3__operations_reservations.sql](../backend/src/main/resources/db/migration/V3__operations_reservations.sql) | 扩展 `repairs` 资产/来源/优先级/SLA 工时字段、暂停记录、排班表、设施、巡检模板/计划/任务/结果、事件关联、公共资源/槽位/预约/候补/签到、投诉多轮记录、运维预警 |
| `V4` | [V4__intelligent_services.sql](../backend/src/main/resources/db/migration/V4__intelligent_services.sql) | 知识库版本与生效窗口、修订历史、切片分块、助手会话/消息、15 分钟办理草稿、模型调用日志/日用量/反馈、运营周报、后台任务租约 |
| `V5` | [V5__assistant_session_lease.sql](../backend/src/main/resources/db/migration/V5__assistant_session_lease.sql) | `assistant_sessions` 增加 `busy_token` 会话防并发锁令牌 |
| `V6` | [V6__background_job_lease.sql](../backend/src/main/resources/db/migration/V6__background_job_lease.sql) | `background_jobs` 增加 `lease_token` 任务抢占与恢复租约令牌 |
| `V7` | [V7__knowledge_rebuild_requests.sql](../backend/src/main/resources/db/migration/V7__knowledge_rebuild_requests.sql) | 新增 `knowledge_rebuild_requests` 幂等请求记录表，保证同一 UUID 重试重建索引安全幂等 |

### 5.1 核心实体关系图

```mermaid
erDiagram
    houses ||--o{ household_members : "居住授权"
    users ||--o{ household_members : "一人至多1套ACTIVE"
    users ||--o{ staff_permissions : "岗位权限"
    users ||--o{ repairs : "提交/处理"
    assets ||--o{ inspection_plans : "巡检计划"
    inspection_plans ||--o{ inspection_tasks : "生成任务"
    inspection_tasks ||--o{ inspection_results : "检查项结果"
    inspection_results o|--o| repairs : "异常关联唯一工单"
    fee_rules ||--o{ bill_items : "收费依据"
    billing_batches ||--o{ bills : "批次出账"
    bills ||--o{ payment_records : "线下收款复核"
    bills ||--o{ bill_disputes : "至多1条PENDING异议"
    resources ||--o{ resource_slots : "时间槽位"
    reservations ||--o{ reservation_slots : "占用槽位"
    users ||--o{ assistant_sessions : "多轮会话"
    assistant_sessions ||--o{ assistant_messages : "问答记录"
    assistant_sessions o|--o{ action_drafts : "15分钟待确认草稿"
    knowledge ||--o{ knowledge_revisions : "版本留存"
    knowledge ||--o{ knowledge_chunks : "切片索引"
```

### 5.2 全库 58 张表按业务域速查

1. **认证、房屋与组织域（8 张）**：`houses`、`users`、`staff_skills`、`bindings`、`staff_permissions`、`household_members`、`household_invitations`、`household_history`。
   - 并发/唯一性技巧：`household_members` 利用 MySQL 生成列 `active_user_id`（`ACTIVE` 时等于 `user_id`，其余为 `NULL`）建立 `UNIQUE(active_user_id)`，**在数据库层面绝对保证同一人同时最多只有 1 套有效住房**，历史退租记录不影响再次申请。
2. **报修、排班与投诉域（8 张）**：`repairs`、`repair_history`、`repair_ratings`、`attachments`、`repair_pauses`、`staff_duty`、`complaints`、`complaint_records`。
3. **家庭账单与财务复核域（9 张）**：`fee_rules`、`billing_mutex`、`billing_batches`、`bills`、`billing_batch_lines`、`bill_items`、`payment_records`、`bill_adjustments`、`bill_disputes`。
   - 并发/唯一性技巧：`billing_mutex` 单行互斥锁串行化出账与冲正；`bill_items` 以 `UNIQUE(house_id, period, rule_id)` 防止同一账期重复计费；`bill_disputes` 用生成列 `pending_bill_id` 限制每张账单同时至多 1 条未答复异议。
4. **设施、巡检与运维协作域（9 张）**：`assets`、`inspection_templates`、`inspection_template_items`、`inspection_plans`、`inspection_tasks`、`inspection_results`、`service_incidents`、`incident_repairs`、`operation_alerts`。
   - 幂等键技巧：`inspection_tasks.generation_key`（`UNIQUE`）防止同一计划周期重复生成任务；`operation_alerts.alert_key`（`UNIQUE`）保证同源预警不重复弹出。
5. **公共资源与社区活动域（10 张）**：`resources`、`resource_slots`、`reservations`、`reservation_slots`、`reservation_waitlists`、`waitlist_slots`、`reservation_checkins`、`activities`、`activity_registrations`、`activity_resource_slots`。
   - 槽位锁与校验：`resource_slots` 设有数据库约束 `CHECK(occupied>=0 AND occupied<=capacity)`，配合 `SELECT ... FOR UPDATE` 保证并发抢座零超卖。
6. **公告与通知域（2 张）**：`announcements`、`notifications`。
7. **知识库、智能助手与后台作业域（12 张）**：`knowledge`、`knowledge_revisions`、`knowledge_chunks`、`knowledge_rebuild_requests`、`assistant_sessions`、`assistant_messages`、`action_drafts`、`ai_runs`、`ai_daily_usage`、`ai_feedback`、`operation_reports`、`background_jobs`。

---

## 6. 核心业务流程与状态机详解

### 6.1 报事报修、自动派单与巡检复检闭环

```mermaid
stateDiagram-v2
    [*] --> PENDING: 居民/巡检异常提交
    PENDING --> ASSIGNED: AutoAssignment自动派单 或 调度手动指派
    ASSIGNED --> PROCESSING: 工作人员开始处理
    PROCESSING --> PROCESSING: 暂停等待配件/恢复计时 (repair_pauses)
    PROCESSING --> CONFIRMING: 工作人员提交完成结果
    CONFIRMING --> PROCESSING: 居民退回 OR 巡检复检仍异常
    CONFIRMING --> COMPLETED: 居民确认完成 OR 巡检复检合格
    PENDING --> CANCELLED: 取消工单
    ASSIGNED --> CANCELLED: 取消工单
```

- **自动分类与派单隔离事务**：[RepairService.java](../backend/src/main/java/com/community/repair/RepairService.java) 先提交新建工单事务，再调用 [AutoAssignment.java](../backend/src/main/java/com/community/repair/AutoAssignment.java)（`@Transactional(propagation = Propagation.REQUIRES_NEW)`）在独立事务内执行分类和派单。即使派单无合适人选或异常，工单仍稳妥保留在 `PENDING`（`等待人工分派`）。
- **确定性分类与负载调度**：[RepairClassifier.java](../backend/src/main/java/com/community/repair/RepairClassifier.java) 严格根据预设关键词计数（命中单一类别才自动分派，平局或无命中均保守转人工；因此 v2.0.0 评测中在口语样本上的 Macro-F1 为 `0.626`）。随后结合 `staff_duty` 排班时间/服务区域过滤，并通过 [DispatchPolicy.java](../backend/src/main/java/com/community/repair/DispatchPolicy.java)（默认 `LEAST_OPEN` 按未完成工单数最少选人，并发下使用 `FOR UPDATE` 锁定候选师傅与未完成工单列表）。
- **巡检复检强闭环**：巡检任务提交异常项时自动关联/生成 `FACILITY` 维修工单；同一异常只关联 1 单。员工把该工单置为 `CONFIRMING` 时，系统自动触发为原巡检人生成一条 `kind='RECHECK'` 的复检任务；巡检复检通过才完结工单与复检，若仍异常则将工单退回 `PROCESSING`。

### 6.2 家庭账单与线下收款闭环

1. **收费规则与批次出账**：财务新建 `fee_rules` 并审批为 `APPROVED`，随后创建 `billing_batches` 预览（计算每套有效住房明细并标出已出账重复项），确认发布后原子写入 `bills` 与 `bill_items`。
2. **往期对比由后端精确计算**：`/bills/{id}/compare` 选取较早账期同房屋账单按项目编码比对金额差，确保金额零模型幻觉。
3. **收款、复核、冲正与异议**：收款凭据必须全局唯一（`payment_records.reference`），经第二位财务人员复核通过后累加 `paid_amount`（全部缴清自动置 `SETTLED`）；已复核错账通过冲正生成负向 `PAYMENT_REVERSAL` 调账并回退已收；居民有疑问可在账单页或智能助手生成异议并由财务答复。

### 6.3 公共资源预约与候补递补

1. **连续多时段占座**：居民提交 `slotIds` 时按 ID 升序锁定 `resource_slots FOR UPDATE`（避免死锁），校验资源启用、时段 `OPEN`、未开场、人数 ≤ `people_capacity` 且全部所选时段都有余量，然后原子 `occupied = occupied + 1`。
2. **候补 15 分钟递补**：当有人取消预约释放名额时，[ReservationService.java](../backend/src/main/java/com/community/reservation/ReservationService.java) 与定时任务检查 `WAITING` 候补队列，锁定资源槽位并为队首生成 **15 分钟有效**的 `OFFERED` 临时占位通知；若 15 分钟内未确认则自动作废占位并递补下一位。

### 6.4 智能办事助手与知识库检索

```mermaid
flowchart TD
    Q["POST /assistant/messages"] --> Lease["获取会话 busy_token 并发租约"]
    Lease --> Gateway{"AI_ENABLED 且未达日限流?"}
    Gateway -->|是| Extract["ModelGateway 调用大模型提取 6 类意图与槽位"]
    Gateway -->|否或超时/失败| Rules["IntentParser 本地正则兜底 + 标注 RULES"]
    Extract --> Route{"意图分支"}
    Rules --> Route
    Route -->|KNOWLEDGE| KB["KnowledgeRetrieval: MySQL ngram (+可选 Qdrant RRF)"]
    KB --> Cited["ModelClient 生成回答 + validCitations [ID] 强校验"]
    Route -->|REPAIR| RepairCheck{"是否缺失 location?"}
    RepairCheck -->|缺位置| AskLoc["保留上下文，追问具体地点（不猜地址）"]
    RepairCheck -->|信息齐备| Draft["生成 15 分钟有效 action_drafts"]
    Route -->|RESERVATION| ResQuery["查真实空闲槽位 -> 列方案/生成草稿"]
    Route -->|BILL / DISPUTE| BillAuth["校验 canManageBills -> 算账单差额 / 同意后AI解释"]
    Route -->|MY_REPAIRS| MyRep["直接返回本人近单列表与链接"]
    Draft --> Confirm["用户点确认: POST /drafts/{id}/confirm -> 悲观锁二次重验落库"]
```

- **知识库版本化与分块**：管理员编辑知识会递增 `knowledge.version` 并保存快照至 `knowledge_revisions`，同时把正文按段落切入 `knowledge_chunks`。只有 `status='PUBLISHED'` 且在 `valid_from ~ valid_until` 时间窗内的当前版本才会进入 `ngram` 检索或向量召回（确保**已过期、草稿、已撤回知识 100% 零泄露**）。
- **监控与限流审计**：每次外部模型请求（`INTENT_EXTRACTION`、`KNOWLEDGE_ANSWER`、`BILL_EXPLANATION`、`REPORT_SUMMARY`、`PROVIDER_TEST`）都会记录一条 `ai_runs`（用途、模型、模式 `MODEL`/`RULES`/`FAILED`、耗时、Token），并受 `ai_daily_usage` 日次数配额约束。

### 6.5 后台调度与待办排序机制

- **后台任务租约**：[BackgroundJobs.java](../backend/src/main/java/com/community/assistant/BackgroundJobs.java) 使用数据库行锁 + `lease_token` 保证任务不重入；任务异常时自动按 `60s * 2^(attempts-1)`（上限 1 小时）指数退避。
- **两个定时调度器**：
  - [OperationsScheduler.java](../backend/src/main/java/com/community/operations/OperationsScheduler.java)（启动 60s 后每 60s）：驱动候补超时递补（`reservation-waitlists`）、生成当日巡检任务（`inspection-generation`）、刷新运维预警（`operation-alerts`：重复报修、超期未完成工单、漏检任务）。
  - [KnowledgeIndexScheduler.java](../backend/src/main/java/com/community/knowledge/KnowledgeIndexScheduler.java)（启动 30s 后每 60s）：若同时配置了 `AI_EMBEDDING_MODEL` 与 `QDRANT_URL`，增量处理待向量化分块。
- **待办中心为何与「我的工单」排序不同**：`/repairs` 列表默认按 `ORDER BY r.id DESC`（最新提交排第一）；而待办中心 `/api/v1/operations/todos`（[OperationsService.java](../backend/src/main/java/com/community/operations/OperationsService.java)）聚合工单、巡检、候补、预警、今日预约、待复核收款与账单异议共 7 类事项，其中报修按 **`ORDER BY due_at` 升序**排列，让最临近超时或已逾期的单据排在最前面（首页预览只显示前 3 条）。

---

## 7. 演示初始化数据与默认账号

当 `SPRING_PROFILES_ACTIVE=demo` 时，四个初始化器按 `@Order` 顺序幂等注入本地虚构演示数据：

| 顺序 | 初始化类 | 幂等守卫条件 | 初始化内容 |
|---|---|---|---|
| `@Order(0)` | `DemoData` | `users` 表为空 | 12 套虚构房屋（1–4 号楼每栋 1–3 层 01 室）、5 个基础账号、技能、认证记录、4 条公告、3 场活动、5 篇核心知识、6 条工单与评价、1 条投诉与欢迎通知 |
| `@Order(20)` | `HouseholdBillingDemo` | 首次按 `DEMO_PROPERTY` 规则判空；成员/权限缺失则补齐 | 将一期已认证居民迁入 `household_members`、补充 `staff`/`staff2` 岗位权限、新增 `finance` 账号、创建 2 条收费规则并为前 2 户生成上期（已缴）与本期（待缴）账单 |
| `@Order(30)` | `OperationsDemo` | `assets` 表为空 | 3 台公共设施、1 个巡检模板、2 条巡检计划并立即生成当日任务、2 个可预约资源（邻里活动室、社区羽毛球场） |
| `@Order(40)` | `IntelligentDemo` | 按 `knowledge.title` 逐篇去重 | 补充 7 篇二期服务与助手说明知识，同步写入修订记录并切片 |

**本地 6 个默认演示账号（统一密码 `Community123!`）**：

| 用户名 | 姓名 | 角色 | 岗位权限 | 报修技能 | 住房与特殊说明 |
|---|---|---|---|---|---|
| `admin` | 林知夏 · 社区管家 | `ADMIN` | 全部 4 岗 | — | 全局管理（审计、规则、知识、周报、能力检测） |
| `staff` | 陈师傅 | `STAFF` | `INSPECTION` | `PLUMBING`, `FACILITY`, `OTHER` | 维修主处理人与日常巡检员 |
| `staff2` | 吴师傅 | `STAFF` | `INSPECTION`, `RESOURCE` | `ENVIRONMENT`, `FACILITY`, `OTHER` | 环境/设施维修 + 公共场地资源到场签到核销 |
| `finance` | 沈予安 · 账务专员 | `STAFF` | `FINANCE` | — | 收费规则、批次出账、线下收款登记/复核与异议处理 |
| `resident` | 许清禾 | `RESIDENT` | — | — | `1 号楼 · 1 单元 · 101 室`（业主，`canManageBills=true`） |
| `resident2` | 陆景明 | `RESIDENT` | — | — | `2 号楼 · 1 单元 · 101 室`（业主，`canManageBills=true`），用于权限隔离与并发竞争演示 |

---

## 8. 本机无 Docker 运行与日常开发指南

### 8.1 Windows 中文用户路径与本机 MySQL 说明

本机未通过 Docker 运行时，依赖宿主机已安装的 **MySQL 8.0.23**（默认位于 `C:\Program Files\MySQL\MySQL Server 8.0`）。
> **重要原因说明**：MySQL 8.0.23 Windows 版底层路径解析会在包含中文字符（例如用户目录 `C:\Users\<中文用户名>\...`）且未开启 Windows 8.3 短路径时截断 `--datadir`。因此本机一键脚本会自动把数据目录隔离创建在纯 ASCII 路径 **`D:\mysql\smart-community-data`**（若仓库目录本身为全 ASCII 则落在 `.tools/local-mysql/data`），既彻底绕开路径 bug，也完全不干扰你本机原有的 Windows `MySQL`/`MySQL80` 全局系统服务，使用独立端口 **`127.0.0.1:3307`**。

### 8.2 一键启动与停止（推荐）

在仓库根目录执行：

```powershell
# 一键启动本机 MySQL (3307) + Spring Boot 后端 (8080) + Vite 前端 (5173)
powershell -ExecutionPolicy Bypass -File scripts/Start-Local.ps1

# 停止以上脚本拉起的全部本机进程（会向 3307 发送优雅关闭，不影响系统服务）
powershell -ExecutionPolicy Bypass -File scripts/Stop-Local.ps1
```

**常用启动模式参数**：
- `-DevRun`：后端改用 `.\mvnw.cmd spring-boot:run` 从源码直接启动（调试修改 Java 后无需手动重新打包 JAR）。
- `-RebuildBackend`：先执行 `mvnw package -DskipTests` 重新打 `community-services-2.0.0.jar` 再启动。
- `-DatabaseOnly` / `-BackendOnly` / `-FrontendOnly`：仅单独启动其中一层（例如你更习惯在 IDEA 里手动点 Run 启动 `CommunityApplication` 调试，可先跑 `-DatabaseOnly`，再开 `-FrontendOnly`）。
- `-MySqlDataDir <路径>`：显式指定 MySQL 数据目录。

### 8.3 本机访问入口与运行产物位置

| 项目 | 位置 / 地址 | 说明 |
|---|---|---|
| **前端访问入口** | `http://localhost:5173` | 浏览器访问入口（Vite 开发服务器，自动把 `/api` 代理至 `8080`） |
| **后端健康与接口文档** | `http://localhost:8080/api/v1/health` / `http://localhost:8080/api-docs` | Spring Boot 原生进程（OpenAPI 文档需先以 `admin` 登录） |
| **本地数据库** | `127.0.0.1:3307`（库名 `community`，账号见 `.env`） | 数据文件存于 `D:\mysql\smart-community-data` |
| **本地附件目录** | `<仓库根目录>/uploads` | 由环境变量 `UPLOAD_DIR` 指定 |
| **日志与 PID 文件** | `<仓库根目录>/.tools/local-run/` | 包含 `mysql.*.log`、`backend.*.log`、`frontend.*.log` 及对应 `.pid` |

### 8.4 外部大模型与日常排查

- `.env` 文件保存了你的模型配置（如 `AI_ENABLED`、`AI_BASE_URL`、`AI_MODEL`、`AI_API_KEY` 等）。`scripts/Start-Local.ps1` 会在启动后端进程前自动加载 `.env` 到当前子进程环境变量中（注意：若直接用 IDEA 启动，需要在 Run Configuration 中配置相应环境变量或 `JAVA_HOME`）。
- **常见排查**：
  1. **Java 版本报错（UnsupportedClassVersionError）**：系统全局 PATH 可能是 JDK 11，必须确保 `JAVA_HOME` 指向 `.tools/jdk21/jdk-21.0.12.1+1`（或本机 JDK 21）。
  2. **接口返回 `403`（CSRF 失效）**：务必通过前端同一域名 `http://localhost:5173` 操作，不要混用 `127.0.0.1` 与 `localhost`（不同主机名的 Session Cookie 隔离）。
  3. **需要清空本机测试数据重来**：先运行 `scripts/Stop-Local.ps1`，删除 `D:\mysql\smart-community-data` 与 `uploads/`，再重新运行 `scripts/Start-Local.ps1` 即可重新跑 Flyway V1–V7 与 DemoData 初始化。

---

## 9. 测试体系与上手代码阅读路线

### 9.1 全层级测试速查

- **后端全量单元测试 + 容器集成测试（70 项，需要 Docker Engine 支持 Testcontainers）**：
  ```powershell
  $env:JAVA_HOME = (Resolve-Path '.tools/jdk21/jdk-21.0.12.1+1').Path
  $env:Path = "$env:JAVA_HOME\bin;$env:Path"
  cd backend; .\mvnw.cmd verify
  ```
- **前端类型检查、单测（20 项）与构建**：
  ```powershell
  cd frontend; npm run typecheck; npm run test -- --run; npm run build
  ```
- **针对当前运行中本地服务的 HTTP 与浏览器回归**：
  ```powershell
  $env:TEST_BASE_URL = 'http://localhost:8080'; node tests/acceptance.mjs
  $env:UI_BASE_URL = 'http://localhost:5173'; node frontend/node_modules/@playwright/test/cli.js test -c tests/playwright.config.mjs
  ```
- **独立模型评测（`tests/eval/run-eval.mjs`）、性能基准（`tests/performance.mjs`）、备份恢复演练（`tests/backup-verify-v2.mjs`）**：详见 [v2.0.0 综合验收报告](test-report-v2.0.md) 与 [README.md](../README.md)。

### 9.2 推荐源码阅读顺序（5 步掌握全项目）

如果你打算从零开始快速看懂代码，建议按以下顺序直接点开文件阅读：

1. **第 1 站（启动与鉴权底座）**：
   - [CommunityApplication.java](../backend/src/main/java/com/community/CommunityApplication.java) → [SecurityConfig.java](../backend/src/main/java/com/community/auth/SecurityConfig.java) → [AuthController.java](../backend/src/main/java/com/community/auth/AuthController.java) → [Actor.java](../backend/src/main/java/com/community/auth/Actor.java) → [Access.java](../backend/src/main/java/com/community/auth/Access.java)
2. **第 2 站（公共 SQL 与规范工具）**：
   - [Db.java](../backend/src/main/java/com/community/persistence/Db.java) → [Input.java](../backend/src/main/java/com/community/common/Input.java) → [Errors.java](../backend/src/main/java/com/community/common/Errors.java) → [V1__schema.sql](../backend/src/main/resources/db/migration/V1__schema.sql) ~ [V7__knowledge_rebuild_requests.sql](../backend/src/main/resources/db/migration/V7__knowledge_rebuild_requests.sql)
3. **第 3 站（最核心的并发与状态机业务）**：
   - 报修与派单：[RepairService.java](../backend/src/main/java/com/community/repair/RepairService.java) → [AutoAssignment.java](../backend/src/main/java/com/community/repair/AutoAssignment.java) → [RepairClassifier.java](../backend/src/main/java/com/community/repair/RepairClassifier.java)
   - 财务与账单：[BillingService.java](../backend/src/main/java/com/community/billing/BillingService.java)
   - 预约与候补：[ReservationService.java](../backend/src/main/java/com/community/reservation/ReservationService.java)
   - 巡检闭环与待办：[InspectionService.java](../backend/src/main/java/com/community/operations/InspectionService.java) → [OperationsService.java](../backend/src/main/java/com/community/operations/OperationsService.java)
4. **第 4 站（智能助手与版本化检索）**：
   - [AssistantService.java](../backend/src/main/java/com/community/assistant/AssistantService.java) → [DraftService.java](../backend/src/main/java/com/community/assistant/DraftService.java) → [IntentParser.java](../backend/src/main/java/com/community/assistant/IntentParser.java) → [KnowledgeRetrieval.java](../backend/src/main/java/com/community/knowledge/KnowledgeRetrieval.java) → [ModelClient.java](../backend/src/main/java/com/community/knowledge/ModelClient.java)
5. **第 5 站（前端骨架与代表视图）**：
   - [main.ts](../frontend/src/main.ts) → [api.ts](../frontend/src/api.ts) → [stores/auth.ts](../frontend/src/stores/auth.ts) → [router.ts](../frontend/src/router.ts) → [App.vue](../frontend/src/App.vue) → [AssistantHubView.vue](../frontend/src/views/AssistantHubView.vue)
