# 《望尘大陆》v0.2.6 优化计划书（新功法丹药特效、功法展示精简、属性丹药与剧情 NPC 插画）

> **版本定位与执行分工**
> - **版本目标**：在 `v0.2.5` 基线之上，围绕战斗视觉表现、功法界面聚焦、养成深度与叙事沉浸感完成四项升级：
>   1. **新功法、高阶妖兽与丹药全套像素特效**（通过 Google Flow 生成 5 张 `1×4` 特效条，共 20 帧，接入四阶段战斗演出与战外嗑药反馈）；
>   2. **功法神通界面仅展示已拥有传承**（消除未学功法剧透与列表冗长，仅在背包持有未研读书卷时给轻量入口提示）；
>   3. **双轨属性丹药扩展**（新增 5 种永久属性丹药 + 3 种战斗战术属性丹药，均配三材炼丹方与丹毒服用上限）；
>   4. **山海剧情奇遇与 6 位 NPC 像素插画**（新增 6 位专属 NPC 立绘插画与 12 段剧情奇遇，支持连续剧情章节、结局叙事与消耗灵石抉择）。
> - **执行分工**：
>   - **素材采集（已完成）**：8 张 v0.2.6 静态像素原图（均 `2720×1530`，含 5 张 `1×4` 特效条 + 1 张 `2×4` 属性丹药图标集 + 2 张 `1×3` NPC 像素立绘集）**均已在 Google Flow 逐张生成、逐一视觉验收并归档至 `assets/pixel/`**；
>   - **工程实现（此部分交由 GPT 实现）**：Flyway `V7` 迁移、后端属性丹/战斗 Buff/剧情章持久化逻辑、切图与静态校验脚本扩展、前端战斗特效映射与 NPC 剧情弹窗/功法页重构、OpenAPI 契约同步与测试。

---

## 一、模块 A：新功法、妖兽与丹药特效系统

> **素材由 Antigravity 在 Google Flow 生成；接入与演出逻辑交由 GPT 实现**

### 1.1 现网缺口
当前 `web/src/components/battle/battleChoreography.ts` 仅覆盖了 v0.1 的 4 门神通、3 种丹药与 3 只初期妖兽；v0.2.5 新增的 3 门高阶神通、3 只高阶妖兽技能，以及新增的进阶/属性丹药目前均回退到普攻或旧版通用光效。

### 1.2 新增 5 张 `1×4` 特效条（共 20 帧，纯黑底 `#000000`，适配 `mix-blend-mode: screen`）

| 原图路径（`assets/pixel/vfx/`） | 4 帧产物名（`web/public/assets/vfx/vfx_*.png`） | 对应技能 / 丹药与阶段用途 |
| :--- | :--- | :--- |
| `vfx-frost-prison-1x4.jpg` | `vfx_frost_prison_cast`<br>`vfx_frost_prison_release`<br>`vfx_frost_prison_impact`<br>`vfx_frost_prison_end` | **玄冰镇狱印 (`skill_frost_prison`)**：起手冰晶法印 → 寒霜飞棱射出 → 冰狱封锁爆裂 → 霜雾消散 |
| `vfx-fire-lotus-1x4.jpg` | `vfx_fire_lotus_cast`<br>`vfx_fire_lotus_release`<br>`vfx_fire_lotus_impact`<br>`vfx_fire_lotus_end` | **焚天青莲斩 (`skill_fire_lotus`)**：青红莲火蓄势 → 炽焰莲刃横斩 → 青莲烈焰绽放 → 火星余烬飘散 |
| `vfx-star-aegis-1x4.jpg` | `vfx_star_aegis_cast`<br>`vfx_star_aegis_release`<br>`vfx_star_aegis_impact`<br>`vfx_star_aegis_end` | **周天星斗阵 (`skill_star_aegis`)**：星轨起阵 → 八卦星环护体 → 星光增攻脉动 → 星阵收束 |
| `vfx-v026-monster-skills-1x4.jpg` | `vfx_leopard_thunder_dash`<br>`vfx_wyrm_flame_breath`<br>`vfx_sword_spirit_rain`<br>`vfx_monster_star_shield` | **高阶妖兽技能**：<br>· 雷纹玄豹 `奔雷突袭` / `雷弧护体`<br>· 赤炎蛟蛇 `焚海龙息` / `蛟鳞愈合`<br>· 太虚剑灵 `太虚剑雨` / `剑意星盾` |
| `vfx-v026-elixir-use-1x4.jpg` | `vfx_elixir_great_heal`<br>`vfx_elixir_great_mana`<br>`vfx_elixir_stat_burst`<br>`vfx_elixir_iron_ward` | **丹药使用特效**：<br>· 大还丹 / 锻骨血参丹（碧玉莲华回春）<br>· 紫元聚灵丹 / 拓脉聚元丹（紫晶星辉聚灵）<br>· 永久属性丹 / 燃血天罡丹 / 缩地神行丹（金赤丹火淬体）<br>· 玄龟护元丹 / 护心避雷丹（玄金护体法阵） |

