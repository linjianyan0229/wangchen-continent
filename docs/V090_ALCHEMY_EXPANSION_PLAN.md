# 《望尘大陆》v0.9.0 丹道扩展策划与工程实现说明（更多丹药 · 丹方 · 丹师段位）

> **文档定位与职责分工**
> - **基线版本**：`v0.8.0`（含本地受限管理后台与 Flyway `V13__restricted_admin.sql`）。
> - **Antigravity 已完成 / 负责**：
>   1. 将「本机 PostgreSQL 18 默认端口 `5432`」测试约定写入 [AGENTS.md](../AGENTS.md) §0.2（凭据仅存于 `.gitignore` 已忽略的 `.local/local-db.env`，不在仓库文档中写明文密码）；
>   2. 编写本文档完整数值、60 道新考题、SQL 迁移、前后端改动清单与验收标准；
>   3. 通过 **Google Flow**（`x1` 图片模式）生成并切图落地本次新增的 **14 枚像素图标素材**（具体落地路径与状态见第六节）。
> - **GPT 负责（全栈编码实现）**：按本文档完成 `V14` 数据库迁移、`game-data` JSON 扩展、Spring Boot 后端、Vue 3 前端、OpenAPI 契约更新及全部测试验收；**请勿修改本文档已指定的素材文件名与 `item.icon` / 徽章路径**。

---

## 一、本机测试数据库约定（执行前必读）

- 详见 [AGENTS.md](../AGENTS.md) §0.2。
- 本机已安装 **PostgreSQL 18**，监听 **`127.0.0.1:5432`**，连接信息保存在未跟踪文件 **`.local/local-db.env`**（严禁将密码写入代码、Git、测试报告或终端日志）。
- 运行本机开发或 `mvn verify -Pintegration` 前，先静默读取 `.local/local-db.env` 注入 `SPRING_DATASOURCE_*` / `TEST_DATABASE_URL`（使用独立的 `wangchen` 与 `wangchen_test` 库；若本机尚未创建，先在 `127.0.0.1:5432` 创建这两个库，严禁操作 `postgres` 系统库）。
- 可选顺手改进：不要破坏 `scripts/start-local.ps1` 原有逻辑；如需便利脚本，可为其增加 `-UseSystemPostgres` 开关读取 `.local/local-db.env`。

---

## 二、丹师段位扩展（3 阶 → 5 阶 + 初识）

在既有 `NONE` / `JUNIOR_ALCHEMIST` / `INTERMEDIATE_ALCHEMIST` / `SENIOR_ALCHEMIST` 基础上，新增 **`MASTER_ALCHEMIST`（丹道宗师）** 与 **`GRANDMASTER_ALCHEMIST`（丹圣）** 两阶认证，形成贯穿炼气期到化神圆满的五阶丹道体系：

| 枚举代码 | 展示称号 | 报考最低境界（`realmOrder`） | 成丹率加成 | 暴击双丹加成 | 开炉灵石减免 | 徽章图标（`web/public/assets/icons/`） |
| :--- | :--- | :-: | :-: | :-: | :-: | :--- |
| `NONE` | 丹道初识 | 0 | +0% | +0% | 0% | `icon_alchemy_pillbox.png` |
| `JUNIOR_ALCHEMIST` | 初级炼丹师 | 1（炼气初期） | +0% | +0% | 0% | `icon_badge_alchemist_jr.png` |
| `INTERMEDIATE_ALCHEMIST` | 中级炼丹师 | 5（筑基初期） | +5% | +4% | 15% | `icon_badge_alchemist_mid.png` |
| `SENIOR_ALCHEMIST` | 高级炼丹师 | 10（元婴初期） | +10% | +8% | 25% | `icon_badge_alchemist_sr.png` |
| **`MASTER_ALCHEMIST`** | **丹道宗师** | **12（元婴后期）** | **+14%** | **+12%** | **32%** | **`icon_badge_alchemist_master.png`** |
| **`GRANDMASTER_ALCHEMIST`** | **丹圣** | **14（化神圆满）** | **+18%** | **+16%** | **40%** | **`icon_badge_alchemist_saint.png`** |

### 考核规则（沿用既有机制，零破坏）
- 仍为**逐级报考**（不可跳级），限时 **10 分钟**，基础与方程式各抽 **5 题**（共 10 题，每题 10 分），须两类各对 `≥ 3` 题且总分 `≥ 80` 分通过；失败冷却 **5 分钟**。
- `AlchemyRank.next()`：仅当 `this == GRANDMASTER_ALCHEMIST` 时返回 `null`；`exam()` 已达最高阶提示 `"已是丹圣"`。
- `AlchemyRank.chance(base, vein)` 仍封顶 `98%`；`fee(base)` 沿用 `Math.max(1, (int) Math.round(base * (100 - discount) / 100.0))`；`critical(base)` 仍封顶 `100%`。
- **公式验算示例**：
  - `recipe_dual_supreme`（基础 480 灵石 / 68% / 10%）× `MASTER_ALCHEMIST` + 灵脉 5 级 → 费用 `326`，成丹 `92%`，暴击 `22%`。
  - `recipe_breakthrough_supreme`（基础 1800 灵石 / 52% / 6%）× `GRANDMASTER_ALCHEMIST` + 灵脉 5 级 → 费用 `1080`，成丹 `80%`，暴击 `22%`。
  - `recipe_saint_all_stat`（基础 1400 灵石 / 56% / 6%）× `GRANDMASTER_ALCHEMIST` + 灵脉 5 级 → 费用 `840`，成丹 `84%`，暴击 `22%`。
- 考核通过后的全服传音与宗门播报自动使用 `rank.title`（`丹道宗师` / `丹圣`）。

---

## 三、新增 12 种丹药与 12 张丹方（总计 30 → 42）

- **当前现状**：`items.json` 有 30 种 `ELIXIR`，`recipes.json` 有 30 张丹方（初级 15 / 中级 10 / 高级 5），无未配方丹药。
- **扩展后分布**：总计 **42 种丹药 / 42 张丹方**（仍在 `AlchemyCatalog` 的 `4..64` 校验上限内）：
  - `JUNIOR_ALCHEMIST`：`15 + 2 = 17`
  - `INTERMEDIATE_ALCHEMIST`：`10 + 2 = 12`
  - `SENIOR_ALCHEMIST`：`5 + 2 = 7`
  - `MASTER_ALCHEMIST`：`3`
  - `GRANDMASTER_ALCHEMIST`：`3`
