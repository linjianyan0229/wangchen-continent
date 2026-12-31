# AGENTS.md — 测试与部署规则（《望尘大陆》）

本文件适用于在本仓库工作的 **GPT / Codex / Claude** 等所有 AI 编码代理。每次制定计划、修改代码或配置、新增功能或修复缺陷后，必须严格按本规则在指定测试服务器上使用 Docker Compose 完成容器化部署与验证。

测试项目**只部署自己的应用容器**。后端加入 **`1panel-network`**，按容器名连接 1Panel 管理的 PostgreSQL 和 Redis。

| 服务 | 连接地址 | 使用位置 |
| --- | --- | --- |
| PostgreSQL | `panel-pg:5432` | 后端容器内访问 |
| Redis | `panel-redis:6379` | 后端容器内访问，使用 DB `0` |
| Create World（同机参考项目） | `127.0.0.1:8088` | 服务器本机，转发至本地 `18088` |
| 1Panel | `127.0.0.1:18999` | 服务器本机，需面板安全入口 |

---

## 适用范围与触发条件

- 每次制定计划、修改代码/配置、新增功能或修复缺陷后，**必须**在指定测试服务器上完成容器化部署与实测验证，不得仅以“本地构建通过”或“理论上可行”替代实测。
- 推送到测试服务器前，先在本地按变更范围执行静态检查与单元测试：
  - 后端（`server/`）：`mvn test`
  - 前端（`web/`）：`npm run build`；涉及战斗逻辑/演出时执行 `npm run test:combat`；涉及资源映射/CDN 回退时执行 `npm run test:assets`；涉及接口契约时执行 `npm run api:check`

---

## 〇、连接方式（测试服务器 & 本机 PostgreSQL）

### 0.1 远程测试服务器（Instabox SSH）

- 本机连接备忘保存在未跟踪文件 `.local/test-server.md` 中（位于 `.gitignore` 已忽略的 `.local/` 目录）。执行远程部署或测试前可先读取核对。
- 在本地使用 Instabox 的 SSH 用户名登录：复制连接串中 `@` 前的完整 `ibssh_` 令牌，主机为 **`ssh.instabox.sh`**，端口为 **`2222`**（长期有效，无需另输密码或 SSH 密钥）。首次连接时向管理员核对主机指纹。

**Windows PowerShell 登录和端口转发**：

```powershell
$secret = Read-Host 'Instabox SSH username' -AsSecureString
$ib = [Net.NetworkCredential]::new('', $secret).Password
ssh -p 2222 -o ExitOnForwardFailure=yes `
    -L 127.0.0.1:18088:127.0.0.1:8088 `
    -L 127.0.0.1:18999:127.0.0.1:18999 -l $ib ssh.instabox.sh
Remove-Variable ib, secret
```

保持 SSH 会话打开：
- 访问项目：`http://127.0.0.1:18088/`（若为其他宿主机端口，把 `-L` 参数末尾的 `8088` 改为目标项目宿主机端口；若本地端口已占用，修改 `-L` 中第一个端口及浏览器地址）。
- 访问 1Panel：`http://127.0.0.1:18999/` 加管理员提供的安全入口路径（只访问根路径可能显示访问受限）。

**上传配套模板和检查脚本**：

如需附件 `1panel-kit`，在本地解压后进入包含 `1panel-kit` 的目录，在上方读取 `$ib` 后、执行 SSH 之前运行（仅上传未填入真实密码的模板，服务器端目录为 `~/1panel-kit`）：

```powershell
scp -P 2222 -r .\1panel-kit "${ib}@ssh.instabox.sh:."
```

**macOS / Linux Bash 登录**：

```bash
read -rsp 'Instabox SSH username: ' ib && echo
ssh -p 2222 -o ExitOnForwardFailure=yes \
  -L 127.0.0.1:18088:127.0.0.1:8088 \
  -L 127.0.0.1:18999:127.0.0.1:18999 -l "$ib" ssh.instabox.sh
unset ib
```

### 0.2 本机开发与测试 PostgreSQL（默认优先）

