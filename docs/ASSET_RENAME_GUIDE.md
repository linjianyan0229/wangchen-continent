# 《望尘大陆》素材重命名与代码迁移执行文档（供 GPT 执行）

> 本文档是一份可直接交给 GPT / Codex 执行的完整改造规范。目标是将 `web/public/assets/` 下全部 **287 个运行时图片与视频素材** 重命名为对应场景、物品、功法、角色、妖兽、NPC 或特效的真实中文名称，并同步修改所有引用的配置、前后端代码、脚本与测试，确保零死链、零回归、便于后续整体迁移至 CDN。

---

## 一、核心目标与硬性约束

1. **命名规则**：
   - 将文件名主体改为游戏内对应的**真实中文名称**（去掉书名号 `《》`、空格与特殊字符 `<>:"/\|?*`），**保留原文件扩展名**（`.webp` / `.png` / `.mp4` / `.webm`）。
   - **功法图标与同名秘籍图标区分**：凡 `items.json` 中的独立秘籍图标与对应功法图标同名（如 `icon_cult_nine_heavens.png` 与 `icon_book_nine_heavens.png`），秘籍图标加 `_秘籍` 后缀（详见第五节表格，已校验零重名）。
   - **CDN 兼容性前提**：现代 OSS / COS / R2 / Cloudflare / Nginx 均支持 UTF-8 URL 编码（仓库内 `scripts/verify-static-assets.mjs` 第 77 行已使用 `encodeURIComponent` 逐段编码）。如果目标 CDN 或上游工具强制要求纯 ASCII 路径，请先与用户确认是否改为**无声调全拼连字符**（如 `青石荒野.webp` → `qing-shi-huang-ye.webp`、`回春丹.png` → `hui-chun-dan.png`）。
2. **严禁改动业务主键（`code`）**：
   - 绝对不要重命名数据库已存或业务代码使用的 `code`（例如 `wild_bluestone`、`elixir_hp_small`、`actor_cultivator_cyan`、`skill_sword_qi`、`sect_boss_vein_tiger`、`npc_herbalist_lin` 等）。
   - **只重命名物理素材文件**以及存储/拼装**文件名与路径**的字段与映射函数。
3. **保护原始切图源文件**：
   - `assets/pixel/` 和 `assets/video/raw/` 属于**原始图集与原视频**，默认**不要重命名**，以免破坏切图溯源；只需同步修改 `scripts/slice_pixel_assets.py`、`scripts/encode_scene_videos.py`、`scripts/verify_pixel_assets.py` 中的**输出文件名**（使以后重切/重压直接输出新名称）。
4. **CDN 迁移预留（建议顺手完成）**：
   - 建议在前端新增统一路径函数（如 `web/src/utils/assets.ts` 导出 `assetUrl(path)`），读取 `import.meta.env.VITE_ASSET_BASE_URL || '/assets/'`，并对每段路径安全 `encodeURIComponent`；未配置环境变量时仍保持同源 `/assets/...`，不改变现有 Docker / Nginx 测试环境部署。
5. **遵守仓库规则（`AGENTS.md`）**：
   - 禁止修改已执行的 Flyway 迁移脚本（`V1__*.sql` 等均不要改；本任务不需要改数据库结构，因为数据库存的是 `code`）。
   - 修改完成后必须运行本地检查，并按 `AGENTS.md` 完成远程测试服务器 Docker Compose 容器化部署与实测验证（严格脱敏，不含任何密码或 token）。

---

## 二、高危动态拼接点清单（最容易改挂，务必逐一改造）

除静态字符串替换外，下列 **12 处** 存在“代码根据 `code` 动态拼接文件名”或硬编码校验，**必须在重命名后改为查表或直接读取映射字段**：

| # | 文件与位置 | 当前逻辑（会挂的原因） | 改造要求 |
| --- | --- | --- | --- |
| 1 | `server/src/main/java/com/wangchen/gamedata/GameDataRegistry.java`（L431） | `check(text(npc, "portrait").equals("npcs/" + text(npc, "code") + ".png"), "人物立绘路径无效");` | 改为校验 `portrait` 位于 `npcs/` 下、以 `.png` 结尾且无 `..` / `:` 等非法字符（不要再强绑 `code`）。 |
| 2 | `server/src/main/java/com/wangchen/battle/BattleRoomManager.java`（L308） & `BattleSnapshotSimulator.java`（L74, L99） | `"actors/" + p.getAvatarCode() + ".png"`；默认回退 `"actors/monster_celestial_puppet.png"` | 增加 `avatarCode -> 新文件名` 映射表（`actor_cultivator_cyan`→`青衫剑修.png`、`actor_cultivator_white`→`白衣剑修.png`、`actor_cultivator_elder`→`墨袍道长.png`）；默认回退改为 `"actors/九霄镇天傀.png"`。 |
| 3 | `server/src/main/java/com/wangchen/tower/TowerService.java`（L179） | `"actors/sect_boss_" + BEASTS[tier] + ".png"` | 直接使用 `"actors/" + NAMES[tier] + ".png"`（与 `噬脉玄虎.png` 等一一对应），或显式维护 `PORTRAITS` 数组。 |
| 4 | `server/src/main/java/com/wangchen/raid/SecretRaidEngine.java`（L122, L206, L253） | 下发 `"vfx_revive_pillar"`、`"vfx_" + v.code().substring(6) + "_team"`、`"vfx_elixir_great_heal"` | 二选一：**推荐方案 A**：服务端仍下发逻辑 VFX code，前端 `RaidBattlePanel.vue` / `battleChoreography.ts` 查映射表转成中文文件名（更利于解耦与 CDN）；或方案 B：同步改下发值与 `bosses.json` 的 `vfxCode` 并更新前端与测试。**切勿改一半留一半。** |
| 5 | `server/src/test/java/com/wangchen/gamedata/GameDataRegistryTest.java`（L108, L207） | 断言 `icon == "icon_" + code + ".png"` 与 `icon == "icon_book_" + suffix + ".png"` | 改为断言 `icon` 非空、以 `.png` 结尾、无路径穿越、各自独立不冲突，且对应文件真实存在于 `web/public/assets/icons/`。 |
| 6 | `web/src/views/JourneyView.vue`（L58, L61, L196, L198, L201） | `'/assets/actors/' + player.avatarCode + '_meditate.png'` 及旧硬编码文件名 | `avatarCode` 经前端映射函数转为 `青衫剑修.png` / `青衫剑修_打坐.png`；同步替换 `scene-cave-idle*.webp`、`scene-explore-wild.webp`、`scene-cave-idle-loop` 及 4 个图标文件名。 |
| 7 | `web/src/types/chat.ts`（L41）、`web/src/components/FallenHall.vue`（L56）、`web/src/components/RankingPanel.vue`（L94） | `avatarCode.replace('actor_', 'avatar_') + '.png'` | 统一复用前端 `actorAvatarPath(avatarCode)` / `actorPortraitPath(avatarCode)` / `actorMeditatePath(avatarCode)` 映射函数（如 `src/utils/assets.ts`）。 |
| 8 | `web/src/components/SectPanel.vue`（L268）、`RaidBattlePanel.vue`（L242）、`SecretRealmPanel.vue`（L197） | `'/assets/actors/' + boss.bossCode + '.png'` 与 `'/assets/actors/' + m.avatarCode + '.png'` | 改为查映射表（镇宗妖兽 `sect_boss_*` → `噬脉玄虎.png` 等；队员 `avatarCode` → `青衫剑修.png` 等）。 |
| 9 | `web/src/views/GameShell.vue`（L232-236, L263, L268） & `web/src/views/AdminView.vue`（L13-17, L105） | `icon_${nav.icon}.png` / `icon_${entry.icon}.png` | 将 `navs` / `tabs` 数组中的 `icon` 字段直接改为完整新文件名（如 `'炼丹炉.png'`、`'青锋剑气.png'`），模板改为 `` `/assets/icons/${nav.icon}` ``。 |
| 10 | `web/src/components/TribulationPanel.vue`（L32, L43, L46, L165-166） | `` `/assets/video/fx-${film}.{webm,mp4}` `` | 改为映射 `'tribulation-lightning' -> '天劫落雷特效'`、`'breakthrough-ascend' -> '破境飞升特效'`。 |
| 11 | `web/src/components/battle/battleChoreography.ts`、`BattleVfxLayer.vue`、`ForgeChamberModal.vue`、`InventoryPanel.vue`、`RaidBattlePanel.vue` | 用 `v('xxx')` 生成 `'vfx_xxx'` 后直接拼 `'/assets/vfx/' + name + '.png'` | 建立统一的 `VFX_FILES: Record<string, string>`（逻辑特效码 → 中文文件名），并同步修改这 5 个文件与 `SecretRaidEngine.java`（如选方案 B）。 |
| 12 | `web/scripts/battle-vfx.test.mjs`（L177） & `web/scripts/battle-choreography.test.mjs`（L46） | 正则 `/^\/assets\/vfx\/(vfx_[a-z_]+)\.png$/` 及 `../public/assets/vfx/${name}.png` | 同步更新正则以支持中文/编码 URL，先 `decodeURIComponent` 再读取 `web/public/assets/vfx/` 下文件核验 PNG 头与 `256×256` 尺寸。 |

