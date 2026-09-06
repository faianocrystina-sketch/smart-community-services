# 二期家庭、账单与岗位接口契约

沿用 `/api/v1`、Session 与 CSRF。新增列表返回 `{items:[],total:number,page:number,size:number}`，`page` 从 1 开始、`size` 默认 20 最大 100；旧列表响应不变。错误仍为 `{message}`。日期 `YYYY-MM-DD`，时间为北京时间 `YYYY-MM-DDTHH:mm:ss`。**金额、单价、数量及差额以十进制字符串返回**，后端 BigDecimal 计算。

## 账号与岗位

User 追加 `permissions:string[]`、`canManageBills:boolean`、`householdIdentity:'OWNER'|'TENANT'|'FAMILY'|null`。权限为 `FINANCE`、`INSPECTION`、`RESOURCE`、`DISPATCH`；ADMIN 全权限，STAFF 按组。居民 `houseId/houseLabel` 只反映审核通过且未退出、未到期的家庭关系，`canManageBills` 还须被管理员指定为账单管理成员。

`GET /staff` 允许 ADMIN 和 DISPATCH；POST/PUT 仍仅 ADMIN。工作人员读写对象增加 `permissions:string[]`。旧请求新建时省略权限默认 INSPECTION，更新省略保留既有权限；调度权限 DISPATCH 必须显式授予。共享 Java 服务 `com.community.auth.Access.require(String permission)` 返回当前用户；`has(Map<String,Object> user,String permission)` 判断授权。

## 家庭中心

- `GET /households/current` -> `{membership:Member|null,members:Member[],invitations:Invitation[],applications:Member[]}`。居民查看当前家庭、本人历史申请、自己收到及本人在当前家庭发出的邀请；无有效家庭也可看邀请和申请。
- `GET /households/members?page=1&size=20&status=&houseId=` ADMIN -> Page<Member>。
- `POST /households/applications` RESIDENT `{houseId,identity,expiresAt?:string|null}` -> Member；仅无有效房屋及无待审核申请者可申请。
- `POST /households/invitations` 有效 OWNER 居民 `{username,identity,expiresAt?:string|null}` -> Invitation；邀请7天有效，不能直接赋予账单管理权。
- `POST /households/invitations/{id}/respond` 受邀居民 `{accept:boolean}` -> Invitation；接受后生成 PENDING 家庭申请，仍须审核。
- `POST /households/members/{id}/review` ADMIN `{approved:boolean,reason:string,canManageBills:boolean,expiresAt?:string|null}` -> Member；拒绝须说明原因。
- `PUT /households/members/{id}` ADMIN `{identity,canManageBills:boolean,expiresAt:string|null,reason:string}` -> Member；只变更有效成员，写入审计记录。
- `POST /households/members/{id}/leave` 本人或 ADMIN `{reason:string}` -> Member。退出立即失权，保留历史。
- `GET /households/members/{id}/history` 本人、当前同房屋有效成员或 ADMIN -> History[]。

Member: `{id,userId,displayName,username,houseId,houseLabel,identity:'OWNER'|'TENANT'|'FAMILY',status:'PENDING'|'ACTIVE'|'REJECTED'|'LEFT'|'EXPIRED',canManageBills:boolean,expiresAt:string|null,reason:string,createdAt,reviewedAt:string|null}`。到期关系读为 EXPIRED；每人最多一个有效家庭、一个待审核申请。History `{id,actorName,action,note,createdAt}`。

Invitation: `{id,houseId,houseLabel,inviterId,inviterName,inviteeId,inviteeName,identity,memberExpiresAt:string|null,expiresAt,status:'PENDING'|'ACCEPTED'|'DECLINED'|'EXPIRED',memberId:number|null,createdAt}`。过期邀请不能接受。

v1 房屋认证接口继续可用，审核通过同步建立 OWNER 家庭成员并开放账单管理；原有已认证居民迁移保留同等能力。新家庭邀请必须经过管理员明确审核账单权限。

## 收费规则与批次（FINANCE 或 ADMIN）

- `GET /billing/rules?page=1&size=20&status=` -> Page<FeeRule>。
- `POST /billing/rules` `{code,name,unit,unitPrice:string,quantity:string,description,status:'DRAFT'|'APPROVED'|'DISABLED'}` -> FeeRule。
- `PUT /billing/rules/{id}` 同上（code不可变）-> FeeRule；每次变更递增 version，不影响已发布账单快照。
- `POST /billing/batches/preview` `{period:'YYYY-MM',houseIds:number[],ruleIds:number[],dueDate:'YYYY-MM-DD'}` -> BatchDetail；后端使用 APPROVED 规则计算预览并保存，返回已收费项目与拟新增项目的差异。
- `GET /billing/batches?page=1&size=20` -> Page<Batch>；`GET /billing/batches/{id}` -> BatchDetail。
- `POST /billing/batches/{id}/publish` `{}` -> BatchDetail；只发布预览快照，规则已变更或拟生成项目已被其他批次发布则409，需要重新预览。相同批次重复发布返回既有结果，不重复生成。

