# 系统设计说明

## 1. 架构与技术选型

系统采用前后端分离的单体架构。Nginx 提供 Vue 生产资源，并把 `/api` 转发给 Spring Boot。同源访问使 Session Cookie 和 CSRF Token 的生命周期可统一管理。

```mermaid
flowchart LR
    R[居民浏览器] --> N[Nginx / Vue 3]
    S[工作人员浏览器] --> N
    A[管理员浏览器] --> N
    N -->|/api/v1| B[Spring Boot + Spring Security]
    B --> D[(MySQL 8.4)]
    B --> F[持久化附件目录]
    B -->|可选 / 15秒超时| M[外部模型服务]
    B -->|知识检索| D
```

| 部分 | 实现 |
|---|---|
| 前端 | Vue 3、TypeScript、Vite、Vue Router、Pinia、Element Plus、Axios、ECharts |
| 后端 | JDK 21、Spring Boot 4.1.1、Spring MVC、Bean Validation、Spring Security |
| 持久化 | MyBatis-Plus 3.5.17 的 Boot 4 starter、MySQL 8.4、Flyway |
| 接口文档 | springdoc-openapi 3.1.0 与项目接口契约 |
| 测试与构建 | JUnit、Spring 集成测试、MySQL Testcontainers、Vitest、Playwright、Maven Wrapper、npm |
| 部署 | Docker Compose、Nginx、命名持久化卷 |

后端按账号认证、社区资料、报修、投诉、内容、活动、知识问答、统计与通知划分业务职责。Controller 处理 HTTP 和输入，Service 负责权限、状态与事务，Mapper 负责参数化 SQL 访问。响应不返回密码哈希或磁盘存储路径。

前端以共享应用框架和独立路由组织页面：居民日常操作、工作人员报修工作台、管理员审核和内容维护。用户指定的 `design-taste-frontend` 用于登录入口与社区首页的视觉约束；工作台和管理表格沿用 Element Plus 的产品交互方式，不把营销页布局规则强套到业务表单。

## 2. 数据库关系

```mermaid
erDiagram
    houses ||--o{ users : 当前房屋
    houses ||--o{ bindings : 申请房屋
    users ||--o{ bindings : 提交认证
    users ||--o{ staff_skills : 具备技能
    users ||--o{ repairs : 居民提交
    users o|--o{ repairs : 工作人员处理
    repairs ||--o{ repair_history : 流转历史
    users o|--o{ repair_history : 操作人
    repairs ||--o| repair_ratings : 完成评价
    users ||--o{ attachments : 上传
    repairs o|--o{ attachments : 绑定附件
    users ||--o{ complaints : 提交投诉
    users ||--o{ activity_registrations : 活动报名
    activities ||--o{ activity_registrations : 名额记录
    users ||--o{ notifications : 接收通知
```

公告与知识是独立内容实体。所有业务数据使用 InnoDB 和 `utf8mb4`；时间为数据库 `DATETIME`，应用按 `Asia/Shanghai` 展示。ID 使用自增 `BIGINT`，接口传数字。建表真实来源为 `backend/src/main/resources/db/migration/V1__schema.sql`；后续变更新增迁移。

## 3. 数据字典

### 3.1 账号和社区资料

| 表 | 字段与类型 | 约束和含义 |
|---|---|---|
| `houses` | `id BIGINT`；`building/unit/room VARCHAR(40)` | 主键；楼栋、单元、房号组合唯一 |
| `users` | `id BIGINT`；`username VARCHAR(40)`；`password_hash VARCHAR(100)` | 主键、唯一用户名、BCrypt 哈希 |
| `users` | `display_name VARCHAR(40)`；`phone VARCHAR(24)`；`role ENUM`；`enabled BOOLEAN` | 展示资料、角色、启用状态；手机号默认空串 |
| `users` | `house_id BIGINT NULL`；`created_at DATETIME` | 房屋外键；单字段保证一名居民最多一套当前房屋 |
| `staff_skills` | `user_id BIGINT`；`category ENUM` | 复合主键；同一工作人员可有多类技能 |
| `bindings` | `id BIGINT`；`user_id/house_id BIGINT` | 申请主键与用户、房屋外键 |
| `bindings` | `status ENUM`；`reason VARCHAR(500)`；`created_at DATETIME` | PENDING/APPROVED/REJECTED；审核说明与提交时间 |

楼栋和单元在本期作为房屋组成字段，无需独立楼栋业务实体。绑定申请保留历史，批准时写入用户当前房屋。审核服务负责锁定相关用户，避免并发批准产生冲突。

### 3.2 报修、附件和投诉

| 表 | 字段与类型 | 约束和含义 |
|---|---|---|
| `repairs` | `id BIGINT`；`title VARCHAR(120)`；`description TEXT`；`location VARCHAR(200)` | 工单内容与问题位置 |
| `repairs` | `category ENUM`；`status ENUM` | 四类报修、六种状态；默认 OTHER/PENDING |
| `repairs` | `resident_id BIGINT`；`assignee_id BIGINT NULL`；`assignment_reason VARCHAR(500)` | 居民、当前工作人员、分类和派单依据 |
| `repairs` | `created_at DATETIME`；`completed_at DATETIME NULL` | 提交与居民确认完成时间 |
| `repair_history` | `id/repair_id BIGINT`；`actor_id BIGINT NULL` | 工单流转；空操作人表示系统事件 |
| `repair_history` | `from_status/to_status VARCHAR(20)`；`note VARCHAR(2000)`；`created_at DATETIME` | 初始事件前状态可空；状态和操作说明 |
| `repair_ratings` | `id/repair_id BIGINT`；`score INT`；`comment VARCHAR(1000)`；`created_at DATETIME` | 工单外键唯一；数据库 CHECK 限制 1 至 5 分 |
| `attachments` | `id/owner_id BIGINT`；`repair_id BIGINT NULL` | 上传者与绑定工单；未绑定附件仍归上传者 |
| `attachments` | `original_name VARCHAR(200)`；`storage_name VARCHAR(100)`；`content_type VARCHAR(40)` | 原名用于展示，随机存储名用于磁盘寻址 |
| `attachments` | `size_bytes BIGINT`；`created_at DATETIME` | 实际字节数与上传时间 |
| `complaints` | `id/resident_id BIGINT`；`title VARCHAR(120)`；`content TEXT` | 投诉居民和内容 |
| `complaints` | `status ENUM`；`reply TEXT NULL`；`created_at/closed_at DATETIME` | PENDING/PROCESSING/CLOSED；回复与办结时间 |

