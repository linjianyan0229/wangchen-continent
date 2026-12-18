# 《望尘大陆》v0.2.7（P0 体验与数值闭环）交互设计及工程执行文档

> **文档用途与分工**
> - **目标版本**：`v0.2.7`（在 `v0.2.6` 基线上完成 P0 三项高优先级体验与数值闭环补齐，**无需新增图片/视频素材**，全部复用既有 155 份像素资产）。
> - **执行分工**：**本文件所有后端、数据库迁移、静态配置与前端页面交互均交由 GPT 实现**。
> - **核心范围**：
>   1. **P0-1 中阶丹方与材料产出曲线平滑**（消除 3–6 阶丹方跨阶卡材料断层 + 炼丹炉缺料产地提示）；
>   2. **P0-2 修士命簿「丹药淬体总览」+ 「山海奇缘录」NPC 图鉴与剧情进度弹窗**；
>   3. **P0-3 野外战败「替劫灵偶」保命安全阀 + 「英灵碑」已故修士纪念榜与每日敬香**。

---

## 一、P0-1：中阶丹方与材料产出曲线平滑

### 1.1 问题背景（现网数据实测）
- 3–4 阶丹方（`缩地神行丹`、`紫元聚灵丹`、`护心避雷丹`、`庚金淬锋丹`、`厚土金刚丹`）均需 `mat_thunder_wood`（雷击桃木），但目前仅 7 阶地图 `落雷绝渊` 产出；
- 6 阶丹方 `燃血天罡丹` 需 `mat_dragon_marrow`（古蛟真髓），但目前仅 9 阶妖兽 `赤炎蛟蛇` 及 10 阶地图 `太虚星海` 产出。

### 1.2 静态配置修改规范

1. **`server/src/main/resources/game-data/events.json`**（新增 2 个中阶采集事件）：
   - `mist_bamboo`（幽雾竹林，order 3）新增：
     - `code`: `"mist_bamboo_thunder_branch"`, `name`: `"枯竹雷痕"`, `type`: `"GATHER"`, `weight`: `8`
     - `text`: `"雷雨劈断的古竹旁，藏着一截隐隐泛紫的桃木心。"`, `rewards`: `{ "exp": 30, "spiritStones": 6, "items": [{ "itemCode": "mat_thunder_wood", "quantity": 1 }] }`
   - `crimson_ridge`（赤炎古道，order 5）新增：
     - `code`: `"crimson_charred_peach"`, `name`: `"雷火古木"`, `type`: `"GATHER"`, `weight`: `10`
     - `text`: `"岩壁枯木饱受地火与天雷炙烤，你小心折下一段雷击桃木。"`, `rewards`: `{ "exp": 90, "spiritStones": 20, "items": [{ "itemCode": "mat_thunder_wood", "quantity": 1 }] }`
2. **`server/src/main/resources/game-data/monsters.json`**（补充中阶妖兽掉落）：
   - `monster_stone_golem`（青苔石傀，order 3）新增掉落：`mat_thunder_wood`，`chance`: `0.18`，`quantityRange`: `[1, 1]`；
   - `monster_spirit_deer`（幽林灵鹿，order 4）新增掉落：`mat_thunder_wood`，`chance`: `0.32`，`quantityRange`: `[1, 2]`。
3. **`server/src/main/resources/game-data/recipes.json`**（平滑 6 阶战丹配方）：
   - `recipe_battle_berserk`（燃血天罡丹，order 6）材料由 `[地火赤晶×3, 雷击桃木×2, 古蛟真髓×1]` 调整为：`[地火赤晶×3, 雷击桃木×2, 妖兽内丹×3]`（维持严格 3 种材料，筑基中期即可自给自足）。

### 1.3 前端交互增强（`AlchemyFurnace.vue`）
- 在炼丹炉的丹方材料清单中，当某项材料持有量不足（`owned < required`）时，在材料行下方或悬停 tooltip 中显示紧凑的 **产地来源提示**（如 `来源：幽雾竹林 / 赤炎古道 / 落雷绝渊`）；
- 来源文案可基于 `/api/game-data/bundle` 中的 `events` 与 `monsters` 自动聚合推算（或配轻量映射表兜底），无需玩家猜材料在哪刷。

---

## 二、P0-2：修士命簿「丹药淬体总览」与「山海奇缘录」

### 2.1 后端数据与接口扩展

