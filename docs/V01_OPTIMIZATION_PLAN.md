# 《望尘大陆》v0.1.x 当前版本优化执行计划书

> **版本定位与执行分工（重要）**
> - **范围锁定**：**不进入 v0.2/v0.3 新系统（暂不做坊市、完整宗门交互、组队秘境、世界 Boss）**，聚焦对现有 v0.1 版本的 4 项核心体验与硬核机制优化，并顺手收口 [UI_POLISH_TODO.md](UI_POLISH_TODO.md) 的 6 项实机巡检打磨项。
> - **代码执行分工**：本文档中**所有数据库迁移（Flyway `V3`）、Java/Maven 后端代码、Vue 3/TS 前端代码、切图脚本扩展、OpenAPI 契约更新与测试验证——均标注为「此部分交由 GPT 实现」**。
> - **新增像素原图状态**：任务 2 所需的 6 张新增原始像素图**已全部生成、视觉验收并归档至 `assets/pixel/`**（具体分辨率见第三节表格）；GPT 可直接运行扩展后的切图脚本并完成全栈代码接入。

---

## 一、优化任务总览

| 编号 | 优化项 | 涉及范围 | 核心改动摘要 |
| :--- | :--- | :--- | :--- |
| **Opt-1** | **精力消耗改为 1 点、每分钟恢复 5 点** | 后端配置/服务 + 前端展示 + 测试 | 全地区探索耗精力改 `1`；精力恢复速率改为每 `12` 秒 `+1`（即 `5 点/分钟`）；统一前后端常量来源 |
| **Opt-2** | **根据现有场景扩充更多像素素材图** | 素材原图 + 切图脚本 + `regions.json` / `items.json` + 前端视图 | 补齐「幽雾竹林 / 赤炎古道 / 太虚剑冢」3 张专属地区背景、洞府打坐角色立绘、4 枚补缺像素图标（含天骄榜/凝元散/功法卷） |
| **Opt-3** | **新增排行榜（名称、修为、宗门-身份）** | DB `V3` + 后端 `ranking` 模块 + 前端 `/ranking` 页 | `players` 增 `sect_name`/`sect_title`（默认散修）与排行复合索引；新增 `GET /api/ranking` 与像素风「天骄榜」页面 |
| **Opt-4** | **1 号 1 IP + 玩家死亡后删号重修** | DB `V3` + `auth` IP 唯一校验 + `battle` 战败删号事务 + 前端「道消身陨」轮回流程 | `users.registered_ip` 部分唯一索引强防同 IP 多号；战斗 `DEFEAT` 原子删号释放账号/道号/IP、全服讣告播报并引导重新注册 |
| **Opt-0** | *(衔接既有巡检项)* 实机 UI 6 项打磨 | 前端样式与状态联动 | 见 [UI_POLISH_TODO.md](UI_POLISH_TODO.md)，建议与本次前端改动一并交付 |

---

## 二、Opt-1：精力机制优化（消耗 1 点，每分钟恢复 5 点）

> **此部分交由 GPT 实现**

### 2.1 数学换算与单一真源
- **每分钟恢复 5 点 = 每 `12` 秒恢复 1 点**（`60 / 5 = 12`，精确整除，现有余数保留算法无需改动逻辑，只需更新间隔常量）。
- 当前后端存在两份重复硬编码 `300`（`StaminaRecovery.SECONDS_PER_POINT` 与 `ExploreStamina.RECOVERY_SECONDS`），以及前端两处硬编码 `300000` 毫秒。本次优化必须彻底收口为**配置驱动 + 接口下发**。

### 2.2 后端精确改动点
1. **`server/src/main/resources/application.yml`**：
   - `wangchen.game.stamina-recovery-seconds` 由 `300` 改为 **`12`**。
2. **`server/src/main/resources/game-data/regions.json`**：
   - 将所有现有地区（`wild_bluestone`、`mist_bamboo`、`crimson_ridge`、`secret_sword_tomb`）的 `exploreStaminaCost` 全部改为 **`1`**。
