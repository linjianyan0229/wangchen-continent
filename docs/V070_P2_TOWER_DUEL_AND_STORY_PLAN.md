# 《望尘大陆》v0.7.0（P2 锁妖问道 · 演武切磋 · 山海群像）执行计划书

> **文档定位与分工**
> - **目标版本**：`v0.7.0`（建立在 `v0.5.1`（`4a7f542`）与已实施中的 `v0.6.0`（P1）基线上）。
> - **数据库迁移**：新增 **`V11__v070_tower_duel_sermon.sql`**（严禁修改 `V1`–`V10`）。
> - **核心目标**：完整落地数值路线图中的 **4 项 P2 内容**，彻底解决“小圈子缺固定队时长草期”、“高阶离线挂机偏慢”与“剧情线单薄”问题：
>   1. **单人爬塔 · 锁妖塔（100 层）**：无精力消耗、每 5 层首领、每周阶梯首通礼 + 周榜，复用现有妖兽/首领/镇宗妖兽立绘，稳定产出 `v0.5.0`/`v0.6.0` 新材料与洗练石；
>   2. **异步切磋（演武台）+ 天骄榜 4 维度扩展**：不扣真实气血、不死号、不耗精力，直接复用 `BattleEngine` 做快照自动推演并返回战报回放；天骄榜扩为 **`修为 / 战力 / 锁妖塔 / 镇宗贡献`** 四榜（保留 `英灵碑`）；
>   3. **九霄仙墟事件补齐 + 宗门讲道 & 双倍历练符**：`nine_heavens_ruin` 事件 `9 → 14` 条，新增宗门每日“讲道悟法”与 `悟道灵香`（2 小时挂机修为 `×1.5`），缓解 R13→R15 离线追赶陡峭；
>   4. **5 位 NPC 剧情线全补齐（零 Java 改动）**：为 `林悬壶 / 苏清音 / 钱多宝 / 炎无极 / 玄微子` 各增 1 条 2–3 章剧情线（`story_lines.json` `1 → 6` 条，新增 `12` 个剧情事件，全部无缝接入《山海奇缘录》）。
> - **职责分工**：
>   - **Antigravity（策划 / 视觉素材 / 验收）**：本文档编写、通过 Google Flow 生成并落地 **4 份新像素素材**（1 张塔场景背景 + 3 枚图标），以及后续代码审查与 `/browser` + DB 验收；
>   - **GPT（全栈工程实现）**：本文档全部 `V11` SQL 迁移、后端 Java 服务与控制器、JSON 配置、前端 Vue/TS 界面、OpenAPI 契约同步、本地校验与 `AGENTS.md` 测试服务器部署均交由 GPT 实现。
> - **边界约束**：**不纳入 P3**（`大乘 / 飞升轮回`、R16–R18、跨服宗门战留待 `v0.8.0+`）。

---

## 第一部分：数据库迁移（`V11__v070_tower_duel_sermon.sql`）

仅做增量建表与字段补充，严禁修改 `V1`–`V10`：

