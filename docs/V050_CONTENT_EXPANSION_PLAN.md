# 《望尘大陆》v0.5.0（军械 · 丹道 · 功法心法大扩充）详细数值设计与素材清单

> **文档定位与分工**
> - **目标版本**：`v0.5.0`（建立在已验收的 `v0.4.0` 基线上，精准补齐 15 阶境界 × 4 装备槽位 × 8 灵根 × 中高阶丹药与心法的全部空档与断层，并确保 **11 本新增功法/心法书卷全部拥有独立精绘像素图标**）。
> - **职责分工**：
>   - **Antigravity（策划 / 视觉素材 / 验收）**：负责本文档数值与交互设计、通过 **Google Flow（严格 `x1` 逐张生成）** 生成全部 **8 张像素图集** 并切图抠底落地为 **52 份新资产**（`44` 枚 `128×128` RGBA PNG 图标 + `8` 枚 `256×256` RGBA PNG 战斗特效），以及后续代码审查与多端实测；
>   - **GPT（全栈工程实现）**：**本文档所有静态 JSON 配置（`items.json` / `recipes.json` / `skills.json` / `monsters.json` / `events.json` / `bosses.json` / `sect_shop.json`）、战斗/丹药引擎扩展（`BattleEngine.java` / `SecretRaidEngine.java` / `PlayerService.java`）、前端特效编排（`battleChoreography.ts`）、OpenAPI 契约同步、本地校验与 `AGENTS.md` 远程测试服务器 Docker Compose 部署均交由 GPT 实现**。
> - **扩充规模总览**：
>   - **装备与武器**：`+10` 件（4 武器 + 6 防具/配饰/法宝，总计 `18 → 28` 件）
>   - **炼丹/进阶材料**：`+4` 种（灵/玄/地/天各 1，总计 `9 → 13` 种）
>   - **丹药与三材丹方**：`+8` 种丹药 + `+8` 张三材丹方（总计 `21 → 29` 种/张）
>   - **战斗神通（功法）**：`+6` 门（补齐金/风/土/水/木 5 缺席灵根 + 13 阶全灵根大招，总计 `9 → 15` 门）
>   - **修炼心法**：`+5` 门（补齐筑基期空档 + 中后期流派分岔 + 14 阶终局心法，总计 `5 → 10` 门）
>   - **独立功法书卷**：`+11` 本（**全部独立图标**，总计 `11 → 22` 本）
>   - **新物品总数**：`+33` 件（10 装备 + 4 材料 + 8 丹药 + 11 书卷，总计 `65 → 98` 件）
>   - **新美术资产**：`+52` 份（`44` 枚图标 + `8` 枚战斗特效）

---

## 第一部分：10 件新增装备与武器（`items.json`）

> 统一约束：`category: "EQUIP"`，`usableInBattle: false`，`affixRollCount: 1`（地品/天品在洞府器房淬炼至 `+6` 自动解锁第 2 词条槽）。全部 `icon` 位于 `web/public/assets/icons/`。