FeeRule: `{id,code,name,unit,unitPrice,quantity,description,status,version,createdAt}`。
Batch: `{id,period,dueDate,status:'PREVIEW'|'PUBLISHED',newItemCount,duplicateItemCount,totalAmount,createdAt,publishedAt:string|null}`。
BatchDetail extends Batch `{lines:BatchLine[],bills:Bill[]}`。
BatchLine: `{id,houseId,houseLabel,ruleId,ruleCode,ruleName,ruleVersion,unit,unitPrice,quantity,amount,description,duplicate:boolean,existingBillId:number|null}`。

每条金额为 `unitPrice × quantity` 四舍五入至分。按房屋归并本批次的新项目建立账单；数据库对房屋+账期+收费规则防重。已存在项目显示为重复并排除预览合计，不修改原账单。

## 账单查询与异议

- `GET /bills?page=1&size=20&period=&status=&houseId=` -> Page<Bill>；财务按筛选，居民仅有账单权限的有效家庭。
- `GET /bills/{id}` -> BillDetail，同样实时校验家庭身份。
- `GET /bills/{id}/compare?previousBillId=` -> `{billId,previousBillId:number|null,currentPeriod,previousPeriod:string|null,currentAmount,previousAmount,difference,items:[{ruleCode,ruleName,currentAmount,previousAmount,difference}]}`。未指定时自动选同房屋上一账期账单；当前/对比账单都需授权。供助手解释使用，金额来自后端。
- `POST /bills/{id}/disputes` 有账单权限居民 `{content:string}` -> Dispute；每账单最多一个待回复异议。
- `POST /billing/disputes/{id}/reply` FINANCE `{reply:string}` -> Dispute。
- `GET /billing/disputes?page=1&size=20&status=` FINANCE -> Page<Dispute>。

Bill: `{id,batchId,houseId,houseLabel,period,dueDate,status:'PUBLISHED'|'SETTLED',originalAmount,totalAmount,paidAmount,outstandingAmount,createdAt}`。
BillDetail extends Bill `{items:BillItem[],adjustments:Adjustment[],payments:Payment[],disputes:Dispute[]}`。
BillItem `{id,ruleId,ruleCode,ruleName,ruleVersion,unit,unitPrice,quantity,amount,description}`。
Dispute `{id,billId,residentId,residentName,content,status:'PENDING'|'REPLIED',reply:string|null,createdAt,repliedAt:string|null}`。

## 调整、线下登记与复核（FINANCE 或 ADMIN）

- `POST /bills/{id}/adjustments` `{amount:string,reason:string}` -> BillDetail。amount为带正负号的金额差额，原明细不改。存在待回复异议时须先回复，已结清账单须先冲正收款；调整后总额不得小于已复核收款，不得为负。
- `POST /bills/{id}/payments` `{reference:string,amount:string,method:'CASH'|'BANK_TRANSFER'|'OTHER',receivedAt:string,note:string}` -> Payment。仅登记线下凭据，不产生线上支付；reference全局唯一，重复凭据409。
- `GET /billing/payments?page=1&size=20&status=` -> Page<Payment>。
- `POST /billing/payments/{id}/review` `{approved:boolean,reason:string}` -> Payment；必须由不同于登记人的财务/管理员复核。批准才计入paidAmount并按余额结清，重复同意已批准记录幂等，其他非法状态409。不得超额入账，有待回复异议先回复。
- `POST /bills/{id}/reversals` `{paymentId:number,reason:string}` -> BillDetail。对已复核线下登记冲正，保留原登记及复核信息并新增冲正记录，余额重新核对；重复冲正幂等。

Adjustment `{id,kind:'CHARGE'|'PAYMENT_REVERSAL',amount,reason,actorName,paymentId:number|null,createdAt}`；冲正kind的amount表示撤销的收款金额，不是收费差额。
Payment `{id,billId,reference,amount,method,receivedAt,note,status:'PENDING'|'APPROVED'|'REJECTED'|'REVERSED',registeredBy,registeredByName,reviewedBy:number|null,reviewedByName:string|null,reason,createdAt,reviewedAt:string|null}`。

演示新增 `finance / Community123!`（财务STAFF）。`admin` 与 `finance` 可演示登记/独立复核；所有金额与线下凭据为虚构演示数据，界面标为线下登记。
