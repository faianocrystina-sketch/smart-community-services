# 部署与配置

## 1. 环境

完整容器启动只需 Git 与 Docker Desktop（启用 Linux containers 和 Compose v2）。本地前后端开发另需 JDK 21、Node.js 24；Maven Wrapper 会下载项目约定的 Maven。

首次启动需要访问 Maven、npm 与镜像仓库。Windows 建议为 Docker 分配至少 4 GB 内存。实际性能记录以测试报告为准。

## 2. 完整容器启动

在仓库根目录执行：

```powershell
Copy-Item .env.example .env
docker compose up -d --build
docker compose ps
docker compose logs --tail 100 backend
```

如果 `.env` 已存在，保留已有文件，不重复覆盖。或者使用 `scripts/Start-Platform.ps1` 自动检查 Docker、在缺失时复制配置并等待后端健康接口。

默认连接：

| 入口 | 地址 | 用途 |
|---|---|---|
| Web | `http://localhost:8088` | 三角色页面，Nginx 同源代理 API |
| 后端 | `http://localhost:8080/api/v1/health` | 本地健康检查 |
| 接口文档 | `http://localhost:8080/api-docs` | 后端 OpenAPI 页面，访问限制以安全配置为准 |
| MySQL | `127.0.0.1:3307` | 数据库 community；默认开发账号 community |

所有宿主端口默认只绑定 `127.0.0.1`。浏览器使用前端地址操作，避免在不同源之间混用 Session 与 CSRF Token。

数据库健康后才启动后端。后端由 Flyway 应用迁移，`demo` 配置初始化虚构账号和内容。前端可能先于后端就绪，短暂 502 可等待后重试；持续失败应查看日志。

日常启动和停止：

```powershell
docker compose up -d
docker compose stop
```

`stop` 保留容器和持久化数据。不要使用会移除卷的清理命令来“重启”应用。数据库保存在 `mysql_data` 卷，图片保存在 `uploads` 卷。

## 3. 本地开发

先启动容器数据库：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/Start-Platform.ps1 -DatabaseOnly
```

后端终端设置环境变量。将 JDK 路径替换为本机实际安装目录；如果本工作区已有 `.tools/jdk21`，可直接使用下例。不要把 Java 11 作为项目运行时。

```powershell
$env:JAVA_HOME = (Resolve-Path '.tools/jdk21/jdk-21.0.12.1+1').Path
$env:Path = "$env:JAVA_HOME/bin;$env:Path"
$env:DB_URL = 'jdbc:mysql://localhost:3307/community?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false'
$env:DB_USERNAME = 'community'
$env:DB_PASSWORD = 'community_demo_only'
$env:SPRING_PROFILES_ACTIVE = 'demo'
$env:UPLOAD_DIR = (Join-Path (Get-Location) 'uploads')
$env:AI_ENABLED = 'false'
cd backend
.\mvnw.cmd spring-boot:run
```

另开终端启动前端：

```powershell
cd frontend
npm ci
npm run dev
```

访问 Vite 在终端显示的地址，默认 `http://localhost:5173`。开发代理把 `/api` 请求发送至后端 8080。若修改后端端口，同步修改代理配置。

## 4. 配置表

| 变量 | 默认演示值 | 说明 |
|---|---|---|
| `DB_URL` | Compose 中指向 mysql:3306/community | 后端 JDBC 地址；本地开发通过终端设置 |
| `DB_USERNAME` | community | 后端数据库账号 |
| `DB_PASSWORD` | community_demo_only | 同时供 Compose 初始化应用账号与后端使用 |
| `MYSQL_ROOT_PASSWORD` | root_demo_only | 仅数据库初始化使用，不应作为后端密码 |
| `MYSQL_PORT` | 3307 | 数据库宿主端口 |
| `BACKEND_PORT` | 8080 | 后端宿主端口 |
| `WEB_PORT` | 8088 | Web 宿主端口 |
| `SPRING_PROFILES_ACTIVE` | demo | demo 创建虚构账号与内容 |
| `UPLOAD_DIR` | /app/uploads | 后端附件持久化位置 |
| `COOKIE_SECURE` | false | 真实 HTTPS 部署改为 true；HTTP 本地演示保持 false |
| `AI_ENABLED` | false | 是否尝试外部模型 |
| `AI_BASE_URL` | https://api.openai.com/v1 | OpenAI-compatible API 基础地址 |
| `AI_MODEL` | gpt-4.1-mini | 示例模型名，需要按服务方提供的模型配置 |
| `AI_API_KEY` | 空 | 仅后端读取；前端不得包含密钥 |

`.env` 用于 Compose 变量替换，Spring Boot 本地进程不会自动读取这个文件。配置本地终端时要显式设置对应环境变量。更换已有数据库的 `.env` 密码不会修改卷内现有账号密码，需要通过数据库账号管理完成修改后再同步应用配置。

MySQL 使用 `utf8mb4` 与 `ngram_token_size=2`，已发布知识通过 FULLTEXT ngram 检索。外部模型调用最多等待 15 秒，失败回退至检索结果；没有可用来源时不会调用模型。

## 5. 实际部署边界

本仓库默认配置面向本机课程演示。实际对外部署前：

1. 使用独立数据库及高强度密码，关闭 `demo`，通过受控初始化方式建立管理员账号。空生产库不会自动提供可登录的演示管理员。
2. 域名通过 HTTPS 反向代理访问，设置 `COOKIE_SECURE=true`，保留 HttpOnly 与 CSRF 防护。
3. 不公开数据库端口，限制管理入口、附件存储和日志访问，设置持久化备份。
4. 外部模型服务的域名、账号、模型和费用由部署方配置；只传递用户问题与已发布社区知识。真实模型连通性单独验收。
5. 备份后再升级，先在独立环境运行迁移和业务测试。已有 Flyway 迁移不覆盖修改。

这些步骤是实际部署要求，不代表仓库已经部署到公网。

## 6. 故障排查

| 现象 | 检查方法 |
|---|---|
| Docker 连接失败 | `docker info`，确认 Desktop 启动且使用 Linux containers |
| 端口占用 | 修改 `.env` 中对应宿主端口；容器内部端口不改 |
| 数据库一直不健康 | `docker compose logs mysql`；检查既有卷密码与配置是否一致 |
| 后端 JDBC 连接失败 | 本地地址用 localhost:3307，容器内地址用 mysql:3306 |
| Java class version 错误 | `java -version` 与 `JAVA_HOME` 均指向 JDK 21 |
| 401 | 重新登录；不同主机名的 Cookie 不共享 |
| 403 / CSRF 错误 | 从前端同源入口登录；登录、退出后必须刷新 CSRF Token |
| 页面 502 | 后端可能还在迁移/启动，查看 backend 日志及健康接口 |
| 问答显示知识库检索 | 检查 AI 开关、密钥、网络和来源；此模式也是无外部依赖的正常模式 |
| 中文知识无命中 | 检查 ngram 索引、发布状态、问题措辞和数据库字符集 |

不要在故障报告或截图中粘贴 `.env`、密钥或完整连接凭据。