| # | `code` | 名称 | 槽位 | 品阶 | 阶序 | `icon` | 基础属性 (`baseStats`) | 特殊效果 (`specialEffects`) | 词条池 (`affixPool`) | 基础回收灵石 | 主要获取途径 |
| :-: | :--- | :--- | :-: | :-: | :-: | :--- | :--- | :--- | :--- | :-: | :--- |
| 1 | `equip_crimson_saber` | 赤炎断岳刀 | `WEAPON` | `RARE` | 5 | `icon_equip_crimson_saber.png` | `atk: 16, maxHp: 40` | — | `saber_atk` 断岳 `atk` +5~11 (60%) / `saber_hp` 赤血 `maxHp` +25~55 (40%) | 140 | `crimson_ridge` 探索奇遇、`monster_stone_golem` / `monster_spirit_deer` 掉落 |
| 2 | `equip_earth_jade_pendant` | 地火玉珏 | `ACCESSORY` | `RARE` | 5 | `icon_equip_earth_jade_pendant.png` | `atk: 9, spd: 5, maxHp: 45` | — | `earth_jade_spd` 踏火 `spd` +2~5 (55%) / `earth_jade_atk` 灼锋 `atk` +4~9 (45%) | 140 | `crimson_ridge` 探索奇遇、`monster_spirit_deer` 掉落 |
| 3 | `equip_iron_bagua_disc` | 玄铁八卦盘 | `ARTIFACT` | `RARE` | 6 | `icon_equip_iron_bagua_disc.png` | `maxHp: 85, def: 15` | `tribulationDamageReduction: 0.08` | `bagua_def` 镇阵 `def` +5~11 (55%) / `bagua_hp` 固元 `maxHp` +35~70 (45%) | 160 | `crimson_ridge` 奇遇、`secret_sword_tomb` (`boss_sword_sovereign`) 掉落 |
| 4 | `equip_thunder_silk_armor` | 紫电金丝甲 | `ARMOR` | `EPIC` | 8 | `icon_equip_thunder_silk_armor.png` | `maxHp: 175, def: 30, spd: 4` | `thunderReduction: 0.08, tribulationDamageReduction: 0.08` | `tsilk_def` 雷铠 `def` +9~17 (55%) / `tsilk_hp` 金缕 `maxHp` +65~120 (45%) | 360 | `monster_thunder_leopard`、`boss_thunder_emperor` 掉落（`broadcast: true`） |
| 5 | `equip_mountain_halberd` | 焚岳重戟 | `WEAPON` | `EPIC` | 8 | `icon_equip_mountain_halberd.png` | `atk: 36, maxHp: 90` | — | `halberd_atk` 焚岳 `atk` +11~20 (60%) / `halberd_hp` 霸体 `maxHp` +45~90 (40%) | 360 | `monster_flame_wyrm`、`boss_thunder_emperor` 掉落（`broadcast: true`；攻血重武，与 `紫电龙吟枪` 分岔） |
| 6 | `equip_star_river_pendant` | 星河聚灵坠 | `ACCESSORY` | `EPIC` | 10 | `icon_equip_star_river_pendant.png` | `maxMp: 170, maxHp: 140, spd: 9` | — | `sriver_mp` 星渊 `maxMp` +60~120 (55%) / `sriver_spd` 流星 `spd` +4~8 (45%) | 460 | `void_star_sea` 奇遇、`boss_ancient_flame_dragon` 掉落（`broadcast: true`） |
| 7 | `equip_lotus_whisk` | 青莲拂尘 | `WEAPON` | `LEGENDARY` | 11 | `icon_equip_lotus_whisk.png` | `atk: 52, maxMp: 240, spd: 8` | `raidDamageBonus: 0.08` | `whisk_mp` 莲元 `maxMp` +90~180 (55%) / `whisk_atk` 净锋 `atk` +18~32 (45%) | 800 | `monster_void_sword_spirit`、`boss_ancient_flame_dragon` 掉落（`broadcast: true`；高灵力法武，与 `九霄御雷剑` 分岔） |
| 8 | `equip_xuanwu_armor` | 玄武天罡铠 | `ARMOR` | `LEGENDARY` | 13 | `icon_equip_xuanwu_armor.png` | `maxHp: 640, def: 102` | `battleStartShieldMaxHpRatio: 0.12` | `xw_armor_def` 玄壁 `def` +22~38 (55%) / `xw_armor_hp` 磐岳 `maxHp` +140~260 (45%) | 820 | `monster_celestial_puppet`、`boss_chaos_demon_lord` 掉落（`broadcast: true`；重盾坦甲，与 `焚天凰羽衣` 分岔） |
| 9 | `equip_primordial_sword` | 太初斩道剑 | `WEAPON` | `LEGENDARY` | 14 | `icon_equip_primordial_sword.png` | `atk: 96, spd: 18` | `raidDamageBonus: 0.12` | `prim_atk` 斩道 `atk` +28~48 (60%) / `prim_spd` 破空 `spd` +7~13 (40%) | 880 | `monster_void_phoenix`、`boss_chaos_demon_lord` 掉落（`broadcast: true`；14 阶毕业武器） |
| 10 | `equip_creation_jade_disc` | 造化玉碟残片 | `ARTIFACT` | `LEGENDARY` | 15 | `icon_equip_creation_jade_disc.png` | `maxHp: 480, maxMp: 340, atk: 64, def: 58, spd: 12` | `tribulationDamageReduction: 0.18, teamStartShield: 0.1` | `creation_hp` 造化 `maxHp` +150~280 (50%) / `creation_atk` 天宪 `atk` +24~40 (50%) | 960 | `boss_chaos_demon_lord`（低概率）、`monster_void_phoenix`（极低概率）掉落（`broadcast: true`；15 阶渡劫毕业法宝） |

