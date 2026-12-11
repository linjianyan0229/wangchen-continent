# Phase 6：全链路联调与部署

验收日期：2026-12-11。版本：v0.1.0。

## 已验证

- 前端固定 openapi-typescript 7.13.0，提交规范化的 34 路径 schema 与生成类型；离线检查、重复生成、运行后端契约比较、故意漂移拒绝及 TypeScript 构建通过。REST 请求路径和请求体引用生成契约；Map/Object 业务响应和 WS 仍保留显式业务类型。
- 后端完整重新运行：234 单元测试与 110 真实 PostgreSQL 集成测试，失败、错误、跳过均为 0。本地日志仅保存在忽略提交的 `.local/phase6-backend-verify.log`。
- Linux 测试服务器实际执行 `docker compose up --build -d --wait`，PostgreSQL、Java 21 后端、Vue/Nginx 三容器全部 healthy。生产 Compose 只暴露 Web；数据库与后端仅容器内访问。
- 经过 Nginx 的 REST、SPA 刷新及 HTTP 401 正常；两条独立 WebSocket 完成握手、心跳、在线名单、双向世界聊天。
- 两个新建隔离验收账号完成创角、挂机领取、随机分支奇遇、战斗施法扣 MP、回春丹/回灵丹、REST 权威战局恢复、击杀奖励、武器护甲穿戴、丹药保证突破至炼气后期、幽雾竹林解锁/换图及第二连接实时系统播报。资源仅通过临时验收 GM 发给这两个账号。
- 停止全部三个容器，关闭首用户 GM，再启动；重新登录后角色 ID、道号、境界、世界聊天记录保留。PG 持久卷未删除。认证会话及精确战局仍按既有单实例边界处理。
- 公网 HTTPS 登录页面正常显示。双浏览器完整界面验收受浏览器控制连接超时影响，尚未全部通过；双客户端网络全流程验收已完成。Phase 5 的完整界面与多尺寸玩法验收见其独立记录。

## 自动构建与发布

公开仓库：`linjianyan0229/wangchen-continent`。CI 对 main、PR 和手动触发运行后端全测、OpenAPI 离线/运行时比较、前端构建、Compose 双客户端玩法及重启持久性；tag v* 先校验 Java/npm 版本，再执行相同检查，构建双镜像并发布 JAR、前端压缩包、部署源码和 SHA256SUMS。实际 Actions/Release 结果将在运行后补记，不能以 YAML 存在代替通过。

未提交 `.local`、运行数据、真实密码、会话 token 或 SSH 访问凭据。字体及依赖许可随源码与前端制品保留；未为来源未单独授权的原始图像擅自添加开源授权声明。

## 测试服务器运行约定

服务器已有其他项目，数据盘接近满载。为本项目建立独立 Docker/containerd systemd 服务与系统盘数据目录，未重启现有 Docker 服务、未删除其他项目镜像或缓存。部署目录是 `/data/workspace/wangchen-continent`，容器与卷使用独立项目名。维护时设置 `DOCKER_HOST=unix:///run/wangchen-docker.sock`；进程数据根为 `/opt/wangchen-docker/data-v2` 与 `/opt/wangchen-docker/containerd`。

此隔离 daemon 是该测试机的运维适配，不是项目的一般启动前置条件。公网入口由服务器端口发布服务提供，只有测试机运行时可用；SSH 访问用户名不属于游戏入口。数据库备份应使用该 Compose 项目的 pg_dump，升级前保留备份与旧版本标签。