3. **精力恢复计算收口**：
   - `server/src/main/java/com/wangchen/idle/StaminaRecovery.java:8`：`SECONDS_PER_POINT` 改为 **`12`**（并新增重载方法支持传入 `long secondsPerPoint`，保留默认常量为 `12` 供静态工具调用）。
   - `server/src/main/java/com/wangchen/explore/ExploreStamina.java:8`：`RECOVERY_SECONDS` 改为复用 `StaminaRecovery.SECONDS_PER_POINT`（`12`），消除两处不同步风险。
   - 检查 `IdleService`、`ExploreService`、`PlayerService`、`GmService` 中所有引用精力恢复秒数的地方，确保全部读取同一配置/常量 `12`。
4. **接口下发恢复间隔（消除前端硬编码）**：
   - 在 `GET /api/player/me`（及/或 `GET /api/game-data/bundle`）中返回 `staminaRecoverySeconds: 12`（字段类型正整数），方便前端动态换算倒计时与文案。

### 2.3 前端精确改动点
1. **`web/src/views/GameShell.vue:58-59`**：
   - 将 `300000` 改为 `(store.player.staminaRecoverySeconds ?? 12) * 1000`（即 `12000` ms）。
2. **`web/src/views/JourneyView.vue:34-35, 96`**：
   - 将 `300000` 改为 `(player.value.staminaRecoverySeconds ?? 12) * 1000`；
   - 将默认探索消耗回退值 `currentRegion?.exploreStaminaCost ?? 5` 改为 `?? 1`；
   - 将探索按钮旁的恢复说明文案改为 **`精力每分钟恢复 5 点（每 12 秒 +1）`**（且按 `UI_POLISH_TODO.md` #6 保持桌面端单行不折行）。
3. **测试与 OpenAPI 同步**：
   - 更新后端单测/集成测试中基于旧值 `300` 秒和 `5/6/8` 精力消耗的断言，新增覆盖「11 秒不恢复、12 秒 +1、60 秒 +5、保留未满 12 秒余数、达 `max_stamina` 不透支囤积」的边界单测。

---

## 三、Opt-2：基于现有场景扩充像素素材图

### 3.1 现状缺口分析（对照现有 `regions.json`、`items.json` 与前端页面）
当前仓库中仅有 `scene-cave-idle.webp` 与 `scene-explore-wild.webp` 两张场景图，导致：
1. **`mist_bamboo`（幽雾竹林）、`crimson_ridge`（赤炎古道）、`secret_sword_tomb`（太虚剑冢）** 全部被迫复用青石荒野背景，切换大区和进入高阶战斗时缺乏视觉新鲜感；
2. 洞府挂机中角色展示的是「持剑战斗站姿」，若补齐**盘膝打坐**像素姿态，挂机与战斗的视觉区分度会极大提升；
3. `items.json` 中的 `elixir_minor_tonic`（凝元散）、`book_azure_cultivation`（《青云吐纳功》）、`book_thunder_skill`（《九霄引雷残卷》）目前复用旧图标，且新增的**天骄榜（排行榜）**也需要独立像素导航图标与榜单横幅背景。

### 3.2 新增素材原图清单（均已生成验收并归档至 `assets/pixel/`）

> **就绪状态**：以下 6 张原图已全部生成并验收通过（无文字、无 UI、与首批素材画风高度一致，精灵图底色纯净且间距充裕）；**后续切图、校验与全栈接入交由 GPT 实现**。

