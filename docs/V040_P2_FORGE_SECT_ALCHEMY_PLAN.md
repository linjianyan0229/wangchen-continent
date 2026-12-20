# 《望尘大陆》v0.4.0（P2 洞府器房 · 宗门藏宝与周常 · 炼丹进阶）详细策划、交互设计与素材清单

> **文档定位与分工**
> - **目标版本**：`v0.4.0`（建立在已验收的 `v0.3.0` 基线上，重点打通 **后期灵石 / `混沌仙晶` / `宗门贡献`** 三大资源消耗与循环大口，强化小圈子每周共同上线目标，并顺手收尾 `v0.3.0` 验收的两处微小加载态细节）。
> - **职责分工**：
>   - **Antigravity（策划 / 视觉素材 / 验收）**：负责本文档策划、通过 **Google Flow（严格 `x1` 逐张生成）** 产出全部 **4 张新图** 并切图抠底落地为 **15 份新资产**，以及最终前后端审查 + `/browser` 多端验收；
>   - **GPT（全栈工程实现）**：**本文档所有数据库迁移（`V10`）、Spring Boot 后端、静态配置扩展、OpenAPI 契约与 Vue 3 前端交互均交由 GPT 实现**。
> - **版本四大模块**：
>   1. **P2-1：洞府器房（装备淬炼 `+1 ~ +9` 强化 + 词条洗练/双词条解锁与锁定）**；
>   2. **P2-2：宗门藏宝阁（`宗门贡献` 周限购商城）+ 每周镇宗妖兽异步共讨（共享血条 + 飞书分红）**；
>   3. **P2-3：中/高级炼丹师进阶考核（新增 60 道趣味进阶化学题）+ 2 种消耗 `混沌仙晶` 的天品仙丹**；
>   4. **P1.5 顺手微调**：`SecretRealmPanel` 切页签/刷新加载态消闪 + 13–14 阶天品掉落播报与回收价对齐。

---

## 第一部分：P2-1 洞府器房（装备淬炼 & 词条洗练）

### 1.1 核心数值规则（零碎装、保底祝福、真材实料）

所有强化与词条状态均保存在既有 `player_items.extra_data` JSONB 中，**100% 向后兼容旧装备**，结构扩展为：
```json
{
  "affixes": [
    { "code": "chaos_atk", "name": "混沌", "stat": "atk", "value": 28 }
  ],
  "enhanceLevel": 6,
  "enhanceBlessing": 0,
  "pendingAffixes": null
}
```

#### A. 装备淬炼强化（`+0 → +9`）
- **属性加成公式（集成进 `PlayerStatCalculator.java`）**：
  - 每件已穿戴装备的每项非零 `baseStats[field]` 按淬炼等级放大：
    $$\text{enhancedBase} = \text{base} + \max\big(\text{enhanceLevel},\; \text{round}(\text{base} \times \text{enhanceLevel} \times 0.08)\big)$$
  - 即每 `+1` 级提供 **`+8%` 基础属性**（且非零属性保底至少 `+1`），强化至 `+9` 带来 **`+72%` 基础属性**，收益清晰可见且不破坏境界大梯度！
- **强化消耗与成功率（失败绝不碎装、绝不掉级，且自动叠加「炉火祝福」保底！）**：

| 目标等级 | 基础成功率 | 失败祝福累加 | 灵石消耗（凡/灵/玄/地/天倍率：`0.5 / 0.8 / 1.0 / 1.5 / 2.2`） | 必备淬炼材料 | 里程碑效果 |
| :-: | :-: | :-: | :-: | :--- | :--- |
| `+1` | 100% | — | 40 | `妖兽内丹` ×2 | — |
| `+2` | 90% | +10% | 70 | `妖兽内丹` ×3 | — |
| `+3` | 80% | +10% | 110 | `妖兽内丹` ×4 | 装备卡片显示 `+3` 鎏金角标 |
| `+4` | 70% | +10% | 180 | `雷击桃木` ×2 | — |
| `+5` | 60% | +10% | 260 | `雷击桃木` ×3 | — |
| `+6` | 50% | +10% | 380 | `太虚星砂` ×2 | **地品 / 天品装备自动解锁第 2 条词条槽位**（立刻从词条池无重复随机 1 条新词条！） |
| `+7` | 42% | +12% | 550 | `太虚星砂` ×3 | — |
| `+8` | 34% | +12% | 780 | `太虚星砂` ×3 + **`混沌仙晶` ×1** | — |
| `+9` | 26% | +12% | 1,100 | `太虚星砂` ×4 + **`混沌仙晶` ×2** | 满级神兵光效边框 `+9` + 全服播报 |

