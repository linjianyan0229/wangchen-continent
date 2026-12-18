# 《望尘大陆》v0.3.0（P1 组队秘境 · 多人共讨 BOSS · 终局补完）详细策划、交互设计与工程计划书

> **文档定位与分工**
> - **目标版本**：`v0.3.0`（建立在已验收的 `v0.2.7` 基线上，兑现《望尘大陆》小圈子联机的核心玩法——**多人组队破阵秘境 & 协同回合制 BOSS 战**，并补齐 13–15 阶化神至渡劫终局成长曲线）。
> - **职责分工**：
>   - **Antigravity（策划 / 视觉素材 / 验收）**：负责本文档设计、通过 **Google Flow** 逐张（`x1`）生成本版本全部 **11 张像素图集/场景 + 1 支可选过场视频** 并切图落地到 `web/public/assets/`，以及最终全栈代码审查 + `/browser` 多端实测；
>   - **GPT（全栈工程实现）**：**本文档所有数据库迁移（`V9`）、Spring Boot 后端、WebSocket 协议扩展、静态 JSON 配置、OpenAPI 契约与 Vue 3 前端交互均交由 GPT 实现**。
> - **版本核心三大支柱**：
>   1. **P1-1：组队秘境大厅 & 队内传音（`/secret` 正式开放 + `TEAM` 频道激活）**；
>   2. **P1-2：2–4 人协同回合制秘境 BOSS 战（4 大秘境 BOSS、阶段转场预警、队友互保/治疗/复活、弹性血量与独立掉落结算）**；
>   3. **P1-3：化神–渡劫（13–15 阶）终局内容补完（第 6 张开放地图「九霄仙墟」、2 只终局妖兽、6 件秘境/终局装备、3 门新功法神通、1 枚新材料与团战复活丹）+ `v0.2.7` 2 处微小文案打磨**。

---

## 第一部分：核心玩法与规则总览

### 1.1 四大秘境与钥匙对应表（全面激活）

| 秘境代码 | 秘境名 | 最低境界 | 消耗钥匙（队长/出钥者） | 精力/人 | 镇守 BOSS | 基础血量（2/3/4人） | 核心专属产出 |
| :--- | :--- | :-: | :--- | :-: | :--- | :-: | :--- |
| `secret_sword_tomb` | **太虚剑冢** | 4（炼气大圆满） | `秘境古钥` ×1 | 5 | 太虚剑尊残魂 | 2,400 / 3,360 / 4,320 | 青莲甘霖术残卷、剑尊残锋剑、玄品法宝、雷击桃木 |
| `secret_thunder_palace` | **紫霄雷宫** | 7（金丹初期） | `紫霄雷宫玉钥` ×1 | 5 | 紫霄雷帝法相 | 7,800 / 10,920 / 14,040 | 玄武镇海阵图、紫霄雷冠、避劫符、太虚星砂 |
| `secret_dragon_ruin` | **赤炎龙墟** | 10（元婴初期） | `赤炎龙墟赤钥` ×1 | 5 | 焚天古龙残躯 | 24,000 / 33,600 / 43,200 | 焚天龙鳞袍、九转还魂露、替劫灵偶、古蛟真髓 |
| `secret_chaos_gate` | **混沌仙墟** | 13（化神初期） | `混沌仙门金钥` ×1 | 5 | 混沌天魔投影 | 62,000 / 86,800 / 111,600 | 九霄太初真经、混沌镇界钟、混沌仙晶、天品终局装备 |

### 1.2 关键机制拍板（防踩坑约束）

1. **硬核死亡边界（秘境护阵规则）**：
   - 野外单人历练与高阶渡雷劫**维持原汁原味的硬核删号规则**（`替劫灵偶` 仍生效）；
   - **组队秘境 BOSS 战启用「秘境护阵」**：
     - 战中单名队员气血归零 → 进入 **「重伤倒地」**（无法行动，不扣删号，可被队友使用 `九转还魂露` 或 `青莲甘霖术` 满额治疗拉起一次，或观战等待队友击杀 BOSS）；
     - 若全队同时倒地（团灭）→ 触发 **「阵法排斥 · 重伤退场」**：全员保留 `10%` 气血（至少 1 点）退回洞府，**不删号**；本场已消耗的秘境钥匙与 5 点精力不退还。界面开战前醒目标注「秘境护阵生效：团灭重伤退场，不删号」，鼓励小圈子好友大胆开荒！
2. **钥匙消耗与解锁模型**：
   - 队长（或队伍中明确指定的一名「持钥人」）消耗 **1 枚** 对应秘境钥匙，全队每人消耗 **5 点精力** 即可开启一次秘境 BOSS 远征；
   - 首次通关某秘境后，系统将全队成员的 `player_region_progress.secret_unlocked` 置为 `true`（作为破阵纪念与成就印记）；后续重复讨伐仍需消耗 1 枚钥匙/场，确保 4 种秘境钥匙长期具备消耗价值与坊市流通力。
