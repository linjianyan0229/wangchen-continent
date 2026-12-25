# 《望尘大陆》v0.5.1（P0 平衡修复与界面打磨）执行计划书

> **文档定位与分工**
> - **目标版本**：`v0.5.1`（基于 `v0.5.0` 提交 `b92aa62`，**无新增数据库迁移，保持 Flyway `V10`**，**无新增美术素材**）。
> - **核心目标**：以最小改动闭环解决 `v0.5.0` 全链路实测与数值审计中发现的 3 类 **P0** 问题：
>   1. **风灵根后期收益坍缩**（固定 `+2 spd` → 百分比成长保底 `+2`）；
>   2. **炼丹师阶位严重倒挂**（`22 / 6 / 1` → **`14 / 10 / 5`**，仅调整 10 张丹方阶位，不改材料与药效）；
>   3. **版本标识同步与 3 处实测界面瑕疵**（命簿宗门名重复防御、`/skills` 长描述截断、移动端法宝强化角标遮挡缩略图）。
> - **职责分工**：
>   - **Antigravity**：本文档编写、后续代码/实测验收；
>   - **GPT（全栈工程实现）**：按本文档修改前后端代码、配置、单元测试，完成本地检查并按 `AGENTS.md` 在远程测试服务器完成 Docker Compose 部署与回归验证。
> - **注意（不纳入本次 P0）**：主修心法重数生效、装备补缺/套装、镇宗妖兽 3–4 阶、锻造消耗新材料、锁妖塔等均留待 `v0.5.1 P1` / `v0.6.0` / `v0.7.0`，**本次请勿顺手扩 scope**。

---

## 一、P0 改动清单总览

| 模块 | 文件 | 改动摘要 |
| :--- | :--- | :--- |
| **风灵根平衡** | `server/src/main/java/com/wangchen/player/PlayerStatCalculator.java` | `WIND:spd` 改为 `base + Math.max(2, Math.round(base * 0.06))` |
| **风灵根单测** | `server/src/test/java/com/wangchen/player/PlayerStatCalculatorTest.java` | 保留 `12→14`，新增中高阶断言（`48→51`、`86→91`、`112→119`） |
| **丹方阶位重分层** | `server/src/main/resources/game-data/recipes.json` | 调整 **10 张** 丹方的 `requiredAlchemyRank`（分布 `22/6/1 → 14/10/5`） |
| **炼丹单测** | `server/src/test/java/com/wangchen/alchemy/AlchemyRankTest.java` | 同步 `newRecipesUseThreeDistinctIngredientsAvailableByTheirRealm` 阶位断言并新增 `14/10/5` 分布校验 |
| **宗门身份去重** | `web/src/utils/sectIdentity.ts` | 剥离 `sectTitle` 中重复前置的 `${sectName} - ` 片段，防止命簿与排行榜重复显示宗门名 |
| **宗门单测/排查** | `server/src/main/java/com/wangchen/sect/SectSupport.java`、`web/src/utils/sectIdentity.ts` | 确认后端写入纯净身份；必要时在 `GmService` 仅做校验说明（不破坏现有 GM 调用） |
| **技能描述截断** | `web/src/styles/collection.css`、`web/src/components/SkillsPanel.vue` | 桌面端 `.wc-skill-description` 放开至 3 行并允许卡片随内容自然增高，同时补 `:title="skill.description"` |
| **移动端角标遮挡** | `web/src/styles/collection.css`、`web/src/components/InventoryPanel.vue` | 窄屏已穿戴装备槽位的强化角标改为锚定在槽位右上角小角标，避免压住 36px 图标主体或顶部文字 |
| **版本号同步** | `server/pom.xml`、`OpenApiConfig.java`、`web/package.json`、`web/package-lock.json`、`AuthView.vue`、`GameShell.vue` | 统一升级至 `0.5.1`（侧边栏展示 `v0.5.1 · 衡道补缺` 或 `v0.5.1 · 百兵万法`） |