- 本机已安装 **PostgreSQL 18** 服务，监听默认地址 **`127.0.0.1:5432`**（管理员账号 `postgres`）。
- 后续**所有本机开发运行、集成测试（`mvn verify -Pintegration`）与本机端到端验证**，统一连接本机 PostgreSQL **`127.0.0.1:5432`**，**禁止**重复启动便携版/嵌入式或 Docker PostgreSQL（除非用户明确要求容器化隔离）。
- 本机连接凭据保存在未跟踪文件 **`.local/local-db.env`** 中（`PGHOST` / `PGPORT` / `PGUSER` / `PGPASSWORD` 及 `SPRING_DATASOURCE_*`），运行本机测试前由脚本或当前会话静默加载；若本机尚未创建 `wangchen` / `wangchen_test` 库，可先在 `127.0.0.1:5432` 创建这两个独立库再执行 Flyway 迁移与测试。
- **严禁**对 `postgres` 系统库执行建表、清表或迁移，也严禁在本机测试中误连远程库。

### 0.3 安全红线

- **严禁**将 `ibssh_` SSH 令牌、`.local/test-server.md`、`.local/local-db.env` 中的本机数据库密码、`/data/config/project-test.env`、`/data/config/*-test.env` 或任何远程数据库/Redis 密码、JWT 密钥写入代码、镜像、前端、Git 仓库、提交记录、测试报告或终端日志。
- 排查环境时不得直接 `cat` 打印敏感文件明文到日志或对话中；对外发送日志前先脱敏。

---

## 一、基础环境红线

- 测试服务器已安装 **1Panel、Docker、Docker Compose、PostgreSQL（`panel-pg`）和 Redis（`panel-redis`）**。
- **禁止**重复安装或创建 PostgreSQL、Redis 容器。
- **禁止**删除、清空或重置现有共享数据库、共享网络、数据卷及其他项目容器。严禁执行 `docker compose down -v`、`docker volume rm`、`docker system prune --volumes`、`DROP DATABASE`、`TRUNCATE` 非本测试数据、或在共享 Redis 实例上执行 `FLUSHDB` / `FLUSHALL`。

---

## 二、数据库与 Redis 接入规范

数据库和 Redis 由 1Panel 统一管理，按数据共享范围选择以下一种接入方式：

### 方式一：复用已授权的共享测试库

若项目获准使用 `project_test`，直接引用服务器现有共享连接文件 **`/data/config/project-test.env`**（数据库 `project_test`，Redis DB `0`、前缀 `project_test:`）：

```dotenv
APP_ENV_FILE=/data/config/project-test.env
KEY_PREFIX=project_test:<project>:
```

- **不要修改共享文件** `/data/config/project-test.env`。
- 先确认表名、迁移记录表和清理任务不会影响其他项目；应用支持独立 schema 时应指定专用 schema，并让迁移与运行时一致。若无法隔离，采用方式二。

### 方式二：在相同实例内分配独立数据（推荐用于独立项目）

- **PostgreSQL**：由管理员在 1Panel 的「数据库 → PostgreSQL」选择 **`panel-pg`**，创建独立库（如 `orders_test`）和专用用户（如 `orders_app`），仅授予本库所需权限；若应用自行迁移，确认具备目标 schema 建表权限。
- **Redis**：由管理员在 **`panel-redis`** 分配专用 ACL 用户，限定键范围 `~<prefix>:*`（如 `~orders_test:*`），按需授予 `PING`、`GET`、`SETEX` 等命令权限并按实例 ACL 管理方式持久化（只设置键前缀无法限制账号权限）。

在服务器保存独立连接文件（先确认无同名他项目文件，权限设为 `600`）：

```bash
umask 077
cfg=/data/config/<project>-test.env
test -e "$cfg" || touch "$cfg"
chmod 600 "$cfg"
editor "$cfg"
```

```dotenv
DATABASE_URL='postgresql://<pg_user>:<PG_PASS>@panel-pg:5432/<pg_db>'
REDIS_URL='redis://<redis_user>:<REDIS_PASS>@panel-redis:6379/0'
```

- 密码含 `@`、`:`、`/`、`#` 或 `%` 时，对密码部分做一次 URL 百分号编码，保留连接串分隔符。
- 若框架要求分项变量，按实际账号映射 `DB_HOST`、`DB_PORT`、`DB_NAME`、`DB_USER`、`DB_PASSWORD` 及对应 `REDIS_*` 字段。
- 项目自己的 JWT 密钥、`CORS_ORIGINS` 等私有配置放进另一个私有文件（如 `/data/config/<project>-app-test.env`），以第二项加入 Compose 的 `env_file`（按顺序在共享配置之后加载）。
- 凡使用 Redis 客户端，必须配置 `REDIS_KEY_PREFIX` 键前缀。