```sql
-- V11: v0.7.0 锁妖塔、异步切磋战报、宗门讲道与历练增益
CREATE TABLE tower_progress (
    player_id BIGINT PRIMARY KEY REFERENCES players(id) ON DELETE CASCADE,
    best_floor INT NOT NULL DEFAULT 0 CHECK (best_floor BETWEEN 0 AND 100),
    weekly_floor INT NOT NULL DEFAULT 0 CHECK (weekly_floor BETWEEN 0 AND 100),
    week_key VARCHAR(12) NOT NULL DEFAULT '',
    daily_attempts INT NOT NULL DEFAULT 0 CHECK (daily_attempts >= 0),
    attempt_date DATE,
    best_reached_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_tower_progress_rank ON tower_progress(best_floor DESC, best_reached_at ASC, player_id ASC);
CREATE INDEX idx_tower_progress_week ON tower_progress(week_key, weekly_floor DESC, player_id ASC);

CREATE TABLE tower_challenge_logs (
    id BIGSERIAL PRIMARY KEY,
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    floor INT NOT NULL CHECK (floor BETWEEN 1 AND 100),
    week_key VARCHAR(12) NOT NULL,
    victory BOOLEAN NOT NULL,
    rounds INT NOT NULL CHECK (rounds BETWEEN 1 AND 30),
    reward_json JSONB NOT NULL DEFAULT '{}'::jsonb CHECK (jsonb_typeof(reward_json) = 'object'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_tower_logs_player ON tower_challenge_logs(player_id, created_at DESC);

CREATE TABLE duel_logs (
    id BIGSERIAL PRIMARY KEY,
    challenger_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    defender_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    challenger_name VARCHAR(24) NOT NULL,
    defender_name VARCHAR(24) NOT NULL,
    winner_id BIGINT,
    rounds INT NOT NULL CHECK (rounds BETWEEN 1 AND 30),
    battle_log JSONB NOT NULL DEFAULT '[]'::jsonb CHECK (jsonb_typeof(battle_log) = 'array'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CHECK (challenger_id <> defender_id)
);
CREATE INDEX idx_duel_logs_challenger ON duel_logs(challenger_id, created_at DESC);
CREATE INDEX idx_duel_logs_defender ON duel_logs(defender_id, created_at DESC);

CREATE TABLE sect_daily_sermons (
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    sect_id BIGINT NOT NULL REFERENCES sects(id) ON DELETE CASCADE,
    sermon_date DATE NOT NULL,
    exp_gained BIGINT NOT NULL CHECK (exp_gained >= 0),
    contribution_gained INT NOT NULL DEFAULT 0 CHECK (contribution_gained >= 0),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (player_id, sermon_date)
);

ALTER TABLE players ADD COLUMN IF NOT EXISTS exp_buff_until TIMESTAMPTZ;
ALTER TABLE players ADD COLUMN IF NOT EXISTS exp_buff_ratio NUMERIC(4,2) NOT NULL DEFAULT 0 CHECK (exp_buff_ratio BETWEEN 0 AND 2);
```

---

## 第二部分：单人爬塔 · 锁妖塔（100 层）