3. **25 秒协同指令窗口（流畅不卡顿）**：
   - 每回合开始进入 **25 秒倒计时**，所有存活队员可自由选择神通、嗑药、普攻或防御（并可指定友方目标用于治疗/救人）；
   - **全员提交即刻结算**（不必傻等 25 秒）；倒计时归零仍未提交的队员自动执行「普通攻击」（若已断线/离线也自动普攻），彻底杜绝 1 人挂机卡死全队。
4. **独立掉落 + 贡献 MVP 激励**：
   - 击杀 BOSS 后，**每位参战队员独立按掉落表 Roll 奖品**（不存在抢装备矛盾，彻底护航小圈子友情）；
   - 系统统计每名队员本场 `总伤害 + 治疗量 × 1.2 + 为队友承盾量 × 1.0` 作为贡献值：
     - 所有达标参战者均得完整基础奖励 + 独立掉落；
     - 贡献第 1 名获得 **「破阵魁首」MVP 徽记**，额外获得 **+20% 修为与灵石**。

---

## 第二部分：数据库设计（Flyway `V9__v030_team_secret_raids.sql`）

> 全部交由 GPT 在 `server/src/main/resources/db/migration/V9__v030_team_secret_raids.sql` 实现。

```sql
-- 1. 组队房间表（存活期间持久化，避免服务端重启丢队）
CREATE TABLE secret_teams (
    id BIGSERIAL PRIMARY KEY,
    team_code VARCHAR(12) NOT NULL UNIQUE,          -- 6位短房号，如 WC7K29，方便微信/语音报号
    region_code VARCHAR(48) NOT NULL,               -- secret_sword_tomb / secret_thunder_palace / ...
    title VARCHAR(40) NOT NULL,                     -- 队伍宣言（须过 ContentModerationService）
    leader_player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    key_bearer_player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN'      -- OPEN / IN_RAID / DISBANDED
        CHECK (status IN ('OPEN', 'IN_RAID', 'DISBANDED')),
    max_members INT NOT NULL DEFAULT 4 CHECK (max_members BETWEEN 2 AND 4),
    passcode VARCHAR(16),                           -- 可选 4 位私密暗号
    active_raid_id VARCHAR(64),                     -- 当前进行中的秘境战 ID
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_secret_teams_status ON secret_teams (status, region_code, created_at DESC);

-- 2. 队伍成员表（同一名存活修士同时最多加入 1 支活跃队伍）
CREATE TABLE secret_team_members (
    team_id BIGINT NOT NULL REFERENCES secret_teams(id) ON DELETE CASCADE,
    player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    ready BOOLEAN NOT NULL DEFAULT FALSE,
    joined_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (team_id, player_id),
    CONSTRAINT uq_secret_team_member_player UNIQUE (player_id)
);

-- 3. 组队邀请表（有效期 3 分钟，支持离线拉取 + 在线 WS 推送）
CREATE TABLE secret_team_invites (
    id BIGSERIAL PRIMARY KEY,
    team_id BIGINT NOT NULL REFERENCES secret_teams(id) ON DELETE CASCADE,
    from_player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    to_player_id BIGINT NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'EXPIRED')),
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_secret_team_invites_target ON secret_team_invites (to_player_id, status, expires_at DESC);

-- 4. 秘境 BOSS 战历史与首通战报（不外键强绑 players，确保玩家删号后战报仍留存）
CREATE TABLE secret_raid_logs (
    id BIGSERIAL PRIMARY KEY,
    raid_id VARCHAR(64) NOT NULL UNIQUE,
    region_code VARCHAR(48) NOT NULL,
    boss_code VARCHAR(48) NOT NULL,
    boss_name VARCHAR(64) NOT NULL,
    outcome VARCHAR(16) NOT NULL CHECK (outcome IN ('VICTORY', 'DEFEAT', 'RETREAT')),
    rounds INT NOT NULL,
    team_size INT NOT NULL,
    mvp_dao_name VARCHAR(32),
    summary_json JSONB NOT NULL,                    -- 队员道号、境界、伤害、治疗、护盾、掉落简报
    finished_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_secret_raid_logs_region ON secret_raid_logs (region_code, finished_at DESC);
```

- **聊天表复用说明**：现有 `chat_messages` 已具备 `(channel, target_id)` 字段（用于 `SECT` 频道的 `sect_id`），`TEAM` 频道直接复用 `channel = 'TEAM'`、`target_id = team_id`，无需改表（只需检查 `chat_messages.channel` 是否有 CHECK 约束；若有，在 `V9` 中放宽加入 `'TEAM'`）。