- **材料可用性已核对**：全部 12 张新丹方**仅复用既有 13 种 `MATERIAL` 材料**，且每张丹方均为 **3 种不重复材料**，每种材料的最早获取境界（按 `events.json` / `monsters.json` / `bosses.json` 校验）均 `<= requiredRealmOrder`：
  - `r=1`: `mat_spirit_herb`, `mat_spirit_dew`, `mat_earth_ember`, `mat_monster_core`
  - `r=3`: `mat_thunder_wood`, `mat_jade_marrow`
  - `r=4`: `mat_frost_lotus`
  - `r=7`: `mat_star_sand`, `mat_reforge_stone`
  - `r=9`: `mat_dragon_marrow`, `mat_phoenix_feather`
  - `r=10`: `mat_immortal_jade`
  - `r=13`: `mat_chaos_crystal`（因此仅 `r=14` 的丹圣丹方使用 `混沌仙晶`！）

### 3.1 丹药明细表（写入 `server/src/main/resources/game-data/items.json`）

| # | `code` | 名称 | 品阶 | 图标（`icon`） | 境界 | 场景标记 | `useEffect` 配置 | 描述文案 |
| :-: | :--- | :--- | :-: | :--- | :-: | :--- | :--- | :--- |
| 1 | `elixir_dual_small` | 青露调息丹 | `UNCOMMON` | `icon_elixir_dual_small.png` | 3 | 战斗+秘境<br>限3 / CD1 | `{"type":"DUAL_RECOVERY","flatHp":90,"maxHpRatio":0.16,"flatMp":55,"maxMpRatio":0.16}` | 同时恢复 90 点气血与最大气血 16%、55 点灵力与最大灵力 16%，每场最多三颗。 |
| 2 | `elixir_battle_atk_mid` | 赤焰焚锋丹 | `UNCOMMON` | `icon_elixir_battle_atk_mid.png` | 4 | 仅战斗<br>限2 / CD2 | `{"type":"ATTACK_BUFF","value":0.22,"durationRounds":3}` | 攻击提升 22%，持续 3 回合。 |
| 3 | `elixir_dual_medium` | 玉髓双生丹 | `RARE` | `icon_elixir_dual_medium.png` | 6 | 战斗+秘境<br>限3 / CD1 | `{"type":"DUAL_RECOVERY","flatHp":260,"maxHpRatio":0.24,"flatMp":170,"maxMpRatio":0.24}` | 同时恢复 260 点气血与最大气血 24%、170 点灵力与最大灵力 24%，每场最多三颗。 |
| 4 | `elixir_battle_def_mid` | 寒玉玄甲丹 | `RARE` | `icon_elixir_battle_def_mid.png` | 7 | 仅战斗<br>限2 / CD2 | `{"type":"DEFENSE_BUFF","damageReduction":0.35,"durationRounds":3}` | 减伤 35%，持续 3 回合。 |
| 5 | `elixir_battle_spd_high` | 星遁流光丹 | `EPIC` | `icon_elixir_battle_spd_high.png` | 10 | 仅战斗<br>限2 / CD2 | `{"type":"SPD_BUFF","spdBonusRatio":0.45,"durationRounds":3}` | 身法提升 45%，持续 3 回合。 |
| 6 | `elixir_perm_huashen` | 化神凝元丹 | `EPIC` | `icon_elixir_perm_huashen.png` | 11 | 储物袋直服 | `{"type":"PERMANENT_STAT","stats":{"maxHp":45,"maxMp":40,"atk":8,"def":7,"spd":2},"maxUseCount":6}` | 永久提升气血 45、灵力 40、攻击 8、防御 7、身法 2，终生限服 6 颗。 |
| 7 | `elixir_dual_supreme` | 九天清源丹 | `LEGENDARY` | `icon_elixir_dual_supreme.png` | 12 | 战斗+秘境<br>限3 / CD1 | `{"type":"DUAL_RECOVERY","flatHp":1100,"maxHpRatio":0.36,"flatMp":720,"maxMpRatio":0.36}` | 同时恢复 1100 点气血与最大气血 36%、720 点灵力与最大灵力 36%，每场最多三颗。 |
| 8 | `elixir_revive_supreme` | 造化回生丹 | `LEGENDARY` | `icon_elixir_revive_supreme.png` | 12 | 仅秘境<br>限1 / CD0 | `{"type":"RAID_REVIVE","reviveRatio":0.7,"maxHpRatio":0.65}` | 仅限秘境，每场一次。救起重伤队友并恢复 70% 气血，无人倒地时治疗指定队友 65%。 |
| 9 | `elixir_thunder_ward_master` | 太乙避劫仙丹 | `LEGENDARY` | `icon_elixir_thunder_ward_master.png` | 12 | 渡劫前<br>`usableInTribulation:true` | `{"type":"THUNDER_WARD","value":0.45}` | 渡劫时全程承受雷伤降低 45%。 |
| 10 | `elixir_breakthrough_supreme` | 无量登仙丹 | `LEGENDARY` | `icon_elixir_breakthrough_supreme.png` | 14 | 破境专用<br>`breakthroughTier:5`<br>`breakthroughBonus:0.3` | `{"type":"BREAKTHROUGH_RATE_BONUS","value":0.3,"shieldMaxHpRatio":0.25}` | 全境界破境提高 30%，渡劫开场获得最大气血 25% 的护盾。 |
| 11 | `elixir_saint_incense` | 太初悟道香 | `LEGENDARY` | `icon_elixir_saint_incense.png` | 14 | 储物袋直服 | `{"type":"EXP_BUFF","ratio":0.8,"durationHours":3,"maxHours":18}` | 燃香静坐，接下来三小时离线修为收益提升 80%，最多累积十八小时。 |
| 12 | `elixir_saint_all_stat` | 鸿蒙混元丹 | `LEGENDARY` | `icon_elixir_saint_all_stat.png` | 14 | 储物袋直服 | `{"type":"PERMANENT_STAT","stats":{"maxHp":120,"maxMp":90,"atk":18,"def":15,"spd":6},"maxUseCount":3}` | 永久提升气血 120、灵力 90、攻击 18、防御 15、身法 6，终生限服 3 颗。 |

> **说明**：所有条目的 `category` 均为 `"ELIXIR"`；非战斗/非秘境丹药显式设 `"usableInBattle": false`（与现有 `items.json` 一致）；战斗丹中 #2、#4、#5 因 `ATTACK_BUFF`/`DEFENSE_BUFF`/`SPD_BUFF` 目前不在秘境允许列表内，故设 `usableInRaid: false`（不扩大秘境规则面）。

