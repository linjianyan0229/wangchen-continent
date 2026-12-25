# 《望尘大陆》v0.6.0（P1 成长闭环 · 器阵同辉 · 镇宗四阶）执行计划书

> **文档定位与分工**
> - **目标版本**：`v0.6.0`（建立在 `v0.5.1` P0 基线上，**无新增 Flyway 数据库迁移，保持 `V10`**）。
> - **核心目标**：完整落地数值路线图中的 **5 项 P1 内容**，打通“心法养成 → 多源掉宝 → 新材锻造 → 套装共鸣 → 镇宗终局”成长闭环：
>   1. **主修心法重数生效**：让已累加的 `proficiency` 真正驱动 `1→4` 重升级，每重 `+8%` 挂机修为加成与 `+8%` 常驻五维；
>   2. **单源道具补齐双源**：为现存 **10 件单源装备 + 5 本单源书卷** 补齐第 2 获取渠道（附带顺修 `BattleRoomManager` 多件 `thunderReduction` 叠加覆盖问题）；
>   3. **锻造系统扩至 `+12` 并消耗 `v0.5.0` 新材料**：保留 `action_type = 'ENHANCE'`（无需改表），在 `+4~+9` 与新增 **`+10~+12` 器灵注灵** 阶段全面消耗 `青玉石髓 / 寒潭冰莲 / 赤凰灵羽 / 九霄仙玉`；
>   4. **装备槽位 × 境界补缺（`+10` 件）+ 4 套套装共鸣（`sets.json`）**：物品总数 `98 → 108`（装备 `28 → 38`），彻底填平 R1–R15 四槽位断层；
>   5. **镇宗妖兽扩至 4 档**：新增灵脉 4 级 **`赤炎煌蛟`** 与灵脉 5 级 **`混沌星兽`**，掉落高阶新材料并提高宗门分红。
> - **职责分工**：
>   - **Antigravity（策划 / 视觉素材 / 验收）**：本文档编写、通过 **Google Flow（严格 `x1` 逐张生成）** 生成并切图落地 **12 份新像素素材**（10 枚 `128×128` 装备图标 + 2 枚 `256×256` 镇宗妖兽立绘），以及后续代码审查与多端实测；
>   - **GPT（全栈工程实现）**：本文档全部后端 Java 逻辑、JSON 配置、前端 Vue/TS 界面、OpenAPI 契约同步、本地校验与 `AGENTS.md` 测试服务器 Docker Compose 部署均交由 GPT 实现。
> - **边界约束**：**不纳入 P2/P3**（锁妖塔、异步切磋、多 NPC 新剧情线、大乘/飞升轮回留待 `v0.7.0`），请勿超范围重构。

---

## 第一部分：主修心法重数生效（零新素材）