---

## 二、任务 1：风灵根身法百分比化

### 2.1 当前代码与问题
[PlayerStatCalculator.java](file:///g:/vscode/望尘大陆/server/src/main/java/com/wangchen/player/PlayerStatCalculator.java#L105-L115) 当前实现：
```java
static long rootStat(String root, String field, long base) {
    if ("WIND".equals(root) && field.equals("spd")) return base + 2;
    int percent = switch (root + ":" + field) {
        case "METAL:atk" -> 3;
        case "EARTH:def" -> 6;
        case "WATER:maxMp" -> 8;
        default -> 0;
    };
    return percent == 0 || base == 0 ? base : base + Math.max(1, Math.round(base * (percent / 100.0)));
}
```
问题：其他灵根均为百分比成长，唯独 `WIND:spd` 为固定 `+2`，在 R1（12→14）占比 `16.7%`，到 R15（112→114）坍缩为 `1.8%`，后期几乎失去先手/闪避特色。

### 2.2 目标实现
将第 106 行改为：
```java
if ("WIND".equals(root) && field.equals("spd"))
    return base == 0 ? 0 : base + Math.max(2, Math.round(base * 0.06));
```
> 语义：**保底 `+2`（前期完全无削弱），达到 42 身法以上按 `+6%` 四舍五入平滑成长**。

### 2.3 全 15 阶数值前后对比（纯境界基础身法）

| 阶 | 境界 | 基础 `spd` | 改动前（`+2`） | 改动后（`max(2, round(×0.06))`） |
| :-: | :--- | ---: | :--- | :--- |
| R1–R8 | 炼气初期 → 金丹中期 | 12 → 41 | +2（16.7% → 4.9%） | **+2**（与旧版完全一致） |
| R9 | 金丹后期 | 48 | 50（+2, +4.2%） | **51（+3, +6.2%）** |
| R10 | 元婴初期 | 56 | 58（+2, +3.6%） | **59（+3, +5.4%）** |
| R11 | 元婴中期 | 65 | 67（+2, +3.1%） | **69（+4, +6.2%）** |
| R12 | 元婴后期 | 75 | 77（+2, +2.7%） | **79（+4, +5.3%）** |
| R13 | 化神初期 | 86 | 88（+2, +2.3%） | **91（+5, +5.8%）** |
| R14 | 化神圆满 | 98 | 100（+2, +2.0%） | **104（+6, +6.1%）** |
| R15 | 渡劫初期 | 112 | 114（+2, +1.8%） | **119（+7, +6.2%）** |

**战斗公式影响校验**（`BattleRoll.java` 无需改动）：
- R15 裸装风灵根对阵 `太初焚天凰`（`spd = 114`）：从 `114 == 114` 变为 `119 > 114`（获得先手权），基础闪避 `3.0% → 9.0%`（上限 `25%`），基础暴击 `5.0% → 7.5%`（上限 `20%`），处于健康区间且不触及任何上限。
- 已有账号属性更新说明：因 `PlayerStatCalculator` 在穿脱装备/突破/研读/服用属性丹时重算，部署后老玩家如需立即反映新风灵根属性，可在上线或一次重算触发时自动更新（**无需写破坏性数据迁移脚本**；若希望登录即重算，可检查 `PlayerService.getMe()` 是否已有重算，无须硬改交易流程，或仅在下次穿脱/突破时自然生效并在文档注明）。

### 2.4 单元测试要求
在 [PlayerStatCalculatorTest.java](file:///g:/vscode/望尘大陆/server/src/test/java/com/wangchen/player/PlayerStatCalculatorTest.java#L22-L28) 中保留现有断言，并新增：
```java
assertThat(PlayerStatCalculator.rootStat("WIND", "spd", 0)).isEqualTo(0);
assertThat(PlayerStatCalculator.rootStat("WIND", "spd", 41)).isEqualTo(43);
assertThat(PlayerStatCalculator.rootStat("WIND", "spd", 48)).isEqualTo(51);
assertThat(PlayerStatCalculator.rootStat("WIND", "spd", 86)).isEqualTo(91);
assertThat(PlayerStatCalculator.rootStat("WIND", "spd", 112)).isEqualTo(119);
```

---

## 三、任务 2：丹方阶位重分层（`22 / 6 / 1` → `14 / 10 / 5`）

### 3.1 调整原则
- 仅修改 `server/src/main/resources/game-data/recipes.json` 中 **10 张** 丹方的 `requiredAlchemyRank` 字段，**不改动三材配方、灵石费用、成功率、暴击率与药效**。
- 严格满足 `recipe.requiredRealmOrder >= AlchemyRank.realm`（初级 `≥ 1`，中级 `≥ 5`，高级 `≥ 10`）。
- 兼容现有 `AlchemyServiceIT.java` 中关键断言（`recipe_battle_berserk` 保持初级、`recipe_raid_immortal_tea` 保持中级、`recipe_chaos_all_stat` 保持高级）。

### 3.2 需要修改的 10 张丹方明细

| `recipe` `code` | 名称 | 境界 | 改动前 | 改动后 | 理由 |
| :--- | :--- | :-: | :---: | :---: | :--- |
| `recipe_yuanying` | 凝婴灵丹 | R7 | `JUNIOR_ALCHEMIST` | **`INTERMEDIATE_ALCHEMIST`** | R7 破境丹归入中级 |
| `recipe_perm_spd` | 疾风洗髓丹 | R7 | `JUNIOR_ALCHEMIST` | **`INTERMEDIATE_ALCHEMIST`** | 史诗永久丹归入中级 |
| `recipe_revive_dew` | 九转还魂露 | R7 | `JUNIOR_ALCHEMIST` | **`INTERMEDIATE_ALCHEMIST`** | 秘境史诗复活丹归入中级 |
| `recipe_battle_shield` | 玄冥护盾丹 | R7 | `JUNIOR_ALCHEMIST` | **`INTERMEDIATE_ALCHEMIST`** | 含二阶新材，归入中级 |
| `recipe_hp_large` | 生生造化丹 | R8 | `JUNIOR_ALCHEMIST` | **`INTERMEDIATE_ALCHEMIST`** | 史诗大回血丹归入中级 |
| `recipe_mp_large` | 太虚聚灵丹 | R8 | `JUNIOR_ALCHEMIST` | **`INTERMEDIATE_ALCHEMIST`** | 史诗大回灵丹归入中级 |
| `recipe_huashen` | 化神天丹 | R10 | `JUNIOR_ALCHEMIST` | **`SENIOR_ALCHEMIST`** | R10 史诗破境丹归入高级 |
| `recipe_dujie` | 九转渡劫金丹 | R12 | `JUNIOR_ALCHEMIST` | **`SENIOR_ALCHEMIST`** | R12 传奇渡劫丹归入高级 |
| `recipe_hp_supreme` | 九转回天丹 | R12 | `INTERMEDIATE_ALCHEMIST` | **`SENIOR_ALCHEMIST`** | 传奇极品回血丹归入高级 |
| `recipe_mp_supreme` | 仙源凝露丹 | R12 | `INTERMEDIATE_ALCHEMIST` | **`SENIOR_ALCHEMIST`** | 传奇极品回灵丹归入高级 |

### 3.3 调整后完整分布核对（合计 `29` 张）
- **初级炼丹师（14 张，R1–R6）**：`recipe_hp_small`、`recipe_mp_small`、`recipe_battle_def`、`recipe_minor_tonic`、`recipe_perm_hp`、`recipe_perm_mp`、`recipe_breakthrough`、`recipe_battle_spd`、`recipe_hp_medium`、`recipe_mp_medium`、`recipe_thunder_ward`、`recipe_perm_atk`、`recipe_perm_def`、`recipe_battle_berserk`
- **中级炼丹师（10 张，R7–R10）**：`recipe_yuanying`、`recipe_perm_spd`、`recipe_revive_dew`、`recipe_battle_shield`、`recipe_hp_large`、`recipe_mp_large`、`recipe_perm_yuanying`、`recipe_thunder_ward_plus`、`recipe_raid_immortal_tea`、`recipe_battle_fury`
- **高级炼丹师（5 张，R10–R13）**：`recipe_huashen`、`recipe_dujie`、`recipe_hp_supreme`、`recipe_mp_supreme`、`recipe_chaos_all_stat`

### 3.4 同步更新的测试
1. [AlchemyRankTest.java](file:///g:/vscode/望尘大陆/server/src/test/java/com/wangchen/alchemy/AlchemyRankTest.java#L54-L63)：
   - 将原断言 `r.requiredRealmOrder() <= 8 ? JUNIOR_ALCHEMIST : INTERMEDIATE_ALCHEMIST` 更新为精确匹配新阶位映射（`battle_shield`/`hp_large`/`mp_large` → `INTERMEDIATE_ALCHEMIST`；`hp_supreme`/`mp_supreme` → `SENIOR_ALCHEMIST`；`perm_yuanying`/`thunder_ward_plus`/`battle_fury` → `INTERMEDIATE_ALCHEMIST`）。
   - 新增全量 29 张丹方阶位分布断言：`JUNIOR=14, INTERMEDIATE=10, SENIOR=5`，且所有丹方 `requiredRealmOrder >= requiredAlchemyRank.realm`。
2. 保留 [AlchemyServiceIT.java](file:///g:/vscode/望尘大陆/server/src/test/java/com/wangchen/alchemy/AlchemyServiceIT.java#L247-L315) 全量通过；**无需改动前端 `AlchemyFurnace.vue`**（其已通过后端 `unlocked` 与 `requiredAlchemyRank` 动态显示锁定文案 `需中级炼丹师` / `需高级炼丹师`）。
3. **可选 UX 加分（一行）**：在 `AlchemyFurnace.vue` 丹方网格按钮上增加未解锁阶位角标或灰色态校验（确认现有未解锁丹方点击后禁炼并提示 `需中级炼丹师` / `需高级炼丹师` 清晰可见）。

---

## 四、任务 3：界面打磨与版本标识同步

### 4.1 修士命簿宗门行重复前缀防御（`web/src/utils/sectIdentity.ts`）
**现象**：`v0.5.0` 实测账号 `御剑试锋` 在修士命簿显示 `器道试炼宗 - 器道试炼宗 - 掌门 · 中级炼丹师`。  
**根因分析**：[sectIdentity.ts](file:///g:/vscode/望尘大陆/web/src/utils/sectIdentity.ts#L7-L16) 仅用单次 `role.startsWith(prefix)` 判断，当历史数据或 GM 操作写入的 `sectTitle` 已包含重复宗门前缀（如 `器道试炼宗 - 器道试炼宗 - 掌门`）或不同分隔符（如 `器道试炼宗-掌门` / `器道试炼宗 - 掌门`）时，会继续拼接一遍 `${name} - `。

**修改方案**：
1. 在 `web/src/utils/sectIdentity.ts` 中循环剥离 `role` 开头所有重复的宗门名 + 分隔符（`-` / `—` / `–` / `·` 及两侧空白），确保最终只保留一次 `${name} - `：
   ```ts
   export function sectIdentity({ sectName, sectTitle, alchemyRank }: { sectName: string; sectTitle: string; alchemyRank?: string }) {
     const name = sectName?.trim() || '散修'
     const title = alchemist(alchemyRank)?.title
     const prefix = `${name} - `
     if (title && name === '散修') return prefix + title
     let role = sectTitle?.trim() || '无门无派'
     const escaped = name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
     const lead = new RegExp(`^${escaped}\\s*[-—–·]\\s*`)
     while (lead.test(role)) role = role.replace(lead, '').trim()
     if (!role) role = '无门无派'
     const identity = prefix + role
     if (!title) return identity
     return identity.replace(/\s*·\s*[初中高]级炼丹师$/, '') + ' · ' + title
   }
   ```
2. **顺手校验**：若在 `SectPanel`、`RankingPanel` 或 `GameShell` 调用了 `sectIdentity()`，同步受益；同时可在 `web/scripts/` 中补一段断言覆盖 `器道试炼宗 - 器道试炼宗 - 掌门`、`器道试炼宗-掌门`、`散修`、`无门无派` 等场景（如无对应 test 文件，在 `npm run build` 之外用 Node 简验）。

### 4.2 桌面端 `/skills` 功法描述截断优化（`collection.css` + `SkillsPanel.vue`）
**现象**：桌面端 `1440×900` 下，`厚土镇岳诀` 等较长描述在 2 行处被省略号截断。  
**代码位置**：
- [collection.css](file:///g:/vscode/望尘大陆/web/src/styles/collection.css#L287-L315)（第 294 行默认 `-webkit-line-clamp: 1`，第 313 行 `@media (min-width: 1024px)` 设为 `-webkit-line-clamp: 2`）；
- [SkillsPanel.vue](file:///g:/vscode/望尘大陆/web/src/components/SkillsPanel.vue#L112)（`<p class="wc-skill-description">{{ skill.description }}</p>`）。

**修改方案**：
1. 在 `SkillsPanel.vue:112` 为 `<p class="wc-skill-description">` 增加 `:title="skill.description"`，悬停可看全文。
2. 在 `collection.css:313` 的 `@media (min-width: 1024px)` 内将 `.wc-skills .wc-skill-description` 改为 `-webkit-line-clamp: 3; font-size: 10px; line-height: 1.5;`，并确保 `.wc-skills .wc-skill-card` 保持 `height: auto; min-height: 120px;`（避免卡片内容被裁切或压住按钮）。

### 4.3 移动端 `/bag` 已穿戴法宝强化角标遮挡缩略图（`collection.css` + `InventoryPanel.vue`）
**现象**：移动端 `390×844` 下，`储物袋` 已穿戴装备槽位（尤其是 `法宝 混沌镇界钟 +6`）的强化角标 `enhance-mark` 较大且 `top:-14px; right:-10px` 与槽位布局挤压，视觉上压在 36px 图标顶部/文字区域。  
**代码位置**：
- [InventoryPanel.vue](file:///g:/vscode/望尘大陆/web/src/components/InventoryPanel.vue#L254-L256)（`<EnhanceBadge>` 目前放在 `<span class="wc-rarity-frame">` 内）；
- [collection.css](file:///g:/vscode/望尘大陆/web/src/styles/collection.css#L322-L324)（`@container collection (max-width: 560px)`）；
- [EnhanceBadge.vue](file:///g:/vscode/望尘大陆/web/src/components/EnhanceBadge.vue#L1-L13)（基础 `font: bold 12px monospace; padding: 1px 4px;`）。

**修改方案**（推荐最稳的锚点调整）：
1. 在 `InventoryPanel.vue:255`，将 `<EnhanceBadge :level="slot.item.extraData?.enhanceLevel" />` 从 `.wc-rarity-frame` 内移到同级的 `<button>` 内作为直接子元素（保留 `<span class="wc-rarity-frame">` 的 `divine` 光效可在需要时或保留原样——**更最小改动**：不动 `divine` 光效时，仅调整 `collection.css:323` 的样式，或给按钮加 `position: relative;` 并把 `EnhanceBadge` 定位至槽位右上角 `top: 2px; right: 2px;`）。
2. 具体若保持 DOM 最简（仅改 CSS，不破坏 `divine` 框光效）：
   - 在 `collection.css` 的 `@container collection (max-width: 560px)` 中：
     - 将 `.wc-collection .wc-equipment-slot > button` 设为 `position: relative; padding-top: 12px;`；
     - 确认 `.wc-collection .wc-equipment-slot .wc-rarity-frame` **取消** `:has(> .enhance-mark)` 的覆盖限制（或者在 `@container` 里把 `enhance-mark` 缩小并右移到框角外侧）：
       ```css
       .wc-collection .wc-equipment-slot .wc-rarity-frame > .enhance-mark {
         top: -6px;
         right: -12px;
         padding: 0 2px;
         font-size: 9px;
         line-height: 1.25;
         white-space: nowrap;
       }
       ```
     - 若 `InventoryPanel` 已有 `position: relative` 在 `<button>` 上，且把 `<EnhanceBadge>` 置于 `<button>` 顶层右上角（`top: 3px; right: 3px; font-size: 9px; padding: 0 2px;`）则会彻底与 `36px` 图标解耦；**同时验证 `divine`（+9）光效在法器框或角标上仍清晰无异常**。

### 4.4 版本标识统一升级至 `v0.5.1`
更新以下 6 处（`AuthView.vue` 当前代码已是 `v0.5.0`，本次顺手统一升至 `v0.5.1`）：
- `server/pom.xml` 第 13 行：`0.5.0` → `0.5.1`
- `server/src/main/java/com/wangchen/config/OpenApiConfig.java` 第 15 行：`"0.5.0"` → `"0.5.1"`
- `web/package.json` 第 4 行：`"0.5.0"` → `"0.5.1"`（同步 `web/package-lock.json` 对应顶层版本字段）
- `web/src/views/AuthView.vue` 第 30 行：`仙门同修 · v0.5.0` → `仙门同修 · v0.5.1`
- `web/src/views/GameShell.vue` 第 261 行：`v0.5.0 · 百兵万法` → `v0.5.1 · 衡道补缺`

---

## 五、本地校验与远程部署验收清单（必做）

### 5.1 本地校验（推送前）
- 后端：`cd server && mvn test`（重点确认 `PlayerStatCalculatorTest`、`AlchemyRankTest`、`AlchemyServiceIT`、`GameDataRegistryTest` 全部通过）。
- 前端：`cd web && npm run build`；如调整了 `EnhanceBadge` / `SkillsPanel` 可顺跑 `npm run test:combat` 与 `npm run api:check`（本次未改 API 契约，`api:check` 应 0 差异）。

### 5.2 远程测试服务器部署（严格遵守 `AGENTS.md`）
1. 读取本地 `.local/test-server.md` 获取连接命令（**严禁将 token/密码/env 明文写入代码、日志或回复**）。
2. 执行 `sudo /etc/project-test/check` 确认 PostgreSQL / Redis 连通正常。
3. 使用独立项目名 `wangchen-continent-test` 及 `docker-compose.test.yml` 构建并启动容器，等待 `server` 与 `web` 均进入 `healthy` 状态。
4. 实测验证项：
   - 登录页与侧边栏均展示 `v0.5.1`；
   - 风灵根高阶角色（或新算验证）`spd` 按 `+6%` 成长且前期仍保底 `+2`；
   - 炼丹炉 29 张丹方按 `14 / 10 / 5` 显示解锁/锁定状态（`初级` 不能炼 `凝婴灵丹`/`生生造化丹`/`玄冥护盾丹`，`中级` 不能炼 `化神天丹`/`九转渡劫金丹`/`九转回天丹`/`仙源凝露丹`）；
   - 修士命簿宗门行无重复宗门名；
   - 桌面端 `/skills` 中 `厚土镇岳诀` 描述完整展示不截断；
   - 移动端 `390×844` 下 `/bag` 已穿戴法宝强化角标不遮挡图标主体且无横向溢出。
5. 按 `AGENTS.md` 输出脱敏后的 4 项标准化汇报（访问地址、部署目录与项目名、容器状态、测试结果）。