| 序号 | 已归档原图路径（`assets/pixel/...`） | 实际分辨率 | 切图产物路径（`web/public/assets/...`） | 用途与内容说明 |
| :--- | :--- | :--- | :--- | :--- |
| **1** | `assets/pixel/scenes/scene-mist-bamboo.jpg` | `1344×756` | `scenes/scene-mist-bamboo.webp` (`1280×720`) | **幽雾竹林**专属探索与战斗背景（青竹幽雾、青光灵露、青石小径、远山暮峰） |
| **2** | `assets/pixel/scenes/scene-crimson-ridge.jpg` | `1344×756` | `scenes/scene-crimson-ridge.webp` (`1280×720`) | **赤炎古道**专属探索与战斗背景（裂岩古道、地火岩浆脉、残破宗门牌坊、赤红暮云） |
| **3** | `assets/pixel/scenes/scene-secret-sword-tomb.jpg` | `1344×756` | `scenes/scene-secret-sword-tomb.webp` (`1280×720`) | **太虚剑冢**专属探索与预览背景（夜空云海崖台、满地插剑石阵、青光封印剑阵古门） |
| **4** | `assets/pixel/scenes/scene-ranking-hall.jpg` | `1344×756` | `scenes/scene-ranking-hall.webp` (`1280×720`) | **天骄仙榜**页面顶部横幅背景（云海晨曦玉台、金辉青玉仙碑、古松宫灯） |
| **5** | `assets/pixel/sprites/sprites-actors-meditate-1x3.jpg` | `1344×756` | `actors/actor_cultivator_cyan_meditate.png`<br>`actors/actor_cultivator_white_meditate.png`<br>`actors/actor_cultivator_elder_meditate.png` (`256×256` 透明 PNG) | **3 名修士盘膝打坐立绘**（1 行 × 3 列均匀分布，纯深蓝黑底 `#151B22` 无阴影溢色，与 `sprites-actors-2x3.jpg` 角色外形严格一致） |
| **6** | `assets/pixel/sprites/sprites-icons-extra-2x2.jpg` | `1024×1024` | `icons/icon_rank_trophy.png` (`(0,0)`)<br>`icons/icon_elixir_tonic.png` (`(0,1)`)<br>`icons/icon_book_azure.png` (`(1,0)`)<br>`icons/icon_book_thunder.png` (`(1,1)`) (`128×128` PNG) | **4 枚补缺像素图标**（2×2 网格每格 `512×512`，纯深灰底 `#1B1D1E`，带与原 4×4 一致的古风回纹框：金辉玉碑 / 翠玉灵药瓶 / 青云竹卷 / 紫雷剑卷） |

### 3.3 素材切图脚本与代码接入规范（此部分交由 GPT 实现）
1. **扩展 `scripts/slice_pixel_assets.py` 与 `scripts/verify_pixel_assets.py`**：
   - 增加对 4 张新场景图（输出 `1280×720` WebP）、1×3 打坐精灵（沿用四边连通泛洪去底 + 透明 PNG + `256×256` 底部居中）与 2×2 新图标（输出 4 张 `128×128` PNG）的自动切图与完整性校验；
   - 保持对原图缺失时的清晰报错提示，确保 CI / 本地一键重切可复现。
2. **静态配置绑定更新**：
   - `server/src/main/resources/game-data/regions.json`：
     - `mist_bamboo.background` → `"scenes/scene-mist-bamboo.webp"`
     - `crimson_ridge.background` → `"scenes/scene-crimson-ridge.webp"`
     - `secret_sword_tomb.background` → `"scenes/scene-secret-sword-tomb.webp"`
   - `server/src/main/resources/game-data/items.json`：
     - `elixir_minor_tonic.icon` → `"icon_elixir_tonic.png"`
     - `book_azure_cultivation.icon` → `"icon_book_azure.png"`
     - `book_thunder_skill.icon` → `"icon_book_thunder.png"`
3. **前端视图绑定**：
   - `web/src/views/JourneyView.vue:95`：
     - 在洞府挂机页（`page === 'idle'`）中，人物立绘优先渲染 `/assets/actors/${player.avatarCode}_meditate.png`（配合 `@error` 回退到原立绘防缺图破图），定位微调至洞府场景右侧石蒲团正上方；探索页与战斗页继续使用原持剑/战斗姿态立绘。
   - `web/src/views/JourneyView.vue` 的「太虚剑冢」预告页与探索切换区：展示 `scene-secret-sword-tomb.webp` 背景预览，提升秘境期待感。
   - 导航栏新增「天骄榜」图标引用 `/assets/icons/icon_rank_trophy.png`，排行榜顶部头图引用 `/assets/scenes/scene-ranking-hall.webp`。

---

## 四、Opt-3：新增排行榜展示（名称、修为、宗门-身份）

> **此部分交由 GPT 实现**

### 4.1 数据库变更（`server/src/main/resources/db/migration/V3__v01_optimization.sql`）
在 `V3__v01_optimization.sql` 中为 `players` 表补充轻量的宗门展示字段与排行榜索引（与未来 v0.2 宗门系统天然兼容，当前不建完整宗门业务表）：

```sql
-- Opt-3: 宗门与身份展示字段（v0.1 默认散修，兼容后续 v0.2 宗门接入）
ALTER TABLE players
    ADD COLUMN sect_name  VARCHAR(32) NOT NULL DEFAULT '散修',
    ADD COLUMN sect_title VARCHAR(24) NOT NULL DEFAULT '无门无派';

-- 排行榜复合索引：按境界阶位降序 -> 当前修为降序 -> 先入道者居前
CREATE INDEX idx_players_ranking
    ON players (realm_order DESC, exp DESC, id ASC);
```