> 说明：实际成功率 = `min(100%, baseRate + enhanceBlessing)`；成功时 `enhanceLevel + 1` 且 `enhanceBlessing` 归零；失败时仅消耗材料与灵石，`enhanceLevel` 不降并累加 `enhanceBlessing`，确保绝不出现无限连败！

#### B. 装备词条洗练（`Reforge`，预览对比绝不手滑毁神装）
- **新增核心材料 `mat_reforge_stone`（洗练灵石，玄品）**：
  - 产出渠道：① 宗门藏宝阁兑换（每周限 5）；② 每周镇宗妖兽破魔分红（×2）；③ 炼化回收 **地品 / 天品** 装备时额外赠 `1 / 2` 枚；④ 秘境 BOSS（紫霄雷宫起）25% 概率额外掉 1 枚。
- **洗练消耗**：
  - 凡/灵/玄品：`洗练灵石` ×1 + `60` 灵石；
  - 地品：`洗练灵石` ×2 + `180` 灵石；
  - 天品：`洗练灵石` ×2 + `混沌仙晶` ×1 + `350` 灵石；
  - **锁定 1 条心仪词条**（仅 2 词条装备可选 `lockIndex: 0 | 1`）：额外消耗 **`洗练灵石` ×1**，仅重随未锁定的另一条词条（不与锁定词条重复）。
- **两段式防误操作确认**：
  - `POST /api/forge/reforge` 扣除费用并生成新词条暂存于 `extra_data.pendingAffixes`，返回新旧属性对比；
  - 玩家确认调用 `POST /api/forge/reforge/confirm` `{ itemId, accept: true | false }`：选 `true` 覆写 `affixes` 并若已穿戴立即 `PlayerStatCalculator.recalculate`，选 `false` 放弃新词条并清空 `pendingAffixes`。
- **回收 & 坊市联动**：
  - `EquipmentRecycleValue`：回收已强化装备时，额外返还 `enhanceLevel * 30` 灵石；回收地品/天品装备额外发放 `1 / 2` 枚 `mat_reforge_stone`；
  - `MarketPanel.vue` & `InventoryPanel.vue`：装备图标右上/右下统一显示 `+N` 强化角标，详卡展示「基础属性 + 淬炼加成 + 全部词条」。

### 1.2 器房 REST API（`com.wangchen.forge`）
- `GET /api/forge/info`：返回玩家所有可淬炼装备（含 `EQUIPPED` 与 `BAG`，排除坊市寄售中 `LISTED`）、当前 `洗练灵石`/`内丹`/`雷击木`/`星砂`/`仙晶` 持有量、每件装备下一级淬炼预览与费用；
- `POST /api/forge/enhance` `{ itemId }`：执行淬炼（持有玩家行锁 + 物品行锁，不在战斗/渡劫/秘境中），返回成败、新等级、新祝福值、新属性与流水落库；
- `POST /api/forge/reforge` `{ itemId, lockIndex? }`：执行词条洗练并暂存 `pendingAffixes`；
- `POST /api/forge/reforge/confirm` `{ itemId, accept }`：应用或放弃暂存词条。

### 1.3 洞府器房前端交互（`ForgeChamberModal.vue`）
- **双入口**：
  1. `/idle` 洞府场景右侧与 `炼丹炉` 并排放置 **「洞府器房」** 按钮（使用新图标 `icon_forge_anvil.png`）；
  2. `/bag` 装备详情弹窗内新增快捷按钮 **`前往器房淬炼 →`**（自动定位选中该装备）。
- **弹窗视觉与交互**：
  - 顶部横幅采用新场景 `scene-forge-chamber.webp` + 左侧 `npc_fire_forger.png`（赤炎铸师·炎无极）评语（随强化结果动态切换台词，如「地火正旺，此兵可再进一步！」）；
  - 左侧/上方紧凑装备列表（标注 `在身` 与 `+N`），右侧双 Tab：**`淬炼强化`** 与 **`词条洗练`**；
  - 淬炼点击瞬间触发 `vfx_forge_hammer_strike.png` → 按结果播放 `vfx_forge_success_aura.png`（成功金光）或 `vfx_forge_fail_smoke.png`（失败青雾 + 祝福 `+10%` 提示）；洗练播放 `vfx_reforge_stars.png` 并弹出并排「原词条 vs 新词条」保留/替换双按钮。