> **URL 编码与 CSS 注意事项**：
> - `BattlePanel.vue` L358 使用 `:style="{ backgroundImage: 'url(' + JSON.stringify(battleAsset(...)) + ')' }"`；需在 Chrome / Firefox / Safari 实测中文路径；
> - `SecretRealmPanel.vue` L158 与 `RaidBattlePanel.vue` L220 当前为无引号拼接 `url(/assets/' + region.background + ')`，请顺手补上引号或改为 `encodeURI` / `JSON.stringify`；
> - `verify-static-assets.mjs` 与新 `assetUrl()` 均推荐对路径段执行 `encodeURIComponent`。

---

## 三、全部受影响文件清单（按模块逐一修改）

### 3.1 前端入口与样式（2 个）
- `web/index.html`（L9 favicon → `/assets/icons/宗门令牌.png`）
- `web/src/styles/pixel-theme.css`（L6 `.welcome-scenery` → `/assets/scenes/灵泉洞府.webp`）

### 3.2 前端视图（4 个）
- `web/src/views/JourneyView.vue`
- `web/src/views/CreateRoleView.vue`
- `web/src/views/GameShell.vue`
- `web/src/views/AdminView.vue`

### 3.3 前端组件（22 个）
- `web/src/components/pixel/PixelSceneMedia.vue`（确认 `videoBase` 支持中文及正确拼接 `.webm` / `.mp4` 与 `poster`）
- `web/src/components/AdminCatalog.vue`（核对动态 `item.icon`）
- `web/src/components/AlchemyFurnace.vue`（`icon_alchemy_pillbox.png` → `丹匣.png`、`scene-alchemy-room.webp` → `炼丹室.webp`）
- `web/src/components/BreakthroughControl.vue`（`fx-breakthrough-ascend` → `破境飞升特效`、`icon_elixir_breakthrough.png` → `破境丹.png`）
- `web/src/components/FallenHall.vue`（改用头像映射函数）
- `web/src/components/ForgeChamberModal.vue`（`scene-forge-chamber.webp` → `洞府器房.webp`、`npc_fire_forger.png` → `炎无极.png`、4 个锻造 VFX）
- `web/src/components/InventoryPanel.vue`（`icon_storage_bag.png` → `储物袋.png`、`icon_recycle_furnace.png` → `回收熔炉.png`、3 个丹药 VFX）
- `web/src/components/MailModal.vue`（`icon_spirit_stone.png` → `灵石.png`、`icon_storage_bag.png` → `储物袋.png`、`icon_mail_scroll.png` → `山门飞书.png`）
- `web/src/components/MarketPanel.vue`（`scene-market-street.webp` → `坊市长街.webp`、`scene-market-street-loop` → `坊市长街循环`、`icon_market_scale.png` → `坊市秤砣.png`、`icon_spirit_stone.png` → `灵石.png`）
- `web/src/components/RaidBattlePanel.vue`（`fx-boss-encounter.mp4` → `首领登场过场.mp4`、`icon_boss_skull.png` → `首领骷髅.png`、`vfx_boss_warning_sigil.png` → `特效_首领蓄力警示.png`、队员立绘、VFX 映射）
- `web/src/components/RankingPanel.vue`（`scene-ranking-hall.webp` → `天骄仙碑殿.webp`、`icon_duel_swords.png` → `演武双剑.png`、头像映射）
- `web/src/components/SecretRealmPanel.vue`（`icon_team_banner.png` → `组队战旗.png`、队员立绘、`url(...)` 补引号）
- `web/src/components/SectPanel.vue`（`scene-sect-hall.webp` → `宗门大殿.webp`、`scene-sect-hall-loop` → `宗门大殿循环`、`icon_sect_token.png`、`icon_sect_treasury.png`、`icon_sect_boss_horn.png`、`icon_sect_vein.png`、镇宗妖兽映射）
- `web/src/components/SkillsPanel.vue`（默认回退 `icon_skill_scroll.png` → `功法书卷.png`）
- `web/src/components/StoryCodexModal.vue`（核对 `npc.portrait` 正确读取新路径）
- `web/src/components/TowerPanel.vue`（`scene-demon-tower.webp` → `锁妖塔.webp`、默认回退 `monster_demon_wolf.png` → `赤眼妖狼.png`）
- `web/src/components/TribulationPanel.vue`（`icon_tribulation_cloud.png` → `天劫雷云.png`、`icon_escape_ward.png` → `散功避劫符印.png`、视频名映射）
- `web/src/components/battle/BattlePanel.vue`（默认回退、`vfx_shield_aura.png`、`icon_item_substitute_doll.png`、`icon_storage_bag.png`）
- `web/src/components/battle/BattleUnitCard.vue`（默认回退 `monster_demon_wolf.png` / `actor_cultivator_cyan.png`）
- `web/src/components/battle/BattleVfxLayer.vue`（VFX 文件名映射）
- `web/src/components/social/Treasure.vue`（默认回退 `icon_storage_bag.png` → `储物袋.png`）

### 3.4 前端 TS 工具与类型（建议新增 `web/src/utils/assets.ts`）
- `web/src/components/battle/battleChoreography.ts`
- `web/src/components/battle/battleSnapshot.ts`（更新默认回退名 + 可选支持 `VITE_ASSET_BASE_URL`）
- `web/src/types/chat.ts`
- `web/src/utils/sectIdentity.ts`（5 枚炼丹师徽章文件名）

### 3.5 后端 Java 与测试（6 个）
- `server/src/main/java/com/wangchen/gamedata/GameDataRegistry.java`
- `server/src/main/java/com/wangchen/battle/BattleRoomManager.java`
- `server/src/main/java/com/wangchen/battle/BattleSnapshotSimulator.java`
- `server/src/main/java/com/wangchen/tower/TowerService.java`
- `server/src/main/java/com/wangchen/raid/SecretRaidEngine.java`（如选方案 A 则仅在前端做 VFX 文件名映射，此处无需改动）
- `server/src/test/java/com/wangchen/gamedata/GameDataRegistryTest.java`