1. **新增静态配置 `server/src/main/resources/game-data/npcs.json`**（纳入 `GameDataRegistry` 并在 `GET /api/game-data/bundle` 一并下发为 `npcs` 数组）：
   - 包含全部 6 位 NPC 权威档案：`code`, `name`, `title`, `portrait`, `regionCodes`, `clue`（未结缘时显示的传闻线索）, `bio`（结缘后显示的人物小传）；
   - 同时可附带 `storyLines` 元数据（或置于独立 `story_lines.json` / `npcs.json` 同级字段），描述连续剧情线《残剑之约》（`code: "story_broken_sword"`, 3 章 `v026_broken_sword_1/2/3` 对应的 `flag`, `chapter`, `name`, `regionCode`, `requiredRealmOrder`, `summary`）。
2. **记录 NPC 相遇与剧情印记（`ExploreService.java`）**：
   - 当探索触发任意带有 `npcCode` 的事件（含 `CHOICE` 选择完成、`GATHER` / `LORE` 触发完成）时，在角色事务内写入 `players.flags.metNpcs`：
     ```json
     {
       "metNpcs": { "npc_herbalist_lin": 2, "npc_sword_vagrant": 1 },
       "storyFlags": { "story_sword_1": true }
     }
     ```
   - 兼容历史数据：若老角色已有 `storyFlags.story_sword_1 = true` 但 `metNpcs` 尚未记录 `npc_sword_vagrant`，前端展示时自动将已完成关联剧情的 NPC 视为已结缘（`count >= 1`）。
3. **角色快照扩展（`PlayerService.java`）**：
   - `GET /api/player/me` 新增返回两个只读字段：
     - `storyFlags`: `Map<String, Boolean>`（来自 `players.flags.storyFlags`，缺省 `{}`）
     - `metNpcs`: `Map<String, Integer>`（来自 `players.flags.metNpcs`，缺省 `{}`）
   - 同步更新 OpenAPI 契约与前端类型定义（`npm --prefix web run api:check` 必须通过）。

### 2.2 交互设计 A：修士命簿「丹药淬体总览」（`GameShell.vue`）

- **触发路径**：点击顶栏左上角修士头像 → 打开现有「修士命簿」弹窗（`profileOpen`）。
- **页面结构（紧接原 6 维属性 `<dl class="profile-stats">` 下方）**：
  1. **小节标题行**：左侧 `丹药淬体 · 永久加成`，右侧汇总已服总颗数 `共服 X / 50 颗`；
  2. **总加成一行徽章**：`气血 +X · 灵力 +X · 攻击 +X · 防御 +X · 身法 +X`（均为 0 时显示浅色提示：`尚未服用永久属性丹，可于炼丹炉炼制或山海奇遇获取`）；
  3. **5 格紧凑进度条列表**（桌面 2 列 / 手机 1 列，单行高 `38~42px`）：
     - 展示 5 种永久属性丹（`锻骨血参丹 / 拓脉聚元丹 / 庚金淬锋丹 / 厚土金刚丹 / 疾风洗髓丹`）：
       - 左侧 `24×24` 像素图标 + 丹药名；
       - 中间 `6px` 像素细进度条 + `X / 10`；
       - 右侧累计增益（如 `气血 +18`）；若背包当前持有该丹药且未达上限，右侧附迷你可点标签「背包有存 →」点击关闭命簿并跳转到 `/bag`。

### 2.3 交互设计 B：「山海奇缘录」图鉴与剧情弹窗（`StoryCodexModal.vue`）

#### 入口布置（3 处自然入口，不新增主导航栏项）
1. **外出历练场景内**：在 `JourneyView.vue` 的 `外出历练` 场景图右侧（与洞府「炼丹炉」对称位置，或右上角精力徽章下方）放置紧凑像素按钮 **「山海奇缘」**（显示 `已结缘 X/6` 微标）；
2. **桌面右侧栏手札卡片**：在 `GameShell.vue` 右下角「修行手札」卡片底部增加链接按钮 `翻阅山海奇缘录 →`；
3. **移动端「山海行囊」弹窗**：在 `GameShell.vue` 的 `moreOpen` 弹窗入口列表增加 `山海奇缘录`（副标题 `人物图鉴 X/6 · 连续奇缘`）。

#### 弹窗布局与交互细节
- 使用 `PixelModal`（宣纸卷轴风，桌面最大宽度 `680px`，内容区可滚动，手机端自适应单列）；
- **顶部分栏 Tab**：
  - **`山海人物志 (X / 6)`**
  - **`奇缘脉络 (主线进度)`**