---

## 第三部分：后端模块、接口与 WebSocket 协议规范

### 3.1 静态数据配置扩展（`server/src/main/resources/game-data/`）

1. **新增 `bosses.json`**（纳入 `GameDataRegistry` 并在 `/api/game-data/bundle` 下发为 `bosses` 数组）：
   - 包含 4 位秘境 BOSS 完整配置：`code`, `regionCode`, `name`, `title`, `portrait`, `recommendedRealmOrder`, `baseStats`（`maxHp`, `atk`, `def`, `spd`）, `sizeHpScale`（`{"2":1.0,"3":1.4,"4":1.8}`）, `phases`（血量阈值转场文案与增益）, `skills`（含 `targetType`: `SINGLE` / `ALL` / `HIGHEST_ATK` / `TWO_RANDOM`、`telegraph`: 是否提前 1 回合蓄力预警、`vfxCode`、`debuff`）, `rewards`（`expRange`, `spiritStonesRange`, `drops`）。
2. **更新 `regions.json`**：
   - 将 `secret_thunder_palace`、`secret_dragon_ruin`、`secret_chaos_gate` 的 `background` 分别切换为全新生成的 `scenes/scene-secret-thunder-palace.webp`、`scenes/scene-secret-dragon-ruin.webp`、`scenes/scene-secret-chaos-gate.webp`；
   - 新增第 6 张开放世界地图 **`nine_heavens_ruin`（九霄仙墟）**：
     - `type: "OPEN_WORLD"`, `requiredRealmOrder: 13`, `idleExpPerSec: 1.35`, `idleStonesPerSec: 0.145`, `exploreStaminaCost: 1`, `background: "scenes/scene-nine-heavens-ruin.webp"`。
3. **更新 `monsters.json`**（新增 2 只终局野外妖兽）：
   - `monster_celestial_puppet`（**九霄镇天傀**，13 阶，`nine_heavens_ruin`，HP `9,600` / ATK `640` / DEF `420` / SPD `96`，技能：`镇天玄掌` 1.75× / `仙傀金身` 减伤 35%+盾 12%，奖修为 `7,800~10,500`、灵石 `1,050~1,500`，掉 `太虚星砂` / `古蛟真髓` / `混沌仙晶` / `九霄仙门金钥` / `天品装备`）；
   - `monster_void_phoenix`（**太初焚天凰**，14 阶精英，`nine_heavens_ruin`，HP `16,800` / ATK `860` / DEF `540` / SPD `114`，技能：`涅槃仙炎` 2.05× / `浴火重生` 回 12%+盾 14%，奖修为 `15,000~20,500`、灵石 `1,900~2,800`，掉 `混沌仙晶` / `化神天丹` / `九转渡劫金丹` / `天品终局装备` / `九霄太初真经`）。
4. **更新 `events.json`**：
   - 为 `nine_heavens_ruin` 新增 **8 个探索事件**（2 采集 `混沌仙晶`/`古蛟真髓`、2 战斗 `九霄镇天傀`/`太初焚天凰`、2 奇遇抉择含 `玄微子` 与 `沈沧澜` 化神境终章彩蛋、2 感悟高修为事件）。
5. **更新 `skills.json`**（新增 3 门功法/神通，支持 `targetScope` 字段）：
   - `skill_lotus_rain`（**青莲甘霖术**，玄品战斗神通，解锁 4 阶，耗灵 34 / CD 3）：单人战回复自身 `36% maxHp`；**秘境多人战为全体存活队友回复 `28% maxHp`，且若队内存在「重伤倒地」队友则优先拉起 1 名并回复 `25% maxHp`**（木灵根 `+10%`）；
   - `skill_xuanwu_array`（**玄武镇海阵**，地品战斗神通，解锁 7 阶，耗灵 44 / CD 4）：单人战护盾 `20% maxHp` + 减伤 `35%`（2 回合）；**秘境多人战为全队施加 `18% maxHp` 护盾 + 减伤 `30%`（2 回合）**（冰灵根护盾 `+12%`）；
   - `cult_nine_heavens`（**九霄太初真经**，天品修炼功法，解锁 13 阶）：挂机修为 `+48%`，气血 `+420`，灵力 `+300`，攻击 `+42`，身法 `+10`。
