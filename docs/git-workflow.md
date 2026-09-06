# Git 与 GitHub 版本管理

## 1. 仓库约定

一个 Git 仓库管理前后端源码、数据库迁移、测试、部署和文档。GitHub 仓库名称约定为 `smart-community-services`，保持私有。远程地址、PR 和标签以真实仓库记录为准。

实际私有仓库：[faianocrystina-sketch/smart-community-services](https://github.com/faianocrystina-sketch/smart-community-services)。首版实现由 [PR #8](https://github.com/faianocrystina-sketch/smart-community-services/pull/8) 关联 7 项功能 Issue，GitHub 上保留 4 个教学里程碑。

`main` 保存可运行版本，开发分支以 `codex/` 开头。实施初期采用 `codex/platform` 整合首个可运行平台，后续功能分为 `codex/repair-flow`、`codex/activity-registration` 等。初始仓库的代码搭建与功能整合可以在同一轮协作中完成，四周是教学计划，不伪造四周提交时间。

## 2. 每项功能的工作流程

1. 在 GitHub 建立 Issue，说明角色、需求、验收条件及里程碑。
2. 基于最新 `main` 创建功能分支。
3. 完成一个可解释的改动后提交；功能较大时将基础、业务、测试与文档分开，不把所有过程压成一次无说明提交。
4. 推送分支，创建关联 Issue 的 PR；说明具体行为、验证命令与结果、迁移和限制。
5. CI 通过后检查差异和敏感文件，合并 PR。单人项目也保留 PR 用于课程追踪。
6. 在达到实际验收条件的提交上标注版本标签。

```powershell
git status
git switch main
git pull --ff-only
git switch -c codex/repair-flow
git add backend frontend docs
git commit -m 'feat: 完成报修确认与评价流程'
git push -u origin codex/repair-flow
```

上述命令是后续功能工作示例。提交前用 `git diff --cached` 检查暂存内容，避免将未完成的其他修改一起纳入。

## 3. 提交与文件规则

| 前缀 | 用途 | 示例 |
|---|---|---|
| `feat:` | 用户可用的新能力 | `feat: 实现居民认证审核` |
| `fix:` | 错误修复 | `fix: 防止重复取消活动释放名额` |
| `test:` | 有意义的验证 | `test: 覆盖报修跨居民访问权限` |
| `docs:` | 说明文档 | `docs: 补充部署和答辩演示说明` |
| `chore:` | 构建与配置 | `chore: 配置 Java 21 持续集成` |

纳入版本控制：源码、`package-lock.json`、Maven Wrapper、迁移 SQL、虚构 demo 初始化、测试及配置示例。

忽略：`.env`、真实密钥、本机工具下载、依赖目录、`target`、`dist`、日志、上传图片、数据卷和备份。将真实秘密加入 Git 后再删除文件不能移除历史，必须立即轮换秘密并处理历史。

Flyway 已应用迁移不能修改内容；新的结构调整写新的版本迁移，且在空库和已有库上验证。

## 4. 里程碑与版本

| 标签 | 教学计划 | 达成条件 |
|---|---|---|
| `v0.1.0` | 第 1 周 | 架构、数据库、CI、三角色登录和房屋审核可运行 |
| `v0.2.0` | 第 2 周 | 报修派单、处理、评价与投诉流程完成 |
| `v0.3.0` | 第 3 周 | 公告、活动、知识库问答、通知和统计完成 |
| `v1.0.0` | 第 4 周 | 修复验收问题，完成必要测试、部署验证与课程材料 |

仅对真实达到条件的提交创建标签，不为了填满表格伪造早期版本。若初次开发一次性完成多个里程碑，提交说明和 Release 明确记录这种实现方式。

```powershell
git tag -a v1.0.0 -m '课程验收版本：三角色服务闭环与交付文档'
git push origin v1.0.0
```

标签操作应在验证完成并定位正确提交后执行。标签不是测试通过的替代证明，仍需关联测试报告。

## 5. CI 与回退

GitHub Actions 在 PR、`main`/`codex/**` 推送及版本标签时运行。后端使用 Java 21 和真实 MySQL 测试容器；前端使用 Node.js 24，执行依赖安装、类型检查、单元测试和生产构建。

发现错误时优先 `git revert` 产生可追踪的修复提交，避免对共享主分支强制推送。代码回退不会自动还原数据库；有结构变更时，结合新增兼容迁移或经过验证的备份恢复处理。
