# 望尘大陆

**v2.1.0 · 水墨山海** 开放 12 处野外修行地、12 座组队秘境和 8 座单人秘境。切换挂机地时会先结算收益，再切换洞府背景。炼丹炉收录 142 张丹方，可按功效、段位、品阶或材料筛选。新增 100 种丹药、20 种材料和 5 枚秘境钥匙，随身丹匣支持其中 72 种战斗丹药。

**v2.0.3 · 水墨山海** 将单人秘境和组队秘境合并到「秘境」页。原有的 `/solo-dungeon` 链接会打开单人秘境，历练场景栏只展示野外区域。天骄榜每页显示 10 位修士，宗门名册为道号留出了更多空间。储物袋和功法用灰、绿、蓝、紫、金区分五个品阶，选中后仍能看到品阶色和品阶名称。

从 v2.0.1 升级无需新增数据库迁移。本次更新保留原有的挑战次数、消耗和奖励规则。

**v2.0.1 · 水墨山海** 更新了 29 张场景、31 张角色与妖兽立绘和 6 张 NPC 画像。323 张图片优先从 CDN 加载，加载失败时自动切回本地，11 个视频保留在本地。功法与储物袋共用分栏和方格布局，战斗特效按新版立绘定位。挂机结算会保留不足一个单位的修为与灵石，破境前可以查看可用丹药及实际加成。

从 v1.0.0 升级前请[备份数据库](docs/OPERATIONS.md)。首次启动后端时，Flyway 会执行 V16 迁移，为角色保存挂机收益余数。

**v1.0.0 · 境界飞升** 开放至飞升仙尊，共 24 阶境界、8 关天劫与 7 处组队秘境。古剑试炼台、丹火心魔塔和太虚孤星狱支持单人挑战。每本每日免费通关两次，首通后可扫荡，孤星试炼令每天最多为每本加次三次。挑战和扫荡各消耗 5 点精力，失败保留次数和真实气血、灵力。详见 [境界与副本扩展方案](docs/V100_REALM_DUNGEON_EXPANSION_PLAN.md)。

**v0.9.0 · 丹道扩展** 新增丹道宗师与丹圣，分别在元婴后期和化神圆满开放逐级考核。炼丹炉支持按五个段位筛选 42 张丹方。新增的双回丹可在储物袋、单人战斗和组队秘境中同时恢复气血与灵力。详见 [丹道扩展计划](docs/V090_ALCHEMY_EXPANSION_PLAN.md)。

**v0.2.5 · 优化与修仙扩展** 已通过本地验收。储物袋支持按品阶回收装备，四个常用页面改为紧凑布局。境界扩展至渡劫初期，五处大境界关口需要亲自应劫。详见 [实施计划](docs/V02_OPTIMIZATION_PLAN.md) 和 [验收记录](docs/V025_ACCEPTANCE.md)。

- 炼气中期可花 500 灵石建宗。宗门支持直入或审批、每日供奉、五级灵脉、任免禅让与同宗传音。灵脉为全员提供 4%～20% 挂机修为增益和 10%～50% 调息加速。
- 洞府炼丹炉提供 10 分钟考核，化学基础与方程式各抽 5 题，至少答对 8 题且每类至少 3 题可授证；失败 5 分钟后可重考。每张丹方各需三种材料和灵石。成功有机会双倍出丹，失败消耗材料、保留灵石并获 5 修为。
- 坊市每人最多同时寄售 10 单，每单有效 72 小时。成交扣 5% 灵税，净款以飞书送达；下架或到期退还原物与装备词条。普通角色战死时销毁在售单、清理邮件并处理宗门继任或解散。
- 在坊市点「我要寄售」按图标选物，或在储物袋选中物品后点「寄售」。坊市的「价格参考表」按物品配置 `marketBasePrice` 给出基准单价。同物全服有效在售达到 4 / 7 / 10 单或 20 / 40 / 60 件时，建议单价下调 10% / 20% / 30%，按较高一档计算。法器每条词条另加建议单价的 10%，每级淬炼再加 75 灵石。可手填整单总价，行情变动不修改已有挂单。
- 未处于战斗或渡劫时，每 30 秒结算一次基础调息。身法影响逃跑、闪避与会心，战斗神通熟练度达 10、30、80 时升重，每重增加 8% 威力。设置中可切换动态场景；窄屏或触屏默认静态，系统减动、游戏减动或省流模式优先。

**v0.2.0 · 仙门同修** 的开发和独立环境验收记录见 [实施计划](docs/V02_PLAN.md) 与 [验收记录及修改清单](docs/V02_ACCEPTANCE.md)。下列发布记录属于历史版本。