### 3.6 游戏静态数据配置（7 个 JSON）
- `server/src/main/resources/game-data/regions.json`（改 10 处 `background`）
- `server/src/main/resources/game-data/monsters.json`（改 8 处 `portrait`）
- `server/src/main/resources/game-data/bosses.json`（改 4 处 `portrait`；`vfxCode` 按所选方案 A/B 决定是否保持逻辑码）
- `server/src/main/resources/game-data/npcs.json`（改 6 处 `portrait`）
- `server/src/main/resources/game-data/events.json`（改全部 30 处 `npcPortrait`）
- `server/src/main/resources/game-data/skills.json`（改全部 25 处 `icon`）
- `server/src/main/resources/game-data/items.json`（改全部 121 处 `icon`）

### 3.7 脚本、测试与文档（7 个）
- `scripts/slice_pixel_assets.py`（更新输出文件名，不改原始源图名）
- `scripts/encode_scene_videos.py`（更新 `POSTER`、`LIMITS` 与输出文件名，不改 `assets/video/raw/` 源文件名）
- `scripts/verify_pixel_assets.py`（更新预期输出文件名与绑定断言）
- `scripts/verify-static-assets.mjs`（更新 `expansion`、`raidAssets` 与 `fx-tribulation-lightning` 清单）
- `web/scripts/battle-choreography.test.mjs`
- `web/scripts/battle-vfx.test.mjs`
- `docs/PIXEL_ASSETS.md`（同步更新清单说明）

---

## 四、推荐执行顺序（GPT 按此步骤操作）

1. **检查工作区**：确认 git 状态干净，不要和无关改动混在一起。
2. **新增集中映射工具**（如 `web/src/utils/assets.ts`）：集中管理 `ACTOR_FILES`、`SECT_BOSS_FILES`、`VFX_FILES`、`VIDEO_FILES` 及可选 `assetUrl()` 基址函数（默认 `/assets/`）。
3. **批量重命名 `web/public/assets/` 下的全部 287 个文件**：严格按下方第五节映射表执行（建议用 Python 脚本读取映射表执行原子重命名并检查“源存在、目标不冲突、重命名后总数仍为 287”）。
4. **同步更新 7 个 `game-data/*.json`**：只改 `background`、`portrait`、`npcPortrait`、`icon`（以及按方案决定的 `vfxCode`），**不要改动任何 `code` / `itemCode` / `skillCode` / `regionCode` / `npcCode` / `bossCode`**。
5. **修改后端 Java 代码与测试**：完成第二节 #1～#5。
6. **修改前端代码与样式**：完成第二节 #6～#11 与第三节全部清单。
7. **修改管线脚本与前端测试**：完成第二节 #12 与 3.7 节脚本更新。
8. **全量残留扫描**：搜索 `web/src/`、`web/index.html`、`web/scripts/`、`server/src/`、`scripts/` 中是否还残留任何旧文件名（`icon_`、`actor_`、`avatar_`、`monster_`、`boss_`、`sect_boss_`、`npc_`、`scene-`、`fx-`、`vfx_` 作为路径使用的地方），逐条确认无遗漏死链。
9. **本地验证**：
   - `server/`：`mvn test`（含 `GameDataRegistryTest`）
   - `web/`：`npm run build`、`npm run test:combat`、`npm run api:check`
   - `scripts/verify_pixel_assets.py`（如已安装 `.local/pixel-venv`）
   - 本地预览后运行 `node scripts/verify-static-assets.mjs`
10. **测试服务器部署与实测（按 `AGENTS.md`）**：
    - Docker Compose 部署到测试服务器并确认容器 `healthy`；
    - 重点实测中文路径在 Nginx `/assets/` 下的 HTTP 200、MIME 类型与浏览器控制台 0 报错（覆盖：登录/创角背景、洞府打坐与循环视频、探索切换地图、战斗立绘与四阶段 VFX、储物袋/功法/器房/丹炉、宗门大殿/镇宗妖兽、坊市视频、锁妖塔、天骄榜、秘境组队与登场视频、渡劫落雷与破境视频、管理后台、飞书邮件、奇缘 NPC 立绘）。

---

## 五、完整重命名映射表（共 287 个运行时文件，已校验零缺失、零重复）


### 5.1 场景背景图（`scenes/`，18 张 `.webp`）

| 原文件名 | 新文件名 | 对应说明 / 绑定来源 |
| --- | --- | --- |
| `scene-alchemy-room.webp` | `炼丹室.webp` | 炼丹炉弹窗背景（AlchemyFurnace.vue） |
| `scene-cave-idle-loop-poster.webp` | `灵泉洞府动态首帧.webp` | 洞府循环视频首帧海报（JourneyView.vue, encode_scene_videos.py） |
| `scene-cave-idle.webp` | `灵泉洞府.webp` | 登录/创角背景、洞府静态背景（pixel-theme.css, JourneyView.vue） |
| `scene-crimson-ridge.webp` | `赤炎古道.webp` | regions.json: `crimson_ridge`（赤炎古道） |
| `scene-demon-tower.webp` | `锁妖塔.webp` | 锁妖塔顶部横幅背景（TowerPanel.vue） |
| `scene-explore-wild.webp` | `青石荒野.webp` | regions.json: `wild_bluestone`（青石荒野） |
| `scene-forge-chamber.webp` | `洞府器房.webp` | 器房锻造弹窗头部背景（ForgeChamberModal.vue） |
| `scene-market-street.webp` | `坊市长街.webp` | 坊市静态封面/视频海报（MarketPanel.vue） |
| `scene-mist-bamboo.webp` | `幽雾竹林.webp` | regions.json: `mist_bamboo`（幽雾竹林） |
| `scene-nine-heavens-ruin.webp` | `九霄仙墟.webp` | regions.json: `nine_heavens_ruin`（九霄仙墟） |
| `scene-ranking-hall.webp` | `天骄仙碑殿.webp` | 天骄榜顶部横幅背景（RankingPanel.vue） |
| `scene-secret-chaos-gate.webp` | `混沌仙墟.webp` | regions.json: `secret_chaos_gate`（混沌仙墟） |
| `scene-secret-dragon-ruin.webp` | `赤炎龙墟.webp` | regions.json: `secret_dragon_ruin`（赤炎龙墟） |
| `scene-secret-sword-tomb.webp` | `太虚剑冢.webp` | regions.json: `secret_sword_tomb`（太虚剑冢） |
| `scene-secret-thunder-palace.webp` | `紫霄雷宫.webp` | regions.json: `secret_thunder_palace`（紫霄雷宫） |
| `scene-sect-hall.webp` | `宗门大殿.webp` | 宗门页面封面与管理后台顶部背景（SectPanel.vue, AdminView.vue） |
| `scene-thunder-abyss.webp` | `落雷绝渊.webp` | regions.json: `thunder_abyss`（落雷绝渊） |
| `scene-void-star-sea.webp` | `太虚星海.webp` | regions.json: `void_star_sea`（太虚星海） |

### 5.2 角色、妖兽与首领立绘/头像（`actors/`，25 张 `.png`）