---

## 第二部分：4 种新增阶梯材料（`items.json`）

> 统一约束：`category: "MATERIAL"`，克制扩充避免背包碎片化，分阶串联 4–14 阶新丹方。

| # | `code` | 名称 | 品阶 | `icon` | 描述 | 产出分布（采集事件 + 妖兽/BOSS 掉落） |
| :-: | :--- | :--- | :-: | :--- | :--- | :--- |
| 1 | `mat_jade_marrow` | 青玉石髓 | `UNCOMMON` | `icon_mat_jade_marrow.png` | 灵脉深处凝结的青玉髓液，中阶疗伤与护体丹药常用主材。 | `mist_bamboo` & `crimson_ridge` 新增采集事件；`monster_stone_golem` (28%, 1~2)、`monster_spirit_deer` (40%, 1~2) |
| 2 | `mat_frost_lotus` | 寒潭冰莲 | `RARE` | `icon_mat_frost_lotus.png` | 极寒地气滋养的冰蓝莲蕊，可调和烈火与雷霆药性。 | `crimson_ridge` & `thunder_abyss` 新增采集事件；`monster_thunder_leopard` (36%, 1~2) |
| 3 | `mat_phoenix_feather` | 赤凰灵羽 | `EPIC` | `icon_mat_phoenix_feather.png` | 残留涅槃余火的灵禽尾羽，炼制高阶金丹与战丹的珍材。 | `void_star_sea` 新增采集事件；`monster_flame_wyrm` (32%, 1~1)、`boss_ancient_flame_dragon` (85%, 1~2) |
| 4 | `mat_immortal_jade` | 九霄仙玉 | `LEGENDARY` | `icon_mat_immortal_jade.png` | 蕴含太初清气的仙界玉石，炼制至臻回天丹药的瑰宝。 | `nine_heavens_ruin` 新增采集事件；`monster_celestial_puppet` (40%, 1~1)、`monster_void_phoenix` (65%, 1~2)、`boss_chaos_demon_lord` (90%, 1~3) |

---

## 第三部分：8 种新增丹药与 8 张三材丹方（`items.json` + `recipes.json`）

> 所有新丹方严格保持 **3 种材料参与**，与中/高级炼丹师阶梯自然衔接，且材料获取境界 ≤ 丹方境界（不出现跨阶卡材料）。