**[v0.1.3](https://github.com/linjianyan0229/wangchen-continent/releases/tag/v0.1.3) 已发布并部署**，包含洞府三形象蒲团对齐、24 张战斗 VFX、结构化回合事件、四阶段战斗演出与像素合成音效。274 项单元测试、119 项 PostgreSQL 集成测试、55 项前端战斗运行测试、OpenAPI、容器玩法与重启检查通过；线上 69 个公开文件、登录及 WSS 心跳通过。完整文件与验收记录见 [洞府与战斗演出验收](docs/V01_COMBAT_JUICE_ACCEPTANCE.md)。

**[v0.1.1](https://github.com/linjianyan0229/wangchen-continent/releases/tag/v0.1.1) 已发布并部署**，包含精力节奏、新素材、天骄榜和单 IP 存活账号/死亡重修优化。264 项单元测试、119 项 PostgreSQL 集成测试、前端构建、OpenAPI 比对、云端容器玩法/重启与公网 45 文件校验全部通过；完整记录见 [v0.1.1 验收](docs/V011_ACCEPTANCE.md)。

小圈子多人在线 Web 像素风文字修仙游戏。玩法、视觉与技术规范以 [EXECUTION_PLAN.md](EXECUTION_PLAN.md) 为准。

已实现 **v0.1 / Phase 1–5**：工程与数据层、挂机/突破/装备/功法、探索与手动战斗、世界聊天/在线播报，以及素材切图和像素风前端。现可注册登录 → 创角 → 洞府挂机/收功 → 独立选区探索/分支奇遇 → 遭遇战斗/施法服药/胜利结算 → 装备与功法成长 → 突破开图，并与在线道友实时传音。**v0.1.0 已发布并部署到测试服务器**：Phase 6 的完整容器栈、344 项后端测试、真实双 WebSocket 玩法冒烟、重启持久性、GitHub CI 与自动版本发布均通过。公网 HTTPS 登录与 WSS 心跳通过；完整双浏览器界面验收因控制连接超时仍待补验。

公开仓库：[linjianyan0229/wangchen-continent](https://github.com/linjianyan0229/wangchen-continent)。下载 [v0.1.0](https://github.com/linjianyan0229/wangchen-continent/releases/tag/v0.1.0)，版本构建与镜像部署见 [docs/RELEASE.md](docs/RELEASE.md)，备份、恢复与升级见 [docs/OPERATIONS.md](docs/OPERATIONS.md)；阶段证据见 [docs/PROGRESS.md](docs/PROGRESS.md)、[Phase 6 验收](docs/PHASE6_ACCEPTANCE.md) 与 [Phase 5 验收](docs/PHASE5_ACCEPTANCE.md)。

GM 发放资源/物品与配置重载也已接入。**战斗默认开启**（`BATTLE_ENABLED=true`），符合地区与境界条件的 COMBAT 事件已进入探索抽取池。世界、系统与宗门频道已开放，队伍频道暂未开放。详细实现及历史验证记录见 [docs/PROGRESS.md](docs/PROGRESS.md)。

## Docker 快速启动

需要 Docker Engine 或 Docker Desktop、**Docker Compose ≥ 2.17 和 BuildKit**。前端 Dockerfile 使用额外的 Nginx 构建上下文，旧版 Compose 不支持。以下命令在仓库根目录运行，无需本机预装 Java、Maven 或 Node。

```sh
git clone https://github.com/linjianyan0229/wangchen-continent.git
cd wangchen-continent
cp .env.example .env
```

启动前将 `.env` 的 `POSTGRES_PASSWORD` 设置为独立的强随机密码；例如 Linux/macOS 使用 `openssl rand -hex 32`，PowerShell 7 使用 `[Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))` 生成后写入该字段。按需设置 `WEB_PORT`（默认 `8080`）及 `WEB_BIND_ADDRESS`；仅本机体验可将后者设为 `127.0.0.1`。通过域名访问时，将 `CORS_ALLOWED_ORIGINS` 设置为浏览器实际来源，包含协议及非默认端口。`.env` 已被忽略，不要提交真实密码。

```sh
docker compose up --build -d --wait
docker compose ps
```

默认打开 `http://localhost:8080`，注册并创角；调整端口后使用对应的 `WEB_PORT`。Compose 启动 PostgreSQL、单实例 Spring Boot 后端、前端静态站点与 Nginx，等待三者健康检查通过。**生产配置只有 web 映射宿主机端口**，数据库与后端仅在容器网络中互通。Nginx 同源转发 `/api`、为 `/ws` 保留 WebSocket 升级头，并支持前端路由刷新。宿主机的 `SERVER_PORT`、`POSTGRES_PORT` 仅供下方 dev override 使用，不影响生产入口。

```sh
docker compose logs --tail=100 web server postgres
docker compose down
# 修改源码后重建并等待健康
docker compose up --build -d --wait
```

`docker compose down` 保留命名数据库卷；`down -v` 会删除存档。更新前先备份 PostgreSQL，并保留原 `.env` 与数据库卷；已有卷中的数据库密码不会因修改 `.env` 自动轮换。单独重建后端容器后执行 `docker compose restart web`，以便 Nginx 重新解析可能变化的后端地址。

**只支持单个后端实例**：登录会话、在线连接及活动战局保存在进程内，不能使用 `--scale server=...` 横向扩容。服务重启后需重新登录，旧战局精确回合不恢复；已经提交的角色进度、物品和聊天保存在 PostgreSQL。Phase 6 已验证全部三容器停止后重新启动，重新登录时角色 ID、道号、境界和世界聊天记录保留。

## v0.2.5 升级与内容审核

升级前按 [运维说明](docs/OPERATIONS.md) 备份数据库。Flyway 启动时依次执行尚未应用的迁移。V4 增加社交经济、考核与审核记录，V5 为既有角色一次性补齐灵根面板属性，V6 新增 `tribulation_logs` 天劫审计表及玩家时间索引。原 1～7 阶的境界代码和序号沿用旧存档。进行中的天劫存放在 `players.flags`，重新登录后仍可继续未过期的波次。正式环境保留 `ENFORCE_SINGLE_ACCOUNT_PER_IP=true`。

道号、世界与宗门聊天、宗门名、公告和申请留言共用审核服务。内置规则经 NFKC 归一化、去干扰符、关键词索引和正则匹配，结合修仙词白名单识别色情、暴露、暴力、灰产、广告、链接和政治七类内容。违规写入 `moderation_logs`，角色在 10 分钟内累计 5 次触发 10 分钟禁言。

默认使用仓库内的精简规则。可在本机 `.local/moderation/extra.json` 添加私有规则，例如 `{"keywords":{"AD":["示例推广词"]}}`。不要将私有词库提交到仓库。Compose 的 `.env` 示例：

~~~dotenv
MODERATION_RULES_DIR=./.local/moderation
MODERATION_EXTRA_RULES_PATH=/run/wangchen/moderation/extra.json
~~~

第一项是宿主机目录，第二项是容器内只读文件路径。直接运行 Java 时，第二项填写进程可读的本机文件路径。首次设置变量需重建容器；只修改文件内容时，可由 GM 调用 `POST /api/gm/reload-data` 重载。不启用私有规则时将路径留空。

## Windows 本地启动

本机开发与验收使用系统 PostgreSQL 18，监听 `127.0.0.1:5432`。请先准备开发库 `wangchen` 和独立测试库 `wangchen_test`。在已忽略的 `.local/local-db.env` 中按每行 `KEY=VALUE` 填写以下配置，勿提交凭据。

- `SPRING_DATASOURCE_URL` 为 `jdbc:postgresql://127.0.0.1:5432/wangchen`
- `TEST_DATABASE_URL` 为 `jdbc:postgresql://127.0.0.1:5432/wangchen_test`
- `SPRING_DATASOURCE_USERNAME` 和 `SPRING_DATASOURCE_PASSWORD` 为本机数据库账号和密码

在项目根目录使用 PowerShell 7 启动后端。已安装 Java 21 和 Maven 时可跳过工具引导。

```powershell
python scripts/bootstrap_local_tools.py
.\scripts\start-local.ps1 -UseSystemPostgres
```

首次引导下载 Java 21、Maven 3.9.11 与 PostgreSQL 16.11，约 540 MB。再次运行会复用已安装的工具。Java/Maven 位于忽略提交的 `.local/tools/`。使用 `-UseSystemPostgres` 时脚本直接连接系统数据库，便携版不会启动。

- 服务端口：`http://127.0.0.1:18080`
- Swagger：`http://127.0.0.1:18080/swagger-ui.html`
- OpenAPI：`http://127.0.0.1:18080/v3/api-docs`
- 健康检查：`http://127.0.0.1:18080/actuator/health`

另开终端启动前端（Node 22.12+ 或兼容的较新版本）：

```powershell
Set-Location web
npm.cmd ci
npm.cmd run dev
```

打开 `http://127.0.0.1:5173` 自行注册并创角。Vite 将 `/api` 和 `/ws` 代理到本地后端 `18080`，更换后端端口时同步修改 `web/vite.config.ts` 的两个代理目标。会话 token 存于 localStorage 的 `wangchen-token`；服务重启或账号顶号后需重新登录。

`start-local.ps1` 在前台运行后端，按 Ctrl+C 结束后端。系统 PostgreSQL 由 Windows 服务管理。仅在明确需要便携环境时省略 `-UseSystemPostgres`，原有便携版默认使用 `127.0.0.1:55432`，位置记录在 `.local/runtime.json`，可用 `.\scripts\stop-local.ps1` 关闭便携实例。

## Docker 开发模式与自备 Java / Maven

开发模式显式叠加 `docker-compose.dev.yml`，才将 PostgreSQL 与后端端口绑定到宿主机回环地址：默认数据库 `127.0.0.1:55432`、后端 `http://127.0.0.1:18080`。端口分别由 `.env` 的 `POSTGRES_PORT`、`SERVER_PORT` 控制；不要与已运行的本地脚本服务占用同一端口。以下两种方式择一，仍使用同一 Compose 项目和数据库卷；已有全栈运行时先执行 `docker compose down`，再切换开发方式。

只启动容器数据库，在本机使用已安装的 Java 21 / Maven 3.9+ 运行后端（PowerShell 7）：

```powershell
# 已按 Docker 快速启动章节配置 .env
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d --wait postgres
$env:SPRING_DATASOURCE_URL = 'jdbc:postgresql://127.0.0.1:55432/wangchen'
$env:SPRING_DATASOURCE_USERNAME = 'wangchen'
$env:SPRING_DATASOURCE_PASSWORD = Read-Host '输入 .env 中的 POSTGRES_PASSWORD' -MaskInput
$env:SERVER_PORT = '18080'
mvn -B -ntp --file server/pom.xml spring-boot:run
```

如修改 `.env` 的数据库名、用户名或数据库端口，同步调整上述连接参数。也可以连同后端一起放入容器，`server` 会按依赖启动数据库，无需本机安装 Java/Maven：

```sh
docker compose -f docker-compose.yml -f docker-compose.dev.yml up --build -d --wait server
```

然后在 `web/` 执行 `npm ci`、`npm run dev` 启动 Vite；默认代理目标是后端 `18080`。开发模式可直接访问后端 `/v3/api-docs`、`/swagger-ui.html` 和 `/actuator/health`；生产 Nginx 默认不发布这些调试端点。开发操作完成后使用相同的 `-f docker-compose.yml -f docker-compose.dev.yml` 参数执行 `down`。

## OpenAPI 类型生成

前端固定使用 `openapi-typescript@7.13.0`，已提交规范化的 `docs/openapi/schema.json` 和 `web/src/types/openapi.generated.ts`。在仓库根目录执行：

```sh
npm --prefix web ci
# 离线生成：无需运行后端
npm --prefix web run api:generate
# 离线校验：不写文件，过期或漂移时退出码为 1
npm --prefix web run api:check
# 从开发后端更新 schema 和类型
npm --prefix web run api:update -- --url http://127.0.0.1:18080/v3/api-docs
# 只读比较运行后端、已提交 schema 和生成类型
npm --prefix web run api:check:live -- --url http://127.0.0.1:18080/v3/api-docs
npm --prefix web run build
```

在线命令支持 `OPENAPI_URL`，默认读取本机 `18080`，`--url` 优先。CI 应执行离线检查，并在启动后端后执行在线检查；只有离线检查无法发现后端代码相对快照的变化。接口有意变更时审阅并一并提交 schema 与类型，CI 不自动更新。REST 路径、请求体和已有明确 schema 的字段引用生成类型；仍为 `Map<String,Object>` / `Object` 的业务响应及 WebSocket 战斗协议保留手写类型。完整用法见 [docs/openapi/USAGE.md](docs/openapi/USAGE.md)。

## 自动构建与版本发布

已配置 `main` / PR 的 GitHub Actions 验证及 `v*` 标签发布工作流，覆盖后端测试、OpenAPI 漂移、前端构建和完整容器冒烟。[v0.1.0 自动发布](https://github.com/linjianyan0229/wangchen-continent/actions/runs/48731109170) 已成功，产出 JAR、前端静态包、部署源码包、SHA-256 校验文件及两个公开 GHCR 镜像。测试服务器已匿名拉取版本镜像并切换运行，三份附件的 SHA-256 校验通过。发布步骤、下载部署和镜像可见性要求见 [docs/RELEASE.md](docs/RELEASE.md)。

## 游戏平台接入

可选的 [star-wangcheng 平台登录](docs/LINYAN.md) 支持签名推送和一次性票据。未配置平台凭据时，仍可使用原有的账号密码登录。

## 管理后台

独立账号以 `ADMIN` 身份登录后直接进入 `/admin`，无需创角。后台仅提供用户查询、发布系统频道广告和查看大陆全物资目录。开放注册不会授予管理权限。开通、停用与验证步骤见[管理后台使用说明](docs/ADMIN.md)。

## 验证注册、登录、创角

```powershell
$base = 'http://127.0.0.1:18080'
$credentials = @{ username = (Read-Host '输入注册账号'); password = (Read-Host '输入注册密码' -MaskInput) } | ConvertTo-Json
Invoke-RestMethod "$base/api/auth/register" -Method Post -ContentType 'application/json; charset=utf-8' -Body $credentials
$login = Invoke-RestMethod "$base/api/auth/login" -Method Post -ContentType 'application/json; charset=utf-8' -Body $credentials
$headers = @{ satoken = $login.data.tokenValue }
$role = @{ daoName = '青山散人'; avatarCode = 'actor_cultivator_cyan' } | ConvertTo-Json
Invoke-RestMethod "$base/api/player/create" -Method Post -Headers $headers -ContentType 'application/json; charset=utf-8' -Body $role
Invoke-RestMethod "$base/api/player/me" -Headers $headers
```

账号 3～32 字，密码至少 8 字且 UTF-8 最多 72 字节；密码不会自动去空格。道号 2～10 字、全服唯一，每账号一个角色。可选形象为 `actor_cultivator_cyan`、`actor_cultivator_white`、`actor_cultivator_elder`。灵根由后端随机签发。创角事务赠送回春丹 5、回灵丹 3、破境丹 1，以及引气诀、青锋剑气与八卦护体金光；重复或并发创角不会重复发放。

游戏 API 的标准响应为 `{ code, message, aiNotice, data }`，`code=0` 表示成功，错误同时使用对应 HTTP 4xx/5xx 状态。登录返回 `tokenName`、`tokenValue`、`userId`、`role`、`hasPlayer`。后续请求携带 `satoken` 请求头。注册不会自动登录。新登录会令同账号旧 token 失效，登出调用 `POST /api/auth/logout`。内存 Sa-Token 会话在服务重启后失效。

游戏 API 的 JSON 成功和错误响应、[平台推送回执](docs/LINYAN.md)及服务端 WebSocket JSON 消息都在顶层提供只读字符串 `aiNotice`，说明中英文自动化访问限制。该提示仅告知访问规则，不执行拦截。客户端继续按原有业务字段处理消息，无需回传此字段。无响应体的请求（如缓存命中的 HTTP 304）保持原样。

新用户默认 `PLAYER`。显式设置环境变量 `FIRST_USER_GM=true` 后，仅空账号库的首位注册用户可获得 `GM`；已有用户不会被提升。GM 入口仅 GM 角色可见，服务端每次从数据库检查角色和账号状态。

## 修行篇操作与规则

自 v0.5.1 起，风灵根的身法加成按加成前身法的 6% 四舍五入，最低加 2 点。已有角色在下一次穿脱装备、突破成功等属性重算时生效，单独登录不会触发重算。

在洞府「收功」后打开「突破境界」，可以查看所需修为、灵石缺口、有效丹药、成功率和晋阶后的属性。当前共 15 阶，最高为渡劫初期。炼气后期、筑基初期、金丹初期、元婴初期分别解锁幽雾竹林、赤炎古道、落雷绝渊、太虚星海。紫霄雷宫、赤炎龙墟和混沌仙墟仅预览入境条件与钥匙数量，组队进入留至 v0.3。

叩关会消耗所选丹药和灵石。成功晋阶才扣除全额所需修为，保留多余修为并回复全部气血与灵力。叩关未成按下表扣除本阶所需修为的一部分，向上取整。各行有多个数值时，顺序与当前阶位一一对应。

| 当前阶位 | 叩关灵石 | 失败折损 | 丹药加成上限（百分点） |
| --- | ---: | ---: | ---: |
| 1～3 · 炼气初期至后期 | 均为 0 | 10% | 100 |
| 4～5 · 炼气大圆满、筑基初期 | 30 / 60 | 12% | 35 / 40 |
| 6～8 · 筑基中期、金丹初期至中期 | 120 / 200 / 320 | 15% | 35 / 40 / 40 |
| 9～11 · 金丹后期、元婴初期至中期 | 500 / 800 / 1,200 | 18% | 32 / 38 / 38 |
| 12～13 · 元婴后期、化神初期 | 1,800 / 2,800 | 20% | 30 / 35 |
| 14 · 化神圆满 | 4,500 | 22% | 28 |

单次可选一种破境丹药，最多 100 颗。先按本阶上限计算丹药加成，再限制总成功率。1～3 阶可达 100%，其余可突破境界最多 95%。

- 破境丹在炼气和筑基每颗加 20 个百分点，金丹加 10，元婴起无效。
- 凝婴灵丹从金丹起可用，每颗加 22 个百分点，元婴加 10，化神起无效。
- 化神天丹从元婴起可用，每颗加 20 个百分点，化神加 10。
- 九转渡劫金丹从元婴后期起可用，每颗加 25 个百分点。引劫时额外获得最大气血 20% 的开场护盾，多颗不叠加护盾。

### 渡雷劫

第 4、6、9、12、14 阶叩关成功后，分别迎来 3、6、6、9、9 道天雷。引劫前可选一颗护心避雷丹，整场雷伤降低 25%。渡劫护心佩和混沌青莲灯分别提供 12% 和 15% 雷伤减免。雷灵根另有 15% 减免。

- **真元硬抗**消耗最大灵力的 10%，本波减伤 30%。灵力不足时仅减伤 10%。
- **引雷避劫符**使本波减伤 60%，每劫最多使用 3 张。
- **服丹续命**可补气血或灵力，服药不推进波次，每劫合计最多 3 颗。
- **散功避劫**可主动保命，气血变为上限的 20%，按当前阶位的失败比例扣修为。自引劫起满 15 分钟未结束则自动散功。

**致命雷击有永久删号风险。** 晋筑基时致命只会重伤，保留 20% 气血并损失所需修为的 15%。从晋金丹开始，致命时优先消耗 1 个替劫灵偶，保留 15% 气血并按失败结算。普通玩家没有灵偶时会永久陨落。

## 世界传音与在线道友

进入游戏后，右侧「山海传音」使用世界频道发言，Enter 发送，输入法组词期间 Enter 不发送；手机点击「传音」打开抽屉。每条最多 500 个 Unicode 字符，前后端均限制同角色至少间隔 1.5 秒，多标签页共用服务端限流。系统频道只读，宗门频道仅同宗成员可发送和查看，队伍频道暂未开放。

聊天与战斗共用页面内唯一 WebSocket，每 25 秒心跳，断线按 1/2/5/10 秒退避重连；结果未知的聊天和战斗指令均不会自动重放。消息仅在收到服务端确认后显示，历史与推送按消息 ID 合并去重，每频道最多保留 200 条并使用虚拟滚动。

「在线道友」按角色合并多个标签页，名册显示道号、境界和当前探索地区。登出、顶号立即移除失效连接；服务端定期清理过期或停用账号连接。在线与战局仍只支持单后端实例。

成功突破、渡劫功成或陨落，以及 `monsters.json` 中 `drops[].broadcast=true` 的稀有掉落均在事务提交后全服播报。雷纹玄豹、赤炎蛟蛇和太虚剑灵共新增 14 条标星掉落播报。普通掉落不触发，事务回滚时不发送系统消息。

历史接口为 `GET /api/chat/history?channel=WORLD|SYSTEM&limit=50&beforeId=<可选游标>`，返回按 ID 升序排列的消息数组；limit 为 1–100，beforeId 为正整数。`GET /api/chat/online` 返回在线人数与角色列表。两接口都要求有效账号与已创建角色。

储物袋点击藏物查看详情。回春丹、大还丹补气血，回灵丹、紫元聚灵丹补灵力。每次服用一颗，对应属性已满时不扣药。破境丹药在突破弹窗使用，凝元散可在战斗中使用。战斗丹药由后端事务扣除库存，并检查冷却与单场使用上限。装备包含配置基础属性与生成时持久化的随机词条，替换会将旧装备收回背包，同槽只能穿一件。反复穿脱不会重掷词条或回血；卸装降低上限时截断当前气血/灵力。

储物袋可在详情中回收单件法器，也可点击「批量回收」按凡品、灵品、玄品快捷选择。地品和天品需手选，并在确认时单独警示。战斗或渡劫中不能回收。服务端仅接受背包中未穿戴、数量为 1 的装备，优先使用配置 `recycleStones`，缺省按凡、灵、玄、地、天五阶取 15、45、120、320、800 灵石。每条词条加基础价的 10%，每件向下取整后汇总。带一条词条的灵品可得 49 灵石。

探索「古剑残响」可获得青锋玉剑或八卦护心镜，「无名古碑」可获得回春灵符录；幽雾竹林「迷路同门」的护送选项可获得青云功卷，引雷残卷仍可通过对应奇遇取得。书卷学习检查境界、归属和已学状态，重复学习不会扣书；学会后在功法页选择主修或装入 1～4 号神通槽。引气诀主修增加 5% 挂机修为，青云吐纳功增加 12% 与 20 灵力上限；换主修先按旧功法结算。占用的神通槽被替换后，原神通成为未装配状态。熟练度已接入胜利结算：战斗神通按本场实际释放次数增长，当前主修功法每次胜利增加 1。

计划书接口均已提供：`GET /api/items`、`POST /api/items/{id}/use`、`POST /api/items/{id}/equip`、`POST /api/items/unequip/{slot}`、`GET /api/skills`、`POST /api/skills/main`、`POST /api/skills/equip-slot`；前端同时可使用 `/api/item/*`、`/api/skill/*` 别名。

| 接口 | 用途 |
| --- | --- |
| `POST /api/v1/item/recycle` | 单件或批量回收，提交 `{ "itemIds": [101, 102] }`，限 1～50 个不同的正整数 ID。重复 ID 返回 400。任一件归属或状态不符则整批返回 409。 |
| `GET /api/v1/player/breakthrough-preview` | 查询当前突破条件、可选丹药和天劫要求。 |
| `POST /api/v1/player/breakthrough` | 普通突破，提交 `{ "pillCount": 1, "pillCode": "elixir_breakthrough" }`。 |
| `POST /api/v1/player/tribulation/start` | 在天劫关口叩关，沿用破境丹参数，可另传 `wardPillItemId`。 |
| `GET /api/v1/player/tribulation/current` | 读取未结束的天劫会话或结算超时。 |
| `POST /api/v1/player/tribulation/action` | `actionType` 支持 `ENDURE`、`TALISMAN`、`HEAL`、`ABORT`。页面随请求提交当前 `sessionId` 和 `revision`，过期操作返回 409。服丹可指定 `itemId`。 |

以上接口也保留去掉 `/v1` 的路径。`POST /api/item/recycle` 会先去重再校验件数，每件只计价一次。两个入口都按玩家、物品 ID 升序加锁，删除装备、增加余额和写入 `economy_logs` 在同一事务中完成。

GM 使用 `POST /api/gm/grant`，必填 `playerId`；`exp`、`spiritStones`、`stamina` 为非负增量，前两项每次最多十亿，物品通过 `itemCode` 和 `quantity`（1～100）授予。操作在玩家行锁下原子记账，补精力保留自然恢复余数。`POST /api/gm/reload-data`（别名 `/reload`）校验完整配置后发布新版本，失败保留原版本；属性重算固定同一份配置快照。重载读取运行时 classpath：本地编辑源 JSON 后先运行 `.\scripts\mvn.ps1 resources:resources` 同步至 classpath；打包 JAR 内配置更新需重建并部署 JAR。重载不会批量重算离线玩家已保存属性。

## Phase 3：探索、战斗与 WS 协议

探索位置通过 `POST /api/explore/region`、请求体 `{ "regionCode": "地区 code" }` 独立切换。探索返回的 `currentRegionCode` 与挂机 `idleRegionCode` 分离，切换探索地区不会更改挂机收益地点。后端检查地区解锁、未完成奇遇与进行中的战斗；COMBAT 探索结果提供 `battleId` 和初始快照 `battleState`。

独立 `BattlePanel` 已实现分段血蓝、护盾/buff、回合战报、四槽技能、三类丹药、逃跑和结算。快捷键为 1～4 神通、Q/W/E 当前选中的回血丹/回灵丹/增益丹、A 普攻、R 逃跑、Esc 收起；输入文字或其他弹窗激活时不触发行动。后端在战局锁内串行处理行动，校验角色归属与状态，并事务写入血蓝、丹药库存和胜利奖励。结算 `rewards` 含 `exp`、`spiritStones`、`items` 与 `skillProficiency`；掉落条目包含 `itemCode`、`quantity`、`name`、`icon`，熟练度变化条目包含 `skillCode`、`name`、`gained`。

客户端从 `window.location` 推导同源 `/ws/game?token=<token>`，HTTP 页面使用 WS，HTTPS 页面使用 WSS；token 取自 `wangchen-token`。REST 仍携带 `satoken` 请求头。WS 使用 JSON 文本 envelope `{ type, reqId, ts, payload }`，`ts` 为毫秒时间戳，`reqId` 可省略。行动示例：

```json
{
  "type": "BATTLE_ACTION",
  "reqId": "action-1",
  "ts": 1796947200000,
  "payload": {
    "battleId": "战局 ID",
    "expectedRevision": 7,
    "actionType": "ATTACK"
  }
}
```

- `actionType` 支持 `ATTACK`、`CAST_SKILL`、`USE_ITEM`、`FLEE`。施法增加 `skillCode`，取自快照 `skills[].code`；服药增加 `itemId`，必须是 JSON 正整数数字，不能传字符串或小数；可选 `targetUnitId` 必须匹配动作目标。
- 所有动作必带 `expectedRevision: snapshot.revision`，且为非负整数。后端在同一战局锁内比较版本，旧版本通过 `ERROR` 返回 `code=409`；前端同步快照后由玩家重新下令。`reqId` 仅用于请求关联，不提供幂等保证，断线后不自动重放结果未知的行动。
- 服务端以 `BATTLE_UPDATE.payload` 推送权威快照，同角色已连接页面同步更新；错误 envelope 的 `payload` 为 `{ code, message, reqId }`。心跳使用 `PING`/`PONG`。快照包含 `battleId`、`revision`、`round`、地区/背景、双方单位、技能、丹药、`recentLogs`、`rewards` 和 `updatedAt`；`status` 为 `ACTIVE`、`VICTORY`、`DEFEAT`、`FLED` 或 `EXPIRED`。
- **CD 按有效行动推进**：技能 `cooldown` 是配置原值，`remainingCooldown` 才是当前可用性依据。CD=N 会阻止接下来的 N 次行动中再次使用该技能/丹药，CD=1 也必须间隔一次行动。后端先检查剩余 CD，再在下一次有效行动开始时递减旧 CD，最后为本次使用项设置新 CD；前端不按现实时间倒计时或自行推进状态。同 `itemCode` 的多个库存堆叠共用 CD 和单场使用次数上限，前端每类展示一个尚有库存的堆叠。

断线/刷新后使用 `GET /api/battle/current` 恢复，标准 REST 响应的 `data` 为快照对象或 `null`（可能包含最近结算快照）。前端恢复回合、血蓝、CD、buff 和战报，并结合 `revision` 忽略过期推送。

**重启与部署边界**：战局、角色战局索引和 Sa-Token 会话保存在单个 JVM 内存中。服务重启后需重新登录，旧战局的精确回合无法恢复；已经提交的血蓝和库存变化仍保留。重新读取 `/api/battle/current` 时，后端发现内存战局缺失会清除遗留 `activeBattleId`，返回 `null` 并释放角色战斗占用，随后可重新探索。当前必须部署**单个后端实例**，尚无共享战局/会话协调，不支持多实例横向部署。

## 构建与测试

```powershell
.\scripts\mvn.ps1 -B -ntp package
.\scripts\verify-local.ps1
```

第一条使用 Java 21 构建可执行 JAR。第二条读取 `.local/local-db.env`，仅允许连接 `127.0.0.1:5432/wangchen_test`，运行 `mvn verify -Pintegration`。**集成测试会重置测试库业务数据**，请勿在该库中存放需要保留的数据。测试覆盖 PostgreSQL/Flyway、静态配置、认证与创角事务、挂机结算、探索战斗、突破渡劫、丹师考核、炼丹、组队秘境、并发防重和审计回滚等流程。

### Phase 3 后端 verify

最终后端 verify 已通过 **219 项单测 + 96 项真实 PostgreSQL 集成测试，0 失败/错误/跳过**，日志 `.local/phase3-final-verify.log`。

### Phase 3 前端构建

前端构建已通过，日志 `.local/phase3-web-build.log`。

### Phase 3 真实 UI

已验证自然探索遇敌 → 释放剑气扣除 15 MP、显示 CD=1 → 回春丹从 3 颗减至 2 颗且背包库存落库 → 收起战斗面板、切页与刷新后恢复原第 3 回合 → 按 W 使用回灵丹，数量从 2 颗减至 1 颗、MP 从 110 恢复到 160。

独立将探索地区切换至幽雾竹林后，挂机地区仍为青石荒野，确认两者互不影响。

### Phase 3 断线恢复与结算

使用快捷键 W 服用回灵丹后，停止并恢复本项目 Vite 代理模拟短暂断线：断线期间全部战斗操作禁用，连接恢复后仍为原第 4 回合。随后按快捷键 1 释放技能击杀敌人。结算显示修为 +31、灵石 +6、青锋剑气熟练度 +2、青云主修熟练度 +1。新页面登录也能恢复最近结算，点击「收剑离开」返回探索页。

### Phase 3 手机布局与浏览器检查

全局 `.bar-row > span` 绝对定位造成的血蓝条过窄已通过 `BattleUnitCard` scoped CSS 修复。390×844 视口复测血蓝条宽 108.5px、显示正常；document/body 宽度均为 390px，无横向溢出，素材全部载入。控制台 `error/warn=[]`。验证结束后，测试账号已登出，视口已恢复。

上述结果构成 Phase 3 验收通过记录；Phase 4、Phase 5 的历史验收见各自记录，Phase 6 当前状态见下。

### Phase 4 验收（2026-12-11）

后端 `verify -Pintegration` 通过 **234 项单测 + 110 项真实 PostgreSQL 集成测试，0 失败/错误/跳过**，日志 `.local/phase4-final-verify.log`。新增聊天单测 15 项，真实 HTTP/WS 集成用例 14 项，覆盖双账号互通、历史分页、500 字及 Unicode 边界、跨连接 1499/1500ms 限流、身份伪造、在线去重、登出/顶号、突破和稀有掉落的提交/回滚广播，以及共享连接重连后战局保留、动作不重放和继续聊天。测试限定 `_test` 数据库，Phase 4 用例使用随机独立 schema。

前端 TypeScript 检查与生产构建通过，日志 `.local/phase4-web-build.log`。真实双账号、三个连接的冒烟验证通过，日志 `.local/phase4-live-smoke.log`；浏览器确认 Enter 发言、在线名册、另一角色突破的实时金字提示、系统历史、390×844 手机抽屉及发送，无横向溢出。共享连接回归确认战斗施法、收起后聊天、刷新恢复、短暂代理断线期间操作禁用与原回合恢复，后续战斗胜利结算后仍可聊天。验收账号已退出。

自备 PostgreSQL 时，创建独立测试库并设置 `TEST_DATABASE_URL`、`TEST_DATABASE_USERNAME`、`TEST_DATABASE_PASSWORD`，然后在 `server/` 执行 `mvn -B -ntp verify -Pintegration`。

前端在 `web/` 执行 `npm.cmd run build`，同时运行 TypeScript 检查与 Vite 生产构建；`npm.cmd audit` 可检查已锁定依赖。Phase 2 历史记录中已升级 PostCSS 修复依赖扫描问题，当时扫描结果为 0 漏洞。

### v0.1 Phase 6 历史验收（2026-12-11）

- 远程测试环境已实际执行 `docker compose up --build -d --wait`，PostgreSQL、后端和前端/Nginx 全栈健康。
- 后端 344 项测试通过，0 失败/跳过；前端生产构建和 OpenAPI 离线生成、漂移检查通过。
- 真实 Node 冒烟已通过双 WebSocket 聊天、挂机、探索奇遇、回灵丹/回春丹、施法与胜利结算、装备、突破至炼气后期、开图及系统播报。
- 重启持久性已通过：全部三容器停止后重新启动，重新登录时角色 ID、道号、境界和世界聊天记录保留。
- main CI 与 v0.1.0 自动发布成功；正式版本镜像已匿名拉取并在测试服务器运行，JAR、前端和部署源码包的 SHA-256 校验全部通过。
- 公网 HTTPS 登录及精确 Origin 的 WSS 心跳通过；完整双浏览器全流程因浏览器控制连接超时仍待补验，上述 Node 双连接结果不代替双浏览器验收。

本阶段详细证据见 [Phase 6 验收](docs/PHASE6_ACCEPTANCE.md)，阶段状态记录在 [docs/PROGRESS.md](docs/PROGRESS.md)。

## 素材与校验

`web/public/assets/` 共 491 份成品，含 45 张场景图、318 枚图标、47 张角色与妖兽立绘、6 张 NPC 画像、64 张特效和 11 个视频。运行 `npm --prefix web run test:assets` 可核对文件、480 条 CDN 映射及本地回退。新版素材明细见 [v2.0 界面重构](docs/V200_UI_REFACTOR_EXECUTION_GUIDE.md)、[v2.0.1 素材更新](docs/V201_BATCH_A_ASSETS_AND_UI_POLISH.md) 和 [v2.1.0 内容拓展](docs/V210_CONTENT_EXPANSION_EXECUTION_GUIDE.md)。

以下命令用于重建旧版像素素材和视频，可能覆盖新版同名文件。请在独立工作副本中执行。原图和视频分别位于 `assets/pixel/`、`assets/video/raw/`。详见[像素素材清单](docs/PIXEL_ASSETS.md)，已有 FFmpeg 可省略 `imageio-ffmpeg`。

```powershell
python -m venv .local/pixel-venv
.\.local\pixel-venv\Scripts\python.exe -m pip install Pillow==12.0.0 imageio-ffmpeg
.\.local\pixel-venv\Scripts\python.exe scripts/slice_pixel_assets.py
.\.local\pixel-venv\Scripts\python.exe scripts/encode_scene_videos.py
.\.local\pixel-venv\Scripts\python.exe scripts/verify_pixel_assets.py --report .local/v025-assets.json
```

角色采用四边连通泛洪去底，固定四角种子与各角色容差，保留内部及接近背景的深色细节；修正妖狼尾部跨格裁切。脚本执行时验证尺寸、PNG 透明通道和底部居中。校验还覆盖透明通道、原图暗部细节、素材绑定、视频解码、音轨和体积。

已自托管 Fusion Pixel 12px 简体等宽 WOFF2（固定 2026.11.10 版，689,044 字节），通过 SIL OFL 1.1 授权，原文及上游依赖许可证保留在 `web/public/fonts/`。来源、版本、哈希和覆盖范围见 [SOURCE.json](web/public/fonts/SOURCE.json) 与 [字体说明](web/public/fonts/NOTICE.md)。当前游戏汉字与中文标点均覆盖；上游少量生僻字及 emoji 使用系统字体回退。

字体离线验证（需在上述 Python 环境安装 `fonttools[woff]`）：

```powershell
./.local/pixel-venv/Scripts/python.exe -m pip install "fonttools[woff]"
./.local/pixel-venv/Scripts/python.exe scripts/install_pixel_font.py --verify-only
```

挂机收益按每次有效整秒乘速率后分别向下取整，单次最多 12 小时；五张开放地图每次探索均消耗 1 点精力，默认每 12 秒恢复 1 点（每分钟 5 点），未满时保留余数，满值期间不囤积恢复时间。服务端 `wangchen.game.stamina-recovery-seconds` 是恢复间隔真源，`/api/player/me` 下发给前端。探索返回的 `pendingEvent` 由数据库保存，选择奖励仅能领取一次。

天骄榜 `/ranking` 按境界、当前修为、角色 ID 排序，每页展示 10 位修士，保留榜外个人位次。成员职位、炼丹师资质与榜单自动同步。持证者显示「职位·初级炼丹师」，未入宗时显示「散修 - 初级炼丹师」。

**硬核法则下，每个注册 IP 只能持有一个存活账号。** 共用公网网络共用名额，换网可登录原号。普通玩家战死或在晋金丹及更高天劫中无灵偶陨落后，账号、角色、背包、技能、地区进度在同一事务永久删除。历史聊天与审计保留，账号名、道号、IP 可立即重用。逃跑成功、超时撤退、普通叩关失败、渡劫散功均不删号。GM 默认战败保号并恢复 10% 气血，天劫保护时保留 15% 气血，只有显式开启 `GM_PERMADEATH=true` 才永久死亡。终章推送后注销令牌、关闭连接，点击「轮回重修」进入重新注册。

IP 防伪造与升级备份见 [运维说明](docs/OPERATIONS.md)；新增素材与可复现校验见 [素材清单](docs/PIXEL_ASSETS.md)。

## 项目结构

```text
assets/pixel/              已有原始像素场景、图标及立绘图集
docs/ui-design/            已有主界面、战斗界面设计参考
docs/PROGRESS.md           阶段交付与实际验证记录
docs/RELEASE.md            Actions、版本产物与镜像发布说明
docs/openapi/             已提交的规范化 OpenAPI 与生成/检查说明
deploy/nginx/             同源 REST / WebSocket 反向代理
scripts/                  工具引导、本地启动/停止和验证脚本
server/src/main/java/     Spring Boot 服务端
server/src/main/resources/db/migration/  Flyway 迁移
server/src/main/resources/game-data/     静态游戏数据、丹方与服务端题库
web/src/                  Vue 3 / TypeScript / Pinia / Router 像素界面
web/scripts/openapi.mjs    离线生成、更新与契约漂移检查
web/public/assets/        491 份处理后的静态素材与视频
docker-compose.yml        PostgreSQL + 单后端 + 前端/Nginx 完整栈
docker-compose.dev.yml    可选的本机数据库/后端端口映射
.github/workflows/        持续验证与标签版本发布
```

配置启动时校验 code 唯一性、关键数值与跨表引用，全部通过后才发布配置快照。`GET /api/game-data/bundle` 无需登录，提供 `versionHash` 与 ETag。考核题库只在服务端读取，不随公开数据包下发。当前版本实测结果见 [v0.2.5 验收记录](docs/V025_ACCEPTANCE.md)。