6. **更新 `items.json` & `recipes.json`**（新增 11 件物品 + 1 个新丹方）：
   - **6 件秘境/终局专属装备**：
     1. `equip_sword_sovereign_blade`（**剑尊残锋剑**，武器，玄品，4 阶：攻+18, 身法+4，秘境 BOSS 增伤 `+8%`，来自太虚剑冢）；
     2. `equip_thunder_crown`（**紫霄雷冠**，配饰，地品，7 阶：灵+95, 防+16, 身法+6，渡劫/雷伤减免 `-10%`，来自紫霄雷宫）；
     3. `equip_dragon_scale_robe`（**焚天龙鳞袍**，护甲，地品，10 阶：血+260, 防+42, 攻+12，来自赤炎龙墟）；
     4. `equip_chaos_bell`（**混沌镇界钟**，法宝，天品，13 阶：血+420, 防+68, 灵+220，开战全队首回合获 `8%` 护盾，来自混沌仙墟）；
     5. `equip_celestial_ring`（**太初星环**，配饰，天品，13 阶：攻+56, 灵+260, 身法+16，来自九霄仙墟/混沌仙墟）；
     6. `equip_phoenix_cloak`（**焚天凰羽衣**，护甲，天品，14 阶：血+580, 防+88, 身法+14，来自太初焚天凰/混沌仙墟）；
   - **3 本功法书卷**：`book_lotus_rain`（《青莲甘霖术残卷》）、`book_xuanwu_array`（《玄武镇海阵图》）、`book_nine_heavens`（《九霄太初真经》）；
   - **1 种新终局材料**：`mat_chaos_crystal`（**混沌仙晶**，天品，九霄仙墟 & 混沌仙墟产出）；
   - **1 种秘境团战丹药**：`elixir_revive_dew`（**九转还魂露**，地品，限秘境多人战使用，每场限 1 次：拉起 1 名「重伤倒地」的队友并恢复 `45%` 气血；若无人倒地则回复指定队友 `40%` 气血）。
     - 配套新增 `recipes.json` 丹方 `recipe_revive_dew`（`requiredRealmOrder: 7`, 灵石 `180`, 成功率 `72%`, 暴击 `10%`，三材：`mat_spirit_dew ×4 + mat_star_sand ×2 + mat_chaos_crystal ×1` 或在金丹期用 `mat_thunder_wood ×3 + mat_star_sand ×2 + mat_spirit_herb ×4` —— **推荐采用后者：`青竹灵露×4 + 太虚星砂×2 + 雷击桃木×3`**，确保金丹–元婴期打紫霄雷宫/赤炎龙墟就能自给自足炼制还魂露，不重蹈跨阶卡材料覆辙！）。

### 3.2 REST API 清单（`com.wangchen.team` & `com.wangchen.raid`）

| 方法 | 路径 | 职责与核心校验 |
| :-: | :--- | :--- |
| `GET` | `/api/team/lobby?regionCode=` | 查询当前所有 `OPEN` 状态队伍（含成员简况、队长、是否需暗号、是否已满）、本人当前队伍 `myTeam`、待处理邀请 `pendingInvites`、本人 4 座秘境钥匙持有数与历史首通状态 |
| `POST` | `/api/team/create` | 建队 `{ regionCode, title, maxMembers, passcode? }`；校验境界达标、不在战斗/渡劫/其他队伍、`title` 过敏感词审核；队长默认 `ready = true` |
| `POST` | `/api/team/join` | 通过 `teamId` 或 6 位 `teamCode` + 可选 `passcode` 入队；校验人数上限、境界达标、非战斗/渡劫状态 |
| `POST` | `/api/team/invite` | 队长邀请在线道友 `{ targetPlayerId }`；写入 `secret_team_invites` 并通过 WS 实时推送 `TEAM_INVITE` |
| `POST` | `/api/team/invite/{id}/respond` | 受邀者 `{ accept: true/false }` 接受或拒绝邀请 |
| `POST` | `/api/team/ready` | 队员切换准备状态 `{ ready: true/false }` |
| `POST` | `/api/team/kick` | 队长踢出指定队员 `{ targetPlayerId }`（`IN_RAID` 不可踢） |
| `POST` | `/api/team/key-bearer` | 队长指定由哪位持钥队员出钥匙 `{ playerId }`（或队员主动申请出钥） |
| `POST` | `/api/team/leave` | 离队；若队长离队且仍有队员，自动顺延最早入队者为新队长；若仅剩 1 人则解散队伍 |
| `POST` | `/api/team/start` | 队长发起秘境远征：锁全队 `players` 行（按 `player_id ASC` 升序加锁彻底防死锁！）、校验全员境界达标 & `ready = true` & 不在战斗/渡劫 & 精力 `>= 5` & 出钥者持有钥匙 `>= 1` → 原子扣除 1 枚钥匙 + 每人 5 精力 → 创建 `SecretRaidSession` → 向全队 WS 推送 `RAID_UPDATE` |
| `GET` | `/api/raid/current` | 断线重连/刷新恢复当前进行中的秘境 BOSS 战快照 |
| `GET` | `/api/raid/logs?regionCode=&limit=10` | 查询秘境最新通关战报（供 `/secret` 秘境详情展示「近期破阵录」） |