| # | 丹药 `code` / 名称 | 品阶 | 阶序 | `icon` | 使用范围与效果 (`useEffect`) | 丹方 `code` / 要求阶位 / 费 / 成功 / 暴击 | 三材配方 (`materials`) |
| :-: | :--- | :-: | :-: | :--- | :--- | :--- | :--- |
| 1 | `elixir_hp_large`<br>生生造化丹 | `EPIC` | 8 | `icon_elixir_hp_large.png` | `usableInBattle: true` (限3/CD1)<br>`HEAL`: `flatAmount: 680, maxHpRatio: 0.34` | `recipe_hp_large` · `JUNIOR_ALCHEMIST`<br>120 灵石 · 80% · 暴击 12% | `mat_spirit_herb ×4`<br>`mat_jade_marrow ×2`<br>`mat_frost_lotus ×2` |
| 2 | `elixir_mp_large`<br>太虚聚灵丹 | `EPIC` | 8 | `icon_elixir_mp_large.png` | `usableInBattle: true` (限3/CD1)<br>`RESTORE_MP`: `flatAmount: 420, maxMpRatio: 0.34` | `recipe_mp_large` · `JUNIOR_ALCHEMIST`<br>130 灵石 · 80% · 暴击 12% | `mat_spirit_dew ×4`<br>`mat_frost_lotus ×2`<br>`mat_star_sand ×1` |
| 3 | `elixir_hp_supreme`<br>九转回天丹 | `LEGENDARY` | 12 | `icon_elixir_hp_supreme.png` | `usableInBattle: true` (限3/CD1)<br>`HEAL`: `flatAmount: 1800, maxHpRatio: 0.42` | `recipe_hp_supreme` · `INTERMEDIATE_ALCHEMIST`<br>340 灵石 · 70% · 暴击 10% | `mat_phoenix_feather ×2`<br>`mat_immortal_jade ×1`<br>`mat_spirit_herb ×5` |
| 4 | `elixir_mp_supreme`<br>仙源凝露丹 | `LEGENDARY` | 12 | `icon_elixir_mp_supreme.png` | `usableInBattle: true` (限3/CD1)<br>`RESTORE_MP`: `flatAmount: 1100, maxMpRatio: 0.42` | `recipe_mp_supreme` · `INTERMEDIATE_ALCHEMIST`<br>360 灵石 · 70% · 暴击 10% | `mat_immortal_jade ×1`<br>`mat_star_sand ×3`<br>`mat_spirit_dew ×5` |
| 5 | `elixir_battle_shield`<br>玄冥护盾丹 | `RARE` | 7 | `icon_elixir_battle_shield.png` | `usableInBattle: true, usableInRaid: true` (限2/CD2)<br>**`SHIELD_BUFF`**: `shieldMaxHpRatio: 0.22, damageReduction: 0.15, durationRounds: 2` | `recipe_battle_shield` · `JUNIOR_ALCHEMIST`<br>95 灵石 · 80% · 暴击 12% | `mat_frost_lotus ×2`<br>`mat_jade_marrow ×2`<br>`mat_monster_core ×2` |
| 6 | `elixir_thunder_ward_plus`<br>九霄避劫金丹 | `EPIC` | 9 | `icon_elixir_thunder_ward_plus.png` | `usableInTribulation: true`<br>`THUNDER_WARD`: `value: 0.35`（全雷伤 `-35%`） | `recipe_thunder_ward_plus` · `INTERMEDIATE_ALCHEMIST`<br>260 灵石 · 74% · 暴击 10% | `mat_phoenix_feather ×2`<br>`mat_thunder_wood ×3`<br>`mat_star_sand ×2` |
| 7 | `elixir_battle_fury`<br>天罡破军丹 | `EPIC` | 10 | `icon_elixir_battle_fury.png` | `usableInBattle: true, usableInRaid: true` (限1/CD3)<br>`BERSERK_BUFF`: `attackBonus: 0.40, critBonus: 0.18, durationRounds: 2` | `recipe_battle_fury` · `INTERMEDIATE_ALCHEMIST`<br>280 灵石 · 72% · 暴击 10% | `mat_phoenix_feather ×2`<br>`mat_dragon_marrow ×1`<br>`mat_earth_ember ×4` |
| 8 | `elixir_perm_yuanying`<br>元婴洗脉丹 | `EPIC` | 9 | `icon_elixir_perm_yuanying.png` | `PERMANENT_STAT`: `stats: { maxHp: 35, atk: 6, def: 5 }, maxUseCount: 8`（**同步更新修士命簿丹药总上限 `55 → 63`**） | `recipe_perm_yuanying` · `INTERMEDIATE_ALCHEMIST`<br>320 灵石 · 72% · 暴击 10% | `mat_frost_lotus ×3`<br>`mat_phoenix_feather ×2`<br>`mat_star_sand ×2` |

> **工程备注**：
> - `PlayerService.java` 中 `elixirUsage(...)` 默认键列表需加入 `"elixir_perm_yuanying"`，确保 `GET /api/player/me` 与修士命簿正确展示 `0 / 8` 进度；
> - `elixir_hp_large` / `elixir_mp_large` / `elixir_hp_supreme` / `elixir_mp_supreme` 在多人秘境战（`SecretRaidManager`）中也应兼容 `usableInBattle: true` 携带使用；
> - `BattleEngine.java` 与 `SecretRaidEngine.java` 需支持新的 `SHIELD_BUFF` 丹药效果类型（施加护盾 `shieldMaxHpRatio` + 减伤 `damageReduction`，持续 `durationRounds` 回合）。
> - `elixir_perm_yuanying` 建议同时以较低周限购加入 `sect_shop.json`（灵脉 4 级，`contributionCost: 220`, `weeklyLimit: 1`），`mat_frost_lotus`（灵脉 3 级）/ `mat_phoenix_feather`（灵脉 4 级）亦可选配入藏宝阁，方便小圈子流通。

---

