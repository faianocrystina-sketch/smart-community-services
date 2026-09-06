# 开发接口契约

本文件是前后端协作的稳定契约。全部路径以 `/api/v1` 开头，JSON 直接返回对象或数组（不嵌套 data）。错误 `{message: string}`，配合 400/401/403/404/409。所有时间为 ISO 本地时间字符串，业务时区 Asia/Shanghai。ID 为数字。列表支持服务端 `q`、`status` 筛选，默认返回最多 200 条按时间倒序的记录。

## 认证

- `GET /auth/csrf` -> `{token,headerName}`；前端把 token 存内存并随 POST/PUT/PATCH/DELETE 发送 headerName。登录、注册和退出也带 token；登录/退出后重新获取。
- `POST /auth/login` `{username,password}` -> User；Session Cookie + credentials。
- `POST /auth/register` `{username,password,displayName,phone}` -> `{message}`，注册后去登录。
- `GET /auth/me` -> User；未登录 401。
- `POST /auth/logout` -> `{message}`。
- `PUT /auth/profile` `{displayName,phone}` -> User。
- `PUT /auth/password` `{oldPassword,newPassword}` -> `{message}`。
- User: `{id,username,displayName,phone,role:'RESIDENT'|'STAFF'|'ADMIN',enabled:boolean,houseId:number|null,houseLabel:string|null}`。
- 演示账号：admin / staff / resident / resident2，统一密码 `Community123!`，只在 demo 配置启用。resident 和 resident2 已认证不同房屋；另有新居民须自行注册认证。

## 基础资料和认证

- `GET /houses` -> House[]；登录可读。House `{id,building,unit,room,label}`。
- `POST /houses` admin `{building,unit,room}` -> House。
- `GET /bindings` -> Binding[]；admin 全部，居民本人。Binding `{id,userId,displayName,houseId,houseLabel,status:'PENDING'|'APPROVED'|'REJECTED',reason,createdAt}`。
- `POST /bindings` resident `{houseId}` -> Binding。
- `POST /bindings/{id}/review` admin `{approved:boolean,reason:string}` -> Binding。
- `GET /staff` admin -> Staff[]；`Staff extends User {skills:string[]}`。
- `POST /staff` admin `{username,password,displayName,phone,skills:string[]}` -> Staff。
- `PUT /staff/{id}` admin `{displayName,phone,skills:string[],enabled:boolean}` -> Staff。
- 类别枚举 `PLUMBING` 水电、`FACILITY` 公共设施、`ENVIRONMENT` 环境卫生、`OTHER` 其他。

## 报修

- `GET /repairs` -> Repair[]；admin 全部，staff 当前分派给本人，resident 本人。
- `POST /repairs` verified resident `{title,description,location,attachmentIds:number[]}` -> Repair。
- `GET /repairs/{id}` -> RepairDetail。
- Repair `{id,title,description,location,category,status,residentId,residentName,assigneeId,assigneeName,assignmentReason,createdAt,completedAt}`。
- status `PENDING|ASSIGNED|PROCESSING|CONFIRMING|COMPLETED|CANCELLED`。
- RepairDetail extends Repair `{history:History[],attachments:Attachment[],rating:Rating|null}`。
- History `{id,actorName,fromStatus,toStatus,note,createdAt}`；Rating `{score,comment,createdAt}`。
- `POST /repairs/{id}/assign` admin `{assigneeId,category,reason}`，只能 PENDING/ASSIGNED/PROCESSING。
- `POST /repairs/{id}/start` staff `{}`，ASSIGNED -> PROCESSING。
- `POST /repairs/{id}/resolve` staff `{note}`，PROCESSING -> CONFIRMING。
- `POST /repairs/{id}/confirm` owner `{}`，CONFIRMING -> COMPLETED。
- `POST /repairs/{id}/return` owner `{reason}`，CONFIRMING -> PROCESSING。
- `POST /repairs/{id}/cancel` owner `{}`，PENDING/ASSIGNED -> CANCELLED。
- `POST /repairs/{id}/rate` owner `{score:1..5,comment}`，完成后一次。
- 上述操作返回 RepairDetail。
- `POST /attachments` multipart `file` -> Attachment `{id,name,url}`；最多 5MB，仅真实 JPG/PNG/WebP；附件首先归上传者所有。
- `GET /attachments/{id}` 授权后返回图片。工单创建时最多绑定五个本人未绑定附件。