### 本项目（《望尘大陆》）适配说明

- **本项目独立隔离配置（方式二：`wangcheng-test`）**：
  - Compose 项目名：**`wangcheng-test`**
  - 独立连接文件：**`/data/config/wangcheng-test.env`**（权限 `600`，由 `docker-compose.test.yml` 的 `env_file` 注入；**禁止**复用共享 `project_test` 库或修改 `/data/config/project-test.env`）
  - PostgreSQL：在 `panel-pg:5432` 创建独立库（建议 `wangcheng_test`）和专用账号（如 `wangcheng_app`）；`ProjectTestDataSource` 仅放行 `panel-pg:5432`，并拒绝误连 `project_test` 或 `postgres` 系统库，禁止硬编码密码。
  - Redis：当前后端会话、在线连接与战斗状态为单副本内存态（`deploy.replicas: 1`），暂未引入 Redis 依赖；`docker-compose.test.yml` 已预配 `REDIS_KEY_PREFIX: 'wangcheng_test:'`，后续接入时须连接 `panel-redis:6379`（DB `0`）并在 1Panel 创建 `~wangcheng_test:*` 专属 ACL 用户。
  - **Flyway 迁移规范**：后端启动时开启 `validate-on-migrate: true`。禁止修改已执行的迁移脚本，仅允许新增版本化迁移文件（`Vxxx__*.sql`）。

---

## 三、Docker 网络规范

- 所有需要访问数据库或 Redis 的后端（如 `server` / `api`）、Worker 和迁移容器，必须同时加入外部 Docker 网络 **`1panel-network`**（`external: true`）与项目内部网络。
- 前端容器（`web`）**只加入项目内部网络**，通过内部服务名（如 `server:8080` 或 `api:8787`）代理 `/api` 与 `/ws`。
- 统一使用容器/服务名称进行跨容器通信（如 `panel-pg`、`panel-redis`、`server`），**禁止**使用 `localhost`、`127.0.0.1` 或固定容器 IP 进行跨容器通信。
- 测试环境 Compose 配置中必须移除重复的数据库服务（如 `postgres`）及相关 `depends_on` 与数据卷声明；不要破坏仓库原有的本地/发布用 `docker-compose.yml`，统一使用独立的测试编排文件（如 `docker-compose.test.yml` / `compose.test.yaml`）。

---

## 四、标准测试与部署流程

### 4.1 通用新项目部署模板（以 `orders-test` 为例）

部署其他项目时，改用唯一的 Compose 项目名、服务名、部署目录、端口与键前缀；前后端拆分时仅让后端加入 `1panel-network`：

```yaml
name: orders-test
services:
  orders-api:
    image: "${APP_IMAGE:?set APP_IMAGE}"
    restart: unless-stopped
    env_file:
      - "${APP_ENV_FILE:?set APP_ENV_FILE}"
    environment:
      REDIS_KEY_PREFIX: "${KEY_PREFIX:?set KEY_PREFIX}"
    ports:
      - "127.0.0.1:${WEB_PORT:-8091}:${APP_PORT:-3000}"
    networks: [app_net, panel]

networks:
  app_net: {}
  panel:
    external: true
    name: 1panel-network
```

`release.env` 示例（从 `release.env.example` 复制）：

```dotenv
APP_IMAGE=orders-api:build-001
APP_ENV_FILE=/data/config/orders-test.env
KEY_PREFIX=orders_test:
WEB_PORT=8091
APP_PORT=3000
```

启动命令（确认镜像已构建或拉取、`APP_PORT` 与容器内 `0.0.0.0` 监听端口一致）：

```bash
docker build -t orders-api:build-001 .
docker network inspect 1panel-network >/dev/null
orders_test() {
  docker compose --env-file release.env -f compose.test.yaml "$@"
}
orders_test config -q &&
  orders_test up -d --no-build --pull never --wait --wait-timeout 120
orders_test ps
```

### 4.2 更新现有 Create World 项目（同机参考流程）

