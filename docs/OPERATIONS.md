# 运维说明

适用于本项目 PostgreSQL 16、Java 21 单后端及 Vue/Nginx Compose 栈。命令在服务器的 **Bash** 中执行；本轮已验证备份导出与归档目录可读取，尚未执行数据库恢复演练。

## 确认 daemon 与当前项目

普通部署使用机器上已配置的 Docker。当前测试机使用独立 socket 和 systemd 服务，维护该机时先设置：

```sh
export DOCKER_HOST=unix:///run/wangchen-docker.sock
systemctl is-active wangchen-containerd wangchen-docker
docker info --format '{{.DockerRootDir}}'
journalctl -u wangchen-docker -u wangchen-containerd -n 100 --no-pager
```

该机 Docker 数据根为 `/opt/wangchen-docker/data-v2/`，containerd 数据位于 `/opt/wangchen-docker/containerd`，分别由 `wangchen-docker`、`wangchen-containerd` 管理。这是测试机的隔离配置，不是普通部署前置条件。不要切换到默认 socket 操作其他项目，也不要删除数据目录或重置其他 daemon。

现有测试部署目录为 `/data/workspace/wangchen-continent`。先查看实际项目，再填写其名称；不能根据 Compose 默认名称推断当前部署所用名称。更换项目名会指向另一组容器和数据卷。

2026-12-12 当前前后端已升级至 `v0.1.3`，完整结果见 [洞府与战斗演出验收](V01_COMBAT_JUICE_ACCEPTANCE.md)。本次备份和源码暂存改在系统盘 `/opt/wangchen-deployments/v0.1.3-3f555c3/`，原 `/data` 数据盘空间紧张；数据库卷与项目名保持原值。

```sh
set -euo pipefail
cd /data/workspace/wangchen-continent
docker compose ls --all
export WC_PROJECT='替换为当前已部署项目名'
test "$WC_PROJECT" != '替换为当前已部署项目名'
dc() {
  docker compose --project-name "$WC_PROJECT" --project-directory "$PWD" \
    --env-file "$PWD/.env" -f "$PWD/docker-compose.yml" "$@"
}
dc config --quiet
dc ps --all
```

后文 `dc` 均指该函数，保持在此部署目录执行。首次部署可自行选择项目名，例如 `wangchen-continent`。已有部署在备份、升级和恢复前，还要核对 PostgreSQL 的项目标签、卷及数据库：

```sh
WC_PG_ID=$(dc ps -q postgres)
test -n "$WC_PG_ID"
docker inspect --format 'project={{index .Config.Labels "com.docker.compose.project"}}' "$WC_PG_ID"
docker inspect --format '{{range .Mounts}}{{if eq .Type "volume"}}volume={{.Name}} destination={{.Destination}}{{println}}{{end}}{{end}}' "$WC_PG_ID"
dc exec -T postgres sh -ec 'printf "database=%s user=%s\n" "$POSTGRES_DB" "$POSTGRES_USER"'
```

## 两种部署模式

### v0.1.1 配置与硬核规则

`ENFORCE_SINGLE_ACCOUNT_PER_IP=true` 为生产默认值；关闭仅用于隔离的多账号验收栈，关闭期间注册的账号不会写注册 IP 唯一字段。历史账号保留 NULL，不回填共用代理地址。登录只记录最近 IP，换网不会禁止登录。`GM_PERMADEATH=false` 默认保护 GM；普通 PLAYER 战败永久删除账号及其角色数据，聊天与审计保留。数据库备份包含注册/登录 IP，按账号数据限制访问。

后端使用 `SERVER_FORWARD_HEADERS_STRATEGY=none`，避免框架在可信性校验前改写 remoteAddr。裸机 `TRUST_FORWARDED_HEADERS=false`；Compose 显式为 true，并通过 `TRUSTED_PROXIES` 限定可信网络跳点。解析器从连接 peer 开始，从右向左剥离可信代理，停在首个非可信地址，不使用可任意伪造的 X-Real-IP。后端生产端口不对外开放，Nginx 会在 X-Forwarded-For 末尾追加真实 peer。一般 Compose 可使用默认桥接范围 `172.16.0.0/12`，已有服务宜收紧至实际项目子网。若自行改用 10.x 或 IPv6 网络，须同步配置对应 CIDR。