### 3.3 WebSocket 协议扩展（复用 `/ws/game`）

1. **下行推送（Server → Client）**：
   - `TEAM_UPDATE`：队伍成员变动、准备态变更、队长变更、队伍解散时，向全体队员广播最新 `TeamSnapshot`；
   - `TEAM_INVITE`：向受邀在线玩家实时弹窗推送 `{ inviteId, teamCode, regionCode, regionName, leaderName, leaderRealm, title }`；
   - `RAID_UPDATE`：秘境 BOSS 战状态快照（含 `raidId`, `revision`, `round`, `roundDeadlineAt`, `boss`, `members[]`（含是否已提交本回合指令 `actionSubmitted`、是否倒地 `downed`、护盾/Buff）, `telegraph`（BOSS 预警提示）, `roundLogs[]`, `status`: `ACTIVE | VICTORY | DEFEAT`, `settlement`）；
   - `CHAT_MESSAGE`：支持 `channel: "TEAM"`，由 `CommunitySocketHandler` 向同队所有在线成员实时广播。
2. **上行指令（Client → Server）**：
   - `RAID_ACTION`：`{ raidId, expectedRound, actionType: "ATTACK" | "SKILL" | "ITEM" | "DEFEND", skillCode?, itemCode?, targetPlayerId? }`；
     - 同一回合内禁止重复提交；收到最后一名存活队员的指令后立即结算该回合；
     - 后台调度器（`ScheduledExecutorService`）每 1 秒扫描超时回合（`now >= roundDeadlineAt`），为未提交的存活队员补 `ATTACK` 并触发结算，确保绝不卡局。
   - `CHAT_SEND`：允许 `{ channel: "TEAM", content }`，校验当前在有效队伍内 + 1.5s 频控 + `ContentModerationService`（新增 `ModerationScene.TEAM_CHAT`）。

---

## 第四部分：前端页面与交互设计

### 4.1 秘境组队大厅（`SecretRealmPanel.vue`，替换 `/secret` 占位视图）

- **布局风格**：沿用 `v0.2.5` 紧凑古风像素画卷布局（与坊市/宗门一脉相承），桌面端左右/上下紧凑两段，手机端 `390px` 零横向溢出：
  1. **顶部秘境画卷横幅（可切换 4 座秘境）**：
     - 4 枚紧凑秘境卡片 Tab（显示秘境名、境界要求、是否已首通印章、以及当前背包持有对应钥匙数如 `玉钥 ×2`）；
     - 选中某秘境后，上方横幅切换对应像素场景图（`scene-secret-*.webp`），左侧叠加 BOSS 缩略立绘 + 名称 + 推荐境界 + 核心掉落预览图标，右侧醒目放置 **「创建队伍」** 与 **「房号加入」** 按钮，下方附小字护阵提示：`秘境护阵生效 · 2–4 人协同 · 团灭重伤退场不删号`。
  2. **无队伍态 — 招募大厅 + 近期破阵录**：
     - **招募队伍列表**：展示筛选秘境（或「全部秘境」）下的开放房间卡片（房号、秘境名、队长与境界、人数 `2/4`、是否设暗号、`加入队伍` 按钮）；
     - **待处理邀请条**：有邀请时顶部置顶鎏金通知栏，一键 `入队共战` 或 `婉拒`；
     - **近期破阵录**：紧凑折叠/底栏展示最近 5 条通关记录（队伍、用时回合、破阵魁首）。
  3. **在队伍态 — 备战营帐面板**：
     - 顶部展示 `6 位房号`（带一键复制）、目标秘境、钥匙状态（明确标注 `出钥人：xxx（持有 N 枚）` 及队长切换出钥人按钮）；
     - **4 格队员阵列**（桌面 4 列 / 手机 2×2）：展示修士立绘/头像、道号、境界、灵根、战力/气血状态、`已准备 ✓` / `整备中` 徽章；空位显示「邀请在线道友 +」（点击弹出在线同服道友列表，过滤达标境界，一键发邀）；
     - **底部操作栏**：队长显示 `开启秘境远征（耗 1 钥 · 每人 5 精力）`（全员准备且满足条件时高亮金边）+ `解散/离队`；队员显示 `准备就绪` / `取消准备` + `离开队伍`；同时提示「右侧/下方传音已切换至【队伍】频道」。

### 4.2 队伍传音激活（`ChatRoom.vue` + `chat.ts`）