## 第四部分：6 门新增战斗神通 + 5 门修炼心法 + 11 本独立书卷（`skills.json` + `items.json`）

### 4.1 六门战斗神通（补齐金/风/土/水/木 5 缺席灵根 + 13 阶全灵根终局大招）

| # | 技能 `code` / 名称 | 品阶 | 阶序 | 灵根 | 耗灵 / CD | 技能图标 (`icons/`) | 战斗特效 (`vfx/`) | 效果与数值 (`effect`) |
| :-: | :--- | :-: | :-: | :-: | :-: | :--- | :--- | :--- |
| 1 | `skill_metal_sword_array`<br>庚金剑阵 | `RARE` | 4 | `METAL` | 24 / 2 | `icon_skill_metal_sword_array.png` | `vfx_metal_sword_array.png` | 单体 `2.15×` 伤害，**无视目标 `20%` 防御**（`defIgnoreRatio: 0.20`）；金灵根伤害 `×1.12` |
| 2 | `skill_wind_blade`<br>疾风断空刃 | `RARE` | 5 | `WIND` | 25 / 2 | `icon_skill_wind_blade.png` | `vfx_wind_blade.png` | 单体 `1.95×` 伤害，自身获 2 回合 **身法 `+20%`、暴击 `+8%`**；风灵根伤害 `×1.10` |
| 3 | `skill_earth_bastion`<br>厚土镇岳诀 | `RARE` | 6 | `EARTH` | 28 / 3 | `icon_skill_earth_bastion.png` | `vfx_earth_bastion.png` | 单体 `1.80×` 伤害，自身获 **`16% maxHp` 护盾 + `20%` 减伤**（2 回合）；土灵根护盾 `+15%` |
| 4 | `skill_water_mirror`<br>玄水灵潮术 | `EPIC` | 8 | `WATER` | 32 / 3 | `icon_skill_water_mirror.png` | `vfx_water_mirror.png` | 单体 `2.35×` 伤害，回复自身 **`15% maxMp` + `10% maxHp`**；水灵根回复 `+15%` |
| 5 | `skill_wood_vine_bloom`<br>青木枯荣印 | `EPIC` | 10 | `WOOD` | 40 / 3 | `icon_skill_wood_vine_bloom.png` | `vfx_wood_vine_bloom.png` | 单体 `2.70×` 伤害，并治疗自身（秘境多人战中自动治疗血量最低存活队友）**`18% maxHp`**；木灵根治疗 `+15%` |
| 6 | `skill_void_sword_fall`<br>太虚诛仙剑 | `LEGENDARY` | 13 | 全灵根 | 62 / 4 | `icon_skill_void_sword_fall.png` | `vfx_void_sword_fall.png` | 单体 **`3.50×`** 毁灭剑伤，附带 **`+15%` 暴击率**（`bonusCritChance: 0.15`） |

### 4.2 五门修炼心法（补齐筑基空档 + 流派双分支 + 14 阶终局冲刺）

| # | 心法 `code` / 名称 | 品阶 | 阶序 | 图标 (`icons/`) | 被动属性 (`passiveBonus`) | 流派定位 |
| :-: | :--- | :-: | :-: | :--- | :--- | :--- |
| 7 | `cult_blazing_yang`<br>赤阳炼气诀 | `RARE` | 5 | `icon_cult_blazing_yang.png` | `idleExpMultiplier: 0.17, atkFlat: 14, maxHpFlat: 60` | 筑基期攻血心法（与玄武龟息功双选） |
| 8 | `cult_xuanwu_breath`<br>玄武龟息功 | `RARE` | 5 | `icon_cult_xuanwu_breath.png` | `idleExpMultiplier: 0.16, maxHpFlat: 120, defFlat: 16` | 筑基期防血抗雷心法 |
| 9 | `cult_wind_cloud`<br>风云御虚诀 | `EPIC` | 8 | `icon_cult_wind_cloud.png` | `idleExpMultiplier: 0.27, atkFlat: 22, spdFlat: 10, maxMpFlat: 50` | 金丹中后期高速身法输出心法 |
| 10 | `cult_azure_lotus_heart`<br>青莲净世心经 | `LEGENDARY` | 10 | `icon_cult_azure_lotus_heart.png` | `idleExpMultiplier: 0.34, maxHpFlat: 260, defFlat: 36, maxMpFlat: 160` | 元婴期高防续航心法（与 `太虚混沌经` 双选） |
| 11 | `cult_immortal_ascension`<br>渡劫证道经 | `LEGENDARY` | 14 | `icon_cult_immortal_ascension.png` | `idleExpMultiplier: 0.55, maxHpFlat: 520, maxMpFlat: 360, atkFlat: 55, defFlat: 45, spdFlat: 14` | 14 阶终局全维冲刺渡劫心法 |