| 现有文件 | 用途 |
| --- | --- |
| `docker-compose.test.yml` | 只编排 `api` 和 `web` 两个服务（Nginx 通过 `api:8787` 转发） |
| `/data/config/project-test.env` | 共享连接配置（`project_test`，Redis DB `0`，前缀 `project_test:`） |
| `/data/config/create-world-test.env` | 项目专用 `JWT_SECRET` 与 `CORS_ORIGINS`，在共享配置之后加载 |

先核对项目、服务列表和当前镜像标签（预期仅列出 `api` 和 `web`，记录旧标签用于回退）：

```bash
cd /data/workspace/create-world-test/linyan-6319 || exit 1
cw_test() {
  docker compose -p create-world-test \
    --env-file /data/config/project-test.env \
    -f docker-compose.test.yml "$@"
}
cw_test config -q && cw_test config --services && cw_test ps
docker inspect -f '{{.Config.Image}}' \
  create-world-test-api-1 create-world-test-web-1
```

核对 `server/migrations/` 变更并在 1Panel 备份目标库后，用新标签构建并发布：

```bash
export IMAGE_TAG=test-$(date -u +%Y%m%d%H%M%S)
echo "$IMAGE_TAG"
cw_test config -q && cw_test build api web &&
  cw_test up -d --no-build --pull never --wait \
    --wait-timeout 120 api web
cw_test ps
curl -fsS http://127.0.0.1:8088/health
curl -fsS http://127.0.0.1:8088/ready
```

预期两个容器为 `healthy`，接口均返回 HTTP 200，`/ready` 返回 `{"ok":true,"db":"up"}`。

### 4.3 本项目（《望尘大陆》）每次变更标准流程

1. **分析技术栈与配置**：检查本次变更涉及的模块（`server/`、`web/`、`deploy/`、`db/migration`）及现有 `docker-compose.test.yml`。
2. **核对共享网络与配置文件**：确认 `1panel-network`、`panel-pg`、`panel-redis` 存在，确认 `env_file` 指向服务器实际存在的 `/data/config/...` 文件，不打印明文凭据。
3. **检查编排与隔离参数**：无本地数据库服务、后端加入 `1panel-network` 与项目内部网络、`web` 仅加入项目内部网络、独立 Compose 项目名（`wangcheng-test`）、`env_file: /data/config/wangcheng-test.env`、`REDIS_KEY_PREFIX: 'wangcheng_test:'`、无端口冲突、正确配置 `CORS_ALLOWED_ORIGINS`。
4. **构建、迁移并启动**：启用 BuildKit（`web` 构建依赖 `additional_contexts: nginx_config: ./deploy/nginx`），使用新标签构建镜像，后端启动时 Flyway 自动迁移与校验。涉及表结构变更前先在 1Panel 备份目标库并确认回退方案。
5. **自动重启与健康检查**：确保所有服务配置 `restart: unless-stopped` 与健康检查：
   - `server`：`http://127.0.0.1:8080/actuator/health`
   - `web`：`http://127.0.0.1:8080/healthz`
   等待所有容器进入 `healthy` 状态。
6. **应用容器内验证 PostgreSQL 与 Redis**：
   - 在 Create World / Node.js 项目中可执行：
     ```bash
     cw_test exec -T api node - < ~/1panel-kit/verify-services.cjs
     ```
     预期输出 `PostgreSQL SELECT 1 OK` 和 `Redis AUTH / PONG OK`。
   - 其他技术栈（如《望尘大陆》Java 后端）使用项目自带客户端/健康检查（`/actuator/health` 及业务读写）验证 PostgreSQL 连通与迁移结果；若接入 Redis，使用专属前缀写入短 TTL 测试键再读回原值，并在业务数据更新时使对应缓存失效（禁止 `FLUSHDB`/`FLUSHALL`）。
7. **全链路与专项回归验证**：
   - 前端页面、静态资源与 CDN/回退（`/healthz`、首页、无控制台报错）。
   - 后端健康检查与 API / WebSocket 代理连通性（`/api/...`、`/ws/...`）。
   - 本次变更对应的核心业务功能端到端测试与回归验证。
8. **标准化结果汇报**：完成后必须在回复中输出以下 4 项（严格脱敏，不含任何密码或 token）：
   - **访问地址**：URL 与端口（含本地转发端口说明）
   - **部署目录与项目名**：服务器部署路径、Compose 项目名与镜像标签
   - **容器状态**：`docker compose ps` 摘要与健康状态
   - **测试结果**：连通性检查、前后端、数据库/Redis、核心业务及本次变更专项验证的通过/失败详情