### 1.3 前端战斗与服用演出接入要求（GPT 实现）
1. **`battleChoreography.ts`**：
   - 在 `actionVfx` 与 `names` 中补全：
     - `skill_frost_prison`（`move: 'projectile'`, `shake: 'medium'`）
     - `skill_fire_lotus`（`move: 'projectile'`, `shake: 'heavy'`）
     - `skill_star_aegis`（`move: 'self'`, `shake: 'light'`）
     - 3 只高阶妖兽的 6 个技能（`thunder_pounce`、`thunder_arc_guard`、`flame_sea_breath`、`wyrm_scale_mend`、`void_sword_rain`、`sword_star_shield` — 按 `monsters.json` 实际技能 `code` 一一绑定）
     - 所有战内可用丹药（`elixir_hp_medium`、`elixir_mp_medium`、`elixir_battle_def`、`elixir_battle_spd`、`elixir_battle_berserk`）
   - 在 `preloadBattleVfx` 中纳入上述新帧预加载。
2. **`BattleVfxLayer.vue`**：
   - 将 `special` 绝招暗幕+名号演出数组扩展为 `['skill_sword_qi', 'skill_thunder', 'skill_frost_prison', 'skill_fire_lotus', 'skill_star_aegis']`。
   - 对敌方新技能朝向说明（已按实图验收）：`vfx_leopard_thunder_dash`（第 1 格）与 `vfx_wyrm_flame_breath`（第 2 格）原图均朝右，敌方释放时沿用默认 `reverse` 水平镜像即可精准朝左击向玩家；`vfx_sword_spirit_rain`（第 3 格）原图已朝左下倾泻，需加入不镜像白名单（与 `vfx_deer_sword_wave`、`vfx_wolf_claw_slash` 同组）。
3. **战外服用属性丹药使用特效（`InventoryPanel.vue`）**：
   - 在储物袋点击服用回血/回灵/永久属性丹药成功后，在弹窗图标上方或屏幕中央叠放一次短暂（`700ms`，`mix-blend-mode: screen`，尊重 `reduceMotion`）的对应 `vfx_elixir_*` 像素光效 + 醒目飘字（如 `永久攻击 +4`、`永久气血上限 +18`），强化服用反馈。

---

## 二、模块 B：功法神通界面仅展示已拥有传承

> **此部分交由 GPT 实现**

修改 `web/src/components/SkillsPanel.vue`：
1. **数据源收窄**：列表数据源不再遍历全量 `data.bundle.skills`，改为只展示玩家已领悟的 `store.player.skills` 对应功法与神通（按 `isMainCultivation DESC → combatSlot ASC → type → rarity DESC` 排序）。
2. **筛选栏精简**：移除冗余的「已学会」标签，仅保留 3 项：`全部已学 (N)`、`修炼功法 (N)`、`战斗神通 (N)`。
3. **移除未学剧透**：彻底删除「尚未领悟」虚线卡片及对应书籍名称剧透文案；若某分类下暂未领悟任何功法，展示简洁空态引导（如“尚未领悟此类传承，可前往山海历练或坊市寻缘”）。
4. **未读书卷贴心提示（仅针对已持有）**：当玩家储物袋（`status === 'BAG'`）中存在**尚未领悟的功法书卷**时，在「传承典籍」上方显示一条单行可点击提示条：`储物袋中有 N 本可研读的功法书卷 → 前往储物袋研读`（不列出未获得的任何功法）。