### 4.3 全部 11 本独立功法书卷（`items.json`, `category: "MATERIAL"`, 含 `learnsSkillCode`）

| # | 书卷 `code` | 名称 | 对应 `learnsSkillCode` | 品阶 | 独立图标 (`icons/`) | 主要获取途径 |
| :-: | :--- | :--- | :--- | :-: | :--- | :--- |
| 1 | `book_metal_sword_array` | 《庚金剑阵残卷》 | `skill_metal_sword_array` | `RARE` | `icon_book_metal_sword_array.png` | `monster_spirit_deer` (10%)、`boss_sword_sovereign` (18%) |
| 2 | `book_wind_blade` | 《疾风断空刃残卷》 | `skill_wind_blade` | `RARE` | `icon_book_wind_blade.png` | `crimson_ridge` 奇遇、`monster_spirit_deer` (8%) |
| 3 | `book_earth_bastion` | 《厚土镇岳诀残卷》 | `skill_earth_bastion` | `RARE` | `icon_book_earth_bastion.png` | `monster_stone_golem` (5%)、`boss_sword_sovereign` (16%) |
| 4 | `book_water_mirror` | 《玄水灵潮术残卷》 | `skill_water_mirror` | `EPIC` | `icon_book_water_mirror.png` | `monster_thunder_leopard` (8%)、`boss_thunder_emperor` (18%) |
| 5 | `book_wood_vine_bloom` | 《青木枯荣印残卷》 | `skill_wood_vine_bloom` | `EPIC` | `icon_book_wood_vine_bloom.png` | `monster_flame_wyrm` (6%)、`boss_ancient_flame_dragon` (18%) |
| 6 | `book_void_sword_fall` | 《太虚诛仙剑图》 | `skill_void_sword_fall` | `LEGENDARY` | `icon_book_void_sword_fall.png` | `monster_void_phoenix` (4%, `broadcast`)、`boss_chaos_demon_lord` (12%, `broadcast`) |
| 7 | `book_blazing_yang` | 《赤阳炼气诀》 | `cult_blazing_yang` | `RARE` | `icon_book_blazing_yang.png` | `crimson_ridge` 奇遇、`monster_stone_golem` (5%) |
| 8 | `book_xuanwu_breath` | 《玄武龟息功》 | `cult_xuanwu_breath` | `RARE` | `icon_book_xuanwu_breath.png` | `mist_bamboo` 奇遇、`boss_sword_sovereign` (14%) |
| 9 | `book_wind_cloud` | 《风云御虚诀》 | `cult_wind_cloud` | `EPIC` | `icon_book_wind_cloud.png` | `thunder_abyss` 奇遇、`boss_thunder_emperor` (16%) |
| 10 | `book_azure_lotus_heart` | 《青莲净世心经》 | `cult_azure_lotus_heart` | `LEGENDARY` | `icon_book_azure_lotus_heart.png` | `monster_void_sword_spirit` (4%, `broadcast`)、`boss_ancient_flame_dragon` (14%, `broadcast`) |
| 11 | `book_immortal_ascension` | 《渡劫证道经》 | `cult_immortal_ascension` | `LEGENDARY` | `icon_book_immortal_ascension.png` | `monster_void_phoenix` (3%, `broadcast`)、`boss_chaos_demon_lord` (10%, `broadcast`) |

---

## 第五部分：战斗与特效接线规范（前后端协同要点）

