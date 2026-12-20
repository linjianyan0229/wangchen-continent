# AGENTS.md — 测试与部署规则（《望尘大陆》）

本文件适用于在本仓库工作的 **GPT / Codex / Claude** 等所有 AI 编码代理。每次制定计划、修改代码或配置、新增功能或修复缺陷后，必须严格按本规则在指定测试服务器上使用 Docker Compose 完成容器化部署与验证。

---

## 适用范围与触发条件

- 每次制定计划、修改代码/配置、新增功能或修复缺陷后，**必须**在指定测试服务器上完成容器化部署与实测验证，不得仅以“本地构建通过”或“理论上可行”替代实测。
- 推送到测试服务器前，先在本地按变更范围执行静态检查与单元测试：
  - 后端（`server/`）：`mvn test`
  - 前端（`web/`）：`npm run build`；涉及战斗逻辑/演出时执行 `npm run test:combat`；涉及接口契约时执行 `npm run api:check`

---

## 〇、测试服务器连接方式

- 连接信息保存在本地未跟踪文件 `.local/test-server.md` 中（位于 `.gitignore` 已忽略的 `.local/` 目录）。
- 执行远程部署或测试前，先读取 `.local/test-server.md` 获取 SSH / Mosh 连接命令（端口 `2222`，`@` 前为免密 token 用户名，无需密码或 SSH 密钥）。
- **安全红线**：严禁将 `.local/test-server.md` 中的 SSH token、任何数据库/Redis 密码或 `/etc/project-test/services.env` 中的明文凭据写入代码、Git 仓库、提交记录、测试报告或终端日志。

---

## 一、基础环境红线

- 测试服务器已安装 **1Panel、Docker、Docker Compose、PostgreSQL 和 Redis**。
- **禁止**重复安装或创建 PostgreSQL、Redis 容器。
- **禁止**删除、清空或重置现有数据库、数据卷及其他项目容器。严禁执行 `docker compose down -v`、`docker volume rm`、`docker system prune --volumes`、`DROP DATABASE`、`TRUNCATE` 非本测试数据等破坏性操作。

---

## 二、数据库与 Redis 接入规范

必须复用服务器现有实例：

- **PostgreSQL**
  - Host: `panel-postgresql`
  - Port: `5432`
  - Database: `project_test`
  - Username: `project_test`
- **Redis**
  - Host: `panel-redis`
  - Port: `6379`
  - Username: `project_test`
  - DB: `0`
  - Key Prefix: `project_test:`

凭据与环境变量要求：

- 服务器已准备好数据库连接凭据文件：`/etc/project-test/services.env`。
- 必须通过 Docker Compose 的 `env_file` 注入 `/etc/project-test/services.env`，优先使用 `DATABASE_URL` 和 `REDIS_URL` 环境变量。
- 凡使用 Redis 客户端，必须配置 `REDIS_KEY_PREFIX` 键前缀（`project_test:`）。
- 禁止将密码写入代码、Git 仓库或日志（排查环境时不得直接 `cat` 打印敏感值到日志或对话中）。

### 本项目（《望尘大陆》）适配说明

- **后端数据库参数映射**：当前后端为 Spring Boot 3.4 + Java 21 + MyBatis-Plus + Flyway（`server/src/main/resources/application.yml` 默认读取 `SPRING_DATASOURCE_URL` / `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD`）。部署测试环境时，应通过 `env_file: [/etc/project-test/services.env]` 注入，并在测试 Compose 配置或容器启动参数中将 `DATABASE_URL`（或 `services.env` 中对应字段）安全映射为 JDBC 参数（`jdbc:postgresql://panel-postgresql:5432/project_test`），禁止硬编码密码。
- **Redis 使用约定**：当前后端会话、在线连接与战斗状态为单副本内存态（`deploy.replicas: 1`），暂未引入 Redis 依赖；如后续计划引入 Redis，必须接入 `panel-redis:6379`（DB `0`、Username `project_test`），并强制配置 `REDIS_KEY_PREFIX`（`project_test:`）。
- **Flyway 迁移规范**：后端启动时开启 `validate-on-migrate: true`。禁止修改已执行的迁移脚本，仅允许新增版本化迁移文件（`Vxxx__*.sql`）。

