# 二期运维与预约接口契约

基址 `/api/v1`，沿用 Session/CSRF、camelCase JSON。时间为 Asia/Shanghai 的 ISO 本地时间。列表新增接口统一 `{items,total,page,size}`（page 从 1 起，size 默认 20、最大 100）；前端使用独立详情查询。错误 `{message}`，401/403/404/409/400。

## 设施与巡检

- `GET /assets?q=&page=&size=`：所有登录用户可见公开台账；返回 id,code,name,category,location,status,description。类别 PLUMBING/FACILITY/ENVIRONMENT/OTHER，状态 ACTIVE/MAINTENANCE/RETIRED。
- `GET /assets/{id}`：设施详情含 inspections、repairs（居民仅自己的工单）、公开 incidents。
- `POST /assets`、`PUT /assets/{id}`（INSPECTION）：`{code,name,category,location,status,description}`。
- `GET /inspections/templates`（INSPECTION）返回数组；`POST /inspections/templates`：`{name,items:[{label,requiredPhoto:boolean}]}`。模板不可覆盖历史，修改时新建。
- `GET /inspections/assignees`（INSPECTION）：启用且有巡检岗位的 `{id,displayName}` 数组。
- `GET /inspections/plans`（INSPECTION）返回数组；`POST /inspections/plans`：`{name,assetId,templateId,assigneeId,startDate:'yyyy-MM-dd',intervalDays:1..365}`；`POST /inspections/plans/{id}/toggle {enabled}`。
- `POST /inspections/generate {throughDate?:'yyyy-MM-dd'}`（INSPECTION）：幂等生成截至今日（可补过去、不能生成未来）周期任务，返回 `{generated}`。
- `GET /inspections/tasks?status=&page=&size=`（INSPECTION）：管理员看全部、巡检员看本人。状态 PENDING/COMPLETED/SKIPPED，kind ROUTINE/RECHECK。
- 任务日期为 `cycleDate`（yyyy-MM-dd）；负责人 `assigneeId,assigneeName`；值班列表 `id` 是工作人员用户 ID。
- `GET /inspections/tasks/{id}` 含 items 数组（itemIndex,label,requiredPhoto），results（outcome NORMAL/ABNORMAL、note、repairId、attachments）。
- `POST /inspections/tasks/{id}/submit {results:[{itemIndex:0,outcome:'NORMAL'|'ABNORMAL',note,attachmentIds:[]}]}`：一次完整提交；每个异常只建一条工单；重复提交直接返回已有结果。异常必须写说明，requiredPhoto 或异常要求至少一图。
- `POST /inspections/tasks/{id}/skip {reason}`：仅待检可跳过，重复跳过不覆盖理由。
- `/attachments` 上传扩展支持 INSPECTION 工作人员；附件在绑定到巡检后仅负责人及 INSPECTION 管理权限可访问。维修附件仍遵守原归属授权。

## 资源预约

- `GET /resources?q=&date=&people=&page=&size=`：登录可见。people 表示场地可容纳总人数，不表示占用预约名额。
- `POST /resources`、`PUT /resources/{id}`（RESOURCE）：`{name,location,description,peopleCapacity:12,slotMinutes:30|60,capacity:1,openTime:'08:00',closeTime:'20:00',enabled:true}`。capacity 为每时段可预约组数；已有未来日历时禁止更改时段规则及容量。
- `GET /resources/{id}/slots?date=yyyy-MM-dd`：返回数组 id,resourceId,startsAt,endsAt,capacity,occupied,available,status(OPEN/CLOSED),closeReason。
- `GET /resources/available?date=yyyy-MM-dd&people=12&q=`：返回数组资源对象含 slots（仅未来可用时段），助手可调用相同服务。
- `POST /resources/{id}/close {slotIds:[...],reason}`（RESOURCE）：slotIds 非空关闭指定时段，省略则停用整资源并取消所有未来预订；通知预约人、候补及活动报名者。重复关闭不重复释放。
- `GET /reservations?page=&size=&status=`：居民本人，RESOURCE 岗位/管理员全部，含资源名称、时段列表。
- `POST /reservations {resourceId,slotIds:[1,2],people:12,purpose}`：认证居民预约，相同时间不能重复本人预约；连续最多 8 个时段整体事务。返回详情 id,status,slots。
- `GET /reservations/{id}`；`POST /reservations/{id}/cancel {}`：本人或 RESOURCE，开始前取消；`POST /reservations/{id}/checkin {}`：RESOURCE 在预约开始前 30 分钟至结束前签到。状态 CONFIRMED/CHECKED_IN/CANCELLED/CLOSED。
- `GET /reservations/waitlist`：本人候补数组；`POST /reservations/waitlist {resourceId,slotIds,people,purpose}`：仅满额时申请，FIFO；`POST /reservations/waitlist/{id}/confirm {}`：临时占位 15 分钟内确认；`POST /reservations/waitlist/{id}/cancel {}`。状态 WAITING/OFFERED/CONFIRMED/EXPIRED/CANCELLED/CLOSED，expiresAt 临时占位期限。前台轮询列表会触发安全到期检查，后台亦定时执行。
- 活动原 POST/PUT 新增可选 `resourceId,slotIds`，发布时独占相关资源时段，日期必须完全覆盖活动时间；取消释放同一日历并递补。