当前投诉只支持一次最终回复，回复字段保存在投诉记录中，未引入多轮对话表。工单记录和附件不使用用户提供的文件名拼接文件路径。

### 3.3 内容、活动和通知

| 表 | 字段与类型 | 约束和含义 |
|---|---|---|
| `announcements` | `id BIGINT`；`title VARCHAR(120)`；`content TEXT`；`pinned BOOLEAN`；`status ENUM`；`created_at DATETIME` | 公告，DRAFT/PUBLISHED/WITHDRAWN |
| `activities` | `id BIGINT`；`title VARCHAR(120)`；`content TEXT`；`location VARCHAR(200)` | 活动基本资料 |
| `activities` | `starts_at/ends_at/registration_deadline DATETIME` | 活动起止、报名截止时间 |
| `activities` | `capacity/registered_count INT`；`status ENUM`；`created_at DATETIME` | DRAFT/PUBLISHED/CANCELLED；CHECK 保证 0≤人数≤容量且容量>0 |
| `activity_registrations` | `id/activity_id/resident_id BIGINT`；`active BOOLEAN`；`created_at DATETIME` | 活动与居民组合唯一；取消后保留记录，重新报名改回有效 |
| `knowledge` | `id BIGINT`；`title VARCHAR(120)`；`keywords VARCHAR(400)`；`content TEXT`；`status ENUM`；`created_at DATETIME` | 发布知识；标题、关键词、内容建立 ngram FULLTEXT 索引 |
| `notifications` | `id/user_id BIGINT`；`title VARCHAR(120)`；`content VARCHAR(2000)`；`is_read BOOLEAN`；`created_at DATETIME` | 按用户读取，已读状态仅允许本人修改 |

### 3.4 索引与事务

报修按居民和创建时间、工作人员和状态、状态和创建时间建立索引。工单历史按工单和 ID 排序。投诉、通知按归属用户和创建时间索引，公告按发布状态、置顶和时间索引。绑定按用户和状态索引。

- 报名事务先 `SELECT ... FOR UPDATE` 锁定活动，再检查截止时间和容量，更新报名行及人数；取消报名执行相同锁顺序。
- 工单流转同时校验原状态和归属，使用状态条件更新，处理历史和通知与修改一同提交。
- 自动派单与提交拆成两个事务：初始持久化成功后再尝试派单，异常时保留待分派记录。
- 居民评价由业务状态校验和 `UNIQUE(repair_id)` 双重保证一次。

管理员取消活动时保留报名历史和当时人数，用于追溯和通知；全局有效报名统计排除已取消活动。

## 4. 接口和安全设计

完整请求和响应见 [接口契约](api-contract.md)。所有业务接口以 `/api/v1` 开头，返回对象或数组，错误为 `{ "message": "中文说明" }`。HTTP 状态区分 400 参数错误、401 未登录、403 无权限、404 不存在和 409 业务状态冲突。

认证流程为：读取 `/auth/csrf`，携带 Token 登录，建立 Session，重新获取 Token，再访问业务 API。登录、退出、表单提交均校验 CSRF。页面刷新时请求 `/auth/me` 恢复身份；不能以本地保存的角色代替服务端授权。

附件通过 multipart 上传，先校验真实图片类型和大小，再生成存储名。只接收 JPEG、PNG、WebP，单张不超过 5 MB；工单至多绑定五张本人未绑定图片。读取附件时验证上传者或关联工单访问权限。上传目录不通过 Nginx 静态公开。

接口列表默认最多 200 条，提供查询词与状态筛选；本期不实现大规模数据导出或复杂分页报表。后续扩大规模时应改为明确的分页响应。

## 5. 智能能力的数据流

```mermaid
sequenceDiagram
    participant U as 用户
    participant B as 后端
    participant D as 已发布知识库
    participant M as 外部模型（可选）
    U->>B: 提交问题
    B->>D: ngram 检索前三条
    D-->>B: 来源与原文
    alt 无来源
        B-->>U: NO_RESULT + 物业咨询提示
    else 模型关闭或无密钥
        B-->>U: RETRIEVAL + 原文摘要 + 来源
    else 模型可用
        B->>M: 问题、来源和只依据资料作答的指令
        alt 15秒内返回且引用有效
            M-->>B: 答案与引用
            B-->>U: MODEL + 答案 + 来源
        else 超时、错误或引用无效
            B-->>U: RETRIEVAL + 原文摘要 + 来源
        end
    end
```

来源合法性检查只能降低错误引用风险，不能证明模型每一句话均得到来源支持，课程测试还需人工核对回答。模型没有业务操作工具，不读取个人报修和投诉数据库。

部署拓扑、备份和升级方法分别见 [部署说明](deployment.md) 与 [备份恢复](backup-restore.md)。