### 3.2 丹方明细表（写入 `server/src/main/resources/game-data/recipes.json`）

| # | `code` | `name` / `outputItemCode` | 所需段位 | 境界 | 灵石 | 成功率 | 暴击率 | 三材配方（`itemCode × qty`） |
| :-: | :--- | :--- | :--- | :-: | :-: | :-: | :-: | :--- |
| 1 | `recipe_dual_small` | 青露调息丹 / `elixir_dual_small` | `JUNIOR_ALCHEMIST` | 3 | 28 | 86% | 14% | `mat_spirit_herb ×2`, `mat_spirit_dew ×2`, `mat_jade_marrow ×1` |
| 2 | `recipe_battle_atk_mid` | 赤焰焚锋丹 / `elixir_battle_atk_mid` | `JUNIOR_ALCHEMIST` | 4 | 42 | 84% | 14% | `mat_earth_ember ×3`, `mat_monster_core ×2`, `mat_thunder_wood ×1` |
| 3 | `recipe_dual_medium` | 玉髓双生丹 / `elixir_dual_medium` | `INTERMEDIATE_ALCHEMIST` | 6 | 95 | 80% | 12% | `mat_jade_marrow ×2`, `mat_frost_lotus ×2`, `mat_spirit_dew ×3` |
| 4 | `recipe_battle_def_mid` | 寒玉玄甲丹 / `elixir_battle_def_mid` | `INTERMEDIATE_ALCHEMIST` | 7 | 110 | 78% | 12% | `mat_frost_lotus ×2`, `mat_jade_marrow ×2`, `mat_star_sand ×1` |
| 5 | `recipe_battle_spd_high` | 星遁流光丹 / `elixir_battle_spd_high` | `SENIOR_ALCHEMIST` | 10 | 260 | 72% | 10% | `mat_star_sand ×3`, `mat_thunder_wood ×3`, `mat_phoenix_feather ×1` |
| 6 | `recipe_perm_huashen` | 化神凝元丹 / `elixir_perm_huashen` | `SENIOR_ALCHEMIST` | 11 | 420 | 66% | 8% | `mat_star_sand ×3`, `mat_dragon_marrow ×2`, `mat_immortal_jade ×1` |
| 7 | `recipe_dual_supreme` | 九天清源丹 / `elixir_dual_supreme` | `MASTER_ALCHEMIST` | 12 | 480 | 68% | 10% | `mat_immortal_jade ×2`, `mat_phoenix_feather ×2`, `mat_frost_lotus ×4` |
| 8 | `recipe_revive_supreme` | 造化回生丹 / `elixir_revive_supreme` | `MASTER_ALCHEMIST` | 12 | 560 | 64% | 8% | `mat_dragon_marrow ×2`, `mat_immortal_jade ×2`, `mat_spirit_dew ×6` |
| 9 | `recipe_thunder_ward_master` | 太乙避劫仙丹 / `elixir_thunder_ward_master` | `MASTER_ALCHEMIST` | 12 | 620 | 64% | 8% | `mat_thunder_wood ×4`, `mat_immortal_jade ×2`, `mat_dragon_marrow ×2` |
| 10 | `recipe_breakthrough_supreme` | 无量登仙丹 / `elixir_breakthrough_supreme` | `GRANDMASTER_ALCHEMIST` | 14 | 1800 | 52% | 6% | `mat_chaos_crystal ×2`, `mat_dragon_marrow ×4`, `mat_immortal_jade ×3` |
| 11 | `recipe_saint_incense` | 太初悟道香 / `elixir_saint_incense` | `GRANDMASTER_ALCHEMIST` | 14 | 780 | 60% | 8% | `mat_chaos_crystal ×1`, `mat_immortal_jade ×2`, `mat_phoenix_feather ×3` |
| 12 | `recipe_saint_all_stat` | 鸿蒙混元丹 / `elixir_saint_all_stat` | `GRANDMASTER_ALCHEMIST` | 14 | 1400 | 56% | 6% | `mat_chaos_crystal ×3`, `mat_dragon_marrow ×3`, `mat_star_sand ×6` |

---

## 四、新增 60 道进阶考核题库（写入 `alchemy_exam.json`）

- 新增 4 个顶级数组键，每组 **15 题**（满足 `AlchemyCatalog` 校验 `minimum = 15`，且与原有 110 题**无重复题干**）：
  - `masterGeneralChemistry`（15 题，物理化学/配位化学/缓冲与溶度积）
  - `masterChemicalEquations`（15 题，热化学/平衡/氧化还原半反应/配位与有机方程式）
  - `grandmasterGeneralChemistry`（15 题，热力学/动力学/量子结构/光谱与有机立体化学）
  - `grandmasterChemicalEquations`（15 题，复杂歧化/配平/电池总反应/机理计量）

> **格式校验要求**：`answerIndex` 为 0 起始下标，4 项 `options` 互不相同且非空，`explanation` 非空。

### 4.1 `masterGeneralChemistry`（15 题）

