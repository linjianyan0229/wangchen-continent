# 《望尘大陆》v1.0.0 执行文档（供 GPT / Codex / Claude 逐步施工）

> **用途**：本文件是 [V100_REALM_DUNGEON_EXPANSION_PLAN.md](V100_REALM_DUNGEON_EXPANSION_PLAN.md) 的**直接可执行工程施工手册**。按 Phase 0 → Phase 7 顺序施工，每一步均有精确文件路径、可直接落地的 JSON/SQL/TS 片段、踩坑警示与验证命令。
>
> **基线**：`v0.9.0`（Flyway `V14`、`15` 阶境界、`10` 地区、`4` 秘境、`121` 物品、`42` 丹方、`287` 本地素材 / `268` 条 CDN 映射）。
> **目标**：`v1.0.0`（Flyway `V15`、`24` 阶境界、`13` 地区、`7` 秘境、`3` 座单人副本、`127` 物品、`305` 本地素材 / `286` 条 CDN 映射、`1-2` 试炼场所回血/回灵丹微调、高难突破与天劫增强）。

---

## 0. 执行前硬性约束与环境约定

1. **禁止改动已执行的 Flyway 迁移（`V1` ~ `V14`）**，仅允许新增 `V15__v100_solo_dungeons.sql`。
2. **禁止删除或重命名 `web/public/assets/` 既有 287 个文件**，只允许**新增** 18 个文件（总数 `305`）。
3. **本机测试数据库**：遵循 [AGENTS.md](../AGENTS.md) §0.2，统一连接本机 PostgreSQL 18 `127.0.0.1:5432`（`wangchen` / `wangchen_test`），静默加载 `.local/local-db.env`；严禁打印明文密码或操作 `postgres` 系统库。
4. **CDN URL 禁令**：123 云盘直链末尾含 `==.png` / `==.webp`，必须原样写入 `CDN_ASSETS`，**禁止二次 `encodeURIComponent`**。
5. **收口要求**：全部改动与测试通过后，**必须**按 [AGENTS.md](../AGENTS.md) §4.3 在远程测试服务器完成 Docker Compose 容器化构建、部署、健康检查与 4 项脱敏汇报。
6. **开工前先做 1 次基线备份**：在 1Panel 或本机备份测试库，记录测试服务器当前运行的镜像标签以便回退。

---

## Phase 1：同步 18 份新素材与 CDN 映射

### 1.1 拷贝本地回退源（必做，单测与 `test:assets` 均依赖）

在仓库根目录执行（源目录为已质检完毕的 `.local/cdn-asscet/`）：

```powershell
foreach ($sub in 'actors', 'icons', 'scenes') {
    Copy-Item -Path ".\.local\cdn-asscet\$sub\*" -Destination ".\web\public\assets\$sub\" -Force
}
# 可选：同步合并至历史汇总目录 .local/cdn-assets/
foreach ($sub in 'actors', 'icons', 'scenes') {
    Copy-Item -Path ".\.local\cdn-asscet\$sub\*" -Destination ".\.local\cdn-assets\$sub\" -Force
}
```

核验文件数：`(Get-ChildItem .\web\public\assets -Recurse -File).Count` 必须等于 **`305`**（`actors=31, icons=169, npcs=6, scenes=16, vfx=64, video=11`）。

### 1.2 追加 18 条映射至 `web/src/utils/cdnAssets.ts`

在 `CDN_ASSETS` 对象末尾追加（不要改动既有 268 条）：

