# 备份与恢复

## 1. 备份范围

需要同时保存 MySQL 数据库与上传图片。只有 SQL 会使恢复后的工单引用不存在的附件；只有图片则缺少归属关系。二期家庭关系、账单明细/调整/凭据、巡检、预约、会话草稿、知识版本/分段和报告快照均在 MySQL 内。代码和数据库迁移由 Git 保存，`.env` 与模型密钥应单独加密保管，不能放入代码仓库。

可选 Qdrant 是派生索引，不是业务事实存储。当前脚本**不备份 `qdrant_data` 卷**；恢复 MySQL 和附件后可重新生成向量。无需为了恢复基础办理强制提供外部模型密钥。

脚本把备份写入项目 `backups/时间戳/`，包含：

```text
database.sql      MySQL 逻辑备份，含业务表和 Flyway 历史
uploads/          附件文件
manifest.json     时间、Git 提交及目录信息，不含凭据
```

备份包含用户资料和业务记录，按数据库同等权限保管。备份目录应被 `.gitignore` 忽略，并复制到另一块磁盘或受控存储。

## 2. 创建一致备份

在仓库根目录执行：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/Backup-Platform.ps1
```

指定备份位置：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/Backup-Platform.ps1 -OutputDirectory 'D:\CommunityBackups'
```

脚本短暂停止正在运行的前后端服务，MySQL 保持运行；使用 `mysqldump --single-transaction` 导出数据库并复制附件，最后恢复原先运行的服务。应在短暂停机可接受的时间执行。终端出现“备份完成”且存在 `manifest.json` 才视为完整备份。

SQL 在容器内部写入文件，再使用 `docker compose cp` 复制，避免 Windows PowerShell 的文本管道改变 SQL 中文编码。脚本不会删除既有备份，也不会删除数据库或卷。

后端容器不存在时脚本会中止，因为附件卷可能仍包含文件；先运行 `docker compose create backend`，再重新执行备份。

## 3. 在独立项目恢复

恢复脚本默认建立新项目 `smart-community-restore`，不覆盖当前平台。若目标已有容器或持久化卷会拒绝运行，需要另选全新的项目名。

```powershell
powershell -ExecutionPolicy Bypass -File scripts/Restore-Platform.ps1 -BackupDirectory '.\backups\20260906-120000-000'
```

请替换为真实备份目录。默认恢复端口为 MySQL 13307、后端 18080、Web 18088。打开 `http://localhost:18088` 验证。重复演练可以指定新名称和空闲端口：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/Restore-Platform.ps1 -BackupDirectory 'D:\CommunityBackups\实际目录' -TargetProject 'community-restore-second' -MysqlPort 13308 -BackendPort 18081 -WebPort 18089
```

脚本创建独立数据库，导入 SQL，构建应用镜像，恢复附件后启动应用。恢复使用当前检出的代码；优先先检出 `manifest.json` 对应提交，在独立工作目录操作，避免意外应用更新的迁移。

如果恢复中途失败，保留目标容器与卷用于排查；脚本不会自动销毁现场。下次恢复选择新的项目名，或由维护者在明确核对目标后手动处理。

## 4. 验证清单

1. 使用原账号登录，确认用户和房屋关系恢复。
2. 对比备份前后的工单、投诉和有效报名数量。
3. 打开最近工单，核对处理时间线和评价。
4. 打开已备份的附件，并提交一张新的测试图片，确认目录既可读也可写。
5. 问答检索已发布知识，确认 FULLTEXT 索引可用。
6. 记录测试时间、备份时间、Git 提交、恢复项目名和结果。
7. 二期恢复另核对家庭有效期及账单权限、账单原明细/调整/已复核金额、巡检与维修关联、预约占位/候补和知识当前版本；一期含图工单校验不能代替这些项目。

备份任务只保证生成文件，恢复演练才证明这些文件可用于恢复。报告未记录完整演练时，不宣称恢复已验证。

仓库提供针对虚构演示环境的可重复验证脚本（先安装前端依赖）。依次运行：

```powershell
# 原平台创建一条含 PNG 附件的验收工单，并保存待核对的记录和文件摘要
node tests/backup-verify.mjs prepare
# 执行第 2、3 节的备份和独立恢复，再等待恢复服务 health 返回 UP
node tests/backup-verify.mjs verify
```

默认原平台地址为 `http://localhost:8088`，恢复地址为 `http://localhost:18088`；需要时通过 `BACKUP_TEST_URL` 覆盖。两步应使用同一工作目录的 `output/acceptance/backup-fixture.json`，核对前不要在恢复库新增工单。脚本校验登录、工单内容与数量、附件关联和图片 SHA-256，一致性结果写入 `output/acceptance/backup-result.json`。

## 5. 重建可选向量索引

1. 先让恢复实例保持 `QDRANT_URL` 为空，完成 MySQL、附件和关键词检索校验。恢复脚本本身不会启用 `vectors` profile。
2. 需要恢复混合检索时，单独准备 Qdrant，配置已验证的 embedding 地址、模型与密钥，再启用向量连接。多套恢复实例在同一主机上运行时，注意默认 6333 端口冲突；可先保持恢复实例仅使用关键词检索。
3. 管理员在知识库逐篇核对发布状态、版本与有效期。向量库丢失时，向 `POST /api/v1/knowledge/{id}/reindex` 提交 `{requestKey:"36位UUID"}`，使用本人的登录会话和 CSRF。同一文档、版本和请求键首次重置全部当前分段，部分 `indexed=true`、部分待建时也会完整重置；网络失败重试必须复用同一请求键，避免清除已经续建的进度。返回 `reset,pending,version,requestKey,message`；新一轮有意重建使用新键。
4. 然后用 `/knowledge/{id}/index` 或等待 `knowledge-index` 后台续建。后台每 60 秒检查，每轮最多两个待处理片段，失败退避。索引已完成的片段不会重复消耗额度。
5. 检查返回的 `indexed`、`mode` 和分段数量，再用已知问题核对真实命中来源。SQL 中恢复出的 `knowledge_chunks.indexed=true` 只记录以前的写入结果，不能证明新 Qdrant 已具备向量。
6. 更换 embedding 模型也应逐篇重新索引。模型名会区分集合；不要把不同模型或维度的向量视为可直接互换。旧版本命中会在返回前经 MySQL 发布状态/版本/有效期筛除。

索引重建会调用配置的 embedding 服务，占用调用次数并可能产生提供方费用。没有密钥或暂不启用向量时，继续使用 MySQL ngram，不能把降级检索报告为真实 embedding 恢复验证。

## 6. 后续维护

维护恢复项目时保留相同项目名及端口变量，例如：

```powershell
$env:MYSQL_PORT = '13307'
$env:BACKEND_PORT = '18080'
$env:WEB_PORT = '18088'
docker compose -p smart-community-restore ps
docker compose -p smart-community-restore logs --tail 60 backend
docker compose -p smart-community-restore stop
```

课程建议在每次结构升级前备份，并对每个交付阶段分别记录独立恢复演练。v1.0.0 已有演练证据不能直接替代 V2—V7 迁移后新增业务的恢复验收。实际部署的备份频率和保存周期由数据更新量决定，不能只保存在原数据库所在磁盘。