### 4.2 排行排序逻辑与展示口径
- **排序原则**：严格按 `realm_order DESC, exp DESC, id ASC` 排序（**禁止只按 `exp` 排序**，否则刚突破至筑基初期、当前 `exp = 10` 的修士会排在炼气初期 `exp = 119` 之后）。
- **展示字段（严格满足需求）**：
  1. **排名**（`rank`：`1, 2, 3...`）
  2. **名称**（`daoName` + 像素头像 `avatarCode`）
  3. **修为**（同时展示 `realmName` 境界名与具体数值 `exp`，如 `筑基初期 · 1,240`；若想兼顾总积累，也可额外返回 `realmCode` / `realmOrder` 与 `expRequired` 供进度微条展示）
  4. **宗门-身份**（后端返回 `sectName` 与 `sectTitle`，前端规范拼装为 **`${sectName} - ${sectTitle}`**，例如 `散修 - 无门无派` 或 `青云宗 - 内门弟子`）
- **GM 辅助设定（方便小圈子联机赋予门派身份）**：
  - 在 `GmController` / `GmService` 中扩展 `POST /api/gm/grant`（或新增 `POST /api/gm/player-sect`），允许 GM 为指定 `playerId` 设置 `sectName`（1~16 字）与 `sectTitle`（1~12 字），并记录操作日志；留空可重置回 `散修` / `无门无派`。

### 4.3 后端 API 契约（新增 `com.wangchen.ranking` 包）
- **接口**：`GET /api/ranking?limit=50`（需登录且已创角；`limit` 范围 `1..100`，默认 `50`）
- **实现建议**：
  - 使用窗口函数 `ROW_NUMBER() OVER (ORDER BY realm_order DESC, exp DESC, id ASC)` 一次查询或分两次查询：
    1. Top N 列表；
    2. 当前登录玩家的个人排名 `myRank`（即便跌出 Top 50 也能准确显示自己排第几名）及当前在世修士总数 `totalPlayers`。
  - 可用 `Caffeine` 对 Top 50 榜单做短时缓存（如 5 秒 TTL），且在破境成功、创角、死亡删号时可即时 `invalidateAll()` 保持实时感。
- **响应结构**：
```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "updatedAt": "2026-12-11T07:50:00Z",
    "totalPlayers": 16,
    "myRank": {
      "rank": 4,
      "playerId": 12,
      "daoName": "青云巡查",
      "avatarCode": "actor_cultivator_cyan",
      "realmCode": "LIANQI_2",
      "realmName": "炼气中期",
      "realmOrder": 2,
      "exp": 210,
      "sectName": "散修",
      "sectTitle": "无门无派"
    },
    "entries": [
      {
        "rank": 1,
        "playerId": 3,
        "daoName": "玄微真人",
        "avatarCode": "actor_cultivator_elder",
        "realmCode": "ZHUJI_1",
        "realmName": "筑基初期",
        "realmOrder": 5,
        "exp": 1280,
        "sectName": "青云宗",
        "sectTitle": "长老"
      }
    ]
  }
}
```
- 同步在 `GET /api/player/me` 的玩家响应体中补充 `sectName` 与 `sectTitle`（前端「修士命簿」弹窗也可顺带展示）。

### 4.4 前端像素风排行榜 UI 实现
1. **导航与路由**：
   - `web/src/router.ts` 新增 `/ranking` 路由（指向 `JourneyView.vue` 或独立 `RankingPanel.vue`）；
   - `web/src/views/GameShell.vue` 左侧导航栏在「功法神通」下方加入 **`天骄榜`**（图标 `/assets/icons/icon_rank_trophy.png`）；移动端纳入「山海」抽屉首项（或替换 5 格底栏中次要入口，确保手机端最多 2 步可达）。
