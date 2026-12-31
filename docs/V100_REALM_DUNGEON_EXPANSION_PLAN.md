# 《望尘大陆》v1.0.0 境界飞升、高难突破、新秘境与单人副本策划及工程实现说明

> **文档定位与当前进度**
> - **基线版本**：`v0.9.0`（含 `V14__alchemy_expansion.sql`、`15` 阶境界、`4` 处组队秘境、`121` 件物品、`42` 张丹方）。
> - **本次已交付**：
>   1. 全部 **9 张 Google Flow 2K 原图**（`2720×1530`，`Nano Banana 3` / `16:9` / `x1`）已下载并经 Pillow 切图、泛洪去底与镂空精修；
>   2. **18 份可直接上传 CDN 的成品素材** 已落地 **`.local/cdn-asscet/`**（含 `scenes/` 6 张 `1280×720` 无损 WebP、`actors/` 6 张 `256×256` RGBA PNG、`icons/` 6 张 `128×128` RGBA PNG），且已全部上传至 **123 云盘 CDN**（完整直链见 §7.2，可直接粘贴进 `web/src/utils/cdnAssets.ts`）；
>   3. 本文件给出完整数值表、配置规范、`V15` 数据库迁移草案、前后端改动清单与验收标准，**本次未改动任何业务代码或数据库配置**。
> - **实施阶段提醒**：工程落地时直接将 §7.2 的 **18 条 CDN 映射** 合入 `web/src/utils/cdnAssets.ts`，并建议将 `.local/cdn-asscet/` 的 3 个子目录同步至 `web/public/assets/` 作为本地自动回退源；编码测试完成后按 [AGENTS.md](../AGENTS.md) 执行本地检查与测试服务器容器化部署验证。

---