- 解锁聊天框第 4 个页签 **`队伍`**（移除原来的 `待启` 禁用态）：
  - 未入队时点击显示温和引导：「加入或创建秘境队伍后，可与队友实时传音商议战术」+ 快捷链接 `前往秘境组队 →`；
  - 入队后自动亮起绿点，支持发送与加载本队历史消息，离队后自动清空本地队聊缓存。

### 4.3 多人协同秘境 BOSS 战弹窗（`RaidBattlePanel.vue`）

- 复用 `BattlePanel.vue` 的高质感像素战阵美学（`GameShell.vue` 监听 `RAID_UPDATE` 挂载，同样提供顶部「正在秘境激战 · 点击返回战阵」悬浮条）：
  1. **顶栏战况区**：秘境名、当前回合数、**25 秒协同指令倒计时条**、全队已提交进度（如 `指令 2 / 3`）、**BOSS 预警横幅**（若下回合 BOSS 将释放蓄力大招，红色闪烁提示如 `⚠ 紫霄雷帝正在蓄积【九天劫雷】，建议全队开启护盾/减伤！`）。
  2. **中段战场舞台（对应秘境像素场景背景）**：
     - **上方/右侧（BOSS 阵位）**：大尺寸 `180~220px` BOSS 像素立绘、多层阶段血条（带 `70%` / `35%` 转场刻度线）、当前 Buff/Debuff 图标与大招蓄力法阵 VFX；
     - **下方/左侧（2–4 人小队阵位）**：2–4 名队员像素站姿并排/交错排列，各自附迷你气血/灵力/护盾条、灵根徽章、`✓ 已令` / `⏳ 思索中` / `☠ 重伤倒地` 状态标签；
     - **特效层**：复用既有单人 4 帧神通 VFX，并挂载新增的群体治疗、全队护盾、还魂光柱与 4 大 BOSS 专属大招 VFX！
  3. **底部指令区**：
     - 与单人战斗保持一致的肌肉记忆：`4 槽神通（1–4）` + `3 槽战药（Q W E，支持携带九转还魂露）` + `普攻（A）` + `防御减伤（D，本回合减伤 40% 并回 10% 灵力，专克 BOSS 预警大招！）`；
     - **友方点选条**：当选中单体治疗神通（如 `回春灵符`）或 `九转还魂露` 时，弹出极简队友点选胶囊（默认自动预选「倒地队友」或「气血最低队友」，1 点确认不繁琐）；
     - 提交指令后按钮变为「已下达【玄武镇海阵】，等待其余道友…」并允许在结算前静候。
  4. **结算卷轴**：
     - **胜利**：展示「破阵成功 · 诛灭【BOSS名】」、全队贡献排行表（伤害 / 治疗 / 护盾 / 👑 破阵魁首标注）以及**本人独立掉落清单**；
     - **团灭**：展示宣纸青框「秘境护阵触发 · 重伤退场」，明确提示气血留存 `10%` 且**道基无损（未删号）**，提供一键「返回队伍重整」按钮。