2. **页面布局（`web/src/components/RankingPanel.vue`）**：
   - **顶部横幅**：`PixelPanel` 包裹 `scene-ranking-hall.webp` 像素横幅，叠加标题「山海天骄榜」、当前在世修士数 `totalPlayers` 与像素「刷新榜单」按钮（5 秒防连点冷却）。
   - **我的位次条**：紧贴表格上方的高亮墨玉金边卡片，展示「我的排名：第 X 名 | 名称 | 境界 · 修为 | 宗门-身份」。
   - **榜单列表**：
     - 4 列清晰表头：**`位次` | `名称` | `修为` | `宗门-身份`**；
     - 前三名配专属像素徽章色阶（第 1 名流金 `#E2B44C`、第 2 名寒银 `#C7D6DC`、第 3 名古铜 `#C78A5B`）；
     - 名称列含 `28×28` 像素圆形/方框头像 + 道号；修为列展示 `境界名` 徽章 + `修为数值`；宗门-身份列展示 `宗门 - 身份`；
     - 自己所在行高亮边框，移动端（`< 700px`）采用紧凑两行卡片行布局保证零横向溢出。

---

## 五、Opt-4：1 号 1 IP + 玩家死亡后删号重修（硬核法则）

> **此部分交由 GPT 实现**

### 5.1 数据库变更（合并写入 `V3__v01_optimization.sql`）

```sql
-- Opt-4: 记录注册 IP 与最近登录 IP，强约束「一 IP 仅限一个存活账号」
ALTER TABLE users
    ADD COLUMN registered_ip VARCHAR(64),
    ADD COLUMN last_login_ip VARCHAR(64);

-- PostgreSQL 部分唯一索引：已有历史存量用户（NULL）不阻断迁移，所有新注册 IP 严格 1:1 唯一；
-- 玩家死亡物理删号后，该 IP 记录消失，自动释放注册名额。
CREATE UNIQUE INDEX uq_users_registered_ip
    ON users (registered_ip)
    WHERE registered_ip IS NOT NULL;
```

### 5.2 客户端真实 IP 解析与防绕过规范
新增 `com.wangchen.auth.ClientIpResolver`：
1. **代理兼容与防伪造**：
   - `docker-compose.yml` 已配置 `SERVER_FORWARD_HEADERS_STRATEGY: framework`，`deploy/nginx/proxy-headers.conf` 已转发 `X-Real-IP` 与 `X-Forwarded-For`；
   - 在 `application.yml` 补充明确配置：
     ```yaml
     wangchen:
       auth:
         first-user-gm: ${FIRST_USER_GM:false}
         enforce-single-account-per-ip: ${ENFORCE_SINGLE_ACCOUNT_PER_IP:true}
         trust-forwarded-headers: ${TRUST_FORWARDED_HEADERS:false}
     ```
   - 生产容器内（位于 Nginx 后）由 `docker-compose.yml` 显式设置 `TRUST_FORWARDED_HEADERS=true`（与 `SERVER_FORWARD_HEADERS_STRATEGY=framework` 配合，解析标准转发后的 `request.getRemoteAddr()`）；裸机直接访问时默认取 `request.getRemoteAddr()`，防止外部玩家直接伪造 `X-Forwarded-For` 头绕过「1 号 1 IP」！
2. **IP 规范化**：
   - 去除空白与端口，处理 IPv6 回环 `0:0:0:0:0:0:0:1` / `::1` → `127.0.0.1`，处理 IPv4-mapped IPv6 `::ffff:a.b.c.d` → `a.b.c.d`，小写标准化后存入 `users.registered_ip` 与 `users.last_login_ip`。
3. **注册校验逻辑（`AuthService.register`）**：
   - 新增重载或入参 `register(String username, String password, String clientIp)`，`AuthController.register` 注入 `HttpServletRequest` 并调用 `clientIpResolver.resolve(request)`；
   - 当 `enforceSingleAccountPerIp == true` 时：
     - 在事务内先检查 `registered_ip` 是否已存在存活账号；若已存在，直接抛出 `BusinessException(409, "当前 IP 已存在修行账号，请直接登录；若该角色身死道消，删号后方可重新注册")`；
     - 插入 `users` 时依赖 `uq_users_registered_ip` 唯一索引兜底并发双注册，捕获 `DuplicateKeyException` 时区分约束名（`users_username_key` → `"账号已被使用"`；`uq_users_registered_ip` → `"当前 IP 已存在修行账号，请直接登录"`）；
   - 登录成功时更新 `users.last_login_ip`（**默认不因换 IP 拒绝存活账号登录**，避免小圈子成员手机切换 Wi-Fi/蜂窝网络或宽带拨号换 IP 后无法登录自己的存活账号）。
   - *测试环境说明*：后端原有集成测试（多账号同回环测试）可通过在测试配置中设置 `wangchen.auth.enforce-single-account-per-ip=false`，并专门编写独立的「1 号 1 IP」单测与集成测试（在开启状态下验证同 IP 拒绝、不同 IP 允许、死亡删号后同 IP 重新注册成功）。