### 2.1 核心规则（零精力消耗、不死号、不扣真实气血）
- **入口**：在 [JourneyView.vue](file:///g:/vscode/望尘大陆/web/src/views/JourneyView.vue)（外出历练页）或 [SecretRealmPanel.vue](file:///g:/vscode/望尘大陆/web/src/components/SecretRealmPanel.vue)（秘境组队页）新增显眼切换入口（路由 `/tower`），**不在移动端底部导航栏继续硬塞第 9 个按钮**。
- **挑战机制**：
  - 按 `current = weeklyFloor + 1` 逐层向上挑战（也可扫荡/重试当前未通层，最多 **`100`** 层；跨自然周仅重置 `weekly_floor` 为 `0` 供重新领取周常礼，`best_floor` 永久保留进总榜！）；
  - **每日免费挑战次数**：不限败场、**每日最多成功领奖 `15` 层**（或 `20` 次挑战防刷，推荐 **`daily_attempts <= 20` 次成功结算**，失败不耗次数但限制 3 秒冷却防并发刷接口）；
  - **战局结算**：复用 `BattleEngine` 做快照自动推演（上限 `20` 回合，最多支持玩家自身已装备的 4 个神通按槽位自动施展 + 装备/套装特效 `EquipmentEffects` 生效），**不扣真实 `hp/mp`、不触发删号或替劫灵偶**；返回逐回合战报供前端回放。

### 2.2 100 层守卫配置与数值缩放公式（复用现有 16 种立绘，零额外怪物图）
- **守卫轮换表**（`floor % 5 == 0` 为首领层，`floor % 10 == 0` 为大首领层）：

| 层段 | 常规层守卫池 | 每 5 层首领（`floor % 5 == 0`） | 建议战力/境界 |
| :---: | :--- | :--- | :---: |
| `1–20` | 赤眼妖狼、青苔石傀、幽林灵鹿 | `太虚剑尊残魂` / `噬脉玄虎` | R1–R5 |
| `21–40` | 雷纹玄豹、幽林灵鹿 | `紫霄雷帝法相` / `九幽镇岳魔猿` | R6–R8 |
| `41–60` | 赤炎蛟蛇、雷纹玄豹 | `焚天古龙残躯` / `赤炎煌蛟` | R9–R11 |
| `61–80` | 太虚剑灵、九霄镇天傀 | `混沌天魔投影` / `混沌星兽` | R12–R13 |
| `81–100` | 九霄镇天傀、太初焚天凰 | `混沌天魔投影`（终极强化版） | R14–R15 |

- **数值公式**（单层守卫属性 `hp / atk / def / spd`，令 `t = floor - 1`）：
  - `hp  = round(95 × 1.062^t × (isBoss10 ? 2.4 : isBoss5 ? 1.7 : 1.0))`
  - `atk = round(14 × 1.045^t × (isBoss10 ? 1.35 : isBoss5 ? 1.18 : 1.0))`
  - `def = round(5 × 1.047^t × (isBoss10 ? 1.25 : isBoss5 ? 1.12 : 1.0))`
  - `spd = round(12 + floor × 1.05)`
  > 参考锚点：`第 1 层` ≈ `95 HP / 14 ATK / 5 DEF / 13 SPD`（新手即过）；`第 50 层（首领）` ≈ `3,100 HP / 143 ATK / 53 DEF`；`第 100 层（大首领）` ≈ `88,000 HP / 1,470 ATK / 585 DEF`（检验 `v0.6.0` `+12` + 套装毕业战力）。

### 2.3 奖励表（解决新材料稳定产出与长草期）

| 奖励类型 | 触发条件 | 灵石 | 修为 | 物品奖励 |
| :--- | :--- | :---: | :---: | :--- |
| **常规层首通（周）** | `weekly_floor` 突破该层 | `30 + floor × 18` | `60 + floor × 95` | 偶发材料：`1–40` 层掉 `mat_jade_marrow / mat_monster_core`，`41–70` 层掉 `mat_frost_lotus / mat_thunder_wood`，`71–100` 层掉 `mat_phoenix_feather / mat_immortal_jade` |
| **每 5 层首领首通（周）** | `floor % 5 == 0` | `×2.2` | `×2.0` | 必得 `mat_reforge_stone ×1` + 对应阶梯新材 `×1–2` |
| **每 10 层大首领（周）** | `floor % 10 == 0` | `×3.0` | `×2.5` | 必得 `mat_reforge_stone ×2` + 对应阶梯新材 `×2` + `80/90/100` 层额外掉 `mat_chaos_crystal ×1`（`100` 层全服播报 `【锁妖绝顶】`） |
| **历史突破里程碑** | `best_floor` 首次达到 `10/20/.../100` | — | — | 邮件发放一次性礼匣（灵石、洗练石、`元婴洗脉丹` 或 `混沌造化丹`） |

### 2.4 API 契约（`/api/tower/**`）
- `GET /api/tower/status`：返回 `bestFloor / weeklyFloor / nextFloor / dailyAttempts / maxDailyAttempts / weekKey / nextGuardPreview / weekRankingTop10`
- `POST /api/tower/challenge`：锁定玩家防并发、校验非战斗/渡劫状态与每日上限，执行自动推演并结算，返回 `{ victory, floor, rounds, battleLog, rewards, bestFloor, weeklyFloor, dailyAttempts }`
- `GET /api/tower/logs`：最近 20 条挑战记录

---

## 第三部分：异步切磋（演武台）与天骄榜 4 维度扩展

### 3.1 异步切磋规则（安全、好玩、防刷）
- **核心约束**：
  - 双方均可发起（**禁止切磋自己**，禁止战斗/渡劫中发起）；
  - **纯镜像模拟**：只读取双方数据库快照（`players` 基础+装备+强化+套装+灵根+主修心法重数，及装配的 1–4 槽神通），调用 `BattleEngine` 自动推演（双方按 `spd` 决先后手，智能按顺序施展冷却就绪神通，上限 `25` 回合；若 25 回合未分胜负按剩余血量百分比判胜，相等为平）；
  - **零代价**：不扣血/蓝、不耗精力、不触发删号、不发装备/修为（避免互刷经验）；
  - **防刷限制**：同一发起者每天总切磋上限 **`20` 次**（或 15 秒冷却）。
- **API 契约（`/api/duel/**`）**：
  - `POST /api/duel/challenge`（Body: `{ targetPlayerId }`）：返回 `{ duelId, challengerName, defenderName, winnerId, rounds, battleLog }`
  - `GET /api/duel/logs`：查询自己参与的最近 20 条切磋记录（含别人向自己发起的战报！）

### 3.2 天骄榜 4 维度扩展（`RankingService.java` + `RankingPanel.vue`）
保留 `英灵碑`，将在世天骄升级为 4 个排序维度（参数 `GET /api/ranking?type=REALM|POWER|TOWER|CONTRIBUTION&limit=50`）：

| `type` | 榜单名 | 权威排序 SQL / 公式 | 展示副列 |
| :---: | :--- | :--- | :--- |
| `REALM` | **修为榜**（默认） | `realm_order DESC, exp DESC, id ASC` | 境界 + 修为 |
| `POWER` | **战力榜** | `round(max_hp * 0.18 + max_mp * 0.08 + atk * 3.8 + def * 3.0 + spd * 4.5)` | 综合战力值 |
| `TOWER` | **锁妖塔榜** | `best_floor DESC, best_reached_at ASC, id ASC` | 最高层数 |
| `CONTRIBUTION` | **镇宗贡献榜** | `sect_members.lifetime_contribution DESC, player_id ASC` | 宗门 + 累计贡献 |

- **前端交互（`RankingPanel.vue`）**：
  - 在每一行他人修士右侧添加 **`切磋`** 小按钮（点击调用 `POST /api/duel/challenge`，弹窗回放逐回合战报与胜负）；
  - 顶部新增 **`演武战报`** 抽屉/弹窗查看自己最近 20 条攻防切磋记录；
  - 移动端 `390×844` 确保页签 `grid` 自动换行或横向滚动，**0 溢出**。

---

## 第四部分：九霄仙墟补齐 + 宗门讲道 & 双倍历练符

### 4.1 `nine_heavens_ruin` 新增 5 条高阶奇遇（`events.json`：`9 → 14` 条）
- `nine_heavens_furnace_ruin`（`GATHER`）：残破丹炉遗址，产出 `mat_phoenix_feather ×1~2`、`mat_immortal_jade ×1`；
- `nine_heavens_lightning_echo`（`CHOICE`）：古雷劫余痕，选项 1 淬体（高额修为 + 小概率掉 `mat_chaos_crystal`），选项 2 采砂（稳拿 `mat_star_sand ×2~3`）；
- `nine_heavens_immortal_tablet`（`LORE`）：仙碑残铭，高额修为 + `mat_dragon_marrow ×1`；
- `nine_heavens_reforge_vein`（`GATHER`）：百炼星髓矿，产出 `mat_reforge_stone ×1`、`mat_star_sand ×2`；
- `nine_heavens_dao_trial`（`COMBAT`）：九霄试锋（绑定 `monster_celestial_puppet` 或 `monster_void_phoenix`，补齐战斗池权重）。

### 4.2 宗门讲道（缓解 R13→R15 追赶陡峭）
- 在 `SectPanel.vue`（宗门总览 tab）新增 **`每日讲道`** 按钮（需已加入宗门，每日 1 次，按 `Asia/Shanghai` 自然日重置）：
  - **API**：`POST /api/sect/sermon`
  - **奖励公式**：`exp = round(max(120, realm.expRequired × (0.04 + 0.008 × veinLevel)))`（例：脉 5 级 R13 玩家每次讲道得 `28,800` 修为 ≈ `6` 小时纯挂机！）、额外获宗门贡献 **`20 + veinLevel × 5`**；
  - 记录于 `sect_daily_sermons`，全宗可看到今日已有几位同门共参大道。

### 4.3 `悟道灵香`（2 小时挂机修为 `×1.5`，`items.json` + `recipes.json` + `sect_shop.json`）
- 新物品：`item_incense_exp_boost`（`悟道灵香`，`ELIXIR` 或 `MATERIAL`，`RARE`，`icon_scroll_double_exp.png`，可直接使用）：
  - 效果：将 `players.exp_buff_until` 延长 `2` 小时（若已在生效中则累加，上限 `12` 小时），`exp_buff_ratio = 0.50`（即挂机修为 **`×1.50`**）；
  - **`IdleService.java`** 结算时按增益重叠秒数分段计算（前半段 `×1.50`，过期后 `×1.00`），严防“上线 1 秒开香白嫖 12 小时 offline 收益”漏洞！
  - 获取来源：新增三材丹方 `recipe_incense_exp_boost`（初级，R4，`65 灵石`，`mat_spirit_herb ×3 + mat_jade_marrow ×2 + mat_thunder_wood ×1`）+ 宗门藏宝阁（脉 2，`85 贡献`，每周限 3）。

---

## 第五部分：5 位 NPC 剧情线全补齐（`story_lines.json` `1 → 6` 条，零 Java 改动）

> 校验约束：每条剧情线完全符合 [GameDataRegistry.java](file:///g:/vscode/望尘大陆/server/src/main/java/com/wangchen/gamedata/GameDataRegistry.java#L414-L435) 规则（`onceOnly: true`、`npcCode/npcName/npcTitle/npcPortrait` 一致、章序连续、`requiredStoryFlag` 链式衔接）。必要时同步补齐 `npcs.json` 中 `regionCodes` 使人物志可跳转全部章节地区。

| # | `storyLine` `code` | 剧情名 | NPC | 章数 | 章节分布（地区 / 境界 / Flag） | 章节关键奖励 |
| :-: | :--- | :--- | :--- | :-: | :--- | :--- |
| 1 | `story_herbal_oath` | **青囊济世录** | 林悬壶 `npc_herbalist_lin` | 2 | 第1章 `wild_bluestone` R1 (`story_herb_1`)<br>第2章 `mist_bamboo` R3 (`story_herb_2`) | 第1章：`百年灵草 ×4 + 锻骨血参丹 ×1`<br>第2章：`青玉石髓 ×2 + 生生造化丹 ×1` |
| 2 | `story_bamboo_zither` | **幽竹琴心曲** | 苏清音 `npc_bamboo_maiden` | 2 | 第1章 `mist_bamboo` R3 (`story_zither_1`)<br>第2章 `void_star_sea` R10 (`story_zither_2`；同步补 `void_star_sea` 入 `npcs.json`) | 第1章：`拓脉聚元丹 ×1 + 青竹灵露 ×4`<br>第2章：`太虚星砂 ×2 + 太虚聚灵丹 ×1` |
| 3 | `story_golden_caravan` | **万宝商道行** | 钱多宝 `npc_market_merchant` | 3 | 第1章 `wild_bluestone` R1 (`story_trade_1`)<br>第2章 `crimson_ridge` R5 (`story_trade_2`)<br>第3章 `void_star_sea` R10 (`story_trade_3`) | 第1章：灵石 `+120`<br>第2章：`洗练灵石 ×1 + 悟道灵香 ×1`<br>第3章：`赤凰灵羽 ×2 + 秘境古钥 ×1` |
| 4 | `story_ember_anvil` | **地火百炼篇** | 炎无极 `npc_fire_forger` | 2 | 第1章 `crimson_ridge` R5 (`story_forge_1`)<br>第2章 `nine_heavens_ruin` R13 (`story_forge_2`；同步补 `nine_heavens_ruin` 入 `npcs.json`) | 第1章：`洗练灵石 ×2 + 地火赤晶 ×4`<br>第2章：`九霄仙玉 ×1 + 洗练灵石 ×3` |
| 5 | `story_star_astrolabe` | **星盘问劫录** | 玄微子 `npc_star_astrologer` | 3 | 第1章 `thunder_abyss` R7 (`story_star_1`)<br>第2章 `void_star_sea` R10 (`story_star_2`)<br>第3章 `nine_heavens_ruin` R13 (`story_star_3`) | 第1章：`护心避雷丹 ×1 + 寒潭冰莲 ×2`<br>第2章：`九霄避劫金丹 ×1 + 引雷避劫符 ×1`<br>第3章：`九霄仙玉 ×2 + 混沌仙晶 ×1` |

---

## 第六部分：新增像素素材清单（共 4 份，Google Flow `x1` 逐张生成）

| 资产类型 | 文件路径 | 规格 | 描述 |
| :--- | :--- | :---: | :--- |
| 场景背景 | `web/public/assets/scenes/scene-demon-tower.webp` | `16:9` | 16 位像素风修仙镇妖古塔内殿，青玉石阶向上盘旋、符文锁链与暗金灯火 |
| 图标 | `web/public/assets/icons/icon_tower_seal.png` | `128×128` RGBA | 锁妖塔玄金镇塔印章/古塔剪影图标 |
| 图标 | `web/public/assets/icons/icon_duel_swords.png` | `128×128` RGBA | 演武台交叉双剑与金光环图标 |
| 图标 | `web/public/assets/icons/icon_scroll_double_exp.png` | `128×128` RGBA | 悟道灵香（青铜小香炉飘出翠金祥云灵烟）图标 |

---

## 第七部分：版本同步、校验与远程部署要求

1. **版本同步至 `0.7.0`**：`server/pom.xml`、`OpenApiConfig.java`、`web/package.json`、`web/package-lock.json`、`AuthView.vue`、`GameShell.vue`（`v0.7.0 · 锁妖问道`）。
2. **契约同步**：新增 `/api/tower/**`、`/api/duel/**`、`/api/sect/sermon` 与 `/api/ranking?type=...` 后，重新生成 `docs/openapi/schema.json` 与 `web/src/types/openapi.generated.ts`，通过 `npm run api:check`。
3. **测试覆盖**：
   - `TowerServiceIT`：挑战胜负、零扣血/零死号、每日上限、周重置保留 `best_floor`、第 5/10 层额外掉率；
   - `DuelServiceIT`：禁止自战、双方属性快照零副作用、战报落库、20 次日限；
   - `RankingServiceTest`：4 维度排序与 `myRank` 精确性；
   - `IdleServiceTest`：分段计算 `exp_buff_until`（严防离线白嫖！）；
   - `GameDataRegistryTest`：校验 6 条剧情线、12 个新事件、`nine_heavens_ruin` 14 条事件、`悟道灵香` 丹方与藏宝阁；
   - 前端：`npm run build && npm run test:combat && npm run api:check`。
4. **远程测试服务器部署（`AGENTS.md`）**：
   - 先执行 `sudo /etc/project-test/check`；用 `docker-compose.test.yml` 与项目名 `wangchen-continent-test` 构建启动至 `healthy`（Flyway 自动执行 `V11`）；
   - 全链路验收锁妖塔、异步切磋、4 维度天骄榜、宗门讲道、悟道灵香与 6 条剧情线，输出脱敏后的 4 项标准化汇报。