---

## 第二部分：P2-2 宗门藏宝阁 & 每周镇宗妖兽共讨

### 2.1 宗门贡献双账本升级（兼容老数据）
- `V10` 为 `sect_members` 新增 `lifetime_contribution INT NOT NULL DEFAULT 0`（迁移时自动回填 `SET lifetime_contribution = contribution`）：
  - `contribution` 作为**可消费贡献余额**（用于藏宝阁兑换）；
  - `lifetime_contribution` 作为**历史累计贡献**（保留宗门成员榜荣誉排名，花贡献不影响历史功勋！）。

### 2.2 宗门藏宝阁（`sect_shop.json` + 周限购）
- 每周一 00:00（`Asia/Shanghai`）按自然周 `week_key`（如 `2026-W51`）自动重置限购；
- 宗门灵脉等级越高，解锁珍品越多（全宗共享解锁进度）：

| 所需灵脉 | 物品名 | `itemCode` | 数量 | 消耗贡献 | 每周限购 |
| :-: | :--- | :--- | :-: | :-: | :-: |
| 1 级 | 洗练灵石 | `mat_reforge_stone` | 1 | 35 | 5 |
| 1 级 | 秘境古钥 | `token_secret_key` | 1 | 80 | 2 |
| 1 级 | 锻骨血参丹 | `elixir_perm_hp` | 1 | 90 | 1 |
| 2 级 | 引雷避劫符 | `item_lightning_talisman` | 1 | 100 | 2 |
| 2 级 | 拓脉聚元丹 | `elixir_perm_mp` | 1 | 90 | 1 |
| 3 级 | 紫霄雷宫玉钥 | `token_key_thunder_palace` | 1 | 160 | 2 |
| 3 级 | 九转还魂露 | `elixir_revive_dew` | 1 | 140 | 2 |
| 4 级 | 赤炎龙墟赤钥 | `token_key_dragon_ruin` | 1 | 260 | 1 |
| 4 级 | 替劫灵偶 | `item_substitute_doll` | 1 | 420 | 1 |
| 5 级 | 混沌仙门金钥 | `token_key_chaos_gate` | 1 | 400 | 1 |
| 5 级 | 混沌仙晶 | `mat_chaos_crystal` | 1 | 320 | 2 |

### 2.3 每周镇宗妖兽共讨（异步共享血条，适配小圈子）
- **刷新与定阶**：每座宗门每个自然周（`week_key`）首次查看时懒加载生成 1 只本周镇宗魔兽（存于 `sect_weekly_bosses`）：
  - 灵脉 `1–2` 级：**噬脉玄虎**（`sect_boss_vein_tiger`，立绘 `actors/sect_boss_vein_tiger.png`，共享总血量 `12,000`，攻 `55` / 防 `24`）；
  - 灵脉 `3–5` 级：**九幽镇岳魔猿**（`sect_boss_nether_ape`，立绘 `actors/sect_boss_nether_ape.png`，共享总血量 `45,000`，攻 `190` / 防 `95`）。
- **出剑规则（轻松高频、零劝退）**：
  - 每名入宗成员**每天可共讨 2 次**（0 精力消耗，不进入硬核死亡，宗门护阵全程护体）；
  - 点击「出剑共讨」后由后端基于玩家当前面板、已装配 4 槽神通与灵根特质，**自动演武 5 回合快战**并返回精炼 5 回合战报日志 + 本次总伤害（支持手动一键播放快战战报演出，无须凑齐同时在线！）；
  - 每次出剑实时原子扣减 `sect_weekly_bosses.current_hp`（最低至 `0`），立即发放保底出剑奖励：**宗门贡献 `+30`** + 灵石（`35` / `110`）+ 修为（`120` / `600`）；
  - **击破分红**：当 `current_hp` 归零（标记 `defeated_at = NOW()`），向本周所有贡献伤害 `> 0` 的宗门成员通过 **山门飞书（`MailService`）** 自动发放击破宝箱：
    - 普惠分红：`宗门贡献 +120`（直接加账）+ 附件 `洗练灵石 ×2` + 灵石（`200` / `600`），宗门资金同步 `+300`；
    - 本周伤害前 3 名追加飞书奖励：`第 1 名 雷击桃木/太虚星砂 ×3 + 洗练灵石 ×2`、`第 2–3 名 洗练灵石 ×1`；
    - 宗门传音自动播报：「【镇宗捷报】同门齐心诛灭本周镇宗魔兽【xxx】，破魔分红已飞书送达！」

