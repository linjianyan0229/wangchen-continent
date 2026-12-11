# Phase 6：全链路联调与部署

验收日期：2026-12-11（Asia/Shanghai）。版本：v0.1.0，标签提交 `3239f97be6cb49e85fade0bb0ce7224277ccdbb3`。实现、测试服务器部署与自动发布已完成；完整双浏览器界面验收因控制连接超时仍待补，不宣称本阶段全部验收通过。

## 已验证

- 前端固定 openapi-typescript 7.13.0，提交规范化的 34 路径 schema 与生成类型；离线检查、重复生成、运行后端契约比较、故意漂移拒绝及 TypeScript 构建通过。REST 请求路径和请求体引用生成契约；Map/Object 业务响应和 WS 仍保留显式业务类型。
- 后端完整重新运行：234 单元测试与 110 真实 PostgreSQL 集成测试，失败、错误、跳过均为 0。本地日志仅保存在忽略提交的 `.local/phase6-backend-verify.log`。
- Linux 测试服务器实际执行 `docker compose up --build -d --wait`，PostgreSQL、Java 21 后端、Vue/Nginx 三容器全部 healthy。生产 Compose 只暴露 Web；数据库与后端仅容器内访问。
- 经过 Nginx 的 REST、SPA 刷新及 HTTP 401 正常；两条独立 WebSocket 完成握手、心跳、在线名单、双向世界聊天。
- 两个新建隔离验收账号完成创角、挂机领取、随机分支奇遇、战斗施法扣 MP、回春丹/回灵丹、REST 权威战局恢复、击杀奖励、武器护甲穿戴、丹药保证突破至炼气后期、幽雾竹林解锁/换图及第二连接实时系统播报。资源仅通过临时验收 GM 发给这两个账号。
- 停止全部三个容器，关闭首用户 GM，再启动；重新登录后角色 ID、道号、境界、世界聊天记录保留。PG 持久卷未删除。认证会话及精确战局仍按既有单实例边界处理。
- 公网 HTTPS 登录页面正常显示；公网 HTTPS 登录及携带精确 Origin 的 WSS 握手/心跳通过。双浏览器完整界面验收受浏览器控制连接超时影响，尚未全部通过；双客户端网络全流程验收已完成。Phase 5 的完整界面与多尺寸玩法验收见其独立记录。

## 自动构建与发布

公开仓库：[linjianyan0229/wangchen-continent](https://github.com/linjianyan0229/wangchen-continent)。CI 对 main、PR 和手动触发运行后端全测、OpenAPI 离线/运行时比较、前端构建、Compose 双客户端玩法及重启持久性；tag v* 先校验 Java/npm 版本，再执行相同检查，构建双镜像并发布 JAR、前端压缩包、部署源码和 SHA256SUMS。

未提交 `.local`、运行数据、真实密码、会话 token 或 SSH 访问凭据。字体及依赖许可随源码与前端制品保留；未为来源未单独授权的原始图像擅自添加开源授权声明。

实际 [main CI 48730304335](https://github.com/linjianyan0229/wangchen-continent/actions/runs/48730304335)（提交 `3239f97`）已成功完成，包含 344 后端测试、OpenAPI 离线/运行时校验、前端构建、Compose 玩法和重启持久性。最初 service health 参数单引号被 runner 拆分，已修为双引号后重新通过。

[v0.1.0 发布 48731109170](https://github.com/linjianyan0229/wangchen-continent/actions/runs/48731109170) 已成功；首次后端镜像下载父 POM 遇 Maven Central HTTP 429，同标签重跑失败任务后恢复。已于 2026-12-11 14:58:18（Asia/Shanghai）创建公开 [v0.1.0 Release](https://github.com/linjianyan0229/wangchen-continent/releases/tag/v0.1.0)。已发布标签未移动。

服务器实际下载所有附件并执行 `sha256sum -c SHA256SUMS`，三个文件均为 `OK`：

| 制品 | SHA-256 |
| --- | --- |
| `wangchen-server-0.1.0.jar` | `b2a5a21ef2ec7d34915cddf521e37da9970d5da26065b7ee121d354421f278be` |
| `wangchen-web-0.1.0.tar.gz` | `17f8f41252fe5be37e5a9541a6470da4ad4c50a1ebf621f48522d106d9e88d64` |
| `wangchen-continent-0.1.0-deploy.tar.gz` | `35c9a5e32c88cbcbae88428ffcaa8f0c7679bf2f37aa8bf71b4e366c3ce67605` |

两个公开镜像均在未登录 Registry 的测试机成功拉取，并已使用 `docker compose up -d --no-build --wait` 切换运行：

| 镜像 | Registry digest |
| --- | --- |
| `ghcr.io/linjianyan0229/wangchen-continent-server:v0.1.0` | `sha256:9ca259fbd2bd6283968c848162c99808e16ef4a2bdfe4e962f27c5161b4a93f8` |
| `ghcr.io/linjianyan0229/wangchen-continent-web:v0.1.0` | `sha256:2280685bc7cf4bf82fc8c3611b33cd210a6300853bbcb920c0fd0de189874591` |

正式镜像切换后 PostgreSQL、server、web 全部 healthy；再次执行 `persistence`，角色进度和聊天保留。公网 HTTPS 认证登录及携带精确 Origin 的 WSS 心跳复查通过。

## 测试服务器运行约定

服务器已有其他项目，数据盘接近满载。为本项目建立独立 Docker/containerd systemd 服务与系统盘数据目录，未重启现有 Docker 服务、未删除其他项目镜像或缓存。部署目录是 `/data/workspace/wangchen-continent`，容器与卷使用独立项目名。维护时设置 `DOCKER_HOST=unix:///run/wangchen-docker.sock`；进程数据根为 `/opt/wangchen-docker/data-v2` 与 `/opt/wangchen-docker/containerd`。

此隔离 daemon 是该测试机的运维适配，不是项目的一般启动前置条件。公网入口由服务器端口发布服务提供，只有测试机运行时可用；SSH 访问用户名不属于游戏入口。数据库备份应使用该 Compose 项目的 pg_dump，升级前保留备份与旧版本标签。

本次升级前已生成 `.local/pre-release.dump`（0600）；临时 GM 已精确降为 PLAYER，最终两个验收账号均为 PLAYER，无 GM，`FIRST_USER_GM=false`。数据库口令使用强随机值，`.env` 为 0600。单后端、内存会话/战局边界保持不变，重启后需重新登录。备份恢复、版本升级和此服务器的独立 Docker 维护命令见 [OPERATIONS.md](OPERATIONS.md)。

## 待补验项

恢复浏览器控制后，在两个独立浏览器窗口使用隔离账号实测创角 → 挂机收功 → 奇遇/战斗 → 神通/丹药击杀 → 装备/突破/开图 → 世界聊天，并确认界面与控制台无报错。现有双 WebSocket 网络全流程、Phase 5 本机界面/多尺寸证据及公网登录页观察均不替代此项。