2026-12-11 对当前 Instabox 入口进行受控探测：Nginx peer 是项目桥接网关；外层入口覆写 X-Forwarded-For，客户端伪造该头不生效，但 X-Real-IP 原样透传，因此不可据它判定 IP。当前项目子网为 `172.30.0.0/24`，部署 `.env` 使用该精确 CIDR；普通部署位于其他外层代理后时，应先验证它覆盖或安全追加客户端地址，再将对应代理纳入信任。共用公网 NAT 共用一个注册名额。

V3 仅新增宗门展示字段、IP 字段及索引，不修改 V1/V2 校验和。升级前导出一致性数据库快照、校验归档和校验和、保留旧 .env/镜像，再替换 backend/web。不要清空生产数据库或对现有玩家进行死亡测试；全链路测试使用 `_test` 数据库独立 schema。迁移结构与 v0.1.0 可兼容，但已发生的永久死亡不能通过回退程序找回，恢复备份会覆盖备份之后的进度。

首次部署从 `.env.example` 创建 `.env` 并设置强 `POSTGRES_PASSWORD`，限制文件权限为 `600`；已有部署保留原文件。生产仅发布可配置的 Web 端口，数据库和后端不发布宿主机端口；本地调试须显式采用 `docker-compose.dev.yml`。

`CORS_ALLOWED_ORIGINS` 必须匹配浏览器实际访问地址的 **协议、主机和非默认端口**，不带路径或末尾斜杠。多个 Origin 用逗号分隔，不使用 `*`，例如 `https://game.example.com` 或 `http://127.0.0.1:8080`。留空只使用 Compose 中的本机 HTTP Origin，不能代替远程入口。日常保持 `FIRST_USER_GM=false`。

源码构建需要 Compose 2.17+ 和 BuildKit，Nginx 额外构建上下文已在 Compose 中配置：

```sh
dc up -d --build --wait --wait-timeout 240
```

只拉镜像时，在 `.env` 中为两个镜像设置同一个**已发布版本**。以下 `v0.1.1` 已发布，两个镜像已于 2026-12-11 在测试机匿名拉取并运行；备份、迁移与公网验证记录见 [v0.1.1 验收](V011_ACCEPTANCE.md)：

```dotenv
SERVER_IMAGE=ghcr.io/linjianyan0229/wangchen-continent-server:v0.1.1
WEB_IMAGE=ghcr.io/linjianyan0229/wangchen-continent-web:v0.1.1
```

```sh
dc pull
dc up -d --no-build --wait --wait-timeout 240
```

固定版本标签，不用 `latest` 作为升级或回退依据。GHCR 包需允许部署端读取；公开源码仓库不保证镜像包已公开。版本产物与校验方法见 [RELEASE.md](RELEASE.md)。

## 2026-12-11 前端单独更新记录

测试机前端先由正式 v0.1.0 镜像切换为从固定提交 `a13570e3591ffb799956b973450a95e8e23907b6` 构建的本机镜像 `wangchen-continent-web:ui-a13570e`；随后因静态文件权限问题修补为 `wangchen-continent-web:ui-a13570e-perms1`，具体源提交记录在镜像 revision 标签中，后端仍使用 v0.1.0。当前 `.env` 的 `WEB_IMAGE` 指向此本机镜像，后续维护不能对它执行 `dc pull web`，应保留镜像或从相应提交重建。正式 v0.1.0 镜像和标签均未覆盖。

此更新无服务端代码和迁移，采用 `dc up -d --no-deps --no-build --pull never --wait --wait-timeout 120 web` 仅替换前端，后端与数据库保持运行。数据库在线一致性快照、原 `.env` 与旧镜像引用位于仓库外 `/data/workspace/wangchen-deployments/a13570e/backup/`；备份 33,059 字节、权限 0600，归档目录及 SHA256 已验证，未执行恢复。需要撤回本次 UI 时，将 `WEB_IMAGE` 改回 `ghcr.io/linjianyan0229/wangchen-continent-web:v0.1.0` 并再次仅替换 web 即可。

公网 HTML、JS/CSS 与镜像内内容匹配，API、登录及 WSS 心跳通过。跨 Windows 与 Linux 构建的 Vite 文件名可能不同，应以目标镜像中的实际文件及内容校验为准。