---

## 三、模块 C：新增更多属性丹药（永久养成 + 战斗战术）

> **此部分交由 GPT 实现**

### 3.1 永久属性丹药（5 种，覆盖五维，单种上限 10 颗防数值失衡）

| 代码 | 名称 | 品阶 | 境界要求 | 单颗永久效果 | 终生上限 | 满服总收益 | 三材炼丹丹方（石 / 成丹 / 暴击 / 材料） |
| :--- | :--- | :-: | :-: | :--- | :-: | :--- | :--- |
| `elixir_perm_hp` | 锻骨血参丹 | 灵品 | 炼气中期 (2) | `maxHp +18` | 10 颗 | `+180 气血` | 30 石 / 85% / 12%：百年灵草×3 + 青竹灵露×2 + 妖兽内丹×2 |
| `elixir_perm_mp` | 拓脉聚元丹 | 灵品 | 炼气中期 (2) | `maxMp +15` | 10 颗 | `+150 灵力` | 30 石 / 85% / 12%：青竹灵露×3 + 百年灵草×2 + 地火赤晶×2 |
| `elixir_perm_atk` | 庚金淬锋丹 | 玄品 | 炼气大圆满 (4) | `atk +4` | 10 颗 | `+40 攻击` | 75 石 / 80% / 10%：地火赤晶×3 + 妖兽内丹×3 + 雷击桃木×1 |
| `elixir_perm_def` | 厚土金刚丹 | 玄品 | 炼气大圆满 (4) | `def +4` | 10 颗 | `+40 防御` | 75 石 / 80% / 10%：百年灵草×4 + 地火赤晶×3 + 雷击桃木×1 |
| `elixir_perm_spd` | 疾风洗髓丹 | 地品 | 金丹初期 (7) | `spd +3` | 10 颗 | `+30 身法` | 160 石 / 75% / 10%：青竹灵露×4 + 雷击桃木×2 + 太虚星砂×2 |

**后端实现规范**：
1. **Flyway 迁移 `V7__v026_elixirs_and_story.sql`**：
   ```sql
   CREATE TABLE player_elixir_usage (
       player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
       item_code VARCHAR(64) NOT NULL,
       used_count INT NOT NULL DEFAULT 0 CHECK (used_count >= 0),
       updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
       PRIMARY KEY (player_id, item_code)
   );
   ```
   - 永久死亡删号（`PlayerDeathService`）需随 `players` 级联删除（或显式清理 `player_elixir_usage`）。
2. **属性计算（`PlayerStatCalculator.java`）**：
   - 查询 `player_elixir_usage`，将每种已服永久丹药的 `permanentStats * used_count` 累加至 `values`，并置于灵根加成之前统一计算；
   - 严禁直接在 `players` 表静态 `atk = atk + 4`，必须走可重算的 `PlayerStatCalculator.recalculate(player, false)`，确保穿卸装备与破境重算后永久属性始终准确保留。
3. **服用校验（`ItemService.use`）**：
   - `useEffect.type = "PERMANENT_STAT"`，支持字段 `stats: { maxHp/maxMp/atk/def/spd }` 与 `maxUseCount: 10`；
   - 在角色行锁内校验境界要求、`used_count < maxUseCount`，原子累加 `used_count + 1`，消耗 1 颗丹药并调用 `stats.recalculate(player, false)`；
   - 若增加 `maxHp` 或 `maxMp`，同步把当前 `hp`/`mp` 也增加等量提升值（不超过新上限），体验更顺滑；
   - 在 `GET /api/v1/player/me` 快照中返回 `elixirUsage: Record<string, number>`，方便储物袋详情弹窗展示 `已服用 X / 10 颗（剩余可服 Y 颗）` 及个人命簿展示丹药淬体总加成。

### 3.2 战斗战术属性丹药（3 种，丰富战内手动策略）