- **Tab 1：山海人物志（6 位 NPC 插画图鉴）**
  - 网格排布：桌面 `3 列 × 2 行`，手机 `2 列 × 3 行`；
  - **已结缘状态（`metCount > 0`）**：
    - 古铜色边框卡片，亮彩展示 `256×256` 透明像素立绘（显示高度 `96~112px`，`image-rendering: pixelated`）；
    - 下方显示姓名、名号与「结缘 N 次」徽章；
    - **点击任意已结缘卡片**：在网格下方（或选中态展开面板）高亮显示该 NPC 的完整小传、常驻地图标签，以及「前往对应历练地」快捷提示。
  - **未结缘状态（`metCount == 0`）**：
    - 虚线暗框卡片，立绘应用剪影样式（`filter: brightness(0.14) contrast(1.15)`，保持神秘感）；
    - 姓名显示 `？？？`，下方显示传闻线索（如 `传闻出没于【幽雾竹林】`），点击提示「尚未与此人结缘，不妨前往传闻之地历练寻访」。
- **Tab 2：奇缘脉络（连续剧情时间轴）**
  - 按剧情线分卡展示（当前首期核心为 **《残剑之约》· 沈沧澜**，共 3 章节点）：
    - 顶部展示剧情线标题、关联 NPC 头像缩略与完成度 `已完成 X / 3 章`；
    - **3 节点横向/纵向进度链**：
      1. `第一章 · 残剑初逢`（青石荒野 · 炼气初期）
      2. `第二章 · 残剑竹约`（幽雾竹林 · 炼气后期）
      3. `第三章 · 残剑引雷`（落雷绝渊 · 金丹初期）
    - **节点三态交互**：
      - **已完成**：鎏金印章 `已历`，展示简短剧情回顾；
      - **当前可遇**：青玉边框 + `可寻访` 标签，标明需前往的地图与境界要求；若玩家境界已解锁该地区，附按钮「前往此地历练」一键跳转 `/explore`；
      - **未开启**：暗灰锁态，提示「需先完成上一章奇缘」。

---

## 三、P0-3：野外战败「替劫灵偶」保命与「英灵碑」纪念榜

### 3.1 野外战败「替劫灵偶」保命安全阀

#### 后端逻辑（`BattleRoomManager.java` + `PlayerDeathService.java`）
1. 在 `BattleRoomManager.persist(...)` 处理 `status == "DEFEAT"` 时，按以下严格顺序执行（全流程在同一战斗提交事务内、已持有 `players FOR UPDATE` 行锁）：
   - **优先级 1**：若玩家为 GM 且 `!gmPermadeath` → 保持现有 GM 保护（残血 `10%`，不耗灵偶、不删号）。
   - **优先级 2（新增）**：调用 `PlayerDeathService.trySubstituteOnBattleDeath(player, session, state)`：
     - `SELECT id, quantity FROM player_items WHERE player_id = ? AND item_code = 'item_substitute_doll' AND status = 'BAG' ORDER BY id LIMIT 1 FOR UPDATE`；
     - 若存在：
       - 原子扣减 1 个（`quantity == 1` 则删除，否则 `quantity - 1`）；
       - 写入审计 `economy_logs(source_type = 'BATTLE_SUBSTITUTE', delta_stones = 0, item_changes = [{"itemId":..., "itemCode":"item_substitute_doll", "quantity":-1}])`；
       - 恢复玩家气血至 `int savedHp = Math.max(1, (int) Math.ceil(player.getMaxHp() * 0.15))`，更新 `state.player.hp = savedHp`；
       - 在战斗快照写入：`state.put("accountDeleted", false)`、`state.put("substituteSaved", true)`、`state.put("savedHp", savedHp)`；
       - 写入战斗日志：`千钧一发之际，怀中【替劫灵偶】轰然碎裂，替你挡下必死一击！气血留存 ${savedHp}，侥幸脱险。`；
       - 广播全服系统公告：`【替劫脱险】${daoName}（${realmName}）于【${regionName}】不敌【${killerName}】，幸得替劫灵偶代死，保住一命！`；
       - 正常落库玩家残血并清除 `activeBattleId` 标记（**绝不删号、绝不踢下线**）。
   - **优先级 3**：无灵偶 → 执行永久死亡删号（并在删号前写入英灵碑）。
2. **文案同步**：
   - 更新 `items.json` 中 `item_substitute_doll` 的 `description`：`随身携带于储物袋中，野外战败或高阶渡劫致死时自动碎裂替死，免于身死道消并保留一成半气血。`
   - 同步 `InventoryPanel.vue` 详情提示与 `HardcoreNotice.vue`（可补充一句「身怀替劫灵偶可于生死一线代死一次」）。