素材 403 的根因为源码在 `umask 077` 下解包后文件变为 0600，Vite 复制公开素材时保留该权限，Nginx worker 无法读取。修补先恢复线上静态目录 0755、文件 0644，再在 Dockerfile 中固定这两种权限，保证重建和重建容器后仍有效。`scripts/verify-static-assets.mjs` 逐项检查全部 34 个公开文件的 HTTP 200、SHA256 和图片/字体 MIME，并检查 SPA 路由及 JS/CSS。CI 在构建前主动将素材文件设为 0600、目录设为 0700，启动和重启后均执行该检查，覆盖这一故障条件。

## PostgreSQL 备份

下面通过当前 Compose 项目的 PostgreSQL 16 工具生成 custom-format 归档。在线 `pg_dump` 使用一致性快照；升级或恢复前，先执行 `dc stop web server` 停写，保持 PostgreSQL 运行，再执行本节。

备份放在**仓库外**，只允许维护者读取，并另存到独立存储。不要提交备份、`.env` 或会话信息；仓库虽已忽略 `*.dump`，仍需检查待提交内容。不要复制运行中的 PG 数据目录充当逻辑备份。

```sh
umask 077
export WC_BACKUP_DIR=/opt/wangchen-backups
mkdir -p "$WC_BACKUP_DIR"
chmod 700 "$WC_BACKUP_DIR"
WC_DUMP="$WC_BACKUP_DIR/$WC_PROJECT-$(date -u +%Y%m%dT%H%M%SZ).dump"
dc exec -T postgres sh -ec \
  'exec pg_dump --username="$POSTGRES_USER" --dbname="$POSTGRES_DB" --format=custom --no-owner --no-privileges' \
  > "$WC_DUMP.partial"
test -s "$WC_DUMP.partial"
dc exec -T postgres pg_restore --list < "$WC_DUMP.partial" > /dev/null
mv "$WC_DUMP.partial" "$WC_DUMP"
sha256sum "$WC_DUMP" > "$WC_DUMP.sha256"
printf 'backup=%s\n' "$WC_DUMP"
```

`-T` 关闭伪终端，重定向保留二进制归档；容器内脚本读取容器自身的数据库变量，不打印密码。保持本页开头的 `set -euo pipefail`，导出或归档检查失败时停止，保留 `.partial` 排查。校验和及 `pg_restore --list` 不等于实际恢复演练。本次升级前已生成 `.local/pre-release.dump`（0600，30,951 字节）并验证归档目录可读取；后续备份按上述步骤另存到仓库外。

## 固定版本升级与回退

1. 核对 daemon、项目、卷、新版本说明及数据库迁移，安排停机窗口。保留旧版本标签和镜像，在验收前不要清理。
2. 执行 `dc stop web server`，按上一节生成新备份。记录镜像引用，并将原 `.env` 私密保存到仓库外：

   ```sh
   dc config --images > "$WC_DUMP.images.txt"
   cp .env "$WC_DUMP.env"
   chmod 600 "$WC_DUMP.env" "$WC_DUMP.images.txt"
   ```

3. 手动将 `.env` 中两个镜像改为同一个新版本。保留原数据库名、用户、密码和项目名；此流程不同时升级 PG 主版本。
4. 执行 `dc pull server web`，再执行 `dc up -d --no-build --wait --wait-timeout 240`。检查下文健康状态、日志、登录和聊天。

源码模式同样先备份、记录旧源码提交，更新到明确版本后使用 `dc up -d --build --wait --wait-timeout 240`。后端启动会执行 Flyway 迁移。失败时保留日志并停止后端；只有数据库结构与旧程序兼容时，才能直接换回旧标签。需要退回数据库状态时，按下一节人工恢复，并使用与备份匹配的程序版本；这会丢失备份时间点之后的数据。

## 人工恢复：覆盖当前项目数据库

**仅由维护者确认目标后执行。** 先核对 daemon、当前项目、数据库及卷，停用 Web 和后端，并按备份章节另备份当前状态。选择可信的待恢复归档及匹配程序版本。以下操作会删除并重建当前项目应用数据库，不删除 Compose 卷，不执行 `down -v`。重建空库可避免新版本额外对象残留；`pg_restore --clean` 只清理归档内对象，不能代替整库重建。

先替换归档路径，核对校验和与目录。`.sha256` 记录的是备份生成时的路径；若文件已搬移，需核对其中哈希与当前文件一致，不能忽略检查失败。