---

## 三、Docker 网络规范

- 所有需要访问数据库或 Redis 的后端（如 `server`）、Worker 和迁移容器，必须同时加入已有的外部 Docker 网络 **`1panel-network`**（`external: true`）与项目内部网络。
- 保留项目原有内部网络（确保 `web` 容器内 Nginx 通过内部服务名 `server:8080` 代理 `/api` 与 `/ws`）。
- 统一使用容器/服务名称进行通信（如 `panel-postgresql`、`panel-redis`、`server`），**禁止**使用 `localhost`、`127.0.0.1` 或固定容器 IP 进行跨容器通信。
- 测试环境 Compose 配置中必须移除重复的数据库服务（如 `postgres`）及相关 `depends_on` 与数据卷声明；不要破坏仓库原有的本地/发布用 `docker-compose.yml`，推荐使用独立的测试编排文件（如 `docker-compose.test.yml`）。

---

## 四、标准测试与部署流程（每次计划修改必执行）

1. **分析技术栈与配置**：检查本次变更涉及的模块（`server/`、`web/`、`deploy/`、`db/migration`）及现有 Docker / Compose 配置。
2. **检查基础服务连通性**：在测试服务器执行 `sudo /etc/project-test/check`，确认 PostgreSQL 与 Redis 连通正常后方可继续。
3. **准备测试环境 Docker Compose 配置**：使用不包含本地数据库服务、挂载 `env_file: /etc/project-test/services.env`、并加入 `1panel-network` 与项目内部网络的测试编排文件；确认宿主机映射端口（`WEB_PORT`）不与服务器现有服务冲突，并正确配置 `CORS_ALLOWED_ORIGINS`。
4. **使用独立 Compose 项目名称**：始终指定独立的项目名（如 `wangchen-continent-test`，通过 `name:` 或 `-p wangchen-continent-test`），避免与同机其他项目冲突。
5. **构建、迁移并启动**：启用 BuildKit（`web` 构建依赖 `additional_contexts: nginx_config: ./deploy/nginx`），构建镜像，执行数据库迁移（本项目由后端启动时 Flyway 自动执行并校验），启动全部容器。
6. **自动重启与健康检查**：确保所有服务配置 `restart: unless-stopped` 与健康检查：
   - `server`：`http://127.0.0.1:8080/actuator/health`
   - `web`：`http://127.0.0.1:8080/healthz`
   等待所有容器进入 `healthy` 状态。
7. **全链路与专项回归验证**：
   - 前端页面与静态资源（`/healthz`、首页加载、无控制台报错）。
   - 后端健康检查与 API / WebSocket 代理连通性（`/api/...`、`/ws/...`）。
   - PostgreSQL 读写与迁移结果验证；Redis 连通性及（若启用）`project_test:` 键前缀验证。
   - 本次计划修改对应的核心业务功能端到端测试与回归验证。
8. **标准化结果汇报**：完成后必须在回复中输出以下 4 项（严格脱敏，不含任何密码或 token）：
   - **访问地址**：URL 与端口
   - **部署目录与项目名**：服务器部署路径与使用的 Compose 项目名
   - **容器状态**：`docker compose ps` 摘要与健康状态
   - **测试结果**：连通性检查、前后端、数据库/Redis、核心业务及本次变更专项验证的通过/失败详情

---

## 五、多项目隔离规范

如需在同一测试服务器部署多个独立项目，必须分别为每个项目创建独立的：

- PostgreSQL 数据库与数据库账号
- Redis 键前缀
- Docker Compose 项目名称
- 服务器部署目录
- 宿主机监听端口

避免不同项目的测试数据、键空间、容器名或端口互相干扰。