| 代码 | 名称 | 品阶 | 境界要求 | 单场上限 / CD | 战斗效果 | 三材炼丹丹方（石 / 成丹 / 暴击 / 材料） |
| :--- | :--- | :-: | :-: | :-: | :--- | :--- |
| `elixir_battle_def` | 玄龟护元丹 | 灵品 | 炼气初期 (1) | 2 次 / CD 2 | 减伤 `+25%`，持续 2 回合（`DEFENSE_BUFF`） | 20 石 / 88% / 15%：百年灵草×2 + 地火赤晶×1 + 妖兽内丹×1 |
| `elixir_battle_spd` | 缩地神行丹 | 玄品 | 炼气后期 (3) | 2 次 / CD 2 | 身法 `+30%`，持续 3 回合（`SPD_BUFF`） | 45 石 / 82% / 12%：青竹灵露×3 + 雷击桃木×1 + 妖兽内丹×1 |
| `elixir_battle_berserk` | 燃血天罡丹 | 地品 | 筑基中期 (6) | 1 次 / CD 3 | 攻击 `+30%` 且暴击率 `+12%`，持续 2 回合（`BERSERK_BUFF`） | 120 石 / 76% / 10%：地火赤晶×3 + 雷击桃木×2 + 古蛟真髓×1 |

**战斗引擎扩展（`BattleEngine.java`）**：
- `buff` 结构新增 `spdBonusRatio`（默认 0）与 `critBonus`（默认 0）；
- 回合先手、闪避率、暴击率、逃跑成功率读取有效身法 `effectiveSpd = round(spd * (1 + sum(spdBonusRatio)))`；
- 暴击判定在 `BattleRoll.critChance(...)` 基础上叠加 `sum(critBonus)`（暴击率上限顺延至 `0.45`）；
- `impactCues` 对新增 Buff 给出直观飘字：`护体减伤`、`身法疾行`、`天罡狂涌`。

---

## 四、模块 D：山海剧情奇遇与 6 位 NPC 像素插画

> **6 位 NPC 插画由 Antigravity 在 Google Flow 生成；数据结构、剧情配置与前端立绘弹窗交由 GPT 实现**

### 4.1 六位核心 NPC 像素插画清单（`web/public/assets/npcs/npc_*.png`，256×256 透明 PNG）

| NPC 代码 | 姓名与名号 | 活跃区域 | 角色定位与插画形象 |
| :--- | :--- | :--- | :--- |
| `npc_herbalist_lin` | **林悬壶 · 青囊老药师** | 青石荒野、幽雾竹林 | 慈眉白须老药师，青布长衫，背负竹药篓与翠玉葫芦 |
| `npc_sword_vagrant` | **沈沧澜 · 孤峰剑客** | 青石荒野、幽雾竹林、落雷绝渊 | 斗笠蓑衣冷峻剑客，背负青铜古剑，衣袂带风 |
| `npc_bamboo_maiden` | **苏清音 · 竹海琴仙** | 幽雾竹林 | 素青羽衣仙子，怀抱古琴，发间玉簪点缀竹叶 |
| `npc_market_merchant` | **钱多宝 · 万宝行商** | 全开放世界（游商） | 紫金锦袍圆润商贾，手持玉算盘与灵石提灯，笑眼盈盈 |
| `npc_fire_forger` | **炎无极 · 赤炎铸师** | 赤炎古道、落雷绝渊 | 魁梧赤铜臂铠炼器宗师，扛炽焰玄铁重锤，须发带火纹 |
| `npc_star_astrologer` | **玄微子 · 星海道姑** | 落雷绝渊、太虚星海 | 靛蓝星纹道袍女冠，手持青铜星盘与白玉拂尘，气质清冷 |

### 4.2 剧情事件模型升级（完全向后兼容 `events.json`）

在 `events.json` 与 `ExploreService.java` 中为事件与选项增加以下**可选字段**：
- **事件级**：
  - `npcCode`、`npcName`、`npcTitle`、`npcPortrait`（如 `npcs/npc_herbalist_lin.png`）：有值时前端奇遇弹窗以 NPC 立绘插画形式展示；
  - `storyLine`（剧情线代码，如 `story_broken_sword`）、`storyChapter`（第几章，如 `1/2/3`）；
  - `requiredStoryFlag`（前置剧情印记，需玩家 `flags.storyFlags` 包含该印记才会进入随机池）；
  - `onceOnly`（boolean，主线剧情章完成后不再重复触发，保证叙事连贯性）；
  - `setsStoryFlag`（完成后写入 `players.flags.storyFlags` 的印记）。