```sh
WC_DUMP='/opt/wangchen-backups/替换为已确认备份.dump'
test -s "$WC_DUMP"
sha256sum --check "$WC_DUMP.sha256"
dc exec -T postgres pg_restore --list < "$WC_DUMP" > /dev/null
printf '即将覆盖项目 %s 的应用数据库；请再次核对项目、数据库和卷。\n' "$WC_PROJECT"
read -r -p '输入当前项目名确认覆盖：' WC_CONFIRM
test "$WC_CONFIRM" = "$WC_PROJECT"
dc stop web server
dc exec -T postgres sh -ec '
  case "$POSTGRES_DB" in ""|postgres|template0|template1) echo "拒绝覆盖系统数据库" >&2; exit 1;; esac
  dropdb --username="$POSTGRES_USER" --maintenance-db=postgres --if-exists --force -- "$POSTGRES_DB"
  createdb --username="$POSTGRES_USER" --owner="$POSTGRES_USER" --template=template0 -- "$POSTGRES_DB"
'
dc exec -T postgres sh -ec \
  'exec pg_restore --username="$POSTGRES_USER" --dbname="$POSTGRES_DB" --no-owner --no-privileges --exit-on-error --single-transaction' \
  < "$WC_DUMP"
```

恢复失败时保持 Web 和后端停止，查看错误后再操作；前面的删库、建库不在 `pg_restore` 事务内。恢复成功后先查看迁移记录：

```sh
dc exec -T postgres sh -ec \
  'psql --username="$POSTGRES_USER" --dbname="$POSTGRES_DB" --set=ON_ERROR_STOP=1 --command="SELECT version, success FROM flyway_schema_history ORDER BY installed_rank;"'
```

确认 `.env` 指向与备份匹配的固定程序版本，再运行 `dc up -d --no-build --wait --wait-timeout 240` 并检查。备份不包含数据库角色定义；本流程使用 Compose 已配置的 `POSTGRES_USER`，通过 `--no-owner --no-privileges` 恢复对象。

## 健康、日志和 WebSocket

```sh
dc ps
dc logs --tail=100 postgres server web
dc exec -T server wget -qO- http://127.0.0.1:8080/actuator/health
dc exec -T web wget -qO- http://127.0.0.1:8080/healthz > /dev/null
dc exec -T web wget -qO- http://127.0.0.1:8080/api/game-data/bundle > /dev/null
dc exec -T web nginx -t
```

后端健康应返回 `UP`；Web 的 `/healthz` 只检查静态首页，不能证明数据库或后端正常。再通过实际入口检查登录、角色进度及两个不同账号的世界聊天。未登录访问受保护 API 返回 401 是正常鉴权结果。排障材料不要包含密码、`satoken` 或带 token 的完整 WebSocket URL。

现有 Nginx 保留 `/api` 路径；`/ws/game` 使用 HTTP/1.1、`Upgrade`/`Connection` 头、关闭响应缓冲，读写超时为 3600 秒。它保留浏览器 Host（含端口），通过 Docker DNS 更新后端地址；Vue 路由刷新回退到首页，缺失静态素材返回 404。HTTPS 如由外层入口终止，外层也需支持 WebSocket 升级并保留浏览器 Origin/Host；本 Nginx 自身监听 HTTP，不提供证书。修改仓库内反代配置需重建 Web 镜像后部署。

WebSocket 握手失败时检查实际入口与 `CORS_ALLOWED_ORIGINS`、登录是否失效及各层代理的升级头。只看到登录页或静态健康成功不能证明 WS 正常。Nginx access log 省略查询参数，仍应避免共享任何凭据。

## 单实例与重启边界

后端必须保持 **1 个实例**，不使用 `--scale server` 或多副本。登录会话、在线连接与活动战局位于 JVM 内存；重启、升级或恢复后需重新登录，旧战局精确回合无法恢复。PG 保存已提交的角色、物品、进度及聊天；读取当前战局时会清理找不到内存战局的遗留占用。网络断线或页面刷新时，后端未重启才可恢复原内存战局。

`dc stop` 或 `dc down` 不会主动删除命名卷；生产运维不使用 `down -v`、卷清理或删除 daemon 数据目录。恢复演练应单独记录，不能仅凭成功导出或健康检查宣称恢复验证通过。