### 2.4 宗门页面紧凑布局扩展（`SectPanel.vue`）
- 保持 `v0.2.5` 紧凑单屏风，在「我的宗门」内部切换 4 个轻量分段 Tab：
  - `宗门总览`（既有灵脉/每日供奉/公告）
  - **`藏宝阁`**（新图标 `icon_sect_treasury.png`，展示当前可用贡献余额 + 11 格双列紧凑卡片，按灵脉解锁态灰显/可兑）
  - **`镇宗妖兽`**（新图标 `icon_sect_boss_horn.png`，顶部共享血条 + BOSS 立绘 + 本周剩余时间 + `出剑共讨（今日余 X/2）` 按钮 + 本周同门伤害榜 Top 10 + 5 回合战报回放框）
  - `同门名录`（既有成员/审批管理，补充显示 `累计功勋`）。

---

## 第三部分：P2-3 中/高级炼丹师进阶 & 混沌天品仙丹

### 3.1 炼丹师三阶体系（扩展 `AlchemyExamService` & `AlchemyService`）

| 阶位代码 | 展示称号 | 报考前提 | 考核内容（限时 10 分钟，80 分及格） | 专属炼丹加成 | 徽章图标 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `JUNIOR_ALCHEMIST` | 初级炼丹师 | 任意境界 | 现有初级题库（5 基础 + 5 方程式） | 解锁开炉炼丹 | `icon_badge_alchemist_jr.png` |
| **`INTERMEDIATE_ALCHEMIST`** | **中级炼丹师** | 已获初级 + **筑基初期（5阶）** | **新增中级 30 题库**（离子反应/氧化还原/有机基础 15 + 进阶方程式 15，抽 5+5） | 成丹率 **`+5%`** · 暴击 **`+4%`** · 开炉灵石 **`-15%`** · 解锁 `太初仙元露` | `icon_badge_alchemist_mid.png` |
| **`SENIOR_ALCHEMIST`** | **高级炼丹师** | 已获中级 + **元婴初期（10阶）** | **新增高级 30 题库**（化学平衡/电化学/物质结构 15 + 复杂氧化还原/有机配平 15，抽 5+5） | 成丹率 **`+10%`** · 暴击 **`+8%`** · 开炉灵石 **`-25%`** · 解锁 `混沌造化丹` | `icon_badge_alchemist_sr.png` |

- 宗门身份展示（`sectIdentity.ts`）与天骄榜同步按新阶位展示 `初级 / 中级 / 高级炼丹师`；
- `AlchemyService` 成丹率计算：`min(98, recipe.successPercent + vein * 2 + rankSuccessBonus)`；开炉灵石计算：`Math.max(1, Math.round(recipe.spiritStones * (1 - rankFeeDiscount)))`。

### 3.2 新增 2 张消耗 `混沌仙晶` 的天品仙丹方（`items.json` + `recipes.json`）

1. **`elixir_raid_immortal_tea`（太初仙元露，天品）**：
   - **定位**：高难秘境 & 终局妖兽救场神丹（`usableInBattle: true, usableInRaid: true`，单场限用 1 次，CD 3）；
   - **效果**：立即回复 `50% maxHp` + `50% maxMp`，并赋予自身 2 回合攻击 `+25%` + 减伤 `+20%`；
   - **丹方 `recipe_raid_immortal_tea`**：需 **`中级炼丹师`** + 境界 10 阶，灵石 `360`，成功率 `68%`，暴击 `10%`，三材：`mat_chaos_crystal ×1 + mat_thunder_wood ×3 + mat_spirit_dew ×5`。
2. **`elixir_chaos_all_stat`（混沌造化丹，天品）**：
   - **定位**：终局全属性永久丹（`PERMANENT_STAT`，终生限服 **5 颗**，可在 `/bag` 直接服用并在修士命簿「丹药淬体」展示 `0/5` 进度，总服丹上限相应由 `50` 升至 `55` 颗）；
   - **效果**：每颗永久 **`气血 +80 · 灵力 +60 · 攻击 +12 · 防御 +10 · 身法 +4`**（满 5 颗共 `+400 血 / +300 灵 / +60 攻 / +50 防 / +20 身法`）；
   - **丹方 `recipe_chaos_all_stat`**：需 **`高级炼丹师`** + 境界 13 阶，灵石 `680`，成功率 `60%`，暴击 `8%`，三材：`mat_chaos_crystal ×2 + mat_dragon_marrow ×2 + mat_star_sand ×4`。

