# 二期智能接口契约

前缀 /api/v1，原 Session/CSRF。日期 Asia/Shanghai。以下为实现约定，实际验收见 [v1.3.0 测试报告](test-report-v1.3.md)。

- GET /assistant/capabilities -> `{text:{configured,model},vision:{configured,model},embedding:{configured,model},vector:{configured},maxImages:3}`。configured仅表示配置，真实验证由管理员触发。
- POST /assistant/providers/test 管理员 `{kind:'text'|'vision'|'embedding'}` -> `{success,mode,reason,model,latencyMs}`，不会回传密钥。
- GET /assistant/conversations -> `{id,title,createdAt,updatedAt}[]`，仅本人。
- GET /assistant/conversations/{id} -> `{id,title,messages:[{id,role,content,result,createdAt}]}`，result为助手结构化回复或null。
- POST /assistant/messages `{sessionId?:number,message:string,attachmentIds?:number[],consent?:boolean}` -> `{sessionId,reply,mode:'MODEL'|'VISION_MODEL'|'RULES'|'RETRIEVAL'|'NO_RESULT',intent,missingFields:string[],sources:[],options:[],draft:null|Draft,context:{}}`。有图片/个人账单资料发模型时consent需true，否则只展示本地规则查询并解释。所有图片必须本人上传，最多3张。
- options 每项 `{label,description,kind:'REPAIR'|'RESERVATION'|'BILL_DISPUTE',payload:{...}}`；点击选项调用下面draft接口。
- POST /assistant/drafts `{sessionId?:number,kind,payload}` -> Draft `{id,kind,payload,version,status:'PENDING'|'CONFIRMED',expiresAt,result:null|object}`。payload只接收白名单字段，后端校验。REPAIR字段沿用报修创建，RESERVATION沿用预约创建（resourceId,slotIds,people,purpose，事由必填），BILL_DISPUTE `{billId,content}`。预约草稿额外返回真实资源名称和起止时间 display。
- GET /assistant/drafts/{id} -> Draft。POST /assistant/drafts/{id}/confirm `{version:number}` -> Draft（CONFIRMED且result为业务真实结果）。重复确认幂等，过期/失去权限/资源冲突拒绝；用户更改参数需创建新草稿。
- POST /assistant/feedback `{sessionId,messageId,helpful:boolean,comment?:string}` -> `{message}`。
- GET /assistant/runs?page=1&size=20 管理员 -> `{items,total,page,size}`，page 1—100000、size 1—100；记录 purpose/model/mode/reason/latencyMs/inputTokens/outputTokens/createdAt，无提示词和密钥。会话列表与会话内消息目前分别最多100/200条，返回数组，不是分页对象。

知识接口继续 /knowledge GET/POST/PUT/{id}，新增字段 `{version,scope,validFrom,validUntil,updatedAt}`，创建/编辑字段scope默认为全社区、日期可空。GET /knowledge/{id}/revisions 管理员 -> 历史数组；GET /knowledge/{id}/chunks -> 已授权的当前版本原文片段。POST /knowledge/import 管理员multipart file(.txt/.md，UTF8 <=1MB、20000字符) -> 新知识草稿。POST /assistant/ask 保持旧用法兼容，有效期和混合检索生效；sources 新增真实相关段落 `fragments` 和 `excerpt`，保留完整 content。

- POST /knowledge/{id}/index 管理员 -> `{indexed,mode,message}`；每次最多尝试两个未完成片段，同模型已完成片段跳过。配置可用时后台 knowledge-index 每60秒检查待建片段，每轮最多两个，失败退避；app.ai.index-scheduler-enabled=false可禁用定时触发。
- POST /knowledge/{id}/reindex 管理员 `{requestKey:"36位UUID"}` -> `{reset,pending,version,requestKey,message}`；用于向量库丢失后的恢复重建。同文档、版本及请求键首次重置全部当前分段，包括部分已索引状态；重复同键返回当前进度，不重置已续建片段。网络失败重试复用同键，新一轮有意重建使用新键。随后调用/index或等待后台；接口重置成功不表示向量已经全部重建。

GET /operations/reports 管理员 -> 最多100条报告摘要数组 `{id,title,periodStart,periodEnd,status:'DRAFT'|'PUBLISHED',mode,createdAt,publishedAt}`，列表不含正文和指标。
POST /operations/reports 管理员 `{periodStart:'YYYY-MM-DD',periodEnd:'YYYY-MM-DD'}` -> ReportDetail，后端计算指标再尝试模型总结；PUT /operations/reports/{id} `{title,content}` -> ReportDetail；POST /operations/reports/{id}/publish -> ReportDetail。GET /operations/reports/{id} 管理员或已发布时工作人员 -> ReportDetail，含 `content,metrics,sourceLinks`，不返回原始sourceJson。

GET /operations/reports/{id}/sources?metric=repairsCreated&page=1&size=20 管理员 -> `{items,total,page,size}`；page从1起、size 1—100。metric仅允许 `repairsCreated`、`repairsCompleted`、`inspectionsCompleted`、`reservationsCreated`、`billsPublished`、`openAlertsAtGeneration`。返回报告生成时的冻结记录快照，后续业务变化不改写该报告依据；工作人员能读已发布摘要及正文，不能调用原始来源接口。

普通助手查询和预约选项可在未配置模型时以RULES模式使用；图像内容未经视觉模型实际识别时不得展示“已识别”。界面区分模型建议和服务端真实查询结果。金额、名额、角色和业务编号不可取自未经核对的模型文本。