#### 前端交互（`BattlePanel.vue` + `playerDeath.ts`）
- **死亡判定防误触**：`isDeathSnapshot(state)` 必须确认 `accountDeleted === true` 且 `!substituteSaved`，确保替劫保命时**不会**触发 `capturePlayerDeath` 删号锁屏！
- **专属结算态展示**：在 `BattlePanel.vue` 的战局结束卡片中，当 `status === 'DEFEAT' && substituteSaved` 时：
  - 展示鎏金护光面板，配 `icon_item_substitute_doll.png`（`48×48`）与标题 **「替劫脱险 · 灵偶已碎」**；
  - 文案清晰说明：`你气血耗尽之际，储物袋中的「替劫灵偶」已自动消耗替死，免于身死道消。当前气血留存 X / Y，请速回洞府疗伤。`；
  - 主按钮：**「暂避锋芒 · 返回山海」**（点击关闭战斗面板并刷新角色状态）。

---

### 3.2 「英灵碑」已故修士纪念榜与每日敬香

#### 数据库迁移（`server/src/main/resources/db/migration/V8__v027_hall_of_fallen_and_codex.sql`）

```sql
-- V8: Permanent Hall of the Fallen (英灵碑) & daily incense tributes
CREATE TABLE fallen_cultivators (
    id BIGSERIAL PRIMARY KEY,
    dao_name VARCHAR(32) NOT NULL,
    avatar_code VARCHAR(64) NOT NULL,
    spirit_root VARCHAR(16) NOT NULL,
    sect_name VARCHAR(32) NOT NULL DEFAULT '散修',
    sect_title VARCHAR(64) NOT NULL DEFAULT '无门无派',
    realm_code VARCHAR(32) NOT NULL,
    realm_name VARCHAR(32) NOT NULL,
    realm_order INT NOT NULL,
    exp BIGINT NOT NULL DEFAULT 0,
    cause_type VARCHAR(16) NOT NULL CHECK (cause_type IN ('BATTLE', 'TRIBULATION')),
    cause_name VARCHAR(64) NOT NULL,
    region_name VARCHAR(64) NOT NULL,
    tribute_count INT NOT NULL DEFAULT 0 CHECK (tribute_count >= 0),
    died_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_fallen_died_at ON fallen_cultivators (died_at DESC, id DESC);
CREATE INDEX idx_fallen_realm ON fallen_cultivators (realm_order DESC, exp DESC, id ASC);

CREATE TABLE fallen_tributes (
    fallen_id BIGINT NOT NULL REFERENCES fallen_cultivators(id) ON DELETE CASCADE,
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    tribute_date DATE NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (fallen_id, player_id, tribute_date)
);
```

#### 写入时机（`PlayerDeathService.java`）
- 在 `deleteOnDeath(...)`（野外战败删号）中，删除 `players` 之前写入 `fallen_cultivators`：
  - `cause_type = 'BATTLE'`, `cause_name = killerName`, `region_name = regionName`；
- 在 `deleteOnTribulationDeath(...)`（渡雷劫陨落删号）中，删除 `players` 之前写入 `fallen_cultivators`：
  - `cause_type = 'TRIBULATION'`, `cause_name = tribulationName`（缺省 `"天雷"`）, `region_name = "天劫之下"`；
- `fallen_cultivators` **不关联 `players` 外键**，因此即使已故修士的账号与角色被永久删除，其英灵碑铭文仍全服永久留存！

#### 后端接口契约（挂载于 `RankingController` / `RankingService`）

1. **`GET /api/ranking/fallen`**
   - 查询参数：`sort`（`LATEST` 默认按陨落倒序 | `REALM` 按生前境界修为倒序）、`page`（默认 1）、`pageSize`（默认 20，最大 50）。
   - 返回体：
     ```json
     {
       "updatedAt": "2026-12-18T05:30:00Z",
       "totalFallen": 3,
       "page": 1,
       "pageSize": 20,
       "entries": [
         {
           "id": 1,
           "daoName": "青锋问尘",
           "avatarCode": "actor_cultivator_cyan",
           "spiritRoot": "WIND",
           "sectName": "青云宗",
           "sectTitle": "长老·初级炼丹师",
           "realmCode": "ZHUJI_2",
           "realmName": "筑基中期",
           "realmOrder": 6,
           "exp": 8120,
           "causeType": "TRIBULATION",
           "causeName": "六道玄雷劫",
           "regionName": "天劫之下",
           "tributeCount": 5,
           "tributedToday": false,
           "diedAt": "2026-12-18T05:10:00Z"
         }
       ]
     }
     ```