| 原文件名 | 新文件名 | 对应说明 / 绑定来源 |
| --- | --- | --- |
| `actor_cultivator_cyan.png` | `青衫剑修.png` | 玩家形象立绘（CreateRoleView, Battle, Raid, SecretRealm, GameShell） |
| `actor_cultivator_cyan_meditate.png` | `青衫剑修_打坐.png` | 洞府打坐立绘（JourneyView） |
| `actor_cultivator_elder.png` | `墨袍道长.png` | 玩家形象立绘（CreateRoleView, Battle, Raid, SecretRealm, GameShell） |
| `actor_cultivator_elder_meditate.png` | `墨袍道长_打坐.png` | 洞府打坐立绘（JourneyView） |
| `actor_cultivator_white.png` | `白衣剑修.png` | 玩家形象立绘（CreateRoleView, Battle, Raid, SecretRealm, GameShell） |
| `actor_cultivator_white_meditate.png` | `白衣剑修_打坐.png` | 洞府打坐立绘（JourneyView） |
| `avatar_cultivator_cyan.png` | `青衫剑修_头像.png` | 顶栏/聊天/排行榜/英灵碑头像（GameShell, chat.ts, RankingPanel, FallenHall） |
| `avatar_cultivator_elder.png` | `墨袍道长_头像.png` | 顶栏/聊天/排行榜/英灵碑头像（GameShell, chat.ts, RankingPanel, FallenHall） |
| `avatar_cultivator_white.png` | `白衣剑修_头像.png` | 顶栏/聊天/排行榜/英灵碑头像（GameShell, chat.ts, RankingPanel, FallenHall） |
| `boss_ancient_flame_dragon.png` | `焚天古龙残躯.png` | bosses.json: `boss_ancient_flame_dragon`（焚天古龙残躯） |
| `boss_chaos_demon_lord.png` | `混沌天魔投影.png` | bosses.json: `boss_chaos_demon_lord`（混沌天魔投影） |
| `boss_sword_sovereign.png` | `太虚剑尊残魂.png` | bosses.json: `boss_sword_sovereign`（太虚剑尊残魂） |
| `boss_thunder_emperor.png` | `紫霄雷帝法相.png` | bosses.json: `boss_thunder_emperor`（紫霄雷帝法相） |
| `monster_celestial_puppet.png` | `九霄镇天傀.png` | monsters.json: `monster_celestial_puppet`（九霄镇天傀） |
| `monster_demon_wolf.png` | `赤眼妖狼.png` | monsters.json: `monster_demon_wolf`（赤眼妖狼） |
| `monster_flame_wyrm.png` | `赤炎蛟蛇.png` | monsters.json: `monster_flame_wyrm`（赤炎蛟蛇） |
| `monster_spirit_deer.png` | `幽林灵鹿.png` | monsters.json: `monster_spirit_deer`（幽林灵鹿） |
| `monster_stone_golem.png` | `青苔石傀.png` | monsters.json: `monster_stone_golem`（青苔石傀） |
| `monster_thunder_leopard.png` | `雷纹玄豹.png` | monsters.json: `monster_thunder_leopard`（雷纹玄豹） |
| `monster_void_phoenix.png` | `太初焚天凰.png` | monsters.json: `monster_void_phoenix`（太初焚天凰） |
| `monster_void_sword_spirit.png` | `太虚剑灵.png` | monsters.json: `monster_void_sword_spirit`（太虚剑灵） |
| `sect_boss_chaos_star_beast.png` | `混沌星兽.png` | 镇宗妖兽/锁妖塔守关（SectBossBattle.java, TowerService.java, SectPanel.vue） |
| `sect_boss_crimson_wyrm.png` | `赤炎煌蛟.png` | 镇宗妖兽/锁妖塔守关（SectBossBattle.java, TowerService.java, SectPanel.vue） |
| `sect_boss_nether_ape.png` | `九幽镇岳魔猿.png` | 镇宗妖兽/锁妖塔守关（SectBossBattle.java, TowerService.java, SectPanel.vue） |
| `sect_boss_vein_tiger.png` | `噬脉玄虎.png` | 镇宗妖兽/锁妖塔守关（SectBossBattle.java, TowerService.java, SectPanel.vue） |

### 5.3 NPC 人物立绘（`npcs/`，6 张 `.png`）

| 原文件名 | 新文件名 | 对应说明 / 绑定来源 |
| --- | --- | --- |
| `npc_bamboo_maiden.png` | `苏清音.png` | npcs.json: `npc_bamboo_maiden`（苏清音） |
| `npc_fire_forger.png` | `炎无极.png` | npcs.json: `npc_fire_forger`（炎无极） |
| `npc_herbalist_lin.png` | `林悬壶.png` | npcs.json: `npc_herbalist_lin`（林悬壶） |
| `npc_market_merchant.png` | `钱多宝.png` | npcs.json: `npc_market_merchant`（钱多宝） |
| `npc_star_astrologer.png` | `玄微子.png` | npcs.json: `npc_star_astrologer`（玄微子） |
| `npc_sword_vagrant.png` | `沈沧澜.png` | npcs.json: `npc_sword_vagrant`（沈沧澜） |

### 5.4 物品、功法、丹药、徽章与 UI 图标（`icons/`，163 张 `.png`）