## 事件、时限、投诉和待办

- 原 POST /repairs 可选 `assetId`；返回新增 source(RESIDENT/INSPECTION),assetId,priority(NORMAL/URGENT),dueAt,pausedAt,pausedSeconds。工单详情含暂停记录和自然/工作时段耗时（工作时段每日 08:00—18:00，扣除暂停）。
- `GET /operations/incidents?page=&size=`：居民只看已公开摘要；DISPATCH 看全部。
- `POST /operations/incidents {title,summary,assetId?,publicVisible:boolean,repairIds:[]}`（DISPATCH）；`POST /operations/incidents/{id}/link {repairIds:[]}`；`POST /operations/incidents/{id}/close {result}`，保留每户工单。
- `GET /repairs/{id}/similar`（DISPATCH）：按配置时间窗选择最多 200 条近期记录，结合设施、位置与本地字词余弦匹配，返回最多 20 条候选数组 `{id,title,reason,mode:'RULES',similarity,...}`。默认不调用外部模型、不自动归并。
- `POST /repairs/{id}/similar {consent:true}`（DISPATCH）：明确同意本次发送当前工单和最多两条候选的必要标题/说明后，可使用已配置 embedding 模型重排；最多三次向量调用，返回同形数组且 `mode:'EMBEDDING'`。不发送账号/电话字段，不写入公共知识向量库。未配置或失败回退 RULES。相似度不是诊断准确率；候选时间窗、数量和字词筛选会影响召回，未经过固定评测集验证。
- `POST /repairs/{id}/priority {priority:'NORMAL'|'URGENT',reason}`（DISPATCH）；`POST /repairs/{id}/pause {reason}`、`POST /repairs/{id}/resume {reason}`（处理人或 DISPATCH）。暂停禁止开始/完成操作，必须先恢复。
- `GET /operations/duty`、`PUT /operations/duty/{staffId} {serviceArea:'*'|'1 号楼',startsAt:'08:00',endsAt:'18:00',enabled:true}`（DISPATCH）；空白规则兼容原人员全天服务；有规则时自动派单过滤值班/区域，人工指定不合适者拒绝。
- `GET /complaints/{id}/records`：投诉居民与管理员；`POST /complaints/{id}/supplement {content,attachmentIds:[]}`：居民补充；`POST /complaints/{id}/message {content}`：管理员过程回复；`POST /complaints/{id}/followup {content,satisfied:boolean}`：本人在 CLOSED 后一次回访。原 accept/reply 保持兼容，结案回复也纳入记录。
- `GET /operations/todos`：按当前权限返回数组 `{type,id,title,dueAt,status,url}`，含工单、巡检、预约待确认、超时预警及财务待办。
- `GET /operations/alerts?page=&size=&status=`（INSPECTION/DISPATCH/管理员）；`POST /operations/alerts/refresh {}` 幂等计算工单超时、设施重复问题及漏检；`POST /operations/alerts/{id}/close {result}` 关闭留痕。
- `/operations/reports` 由 AI/周报模块实现。

运维阈值通过 `app.operations.repeat-window-days`（默认 30）、`repeat-threshold`（默认 3）、`overdue-grace-minutes`（默认 0）、`missed-grace-days`（默认 0）配置。每条预警在 evidence 和 thresholdValue 保存触发时实际规则；`GET /operations/rules`（DISPATCH）查看当前值。自动派单的归一化权重与版本由独立 DispatchPolicy 配置并写入 assignmentReason 和流转记录。

知识检索来源新增 `fragments`（实际命中原文段落）与 `excerpt`（相关段落文字），全文与向量检索都优先保留相关段落，完整 content 保留供查阅。向量自动任务只有在 AI/embedding/Qdrant 均配置时启用，`app.ai.index-scheduler-enabled=false` 可关闭；通过 BackgroundJobs 持久化失败并退避，每次最多处理两条待建分段。`POST /knowledge/{id}/index` 继续进度；Qdrant 丢失恢复后管理员调用 `POST /knowledge/{id}/reindex {requestKey:UUID}` 重置当前版本全部片段（包括部分已索引状态），之后继续索引或等待后台。同一文档版本与 requestKey 唯一，重复请求保留续建进度；HTTP 失败重试须复用同一个 requestKey。

所有定时任务采用数据库唯一键和行锁；不会声称规则预警为机器学习预测。