1. **后端引擎扩展**：
   - `BattleEngine.java` 与 `SecretRaidEngine.java`：
     - 伤害计算支持 `effect.defIgnoreRatio`（按 `def * (1 - defIgnoreRatio)` 计算减伤）；
     - 攻击技能执行后支持附加自身 Buff（`spdBonusRatio` + `bonusCritChance` + `durationRounds`）、自身护盾减伤（`shieldMaxHpRatio` + `damageReduction` + `durationRounds`）、回灵回血（`restoreMpRatio` + `healMaxHpRatio`）、或攻击兼治疗最低血队友（`skill_wood_vine_bloom`）；
     - 丹药支持 `SHIELD_BUFF`（护盾 `shieldMaxHpRatio` + 减伤 `damageReduction`）并在 `elixir_battle_shield` / `elixir_battle_fury` 中支持单人 + 秘境双场景服用。
   - `PlayerService.java`：`elixirUsage(...)` 默认键补入 `"elixir_perm_yuanying"`；`GameShell.vue` 修士命簿中总上限自动按 `bundle.items` 汇总（确认显示 `共服 X / 63 颗`）。
   - `events.json`：为 `mist_bamboo`、`crimson_ridge`、`thunder_abyss`、`void_star_sea`、`nine_heavens_ruin` 补充产出 4 种新材料的探索/奇遇事件，确保炼丹炉的缺料来源提示能自动聚合出全部产地。
   - 所有新增天品（`LEGENDARY`）装备与书卷掉落配置 `broadcast: true`。
2. **前端战斗编排（`web/src/components/battle/battleChoreography.ts`）**：
   - `actionVfx` 新增以下映射（同步补充 `names` 中文映射表）：
     - `skill_metal_sword_array` → `{ cast: 'vfx_sword_qi_cast', release: 'vfx_metal_sword_array', impact: 'vfx_heavy_hit', end: 'vfx_sword_qi_end', move: 'projectile', shake: 'medium' }`
     - `skill_wind_blade` → `{ release: 'vfx_wind_blade', impact: 'vfx_hit_spark', end: 'vfx_wind_blade', move: 'projectile', shake: 'medium' }`
     - `skill_earth_bastion` → `{ cast: 'vfx_shield_cast', release: 'vfx_earth_bastion', impact: 'vfx_heavy_hit', end: 'vfx_shield_aura', move: 'melee', shake: 'heavy' }`
     - `skill_water_mirror` → `{ release: 'vfx_water_mirror', impact: 'vfx_hit_spark', end: 'vfx_mana_aura', move: 'projectile', shake: 'medium' }`
     - `skill_wood_vine_bloom` → `{ release: 'vfx_wood_vine_bloom', impact: 'vfx_heal_aura', end: 'vfx_wood_vine_bloom', move: 'projectile', shake: 'light' }`
     - `skill_void_sword_fall` → `{ cast: 'vfx_sword_qi_cast', release: 'vfx_void_sword_fall', impact: 'vfx_heavy_hit', end: 'vfx_void_sword_fall', move: 'thunder', shake: 'heavy' }`
     - `elixir_battle_shield` → `{ cast: 'vfx_elixir_shield_ward', release: 'vfx_elixir_shield_ward', end: 'vfx_shield_aura', move: 'self', shake: 'light' }`
     - `elixir_battle_fury` → `{ cast: 'vfx_elixir_fury_aura', release: 'vfx_elixir_fury_aura', end: 'vfx_elixir_fury_aura', move: 'self', shake: 'medium' }`
     - `elixir_hp_large` / `elixir_hp_supreme` 复用 `vfx_elixir_great_heal`；`elixir_mp_large` / `elixir_mp_supreme` 复用 `vfx_elixir_great_mana`。
   - 左侧导航底标更新为 `v0.5.0 · 百兵万法`；`web/package.json` 版本号升至 `0.5.0`。

---

## 第六部分：Google Flow 视觉素材清单（共 **8 张图集** → 产出 **52 份新资产**）

> **素材落地状态：全部 52 / 52 份新资产已通过 Google Flow（严格 `x1` 逐张生图）生成、切图抠底、暗底逐帧验图完毕，均已就位在 `web/public/assets/`，工程实现直接引用即可！**
> - 图标规范：`128×128` 透明 RGBA PNG（`web/public/assets/icons/`），共 `44` 枚（含 **11 本全独立书卷图标**）；
> - 特效规范：`256×256` 透明 RGBA PNG（`web/public/assets/vfx/`），共 `8` 枚。