| 原文件名 | 新文件名 | 对应说明 / 绑定来源 |
| --- | --- | --- |
| `icon_alchemy_furnace.png` | `炼丹炉.png` | 洞府入口与左侧导航“洞府修行”（JourneyView, GameShell） |
| `icon_alchemy_pillbox.png` | `丹匣.png` | 炼丹师默认未认证图标（AlchemyFurnace.vue） |
| `icon_badge_alchemist_jr.png` | `徽章_初级炼丹师.png` | 炼丹师徽章（sectIdentity.ts） |
| `icon_badge_alchemist_master.png` | `徽章_丹道宗师.png` | 炼丹师徽章（sectIdentity.ts） |
| `icon_badge_alchemist_mid.png` | `徽章_中级炼丹师.png` | 炼丹师徽章（sectIdentity.ts） |
| `icon_badge_alchemist_saint.png` | `徽章_丹圣.png` | 炼丹师徽章（sectIdentity.ts） |
| `icon_badge_alchemist_sr.png` | `徽章_高级炼丹师.png` | 炼丹师徽章（sectIdentity.ts） |
| `icon_book_azure.png` | `青云吐纳功.png` | items.json: `book_azure_cultivation`（《青云吐纳功》） |
| `icon_book_azure_lotus_heart.png` | `青莲净世心经_秘籍.png` | items.json: `book_azure_lotus_heart`（《青莲净世心经》）（与同名功法图标区分） |
| `icon_book_blazing_yang.png` | `赤阳炼气诀_秘籍.png` | items.json: `book_blazing_yang`（《赤阳炼气诀》）（与同名功法图标区分） |
| `icon_book_earth_bastion.png` | `厚土镇岳诀残卷.png` | items.json: `book_earth_bastion`（《厚土镇岳诀残卷》） |
| `icon_book_immortal_ascension.png` | `渡劫证道经_秘籍.png` | items.json: `book_immortal_ascension`（《渡劫证道经》）（与同名功法图标区分） |
| `icon_book_lotus_rain.png` | `青莲甘霖术残卷.png` | items.json: `book_lotus_rain`（《青莲甘霖术残卷》） |
| `icon_book_metal_sword_array.png` | `庚金剑阵残卷.png` | items.json: `book_metal_sword_array`（《庚金剑阵残卷》） |
| `icon_book_nine_heavens.png` | `九霄太初真经_秘籍.png` | items.json: `book_nine_heavens`（《九霄太初真经》）（与同名功法图标区分） |
| `icon_book_thunder.png` | `九霄引雷残卷.png` | items.json: `book_thunder_skill`（《九霄引雷残卷》） |
| `icon_book_void_sword_fall.png` | `太虚诛仙剑图.png` | items.json: `book_void_sword_fall`（《太虚诛仙剑图》） |
| `icon_book_water_mirror.png` | `玄水灵潮术残卷.png` | items.json: `book_water_mirror`（《玄水灵潮术残卷》） |
| `icon_book_wind_blade.png` | `疾风断空刃残卷.png` | items.json: `book_wind_blade`（《疾风断空刃残卷》） |
| `icon_book_wind_cloud.png` | `风云御虚诀_秘籍.png` | items.json: `book_wind_cloud`（《风云御虚诀》）（与同名功法图标区分） |
| `icon_book_wood_vine_bloom.png` | `青木枯荣印残卷.png` | items.json: `book_wood_vine_bloom`（《青木枯荣印残卷》） |
| `icon_book_xuanwu_array.png` | `玄武镇海阵图.png` | items.json: `book_xuanwu_array`（《玄武镇海阵图》） |
| `icon_book_xuanwu_breath.png` | `玄武龟息功_秘籍.png` | items.json: `book_xuanwu_breath`（《玄武龟息功》）（与同名功法图标区分） |
| `icon_boss_skull.png` | `首领骷髅.png` | 秘境 Boss 血条标记（RaidBattlePanel.vue） |
| `icon_cult_azure_lotus_heart.png` | `青莲净世心经.png` | skills.json: `cult_azure_lotus_heart`（青莲净世心经） |
| `icon_cult_blazing_yang.png` | `赤阳炼气诀.png` | skills.json: `cult_blazing_yang`（赤阳炼气诀） |
| `icon_cult_chaos_sutra.png` | `太虚混沌经.png` | 共用：功法 cult_chaos_sutra 与秘籍 book_chaos_sutra |
| `icon_cult_immortal_ascension.png` | `渡劫证道经.png` | skills.json: `cult_immortal_ascension`（渡劫证道经） |
| `icon_cult_nine_heavens.png` | `九霄太初真经.png` | skills.json: `cult_nine_heavens`（九霄太初真经） |
| `icon_cult_purple_star.png` | `紫微星辰诀.png` | 共用：功法 cult_purple_star 与秘籍 book_purple_star |
| `icon_cult_wind_cloud.png` | `风云御虚诀.png` | skills.json: `cult_wind_cloud`（风云御虚诀） |
| `icon_cult_xuanwu_breath.png` | `玄武龟息功.png` | skills.json: `cult_xuanwu_breath`（玄武龟息功） |
| `icon_duel_swords.png` | `演武双剑.png` | 天骄榜演武战报按钮（RankingPanel.vue） |
| `icon_elixir_battle_atk_mid.png` | `赤焰焚锋丹.png` | items.json: `elixir_battle_atk_mid`（赤焰焚锋丹） |
| `icon_elixir_battle_berserk.png` | `燃血天罡丹.png` | items.json: `elixir_battle_berserk`（燃血天罡丹） |
| `icon_elixir_battle_def.png` | `玄龟护元丹.png` | items.json: `elixir_battle_def`（玄龟护元丹） |
| `icon_elixir_battle_def_mid.png` | `寒玉玄甲丹.png` | items.json: `elixir_battle_def_mid`（寒玉玄甲丹） |
| `icon_elixir_battle_fury.png` | `天罡破军丹.png` | items.json: `elixir_battle_fury`（天罡破军丹） |
| `icon_elixir_battle_shield.png` | `玄冥护盾丹.png` | items.json: `elixir_battle_shield`（玄冥护盾丹） |
| `icon_elixir_battle_spd.png` | `缩地神行丹.png` | items.json: `elixir_battle_spd`（缩地神行丹） |
| `icon_elixir_battle_spd_high.png` | `星遁流光丹.png` | items.json: `elixir_battle_spd_high`（星遁流光丹） |
| `icon_elixir_breakthrough.png` | `破境丹.png` | items.json: `elixir_breakthrough`（破境丹） |
| `icon_elixir_breakthrough_supreme.png` | `无量登仙丹.png` | items.json: `elixir_breakthrough_supreme`（无量登仙丹） |
| `icon_elixir_chaos_all_stat.png` | `混沌造化丹.png` | items.json: `elixir_chaos_all_stat`（混沌造化丹） |
| `icon_elixir_dual_medium.png` | `玉髓双生丹.png` | items.json: `elixir_dual_medium`（玉髓双生丹） |
| `icon_elixir_dual_small.png` | `青露调息丹.png` | items.json: `elixir_dual_small`（青露调息丹） |
| `icon_elixir_dual_supreme.png` | `九天清源丹.png` | items.json: `elixir_dual_supreme`（九天清源丹） |
| `icon_elixir_dujie.png` | `九转渡劫金丹.png` | items.json: `elixir_dujie`（九转渡劫金丹） |
| `icon_elixir_hp.png` | `回春丹.png` | items.json: `elixir_hp_small`（回春丹） |
| `icon_elixir_hp_large.png` | `生生造化丹.png` | items.json: `elixir_hp_large`（生生造化丹） |
| `icon_elixir_hp_medium.png` | `大还丹.png` | items.json: `elixir_hp_medium`（大还丹） |
| `icon_elixir_hp_supreme.png` | `九转回天丹.png` | items.json: `elixir_hp_supreme`（九转回天丹） |
| `icon_elixir_huashen.png` | `化神天丹.png` | items.json: `elixir_huashen`（化神天丹） |
| `icon_elixir_mp.png` | `回灵丹.png` | items.json: `elixir_mp_small`（回灵丹） |
| `icon_elixir_mp_large.png` | `太虚聚灵丹.png` | items.json: `elixir_mp_large`（太虚聚灵丹） |
| `icon_elixir_mp_medium.png` | `紫元聚灵丹.png` | items.json: `elixir_mp_medium`（紫元聚灵丹） |
| `icon_elixir_mp_supreme.png` | `仙源凝露丹.png` | items.json: `elixir_mp_supreme`（仙源凝露丹） |
| `icon_elixir_perm_atk.png` | `庚金淬锋丹.png` | items.json: `elixir_perm_atk`（庚金淬锋丹） |
| `icon_elixir_perm_def.png` | `厚土金刚丹.png` | items.json: `elixir_perm_def`（厚土金刚丹） |
| `icon_elixir_perm_hp.png` | `锻骨血参丹.png` | items.json: `elixir_perm_hp`（锻骨血参丹） |
| `icon_elixir_perm_huashen.png` | `化神凝元丹.png` | items.json: `elixir_perm_huashen`（化神凝元丹） |
| `icon_elixir_perm_mp.png` | `拓脉聚元丹.png` | items.json: `elixir_perm_mp`（拓脉聚元丹） |
| `icon_elixir_perm_spd.png` | `疾风洗髓丹.png` | items.json: `elixir_perm_spd`（疾风洗髓丹） |
| `icon_elixir_perm_yuanying.png` | `元婴洗脉丹.png` | items.json: `elixir_perm_yuanying`（元婴洗脉丹） |
| `icon_elixir_raid_immortal_tea.png` | `太初仙元露.png` | items.json: `elixir_raid_immortal_tea`（太初仙元露） |
| `icon_elixir_revive_dew.png` | `九转还魂露.png` | items.json: `elixir_revive_dew`（九转还魂露） |
| `icon_elixir_revive_supreme.png` | `造化回生丹.png` | items.json: `elixir_revive_supreme`（造化回生丹） |
| `icon_elixir_saint_all_stat.png` | `鸿蒙混元丹.png` | items.json: `elixir_saint_all_stat`（鸿蒙混元丹） |
| `icon_elixir_saint_incense.png` | `太初悟道香.png` | items.json: `elixir_saint_incense`（太初悟道香） |
| `icon_elixir_thunder_ward.png` | `护心避雷丹.png` | items.json: `elixir_thunder_ward`（护心避雷丹） |
| `icon_elixir_thunder_ward_master.png` | `太乙避劫仙丹.png` | items.json: `elixir_thunder_ward_master`（太乙避劫仙丹） |
| `icon_elixir_thunder_ward_plus.png` | `九霄避劫金丹.png` | items.json: `elixir_thunder_ward_plus`（九霄避劫金丹） |
| `icon_elixir_tonic.png` | `凝元散.png` | items.json: `elixir_minor_tonic`（凝元散） |
| `icon_elixir_yuanying.png` | `凝婴灵丹.png` | items.json: `elixir_yuanying`（凝婴灵丹） |
| `icon_equip_azure_jade.png` | `青云灵佩.png` | items.json: `equip_azure_jade`（青云灵佩） |
| `icon_equip_bamboo_robe.png` | `青竹云纹袍.png` | items.json: `equip_bamboo_robe`（青竹云纹袍） |
| `icon_equip_bronze_mirror.png` | `八卦护心镜.png` | items.json: `equip_bronze_mirror`（八卦护心镜） |
| `icon_equip_celestial_ring.png` | `太初星环.png` | items.json: `equip_celestial_ring`（太初星环） |
| `icon_equip_chaos_bell.png` | `混沌镇界钟.png` | items.json: `equip_chaos_bell`（混沌镇界钟） |
| `icon_equip_chaos_lotus_lamp.png` | `混沌青莲灯.png` | items.json: `equip_chaos_lotus_lamp`（混沌青莲灯） |
| `icon_equip_creation_jade_disc.png` | `造化玉碟残片.png` | items.json: `equip_creation_jade_disc`（造化玉碟残片） |
| `icon_equip_crimson_saber.png` | `赤炎断岳刀.png` | items.json: `equip_crimson_saber`（赤炎断岳刀） |
| `icon_equip_dao_breaker_sword.png` | `渡劫破道剑.png` | items.json: `equip_dao_breaker_sword`（渡劫破道剑） |
| `icon_equip_dao_source_crown.png` | `太初道源冠.png` | items.json: `equip_dao_source_crown`（太初道源冠） |
| `icon_equip_dragon_cuirass.png` | `赤龙鳞心甲.png` | items.json: `equip_dragon_cuirass`（赤龙鳞心甲） |
| `icon_equip_dragon_scale_robe.png` | `焚天龙鳞袍.png` | items.json: `equip_dragon_scale_robe`（焚天龙鳞袍） |
| `icon_equip_dragon_soul_seal.png` | `古龙镇魂印.png` | items.json: `equip_dragon_soul_seal`（古龙镇魂印） |
| `icon_equip_earth_jade_pendant.png` | `地火玉珏.png` | items.json: `equip_earth_jade_pendant`（地火玉珏） |
| `icon_equip_ember_orb.png` | `赤炎火珠.png` | items.json: `equip_ember_orb`（赤炎火珠） |
| `icon_equip_frost_armor.png` | `玄霜星纹甲.png` | items.json: `equip_frost_armor`（玄霜星纹甲） |
| `icon_equip_huashen_blade.png` | `紫微断星刃.png` | items.json: `equip_huashen_blade`（紫微断星刃） |
| `icon_equip_immortal_aegis.png` | `九霄玄仙甲.png` | items.json: `equip_immortal_aegis`（九霄玄仙甲） |
| `icon_equip_iron_bagua_disc.png` | `玄铁八卦盘.png` | items.json: `equip_iron_bagua_disc`（玄铁八卦盘） |
| `icon_equip_jade_sword.png` | `青锋玉剑.png` | items.json: `equip_jade_sword`（青锋玉剑） |
| `icon_equip_lotus_whisk.png` | `青莲拂尘.png` | items.json: `equip_lotus_whisk`（青莲拂尘） |
| `icon_equip_mountain_halberd.png` | `焚岳重戟.png` | items.json: `equip_mountain_halberd`（焚岳重戟） |
| `icon_equip_nine_heavens_sword.png` | `九霄御雷剑.png` | items.json: `equip_nine_heavens_sword`（九霄御雷剑） |
| `icon_equip_nine_nether_seal.png` | `九幽镇岳印.png` | items.json: `equip_nine_nether_seal`（九幽镇岳印） |
| `icon_equip_phoenix_cloak.png` | `焚天凰羽衣.png` | items.json: `equip_phoenix_cloak`（焚天凰羽衣） |
| `icon_equip_phoenix_mirror.png` | `涅槃玄凰镜.png` | items.json: `equip_phoenix_mirror`（涅槃玄凰镜） |
| `icon_equip_primordial_sword.png` | `太初斩道剑.png` | items.json: `equip_primordial_sword`（太初斩道剑） |
| `icon_equip_star_jade_ring.png` | `星渊玉心戒.png` | items.json: `equip_star_jade_ring`（星渊玉心戒） |
| `icon_equip_star_river_pendant.png` | `星河聚灵坠.png` | items.json: `equip_star_river_pendant`（星河聚灵坠） |
| `icon_equip_sword_box.png` | `太虚剑匣.png` | items.json: `equip_sword_box`（太虚剑匣） |
| `icon_equip_sword_sovereign_blade.png` | `剑尊残锋剑.png` | items.json: `equip_sword_sovereign_blade`（剑尊残锋剑） |
| `icon_equip_thunder_crown.png` | `紫霄雷冠.png` | items.json: `equip_thunder_crown`（紫霄雷冠） |
| `icon_equip_thunder_plate.png` | `惊雷铁壁甲.png` | items.json: `equip_thunder_plate`（惊雷铁壁甲） |
| `icon_equip_thunder_silk_armor.png` | `紫电金丝甲.png` | items.json: `equip_thunder_silk_armor`（紫电金丝甲） |
| `icon_equip_thunder_spear.png` | `紫电龙吟枪.png` | items.json: `equip_thunder_spear`（紫电龙吟枪） |
| `icon_equip_tribulation_jade.png` | `渡劫护心佩.png` | items.json: `equip_tribulation_jade`（渡劫护心佩） |
| `icon_equip_wind_pendant.png` | `清风玉佩.png` | items.json: `equip_wind_pendant`（清风玉佩） |
| `icon_equip_xuanwu_armor.png` | `玄武天罡铠.png` | items.json: `equip_xuanwu_armor`（玄武天罡铠） |
| `icon_escape_ward.png` | `散功避劫符印.png` | 渡劫散功避劫按钮（TribulationPanel.vue） |
| `icon_forge_anvil.png` | `洞府锻砧.png` | 洞府器房入口（JourneyView.vue） |
| `icon_item_lightning_talisman.png` | `引雷避劫符.png` | items.json: `item_lightning_talisman`（引雷避劫符） |
| `icon_item_substitute_doll.png` | `替劫灵偶.png` | items.json: `item_substitute_doll`（替劫灵偶） |
| `icon_key_chaos_gate.png` | `混沌仙门金钥.png` | items.json: `token_key_chaos_gate`（混沌仙门金钥） |
| `icon_key_dragon_ruin.png` | `赤炎龙墟赤钥.png` | items.json: `token_key_dragon_ruin`（赤炎龙墟赤钥） |
| `icon_key_thunder_palace.png` | `紫霄雷宫玉钥.png` | items.json: `token_key_thunder_palace`（紫霄雷宫玉钥） |
| `icon_mail_scroll.png` | `山门飞书.png` | 顶栏/更多菜单/管理后台广告/邮件空状态（GameShell, MailModal, AdminView） |
| `icon_market_scale.png` | `坊市秤砣.png` | 坊市标题与左侧导航（MarketPanel, GameShell） |
| `icon_mat_chaos_crystal.png` | `混沌仙晶.png` | items.json: `mat_chaos_crystal`（混沌仙晶） |
| `icon_mat_dragon_marrow.png` | `古蛟真髓.png` | items.json: `mat_dragon_marrow`（古蛟真髓） |
| `icon_mat_earth_ember.png` | `地火赤晶.png` | items.json: `mat_earth_ember`（地火赤晶） |
| `icon_mat_frost_lotus.png` | `寒潭冰莲.png` | items.json: `mat_frost_lotus`（寒潭冰莲） |
| `icon_mat_immortal_jade.png` | `九霄仙玉.png` | items.json: `mat_immortal_jade`（九霄仙玉） |
| `icon_mat_jade_marrow.png` | `青玉石髓.png` | items.json: `mat_jade_marrow`（青玉石髓） |
| `icon_mat_monster_core.png` | `妖兽内丹.png` | items.json: `mat_monster_core`（妖兽内丹） |
| `icon_mat_phoenix_feather.png` | `赤凰灵羽.png` | items.json: `mat_phoenix_feather`（赤凰灵羽） |
| `icon_mat_reforge_stone.png` | `洗练灵石.png` | items.json: `mat_reforge_stone`（洗练灵石） |
| `icon_mat_spirit_dew.png` | `青竹灵露.png` | items.json: `mat_spirit_dew`（青竹灵露） |
| `icon_mat_spirit_herb.png` | `百年灵草.png` | items.json: `mat_spirit_herb`（百年灵草） |
| `icon_mat_star_sand.png` | `太虚星砂.png` | items.json: `mat_star_sand`（太虚星砂） |
| `icon_mat_thunder_wood.png` | `雷击桃木.png` | items.json: `mat_thunder_wood`（雷击桃木） |
| `icon_rank_trophy.png` | `天骄玉碑.png` | 天骄榜左侧导航（GameShell.vue） |
| `icon_recycle_furnace.png` | `回收熔炉.png` | 储物袋批量回收图标（InventoryPanel.vue） |
| `icon_scroll_double_exp.png` | `悟道灵香.png` | items.json: `item_incense_exp_boost`（悟道灵香） |
| `icon_secret_key.png` | `秘境古钥.png` | items.json: `token_secret_key`（秘境古钥） |
| `icon_sect_boss_horn.png` | `镇宗号角.png` | 宗门“镇宗妖兽”页签（SectPanel.vue） |
| `icon_sect_token.png` | `宗门令牌.png` | Favicon、宗门导航与大殿标题（index.html, GameShell, SectPanel） |
| `icon_sect_treasury.png` | `宗门藏宝阁.png` | 宗门“藏宝阁”页签（SectPanel.vue） |
| `icon_sect_vein.png` | `宗门灵脉.png` | 宗门灵脉等级图标（SectPanel.vue） |
| `icon_skill_earth_bastion.png` | `厚土镇岳诀.png` | skills.json: `skill_earth_bastion`（厚土镇岳诀） |
| `icon_skill_fire_lotus.png` | `焚天青莲斩.png` | 共用：神通 skill_fire_lotus 与秘籍 book_fire_lotus |
| `icon_skill_frost_prison.png` | `玄冰镇狱印.png` | 共用：神通 skill_frost_prison 与秘籍 book_frost_prison |
| `icon_skill_lotus_rain.png` | `青莲甘霖术.png` | skills.json: `skill_lotus_rain`（青莲甘霖术） |
| `icon_skill_metal_sword_array.png` | `庚金剑阵.png` | skills.json: `skill_metal_sword_array`（庚金剑阵） |
| `icon_skill_qi_shield.png` | `八卦护体金光.png` | skills.json: `skill_qi_shield`（八卦护体金光） |
| `icon_skill_scroll.png` | `功法书卷.png` | 共用：引气诀、青云吐纳功、导航“功法神通”、奇缘录、后台“用户列表”、技能默认回退 |
| `icon_skill_star_aegis.png` | `周天星斗阵.png` | 共用：神通 skill_star_aegis 与秘籍 book_star_aegis |
| `icon_skill_sword_qi.png` | `青锋剑气.png` | skills.json: `skill_sword_qi`（青锋剑气） |
| `icon_skill_thunder.png` | `九霄引雷诀.png` | skills.json: `skill_thunder`（九霄引雷诀） |
| `icon_skill_void_sword_fall.png` | `太虚诛仙剑.png` | skills.json: `skill_void_sword_fall`（太虚诛仙剑） |
| `icon_skill_water_mirror.png` | `玄水灵潮术.png` | skills.json: `skill_water_mirror`（玄水灵潮术） |
| `icon_skill_wind_blade.png` | `疾风断空刃.png` | skills.json: `skill_wind_blade`（疾风断空刃） |
| `icon_skill_wood_vine_bloom.png` | `青木枯荣印.png` | skills.json: `skill_wood_vine_bloom`（青木枯荣印） |
| `icon_skill_xuanwu_array.png` | `玄武镇海阵.png` | skills.json: `skill_xuanwu_array`（玄武镇海阵） |
| `icon_spirit_stone.png` | `灵石.png` | 顶栏/坊市/邮件通用灵石图标（GameShell, MarketPanel, MailModal） |
| `icon_storage_bag.png` | `储物袋.png` | 导航/后台/默认物品回退图标（GameShell, AdminView, InventoryPanel, BattlePanel, MailModal, Treasure） |
| `icon_talisman.png` | `回春灵符.png` | 共用：skill_talisman_heal（回春灵符）、book_talisman_heal（《回春灵符录》）、战斗丹药默认回退 |
| `icon_team_banner.png` | `组队战旗.png` | 秘境招募大厅与组队邀请（SecretRealmPanel, GameShell） |
| `icon_tower_seal.png` | `锁妖塔印.png` | 锁妖塔试锋按钮（JourneyView.vue） |
| `icon_tribulation_cloud.png` | `天劫雷云.png` | 渡劫弹窗标题图标（TribulationPanel.vue） |