| # | 题干 | A / B / C / D | `answerIndex` | 解析 |
| :-: | :--- | :--- | :-: | :--- |
| 1 | 25 ℃ 时，将 0.1 mol/L 醋酸溶液加水稀释 10 倍，溶液的 pH 如何变化？ | 减小 1 / 增大 1 / 增大但小于 1 / 不变 | `2` | 弱酸稀释促进电离，氢离子浓度降低倍数小于 10 倍。 |
| 2 | 下列哪一对物质的水溶液混合可构成酸性缓冲溶液？ | HCl 与 NaCl / CH₃COOH 与 CH₃COONa / NaOH 与 Na₂CO₃ / NH₃·H₂O 与 NaOH | `1` | 弱酸与其共轭碱组成的体系具有抗酸碱缓冲能力。 |
| 3 | 难溶电解质 AgCl 在含大量 Cl⁻ 的溶液中溶解度降低，这属于什么效应？ | 盐效应 / 同离子效应 / 稀释效应 / 屏蔽效应 | `1` | 增大沉淀离子的浓度会使溶解平衡逆向移动。 |
| 4 | 对于 ΔH > 0 且 ΔS > 0 的化学反应，在什么条件下更容易自发进行？ | 低温 / 高温 / 任何温度 / 绝不自发 | `1` | 由 ΔG = ΔH − TΔS 可知，高温时 TΔS 超过 ΔH 使 ΔG < 0。 |
| 5 | 若某反应为一级反应，其半衰期与反应物初始浓度的关系是？ | 与初始浓度无关 / 与初始浓度成正比 / 与初始浓度成反比 / 与浓度平方成正比 | `0` | 一级反应半衰期 t₁/₂ = ln2 / k，仅与速率常数有关。 |
| 6 | 配合物 [Cu(NH₃)₄]SO₄ 中，中心离子铜的配位数是多少？ | 2 / 3 / 4 / 6 | `2` | 四个氨分子作为单齿配体直接配位到 Cu²⁺ 上。 |
| 7 | 配离子 [Fe(CN)₆]³⁻ 中，中心铁离子的氧化数为？ | +2 / +3 / +6 / −3 | `1` | 六个氰根共 −6，整体为 −3，故铁为 +3 价。 |
| 8 | 已知 25 ℃ 下 AgCl 的 Ksp = 1.8×10⁻¹⁰，其在纯水中的摩尔溶解度约与下列哪项最接近？ | 1.8×10⁻¹⁰ mol/L / 9.0×10⁻¹¹ mol/L / 1.3×10⁻⁵ mol/L / 1.3×10⁻³ mol/L | `2` | AgCl 为 AB 型沉淀，s = √Ksp ≈ 1.34×10⁻⁵ mol/L。 |
| 9 | 在恒温恒容下，反应 2NO₂(g) ⇌ N₂O₄(g) 达到平衡后通入少量惰性氦气，平衡如何移动？ | 正向移动 / 逆向移动 / 不移动 / 先正向后逆向 | `2` | 恒容通入惰性气体不改变各反应物和产物的分压或浓度。 |
| 10 | 阿伦尼乌斯方程表明，升高温度使反应速率常数显著增大的主要原因是？ | 活化分子百分数增大 / 活化能大幅升高 / 反应焓变减小 / 分子质量变小 | `0` | 温度升高使超过活化能阈值的分子比例急剧增加。 |
| 11 | 同周期主族元素从左到右，其第一电离能总体呈什么趋势？ | 明显增大 / 明显减小 / 保持不变 / 周期性归零 | `0` | 核电荷增加且原子半径缩小，原子核对外层电子吸引力增强。 |
| 12 | 下列共价键中，键能最大的是哪一种？ | C−C / C=C / C≡C / C−I | `2` | 碳碳三键含一个 σ 键与两个 π 键，键级最高、键能最大。 |
| 13 | 已知弱酸 HA 的 pKa = 4.76，当溶液中 [A⁻] = [HA] 时，pH 等于多少？ | 2.38 / 4.76 / 7.00 / 9.24 | `1` | 由亨德森-哈塞尔巴赫方程 pH = pKa + lg([A⁻]/[HA]) 可得。 |
| 14 | 胶体区别于真溶液的经典光学现象是什么？ | 焰色反应 / 丁达尔效应 / 旋光性 / 荧光猝灭 | `1` | 胶体粒子尺寸与可见光波长相近，会产生明显散射光路。 |
| 15 | 苯分子中六个碳原子采用的杂化方式是？ | sp / sp² / sp³ / dsp² | `1` | 每个碳原子与三个原子成 σ 键，剩余 p 轨道参与大 π 键离域。 |

### 4.2 `masterChemicalEquations`（15 题）

| # | 题干 | A / B / C / D | `answerIndex` | 解析 |
| :-: | :--- | :--- | :-: | :--- |
| 1 | 碱性溶液中 2Al + 2OH⁻ + aH₂O → 2AlO₂⁻ + 3H₂↑，系数 a 为多少？ | 1 / 2 / 3 / 4 | `1` | 按氢原子守恒，右侧共 6 个氢，左侧已有 2 个，需 2 个水分子。 |
| 2 | 歧化反应 Cl₂ + 2OH⁻ → Cl⁻ + X + H₂O 中，产物 X 是什么？ | ClO₃⁻ / ClO⁻ / ClO₄⁻ / HCl | `1` | 冷稀碱液中氯气歧化为氯离子与次氯酸根。 |
| 3 | 铜与稀硝酸反应 3Cu + 8HNO₃ → 3Cu(NO₃)₂ + aNO↑ + 4H₂O，a 为？ | 1 / 2 / 3 / 4 | `1` | 3 个铜失 6 电子，需 2 个 +5 价氮降至 +2 价生成 NO。 |
| 4 | 铜与浓硝酸反应 Cu + 4HNO₃ → Cu(NO₃)₂ + aNO₂↑ + 2H₂O，a 为？ | 1 / 2 / 3 / 4 | `1` | 按氮原子守恒，硝酸铜占 2 个氮，其余 2 个生成 NO₂。 |
| 5 | 硫代硫酸钠与酸反应 S₂O₃²⁻ + 2H⁺ → S↓ + X↑ + H₂O，X 为？ | H₂S / SO₃ / SO₂ / O₂ | `2` | 硫代硫酸根在酸性条件下歧化为单质硫和二氧化硫。 |
| 6 | Al³⁺ + 3HCO₃⁻ → Al(OH)₃↓ + aCO₂↑（双水解），a 为多少？ | 1 / 2 / 3 / 6 | `2` | 按碳原子守恒，3 个碳酸氢根生成 3 个二氧化碳分子。 |
| 7 | 已知热化学反应总式 A → C（ΔH₃），若 A → B（ΔH₁）且 B → C（ΔH₂），依据盖斯定律 ΔH₃ 等于？ | ΔH₁ − ΔH₂ / ΔH₂ − ΔH₁ / ΔH₁ + ΔH₂ / ΔH₁ × ΔH₂ | `2` | 焓为状态函数，反应路径相加时焓变直接相加。 |
| 8 | 2NO(g) + O₂(g) ⇌ 2NO₂(g) 的平衡常数 K 表达式为？ | [NO₂]²/([NO]²[O₂]) / [NO]²[O₂]/[NO₂]² / [NO₂]/([NO][O₂]) / 2[NO₂]/([NO][O₂]) | `0` | 产物浓度幂除以反应物浓度幂，指数为化学计量数。 |
| 9 | 硫化氢与二氧化硫归中反应：2H₂S + SO₂ → aS↓ + 2H₂O，a 为？ | 1 / 2 / 3 / 4 | `2` | 左侧共有 3 个硫原子，全部生成单质硫。 |
| 10 | 过氧化钠与水反应 2Na₂O₂ + 2H₂O → 4NaOH + X↑，X 是什么？ | H₂ / O₂ / O₃ / CO₂ | `1` | 过氧根发生歧化，生成氢氧化钠和氧气。 |
| 11 | 铁与水蒸气高温反应 3Fe + 4H₂O(g) → Fe₃O₄ + aH₂↑，a 为？ | 2 / 3 / 4 / 8 | `2` | 左侧共有 8 个氢原子，生成 4 分子氢气。 |
| 12 | 酸性溶液中常见半反应：PbO₂ + 4H⁺ + ae⁻ → Pb²⁺ + 2H₂O，a 为？ | 1 / 2 / 3 / 4 | `1` | 铅由 +4 价降至 +2 价，得到 2 个电子。 |
| 13 | 银镜反应中，1 mol 乙醛（CH₃CHO）完全被银氨溶液氧化最多生成多少 mol Ag？ | 1 / 2 / 3 / 4 | `1` | 每个醛基氧化为羧基时失去 2 电子，可还原 2 mol Ag⁺。 |
| 14 | 苯与液溴在 FeBr₃ 催化下发生取代反应，除溴苯（C₆H₅Br）外还生成什么？ | H₂ / HBr / Br₂O / C₆H₆Br₆ | `1` | 苯环上一个氢原子被溴原子取代，结合另一溴原子形成 HBr。 |
| 15 | 已知 Ca(OH)₂ + 2NH₄Cl → CaCl₂ + aNH₃↑ + 2H₂O（加热），a 为？ | 1 / 2 / 3 / 4 | `1` | 按氮原子守恒，2 mol 氯化铵生成 2 mol 氨气。 |