### 5.3 玩家死亡删号原子事务（`BattleRoomManager` + 新增 `PlayerDeathService`）

> **核心变更**：替换 `BattleRoomManager.java:161` 原有的“战败保底 10% 残血”逻辑，改为**硬核身死道消并物理删号**。

1. **死亡触发判定**：
   - 战斗回合结算后玩家 `hp <= 0`（`status == "DEFEAT"`）即触发死亡删号流程。
   - **非死亡情形不受影响**：逃跑成功（`FLED`）、超时自动撤退（`EXPIRED`）、突破失败扣修为均不删号。
   - **GM 防呆保护开关**：`wangchen.battle.gm-permadeath=${GM_PERMADEATH:false}`。默认 `false` 时，若战败者账号 `role == 'GM'`，则保留账号并残血脱离（防止小圈子服主调试时误删唯一 GM 号）；普通 `PLAYER` 始终严格执行死亡删号。
2. **原子删号服务 `PlayerDeathService.deleteOnDeath(PlayerEntity player, BattleSession session, ObjectNode state)`**（在 `BattleRoomManager.action` 的同一 `REQUIRES_NEW` 事务内执行）：
   - 1) 锁定 `players` 行与 `users` 行（防并发登出/操作干扰）；
   - 2) 写入审计记录至 `economy_logs`：`source_type = 'PLAYER_DEATH'`，`delta_stones = -player.getSpiritStones()`，`item_changes` 写入陨落摘要（`daoName`, `realmCode`, `regionCode`, `monsterCode`, `registeredIp`）；
   - 3) 通过 `systemMessages.announce(...)` 发布全服**身陨讣告**（复用现有事务提交后推送机制）：
     `【道消身陨】${realmName}修士【${daoName}】在${regionName}不敌【${monsterName}】，身死道消，仙途止步……`
   - 4) 严格按外键依赖顺序执行物理删除：
     ```sql
     DELETE FROM player_items WHERE player_id = ?;
     DELETE FROM player_region_progress WHERE player_id = ?;
     DELETE FROM player_skills WHERE player_id = ?;
     DELETE FROM players WHERE id = ?;
     DELETE FROM users WHERE id = ?;
     ```
     *(注：`chat_messages` 与 `economy_logs` 无外键引用 `players`，历史发言与审计记录自然保留，同时 `users.username`、`players.dao_name` 与 `users.registered_ip` 全部释放，允许该 IP 立即重新注册！)*
   - 5) 在返回给前端的 `BATTLE_UPDATE` 快照中写入明确字段：
     ```json
     "accountDeleted": true,
     "deathSummary": {
       "daoName": "青云巡查",
       "realmName": "炼气初期",
       "regionName": "青石荒野",
       "killerName": "赤眼妖狼",
       "diedAt": "2026-12-11T08:00:00Z"
     }
     ```
3. **优雅推送与会话注销时序（非常关键！防前端只看到冷冰冰的 401）**：
   - 在 `BattleRoomManager.action` 事务提交成功并 `publish(session, candidate)` 之后：
     1. 先确保 `BATTLE_UPDATE`（含 `status: "DEFEAT"`、`accountDeleted: true`、`deathSummary`）**成功发送**到该玩家的 WebSocket 连接；
     2. 清理内存战局缓存：`playerBattleIndex.remove(playerId)`、`latestResult.remove(playerId)`、`sessions.remove(battleId)`；
     3. 销毁认证会话：`StpUtil.logout(userId)`；
     4. 发布 `OnlineIdentityChanged(userId)`（并主动广播最新在线道友列表移除该玩家）；
     5. 关闭该玩家对应的 WebSocket 连接（可使用自定义 CloseStatus `4410` / `"PLAYER_DEAD"`，避免前端误判为普通网络断线而不断自动重连！）。
   - **额外加固**：`AuthService.login` / `WsAuthenticator` / `PlayerAccess` 原本已检查用户是否存在，删号后任何残留 token 均无法再操作任何接口。