### 4.4 故障定位表

| 现象 | 先核对什么 |
| --- | --- |
| `network not found` 或 `ENOTFOUND` | 确认 `1panel-network` 和 `panel-pg` / `panel-redis` 容器存在，且后端已加入共享网络 |
| PostgreSQL 登录失败 | 核对用户名、密码（特殊字符是否 URL 编码）、数据库名、访问权限及迁移 schema 写权限 |
| Redis `WRONGPASS` 或 `NOPERM` | 核对 ACL 用户、密码、命令权限和键前缀；修改凭证后用 Compose 重建应用容器 |
| 网页未打开或端口冲突 | 在服务器先确认 `curl` 可达，再检查 SSH `-L` 转发与本地端口；1Panel 另需安全入口路径 |

---

## 五、多项目隔离、回退与日常维护

### 5.1 多项目隔离规范

同一测试服务器部署多个独立项目时，必须分别为每个项目创建独立的：
- PostgreSQL 数据库与数据库账号（或获准复用时使用独立 schema）
- Redis ACL 用户与键前缀（`REDIS_KEY_PREFIX`）
- Docker Compose 项目名称
- 服务器部署目录
- 宿主机监听端口

### 5.2 回退应用镜像

发布失败时先查状态与脱敏日志（如 `cw_test ps`、`cw_test logs --tail 100 api web`）。数据库与旧镜像兼容时，切回发布前记录的旧标签（下例为 `test`）：

```bash
export IMAGE_TAG=test
cw_test up -d --no-build --pull never --wait --wait-timeout 120 api web
curl -fsS http://127.0.0.1:8088/ready
```

若迁移已改变数据且旧镜像无法读取，先协调受影响项目，由管理员根据 1Panel 备份恢复或执行修复迁移（整库恢复会覆盖备份之后的写入）。

### 5.3 重建应用容器以应用新环境变量

重新登录后先重新定义 Compose 封装函数（如 `cw_test`），再从当前运行容器读取标签执行 `--force-recreate`，避免误退回默认标签 `test`：

```bash
api_img=$(docker inspect -f '{{.Config.Image}}' create-world-test-api-1)
web_img=$(docker inspect -f '{{.Config.Image}}' create-world-test-web-1)
tag=${api_img##*:}
if [ -n "$tag" ] && [ "$web_img" = "create-world-web:$tag" ]; then
  IMAGE_TAG="$tag" cw_test up -d --no-build --pull never --wait \
    --wait-timeout 120 --force-recreate api web &&
    curl -fsS http://127.0.0.1:8088/ready
else
  echo 'Check the current API and Web image tags'
fi
```

重建 API 和 Web 后，Nginx 会重新解析后端容器地址。测试结束需停用新项目时使用 `stop`（如 `orders_test stop`），严禁删除共享网络、共享卷、共享表或整个 Redis 库。

## 图片处理规则

- 禁止将图片 Base64 数据直接输出到终端或对话。
- 图片优先保存在本地，使用文件路径引用。
- 需要查看图片时，优先生成最长边不超过 1280px 的缩略图。
- 避免重复读取内容未发生变化的图片。
- 网页调试优先使用 DOM 和文本信息，减少截图。
- 图片分析完成后，以文字记录分析结果。

---

## 六、官方参考资料

- [Docker Compose 跨项目网络](https://docs.docker.com/compose/how-tos/networking/)
- [Docker Compose 环境变量文件](https://docs.docker.com/compose/how-tos/environment-variables/set-environment-variables/)
- [Docker Compose 启动和健康等待](https://docs.docker.com/reference/cli/docker/compose/up/)
- [1Panel PostgreSQL 数据库管理](https://1panel.cn/docs/v2/user_manual/databases/postgresql/)
- [PostgreSQL 连接字符串](https://www.postgresql.org/docs/18/libpq-connect.html)
- [Redis ACL](https://redis.io/docs/latest/operate/oss_and_stack/management/security/acl/)
- [Redis Node.js 客户端](https://redis.io/docs/latest/develop/clients/nodejs/connect/)
- [OpenSSH 端口转发](https://man.openbsd.org/ssh.1)

---