### 5.5 战斗与系统特效帧图（`vfx/`，64 张 `.png`）

| 原文件名 | 新文件名 | 对应说明 / 绑定来源 |
| --- | --- | --- |
| `vfx_basic_slash.png` | `特效_普攻挥砍.png` | 普攻/敌方扑击 |
| `vfx_boss_chaos_annihilation.png` | `特效_首领_混沌湮灭.png` | 混沌天魔投影大招（bosses.json） |
| `vfx_boss_dragon_inferno.png` | `特效_首领_焚天龙息.png` | 焚天古龙残躯大招（bosses.json） |
| `vfx_boss_purple_tribulation.png` | `特效_首领_九天劫雷.png` | 紫霄雷帝法相大招（bosses.json） |
| `vfx_boss_ten_thousand_swords.png` | `特效_首领_万剑归宗.png` | 太虚剑尊残魂大招（bosses.json） |
| `vfx_boss_warning_sigil.png` | `特效_首领蓄力警示.png` | 秘境 Boss 大招蓄力警示印记 |
| `vfx_buff_aura.png` | `特效_增益光环.png` | 凝元散/通用增益 |
| `vfx_deer_sword_wave.png` | `特效_灵鹿剑波.png` | 幽林灵鹿鹿角剑波 |
| `vfx_earth_bastion.png` | `特效_厚土镇岳诀.png` | 厚土镇岳诀释放 |
| `vfx_elixir_fury_aura.png` | `特效_丹药狂怒.png` | 攻击/破军类战斗丹药 |
| `vfx_elixir_great_heal.png` | `特效_丹药大回血.png` | 回血丹药/秘境团队大回血 |
| `vfx_elixir_great_mana.png` | `特效_丹药大回灵.png` | 回灵丹药 |
| `vfx_elixir_iron_ward.png` | `特效_丹药玄甲护体.png` | 防御类战斗丹药/雷弧护体 |
| `vfx_elixir_shield_ward.png` | `特效_丹药护盾.png` | 玄冥护盾丹 |
| `vfx_elixir_stat_burst.png` | `特效_丹药属性爆发.png` | 身法/燃血/仙元露丹药 |
| `vfx_fire_lotus_cast.png` | `特效_焚天青莲_起手.png` | 焚天青莲斩起手 |
| `vfx_fire_lotus_end.png` | `特效_焚天青莲_收尾.png` | 焚天青莲斩收尾 |
| `vfx_fire_lotus_impact.png` | `特效_焚天青莲_命中.png` | 焚天青莲斩命中 |
| `vfx_fire_lotus_release.png` | `特效_焚天青莲_释放.png` | 焚天青莲斩释放 |
| `vfx_flee_smoke.png` | `特效_逃跑烟雾.png` | 脱离战斗烟雾 |
| `vfx_forge_fail_smoke.png` | `特效_锻造失败黑烟.png` | 器房强化失败（ForgeChamberModal） |
| `vfx_forge_hammer_strike.png` | `特效_锻造落锤.png` | 器房强化锤击（ForgeChamberModal） |
| `vfx_forge_success_aura.png` | `特效_锻造成功.png` | 器房强化成功（ForgeChamberModal） |
| `vfx_frost_prison_cast.png` | `特效_玄冰镇狱_起手.png` | 玄冰镇狱印起手 |
| `vfx_frost_prison_end.png` | `特效_玄冰镇狱_收尾.png` | 玄冰镇狱印收尾 |
| `vfx_frost_prison_impact.png` | `特效_玄冰镇狱_命中.png` | 玄冰镇狱印命中 |
| `vfx_frost_prison_release.png` | `特效_玄冰镇狱_释放.png` | 玄冰镇狱印释放 |
| `vfx_golem_rock_slam.png` | `特效_石傀重拳.png` | 青苔石傀/九霄镇天傀重击 |
| `vfx_heal_aura.png` | `特效_回血灵光.png` | 回春灵符/治疗光环 |
| `vfx_heavy_hit.png` | `特效_重击爆裂.png` | 会心/击杀/技能重击反馈 |
| `vfx_hit_spark.png` | `特效_命中火花.png` | 通用受击反馈 |
| `vfx_leopard_thunder_dash.png` | `特效_玄豹奔雷.png` | 雷纹玄豹奔雷突袭 |
| `vfx_lotus_rain_team.png` | `特效_青莲甘霖_群体.png` | 秘境团队治疗（SecretRaidEngine） |
| `vfx_mana_aura.png` | `特效_回灵波纹.png` | 回灵结尾光环 |
| `vfx_metal_sword_array.png` | `特效_庚金剑阵.png` | 庚金剑阵释放 |
| `vfx_monster_star_shield.png` | `特效_妖兽星盾.png` | 妖兽护盾/鳞甲愈合 |
| `vfx_reforge_stars.png` | `特效_洗练星辉.png` | 器房洗练词条（ForgeChamberModal） |
| `vfx_revive_pillar.png` | `特效_还魂光柱.png` | 秘境复活特效（SecretRaidEngine） |
| `vfx_shield_aura.png` | `特效_护盾常驻.png` | 单位护盾常驻光罩 |
| `vfx_shield_block.png` | `特效_护盾格挡.png` | 护盾吸收伤害 |
| `vfx_shield_cast.png` | `特效_护盾起阵.png` | 护体金光等起手 |
| `vfx_shield_end.png` | `特效_护盾破碎.png` | 护盾击破 |
| `vfx_star_aegis_cast.png` | `特效_周天星斗_起手.png` | 周天星斗阵起手 |
| `vfx_star_aegis_end.png` | `特效_周天星斗_收尾.png` | 周天星斗阵收尾 |
| `vfx_star_aegis_impact.png` | `特效_周天星斗_命中.png` | 周天星斗阵命中 |
| `vfx_star_aegis_release.png` | `特效_周天星斗_释放.png` | 周天星斗阵释放 |
| `vfx_sword_qi_cast.png` | `特效_青锋剑气_起手.png` | 青锋剑气/剑类技能起手 |
| `vfx_sword_qi_end.png` | `特效_青锋剑气_收尾.png` | 青锋剑气收尾 |
| `vfx_sword_qi_impact.png` | `特效_青锋剑气_命中.png` | 青锋剑气命中 |
| `vfx_sword_qi_release.png` | `特效_青锋剑气_释放.png` | 青锋剑气释放 |
| `vfx_sword_spirit_rain.png` | `特效_太虚剑雨.png` | 太虚剑灵剑雨 |
| `vfx_talisman_cast.png` | `特效_符箓施法.png` | 回春灵符施法 |
| `vfx_thunder_cast.png` | `特效_九霄引雷_起手.png` | 九霄引雷诀起手 |
| `vfx_thunder_end.png` | `特效_九霄引雷_收尾.png` | 九霄引雷诀收尾 |
| `vfx_thunder_impact.png` | `特效_九霄引雷_命中.png` | 九霄引雷诀命中 |
| `vfx_thunder_release.png` | `特效_九霄引雷_释放.png` | 九霄引雷诀落雷 |
| `vfx_void_sword_fall.png` | `特效_太虚诛仙剑.png` | 太虚诛仙剑释放/收尾 |
| `vfx_water_mirror.png` | `特效_玄水灵潮术.png` | 玄水灵潮术释放 |
| `vfx_wind_blade.png` | `特效_疾风断空刃.png` | 疾风断空刃释放/收尾 |
| `vfx_wolf_claw_slash.png` | `特效_妖狼利爪.png` | 赤眼妖狼血啸扑咬释放 |
| `vfx_wolf_howl_cast.png` | `特效_妖狼血啸.png` | 赤眼妖狼血啸扑咬起手 |
| `vfx_wood_vine_bloom.png` | `特效_青木枯荣印.png` | 青木枯荣印释放/收尾 |
| `vfx_wyrm_flame_breath.png` | `特效_蛟蛇焚海.png` | 赤炎蛟蛇/太初焚天凰焰息 |
| `vfx_xuanwu_array_team.png` | `特效_玄武镇海_群体.png` | 秘境团队护盾（SecretRaidEngine） |