2. **`POST /api/ranking/fallen/{fallenId}/tribute`**
   - 鉴权：需登录且有在世角色；
   - 规则：按北京时间（`Asia/Shanghai`）自然日计算 `today`；事务内校验 `fallen_cultivators` 存在，向 `fallen_tributes` 插入 `(fallenId, playerId, today)`（若主键冲突则抛 `409`「今日已为此位先烈敬香」），并原子执行 `UPDATE fallen_cultivators SET tribute_count = tribute_count + 1 WHERE id = ? RETURNING tribute_count`；
   - 返回体：`{ "fallenId": 1, "tributeCount": 6, "tributedToday": true, "message": "清香一柱，愿【青锋问尘】道友早登仙途。" }`。

#### 前端交互设计（`RankingPanel.vue`）
- **顶部切换栏**：紧接 `.ranking-banner` 下方新增双 Tab 栏（风格与坊市/宗门一致）：
  - **`在世天骄`**（保留现有天骄榜全部内容、我的位次条与 5 秒刷新冷却）
  - **`英灵碑（共 N 位）`**（首次切换到此 Tab 时拉取 `/api/ranking/fallen`）
- **英灵碑工具条**：
  - 左侧排序切换：`近期陨落` | `生前境界`；右侧 `刷新碑文` 按钮；
  - 简短卷首语：`问道长生，生死一念。凡身死道消者，皆刻名于此碑，供后世道友敬香缅怀。`
- **英灵碑条目卡片/列表**（桌面表格式紧凑行 / 手机卡片式，单条高 `~64px`，零横向溢出）：
  - 头像：青石碑灰度滤镜（`filter: grayscale(0.85) brightness(0.92)`）+ 暗金框；
  - 道号 + 灵根徽标 + 生前境界与宗门身份（如 `筑基中期 · 青云宗-长老·初级炼丹师`）；
  - 陨落铭文：
    - `BATTLE`：`于【落雷绝渊】不敌【赤炎蛟蛇】而陨`
    - `TRIBULATION`：`渡【六道玄雷劫】时形神俱灭`
    - 附陨落时间（`YYYY-MM-DD HH:mm`）；
  - 右侧敬香按钮：
    - 未敬香：`敬香 · N`（温金边框，点击调用 tribute 接口，成功后局部更新 `tributeCount + 1` 与 `tributedToday = true`，顶部弹出温情提示条 `清香一柱，愿【xxx】道友早登仙途。`）；
    - 已敬香：`今日已敬 · N`（置灰禁用态，清晰防重复点击）。
- **空态与分页**：
  - `totalFallen === 0` 时显示：`山海安澜，至今尚无道友身陨于此碑。`；
  - 超过 20 条时底部显示紧凑分页器（上一页 / `page / pages` / 下一页）。

---

## 四、验收与测试清单（GPT 交付自检）

1. **后端测试（`mvn test` 全绿）**：
   - `ExploreService`：验证 `mist_bamboo_thunder_branch` / `crimson_charred_peach` 产出 `mat_thunder_wood`，验证触发带 `npcCode` 事件后写入 `players.flags.metNpcs` 且 `/api/player/me` 正确返回 `metNpcs` 与 `storyFlags`；
   - `AlchemyCatalog` / `AlchemyService`：验证 18 种丹方均通过 3 材料校验，且 `recipe_battle_berserk` 使用新配方可正常开炉；
   - `BattleRoomManager` & `PlayerDeathService`：
     - 携带 `item_substitute_doll` 战败时消耗 1 个灵偶、不删号、气血留 15%、返回 `substituteSaved=true`、不写入英灵碑；
     - 无灵偶战败删号时写入 `fallen_cultivators(cause_type='BATTLE')` 且账号删除后英灵记录仍留存；
     - 高阶渡劫陨落删号时写入 `fallen_cultivators(cause_type='TRIBULATION')`；
   - `RankingService`：验证英灵碑分页与排序（`LATEST` / `REALM`）、同日重复敬香返回 `409`、跨日可再次敬香、并发敬香香火数精确不丢。
2. **契约与构建**：
   - `npm --prefix web run api:check` 通过；
   - `npm --prefix web run build` 零错误；
   - 在 `1440×900`、`1280×800`、`390×844` 三个视口确认修士命簿淬体栏、山海奇缘录弹窗、英灵碑页签与替劫脱险结算面板均无横向溢出。