### 4.3 `grandmasterGeneralChemistry`（15 题）

| # | 题干 | A / B / C / D | `answerIndex` | 解析 |
| :-: | :--- | :--- | :-: | :--- |
| 1 | 某温度下可逆反应的标准摩尔吉布斯自由能变 ΔᵣG° = −RT ln K，若 K = 1，则 ΔᵣG° 为？ | 0 / +RT / −RT / 无穷大 | `0` | 因为 ln(1) = 0，此时 ΔᵣG° 恰为零。 |
| 2 | 能斯特方程 E = E° − (0.0592/n) lg Q（25 ℃），当反应商 Q 增大 10 倍且 n = 2 时，电池电动势变化多少？ | 升高 0.0296 V / 降低 0.0296 V / 降低 0.0592 V / 不变 | `1` | lg Q 增加 1，代入得 ΔE = −0.0592/2 = −0.0296 V。 |
| 3 | 二级反应 2A → P 的速率方程为 v = k[A]²，若将 A 的浓度加倍，初速率变为原来的几倍？ | 2 倍 / 3 倍 / 4 倍 / 8 倍 | `2` | 速率与浓度平方成正比，2² = 4 倍。 |
| 4 | 泡利不相容原理指出，同一原子中不可能有两个电子完全相同的参数个数是？ | 2 个量子数 / 3 个量子数 / 4 个量子数 / 自旋方向 | `2` | 任意两个电子至少在 n、l、m、ms 四个量子数中有一项不同。 |
| 5 | 基态 Fe³⁺（原子序数 26）的 3d 轨道上有几个未成对电子？ | 3 / 4 / 5 / 6 | `2` | Fe³⁺ 外层构型为 3d⁵，按洪特规则呈现半满五单电子稳定构型。 |
| 6 | 下列配位构型中，中心原子采取 sp³d²（或 d²sp³）杂化的是？ | 直线形 / 平面三角形 / 四面体 / 正八面体 | `3` | 六配位正八面体需要六个等效杂化轨道。 |
| 7 | 在晶胞结构分析中，面心立方（FCC）最密堆积晶胞内包含多少个等效原子？ | 1 / 2 / 4 / 6 | `2` | 8 个顶点各占 1/8 共 1 个，6 个面心各占 1/2 共 3 个，合计 4 个。 |
| 8 | 判断手性碳原子（Chiral Center）的基本标准是？ | 连有两个双键 / 位于苯环上 / 连有四个互不相同的基团 / 只连氢和碳 | `2` | sp³ 杂化且连接四个不同原子或基团的碳原子具有光学对映异构。 |
| 9 | 在 Sₙ2 亲核取代反应中，典型手性底物发生的主要立体化学结果是？ | 构型完全保持 / 外消旋化 / 构型翻转（瓦尔登反转） / 双键生成 | `2` | 亲核试剂从离去基团背面进攻，导致手性中心构型翻转。 |
| 10 | 根据马尔科夫尼科夫规则，HBr 与丙烯（CH₃CH=CH₂）发生亲电加成的主产物是？ | 1-溴丙烷 / 2-溴丙烷 / 1,2-二溴丙烷 / 丙烯基溴 | `1` | 质子优先加在含氢较多的双键碳上，生成更稳定的仲碳正离子。 |
| 11 | 依据休克尔规则，环状共轭平面体系具有芳香性时，π 电子数应满足哪个通式？ | 4n / 4n + 2 / 2n + 1 / 3n | `1` | 当 n 为非负整数时，4n+2（如苯的 6 个）对应闭壳层芳香稳定体系。 |
| 12 | 在紫外-可见分光光度法中，比尔-朗伯定律 A = εbc 里，ε 表示什么？ | 吸光度 / 光程长度 / 摩尔吸光系数 / 溶液温度 | `2` | ε 反映物质在特定波长下吸收光的能力，是特征常数。 |
| 13 | 已知理想气体在恒温可逆膨胀过程中，其内能变化 ΔU 等于多少？ | 大于 0 / 小于 0 / 等于 0 / 取决于压强 | `2` | 理想气体内能仅为温度的函数，恒温过程 ΔU = 0。 |
| 14 | 催化剂降低反应活化能的本质是？ | 增大反应 ΔH / 改变终态熵变 / 提供活化能更低的新反应途径 / 提高反应温度 | `2` | 催化剂参与形成中间态，改变反应机理但不改变热力学始末态。 |
| 15 | 已知 CaF₂ 溶度积为 Ksp，在纯水中摩尔溶解度为 s，则 Ksp 与 s 的关系为？ | Ksp = s² / Ksp = 2s³ / Ksp = 4s³ / Ksp = 27s⁴ | `2` | CaF₂ ⇌ Ca²⁺ + 2F⁻，故 Ksp = s·(2s)² = 4s³。 |