### 5.4 前端「道消身陨」与「轮回重修」交互设计
1. **WebSocket 识别删号关闭码**：
   - `web/src/services/gameSocket.ts`：收到 WS CloseCode `4410`（或收到 `BATTLE_UPDATE` 中 `accountDeleted === true`）时，停止自动重连循环，不再发起重连或拉取 `/api/battle/current`。
2. **战斗终章「道消身陨」弹窗（`web/src/components/battle/BattlePanel.vue`）**：
   - 当 `snapshot.status === 'DEFEAT' && snapshot.accountDeleted === true` 时：
     - 立刻清掉本地 `wangchen-token`（`useAuthStore().clear()`）但不立刻强跳路由，而是先展示完整的**暗墨猩红风格「道消身陨」终章结算界面**（禁止点 `×` 收起回游戏）；
     - 展示：陨落道号、最终境界、战死地区与致死妖兽名称、最终几条致命战报；
     - 底部唯一主按钮：**「轮回重修（重新注册）」**，点击后清空 Pinia 玩家/探索/聊天态并跳转到 `/login?mode=register&reincarnated=1`。
3. **登录/注册页衔接（`web/src/views/AuthView.vue`）**：
   - 支持读取 query `?mode=register&reincarnated=1`，自动切换至「注册」表单并展示古风提示条：「前世道消身陨，旧号已销。当前 IP 已可重开新号，再踏仙途。」；
   - 注册表单下方增加醒目说明：「望尘法则：每个 IP 仅限持有 1 个存活账号；战败身亡将自动销号，可重开新途。」；
   - 战斗面板「逃跑」按钮旁与创角页同步加入精简风险提示（如「战败身死道消，不敌请速服药或逃跑」）。

---

## 六、分阶段执行顺序与验收标准（此部分交由 GPT 实现）

建议按以下 4 个阶段依次实现与回归：

| 阶段 | 执行内容 | 验收标准 |
| :--- | :--- | :--- |
| **Phase A：DB 迁移与 Opt-1 / Opt-3 / Opt-4 后端** | 新增 `V3__v01_optimization.sql`；完成精力 `1` 消耗 / `12` 秒恢复收口；实现 `com.wangchen.ranking` 排行榜接口与 GM 宗门头衔接口；实现 `ClientIpResolver` + 1 号 1 IP 注册唯一约束 + `PlayerDeathService` 战败原子删号与全服讣告、会话清理 | `.\scripts\verify-local.ps1`（全套单测 + 真实 PostgreSQL 集成测试）0 失败；新增测试覆盖：① 精力 12s 恢复与 1 点消耗；② 排行榜按 `realm_order DESC, exp DESC` 排序与 `myRank`；③ 同 IP 重复注册返 `409`；④ 玩家战死后 5 张表记录全清、旧 token 失效、全服收到讣告、**同一 IP 立即重新注册成功** |
| **Phase B：Opt-2 新素材切图与配置绑定** | 基于已就绪的 `assets/pixel/` 6 张新原图，扩展 `slice_pixel_assets.py` & `verify_pixel_assets.py` 生成全部新 WebP/PNG；更新 `regions.json` 与 `items.json`；执行 `api:update` 同步 OpenAPI schema 与 TS 类型 | 切图与校验脚本通过（透明通道干净、尺寸准确）；`/api/game-data/bundle` 返回新背景与新图标路径；`npm --prefix web run api:check` 通过 |
| **Phase C：前端功能实现 + UI 6 项打磨** | 接入新精力节奏与新场景/打坐图/新图标；新增 `/ranking`「天骄榜」页面与导航入口；完成 `BattlePanel`「道消身陨」终章弹窗、WS `4410` 停连与 `/login?mode=register` 轮回重修衔接；一并完成 [UI_POLISH_TODO.md](UI_POLISH_TODO.md) 全部 6 项修复 | `npm --prefix web run build` 0 TS/打包错误；移动端 `390×844` 与桌面 `1440×900` 无遮挡、无压字、零横向溢出 |
| **Phase D：全链路实机联调与部署更新** | 更新 `docker-compose.yml`（确认 `TRUST_FORWARDED_HEADERS=true`、`ENFORCE_SINGLE_ACCOUNT_PER_IP=true`）与 `README.md`；跑通完整双账号实机验证（含同 IP 拦阻 → 战死删号 → 另一账号收讣告 + 榜单移除死号 → 原 IP 重新注册成功） | 全栈 Docker 与本地开发模式均健康启动；控制台 0 报错；全流程验收通过 |
