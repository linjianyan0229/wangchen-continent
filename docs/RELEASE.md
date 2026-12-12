# 构建与版本发布

公开仓库为 `linjianyan0229/wangchen-continent`，首个版本为 `v0.1.0`。工作流只使用 GitHub 的临时 `GITHUB_TOKEN`，不需要测试服务器地址、SSH 用户名、数据库生产密码或个人访问令牌。

`v0.1.0` 已于 2026-12-11 发布：[下载制品](https://github.com/linjianyan0229/wangchen-continent/releases/tag/v0.1.0)、[成功的发布工作流](https://github.com/linjianyan0229/wangchen-continent/actions/runs/48731109170)。两个版本镜像均已实际匿名拉取并在测试机运行，三份下载附件的校验通过；完整记录和保留的界面验收项见 [PHASE6_ACCEPTANCE.md](PHASE6_ACCEPTANCE.md)。

## 持续验证

`.github/workflows/ci.yml` 在推送 `main`、以 `main` 为目标的 pull request，以及手动 `workflow_dispatch` 时运行；版本发布也会复用这个工作流。默认权限只有 `contents: read`，checkout 不保留 Git 凭据。

验证顺序：

1. Java 21 / Temurin，执行 `mvn -B -ntp --file server/pom.xml verify -Pintegration`。PostgreSQL 16 服务使用临时 `wangchen_test` 数据库，通过 `TEST_DATABASE_URL`、`TEST_DATABASE_USERNAME`、`TEST_DATABASE_PASSWORD` 连接。Maven 不使用并行构建。
2. Node 22，执行 `npm --prefix web ci`、`npm --prefix web run api:check`。后者只比较提交的 OpenAPI 快照与生成类型，不需要访问运行中的服务。
3. 启动刚构建的 JAR，轮询 `/actuator/health` 至 `UP`，设置 `OPENAPI_URL=http://127.0.0.1:18080/v3/api-docs`，执行 `npm --prefix web run api:check:live`。快照或 TypeScript 类型与真实接口漂移都会失败。
4. 执行 `npm --prefix web run build`，保存通过验证的 JAR 和前端 `dist` 为七天有效的 Actions artifacts。失败时另存测试报告及后端启动日志。
5. 在独立 runner 上，以每次运行唯一的 Compose 项目名构建完整栈；只有前端端口 `127.0.0.1:18000` 对 runner 开放。使用 `docker compose up --wait` 等待所有健康检查。
6. 临时空数据库开启 `FIRST_USER_GM=true`，执行主线维护的 `scripts/smoke-deployment.mjs prepare`、`test`：双 WebSocket 聊天、挂机、探索奇遇、施法服药与战斗胜利、装备、破境开图。状态文件仅保存在 `.local/ci-smoke.json`，不上传为制品。
7. 关闭首次注册 GM，停止 PostgreSQL、后端和 Nginx 后重新启动，执行 `persistence` 检查角色进度和聊天记录。Nginx 同步重启以刷新可能重建的后端地址。无论成功失败，最后仅删除本次 CI 的 Compose 项目及临时卷。

工作流中的数据库密码是公开的临时 runner 测试值，不用于任何服务器。Compose 测试在后端验证结束后运行；镜像发布也在所有验证结束后运行。正式后端镜像使用 `deploy/server/Dockerfile.release`，直接复制本次 verify job 产出的已验证 JAR，避免镜像发布阶段再次下载 Maven 依赖。源码部署仍使用 `server/Dockerfile` 自行构建。

接口有意变更时，在本地后端启动后先审查新契约，运行 `npm --prefix web run api:update`（可用 `OPENAPI_URL` 指向自己的后端），一并提交 `docs/openapi/schema.json` 和 `web/src/types/openapi.generated.ts`。CI 不自动重写这些文件。

## 发布标签

发布前将以下版本统一，例如 `0.1.0`：

- `server/pom.xml` 的项目版本（不带 `-SNAPSHOT`）。
- `web/package.json` 的 `version`。
- `web/package-lock.json` 的顶层版本及 `packages[""]` 版本。

标签格式为 `v0.1.0` 或 `v0.2.0-rc.1`，不接受带 `+` 的构建元数据，以兼容容器镜像标签。可以先在仓库根目录运行：

```sh
python3 scripts/package-release.py check-version v0.1.0
```

确认提交已通过 CI 后，创建并推送标签：

```sh
git tag -a v0.1.0 -m "望尘大陆 v0.1.0"
git push origin v0.1.0
```

`.github/workflows/release.yml` 在推送 `v*` 标签时先检查标签与项目版本完全一致，再完整执行上述 CI，包括真实数据库、实时契约比较及 Compose smoke。任何验证失败均阻止发布。

发布产物：

| 产物 | 用途 |
| --- | --- |
| `wangchen-server-0.1.0.jar` | 已通过 Maven 与实时契约验证的可执行 Spring Boot JAR |
| `wangchen-web-0.1.0.tar.gz` | 已通过类型检查和构建的 `dist/`，包含前端静态资源及字体许可 |
| `wangchen-continent-0.1.0-deploy.tar.gz` | 当前提交的完整部署源码，含 Compose、Dockerfile、Nginx、构建输入、文档和许可 |
| `SHA256SUMS` | 三个发布文件的 SHA-256 校验值 |
| `ghcr.io/linjianyan0229/wangchen-continent-server:v0.1.0` | 后端 `linux/amd64` 镜像 |
| `ghcr.io/linjianyan0229/wangchen-continent-web:v0.1.0` | 前端及 Nginx `linux/amd64` 镜像 |

正式版本另外更新两个镜像的 `latest` 标签；含 `-` 的预发布版本只推送其完整版本标签，并创建 GitHub prerelease。镜像由同一已验证提交的 Dockerfile 构建，使用 OCI source/revision/version 标签关联公开仓库；前端构建显式传入 `nginx_config=./deploy/nginx` 额外上下文。两个镜像串行发布成功后，才创建 GitHub Release 并上传制品。普通 `main`/PR CI 不推送镜像。

Actions 均从 `actions/*` 或 `docker/*` 官方仓库选取已核对的固定提交 SHA，行内注释保留对应版本。仅镜像发布 job 具有 `packages: write`；仅 GitHub Release 发布 job 具有 `contents: write`。不向可复用 CI 传递任何秘密。

## 下载与部署

下载 Release 中的三个文件和 `SHA256SUMS`，在下载目录校验：

```sh
sha256sum --check SHA256SUMS
tar -xzf wangchen-continent-0.1.0-deploy.tar.gz
cd wangchen-continent-0.1.0
cp .env.example .env
```

在 `.env` 中设置独立的强数据库密码、浏览器实际访问的 `CORS_ALLOWED_ORIGINS` 和 `WEB_PORT`，以及匹配的镜像标签：

```dotenv
SERVER_IMAGE=ghcr.io/linjianyan0229/wangchen-continent-server:v0.1.0
WEB_IMAGE=ghcr.io/linjianyan0229/wangchen-continent-web:v0.1.0
FIRST_USER_GM=false
```

```sh
docker compose pull
docker compose up -d --no-build --wait
docker compose ps
```

首次 GHCR 发布后，仓库维护者需确认两个 package 的可见性为 Public，才能让未登录的部署服务器匿名拉取。公开源码仓库本身不保证新 package 自动公开；若部署端拉取提示未授权，在 GitHub 的两个 package 设置中检查可见性与仓库关联。CI 使用仓库临时令牌发布，无需为此添加服务器凭据。

也可以从部署源码包执行 `docker compose up -d --build --wait` 自行构建。要求 Docker Compose 2.17+ 和 BuildKit，以支持前端 Nginx 的额外构建上下文；实际使用建议采用当前受支持的 Docker/Compose。单独的前端压缩包只包含静态站点，不包含 `/api` 和 `/ws` 反代服务，请结合源码包中的 Nginx 配置部署。

后端保持单实例：登录会话、在线连接与活动战局在内存中，重启后需重新登录；数据库卷保留已经提交的角色、物品、进度和聊天。更新前先备份数据库，备份恢复、版本升级与回退步骤见 [OPERATIONS.md](OPERATIONS.md)。

## 失败处理与本地打包

在 Actions 页面检查失败的具体 job；验证失败时修正代码并发布新标签。不要移动已对外发布的标签。仅网络、Registry 或 Release 上传暂时失败时，可对同一标签在 Actions 中重跑失败 job。Release 上传支持重跑并覆盖同名资产；整个发布使用标签互斥，避免同一标签同时上传。

本地需要 Java 21、Node 22、Maven、Git 和 Python 3.11+，先执行测试和前端构建，再提交全部受跟踪的变更：

```sh
# 先为隔离的 _test 数据库设置 TEST_DATABASE_*
mvn -B -ntp --file server/pom.xml verify -Pintegration
npm --prefix web ci
npm --prefix web run api:check
npm --prefix web run build
python3 scripts/package-release.py package v0.1.0 --output .local/release
```

打包脚本只使用 Python 标准库，通过 `git archive HEAD` 导出当前已提交的源码；拒绝受跟踪的 `.local`、`.env`、`node_modules`、`target`、`web/dist` 和常见私钥文件，并要求源码含全部部署文件。输出目录必须为空，避免混入旧版本文件。JAR 和前端文件直接取已验证的构建产物，源码包完整保留提交中的许可说明。正式发布以 GitHub Release 工作流结果为准，本地打包不代替 CI 验证。