## 目录
1. [境界体系扩展（15 阶 → 24 阶）](#一境界体系扩展15-阶--24-阶)
2. [突破难度全面上调与天劫增强](#二突破难度全面上调与天劫增强)
3. [新增 3 处高阶组队秘境（4 → 7 处）](#三新增-3-处高阶组队秘境4--7-处)
4. [新增 3 座单人副本（全新 SOLO_DUNGEON 玩法）](#四新增-3-座单人副本全新-solo_dungeon-玩法)
5. [1-2 试炼场所回血/回灵丹爆率微调](#五1-2-试炼场所回血回灵丹爆率微调)
6. [新增 6 件物品（钥匙 · 破境丹 · 试炼令）](#六新增-6-件物品钥匙--破境丹--试炼令)
7. [已交付素材清单（.local/cdn-asscet/ 共 18 份）](#七已交付素材清单localcdn-asscet-共-18-份)
8. [数据库迁移草案与前后端改动清单](#八数据库迁移草案与前后端改动清单)
9. [测试与验收标准](#九测试与验收标准)

---

## 一、境界体系扩展（15 阶 → 24 阶）

### 1.1 现状与兼容性核查
- `players.realm_order` 无数据库上限 `CHECK` 约束；
- `GameDataRegistry.java` 仅校验 `order` 从 `1` 连续递增且**最高境界不可配置 `tribulation`**；
- 原 `15` 阶 `DUJIE_1`（渡劫初期）为封顶境界，本次将其开放突破至 `16` 阶，并新增 **`9` 阶**（直达 `24` 阶 `飞升仙尊`），完整覆盖渡劫 → 大乘 → 真仙 → 金仙 → 飞升。

### 1.2 全部 24 阶境界数值总表（含难度上调后参数）

> 标 **`★`** 为本次新增境界；`旧值` 列为当前 `realms.json` 原始参数，便于 diff 审核。

| 阶 | `code` | 境界名 | `expRequired`（旧→新） | `breakthroughRate`（旧→新） | `breakthroughStones`（旧→新） | `pillBonusCap`（旧→新） | `failureExpLossRatio`（旧→新） | `maxHp` | `maxMp` | `atk` | `def` | `spd` | 天劫 |
|---:|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|
| 1 | `LIANQI_1` | 炼气初期 | 120 → **120** | 95% → **92%** | 0 → **0** | 100% → **100%** | 10% → **10%** | 120 | 80 | 14 | 8 | 12 | - |
| 2 | `LIANQI_2` | 炼气中期 | 300 → **320** | 88% → **84%** | 0 → **10** | 100% → **80%** | 10% → **12%** | 155 | 105 | 19 | 11 | 14 | - |
| 3 | `LIANQI_3` | 炼气后期 | 700 → **760** | 80% → **74%** | 0 → **20** | 100% → **60%** | 10% → **14%** | 205 | 140 | 26 | 16 | 17 | - |
| 4 | `LIANQI_4` | 炼气大圆满 | 1,500 → **1,750** | 72% → **64%** | 30 → **45** | 35% → **30%** | 12% → **16%** | 275 | 190 | 36 | 23 | 20 | 四道青雷劫 |
| 5 | `ZHUJI_1` | 筑基初期 | 3,600 → **4,200** | 65% → **57%** | 60 → **90** | 40% → **32%** | 12% → **16%** | 390 | 270 | 51 | 34 | 24 | - |
| 6 | `ZHUJI_2` | 筑基中期 | 8,000 → **9,600** | 55% → **47%** | 120 → **180** | 35% → **28%** | 15% → **19%** | 540 | 380 | 70 | 48 | 29 | 六道玄雷劫 |
| 7 | `JINDAN_1` | 金丹初期 | 16,000 → **19,500** | 52% → **44%** | 200 → **300** | 40% → **32%** | 15% → **19%** | 780 | 560 | 98 | 68 | 35 | - |
| 8 | `JINDAN_2` | 金丹中期 | 28,000 → **34,000** | 48% → **40%** | 320 → **480** | 40% → **30%** | 15% → **20%** | 1,080 | 780 | 132 | 92 | 41 | - |
| 9 | `JINDAN_3` | 金丹后期 | 48,000 → **60,000** | 42% → **34%** | 500 → **750** | 32% → **26%** | 18% → **22%** | 1,480 | 1,060 | 176 | 124 | 48 | 七道紫金心魔劫 |
| 10 | `YUANYING_1` | 元婴初期 | 82,000 → **105,000** | 40% → **32%** | 800 → **1,200** | 38% → **30%** | 18% → **22%** | 2,050 | 1,480 | 238 | 168 | 56 | - |
| 11 | `YUANYING_2` | 元婴中期 | 135,000 → **172,000** | 36% → **28%** | 1,200 → **1,800** | 38% → **28%** | 18% → **24%** | 2,780 | 2,000 | 315 | 222 | 65 | - |
| 12 | `YUANYING_3` | 元婴后期 | 220,000 → **285,000** | 32% → **24%** | 1,800 → **2,700** | 30% → **24%** | 20% → **25%** | 3,750 | 2,700 | 415 | 292 | 75 | 九道九霄天劫 |
| 13 | `HUASHEN_1` | 化神初期 | 360,000 → **465,000** | 30% → **22%** | 2,800 → **4,200** | 35% → **28%** | 20% → **26%** | 5,100 | 3,650 | 545 | 385 | 86 | - |
| 14 | `HUASHEN_2` | 化神圆满 | 580,000 → **760,000** | 24% → **18%** | 4,500 → **6,800** | 28% → **22%** | 22% → **28%** | 6,900 | 4,950 | 715 | 505 | 98 | 九道太虚紫霄劫 |
| 15 | `DUJIE_1` | 渡劫初期（开放突破） | 999,999 → **1,150,000** | 0% → **20%** | 0 → **9,500** | 0% → **26%** | 0% → **26%** | 9,400 | 6,800 | 940 | 665 | 112 | - |
| 16 | **`DUJIE_2`** ★ | **渡劫中期** | **1,750,000** | **18%** | **13,500** | **25%** | **28%** | 12,600 | 9,100 | 1,230 | 870 | 126 | - |
| 17 | **`DUJIE_3`** ★ | **渡劫后期** | **2,650,000** | **15%** | **19,000** | **22%** | **30%** | 16,900 | 12,200 | 1,610 | 1,140 | 141 | 九道红莲业火劫 |
| 18 | **`DACHENG_1`** ★ | **大乘初期** | **3,950,000** | **16%** | **26,000** | **24%** | **28%** | 22,800 | 16,500 | 2,120 | 1,500 | 157 | - |
| 19 | **`DACHENG_2`** ★ | **大乘中期** | **5,800,000** | **14%** | **35,000** | **22%** | **30%** | 30,600 | 22,100 | 2,780 | 1,970 | 174 | - |
| 20 | **`DACHENG_3`** ★ | **大乘后期** | **8,500,000** | **11%** | **48,000** | **20%** | **32%** | 41,000 | 29,600 | 3,650 | 2,590 | 192 | 十二道混沌灭世劫 |
| 21 | **`ZHENXIAN_1`** ★ | **真仙初期** | **12,500,000** | **12%** | **65,000** | **22%** | **32%** | 55,500 | 40,000 | 4,820 | 3,420 | 212 | - |
| 22 | **`ZHENXIAN_2`** ★ | **真仙圆满** | **18,500,000** | **9%** | **90,000** | **18%** | **35%** | 74,500 | 53,600 | 6,350 | 4,510 | 233 | 十二道紫微飞升劫 |
| 23 | **`JINXIAN_1`** ★ | **金仙初期** | **28,000,000** | **8%** | **125,000** | **18%** | **35%** | 100,000 | 72,000 | 8,400 | 5,960 | 255 | - |
| 24 | **`FEISHENG_1`** ★ | **飞升仙尊**（封顶） | **99,999,999** | **0%** | **0** | **0%** | **0%** | 135,000 | 97,000 | 11,200 | 7,950 | 280 | - |

> **挂机产出配套建议**：新增 1~2 处高阶野外挂机地图（如 `16` 阶 `idleExpPerSec ≈ 2.40`、`20` 阶 `idleExpPerSec ≈ 4.50`）或提升 `nine_heavens_ruin` 收益及单人副本/新秘境修为投放，确保 `15→24` 阶具备合理成长节奏。

---

## 二、突破难度全面上调与天劫增强

### 2.1 四重难度调节策略
1. **成功率压低 + 硬顶收紧**：
   - `BreakthroughPills.rate()` 建议将最高成功率上限从固定 `0.95`（`order <= 3` 为 `1.00`）调整为分档封顶：
     - `order <= 3`：`1.00`
     - `4 <= order <= 14`：`0.90`
     - `15 <= order <= 23`：`0.85`
2. **丹药加成上限收紧（`pillBonusCap`）**：炼气后期起压缩至 `18%~32%`，防止玩家用低阶丹无限堆满。
3. **资源成本与失败惩罚提高**：叩关灵石上调 `45%~55%`，失败修为损失比例由 `10%~22%` 提升至 `10%~35%`。
4. **破境丹衰减表扩展（`BreakthroughPills.java`）**：

| 破境丹 `code` | 名称 | 最低阶 | 1~6阶 | 7~9阶 | 10~12阶 | 13~15阶 | 16~20阶 | 21~23阶 | 开场天劫护盾 |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| `elixir_breakthrough` | 破境丹 | 1 | +20% | +10% | 0% | 0% | 0% | 0% | - |
| `elixir_yuanying` | 凝婴灵丹 | 7 | +22% | +22% | +10% | 0% | 0% | 0% | - |
| `elixir_huashen` | 化神天丹 | 10 | +20% | +20% | +20% | +10% | 0% | 0% | - |
| `elixir_dujie` | 九转渡劫金丹 | 12 | +25% | +25% | +25% | +25% | +10% | 0% | 20% |
| `elixir_breakthrough_supreme` | 无量登仙丹 | 14 | +30% | +30% | +30% | +30% | +18% | +8% | 25% |
| **`elixir_dujie_ascend`** ★ | **太乙渡仙丹** | **15** | +24% | +24% | +24% | +24% | **+24%** | +12% | **25%** |
| **`elixir_feisheng_supreme`** ★ | **鸿蒙飞升丹** | **20** | +28% | +28% | +28% | +28% | +28% | **+28%** | **30%** |

> 说明：实际加成仍受各境界 `pillBonusCap` 封顶；高阶新丹的开场护盾仍沿用 `TribulationService.java` 单颗比例机制（不随数量叠加）。

### 2.2 天劫关卡表（5 关 → 8 关，全面强化）

| 突破节点 | 天劫名称 | 波数（旧→新） | 首波伤害（旧→新） | 递增率（旧→新） | 末波基础伤害 | `pillBonusCap` | 致命惩罚 |
|---|---|---:|---:|---:|---:|---:|---|
| 4→5 炼气大圆满 | 四道青雷劫 | 3 → **4** | 85 → **105** | 15% → **18%** | 162 | 30% | 重伤保命（损15%修为，留20%HP） |
| 6→7 筑基中期 | 六道玄雷劫 | 6 → **6** | 145 → **175** | 15% → **18%** | 333 | 28% | 无替劫灵偶则永久删号 |
| 9→10 金丹后期 | 七道紫金心魔劫 | 6 → **7** | 360 → **430** | 16% → **19%** | 920 | 26% | 无替劫灵偶则永久删号 |
| 12→13 元婴后期 | 九道九霄天劫 | 9 → **9** | 780 → **920** | 16% → **19%** | 2,318 | 24% | 无替劫灵偶则永久删号 |
| 14→15 化神圆满 | 九道太虚紫霄劫 | 9 → **9** | 1,380 → **1,660** | 18% → **21%** | 4,449 | 22% | 无替劫灵偶则永久删号 |
| **17→18 渡劫后期** ★ | **九道红莲业火劫** | **9** | **3,400** | **20%** | 8,840 | 22% | 无替劫灵偶则永久删号 |
| **20→21 大乘后期** ★ | **十二道混沌灭世劫** | **12** | **7,800** | **22%** | 26,676 | 20% | 无替劫灵偶则永久删号 |
| **22→23 真仙圆满** ★ | **十二道紫微飞升劫** | **12** | **14,500** | **24%** | 52,780 | 18% | 无替劫灵偶则永久删号 |

> **可选配套防劝退机制**：可在 `TribulationService.java` 为 `TALISMAN` 避劫符上限保持 3 张的同时，于新单人副本与新秘境中提高 `引雷避劫符` 与 `替劫灵偶` 的稳定投放，鼓励玩家“先筹备避劫道具、再冲关渡劫”。

---

## 三、新增 3 处高阶组队秘境（4 → 7 处）

> 严格遵守 `GameDataRegistry.java` 对 `SECRET_REALM` 的既有校验：`minTeamSize = 2`、钥匙为 `TOKEN`、每个秘境对应 1 位 `boss`、`phases` 恰好 2 次转场（`0.70` / `0.35`）、`skills` 恰好 3 招且仅第 3 招 `telegraph: true`。

### 3.1 地区配置（写入 `regions.json`）

| `code` | 名称 | 解锁境界 | `background` | 钥匙 `keyItemCode` | 钥匙名称 | 精力消耗 |
|---|---|---:|---|---|---|---:|
| `secret_nether_abyss` | 九幽冥渊 | 15（渡劫初期） | `scenes/九幽冥渊.webp` | `token_key_nether_abyss` | 九幽冥令 | 1（入场实扣团队每人 5） |
| `secret_jade_palace` | 瑶池仙宫 | 18（大乘初期） | `scenes/瑶池仙宫.webp` | `token_key_jade_palace` | 瑶池仙符 | 1（入场实扣团队每人 5） |
| `secret_primordial_hall` | 鸿蒙星殿 | 21（真仙初期） | `scenes/鸿蒙星殿.webp` | `token_key_primordial_hall` | 鸿蒙星印 | 1（入场实扣团队每人 5） |

> `type` 均为 `"SECRET_REALM"`，`idleExpPerSec: 0`，`idleStonesPerSec: 0`，`teamUnlockRule: { minTeamSize: 2, unlockMode: "PER_RAID", keyItemCode }`。

### 3.2 秘境首领配置（写入 `bosses.json`）

| `code` | 首领名 / 称号 | `portrait` | 推荐阶 | 基础HP（2/3/4人） | `atk` | `def` | `spd` | 修为区间 | 灵石区间 | 复用蓄力特效 `vfxCode` |
|---|---|---|---:|---|---:|---:|---:|---:|---:|---|
| `boss_nether_emperor` | 九幽冥帝 · 黄泉镇狱主 | `actors/九幽冥帝.png` | 15 | 135,000（135k / 189k / 243k） | 1,620 | 640 | 124 | 55,000~75,000 | 7,500~10,500 | `vfx_boss_chaos_annihilation` |
| `boss_jade_empress` | 瑶池玄后残魂 · 碧落仙仪 | `actors/瑶池玄后残魂.png` | 18 | 310,000（310k / 434k / 558k） | 3,450 | 1,380 | 162 | 160,000~220,000 | 18,000~26,000 | `vfx_boss_purple_tribulation` |
| `boss_primordial_sovereign` | 鸿蒙太初道尊 · 万星执令 | `actors/鸿蒙太初道尊.png` | 21 | 720,000（720k / 1.01M / 1.30M） | 7,600 | 3,100 | 218 | 480,000~650,000 | 45,000~65,000 | `vfx_boss_ten_thousand_swords` |

**技能设计（统一沿用 `0.70` 攻 `+12%`、`0.35` 攻 `+25%` 阶段曲线）**：

| 首领 | 技1（`SINGLE` ×1.0） | 技2（减攻 12% / 1T，×1.15） | 技3（`ALL` 蓄力预警，×1.85） |
|---|---|---|---|
| 九幽冥帝 | 冥戟断魂 | 黄泉锁魄（`HIGHEST_ATK`） | 九幽鬼门开 |
| 瑶池玄后残魂 | 碧落莲华 | 寒玉玄丝（`TWO_RANDOM`） | 瑶池天瀑倾 |
| 鸿蒙太初道尊 | 星辰印落 | 太初禁律（`TWO_RANDOM`） | 鸿蒙万界灭 |

### 3.3 首领掉落表（均引用现有有效物品或本次新增 6 物品）

| 首领 | 掉落明细（`itemCode` × 数量，概率，是否全服播报） |
|---|---|
| **九幽冥帝** | `mat_chaos_crystal` ×2~4（100%）、`mat_immortal_jade` ×2~4（85%）、`mat_reforge_stone` ×1~2（45%）、`item_lightning_talisman` ×1~2（35%）、`elixir_dujie_ascend` ×1（14%，播报）、`item_substitute_doll` ×1（10%，播报）、`token_key_jade_palace` ×1（18%，播报）、`equip_dao_breaker_sword` ×1（8%，播报）、`equip_immortal_aegis` ×1（8%，播报）、`equip_creation_jade_disc` ×1（4%，播报） |
| **瑶池玄后残魂** | `mat_chaos_crystal` ×3~5（100%）、`mat_immortal_jade` ×3~5（100%）、`mat_phoenix_feather` ×2~4（80%）、`elixir_revive_supreme` ×1（30%）、`elixir_dujie_ascend` ×1（22%，播报）、`elixir_feisheng_supreme` ×1（8%，播报）、`token_key_primordial_hall` ×1（16%，播报）、`token_solo_trial_pass` ×1（35%）、`equip_phoenix_mirror` ×1（10%，播报）、`equip_dao_source_crown` ×1（10%，播报）、`equip_creation_jade_disc` ×1（6%，播报） |
| **鸿蒙太初道尊** | `mat_chaos_crystal` ×5~8（100%）、`mat_immortal_jade` ×4~6（100%）、`mat_reforge_stone` ×2~4（70%）、`elixir_feisheng_supreme` ×1（20%，播报）、`elixir_saint_all_stat` ×1（14%，播报）、`elixir_saint_incense` ×1（18%，播报）、`item_substitute_doll` ×1（16%，播报）、`equip_creation_jade_disc` ×1（10%，播报）、`equip_primordial_sword` ×1（12%，播报）、`equip_immortal_aegis` ×1（12%，播报） |

---

## 四、新增 3 座单人副本（全新 `SOLO_DUNGEON` 玩法）

### 4.1 架构设计原则（为什么独立成体系）
- 既有 `SECRET_REALM` 强制要求 `minTeamSize >= 2` 且强绑定 `secret_teams` 与 `SecretRaidEngine`，直接塞入单人副本会破坏校验与组队体验。
- 因此设计独立的 **`solo_dungeons.json`** 静态配置（加入 `GameDataRegistry.COLLECTIONS`）与 **`SoloDungeonService` + `SoloDungeonController`**，战斗结算复用无副作用的 **`BattleSnapshotSimulator.againstMonster()`**（最多 `25` 回合）：
  - **不扣除真实气血/灵力，不触发永久删号**（适合玩家日常刷材与验配装！）；
  - 每座副本默认 **每日免费挑战 `2` 次**（按 `Asia/Shanghai` 自然日重置），可通过消耗 **`token_solo_trial_pass`（孤星试炼令）** 额外增加 `1` 次（每日每本最多加次 `3` 次）；
  - 通关后记录 `first_cleared = true`（发放首通礼匣），并支持 **每日已通关副本一键扫荡**（扣除精力 `5` 与对应次数，直接结算正常掉落）；
  - 每次挑战消耗精力 **`5` 点**，防连点冷却 **`3` 秒**。

### 4.2 三座单人副本配置总表（新建 `server/src/main/resources/game-data/solo_dungeons.json`）

| `code` | 副本名 | 解锁阶 | 背景图 | 守关首领 / 立绘 | 波次结构 | 首领属性（HP / ATK / DEF / SPD） | 常规修为 / 灵石 |
|---|---|---:|---|---|---|---|---|
| `solo_sword_trial` | 古剑试炼台 | 5（筑基初期） | `scenes/古剑试炼台.webp` | 试剑傀儡统领<br>`actors/试剑傀儡统领.png` | 2 波：第 1 波精锐剑傀（属性×0.45），第 2 波首领 | 1,650 / 88 / 48 / 32 | 1,200~1,800 / 160~260 |
| `solo_alchemy_heart` | 丹火心魔塔 | 10（元婴初期） | `scenes/丹火心魔塔.webp` | 焚心丹魔<br>`actors/焚心丹魔.png` | 2 波：第 1 波心魔幻象（属性×0.50），第 2 波首领 | 14,500 / 345 / 190 / 68 | 8,500~12,000 / 950~1,450 |
| `solo_lone_star_prison` | 太虚孤星狱 | 16（渡劫中期） | `scenes/太虚孤星狱.webp` | 孤星狱主<br>`actors/孤星狱主.png` | 3 波：前 2 波镇狱星傀（×0.45 / ×0.65），第 3 波首领 | 92,000 / 1,480 / 840 / 132 | 65,000~92,000 / 6,500~9,500 |

### 4.3 单人副本常规掉落与首通礼匣

| 副本 | 常规通关掉落 | 历史首通礼匣（飞书邮件发放） |
|---|---|---|
| **古剑试炼台** | `elixir_hp_small` ×2（100%）、`elixir_mp_small` ×2（100%）、`mat_monster_core` ×2~4（100%）、`mat_jade_marrow` ×1~2（75%）、`mat_thunder_wood` ×1（40%）、`elixir_breakthrough` ×1（18%）、`token_secret_key` ×1（15%） | 灵石 `500`、`elixir_breakthrough` ×2、`mat_reforge_stone` ×2、`token_solo_trial_pass` ×1 |
| **丹火心魔塔** | `elixir_hp_medium` ×2（100%）、`elixir_mp_medium` ×2（100%）、`mat_frost_lotus` ×1~3（90%）、`mat_star_sand` ×1~2（70%）、`mat_phoenix_feather` ×1（35%）、`item_lightning_talisman` ×1（25%）、`elixir_perm_yuanying` ×1（10%）、`token_key_dragon_ruin` ×1（12%） | 灵石 `2,000`、`elixir_yuanying` ×2、`item_lightning_talisman` ×2、`mat_reforge_stone` ×3、`token_solo_trial_pass` ×1 |
| **太虚孤星狱** | `elixir_dual_supreme` ×1（60%）、`mat_immortal_jade` ×1~3（95%）、`mat_chaos_crystal` ×1~2（80%）、`mat_reforge_stone` ×1~2（55%）、`token_key_nether_abyss` ×1（28%）、`token_key_jade_palace` ×1（10%，播报）、`elixir_dujie_ascend` ×1（14%，播报）、`item_substitute_doll` ×1（6%，播报） | 灵石 `12,000`、`elixir_dujie_ascend` ×2、`token_key_nether_abyss` ×2、`mat_chaos_crystal` ×3、`token_solo_trial_pass` ×2 |

---

## 五、1-2 试炼场所回血/回灵丹爆率微调

### 5.1 核查现状
“1-2 试炼场所”对应前两个野外试炼地图：**青石荒野（`wild_bluestone`，1 阶）** 与 **幽雾竹林（`mist_bamboo`，3 阶）**，当前怪物掉落现状如下：
- `monster_demon_wolf`（赤眼妖狼）：`elixir_hp_small` 仅 **`8%`**，`elixir_mp_small` 为 **`0%`（缺失）**；
- `monster_stone_golem`（青苔石傀）：`elixir_hp_small` 与 `elixir_mp_small` 均为 **`0%`（缺失）**；
- `monster_spirit_deer`（幽林灵鹿）：`elixir_hp_small` 与 `elixir_mp_small` 均为 **`0%`（缺失）**。

### 5.2 精确调整方案（写入 `server/src/main/resources/game-data/monsters.json`）

| 妖兽 `code` | 妖兽名 | 出没地区 | 回血丹 `elixir_hp_small`（旧→新） | 回灵丹 `elixir_mp_small`（旧→新） | 数量区间 |
|---|---|---|---:|---:|---:|
| `monster_demon_wolf` | 赤眼妖狼 | 青石荒野 / 幽雾竹林 | `0.08` (8%) → **`0.12` (12%)** | `0` (无) → **`0.08` (8%)** | `[1, 1]` |
| `monster_stone_golem` | 青苔石傀 | 青石荒野 / 幽雾竹林 / 赤炎古道 | `0` (无) → **`0.10` (10%)** | `0` (无) → **`0.08` (8%)** | `[1, 1]` |
| `monster_spirit_deer` | 幽林灵鹿 | 幽雾竹林 / 赤炎古道 / 太虚剑冢 | `0` (无) → **`0.12` (12%)** | `0` (无) → **`0.10` (10%)** | `[1, 1]` |

> **克制说明**：仅“略微提高”，单次战斗期望每只怪提供 `0.10~0.12` 颗回血丹与 `0.08~0.10` 颗回灵丹，缓解前期开荒断药痛点，同时不挤压炼丹炉的基础回春丹/回灵丹存在价值。无需改动 `events.json` 权重池。

---

## 六、新增 6 件物品（钥匙 · 破境丹 · 试炼令）

> 写入 `server/src/main/resources/game-data/items.json`（总数 `121 → 127`）：

| `code` | 名称 | `category` | `rarity` | `requiredRealmOrder` | `icon` | `useEffect` / 用途说明 |
|---|---|---|---|---:|---|---|
| `token_key_nether_abyss` | 九幽冥令 | `TOKEN` | `EPIC` | 15 | `九幽冥令.png` | 开启组队秘境【九幽冥渊】所需信物（每次消耗 1 枚）。 |
| `token_key_jade_palace` | 瑶池仙符 | `TOKEN` | `LEGENDARY` | 18 | `瑶池仙符.png` | 开启组队秘境【瑶池仙宫】所需信物（每次消耗 1 枚）。 |
| `token_key_primordial_hall` | 鸿蒙星印 | `TOKEN` | `LEGENDARY` | 21 | `鸿蒙星印.png` | 开启组队秘境【鸿蒙星殿】所需信物（每次消耗 1 枚）。 |
| `elixir_dujie_ascend` | 太乙渡仙丹 | `ELIXIR` | `LEGENDARY` | 15 | `太乙渡仙丹.png` | `{"type":"BREAKTHROUGH_RATE_BONUS","value":0.24,"shieldMaxHpRatio":0.25}`（`breakthroughTier: 6`，`usableInBattle: false`） |
| `elixir_feisheng_supreme` | 鸿蒙飞升丹 | `ELIXIR` | `LEGENDARY` | 20 | `鸿蒙飞升丹.png` | `{"type":"BREAKTHROUGH_RATE_BONUS","value":0.28,"shieldMaxHpRatio":0.30}`（`breakthroughTier: 7`，`usableInBattle: false`） |
| `token_solo_trial_pass` | 孤星试炼令 | `TOKEN` | `RARE` | 5 | `孤星试炼令.png` | 单人副本额外挑战令牌，每枚增加指定副本当日挑战上限 1 次（每本每日最多额外 3 次）。 |

> 同步说明：若遵循 `web/public/assets/icons/` 现有规则，也可在 `sect_shop.json` 为 Lv.5 灵脉增加 `九幽冥令` / `孤星试炼令` 周限购兑换（可选增强）。

---

## 七、已交付素材清单与 CDN 直链（共 18 份）

### 7.1 本地成品清单（`.local/cdn-asscet/`）

> 全部素材源自本次 Google Flow（`Nano Banana 3`、`2720×1530` 2K Original），已完成像素切图、背景泛洪去底、镂空修复与暗底/棋盘格人工质检，直接位于 **`.local/cdn-asscet/`**（无冗余原图）。

| 分类 | 文件路径（相对 `.local/cdn-asscet/`） | 规格 | 字节数 | SHA-256 前12位 | 绑定业务对象 |
|---|---|---|---:|---|---|
| 场景 | `scenes/九幽冥渊.webp` | `1280×720` 无损 WebP | 1,026,990 | `9df84e925e53` | `secret_nether_abyss` |
| 场景 | `scenes/瑶池仙宫.webp` | `1280×720` 无损 WebP | 1,212,466 | `7a575b97a297` | `secret_jade_palace` |
| 场景 | `scenes/鸿蒙星殿.webp` | `1280×720` 无损 WebP | 1,224,684 | `46dbc764daca` | `secret_primordial_hall` |
| 场景 | `scenes/古剑试炼台.webp` | `1280×720` 无损 WebP | 1,179,106 | `107a39180723` | `solo_sword_trial` |
| 场景 | `scenes/丹火心魔塔.webp` | `1280×720` 无损 WebP | 1,190,632 | `ceb08b3ef303` | `solo_alchemy_heart` |
| 场景 | `scenes/太虚孤星狱.webp` | `1280×720` 无损 WebP | 1,042,522 | `55687cd666cf` | `solo_lone_star_prison` |
| 立绘 | `actors/九幽冥帝.png` | `256×256` RGBA PNG | 66,314 | `12e088c6ce14` | `boss_nether_emperor` |
| 立绘 | `actors/瑶池玄后残魂.png` | `256×256` RGBA PNG | 65,045 | `83ce07c46b44` | `boss_jade_empress` |
| 立绘 | `actors/鸿蒙太初道尊.png` | `256×256` RGBA PNG | 65,128 | `11af45ce9d74` | `boss_primordial_sovereign` |
| 立绘 | `actors/试剑傀儡统领.png` | `256×256` RGBA PNG | 70,907 | `c96c81eaf1fd` | `solo_sword_trial` 首领 |
| 立绘 | `actors/焚心丹魔.png` | `256×256` RGBA PNG | 59,313 | `9691add54561` | `solo_alchemy_heart` 首领 |
| 立绘 | `actors/孤星狱主.png` | `256×256` RGBA PNG | 56,881 | `8273aaa8986d` | `solo_lone_star_prison` 首领 |
| 图标 | `icons/九幽冥令.png` | `128×128` RGBA PNG | 10,071 | `e20f49426614` | `token_key_nether_abyss` |
| 图标 | `icons/瑶池仙符.png` | `128×128` RGBA PNG | 17,115 | `0b70e44c1e95` | `token_key_jade_palace` |
| 图标 | `icons/鸿蒙星印.png` | `128×128` RGBA PNG | 18,525 | `d8e956ea47b0` | `token_key_primordial_hall` |
| 图标 | `icons/太乙渡仙丹.png` | `128×128` RGBA PNG | 16,337 | `ba56466e4e8d` | `elixir_dujie_ascend` |
| 图标 | `icons/鸿蒙飞升丹.png` | `128×128` RGBA PNG | 11,327 | `27be779d4e96` | `elixir_feisheng_supreme` |
| 图标 | `icons/孤星试炼令.png` | `128×128` RGBA PNG | 22,352 | `5674343ea9b7` | `token_solo_trial_pass` |

### 7.2 已上传 123 云盘 CDN 映射表（可直接合入 `web/src/utils/cdnAssets.ts`）

> 严格保留原始 URL（**禁止对完整 URL 再做 `encodeURIComponent`**，以免破坏末尾 `==.png` / `==.webp`）。

| Key（相对路径） | CDN 直链 |
|---|---|
| `actors/瑶池玄后残魂.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2h6dhxkz0yv7DIQwAqF0DGxPDIUvAF==.png` |
| `actors/试剑傀儡统领.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqlut7iie0jphDIQwAqF0DGxPDIUvAF==.png` |
| `actors/九幽冥帝.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8ipzwa5cmgxpDIQwAqF0DGxPDIUvAF==.png` |
| `actors/鸿蒙太初道尊.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxu3nq1nt0pdlDIQwAqF0DGxPDIUvAF==.png` |
| `actors/孤星狱主.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzrqf1vkw003nDIQwAqF0DGxPDIUvAF==.png` |
| `actors/焚心丹魔.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5uspo13bld0wzvDIQwAqF0DGxPDIUvAF==.png` |
| `icons/瑶池仙符.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqlusnsid0hq6DIQwAqF0DGxPDIUvAF==.png` |
| `icons/太乙渡仙丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s851nh9l1f8woDIQwAqF0DGxPDIUvAF==.png` |
| `icons/九幽冥令.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2h6cwwkyzehgDIQwAqF0DGxPDIUvAF==.png` |
| `icons/鸿蒙星印.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf9ob0w5f1wq1DIQwAqF0DGxPDIUvAF==.png` |
| `icons/鸿蒙飞升丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxu3n7lns0a63DIQwAqF0DGxPDIUvAF==.png` |
| `icons/孤星试炼令.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8ipzdb5clro9DIQwAqF0DGxPDIUvAF==.png` |
| `scenes/瑶池仙宫.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzrqejekvzc6zDIQwAqF0DGxPDIUvAF==.webp` |
| `scenes/太虚孤星狱.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s851mpdl1e0lxDIQwAqF0DGxPDIUvAF==.webp` |
| `scenes/九幽冥渊.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6kdswn59lcmcDIQwAqF0DGxPDIUvAF==.webp` |
| `scenes/鸿蒙星殿.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf9oaim5f0a23DIQwAqF0DGxPDIUvAF==.webp` |
| `scenes/古剑试炼台.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5uspo073lc0cryDIQwAqF0DGxPDIUvAF==.webp` |
| `scenes/丹火心魔塔.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2h6cbqkyylgvDIQwAqF0DGxPDIUvAF==.webp` |

```ts
// 追加至 web/src/utils/cdnAssets.ts 的 CDN_ASSETS
'actors/瑶池玄后残魂.png': 'https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2h6dhxkz0yv7DIQwAqF0DGxPDIUvAF==.png',
'actors/试剑傀儡统领.png': 'https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqlut7iie0jphDIQwAqF0DGxPDIUvAF==.png',
'actors/九幽冥帝.png': 'https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8ipzwa5cmgxpDIQwAqF0DGxPDIUvAF==.png',
'actors/鸿蒙太初道尊.png': 'https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxu3nq1nt0pdlDIQwAqF0DGxPDIUvAF==.png',
'actors/孤星狱主.png': 'https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzrqf1vkw003nDIQwAqF0DGxPDIUvAF==.png',
'actors/焚心丹魔.png': 'https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5uspo13bld0wzvDIQwAqF0DGxPDIUvAF==.png',
'icons/瑶池仙符.png': 'https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqlusnsid0hq6DIQwAqF0DGxPDIUvAF==.png',
'icons/太乙渡仙丹.png': 'https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s851nh9l1f8woDIQwAqF0DGxPDIUvAF==.png',
'icons/九幽冥令.png': 'https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2h6cwwkyzehgDIQwAqF0DGxPDIUvAF==.png',
'icons/鸿蒙星印.png': 'https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf9ob0w5f1wq1DIQwAqF0DGxPDIUvAF==.png',
'icons/鸿蒙飞升丹.png': 'https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxu3n7lns0a63DIQwAqF0DGxPDIUvAF==.png',
'icons/孤星试炼令.png': 'https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8ipzdb5clro9DIQwAqF0DGxPDIUvAF==.png',
'scenes/瑶池仙宫.webp': 'https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzrqejekvzc6zDIQwAqF0DGxPDIUvAF==.webp',
'scenes/太虚孤星狱.webp': 'https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s851mpdl1e0lxDIQwAqF0DGxPDIUvAF==.webp',
'scenes/九幽冥渊.webp': 'https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6kdswn59lcmcDIQwAqF0DGxPDIUvAF==.webp',
'scenes/鸿蒙星殿.webp': 'https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf9oaim5f0a23DIQwAqF0DGxPDIUvAF==.webp',
'scenes/古剑试炼台.webp': 'https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5uspo073lc0cryDIQwAqF0DGxPDIUvAF==.webp',
'scenes/丹火心魔塔.webp': 'https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2h6cbqkyylgvDIQwAqF0DGxPDIUvAF==.webp',
```

> **CDN 回退源提示**：仓库中另有历史目录 `.local/cdn-assets/`（含原有 287 份中文命名素材）；实施阶段请将 `.local/cdn-asscet/` 下的 3 个子目录同步至 `web/public/assets/`（以及按需合并至 `.local/cdn-assets/`），确保 CDN 不可用时可无缝回退本地。

---

## 八、数据库迁移草案与前后端改动清单

### 8.1 Flyway 迁移草案：`V15__v100_solo_dungeons.sql`

```sql
-- v1.0.0 solo dungeon progress and battle logs.
-- players.realm_order already has no upper-bound CHECK constraint.

CREATE TABLE solo_dungeon_progress (
    player_id       BIGINT      NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    dungeon_code    VARCHAR(48) NOT NULL,
    first_cleared   BOOLEAN     NOT NULL DEFAULT FALSE,
    best_rounds     INT,
    total_clears    INT         NOT NULL DEFAULT 0 CHECK (total_clears >= 0),
    daily_attempts  INT         NOT NULL DEFAULT 0 CHECK (daily_attempts >= 0),
    daily_extra     INT         NOT NULL DEFAULT 0 CHECK (daily_extra >= 0),
    attempt_date    DATE        NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (player_id, dungeon_code)
);

CREATE TABLE solo_dungeon_logs (
    id              BIGSERIAL   PRIMARY KEY,
    player_id       BIGINT      NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    dungeon_code    VARCHAR(48) NOT NULL,
    victory         BOOLEAN     NOT NULL,
    sweep           BOOLEAN     NOT NULL DEFAULT FALSE,
    waves_cleared   INT         NOT NULL CHECK (waves_cleared >= 0),
    rounds          INT         NOT NULL CHECK (rounds >= 0),
    reward_json     JSONB       NOT NULL DEFAULT '{}'::jsonb CHECK (jsonb_typeof(reward_json) = 'object'),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_solo_dungeon_logs_player ON solo_dungeon_logs (player_id, created_at DESC);
```

### 8.2 后端改动清单

| 文件 | 改动要点 |
|---|---|
| `server/src/main/resources/db/migration/V15__v100_solo_dungeons.sql` | 新增 `solo_dungeon_progress` 与 `solo_dungeon_logs`。 |
| `server/src/main/resources/game-data/realms.json` | 按 §1.2 与 §2.2 调整 `1~15` 阶并追加 `16~24` 阶及 3 关新天劫。 |
| `server/src/main/resources/game-data/regions.json` | 追加 §3.1 的 3 处 `SECRET_REALM`。 |
| `server/src/main/resources/game-data/bosses.json` | 追加 §3.2 的 3 位秘境首领及 §3.3 掉落表。 |
| `server/src/main/resources/game-data/items.json` | 追加 §6 的 6 件物品（总数 `121 → 127`）。 |
| `server/src/main/resources/game-data/monsters.json` | 按 §5.2 微调 3 只 1-2 试炼场所妖兽回血/回灵丹掉落。 |
| `server/src/main/resources/game-data/solo_dungeons.json` | 新建 §4.2~4.3 的 3 座单人副本配置。 |
| `server/src/main/java/com/wangchen/player/BreakthroughPills.java` | `CODES` 增加 `elixir_dujie_ascend` / `elixir_feisheng_supreme`；扩展 `bonus()` 高阶衰减与 `rate()` 分档上限（`1.00 / 0.90 / 0.85`）。 |
| `server/src/main/java/com/wangchen/gamedata/GameDataRegistry.java` | `COLLECTIONS` 增加 `"solo_dungeons"` 并校验波次倍率、首领字段与掉落 `itemCode` 引用。 |
| `server/src/main/java/com/wangchen/dungeon/*`（新建） | `SoloDungeonService` + `SoloDungeonController`：`GET /api/solo-dungeons`、`POST /api/solo-dungeons/{code}/challenge`、`POST /api/solo-dungeons/{code}/sweep`、`POST /api/solo-dungeons/{code}/unlock-extra`、`GET /api/solo-dungeons/logs`。复用 `BattleSnapshotSimulator`、`ItemGrantService`、`MailService`、`StaminaSettings`。 |

### 8.3 前端改动清单

| 文件 | 改动要点 |
|---|---|
| `web/src/components/SoloDungeonPanel.vue`（新建） | 展示 3 座单人副本卡片（背景图、解锁境界、剩余次数、加次按钮、挑战/扫荡、首领预览与战报回放）。 |
| `web/src/views/GameShell.vue` / `web/src/router.ts` | 新增单人副本入口（与锁妖塔/秘境同级或置于「历练」分页内）。 |
| `web/src/components/SecretRealmPanel.vue` | 兼容 7 处秘境选择列表与新钥匙展示。 |
| `web/src/components/BreakthroughControl.vue` | 确认 `elixir_dujie_ascend`（`25%` 护盾）与 `elixir_feisheng_supreme`（`30%` 护盾）动态护盾文案及新成功率封顶展示（`85% / 90% / 100%`）。 |
| `web/src/utils/cdnAssets.ts` | 合入 §7.2 的 18 条 123 云盘 CDN 映射（并同步 18 份本地文件至 `web/public/assets/` 作为自动回退源）。 |
| `web/src/utils/assets.ts` | 确认 `assetUrl` 正确透传并回退全部 18 个新中文文件名。 |
| OpenAPI 契约 | 后端接口新增后运行 `npm --prefix web run api:update` 并通过 `npm --prefix web run api:check`。 |

---

## 九、测试与验收标准

1. **后端单元测试（`scripts/mvn.ps1 test`）**：
   - `GameDataRegistryTest`：校验 `24` 阶连续、`DUJIE_3/DACHENG_3/ZHENXIAN_2` 均含合法天劫、`FEISHENG_1` 无天劫、`7` 处秘境首领一一对应、`3` 座单人副本掉落引用有效；
   - `BreakthroughPillsTest`：验证 `1~3 / 4~14 / 15~23` 三档硬顶（`100% / 90% / 85%`）及 7 种破境丹衰减值；
   - 掉落校验：断言 `monster_demon_wolf`（`0.12 / 0.08`）、`monster_stone_golem`（`0.10 / 0.08`）、`monster_spirit_deer`（`0.12 / 0.10`）回血/回灵丹精确值；
   - `SoloDungeonService` 单元测试：验证每日免费 `2` 次重置、令牌加次上限 `3`、挑战失败不删号不扣血、首通邮件仅发一次、未首通不可扫荡。
2. **后端集成测试（连接本机 PostgreSQL `127.0.0.1:5432/wangchen_test`）**：
   - Flyway `V15` 迁移成功；
   - 端到端覆盖 `DUJIE_1→DUJIE_2`、`ZHENXIAN_2→JINXIAN_1`（12 波天劫）、新秘境组队开启与扣钥、单人副本完整挑战与扫荡流程。
3. **前端与资源校验**：
   - `npm --prefix web run api:check`
   - `npm --prefix web run test:combat`
   - `npm --prefix web run test:assets`（同步 18 份新素材后）
   - `npm --prefix web run build`
4. **实测与部署**：
   - 实施阶段完成后按 [AGENTS.md](../AGENTS.md) 在远程测试服务器完成 Docker Compose 容器化部署、健康检查与全链路实测（桌面端 + `375px` 窄屏无横向溢出，18 份 CDN 素材零 404）。