### 4.4 `v0.2.7` 审查微小打磨（顺手合入）
- [StoryCodexModal.vue](file:///g:/vscode/望尘大陆/web/src/components/StoryCodexModal.vue#L76)：`奇缘脉络` 节点徽章在 `c.next && !unlocked(c.requiredRealmOrder)` 时显示 `待破境`（中性底色），仅境界满足时显示绿色 `可寻访`。
- [GameShell.vue](file:///g:/vscode/望尘大陆/web/src/views/GameShell.vue#L244)：移动端 `山海行囊` 中 `天骄榜` 副标题改为 `在世天骄 · 英灵碑`。

---

## 第五部分：Google Flow 视觉素材生成与切图清单

> **素材落地状态：全部 35 份资产已通过 Google Flow（严格 `x1` 逐张生图）生成、切图抠底并验收完毕，可直接引用！**
> 1. 所有像素图标规格与既有资产完全一致，为 **`128×128` 透明 RGBA PNG**（非 64×64）；BOSS/终局妖兽为 **`256×256` 透明 RGBA PNG**；团队/BOSS 特效为 **`256×256` 透明 RGBA PNG**；新场景为 **`1280×720` WebP**；
> 2. 过场视频已压制落地为静音快启 H.264 **`web/public/assets/video/fx-boss-encounter.mp4`**（完整覆盖石门亮符→破封→冲入星云秘境 4.4 秒全过程，原始母带已留存 `assets/video/raw/fx-boss-encounter.mp4`；前端 `<video>` 直接优先引用 `.mp4` 即可，若后续有 `.webm` 再作可选补充）。

### 5.1 场景背景图（4 张，16:9 横图，每张 `x1` 单独生成 → 压缩为 `1280×720` WebP）

| # | 落地路径 (`web/public/assets/`) | 对应场景 | Google Flow 英文 Prompt 蓝本 |
| :-: | :--- | :--- | :--- |
| S1 | `scenes/scene-secret-thunder-palace.webp` | **紫霄雷宫**（7阶秘境） | `16-bit pixel art landscape, ancient xianxia palace floating inside dark purple thunderclouds, glowing violet lightning arcs striking jade pillars and bronze thunder drums, mystical Daoist shrine, crisp retro RPG background, wide 16:9, no characters, no text` |
| S2 | `scenes/scene-secret-dragon-ruin.webp` | **赤炎龙墟**（10阶秘境） | `16-bit pixel art landscape, colossal ancient dragon skeleton buried in glowing volcanic obsidian canyon, rivers of crimson lava and golden spirit embers rising, ancient stone Daoist altar, dark atmospheric xianxia dungeon, wide 16:9, no characters, no text` |
| S3 | `scenes/scene-secret-chaos-gate.webp` | **混沌仙墟**（13阶秘境） | `16-bit pixel art landscape, shattered celestial immortal stone archway floating in deep cosmic violet-gold chaos nebula, broken floating jade stairs, swirling golden runes and stardust, epic xianxia endgame realm, wide 16:9, no characters, no text` |
| S4 | `scenes/scene-nine-heavens-ruin.webp` | **九霄仙墟**（13阶终局开放地图） | `16-bit pixel art landscape, sunlit ruins of ancient heavenly immortal pavilions above golden sea of clouds, floating jade mountains with waterfalls of spirit mist, ancient celadon stone bridges, peaceful grand xianxia endgame world, wide 16:9, no characters, no text` |

### 5.2 四大秘境 BOSS & 两只终局妖兽立绘（3 张 `1×2` 横排图集，白/纯黑单色底方便无损抠图 → 切分 6 张 `256×256` 透明 PNG）

| # | 图集规格 | 切分落地文件 (`web/public/assets/actors/`) | 角色视觉设计要点 |
| :-: | :-: | :--- | :--- |
| B1 | `1×2` 横图（16:9，纯白背景） | `boss_sword_sovereign.png`（太虚剑尊残魂）<br>`boss_thunder_emperor.png`（紫霄雷帝法相） | 左：悬浮青袍古剑尊幽影，背后环绕七柄虚幻灵剑、青金剑光；<br>右：威严紫金铠甲雷帝法相，手握紫霄雷戟、周身电弧缠绕 |
| B2 | `1×2` 横图（16:9，纯白背景） | `boss_ancient_flame_dragon.png`（焚天古龙残躯）<br>`boss_chaos_demon_lord.png`（混沌天魔投影） | 左：盘踞赤金烈焰中的上古赤龙残躯，燃烧龙角与炽热龙息；<br>右：黑金混沌雾气凝聚的四臂古魔投影，背后悬浮碎裂星环 |
| B3 | `1×2` 横图（16:9，纯白背景） | `monster_celestial_puppet.png`（九霄镇天傀）<br>`monster_void_phoenix.png`（太初焚天凰） | 左：白玉金纹古仙巨傀儡，胸口嵌青色灵核、手持镇天石印；<br>右：展翅流火金羽仙凰，尾羽拖曳青紫太初星火 |

### 5.3 装备 / 材料 / 丹药 / 功法 / 系统图标图集（2 张 `2×4` 网格图，纯白底 → 切分 16 枚 `64×64` 透明 PNG）

| # | 图集规格 | 切分落地文件 (`web/public/assets/icons/`) | 8 格物品排布（从左到右、上排 1–4 / 下排 5–8） |
| :-: | :-: | :--- | :--- |
| I1 | `2×4` 网格（16:9，纯白底，无边框线） | 6 装备 + 1 材料 + 1 丹药：<br>1. `icon_equip_sword_sovereign_blade.png`<br>2. `icon_equip_thunder_crown.png`<br>3. `icon_equip_dragon_scale_robe.png`<br>4. `icon_equip_chaos_bell.png`<br>5. `icon_equip_celestial_ring.png`<br>6. `icon_equip_phoenix_cloak.png`<br>7. `icon_mat_chaos_crystal.png`<br>8. `icon_elixir_revive_dew.png` | 上排：古铜青光残锋剑、紫金雷纹发冠、赤炎金鳞道袍、黑金混沌古钟；<br>下排：星光玉环、流火凰羽仙衣、紫金棱面混沌仙晶、翡翠金盖九转还魂露玉瓶 |
| I2 | `2×4` 网格（16:9，纯白底，无边框线） | 3 神通 + 3 书卷 + 2 系统：<br>1. `icon_skill_lotus_rain.png`<br>2. `icon_skill_xuanwu_array.png`<br>3. `icon_cult_nine_heavens.png`<br>4. `icon_book_lotus_rain.png`<br>5. `icon_book_xuanwu_array.png`<br>6. `icon_book_nine_heavens.png`<br>7. `icon_team_banner.png`<br>8. `icon_boss_skull.png` | 上排：青莲滴露灵阵、玄武龟甲蓝金护阵、九霄祥云太初金符、青色莲纹古卷；<br>下排：深蓝玄武阵图古卷、紫金仙篆天书、金穗青色仙盟组队令旗、赤金妖纹秘境镇守印 |

### 5.4 团队神通 & BOSS 大招 VFX 特效条（2 张 `1×4` 横条，纯黑底用于 `mix-blend-mode: screen` → 切分 8 枚 `256×256` PNG）

| # | 图集规格 | 切分落地文件 (`web/public/assets/vfx/`) | 4 帧排布（纯黑背景，高饱和光效） |
| :-: | :-: | :--- | :--- |
| V1 | `1×4` 横条（16:9，纯黑背景） | 1. `vfx_lotus_rain_team.png`<br>2. `vfx_xuanwu_array_team.png`<br>3. `vfx_revive_pillar.png`<br>4. `vfx_boss_warning_sigil.png` | 1 青莲甘霖翠绿花瓣雨；2 玄武蓝金八卦大护盾；3 金色冲天还魂光柱；4 猩红紫金BOSS蓄力预警法阵 |
| V2 | `1×4` 横条（16:9，纯黑背景） | 1. `vfx_boss_ten_thousand_swords.png`<br>2. `vfx_boss_purple_tribulation.png`<br>3. `vfx_boss_dragon_inferno.png`<br>4. `vfx_boss_chaos_annihilation.png` | 1 万道青白剑雨齐落；2 粗壮紫金九天雷柱劈落；3 席卷赤金龙息火浪；4 紫黑金裂空混沌湮灭漩涡 |

### 5.5 可选动态过场视频（1 支，Google Flow Veo，16:9 像素风，约 3–4 秒）

| # | 落地路径 (`web/public/assets/video/`) | 用途与触发点 | 视觉描述 |
| :-: | :--- | :--- | :--- |
| M1 | `fx-boss-encounter.mp4` + `fx-boss-encounter.webm` | 队长点击「开启秘境远征」进入 BOSS 战前 2.2 秒破阵入场过场（遵循 `dynamicVideo` / `reduceMotion` 偏好，可一键跳过） | 16-bit 像素古仙石门上紫金符文依次点亮，石门轰然裂开射出耀眼光芒，镜头缓缓推进秘境深渊 |

---

## 第六部分：分阶段实施与验收清单（供 GPT 执行参考）

### 阶段顺序建议
1. **阶段 A（Antigravity 先行）**：在 Google Flow 逐张（`x1`）生成上述 **11 张图片 + 1 支视频**，切图/抠底/压制为标准路径并提交至 `web/public/assets/`；
2. **阶段 B（GPT 实现后端 + 静态数据）**：
   - 落地 `V9__v030_team_secret_raids.sql` 与 `bosses.json` + `regions/monsters/events/skills/items/recipes.json` 扩展；
   - 实现 `TeamService / TeamController`（含升序行锁防死锁）与 `ChatService` `TEAM` 频道；
   - 实现 `SecretRaidManager / SecretRaidEngine / SecretRaidController` + `GameWebSocketHandler` 扩展（`TEAM_UPDATE`, `TEAM_INVITE`, `RAID_UPDATE`, `RAID_ACTION`）+ 25s 回合超时调度器；
   - 编写 JUnit 并发与核心链路测试（建队/入队/准备/开本扣钥/全员行动提前结算/超时自动普攻/治疗拉人/团灭护阵不删号/胜利独立掉落 + MVP 结算/队聊鉴权）。
3. **阶段 C（GPT 实现前端交互）**：
   - 更新 OpenAPI 契约（`npm --prefix web run api:check` 通过）；
   - 实现 `SecretRealmPanel.vue`、`RaidBattlePanel.vue`、在线邀战 Toast 弹窗、`ChatRoom.vue` 激活 `队伍` 频道、以及 `v0.2.7` 两处小文案优化；
   - 确认桌面 `1440×900` 与手机 `390×844` 零横向溢出、`npm --prefix web run build` 与 `mvn test` 全绿。
4. **阶段 D（Antigravity 双账号实测验收）**：
   - 启动本地服务，准备 2 个测试账号双窗口并发联机实测：建队 → 邀战 → 队内传音 → 扣钥开启 `太虚剑冢` → 协同释放治疗/护盾/普攻 → 验证击杀结算、MVP、独立掉落、重伤护阵与 `九霄仙墟` 终局探索。