- **选项级（`choices[]`）**：
  - `outcomeText`：选中后展示的专属剧情结局文本（同步写入历练日志并在弹窗短暂展示结算反馈）；
  - `costStones`（可选整数，默认 0）：支持游商买卖/赌石等消耗灵石的选项；前端灵石不足时自动禁用并提示“灵石不足”，后端事务内严格校验扣款与发奖原子完成。

### 4.3 新增 12 段山海剧情（+ 回补既有奇遇 NPC 插画）

| # | 地区 | 剧情名 | 出场 NPC | 类型 / 章节 | 核心抉择与特色产出 |
| :-: | :--- | :--- | :--- | :---: | :--- |
| 1 | 青石荒野 | 《青囊问药》 | 林悬壶 | 支线奇遇 | 辨识灵草 / 帮忙晒药 / 礼谢离去 → 获 `锻骨血参丹` / `拓脉聚元丹` 或灵材 |
| 2 | 青石荒野 | 《残剑初逢·上》 | 沈沧澜 | 连续主线 1/3 (`onceOnly`) | 拔剑接招 / 赠酒听剑 → 写入 `story_sword_1`，获修为 + 灵石 + `玄龟护元丹` |
| 3 | 青石荒野 | 《山道游商》 | 钱多宝 | 游商抉择 | 花 25 灵石买秘药匣（得属性丹或丹药）/ 免费打探坊市消息（得修为）/ 换取灵石 |
| 4 | 幽雾竹林 | 《焦尾琴音》 | 苏清音 | 支线奇遇 | 静听仙曲（高额修为 + `拓脉聚元丹`）/ 赠竹露求护身丹（`玄龟护元丹`）/ 问剑竹林 |
| 5 | 幽雾竹林 | 《残剑竹约·中》 | 沈沧澜 | 连续主线 2/3（需 `story_sword_1`） | 共参竹林剑痕 → 写入 `story_sword_2`，获修为 + `庚金淬锋丹` |
| 6 | 幽雾竹林 | 《雾隐茶寮》 | 林悬壶 | 支线奇遇 | 帮控炉火（得 `厚土金刚丹`）/ 请教药理（得修为 + 灵露）/ 讨一壶灵茶（回满部分修为与灵石） |
| 7 | 赤炎古道 | 《地火铸兵》 | 炎无极 | 支线奇遇 | 引火助铸（得 `缩地神行丹` + 修为）/ 以灵石换淬火秘材（花 40 灵石得 `厚土金刚丹`）/ 观摩炉火 |
| 8 | 赤炎古道 | 《赤岩奇货》 | 钱多宝 | 游商抉择 | 花 60 灵石开赤炎宝匣（得 `庚金淬锋丹` 或 `引雷避劫符`）/ 换地火赤晶 / 免费听古道秘闻 |
| 9 | 落雷绝渊 | 《残剑引雷·终》 | 沈沧澜 | 连续主线 3/3（需 `story_sword_2`） | 同抗绝渊天雷 → 写入 `story_sword_3`（完成剑客篇），赠 `引雷避劫符` + `庚金淬锋丹` + `疾风洗髓丹` |
| 10 | 落雷绝渊 | 《天劫问卜》 | 玄微子 | 支线奇遇 | 卜算天劫吉凶（得 `护心避雷丹`）/ 参悟雷纹（得高额修为 + `缩地神行丹`）/ 请教渡劫要诀 |
| 11 | 太虚星海 | 《星盘推演》 | 玄微子 | 支线奇遇 | 凝神入阵（高额修为 + `疾风洗髓丹`）/ 拓印星图（得 `燃血天罡丹`）/ 采撷星砂 |
| 12 | 太虚星海 | 《星海仙市》 | 钱多宝 / 炎无极 | 游商抉择 | 花 150 灵石购太古秘匣（得 `古蛟真髓` + `燃血天罡丹`）/ 听闻混沌仙墟传说（高额修为） |

> **既有奇遇回补**：为既有 `wild_herbalist_choice`（采药人的求助）绑定 `npc_herbalist_lin`；为 `mist_bamboo_lost_cultivator` / `mist_bamboo_flute` 绑定 `npc_bamboo_maiden`；为 `crimson_guardian_choice` 绑定 `npc_fire_forger`，全面提升探索图文氛围。