### 4.4 `grandmasterChemicalEquations`（15 题）

| # | 题干 | A / B / C / D | `answerIndex` | 解析 |
| :-: | :--- | :--- | :-: | :--- |
| 1 | 歧化反应：3I₂ + 6OH⁻ → 5I⁻ + X + 3H₂O（加热），产物 X 是？ | IO⁻ / IO₂⁻ / IO₃⁻ / IO₄⁻ | `2` | 加热浓碱中碘单质歧化为 5 个 −1 价与 1 个 +5 价（碘酸根）。 |
| 2 | 热浓硫酸与碳反应：C + 2H₂SO₄(浓) → CO₂↑ + aSO₂↑ + 2H₂O，a 为？ | 1 / 2 / 3 / 4 | `1` | 按硫原子守恒，2 mol 硫酸生成 2 mol 二氧化硫。 |
| 3 | 高锰酸钾与双氧水（酸性）：2MnO₄⁻ + 5H₂O₂ + 6H⁺ → 2Mn²⁺ + aO₂↑ + 8H₂O，a 为？ | 2 / 3 / 5 / 10 | `2` | 每个 H₂O₂ 失去 2 电子生成 1 个 O₂，5 个 H₂O₂ 产生 5 个 O₂。 |
| 4 | 重铬酸钾氧化乙醇（酸性）：2Cr₂O₇²⁻ + 3CH₃CH₂OH + 16H⁺ → 4Cr³⁺ + 3CH₃COOH + aH₂O，a 为？ | 8 / 10 / 11 / 14 | `2` | 左侧氧共 14+3=17，右侧羧酸占 6 个，故水分子为 11。 |
| 5 | 铅蓄电池总反应：Pb + PbO₂ + 2H₂SO₄ ⇌ aPbSO₄ + 2H₂O，a 为？ | 1 / 2 / 3 / 4 | `1` | 左右两侧各含 2 个铅原子，放电生成 2 mol 硫酸铅。 |
| 6 | 铜与硫代/硝酸体系中，Na₂S₂O₃ 溶解 AgBr 的配位反应：AgBr + 2S₂O₃²⁻ → X + Br⁻，X 为？ | [Ag(S₂O₃)₂]³⁻ / [Ag(S₂O₃)₂]⁻ / [Ag(S₂O₃)]⁺ / AgS₂O₃ | `0` | 两个 −2 价硫代硫酸根配位一个 +1 价银离子，总电荷为 −3。 |
| 7 | 氢氧燃料电池（酸性电解质）正极半反应为 O₂ + 4H⁺ + ae⁻ → 2H₂O，a 为？ | 2 / 3 / 4 / 8 | `2` | 氧分子由 0 价还原为 2 个 −2 价氧，需 4 摩尔电子。 |
| 8 | 氮氧化合歧化：3NO₂ + H₂O → aHNO₃ + NO，a 为？ | 1 / 2 / 3 / 4 | `1` | 按氮原子守恒，右侧 NO 占 1 个，其余 2 个生成硝酸。 |
| 9 | 配平 Cu₂S 与硝酸反应的简式：3Cu₂S + 16H⁺ + 10NO₃⁻ → 6Cu²⁺ + 3SO₄²⁻ + aNO↑ + 8H₂O，a 为？ | 5 / 8 / 10 / 12 | `2` | 左侧共 10 个硝酸根，全部被还原为 10 个一氧化氮（同时验证电荷 +6）。 |
| 10 | 碘量法测定溶解氧时，2Mn(OH)₂ + O₂ → 2X（沉淀，再酸化），X 是？ | MnO / MnO(OH)₂ / MnO₂ / Mn₂O₇ | `1` | 传统 Winkler 法中 Mn²⁺ 被氧化为 +4 价羟基氧化锰沉淀 MnO(OH)₂（与 2Mn(OH)₂ + O₂ 原子完全守恒）。 |
| 11 | 酯化与皂化计量：1 mol 三硬脂酸甘油酯完全皂化，需要消耗多少 mol NaOH？ | 1 / 2 / 3 / 6 | `2` | 甘油三酯含有 3 个酯键，完全水解需 3 mol 氢氧化钠。 |
| 12 | 反应 N₂H₄ + 2H₂O₂ → N₂↑ + aH₂O（火箭推进剂），a 为？ | 2 / 3 / 4 / 6 | `2` | 左侧共有 8 个氢和 4 个氧，生成 4 分子水。 |
| 13 | 已知热反应 Fe₂O₃ + 2Al → 2Fe + Al₂O₃（铝热反应），生成 2 mol Fe 时转移多少 mol 电子？ | 2 / 3 / 4 / 6 | `3` | 2 mol Al 从 0 价升至 +3 价，共转移 6 mol 电子。 |
| 14 | 氯化铁水解配位显色：Fe³⁺ + 3H₂O ⇌ Fe(OH)₃ + aH⁺，a 为？ | 1 / 2 / 3 / 6 | `2` | 电荷守恒：右侧需 3 个 H⁺ 维持 +3 总电荷。 |
| 15 | 高价态氯酸钾热分解：2KClO₃ → 2KCl + aO₂↑（MnO₂ 催化），a 为？ | 1 / 2 / 3 / 6 | `2` | 左侧共有 6 个氧原子，完全转化为 3 mol 氧气。 |

---

## 五、新效果 `useEffect` 规格与前后端逐文件改动清单

### 5.1 数据库迁移（新增 `server/src/main/resources/db/migration/V14__alchemy_expansion.sql`）

> 遵守 Flyway 规范：**禁止修改 `V1~V13`**，仅新增 `V14`！

```sql
-- v0.9.0 expand alchemist ranks to 5 tiers.
ALTER TABLE players DROP CONSTRAINT IF EXISTS ck_players_alchemy_rank;
ALTER TABLE players ADD CONSTRAINT ck_players_alchemy_rank CHECK (
    alchemy_rank IN (
        'NONE',
        'JUNIOR_ALCHEMIST',
        'INTERMEDIATE_ALCHEMIST',
        'SENIOR_ALCHEMIST',
        'MASTER_ALCHEMIST',
        'GRANDMASTER_ALCHEMIST'
    )
);
```

### 5.2 新增/放宽的两个 `useEffect` 行为