---

## 第四部分：P1.5 顺手合入微调（零风险收尾）

1. **`web/src/components/SecretRealmPanel.vue` & `web/src/stores/raid.ts`**：
   - 给 `<img class="guardian">` 补 `:key="boss.code"`，并在 `onMounted` 预加载 4 张 BOSS 图与 4 张秘境场景图，消除切页签瞬间的旧立绘闪影；
   - `raid` store 新增 `loaded` 标记，首屏加载前钥匙数兜底读 `player.player?.items`，营帐/大厅区域先显示轻量加载提示，消除直接刷新 `/secret` 瞬间的 `×0` 与误闪。
2. **`monsters.json` & `items.json` 数值一致性**：
   - 为 `monster_celestial_puppet`（`token_key_chaos_gate`、`equip_celestial_ring`）与 `monster_void_phoenix`（`equip_phoenix_cloak`、`book_nine_heavens`）补上 `broadcast: true`；
   - 将 `equip_chaos_bell`、`equip_celestial_ring` 的基础回收灵石统一为 `800`（与同阶天品 `equip_chaos_lotus_lamp` / `equip_nine_heavens_sword` 对齐）。

---

## 第五部分：数据库迁移设计（Flyway `V10__v040_forge_sect_weekly_alchemy.sql`）

```sql
-- 1. 宗门成员新增历史累计功勋（保留荣誉排名，contribution 作为藏宝阁可消费余额）
ALTER TABLE sect_members
    ADD COLUMN lifetime_contribution INT NOT NULL DEFAULT 0;
UPDATE sect_members SET lifetime_contribution = contribution;

-- 2. 宗门藏宝阁周限购记录
CREATE TABLE sect_shop_purchases (
    sect_id BIGINT NOT NULL REFERENCES sects(id) ON DELETE CASCADE,
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    week_key VARCHAR(12) NOT NULL,                 -- 如 2026-W51（Asia/Shanghai ISO 周）
    goods_code VARCHAR(48) NOT NULL,
    bought_count INT NOT NULL DEFAULT 0 CHECK (bought_count >= 0),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (player_id, week_key, goods_code)
);

-- 3. 每周镇宗妖兽共享血条实例
CREATE TABLE sect_weekly_bosses (
    id BIGSERIAL PRIMARY KEY,
    sect_id BIGINT NOT NULL REFERENCES sects(id) ON DELETE CASCADE,
    week_key VARCHAR(12) NOT NULL,
    boss_code VARCHAR(48) NOT NULL,
    boss_name VARCHAR(64) NOT NULL,
    max_hp BIGINT NOT NULL,
    current_hp BIGINT NOT NULL CHECK (current_hp >= 0),
    defeated_at TIMESTAMPTZ,
    reward_distributed BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (sect_id, week_key)
);

-- 4. 镇宗妖兽出剑与伤害累计记录
CREATE TABLE sect_boss_attempts (
    id BIGSERIAL PRIMARY KEY,
    weekly_boss_id BIGINT NOT NULL REFERENCES sect_weekly_bosses(id) ON DELETE CASCADE,
    sect_id BIGINT NOT NULL REFERENCES sects(id) ON DELETE CASCADE,
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    attempt_date DATE NOT NULL,                    -- 北京时区自然日，每天限 2 次
    damage BIGINT NOT NULL CHECK (damage >= 0),
    battle_log JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_sect_boss_attempts_daily ON sect_boss_attempts (player_id, attempt_date);
CREATE INDEX idx_sect_boss_attempts_rank ON sect_boss_attempts (weekly_boss_id, player_id);

-- 5. 器房淬炼与洗练审计流水
CREATE TABLE item_forge_logs (
    id BIGSERIAL PRIMARY KEY,
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    player_item_id BIGINT NOT NULL,
    item_code VARCHAR(48) NOT NULL,
    action_type VARCHAR(16) NOT NULL CHECK (action_type IN ('ENHANCE', 'REFORGE_ROLL', 'REFORGE_APPLY')),
    success BOOLEAN NOT NULL,
    before_level INT NOT NULL DEFAULT 0,
    after_level INT NOT NULL DEFAULT 0,
    delta_stones BIGINT NOT NULL DEFAULT 0,
    detail_json JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_item_forge_logs_player ON item_forge_logs (player_id, created_at DESC);

-- 6. 炼丹师考核表增加报考等级字段（兼容旧记录默认 JUNIOR_ALCHEMIST）
ALTER TABLE alchemy_exams
    ADD COLUMN target_rank VARCHAR(32) NOT NULL DEFAULT 'JUNIOR_ALCHEMIST';
```