### 5.6 场景循环与过场特效视频（`video/`，11 个 `.mp4`/`.webm`）

| 原文件名 | 新文件名 | 对应说明 / 绑定来源 |
| --- | --- | --- |
| `fx-boss-encounter.mp4` | `首领登场过场.mp4` | 秘境 Boss 登场动画（RaidBattlePanel） |
| `fx-breakthrough-ascend.mp4` | `破境飞升特效.mp4` | 突破/渡劫成功短片 MP4（BreakthroughControl, TribulationPanel） |
| `fx-breakthrough-ascend.webm` | `破境飞升特效.webm` | 突破/渡劫成功短片 WebM（BreakthroughControl, TribulationPanel） |
| `fx-tribulation-lightning.mp4` | `天劫落雷特效.mp4` | 渡劫落雷短片 MP4（TribulationPanel） |
| `fx-tribulation-lightning.webm` | `天劫落雷特效.webm` | 渡劫落雷短片 WebM（TribulationPanel） |
| `scene-cave-idle-loop.mp4` | `灵泉洞府循环.mp4` | 洞府背景循环 MP4（JourneyView） |
| `scene-cave-idle-loop.webm` | `灵泉洞府循环.webm` | 洞府背景循环 WebM（JourneyView） |
| `scene-market-street-loop.mp4` | `坊市长街循环.mp4` | 坊市背景循环 MP4（MarketPanel） |
| `scene-market-street-loop.webm` | `坊市长街循环.webm` | 坊市背景循环 WebM（MarketPanel） |
| `scene-sect-hall-loop.mp4` | `宗门大殿循环.mp4` | 宗门背景循环 MP4（SectPanel） |
| `scene-sect-hall-loop.webm` | `宗门大殿循环.webm` | 宗门背景循环 WebM（SectPanel） |

---

## 六、验收检查清单

- [ ] `web/public/assets/` 文件总数仍为 **287**（scenes 18 / actors 25 / npcs 6 / icons 163 / vfx 64 / video 11），无旧名残留、无重名覆盖
- [ ] `assets/` 原始源图集与原始视频目录未被破坏
- [ ] `game-data/*.json` 中所有 `code` 主键完全未变，仅资源文件名字段更新
- [ ] `mvn test`、`npm run build`、`npm run test:combat`、`npm run api:check` 全部通过
- [ ] 全站源码残留扫描无未迁移的旧资源路径
- [ ] `verify-static-assets.mjs` 全部返回 HTTP 200 且 MIME 正确
- [ ] 测试服务器 Docker Compose 部署健康，浏览器实测全部页面图片与视频正常加载、控制台无 404 / 报错