### 1.1 现状与问题
- [BattleRoomManager.java](file:///g:/vscode/望尘大陆/server/src/main/java/com/wangchen/battle/BattleRoomManager.java#L197-L231) 每次野外战斗胜利已给当前主修心法 `proficiency + 1`，但第 `225` 行只在 `combatSkill != null` 时升级 `level`，导致主修心法永远停在 **第 1 重**；
- [CultivationEffects.java](file:///g:/vscode/望尘大陆/server/src/main/java/com/wangchen/skill/CultivationEffects.java#L31-L46) 与 [PlayerStatCalculator.java](file:///g:/vscode/望尘大陆/server/src/main/java/com/wangchen/player/PlayerStatCalculator.java#L62-L67) 均未读取 `player_skills.level`，导致重数无任何收益。

### 1.2 设计与公式
新建共享纯工具类 `server/src/main/java/com/wangchen/skill/CultivationLevel.java`：
- **升重阈值**（比战斗神通稍缓，鼓励长期主修）：`15 / 50 / 120` → 对应第 **`2 / 3 / 4` 重**。
- **重数倍率**：`rankPercent = 100 + 8 * (Math.clamp(level, 1, 4) - 1)`（1 重 `100%`、2 重 `108%`、3 重 `116%`、4 重 `124%`）。
- **挂机倍率**：`idleExpMultiplier = 1 + baseIdleBonus * rankPercent / 100`（如 `九霄太初真经` `0.48` → 4 重 **`0.5952`**，约 `+59.5%`）。
- **常驻五维**：`Math.round(flatValue * rankPercent / 100.0)`（如 `渡劫证道经` `atkFlat: 55` → 4 重 **`68`**，`maxHpFlat: 520` → 4 重 **`645`**）。

### 1.3 改动文件
1. **后端**：
   - `CultivationLevel.java`（新增）：`level(int proficiency)`、`percent(int level)`、`scaleBonus(BigDecimal base, int level)`、`scaleFlat(long base, int level)`；
   - `CultivationEffects.java`：SQL 改为 `SELECT skill_code, level, proficiency ...`，用 `Math.max(level, CultivationLevel.level(proficiency))` 缩放 `idleExpMultiplier`；
   - `PlayerStatCalculator.java`：读取 `skill_code, level, proficiency`，对主修心法 `passiveBonus` 五维 flat 项调用 `CultivationLevel.scaleFlat(...)`；
   - `BattleRoomManager.java`：主修心法 `grantProficiency` 时同步计算 `newLevel = Math.max(previous.level(), CultivationLevel.level(proficiency))`；若 `newLevel > previous.level()`，落库后调用 `stats.recalculate(player, false)`，并在 `skillProficiency` 结果节点附加 `newLevel` / `leveledUp: true`（前端战利品可提示“心法精进至第 X 重”）。
2. **前端**：
   - [SkillsPanel.vue](file:///g:/vscode/望尘大陆/web/src/components/SkillsPanel.vue#L47-L51)：将 `progress(code)` 扩展为按类型区分阈值（`COMBAT`: `[10, 30, 80]`，`CULTIVATION`: `[15, 50, 120]`），主修心法卡片也渲染进度条与“升重还需 N 点熟练度 / 已达第四重”，`bonuses(skill, level)` 同步按实际重数展示当前加成，说明文案补充“主修心法熟练度达 15、50、120 升重，每重挂机修为与常驻属性提升 8%”。
3. **测试**：
   - 新增 `CultivationLevelTest.java`；更新 `PlayerStatCalculatorTest.java` 验证 1–4 重 flat 放大；在 `BattleRoomManager` 相关单测/IT 中验证升重后 `maxHp/atk` 即时重算。

---

## 第二部分：单源道具补齐双源 + 雷抗叠加一致性修复

### 2.1 10 件单源装备补充第 2 来源（`monsters.json` / `events.json` / `sect_shop.json`）

| 阶 | 装备 `code` / 名称 | 现有唯一来源 | 新增第 2 来源（克制掉率，防泛滥） |
| :-: | :--- | :--- | :--- |
| R4 | `equip_sword_sovereign_blade` 剑尊残锋剑 | `boss_sword_sovereign (0.18)` | `crimson_ridge` 奇遇或 `monster_spirit_deer (0.012)` |
| R5 | `equip_frost_armor` 玄霜星纹甲 | `monster_thunder_leopard (0.028)` | `boss_sword_sovereign (0.12)` 或 `mist_bamboo` 隐秘事件 |
| R7 | `equip_thunder_spear` 紫电龙吟枪 | `monster_thunder_leopard (0.025)` | `boss_thunder_emperor (0.12)` |
| R7 | `equip_tribulation_jade` 渡劫护心佩 | `monster_flame_wyrm (0.022)` | `boss_thunder_emperor (0.10)` + 藏宝阁可选（脉 3，240 贡献，限 1） |
| R7 | `equip_thunder_crown` 紫霄雷冠 | `boss_thunder_emperor (0.16)` | `monster_thunder_leopard (0.010, broadcast)` |
| R9 | `equip_nine_nether_seal` 九幽镇岳印 | `monster_flame_wyrm (0.022)` | `boss_ancient_flame_dragon (0.12)` |
| R10 | `equip_chaos_lotus_lamp` 混沌青莲灯 | `monster_void_sword_spirit (0.015)` | `boss_ancient_flame_dragon (0.09, broadcast)` |
| R10 | `equip_dragon_scale_robe` 焚天龙鳞袍 | `boss_ancient_flame_dragon (0.16)` | `monster_void_sword_spirit (0.012, broadcast)` |
| R11 | `equip_nine_heavens_sword` 九霄御雷剑 | `monster_void_sword_spirit (0.015)` | `boss_ancient_flame_dragon (0.08, broadcast)` |
| R13 | `equip_chaos_bell` 混沌镇界钟 | `boss_chaos_demon_lord (0.12)` | `monster_celestial_puppet (0.010, broadcast)` |

### 2.2 5 本单源功法书卷补充第 2 来源

| 阶 | 书卷 `code` / 名称 | 现有唯一来源 | 新增第 2 来源 |
| :-: | :--- | :--- | :--- |
| R1 | `book_talisman_heal` 《回春灵符录》 | `wild_bluestone` 事件 | `monster_demon_wolf (0.06)` |
| R3 | `book_azure_cultivation` 《青云吐纳功》 | `mist_bamboo` 事件 | `monster_stone_golem (0.05)` |
| R4 | `book_lotus_rain` 《青莲甘霖术残卷》 | `boss_sword_sovereign (0.26)` | `monster_spirit_deer (0.05)` |
| R7 | `book_purple_star` 《紫微星辰诀》 | `thunder_abyss` 事件 | `monster_thunder_leopard (0.05)` |
| R7 | `book_xuanwu_array` 《玄武镇海阵图》 | `boss_thunder_emperor (0.25)` | `monster_flame_wyrm (0.05)` |

### 2.3 顺修 Bug：野外战斗多件装备 `thunderReduction` 叠加覆盖
- [BattleRoomManager.java](file:///g:/vscode/望尘大陆/server/src/main/java/com/wangchen/battle/BattleRoomManager.java#L302-L303) 目前使用 `player.put("thunderReduction", val)` 会覆盖前一件装备的雷抗。
- 改为与 [SecretRaidManager.java](file:///g:/vscode/望尘大陆/server/src/main/java/com/wangchen/raid/SecretRaidManager.java#L137) 一致：
  ```java
  if (equipment.at("/specialEffects/thunderReduction").isNumber()) {
      double next = player.path("thunderReduction").asDouble()
              + equipment.at("/specialEffects/thunderReduction").asDouble();
      player.put("thunderReduction", Math.min(0.50, next));
  }
  ```

---

## 第三部分：锻造扩至 `+12`（器灵注灵）并全面消耗新材料

### 3.1 数据库兼容性（零迁移）
- `V10` 中 `item_forge_logs.action_type` 仅允许 `'ENHANCE' / 'REFORGE_ROLL' / 'REFORGE_APPLY'`，`before_level / after_level` 均为 `INT >= 0`，无上限 CHECK 约束；
- 因此 **`+10 ~ +12` 复用 `action_type = 'ENHANCE'`**，仅放开代码上限 `9 → 12`（`ForgeService.java` 与 `PlayerStatCalculator.java` 同步修改），**无需新增 SQL 迁移**。

### 3.2 强化等级表（`+1 ~ +12`，`baseStats` 沿用 `base + max(level, round(base × level × 0.08))`；`+10/+11/+12` 对应基础属性 `180%/188%/196%`）

| 目标级 | 阶段名 | 基础灵石（乘品阶倍率） | 基础成功率 | 失败祝福 | 消耗材料 |
| :-: | :--- | ---: | :---: | :---: | :--- |
| `+1 ~ +3` | 淬体锻锋 | `40 / 70 / 110` | `100 / 90 / 80%` | `0 / +10 / +10%` | `mat_monster_core ×(2 / 3 / 4)` |
| `+4 ~ +5` | 玉髓温器 | `180 / 260` | `70 / 60%` | `+10 / +10%` | `mat_thunder_wood ×(2 / 3)` + **`mat_jade_marrow ×(1 / 2)`** |
| `+6 ~ +7` | 冰莲铭纹 | `380 / 550` | `50 / 42%` | `+10 / +12%` | `mat_star_sand ×(2 / 3)` + **`mat_frost_lotus ×(1 / 2)`**（高阶 `+6` 解锁第 2 词条） |
| `+8 ~ +9` | 凰羽涅槃 | `780 / 1,100` | `34 / 26%` | `+12 / +12%` | `mat_star_sand ×(3 / 4)` + `mat_chaos_crystal ×(1 / 2)` + **`mat_phoenix_feather ×(1 / 2)`** |
| **`+10`** | **器灵初醒** | `1,550` | `20%` | `+14%` | `mat_chaos_crystal ×2` + `mat_phoenix_feather ×2` + **`mat_immortal_jade ×1`** |
| **`+11`** | **器灵通玄** | `2,100` | `16%` | `+16%` | `mat_chaos_crystal ×3` + `mat_phoenix_feather ×3` + **`mat_immortal_jade ×2`** |
| **`+12`** | **仙兵证道** | `2,800` | `12%` | `+18%` | `mat_chaos_crystal ×4` + `mat_phoenix_feather ×4` + **`mat_immortal_jade ×3`**（达 `+12` 全服播报 `【仙兵证道】`） |

> 同步更新：
> - [ForgeService.java](file:///g:/vscode/望尘大陆/server/src/main/java/com/wangchen/forge/ForgeService.java#L123-L129)：`ForgeInfo.materials` 键列表补入 `mat_jade_marrow`、`mat_frost_lotus`、`mat_phoenix_feather`、`mat_immortal_jade`；
> - [PlayerStatCalculator.java](file:///g:/vscode/望尘大陆/server/src/main/java/com/wangchen/player/PlayerStatCalculator.java#L82)：`extraLevel` 上限由 `9` 改为 `12`；
> - [EnhanceBadge.vue](file:///g:/vscode/望尘大陆/web/src/components/EnhanceBadge.vue)：新增 `level >= 10` 的 **仙器玉金流光** 样式（`celestial`，区分于 `+9` `divine`）；
> - [ForgeChamberModal.vue](file:///g:/vscode/望尘大陆/web/src/components/ForgeChamberModal.vue)：材料概览栏展示全部 9 种锻造材料，并在 `+10~+12` 显示“器灵注灵”提示文案。

---

## 第四部分：10 件补缺装备（`items.json`）+ 4 套套装共鸣（`sets.json`）

### 4.1 10 件新增补缺装备（填平全部槽位 × 境界断层，装备总数 `28 → 38`，总物品 `98 → 108`）

| # | `code` | 名称 | 槽位 | 品阶 | 阶 | 所属套装 | `baseStats` | `specialEffects` | 回收 | 图标 (`icons/`) | 主要来源 |
| :-: | :--- | :--- | :-: | :-: | :-: | :--- | :--- | :--- | ---: | :--- | :--- |
| 1 | `equip_bamboo_robe` | 青竹云纹袍 | `ARMOR` | `UNCOMMON` | 3 | — | `maxHp: 52, def: 9` | — | 55 | `icon_equip_bamboo_robe.png` | `mist_bamboo` 奇遇、`monster_stone_golem (0.04)` |
| 2 | `equip_thunder_plate` | 惊雷铁壁甲 | `ARMOR` | `RARE` | 7 | `set_thunder_sovereign` | `maxHp: 145, def: 26` | `thunderReduction: 0.06` | 180 | `icon_equip_thunder_plate.png` | `monster_thunder_leopard (0.025)`、`boss_thunder_emperor (0.14)` |
| 3 | `equip_dragon_cuirass` | 赤龙鳞心甲 | `ARMOR` | `EPIC` | 12 | `set_dragon_flame` | `maxHp: 460, def: 74, atk: 18` | — | 620 | `icon_equip_dragon_cuirass.png` | `monster_void_sword_spirit (0.015)`、`boss_ancient_flame_dragon (0.12)` |
| 4 | `equip_immortal_aegis` | 九霄玄仙甲 | `ARMOR` | `LEGENDARY` | 15 | `set_primordial_dao` | `maxHp: 820, def: 132, spd: 12` | `battleStartShieldMaxHpRatio: 0.14, tribulationDamageReduction: 0.10` | 980 | `icon_equip_immortal_aegis.png` | `boss_chaos_demon_lord (0.05)`、`sect_boss_chaos_star_beast` 尾刀/贡献奖池 |
| 5 | `equip_huashen_blade` | 紫微断星刃 | `WEAPON` | `LEGENDARY` | 13 | — | `atk: 78, spd: 14, maxHp: 160` | `raidDamageBonus: 0.09` | 820 | `icon_equip_huashen_blade.png` | `monster_celestial_puppet (0.016)`、`boss_chaos_demon_lord (0.10)` |
| 6 | `equip_dao_breaker_sword` | 渡劫破道剑 | `WEAPON` | `LEGENDARY` | 15 | `set_primordial_dao` | `atk: 124, spd: 22` | `raidDamageBonus: 0.15` | 1,000 | `icon_equip_dao_breaker_sword.png` | `boss_chaos_demon_lord (0.04)`、`monster_void_phoenix (0.005)` |
| 7 | `equip_star_jade_ring` | 星渊玉心戒 | `ACCESSORY` | `EPIC` | 11 | `set_xuanwu_aegis` | `maxHp: 210, maxMp: 180, def: 28` | — | 480 | `icon_equip_star_jade_ring.png` | `void_star_sea` 奇遇、`monster_void_sword_spirit (0.018)` |
| 8 | `equip_dao_source_crown` | 太初道源冠 | `ACCESSORY` | `LEGENDARY` | 14 | `set_primordial_dao` | `maxHp: 380, maxMp: 320, atk: 44, spd: 18` | `tribulationDamageReduction: 0.08` | 880 | `icon_equip_dao_source_crown.png` | `monster_void_phoenix (0.010)`、`boss_chaos_demon_lord (0.08)` |
| 9 | `equip_dragon_soul_seal` | 古龙镇魂印 | `ARTIFACT` | `LEGENDARY` | 12 | `set_dragon_flame` | `maxHp: 340, atk: 58, def: 46` | `raidDamageBonus: 0.08` | 820 | `icon_equip_dragon_soul_seal.png` | `boss_ancient_flame_dragon (0.10)`、`monster_celestial_puppet (0.012)` |
| 10 | `equip_phoenix_mirror` | 涅槃玄凰镜 | `ARTIFACT` | `LEGENDARY` | 14 | — | `maxHp: 420, maxMp: 280, def: 52, spd: 14` | `battleStartShieldMaxHpRatio: 0.12, tribulationDamageReduction: 0.12` | 900 | `icon_equip_phoenix_mirror.png` | `monster_void_phoenix (0.008)`、`boss_chaos_demon_lord (0.06)` |

> 词条池建议：各件 `affixRollCount: 1`（地品/天品 `+6` 解锁第 2 词条），权重沿用 `v0.5.0` 同阶装备尺度（主属性 ~55–60%，副属性 ~40–45%）。\
> **补缺后 4 槽位分布**：
> - 武器：R0 / R4 / R5 / R7 / R8 / R11(×2) / R13 / R14 / R15（共 10 件）
> - 护甲：R0 / R3 / R5 / R7 / R8 / R10 / R12 / R13 / R14 / R15（共 10 件）
> - 饰品：R0(×2) / R5 / R7(×2) / R10 / R11 / R13 / R14（共 9 件）
> - 法宝：R0(×2) / R6 / R9 / R10 / R12 / R13 / R14 / R15（共 9 件）

### 4.2 4 套套装共鸣（新增 `server/src/main/resources/game-data/sets.json`）

| `setCode` | 套装名 | 组成装备（含旧件复用，降低凑套门槛） | **2 件套效果** | **3 件套效果** |
| :--- | :--- | :--- | :--- | :--- |
| `set_thunder_sovereign` | **紫霄雷御** | `紫霄雷冠` / `惊雷铁壁甲` / `紫电龙吟枪` / `紫电金丝甲` | `def +10%`、`thunderReduction +0.08` | `spd +8%`、`tribulationDamageReduction +0.08` |
| `set_xuanwu_aegis` | **玄武镇海** | `玄武天罡铠` / `混沌镇界钟` / `星渊玉心戒` | `maxHp +8%`、`def +8%` | `battleStartShieldMaxHpRatio +0.08`、`teamStartShield +0.05` |
| `set_dragon_flame` | **焚天龙裔** | `焚天龙鳞袍` / `赤龙鳞心甲` / `古龙镇魂印` / `焚天凰羽衣` | `atk +8%`、`maxHp +6%` | `raidDamageBonus +0.10` |
| `set_primordial_dao` | **太初证道** | `太初斩道剑` / `渡劫破道剑` / `九霄玄仙甲` / `太初道源冠` / `造化玉碟残片` | `atk +10%`、`maxHp +10%` | `tribulationDamageReduction +0.10`、`raidDamageBonus +0.10`、`spd +6%` |

> **工程接线**：
> - `GameDataRegistry.java` 加载并校验 `sets.json`（校验 `items.json` 中每个 `setCode` 合法、每套仅允许合法效果字段）；
> - `PlayerStatCalculator.java` 在基础+装备+强化+丹药+心法累加完成后、灵根修正前或后（建议在灵根之前、且明确注释），叠加已激活套装的 `statPercent`（`maxHp/maxMp/atk/def/spd`）；
> - `BattleRoomManager` / `SecretRaidManager` / `TribulationService` 抽离统一工具 `EquipmentEffects.java` 读取“已穿戴装备 `specialEffects` + 已激活套装效果”，消除重复代码并确保单人/秘境/渡劫完全一致；
> - `InventoryPanel.vue` 在“当前汇总属性”下方与装备详情弹窗内展示当前穿戴套装进度（如 `玄武镇海 (2/3)`：高亮已激活词条，灰显未激活词条）。

---

## 第五部分：镇宗妖兽扩至 4 档（零数据库迁移）

### 5.1 扩展 `SectBossBattle.Beast`（`SectBossBattle.java`）

| 档位 | 适用灵脉 | `boss_code` | 名称 | `maxHp` | `atk` | `def` | 每次灵石 | 每次修为 | 击败分红（灵石） | 掉落材料（`prize`） |
| :-: | :-: | :--- | :--- | ---: | ---: | ---: | ---: | ---: | ---: | :--- |
| 1 | 1–2 级 | `sect_boss_vein_tiger` | 噬脉玄虎 | 12,000 | 55 | 24 | 35 | 120 | 200 | `mat_thunder_wood` |
| 2 | 3 级 | `sect_boss_nether_ape` | 九幽镇岳魔猿 | 45,000 | 190 | 95 | 110 | 600 | 600 | `mat_star_sand` |
| **3** | **4 级** | **`sect_boss_crimson_wyrm`** | **赤炎煌蛟** | **120,000** | **380** | **165** | **260** | **1,800** | **1,200** | **`mat_phoenix_feather`** |
| **4** | **5 级** | **`sect_boss_chaos_star_beast`** | **混沌星兽** | **300,000** | **680** | **280** | **520** | **4,200** | **2,400** | **`mat_immortal_jade`** |

- `Beast.tier(int vein)` 改为：`vein <= 2 ? TIGER : vein == 3 ? APE : vein == 4 ? WYRM : STAR_BEAST`。
- `SectPanel.vue:248` 已通过 `'/assets/actors/' + boss.bossCode + '.png'` 自动匹配立绘，**无需额外改渲染路径**；可在镇宗妖兽页脚补一行“灵脉升至 4 / 5 级可解锁赤炎煌蛟 / 混沌星兽”。

---

## 第六部分：新增像素素材清单（共 12 份，Google Flow `x1` 逐张生成）

> 按项目约定，以下素材由 **Antigravity** 通过 Google Flow 逐张生成并切图抠底透明化后放置到对应路径：

| 类别 | 数量 | 尺寸 | 输出目录与文件名 |
| :--- | :-: | :-: | :--- |
| **补缺装备图标** | 10 枚 | `128×128` RGBA PNG | `web/public/assets/icons/`：`icon_equip_bamboo_robe.png`、`icon_equip_thunder_plate.png`、`icon_equip_dragon_cuirass.png`、`icon_equip_immortal_aegis.png`、`icon_equip_huashen_blade.png`、`icon_equip_dao_breaker_sword.png`、`icon_equip_star_jade_ring.png`、`icon_equip_dao_source_crown.png`、`icon_equip_dragon_soul_seal.png`、`icon_equip_phoenix_mirror.png` |
| **镇宗妖兽立绘** | 2 枚 | `256×256` RGBA PNG | `web/public/assets/actors/`：`sect_boss_crimson_wyrm.png`、`sect_boss_chaos_star_beast.png` |

---

## 第七部分：版本同步、校验与远程部署要求

1. **版本同步至 `0.6.0`**：`server/pom.xml`、`OpenApiConfig.java`、`web/package.json`、`web/package-lock.json`、`AuthView.vue`、`GameShell.vue`（`v0.6.0 · 器阵同辉`）。
2. **契约同步**：如新增套装字段到 `Player` / `GameDataBundle` 或 `ForgeInfo`，须重新生成 `docs/openapi/schema.json` 与 `web/src/types/openapi.generated.ts` 并通过 `npm run api:check`。
3. **本地校验**：
   - `cd server && mvn test`（新增/更新：`CultivationLevelTest`、`PlayerStatCalculatorTest`、`GameDataRegistryTest` 含 `sets.json` 校验、`ForgeServiceIT` 覆盖 `+10~+12`、`SectWeeklyServiceIT` 覆盖 4 档妖兽、`BattleRoomManager` 雷抗叠加测试）；
   - `cd web && npm run build && npm run test:combat && npm run api:check`。
4. **远程测试服务器部署（`AGENTS.md`）**：
   - 连接 `.local/test-server.md`（严禁泄露 token/密码）；执行 `sudo /etc/project-test/check`；
   - 使用 `docker-compose.test.yml` 与项目名 `wangchen-continent-test` 构建启动至 `healthy`；
   - 完成全链路回归与脱敏后的 4 项标准化汇报。