---

## 第六部分：Google Flow 视觉素材清单（仅需 **4 张图**，严格 `x1` 逐张生成 → 产出 **15 份新资产**）

> **素材落地状态：全部 15 份新资产已通过 Google Flow（严格 `x1` 逐张生图）生成、切图抠底并逐一暗底验图完毕，均已就位在 `web/public/assets/`，工程实现直接引用即可！**
> - 新场景：`1280×720` WebP（1 张）；镇宗妖兽：`256×256` 透明 RGBA PNG（2 张）；系统/物品/徽章图标：`128×128` 透明 RGBA PNG（8 枚）；淬炼/洗练特效：`256×256` 透明 RGBA PNG（4 枚）。

| 编号 | 规格与背景 | 落地文件 (`web/public/assets/`) | 视觉内容与 Flow Prompt 蓝本 |
| :-: | :--- | :--- | :--- |
| **S1** | 16:9 场景<br>→ `1280×720` WebP | `scenes/scene-forge-chamber.webp`（洞府器房） | `16-bit pixel art landscape, ancient Chinese xianxia artifact forging chamber inside a volcanic spirit cave, glowing crimson spirit furnace, heavy black-iron anvil with golden Daoist runes, floating glowing jade sword being tempered, warm molten embers against dark jade stone walls, crisp retro RPG background, wide 16:9, no characters, no text, no UI` |
| **B1** | `1×2` 妖兽图集<br>纯白 `#FFFFFF` 底<br>→ 2 张 `256×256` RGBA PNG | 1. `actors/sect_boss_vein_tiger.png`（噬脉玄虎）<br>2. `actors/sect_boss_nether_ape.png`（九幽镇岳魔猿） | 左：凶猛青墨色古雷纹妖虎，周身缠绕青蓝灵脉晶簇与电弧；<br>右：威压十足的紫金重铠巨魔猿，双拳缠绕黑金铁链与暗紫幽焰 |
| **I1** | `2×4` 图标图集<br>纯白 `#FFFFFF` 底<br>→ 8 枚 `128×128` RGBA PNG | 上排：`icon_forge_anvil.png`、`icon_mat_reforge_stone.png`、`icon_badge_alchemist_mid.png`、`icon_badge_alchemist_sr.png`<br>下排：`icon_elixir_chaos_all_stat.png`、`icon_elixir_raid_immortal_tea.png`、`icon_sect_treasury.png`、`icon_sect_boss_horn.png` | 上排：1) 符文玄铁铸砧配赤火铁锤、2) 五彩流光棱面洗练灵石、3) 鎏银青焰中级炼丹师徽章、4) 紫金九鼎高级炼丹师宗师徽章；<br>下排：5) 紫金太极星芒混沌造化丹、6) 翡翠琉璃金盏太初仙元露、7) 鎏金青玉宗门藏宝匣、8) 赤金兽纹镇宗共讨战鼓 |
| **V1** | `1×4` 特效条<br>纯黑 `#000000` 底<br>→ 4 枚 `256×256` RGBA PNG | 1. `vfx/vfx_forge_hammer_strike.png`<br>2. `vfx/vfx_forge_success_aura.png`<br>3. `vfx/vfx_forge_fail_smoke.png`<br>4. `vfx/vfx_reforge_stars.png` | 1) 炽热赤金锻造火花四溅冲击；2) 辉煌金色神兵大成八卦法阵光柱；3) 柔和青灰色散逸炉烟灵雾；4) 紫青璀璨星纹旋转重铸法阵 |

---

## 第七部分：本地检查、测试服务器容器化部署与验收标准（遵循 `AGENTS.md`）

> 本仓库已新增 [AGENTS.md](../AGENTS.md) 与本地未跟踪的 `.local/test-server.md`。**GPT 完成 `v0.4.0`（P2）编码后，除本地测试构建外，必须严格按 `AGENTS.md` 在指定测试服务器完成 Docker Compose 容器化部署与全链路实测。**

