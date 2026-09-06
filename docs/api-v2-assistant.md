# 二期智能接口契约

前缀 /api/v1，原 Session/CSRF。日期 Asia/Shanghai。以下为实现约定，最终验收见测试报告。

- GET /assistant/capabilities -> `{text:{configured,model},vision:{configured,model},embedding:{configured,model},vector:{configured},maxImages:3}`。configured仅表示配置，真实验证由管理员触发。
- POST /assistant/providers/test 管理员 `{kind:'text'|'vision'|'embedding'}` -> `{success,mode,reason,model,latencyMs}`，不会回传密钥。
- GET /assistant/conversations -> `{id,title,createdAt,updatedAt}[]`，仅本人。
- GET /assistant/conversations/{id} -> `{id,title,messages:[{id,role,content,result,createdAt}]}`，result为助手结构化回复或null。
- POST /assistant/messages `{sessionId?:number,message:string,attachmentIds?:number[],consent?:boolean}` -> `{sessionId,reply,mode:'MODEL'|'VISION_MODEL'|'RULES'|'RETRIEVAL'|'NO_RESULT',intent,missingFields:string[],sources:[],options:[],draft:null|Draft,context:{}}`。有图片/个人账单资料发模型时consent需true，否则只展示本地规则查询并解释。所有图片必须本人上传，最多3张。
- options 每项 `{label,description,kind:'REPAIR'|'RESERVATION'|'BILL_DISPUTE',payload:{...}}`；点击选项调用下面draft接口。
- POST /assistant/drafts `{sessionId?:number,kind,payload}` -> Draft `{id,kind,payload,version,status:'PENDING'|'CONFIRMED',expiresAt,result:null|object}`。payload只接收白名单字段，后端校验。REPAIR字段沿用报修创建，RESERVATION沿用预约创建（resourceId,slotIds,people,purpose，事由必填），BILL_DISPUTE `{billId,content}`。预约草稿额外返回真实资源名称和起止时间 display。
- GET /assistant/drafts/{id} -> Draft。POST /assistant/drafts/{id}/confirm `{version:number}` -> Draft（CONFIRMED且result为业务真实结果）。重复确认幂等，过期/失去权限/资源冲突拒绝；用户更改参数需创建新草稿。
- POST /assistant/feedback `{sessionId,messageId,helpful:boolean,comment?:string}` -> `{message}`。
- GET /assistant/runs?page=1&size=20 管理员 -> `{items,total,page,size}`，脱敏purpose/model/mode/reason/latencyMs/inputTokens/outputTokens/createdAt，无提示词和密钥。

知识接口继续 /knowledge GET/POST/PUT/{id}，新增字段 `{version,scope,validFrom,validUntil,updatedAt}`，创建/编辑字段scope默认为全社区、日期可空。GET /knowledge/{id}/revisions 管理员 -> 历史数组；GET /knowledge/{id}/chunks -> 已授权的当前版本原文片段。POST /knowledge/{id}/index 管理员 -> `{indexed,mode,message}`；POST /knowledge/import 管理员multipart file(.txt/.md，UTF8 <=1MB) -> 新知识草稿。POST /assistant/ask 保持旧用法兼容，有效期和混合检索生效。

GET /operations/reports 管理员 -> report[] `{id,title,periodStart,periodEnd,status:'DRAFT'|'PUBLISHED',content,metrics,mode,createdAt}`。
POST /operations/reports 管理员 `{periodStart:'YYYY-MM-DD',periodEnd:'YYYY-MM-DD'}` -> report，后端计算指标再尝试模型总结；PUT /operations/reports/{id} `{title,content}` -> report；POST /operations/reports/{id}/publish -> report。GET /operations/reports/{id} 管理员或已发布时工作人员 -> report（含sourceLinks）。

普通助手查询和预约选项可在未配置模型时以RULES模式使用；图像内容未经视觉模型实际识别时不得展示“已识别”。界面区分模型建议和服务端真实查询结果。金额、名额、角色和业务编号不可取自未经核对的模型文本。