1. **新增 `DUAL_RECOVERY`（气血灵力双回丹）**
   - 配置字段：`flatHp`（非负整数）、`maxHpRatio`（`0..1`）、`flatMp`（非负整数）、`maxMpRatio`（`0..1`）；至少一侧产生 `> 0` 恢复量。
   - **木灵根兼容**：恢复气血部分沿用 `ElixirRecovery` 的木灵根 `×1.10` 加成，灵力部分不享受木灵根加成。
   - **储物袋直服（`ItemService.java`）**：仅当气血与灵力**均已满**时拒绝（`409`，`"气血与灵力已满，无需服用丹药"`）；否则分别回血回灵并记入 `statChanges`（`hp` / `mp`）。
   - **单人战斗（`BattleEngine.java`）**：将 `"DUAL_RECOVERY"` 加入战斗允许集合；使用时同时结算 `heal` 与 `restoreMp`（各自封顶 `maxHp` / `maxMp`），并在战报事件里写入对应字段。
   - **组队秘境（`SecretRaidEngine.java`）**：将 `"DUAL_RECOVERY"` 加入秘境允许集合；对目标（自身）同时恢复气血与灵力。

2. **放宽 `EXP_BUFF`（高阶悟道香 `elixir_saint_incense`）**
   - `GameDataRegistry.java`（约第 273–280 行）：移除硬编码 `durationHours == 2 && maxHours == 12`，改为 `ratio > 0 && ratio <= 2.0`、`1 <= durationHours <= 12`、`durationHours <= maxHours <= 48`。
   - `ItemService.java`（约第 108–125 行）：
     - 续香上限提示使用实际 `maxHours`（如 `"续香将超过 " + maxHours + " 小时上限，请稍后再用"`）；
     - 燃香成功提示使用实际百分比（如 `"燃起" + name + "，挂机修为提升 " + pct + "%"`）；
     - **高低品香混用保护**：若当前已有未过期的香，先 `idle.settle()` 结算已完成时段，新 `ratio` 取 `currentRatio.max(newRatio)`（或按更高倍率生效，绝不让低品 `悟道灵香` 悄悄把进行中的 `80%` 覆盖成 `50%`！）。

### 5.3 后端改动清单

| 文件 | 改动内容 |
| :--- | :--- |
| `server/src/main/resources/db/migration/V14__alchemy_expansion.sql` | 扩展 `ck_players_alchemy_rank` 允许 `MASTER_ALCHEMIST`、`GRANDMASTER_ALCHEMIST`。 |
| `server/src/main/resources/game-data/items.json` | 追加第三节 12 种丹药（30 → 42）。 |
| `server/src/main/resources/game-data/recipes.json` | 追加第三节 12 张丹方（30 → 42）。 |
| `server/src/main/resources/game-data/alchemy_exam.json` | 追加第四节 4 组共 60 道题。 |
| `server/src/main/java/com/wangchen/alchemy/AlchemyRank.java` | 增加 `MASTER_ALCHEMIST("丹道宗师", 12, 14, 12, 32)`、`GRANDMASTER_ALCHEMIST("丹圣", 14, 18, 16, 40)`；更新 `next()` 与最高阶提示。 |
| `server/src/main/java/com/wangchen/alchemy/AlchemyCatalog.java` | `Bank` 增加 `masterGeneralChemistry` / `masterChemicalEquations` / `grandmasterGeneralChemistry` / `grandmasterChemicalEquations`；`sections()` 增加两个分支；`recipes.size()` 上限目前 `64` 足够（42 <= 64）。 |
| `server/src/main/java/com/wangchen/sect/SectSupport.java` | `sync()` 内 `CASE p.alchemy_rank` 增加 `'MASTER_ALCHEMIST' THEN '丹道宗师'` 与 `'GRANDMASTER_ALCHEMIST' THEN '丹圣'`。 |
| `server/src/main/java/com/wangchen/player/BreakthroughPills.java` | `CODES` 增加 `"elixir_breakthrough_supreme"`；`bonus()` 中该丹全境界返回 `"0.30"`（仍受各境界 `pillBonusCap` 封顶）。 |
| `server/src/main/java/com/wangchen/gamedata/GameDataRegistry.java` | 放宽 `EXP_BUFF` 校验；在 `battleEffect`、`usableInBattle`、`usableInRaid` 允许集合中加入 `"DUAL_RECOVERY"` 并校验 `flatHp`/`flatMp`/`maxHpRatio`/`maxMpRatio`。 |
| `server/src/main/java/com/wangchen/item/ElixirRecovery.java` | 支持 `DUAL_RECOVERY` 分支（提取共享 `recover()` 计算逻辑）。 |
| `server/src/main/java/com/wangchen/item/ItemService.java` | 支持 `DUAL_RECOVERY` 直服；更新 `EXP_BUFF` 提示文案与高低品香混用保护。 |
| `server/src/main/java/com/wangchen/battle/BattleEngine.java` | 支持 `DUAL_RECOVERY` 战斗消耗结算。 |
| `server/src/main/java/com/wangchen/raid/SecretRaidEngine.java` | 支持 `DUAL_RECOVERY` 秘境消耗结算（`RAID_REVIVE` 逻辑已按 `type` 通用处理，可自动支持 `造化回生丹`）。 |

### 5.4 前端改动清单

| 文件 | 改动内容 |
| :--- | :--- |
| `web/src/utils/sectIdentity.ts` | `badges` 增加 `MASTER_ALCHEMIST`（`丹道宗师` / `icon_badge_alchemist_master.png`）和 `GRANDMASTER_ALCHEMIST`（`丹圣` / `icon_badge_alchemist_saint.png`）；第 20 行正则改为 `/\s*·\s*(?:[初中高]级炼丹师|丹道宗师|丹圣)$/`！ |
| `web/src/components/AlchemyFurnace.vue` | 42 张丹方建议增加紧凑的 **按段位筛选 Tab（全部 / 初级 / 中级 / 高级 / 宗师 / 丹圣）** 或关键词过滤，避免滚动区过拥挤；`hearth` 中加成展示改为只要 `successBonus || critBonus || feeDiscount` 即展示（目前只判断 `status?.feeDiscount`）。 |
| `web/src/components/BreakthroughControl.vue` | 第 144 行取消硬编码 `pillCode === 'elixir_dujie'`，改为读取当前选中破境丹的 `useEffect.shieldMaxHpRatio` 动态渲染护盾百分比文案（支持 `九转渡劫金丹 20%` 与 `无量登仙丹 25%`）。 |
| `web/src/components/RaidBattlePanel.vue` | 第 59、69、82 行取消硬编码 `'elixir_revive_dew'`，改为判断 `item.useEffect?.type === 'RAID_REVIVE'`，让 `造化回生丹` 自动享有复活选人、置顶排序与目标交互。 |
| `web/src/types.ts` | 在 `useEffect` 类型里补可选字段 `flatHp?: number; flatMp?: number;`。 |
| OpenAPI 契约 | 后端改动完成后运行 `npm --prefix web run api:update` 并校验 `api:check`（本次主要是静态配置与既有 DTO 枚举扩展，确保生成文件同步）。 |