## 投诉

- `GET /complaints` -> Complaint[]；admin 或居民本人。
- `POST /complaints` verified resident `{title,content}` -> Complaint。
- Complaint `{id,title,content,residentId,residentName,status:'PENDING'|'PROCESSING'|'CLOSED',reply,createdAt,closedAt}`。
- `POST /complaints/{id}/accept` admin `{}` -> Complaint。
- `POST /complaints/{id}/reply` admin `{reply}` -> Complaint；必须 PROCESSING，办结不可更改。

## 公告

- `GET /announcements` -> Announcement[]；admin 含草稿，其余仅 PUBLISHED，置顶优先。
- `GET /announcements/{id}` -> Announcement。
- `POST /announcements` admin `{title,content,pinned:boolean,status:'DRAFT'|'PUBLISHED'|'WITHDRAWN'}` -> Announcement。
- `PUT /announcements/{id}` admin 相同字段 -> Announcement。
- Announcement `{id,title,content,pinned,status,createdAt}`。

## 活动

- `GET /activities` -> Activity[]；admin 全部，居民 PUBLISHED/CANCELLED。
- `GET /activities/{id}` -> Activity。
- `POST /activities` admin `{title,content,location,startsAt,endsAt,registrationDeadline,capacity,status:'DRAFT'|'PUBLISHED'}` -> Activity。
- `PUT /activities/{id}` admin 同上 -> Activity；不能调小至已报名人数以下。
- `POST /activities/{id}/cancel` admin `{}` -> Activity；通知报名者，取消后不再开放。
- `POST /activities/{id}/register` verified resident `{}` -> Activity。
- `POST /activities/{id}/unregister` resident `{}` -> Activity；截止前允许取消，重复操作不改变人数。
- Activity `{id,title,content,location,startsAt,endsAt,registrationDeadline,capacity,registeredCount,status,registered:boolean,createdAt}`。

## 知识与问答

- `GET /knowledge` -> Knowledge[]；admin 所有，其余仅 PUBLISHED。
- `POST /knowledge` admin `{title,keywords,content,status:'DRAFT'|'PUBLISHED'}` -> Knowledge。
- `PUT /knowledge/{id}` admin 同上 -> Knowledge。
- Knowledge `{id,title,keywords,content,status,createdAt}`。
- `POST /assistant/ask` logged in `{question}` -> `{answer,mode:'MODEL'|'RETRIEVAL'|'NO_RESULT',sources:Knowledge[]}`。
- 最多三个来源；模型仅回答知识，不执行操作。配置 AI_ENABLED/AI_BASE_URL/AI_MODEL/AI_API_KEY；默认关闭，OpenAI-compatible chat completions adapter，15秒超时，无效引用回退。MySQL ngram FULLTEXT 检索。

## 通知与统计

- `GET /notifications` -> Notification[]，本人；`{id,title,content,read:boolean,createdAt}`。
- `POST /notifications/{id}/read` `{}` -> `{message}`。
- `GET /statistics` admin -> `{totalRepairs,unfinishedRepairs,averageHours,averageRating,totalRegistrations,categories:[{category,count}],statuses:[{status,count}]}`。
- `GET /health` -> `{status:'UP'}`，公开，不含内部信息。

## 实现原则

状态变化、通知、历史记录和业务修改在数据库事务内；报修先成功持久化，自动派单在独立事务尝试，失败仍保留 PENDING。后端校验角色、认证和数据归属。报名锁活动行防超卖。Flyway MySQL迁移含虚构 demo 数据（程序仅 demo profile 插入账号，BCrypt），测试使用真实 MySQL（Testcontainers）。发布不包含任何真实密钥或个人资料。