| 图集 | 规格 | 产出明细（共 52 份） |
| :-: | :-: | :--- |
| **I1** | `2×4` 白底 | `icon_equip_crimson_saber`, `icon_equip_earth_jade_pendant`, `icon_equip_iron_bagua_disc`, `icon_equip_thunder_silk_armor`, `icon_equip_mountain_halberd`, `icon_equip_star_river_pendant`, `icon_equip_lotus_whisk`, `icon_equip_xuanwu_armor` |
| **I2** | `2×4` 白底 | `icon_equip_primordial_sword`, `icon_equip_creation_jade_disc`, `icon_mat_jade_marrow`, `icon_mat_frost_lotus`, `icon_mat_phoenix_feather`, `icon_mat_immortal_jade`, `icon_elixir_hp_large`, `icon_elixir_mp_large` |
| **I3** | `2×4` 白底 | `icon_elixir_hp_supreme`, `icon_elixir_mp_supreme`, `icon_elixir_battle_shield`, `icon_elixir_thunder_ward_plus`, `icon_elixir_battle_fury`, `icon_elixir_perm_yuanying`, `icon_skill_metal_sword_array`, `icon_skill_wind_blade` |
| **I4** | `2×4` 白底 | `icon_skill_earth_bastion`, `icon_skill_water_mirror`, `icon_skill_wood_vine_bloom`, `icon_skill_void_sword_fall`, `icon_cult_blazing_yang`, `icon_cult_xuanwu_breath`, `icon_cult_wind_cloud`, `icon_cult_azure_lotus_heart` |
| **I5** | `2×4` 白底 | `icon_cult_immortal_ascension`, `icon_book_metal_sword_array`, `icon_book_wind_blade`, `icon_book_earth_bastion`, `icon_book_water_mirror`, `icon_book_wood_vine_bloom`, `icon_book_void_sword_fall`, `icon_book_blazing_yang` |
| **I6** | `1×4` 白底 | `icon_book_xuanwu_breath`, `icon_book_wind_cloud`, `icon_book_azure_lotus_heart`, `icon_book_immortal_ascension` |
| **V1** | `1×4` 黑底 | `vfx_metal_sword_array`, `vfx_wind_blade`, `vfx_earth_bastion`, `vfx_water_mirror` |
| **V2** | `1×4` 黑底 | `vfx_wood_vine_bloom`, `vfx_void_sword_fall`, `vfx_elixir_shield_ward`, `vfx_elixir_fury_aura` |

---

## 第七部分：本地校验、测试服务器容器化部署与验收标准（遵循 `AGENTS.md`）

1. **本地前置校验**：
   - 后端：`mvn test` 全绿（新增单测覆盖：`defIgnoreRatio` 破防、混合攻盾/攻回灵/攻奶神通、`SHIELD_BUFF` 战丹、4 新材料掉落与丹方校验、`elixir_perm_yuanying` 服用上限 8 与属性计算、11 本新书卷研读解锁）；
   - 前端：`npm --prefix web run api:check`、`npm --prefix web run test:combat`、`npm --prefix web run build` 全绿；桌面 `1440×900` 与手机 `390×844` 零横向溢出。
2. **远程测试服务器部署与实测（必须严格执行 `AGENTS.md`）**：
   - 读取 `.local/test-server.md` 连接测试服务器（**严禁在代码、Git、日志或汇报中泄露 SSH token、数据库/Redis 密码或 `/etc/project-test/services.env` 内容**）；
   - 先执行 `sudo /etc/project-test/check` 确认 PostgreSQL / Redis 连通；
   - 使用独立项目名 `wangchen-continent-test`、`docker-compose.test.yml`（双网 `1panel-network` + 内部网络、复用 `panel-postgresql`、`env_file: /etc/project-test/services.env`）与 BuildKit 构建启动，严禁任何破坏性卷/库操作；
   - 等待 `server`（`/actuator/health`）与 `web`（`/healthz`）均进入 `healthy` 后，完成全链路与 `v0.5.0` 专项实测（52 份新素材加载零 404、储物袋/炼丹炉/功法神通/修士命簿 63 颗上限、新神通释放特效及 `SHIELD_BUFF` 战丹实战、PostgreSQL 校验）；
   - 按 `AGENTS.md` 输出脱敏 4 项结果汇报：**访问地址 / 部署目录与项目名 / 容器状态 / 测试结果**。