---

## 六、Google Flow 视觉素材清单（14 枚 `128×128` 透明 RGBA PNG）

> 本节素材由 **Antigravity** 通过 `/browser` 访问 Google Flow（`x1` 图片模式、16:9 横屏、纯白 `#FFFFFF` 无字无格底图）生成并切图抠底落地到 `web/public/assets/icons/`；工程实现直接引用下表文件名即可。

| 图集源文件（`assets/pixel/sprites/`） | 格位 `(row, col)` | 落地文件（`web/public/assets/icons/`） | 对应内容 |
| :--- | :-: | :--- | :--- |
| `sprites-v090-elixirs-a-2x4.jpg` | (0,0) | `icon_elixir_dual_small.png` | 青露调息丹 |
| `sprites-v090-elixirs-a-2x4.jpg` | (0,1) | `icon_elixir_battle_atk_mid.png` | 赤焰焚锋丹 |
| `sprites-v090-elixirs-a-2x4.jpg` | (0,2) | `icon_elixir_dual_medium.png` | 玉髓双生丹 |
| `sprites-v090-elixirs-a-2x4.jpg` | (0,3) | `icon_elixir_battle_def_mid.png` | 寒玉玄甲丹 |
| `sprites-v090-elixirs-a-2x4.jpg` | (1,0) | `icon_elixir_battle_spd_high.png` | 星遁流光丹 |
| `sprites-v090-elixirs-a-2x4.jpg` | (1,1) | `icon_elixir_perm_huashen.png` | 化神凝元丹 |
| `sprites-v090-elixirs-a-2x4.jpg` | (1,2) | `icon_elixir_dual_supreme.png` | 九天清源丹 |
| `sprites-v090-elixirs-a-2x4.jpg` | (1,3) | `icon_elixir_revive_supreme.png` | 造化回生丹 |
| `sprites-v090-elixirs-ranks-2x3.jpg` | (0,0) | `icon_elixir_thunder_ward_master.png` | 太乙避劫仙丹 |
| `sprites-v090-elixirs-ranks-2x3.jpg` | (0,1) | `icon_elixir_breakthrough_supreme.png` | 无量登仙丹 |
| `sprites-v090-elixirs-ranks-2x3.jpg` | (0,2) | `icon_elixir_saint_incense.png` | 太初悟道香 |
| `sprites-v090-elixirs-ranks-2x3.jpg` | (1,0) | `icon_elixir_saint_all_stat.png` | 鸿蒙混元丹 |
| `sprites-v090-elixirs-ranks-2x3.jpg` | (1,1) | `icon_badge_alchemist_master.png` | 丹道宗师徽章 |
| `sprites-v090-elixirs-ranks-2x3.jpg` | (1,2) | `icon_badge_alchemist_saint.png` | 丹圣徽章 |

> **状态：已完成**。两张 `2720×1530` 2K 图集已通过 Google Flow（`Nano Banana 3`、`x1` 图片模式、16:9 横屏、纯白 `#FFFFFF` 无字无格底图）生成并保存至 `assets/pixel/sprites/`，全部 **14 枚 `128×128` 透明 RGBA PNG** 已切图抠底（含外围泛洪去底、柔光抗白边与丹圣徽章内环镂空清理）并经深黛底色（`#10241f`）人工验图通过，现已落地 `web/public/assets/icons/`，GPT 编码时直接引用即可。

---

## 七、测试与验收清单（GPT 完工必跑）

1. **后端单元测试（`scripts/mvn.ps1 test`）**：
   - 更新 `AlchemyRankTest.java`：断言 `recipes.size() == 42`、分布为 `17 / 12 / 7 / 3 / 3`、新增 4 组题库各 15 题且抽卷 5+5 无重复、`MASTER` / `GRANDMASTER` 报考境界与不可跳级、预览折扣/成丹率/暴击精确值（含第 2 节验算示例）、全部 12 张新丹方三材均 `earliest <= requiredRealmOrder`。
   - 新增/补充 `DUAL_RECOVERY` 恢复（含木灵根气血 ×1.10、满血满灵拒服）、`EXP_BUFF` 高低品混用不降倍率与实际小时上限、`BreakthroughPills` 第 5 档 `无量登仙丹`（全境界 +30% 受 `pillBonusCap` 封顶、渡劫开场 25% 护盾）、`太乙避劫仙丹` 45% 雷伤减免。
2. **后端集成测试（连接本机 PostgreSQL `127.0.0.1:5432/wangchen_test`，读取 `.local/local-db.env`）**：
   - 验证 Flyway `V14` 迁移成功，允许 `MASTER_ALCHEMIST` 与 `GRANDMASTER_ALCHEMIST` 写库且非法值仍被 `ck_players_alchemy_rank` 拦截。
   - 更新 `AlchemyServiceIT` / `SectServiceIT` / `PhaseOneIT`（若断言旧丹方数量或旧徽章称号），覆盖 `丹道宗师` 与 `丹圣` 认证后 `sect_title` 同步及开炉消耗。
3. **前端校验与契约检查**：
   - `npm --prefix web run api:check`（若契约变动先 `api:update`）
   - `npm --prefix web run test:combat`
   - `npm --prefix web run build`
4. **实测自查**：
   - 炼丹炉界面展示 42 张丹方与按段位筛选无卡顿、无横向溢出（桌面与 `375px` 窄屏）；
   - 宗师/丹圣徽章图标在炼丹炉、宗门成员列表、称号中正常渲染（不重复拼接 `· 丹道宗师 · 丹道宗师`）；
   - 突破弹窗选择 `无量登仙丹` 正确显示 `25%` 护盾提示；秘境中使用 `造化回生丹` 与 `九天清源丹` 交互正确；
   - 管理后台「大陆全物资」目录总数自动从 `109` 变为 `121`（+12 种丹药），全部图标加载无 404。