### 7.1 本地前置校验（推送/部署前必跑）
1. **后端**：`mvn test` 全绿（覆盖淬炼保底祝福/不掉级/`+6` 解锁双词条/洗练预览与锁定/穿戴重算、宗门藏宝阁灵脉门槛与周限购、镇宗妖兽每日 2 次限制/共享血条扣减/击破飞书分红、中高级炼丹师考核门槛与开炉折扣/成功率加成）；
2. **前端**：`npm --prefix web run api:check`、`npm --prefix web run test:combat`、`npm --prefix web run build` 全绿；桌面 `1440×900` 与手机 `390×844` 零横向溢出。

### 7.2 测试环境编排与 `DATABASE_URL` 适配规范
1. **新增独立测试编排文件 `docker-compose.test.yml`**（严禁破坏既有 `docker-compose.yml`）：
   - 独立项目名：`name: wangchen-continent-test`（部署命令统一 `-p wangchen-continent-test`）；
   - **禁止创建 PostgreSQL / Redis 容器**，移除 `postgres` 服务、相关 `depends_on` 与数据卷声明；
   - **双网络隔离**：`server` 同时加入已有外部网络 `1panel-network`（`external: true`，用于服务名访问 `panel-postgresql:5432` 与 `panel-redis:6379`）与项目内部网络（供 `web` 容器 Nginx 代理 `server:8080` 的 `/api` 与 `/ws`）；禁止跨容器使用 `localhost`/`127.0.0.1`/固定 IP；
   - **凭据注入与安全映射**：`server` 通过 `env_file: [/etc/project-test/services.env]` 注入环境变量，并在后端启动配置（如 Spring `EnvironmentPostProcessor` / 配置类或安全启动脚本）支持自动解析 `DATABASE_URL`（`postgresql://...` → `jdbc:postgresql://panel-postgresql:5432/project_test` + 用户名密码）映射为 `SPRING_DATASOURCE_*`，**严禁硬编码密码或在日志/终端输出任何明文凭据**；
   - 配置 `restart: unless-stopped`、保留 `server`（`/actuator/health`）与 `web`（`/healthz`）健康检查、分配不冲突的宿主机 `WEB_PORT` 并配置匹配的 `CORS_ALLOWED_ORIGINS`；
   - 如后续引入 Redis，必须接入 `panel-redis:6379`（DB `0`、Username `project_test`、键前缀 `project_test:`）。

### 7.3 远程测试服务器部署与实测步骤
1. 读取本地未跟踪文件 `.local/test-server.md` 获取免密 SSH 连接方式（端口 `2222`），**严禁把 SSH token 或任何数据库/Redis 密码写入代码、Git、报告或日志**；
2. 远端先执行 `sudo /etc/project-test/check` 确认 PostgreSQL 与 Redis 连通正常；
3. 将代码同步到独立服务器部署目录（如 `/opt/wangchen-continent-test`），开启 BuildKit（`DOCKER_BUILDKIT=1`）使用 `docker-compose.test.yml` 构建镜像并启动（Flyway 自动校验并执行至 `V10__v040_forge_sect_weekly_alchemy.sql`，禁止修改已执行迁移脚本）；
4. **严禁破坏性操作**：禁止 `docker compose down -v`、`docker volume rm`、`docker system prune --volumes`、`DROP DATABASE` 或影响同机其他容器；
5. 等待 `server` 与 `web` 均进入 `healthy` 后，执行远程全链路 + P2 专项回归测试：
   - `/healthz`、首页加载、静态资源（含全部 15 份新素材）；
   - `/actuator/health`、`/api/...` 与 `/ws/game` 代理连通；
   - PostgreSQL `project_test` 库 Flyway `V10` 校验与读写验证；
   - P2 核心业务实测：洞府器房淬炼（`+1~+6` 与洗练预览确认）、宗门藏宝阁兑换与镇宗妖兽出剑扣血、中/高级炼丹师考核与混沌丹方、`SecretRealmPanel` 切页签/刷新无闪影。
6. **标准化脱敏汇报**：完成后必须按 `AGENTS.md` 输出 **访问地址 / 部署目录与项目名 / 容器状态 / 全链路与 P2 专项测试结果** 4 项摘要（严格不含任何 token 或密码）。