### 4.4 奇遇剧情弹窗 UI 升级（`JourneyView.vue`）
- 当 `pending.npcPortrait` 存在时，替换原有单调的 `缘` 字圆形徽标，展示**左立绘插画卡片（带古铜画框 + NPC 姓名与名号标签 + 连续剧情章节微标如 `山海奇缘 · 第 2 章`）+ 右卷轴剧情对白与抉择按钮**（移动端自动上下排布，图片限高 `136px` 不挤占选项）；
- 选项若包含 `costStones > 0`，按钮右侧清晰标注 `消耗 X 灵石`，灵石不足时自动禁用并提示；
- 选择完成后若返回 `outcomeText`，在弹窗结算态或历练日志中高亮呈现结局对白与奖励摘要。

---

## 五、模块 E：Google Flow 素材生成与切图规范

> **归档状态（已完成）**：以下 **8 张静态像素原图（均 16:9，`2720×1530`）** 均已在 **Google Flow** 以 `x1` 单张模式逐一生成、视觉验收通过并归档至 `assets/pixel/`；切图脚本与校验脚本由 GPT 同步扩展。

| # | 原图归档路径（`assets/pixel/...`） | 网格 / 背景要求 | 切图产物（`web/public/assets/...`，共 34 份） |
| :-: | :--- | :---: | :--- |
| 1 | `vfx/vfx-frost-prison-1x4.jpg` | 1×4 纯黑底 `#000000` | `vfx/vfx_frost_prison_{cast,release,impact,end}.png` |
| 2 | `vfx/vfx-fire-lotus-1x4.jpg` | 1×4 纯黑底 `#000000` | `vfx/vfx_fire_lotus_{cast,release,impact,end}.png` |
| 3 | `vfx/vfx-star-aegis-1x4.jpg` | 1×4 纯黑底 `#000000` | `vfx/vfx_star_aegis_{cast,release,impact,end}.png` |
| 4 | `vfx/vfx-v026-monster-skills-1x4.jpg` | 1×4 纯黑底 `#000000` | `vfx/vfx_{leopard_thunder_dash,wyrm_flame_breath,sword_spirit_rain,monster_star_shield}.png` |
| 5 | `vfx/vfx-v026-elixir-use-1x4.jpg` | 1×4 纯黑底 `#000000` | `vfx/vfx_elixir_{great_heal,great_mana,stat_burst,iron_ward}.png` |
| 6 | `sprites/sprites-v026-attr-elixirs-2x4.jpg` | 2×4 纯白底 `#FFFFFF` | `icons/icon_elixir_{perm_hp,perm_mp,perm_atk,perm_def,perm_spd,battle_def,battle_spd,battle_berserk}.png` |
| 7 | `sprites/sprites-v026-npcs-a-1x3.jpg` | 1×3 浅灰绿纯底 `#D8E0D8` | `npcs/npc_{herbalist_lin,sword_vagrant,bamboo_maiden}.png` |
| 8 | `sprites/sprites-v026-npcs-b-1x3.jpg` | 1×3 浅灰绿纯底 `#D8E0D8` | `npcs/npc_{market_merchant,fire_forger,star_astrologer}.png` |

---

## 六、验收标准（GPT 交付自检）

1. **静态资源**：`slice_pixel_assets.py`、`verify_pixel_assets.py`、`verify-static-assets.mjs` 全部更新并全绿（资源总数 `119 + 34 = 153` 份）。
2. **后端单测与集成测试**：
   - `mvn test` 全量通过：覆盖永久属性丹服用/上限校验/重算不丢失/死亡级联清理、战斗 `SPD_BUFF`/`BERSERK_BUFF` 计算、剧情 `onceOnly` / `requiredStoryFlag` / `setsStoryFlag` / `costStones` 扣款发奖原子性、全部 18 种丹方 3 材料校验。
3. **前端与契约**：
   - `npm --prefix web run api:check` 与 `npm --prefix web run build` 零报错；
   - 功法神通页确认仅展示已拥有功法；战斗中新神通/新丹药/高阶妖兽均正常播放新 VFX；探索奇遇正常渲染 6 位 NPC 像素插画与结局文本；`1440×900`、`1280×800`、`390×844` 零横向溢出。