```ts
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

### 1.3 ⚠️ 同步更新 `web/scripts/assets.test.mjs`（高频踩坑点）

`web/scripts/assets.test.mjs` 会直接解析 `docs/ASSET_RENAME_GUIDE.md`、`docs/CDN_FALLBACK_GUIDE.md` 并硬断言文件数量。**二选一**：
- **推荐**：保持 `docs/ASSET_RENAME_GUIDE.md`（287 条历史）和 `docs/CDN_FALLBACK_GUIDE.md`（268 条历史）不动；在 `web/scripts/assets.test.mjs` 中额外读取 `docs/V100_REALM_DUNGEON_EXPANSION_PLAN.md` 的 §7.2 表格（`18` 条），将断言调整为：
  - 总文件数：`287 + 18 = 305`
  - CDN 映射数：`268 + 18 = 286`
  - 分目录计数：`{ icons: 169, actors: 31, vfx: 64, npcs: 6, scenes: 16 }`
  - 仅本地数量：`19`（8 场景 + 11 视频不变）

---

## Phase 2：数据库迁移 `V15__v100_solo_dungeons.sql`

新建文件 `server/src/main/resources/db/migration/V15__v100_solo_dungeons.sql`：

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

---

## Phase 3：更新静态配置 `server/src/main/resources/game-data/*.json`

> **顺序约束**：先写 `items.json`（引入新钥匙与新丹药 code）与 `realms.json`（引入 16~24 阶），再写 `regions.json` / `bosses.json` / `monsters.json` / `solo_dungeons.json`，确保 `GameDataRegistry` 启动校验一次通过。

### 3.1 `items.json` — 数组末尾追加 6 件物品（`121 → 127`）

```json
[
  {
    "code": "token_key_nether_abyss",
    "name": "九幽冥令",
    "category": "TOKEN",
    "rarity": "EPIC",
    "requiredRealmOrder": 15,
    "icon": "九幽冥令.png",
    "description": "刻有幽冥鬼纹的黑曜石令牌，开启组队秘境【九幽冥渊】所需信物。",
    "usableInBattle": false
  },
  {
    "code": "token_key_jade_palace",
    "name": "瑶池仙符",
    "category": "TOKEN",
    "rarity": "LEGENDARY",
    "requiredRealmOrder": 18,
    "icon": "瑶池仙符.png",
    "description": "云纹翡翠仙符，开启组队秘境【瑶池仙宫】所需信物。",
    "usableInBattle": false
  },
  {
    "code": "token_key_primordial_hall",
    "name": "鸿蒙星印",
    "category": "TOKEN",
    "rarity": "LEGENDARY",
    "requiredRealmOrder": 21,
    "icon": "鸿蒙星印.png",
    "description": "紫金星辰古印，开启组队秘境【鸿蒙星殿】所需信物。",
    "usableInBattle": false
  },
  {
    "code": "elixir_dujie_ascend",
    "name": "太乙渡仙丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "requiredRealmOrder": 15,
    "icon": "太乙渡仙丹.png",
    "description": "渡劫至大乘期破境丹，成功率+24%（受境界上限约束），叩关天劫开场获最大气血25%护盾。",
    "usableInBattle": false,
    "breakthroughBonus": 0.24,
    "breakthroughTier": 6,
    "useEffect": {
      "type": "BREAKTHROUGH_RATE_BONUS",
      "value": 0.24,
      "shieldMaxHpRatio": 0.25
    }
  },
  {
    "code": "elixir_feisheng_supreme",
    "name": "鸿蒙飞升丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "requiredRealmOrder": 20,
    "icon": "鸿蒙飞升丹.png",
    "description": "大乘至飞升期破境丹，成功率+28%（受境界上限约束），叩关天劫开场获最大气血30%护盾。",
    "usableInBattle": false,
    "breakthroughBonus": 0.28,
    "breakthroughTier": 7,
    "useEffect": {
      "type": "BREAKTHROUGH_RATE_BONUS",
      "value": 0.28,
      "shieldMaxHpRatio": 0.3
    }
  },
  {
    "code": "token_solo_trial_pass",
    "name": "孤星试炼令",
    "category": "TOKEN",
    "rarity": "RARE",
    "requiredRealmOrder": 5,
    "icon": "孤星试炼令.png",
    "description": "单人副本额外挑战令牌，可为指定单人副本当日挑战次数加 1（每本每日最多额外 3 次）。",
    "usableInBattle": false
  }
]
```

### 3.2 `realms.json` — 调整 `1~15` 阶并追加 `16~24` 阶（`15 → 24`）

按 [V100_REALM_DUNGEON_EXPANSION_PLAN.md](V100_REALM_DUNGEON_EXPANSION_PLAN.md) §1.2 与 §2.2 完整更新。关键变更点：
- **原 `1~14` 阶**：保持 `baseStats` 与 `tribulation.name` 不变，更新 `expRequired`、`breakthroughRate`、`breakthroughStones`、`pillBonusCap`、`failureExpLossRatio`；强化 5 关天劫 `totalWaves`、`baseDamage`、`increment`、`pillBonusCap`（`LIANQI_4` 4 波/105/0.18、`ZHUJI_2` 6 波/175/0.18、`JINDAN_3` 7 波/430/0.19、`YUANYING_3` 9 波/920/0.19、`HUASHEN_2` 9 波/1660/0.21）。
- **原 `15` 阶 `DUJIE_1`**：`expRequired: 1150000, breakthroughRate: 0.20, breakthroughStones: 9500, pillBonusCap: 0.26, failureExpLossRatio: 0.26`（`baseStats` 不变）。
- **新增 `16~24` 阶**：直接追加以下 JSON 数组元素：

```json
[
  {
    "code": "DUJIE_2",
    "name": "渡劫中期",
    "order": 16,
    "expRequired": 1750000,
    "breakthroughRate": 0.18,
    "breakthroughStones": 13500,
    "pillBonusCap": 0.25,
    "failureExpLossRatio": 0.28,
    "baseStats": { "maxHp": 12600, "maxMp": 9100, "atk": 1230, "def": 870, "spd": 126 }
  },
  {
    "code": "DUJIE_3",
    "name": "渡劫后期",
    "order": 17,
    "expRequired": 2650000,
    "breakthroughRate": 0.15,
    "breakthroughStones": 19000,
    "pillBonusCap": 0.22,
    "failureExpLossRatio": 0.3,
    "tribulation": {
      "name": "九道红莲业火劫",
      "totalWaves": 9,
      "baseDamage": 3400,
      "increment": 0.2,
      "pillBonusCap": 0.22
    },
    "baseStats": { "maxHp": 16900, "maxMp": 12200, "atk": 1610, "def": 1140, "spd": 141 }
  },
  {
    "code": "DACHENG_1",
    "name": "大乘初期",
    "order": 18,
    "expRequired": 3950000,
    "breakthroughRate": 0.16,
    "breakthroughStones": 26000,
    "pillBonusCap": 0.24,
    "failureExpLossRatio": 0.28,
    "baseStats": { "maxHp": 22800, "maxMp": 16500, "atk": 2120, "def": 1500, "spd": 157 }
  },
  {
    "code": "DACHENG_2",
    "name": "大乘中期",
    "order": 19,
    "expRequired": 5800000,
    "breakthroughRate": 0.14,
    "breakthroughStones": 35000,
    "pillBonusCap": 0.22,
    "failureExpLossRatio": 0.3,
    "baseStats": { "maxHp": 30600, "maxMp": 22100, "atk": 2780, "def": 1970, "spd": 174 }
  },
  {
    "code": "DACHENG_3",
    "name": "大乘后期",
    "order": 20,
    "expRequired": 8500000,
    "breakthroughRate": 0.11,
    "breakthroughStones": 48000,
    "pillBonusCap": 0.2,
    "failureExpLossRatio": 0.32,
    "tribulation": {
      "name": "十二道混沌灭世劫",
      "totalWaves": 12,
      "baseDamage": 7800,
      "increment": 0.22,
      "pillBonusCap": 0.2
    },
    "baseStats": { "maxHp": 41000, "maxMp": 29600, "atk": 3650, "def": 2590, "spd": 192 }
  },
  {
    "code": "ZHENXIAN_1",
    "name": "真仙初期",
    "order": 21,
    "expRequired": 12500000,
    "breakthroughRate": 0.12,
    "breakthroughStones": 65000,
    "pillBonusCap": 0.22,
    "failureExpLossRatio": 0.32,
    "baseStats": { "maxHp": 55500, "maxMp": 40000, "atk": 4820, "def": 3420, "spd": 212 }
  },
  {
    "code": "ZHENXIAN_2",
    "name": "真仙圆满",
    "order": 22,
    "expRequired": 18500000,
    "breakthroughRate": 0.09,
    "breakthroughStones": 90000,
    "pillBonusCap": 0.18,
    "failureExpLossRatio": 0.35,
    "tribulation": {
      "name": "十二道紫微飞升劫",
      "totalWaves": 12,
      "baseDamage": 14500,
      "increment": 0.24,
      "pillBonusCap": 0.18
    },
    "baseStats": { "maxHp": 74500, "maxMp": 53600, "atk": 6350, "def": 4510, "spd": 233 }
  },
  {
    "code": "JINXIAN_1",
    "name": "金仙初期",
    "order": 23,
    "expRequired": 28000000,
    "breakthroughRate": 0.08,
    "breakthroughStones": 125000,
    "pillBonusCap": 0.18,
    "failureExpLossRatio": 0.35,
    "baseStats": { "maxHp": 100000, "maxMp": 72000, "atk": 8400, "def": 5960, "spd": 255 }
  },
  {
    "code": "FEISHENG_1",
    "name": "飞升仙尊",
    "order": 24,
    "expRequired": 99999999,
    "breakthroughRate": 0,
    "breakthroughStones": 0,
    "pillBonusCap": 0,
    "failureExpLossRatio": 0,
    "baseStats": { "maxHp": 135000, "maxMp": 97000, "atk": 11200, "def": 7950, "spd": 280 }
  }
]
```

### 3.3 `regions.json` — 追加 3 处 `SECRET_REALM`（`10 → 13`）

```json
[
  {
    "code": "secret_nether_abyss",
    "name": "九幽冥渊",
    "type": "SECRET_REALM",
    "requiredRealmOrder": 15,
    "idleExpPerSec": 0,
    "idleStonesPerSec": 0,
    "exploreStaminaCost": 1,
    "background": "scenes/九幽冥渊.webp",
    "teamUnlockRule": {
      "minTeamSize": 2,
      "unlockMode": "PER_RAID",
      "keyItemCode": "token_key_nether_abyss"
    },
    "description": "黄泉绝壑，幽火长燃，九幽冥帝镇守此渊。每次远征须合力破阵。"
  },
  {
    "code": "secret_jade_palace",
    "name": "瑶池仙宫",
    "type": "SECRET_REALM",
    "requiredRealmOrder": 18,
    "idleExpPerSec": 0,
    "idleStonesPerSec": 0,
    "exploreStaminaCost": 1,
    "background": "scenes/瑶池仙宫.webp",
    "teamUnlockRule": {
      "minTeamSize": 2,
      "unlockMode": "PER_RAID",
      "keyItemCode": "token_key_jade_palace"
    },
    "description": "云海玉阙，碧落仙莲盛放，瑶池玄后残魂试炼登仙者。"
  },
  {
    "code": "secret_primordial_hall",
    "name": "鸿蒙星殿",
    "type": "SECRET_REALM",
    "requiredRealmOrder": 21,
    "idleExpPerSec": 0,
    "idleStonesPerSec": 0,
    "exploreStaminaCost": 1,
    "background": "scenes/鸿蒙星殿.webp",
    "teamUnlockRule": {
      "minTeamSize": 2,
      "unlockMode": "PER_RAID",
      "keyItemCode": "token_key_primordial_hall"
    },
    "description": "太初星轮转动不息，鸿蒙太初道尊镇守飞升门前终局试炼。"
  }
]
```

### 3.4 `bosses.json` — 追加 3 位秘境首领（`4 → 7`）

```json
[
  {
    "code": "boss_nether_emperor",
    "regionCode": "secret_nether_abyss",
    "name": "九幽冥帝",
    "title": "黄泉镇狱主",
    "portrait": "actors/九幽冥帝.png",
    "recommendedRealmOrder": 15,
    "baseStats": { "maxHp": 135000, "atk": 1620, "def": 640, "spd": 124 },
    "sizeHpScale": { "2": 1.0, "3": 1.4, "4": 1.8 },
    "phases": [
      { "hpRatio": 0.7, "text": "冥河翻涌，幽火骤炽", "attackBonus": 0.12 },
      { "hpRatio": 0.35, "text": "九幽尽启，冥戟噬魂", "attackBonus": 0.25 }
    ],
    "skills": [
      { "code": "boss_nether_emperor_0", "name": "冥戟断魂", "targetType": "SINGLE", "damageMultiplier": 1.0, "telegraph": false, "vfxCode": "", "debuff": null },
      { "code": "boss_nether_emperor_1", "name": "黄泉锁魄", "targetType": "HIGHEST_ATK", "damageMultiplier": 1.15, "telegraph": false, "vfxCode": "", "debuff": { "attackReduction": 0.12, "durationRounds": 1 } },
      { "code": "boss_nether_emperor_2", "name": "九幽鬼门开", "targetType": "ALL", "damageMultiplier": 1.85, "telegraph": true, "vfxCode": "vfx_boss_chaos_annihilation", "debuff": null }
    ],
    "rewards": {
      "expRange": [55000, 75000],
      "spiritStonesRange": [7500, 10500],
      "drops": [
        { "itemCode": "mat_chaos_crystal", "chance": 1.0, "quantityRange": [2, 4] },
        { "itemCode": "mat_immortal_jade", "chance": 0.85, "quantityRange": [2, 4] },
        { "itemCode": "mat_reforge_stone", "chance": 0.45, "quantityRange": [1, 2] },
        { "itemCode": "item_lightning_talisman", "chance": 0.35, "quantityRange": [1, 2] },
        { "itemCode": "elixir_dujie_ascend", "chance": 0.14, "quantityRange": [1, 1], "broadcast": true },
        { "itemCode": "item_substitute_doll", "chance": 0.1, "quantityRange": [1, 1], "broadcast": true },
        { "itemCode": "token_key_jade_palace", "chance": 0.18, "quantityRange": [1, 1], "broadcast": true },
        { "itemCode": "equip_dao_breaker_sword", "chance": 0.08, "quantityRange": [1, 1], "broadcast": true },
        { "itemCode": "equip_immortal_aegis", "chance": 0.08, "quantityRange": [1, 1], "broadcast": true },
        { "itemCode": "equip_creation_jade_disc", "chance": 0.04, "quantityRange": [1, 1], "broadcast": true }
      ]
    }
  },
  {
    "code": "boss_jade_empress",
    "regionCode": "secret_jade_palace",
    "name": "瑶池玄后残魂",
    "title": "碧落仙仪",
    "portrait": "actors/瑶池玄后残魂.png",
    "recommendedRealmOrder": 18,
    "baseStats": { "maxHp": 310000, "atk": 3450, "def": 1380, "spd": 162 },
    "sizeHpScale": { "2": 1.0, "3": 1.4, "4": 1.8 },
    "phases": [
      { "hpRatio": 0.7, "text": "云海震荡，莲华化刃", "attackBonus": 0.12 },
      { "hpRatio": 0.35, "text": "天瀑倒悬，仙仪临世", "attackBonus": 0.25 }
    ],
    "skills": [
      { "code": "boss_jade_empress_0", "name": "碧落莲华", "targetType": "SINGLE", "damageMultiplier": 1.0, "telegraph": false, "vfxCode": "", "debuff": null },
      { "code": "boss_jade_empress_1", "name": "寒玉玄丝", "targetType": "TWO_RANDOM", "damageMultiplier": 1.15, "telegraph": false, "vfxCode": "", "debuff": { "attackReduction": 0.12, "durationRounds": 1 } },
      { "code": "boss_jade_empress_2", "name": "瑶池天瀑倾", "targetType": "ALL", "damageMultiplier": 1.85, "telegraph": true, "vfxCode": "vfx_boss_purple_tribulation", "debuff": null }
    ],
    "rewards": {
      "expRange": [160000, 220000],
      "spiritStonesRange": [18000, 26000],
      "drops": [
        { "itemCode": "mat_chaos_crystal", "chance": 1.0, "quantityRange": [3, 5] },
        { "itemCode": "mat_immortal_jade", "chance": 1.0, "quantityRange": [3, 5] },
        { "itemCode": "mat_phoenix_feather", "chance": 0.8, "quantityRange": [2, 4] },
        { "itemCode": "elixir_revive_supreme", "chance": 0.3, "quantityRange": [1, 1] },
        { "itemCode": "elixir_dujie_ascend", "chance": 0.22, "quantityRange": [1, 1], "broadcast": true },
        { "itemCode": "elixir_feisheng_supreme", "chance": 0.08, "quantityRange": [1, 1], "broadcast": true },
        { "itemCode": "token_key_primordial_hall", "chance": 0.16, "quantityRange": [1, 1], "broadcast": true },
        { "itemCode": "token_solo_trial_pass", "chance": 0.35, "quantityRange": [1, 1] },
        { "itemCode": "equip_phoenix_mirror", "chance": 0.1, "quantityRange": [1, 1], "broadcast": true },
        { "itemCode": "equip_dao_source_crown", "chance": 0.1, "quantityRange": [1, 1], "broadcast": true },
        { "itemCode": "equip_creation_jade_disc", "chance": 0.06, "quantityRange": [1, 1], "broadcast": true }
      ]
    }
  },
  {
    "code": "boss_primordial_sovereign",
    "regionCode": "secret_primordial_hall",
    "name": "鸿蒙太初道尊",
    "title": "万星执令",
    "portrait": "actors/鸿蒙太初道尊.png",
    "recommendedRealmOrder": 21,
    "baseStats": { "maxHp": 720000, "atk": 7600, "def": 3100, "spd": 218 },
    "sizeHpScale": { "2": 1.0, "3": 1.4, "4": 1.8 },
    "phases": [
      { "hpRatio": 0.7, "text": "星轮倒转，太初道鸣", "attackBonus": 0.12 },
      { "hpRatio": 0.35, "text": "万界归寂，道尊现真", "attackBonus": 0.25 }
    ],
    "skills": [
      { "code": "boss_primordial_sovereign_0", "name": "星辰印落", "targetType": "SINGLE", "damageMultiplier": 1.0, "telegraph": false, "vfxCode": "", "debuff": null },
      { "code": "boss_primordial_sovereign_1", "name": "太初禁律", "targetType": "TWO_RANDOM", "damageMultiplier": 1.15, "telegraph": false, "vfxCode": "", "debuff": { "attackReduction": 0.12, "durationRounds": 1 } },
      { "code": "boss_primordial_sovereign_2", "name": "鸿蒙万界灭", "targetType": "ALL", "damageMultiplier": 1.85, "telegraph": true, "vfxCode": "vfx_boss_ten_thousand_swords", "debuff": null }
    ],
    "rewards": {
      "expRange": [480000, 650000],
      "spiritStonesRange": [45000, 65000],
      "drops": [
        { "itemCode": "mat_chaos_crystal", "chance": 1.0, "quantityRange": [5, 8] },
        { "itemCode": "mat_immortal_jade", "chance": 1.0, "quantityRange": [4, 6] },
        { "itemCode": "mat_reforge_stone", "chance": 0.7, "quantityRange": [2, 4] },
        { "itemCode": "elixir_feisheng_supreme", "chance": 0.2, "quantityRange": [1, 1], "broadcast": true },
        { "itemCode": "elixir_saint_all_stat", "chance": 0.14, "quantityRange": [1, 1], "broadcast": true },
        { "itemCode": "elixir_saint_incense", "chance": 0.18, "quantityRange": [1, 1], "broadcast": true },
        { "itemCode": "item_substitute_doll", "chance": 0.16, "quantityRange": [1, 1], "broadcast": true },
        { "itemCode": "equip_creation_jade_disc", "chance": 0.1, "quantityRange": [1, 1], "broadcast": true },
        { "itemCode": "equip_primordial_sword", "chance": 0.12, "quantityRange": [1, 1], "broadcast": true },
        { "itemCode": "equip_immortal_aegis", "chance": 0.12, "quantityRange": [1, 1], "broadcast": true }
      ]
    }
  }
]
```

### 3.5 `monsters.json` — 精确修改 3 只 1-2 试炼场所妖兽掉落

- `monster_demon_wolf`：将 `elixir_hp_small` 的 `chance` 从 `0.08` 改为 **`0.12`**；新增 `{ "itemCode": "elixir_mp_small", "chance": 0.08, "quantityRange": [1, 1] }`。
- `monster_stone_golem`：在 `drops` 中追加：

```json
[
  { "itemCode": "elixir_hp_small", "chance": 0.1, "quantityRange": [1, 1] },
  { "itemCode": "elixir_mp_small", "chance": 0.08, "quantityRange": [1, 1] }
]
```

- `monster_spirit_deer`：在 `drops` 中追加：

```json
[
  { "itemCode": "elixir_hp_small", "chance": 0.12, "quantityRange": [1, 1] },
  { "itemCode": "elixir_mp_small", "chance": 0.1, "quantityRange": [1, 1] }
]
```

### 3.6 新建 `server/src/main/resources/game-data/solo_dungeons.json`

```json
[
  {
    "code": "solo_sword_trial",
    "name": "古剑试炼台",
    "description": "云崖石台上残剑林立，连战两波试剑傀儡以锤炼筑基战力。",
    "requiredRealmOrder": 5,
    "staminaCost": 5,
    "dailyFreeAttempts": 2,
    "dailyExtraLimit": 3,
    "extraPassItemCode": "token_solo_trial_pass",
    "maxRoundsPerWave": 25,
    "background": "scenes/古剑试炼台.webp",
    "boss": {
      "name": "试剑傀儡统领",
      "title": "剑台守将",
      "portrait": "actors/试剑傀儡统领.png",
      "baseStats": { "maxHp": 1650, "atk": 88, "def": 48, "spd": 32 }
    },
    "waves": [
      { "name": "精锐剑傀", "scale": 0.45 },
      { "name": "试剑傀儡统领", "scale": 1.0 }
    ],
    "rewards": {
      "expRange": [1200, 1800],
      "spiritStonesRange": [160, 260],
      "drops": [
        { "itemCode": "elixir_hp_small", "chance": 1.0, "quantityRange": [2, 2] },
        { "itemCode": "elixir_mp_small", "chance": 1.0, "quantityRange": [2, 2] },
        { "itemCode": "mat_monster_core", "chance": 1.0, "quantityRange": [2, 4] },
        { "itemCode": "mat_jade_marrow", "chance": 0.75, "quantityRange": [1, 2] },
        { "itemCode": "mat_thunder_wood", "chance": 0.4, "quantityRange": [1, 1] },
        { "itemCode": "elixir_breakthrough", "chance": 0.18, "quantityRange": [1, 1] },
        { "itemCode": "token_secret_key", "chance": 0.15, "quantityRange": [1, 1] }
      ]
    },
    "firstClearMail": {
      "spiritStones": 500,
      "items": [
        { "itemCode": "elixir_breakthrough", "quantity": 2 },
        { "itemCode": "mat_reforge_stone", "quantity": 2 },
        { "itemCode": "token_solo_trial_pass", "quantity": 1 }
      ]
    }
  },
  {
    "code": "solo_alchemy_heart",
    "name": "丹火心魔塔",
    "description": "地心丹炉烈焰不熄，直面心魔幻象与焚心丹魔，稳产中阶炼丹与渡劫物资。",
    "requiredRealmOrder": 10,
    "staminaCost": 5,
    "dailyFreeAttempts": 2,
    "dailyExtraLimit": 3,
    "extraPassItemCode": "token_solo_trial_pass",
    "maxRoundsPerWave": 25,
    "background": "scenes/丹火心魔塔.webp",
    "boss": {
      "name": "焚心丹魔",
      "title": "丹塔心魔",
      "portrait": "actors/焚心丹魔.png",
      "baseStats": { "maxHp": 14500, "atk": 345, "def": 190, "spd": 68 }
    },
    "waves": [
      { "name": "心魔幻象", "scale": 0.5 },
      { "name": "焚心丹魔", "scale": 1.0 }
    ],
    "rewards": {
      "expRange": [8500, 12000],
      "spiritStonesRange": [950, 1450],
      "drops": [
        { "itemCode": "elixir_hp_medium", "chance": 1.0, "quantityRange": [2, 2] },
        { "itemCode": "elixir_mp_medium", "chance": 1.0, "quantityRange": [2, 2] },
        { "itemCode": "mat_frost_lotus", "chance": 0.9, "quantityRange": [1, 3] },
        { "itemCode": "mat_star_sand", "chance": 0.7, "quantityRange": [1, 2] },
        { "itemCode": "mat_phoenix_feather", "chance": 0.35, "quantityRange": [1, 1] },
        { "itemCode": "item_lightning_talisman", "chance": 0.25, "quantityRange": [1, 1] },
        { "itemCode": "elixir_perm_yuanying", "chance": 0.1, "quantityRange": [1, 1] },
        { "itemCode": "token_key_dragon_ruin", "chance": 0.12, "quantityRange": [1, 1] }
      ]
    },
    "firstClearMail": {
      "spiritStones": 2000,
      "items": [
        { "itemCode": "elixir_yuanying", "quantity": 2 },
        { "itemCode": "item_lightning_talisman", "quantity": 2 },
        { "itemCode": "mat_reforge_stone", "quantity": 3 },
        { "itemCode": "token_solo_trial_pass", "quantity": 1 }
      ]
    }
  },
  {
    "code": "solo_lone_star_prison",
    "name": "太虚孤星狱",
    "description": "玄铁锁链横贯碎星孤岛，连破两波星傀后迎战孤星狱主，产渡劫与大乘秘境核心物资。",
    "requiredRealmOrder": 16,
    "staminaCost": 5,
    "dailyFreeAttempts": 2,
    "dailyExtraLimit": 3,
    "extraPassItemCode": "token_solo_trial_pass",
    "maxRoundsPerWave": 25,
    "background": "scenes/太虚孤星狱.webp",
    "boss": {
      "name": "孤星狱主",
      "title": "镇星守狱人",
      "portrait": "actors/孤星狱主.png",
      "baseStats": { "maxHp": 92000, "atk": 1480, "def": 840, "spd": 132 }
    },
    "waves": [
      { "name": "镇狱星傀", "scale": 0.45 },
      { "name": "封魔星将", "scale": 0.65 },
      { "name": "孤星狱主", "scale": 1.0 }
    ],
    "rewards": {
      "expRange": [65000, 92000],
      "spiritStonesRange": [6500, 9500],
      "drops": [
        { "itemCode": "elixir_dual_supreme", "chance": 0.6, "quantityRange": [1, 1] },
        { "itemCode": "mat_immortal_jade", "chance": 0.95, "quantityRange": [1, 3] },
        { "itemCode": "mat_chaos_crystal", "chance": 0.8, "quantityRange": [1, 2] },
        { "itemCode": "mat_reforge_stone", "chance": 0.55, "quantityRange": [1, 2] },
        { "itemCode": "token_key_nether_abyss", "chance": 0.28, "quantityRange": [1, 1] },
        { "itemCode": "token_key_jade_palace", "chance": 0.1, "quantityRange": [1, 1], "broadcast": true },
        { "itemCode": "elixir_dujie_ascend", "chance": 0.14, "quantityRange": [1, 1], "broadcast": true },
        { "itemCode": "item_substitute_doll", "chance": 0.06, "quantityRange": [1, 1], "broadcast": true }
      ]
    },
    "firstClearMail": {
      "spiritStones": 12000,
      "items": [
        { "itemCode": "elixir_dujie_ascend", "quantity": 2 },
        { "itemCode": "token_key_nether_abyss", "quantity": 2 },
        { "itemCode": "mat_chaos_crystal", "quantity": 3 },
        { "itemCode": "token_solo_trial_pass", "quantity": 2 }
      ]
    }
  }
]
```

---

## Phase 4：后端代码实现

### 4.1 修改 `server/src/main/java/com/wangchen/player/BreakthroughPills.java`

1. `CODES` 追加 `"elixir_dujie_ascend"`, `"elixir_feisheng_supreme"`（共 7 种）。
2. `bonus(String code, int order)` 改为：
   - `elixir_breakthrough`: `<= 6 ? "0.20" : <= 9 ? "0.10" : "0"`
   - `elixir_yuanying`: `<= 9 ? "0.22" : <= 12 ? "0.10" : "0"`
   - `elixir_huashen`: `<= 12 ? "0.20" : <= 15 ? "0.10" : "0"`
   - `elixir_dujie`: `<= 15 ? "0.25" : <= 20 ? "0.10" : "0"`
   - `elixir_breakthrough_supreme`: `<= 15 ? "0.30" : <= 20 ? "0.18" : "0.08"`
   - `elixir_dujie_ascend`: `<= 20 ? "0.24" : "0.12"`
   - `elixir_feisheng_supreme`: `"0.28"`
3. `rate(JsonNode realm, String code, int count)` 最终上限改为分档：
   ```java
   int order = realm.path("order").asInt();
   BigDecimal cap = order <= 3 ? BigDecimal.ONE
           : order <= 14 ? new BigDecimal("0.90")
           : new BigDecimal("0.85");
   return realm.path("breakthroughRate").decimalValue()
           .add(added.min(realm.path("pillBonusCap").decimalValue()))
           .min(cap);
   ```

### 4.2 修改 `server/src/main/java/com/wangchen/gamedata/GameDataRegistry.java`

1. 第 27 行 `COLLECTIONS` 追加 `"solo_dungeons"`（`bundle()` 会自动下发，注意在 `ReadView.bundle()` 将 `"solo_dungeons"` 映射为 `"soloDungeons"` 与 `"story_lines" -> "storyLines"` 同风格）。
2. 在 `validate()` 中追加 `solo_dungeons` 校验：
   - `requiredRealmOrder` 在 `orders` 内；
   - `staminaCost > 0`、`dailyFreeAttempts > 0`、`dailyExtraLimit >= 0`、`maxRoundsPerWave > 0`；
   - `extraPassItemCode` 存在且 `category == "TOKEN"`；
   - `background` 非空；`boss.portrait` 非空；`boss.baseStats` 四个字段均 `> 0`；
   - `waves` 非空数组，每项 `name` 非空、`scale > 0`；
   - `rewards` 区间与 `drops` 引用有效；`firstClearMail.spiritStones >= 0` 且 `items` 引用有效。

### 4.3 新建单人副本模块 `server/src/main/java/com/wangchen/dungeon/`

参考 [TowerController.java](../server/src/main/java/com/wangchen/tower/TowerController.java) 与 [TowerService.java](../server/src/main/java/com/wangchen/tower/TowerService.java) 风格，新建两个类：

1. **`SoloDungeonController.java`**（`@RequestMapping("/api/solo-dungeons")`）：
   - `GET /api/solo-dungeons` → 返回所有副本配置 + 当前角色进度（`firstCleared`, `bestRounds`, `totalClears`, `dailyAttempts`, `dailyExtra`, `dailyLimit`, `passOwned`）。
   - `POST /api/solo-dungeons/{code}/challenge` → 执行多波快照战（复用 `BattleSnapshotSimulator.againstMonster()`，失败**不扣真实 HP/MP、不删号**）。
   - `POST /api/solo-dungeons/{code}/sweep` → 要求 `firstCleared == true`，扣 `staminaCost` 和今日次数，直接结算常规奖励与掉落。
   - `POST /api/solo-dungeons/{code}/unlock-extra` → 校验 `dailyExtra < dailyExtraLimit`，扣除背包 `extraPassItemCode` ×1（`status='BAG'`），`daily_extra + 1` 并写 `economy_logs`（`source_type='SOLO_DUNGEON_PASS'`）。
   - `GET /api/solo-dungeons/logs` → 返回最近 20 条记录。
2. **`SoloDungeonService.java` 关键规则**：
   - 时区统一 `ZoneId.of("Asia/Shanghai")`，跨日自动重置 `daily_attempts = 0, daily_extra = 0`；
   - 挑战/扫荡先锁玩家行（`access.lockCurrent()`），调用 `access.requireNoBattle(player)`，用 `StaminaSettings.recover()` 扣减 `5` 点精力；
   - 挑战冷却 `3` 秒（查询 `solo_dungeon_logs` 最近记录）；
   - 每波构建 monster 节点：`waveStat = Math.max(1, Math.round(bossBaseStat * wave.scale))`，任一波未胜立即中止并记录 `victory = false`（**不扣次数还是扣次数**：建议**仅通关扣次数**，与锁妖塔一致，降低试错挫败感，但精力在开战前扣除）；
   - 通关时写入 `economy_logs`（`source_type = 'SOLO_DUNGEON'`），首次通关通过 `MailService.send()` 发送 `firstClearMail` 飞书礼匣；含 `"broadcast": true` 的掉落调用 `SystemMessageService.announce()`；
   - `GameDataRegistry.reload()` 动态重载兼容：所有副本数值均从 `data.readView()` 读取。

---

## Phase 5：前端实现

| 文件 | 精确改动 |
|---|---|
| `web/src/types.ts` | 1. 新增 `SoloDungeon`、`SoloDungeonProgress`、`SoloDungeonResult` 接口；<br>2. 在 `Bundle` 中增加 `soloDungeons: SoloDungeon[]`。 |
| `web/src/components/BreakthroughControl.vue` | **必改 L38**：将 `<= 3 ? 1 : .95` 改为 `const o = preview.value?.currentRealm.order ?? 1; Math.min(o <= 3 ? 1 : o <= 14 ? .90 : .85, ...)`；<br>确认 `shieldRatio` 已动态读取 `useEffect.shieldMaxHpRatio`（现有 L30 已支持，无需再硬编码）。 |
| `web/src/components/SoloDungeonPanel.vue`（新建） | 参照 `TowerPanel.vue` 视觉风格：顶部 3 座副本卡片（背景图经 `useSceneBackground(assetUrl(d.background))` 自动回退），展示解锁境界、首领立绘、波次、今日剩余 `dailyLimit - dailyAttempts`、令牌加次按钮、「挑战」「扫荡（首通后启用）」按钮、多波战报回放弹窗与最近 20 条记录。桌面端 3 列、`375px` 窄屏单列无横向溢出。 |
| `web/src/router.ts` | 在 `GameShell` 子路由新增 `{ path: 'solo-dungeon', component: SoloDungeonPanel }`。 |
| `web/src/views/GameShell.vue` | 1. `navs` 增加 `{ path: 'solo-dungeon', label: '单人副本', icon: '孤星试炼令.png' }`；<br>2. 检查移动端 `more-links` 文案补上 `'solo-dungeon'` 简述（如 `'单人闯关 · 首通扫荡'`）；<br>3. L265 底部版本号文案更新为 `v1.0.0 · 境界飞升`。 |
| `web/src/components/SecretRealmPanel.vue` | 核对 7 处秘境选择区在桌面与 `375px` 窄屏下可完整滚动切换，不发生挤压裁剪。 |
| OpenAPI 契约 | 后端编译启动后运行 `npm --prefix web run api:update` 同步类型。 |

---

## Phase 6：必改既有测试与新增测试

### 6.1 必改的既有测试（否则必挂）

| 测试文件 | 行号 | 原断言 / 写法 | 改为 |
|---|---:|---|---|
| `server/src/test/java/com/wangchen/gamedata/GameDataRegistryTest.java` | ~L102 | `realms` `hasSize(15)`、`regions` `hasSize(10)`、`items` `hasSize(121)` | `24`、`13`、`127`，并追加校验 `bosses` `hasSize(7)`、`soloDungeons` `hasSize(3)` 及全部 `portrait`/`background` 文件存在 |
| `server/src/test/java/com/wangchen/player/BreakthroughPillsTest.java` | 全文 | 旧 `order 1..15` 与 `.95` / `.52` 断言 | 覆盖 `1..23` 边界、7 种破境丹衰减，以及新三档上限（`LIANQI_1=1.00`, `LIANQI_4=.90`, `HUASHEN_2=.40`, `DUJIE_1=.46`, `ZHENXIAN_2=.27` 等） |
| `server/src/test/java/com/wangchen/PhaseOneIT.java` | L504 | `items` `hasSize(121)` | `hasSize(127)` |
| `server/src/test/java/com/wangchen/player/BreakthroughServiceIT.java` | L148 | 将 `DUJIE_1`（15 阶）当作最高境界断言无法突破 | 改为 `FEISHENG_1`（24 阶） |
| `server/src/test/java/com/wangchen/item/ItemServiceIT.java` | L237 | 检查 `DUJIE_1`（若只是用高阶身份，可保留或升为 `FEISHENG_1`） | 按断言语义确认 |
| `web/scripts/assets.test.mjs` | L25-L60 | 硬断言 `287` 文件、`268` CDN、分目录计数 | 同步叠加 `V100` §7.2 的 `18` 条（`305` / `286`） |

### 6.2 新增测试要求
- **`SoloDungeonServiceTest`（单测）**：每日重置、免费 2 次、令牌加次最多 3 次、挑战失败不扣血/不删号/不扣次数、未首通禁止扫荡、首通邮件仅发 1 次。
- **`SoloDungeonServiceIT`（集成测试，连 `127.0.0.1:5432/wangchen_test`）**：验证 Flyway `V15` 迁移、完整挑战→首通发信→扫荡→令牌加次事务一致性。
- **1-2 试炼场所掉落断言**（加入 `GameDataRegistryTest`）：断言 `monster_demon_wolf`（`0.12 / 0.08`）、`monster_stone_golem`（`0.10 / 0.08`）、`monster_spirit_deer`（`0.12 / 0.10`）。

---

## Phase 7：本地验收与远程测试服务器部署

### 7.1 本地全量验证（推送前必过）

```powershell
# 1. 后端单元测试
.\scripts\mvn.ps1 test

# 2. 后端集成测试（连接本机 PostgreSQL 18 127.0.0.1:5432/wangchen_test）
.\scripts\with-local-postgres.ps1 -TestDatabase -Action { .\scripts\mvn.ps1 verify -Pintegration }

# 3. 前端契约、战斗、资源与构建校验
npm --prefix web run api:check
npm --prefix web run test:combat
npm --prefix web run test:assets
npm --prefix web run build
```

### 7.2 远程测试服务器部署（严格按 [AGENTS.md](../AGENTS.md) §4.3）

1. 先核对 `1panel-network`、`panel-pg`、`panel-redis` 与 `/data/config/wangcheng-test.env`（禁止打印明文）；
2. 在 1Panel 备份 `wangcheng_test` 库并记录当前运行镜像标签用于回退；
3. 使用新镜像标签（如 `IMAGE_TAG=v100-$(date -u +%Y%m%d%H%M%S)`）通过 `docker-compose.test.yml` 启用 BuildKit 构建 `server` 与 `web` 并 `up -d --no-build --pull never --wait --wait-timeout 120`；
4. 验证容器均为 `healthy`、`http://127.0.0.1:<port>/actuator/health` 与 `/healthz` 返回 HTTP 200、Flyway `V15` 迁移成功；
5. 端到端实测：
   - 创角打 1-2 地图核实回血/回灵丹掉落生效；
   - GM 账号调试验证 `DUJIE_1→DUJIE_2`、`ZHENXIAN_2→JINXIAN_1`（12 波天劫）及新破境丹护盾文案；
   - 新秘境 `九幽冥渊` / `瑶池仙宫` / `鸿蒙星殿` 组队入口与扣钥；
   - 单人副本 `古剑试炼台` / `丹火心魔塔` / `太虚孤星狱` 挑战、首通邮件、扫荡、加次；
   - 浏览器控制台零报错、18 张新素材 CDN 加载成功（或防盗链场景下自动回退本地无破图）、桌面端与 `375px` 窄屏无横向溢出；
6. 最终脱敏输出 4 项标准汇报：**访问地址、部署目录与项目名/镜像标签、容器状态、测试结果**。
