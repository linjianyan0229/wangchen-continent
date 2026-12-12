# 《望尘大陆》v0.2.0 验收记录

2026-12-12（北京时间） · 对照 [V02_PLAN.md](V02_PLAN.md) · 基线 v0.1.3。完成本地全测、Chrome 联调和独立 Compose 重启验收。本记录不代表 GitHub 发布、镜像推送或线上升级。

## 六阶段交付

| 阶段 | 实现与验证重点 |
| --- | --- |
| 1 · 素材 | 保留 62 份旧成品，从 5 张原图新增 3 张场景、12 张图标；4 支原片压为 8 支无声视频，导出 1 张洞府首帧。检查尺寸、透明通道、绑定、视频格式与音轨。 |
| 2 · 社交经济 | Flyway V4 增加角色字段和 7 张表。六处玩家文本入口共用归一化、Aho-Corasick、正则和局部白名单。验证七类拦截、独立审计、10 分钟 5 次触发禁言、私有规则重载、附件领取互斥、坊市并发只成交一次、税款、过期退件和死亡清算。 |
| 3 · 宗门 | 验证建宗门槛、审批与直入、每日供奉、灵脉升级与收益、权限和身份同步、历史与实时频道隔离。宗主战死后按长老优先、贡献降序、入宗时间升序继任；最后一人身陨解散。 |
| 4 · 成长 | 化学基础、方程式各 25 题，每类随机抽 5 题，选项打乱。验证答卷无答案、限时与冷却、并发交卷、无证 403、三材缺一回滚、并发炼丹、成丹双倍及失败结算。接入三种新材料、四件装备、身法、调息、八灵根和神通升重。V5 为旧存档一次性补齐灵根面板加成。 |
| 5 · 页面 | 接入飞书、坊市、宗门、频道、考核、炼丹炉、身份徽章、动态场景和突破短片。四阶段战斗增加闪避、会心反馈，保留像素音效和减动支持。 |
| 6 · 契约与联调 | 同步 OpenAPI 及生成类型，更新 CI、Compose、环境示例和 README。独立数据库、浏览器与容器验证见下文。 |

## 实际检查结果

| 检查 | 结果 |
| --- | --- |
| `python scripts/verify_pixel_assets.py` | 86/86，合计 18,912,885 字节；9 场景、32 图标、9 立绘、3 头像、24 战斗特效、1 视频首帧、8 视频。 |
| `.\scripts\verify-local.ps1` | Maven BUILD SUCCESS；332 项单测、165 项 PostgreSQL 16.11 集成测试，失败、错误、跳过均为 0。 |
| `npm --prefix web run api:update`、`api:check`、`api:check:live` | 61 条路径，离线比对及运行中 v0.2.0 服务比对通过。 |
| `npm --prefix web run test:combat` | 15 招式映射，58/58 项战斗、VFX、面板与像素音效测试通过。 |
| `node --test web/scripts/chat.test.mjs` | 4/4 通过，覆盖宗门消息隔离、断线与禁言反馈。 |
| `npm --prefix web run build` | vue-tsc 与 Vite 构建成功，141 个模块。 |
| `node scripts/verify-static-assets.mjs` | 经独立 Nginx 核验 93 个公开文件，HTTP 200、SHA-256 与所检媒体类型通过，登录路由与 JS/CSS 应用包可加载。 |

视频为 1280×720、18 fps、VP9 WebM 与 H.264 MP4，无音轨。场景单文件最大 855,089 字节，突破短片最大 946,491 字节。切图、压制、私有词库挂载与测试库安全限制见 [README](../README.md)。

## Chrome 实机验收

使用独立浏览器上下文和独立测试数据库。仅为同机多账号联调关闭单 IP 限制，Compose 默认仍为开启。境界、初始灵石、三材库存、带「疾风 +4」词条的清风玉佩及指定战斗属性由测试夹具准备。答题脚本在浏览器外用服务端题库核对选项。这些步骤验证玩法和事务，不测自然刷取耗时或随机掉率分布。

1. 两个账号分别登录，甲以 3,000 灵石起步，支付 500 建宗，乙直入。双向宗门传音成功，拆分域名被拦截。甲答完 10 题，宗门名册显示初级炼丹师徽章。
2. 甲开炉消耗三材及 8 灵石，得到回春丹 ×2；100 灵石寄售清风玉佩，乙确认购买。甲收到实时红点，一键领取 95 灵石，余额 2,587。手机复测还覆盖信件详情与返回、普通成丹 ×1。
3. 另一次联调让宗主在真实探索战斗中落败。数据库不再有该角色，同门继任并能打开宗门设置。后续三回合出现「会心 -8」和「闪避」飘字。最后一人解散、挂单销毁、邮件清理另由后端集成测试验证。
4. 首帧像素网格核准视频蒲团为 (588, 518)，即 (45.9375%, 71.944444%)；静图沿用 (61.9%, 72.5%)。三形象 × 390×844、768×1024、1440×900、1920×1080 × 动静两种模式，共 24 组。立绘底边中心与预设投影锚点横纵偏差均小于 0.1 CSS 像素。此数值衡量布局偏差，不是逐帧视频跟踪误差。
5. 桌面及手机核对洞府、宗门、答题、炼丹、坊市、飞书；手机另测功法、背包、天骄榜和探索。受检主要容器无横向溢出，控制台错误为 0。390×844 确认默认静态、手动开视频、开启减动回静图和恢复视频；修正取卷前时间采样后首帧显示 10:00。

## 独立 Compose 验收边界

使用独立项目、仅回环可见的测试端口和独立数据卷。复用测试机已有 Java、Nginx 运行环境，只读挂载本次构建的 v0.2.0 JAR 与前端 dist。通过服务注册、建宗、考核、寄售与下架退件后重启 PostgreSQL、后端和前端。确认 OpenAPI 版本为 0.2.0，重新登录后对比邮件、在售挂单、宗门和炼丹师资质，四类数据逐字段相同。检查结束后停止独立项目，保留测试卷。

容器检查使用收尾文案和首帧计时调整前的前端构建；最后调整另经本地 Chrome 与正式构建复测。未构建或发布新版容器镜像，未切换公网服务。

## 文件清单

按目录归组，包含用户已归档的原图、原视频与计划。目录均相对仓库根；联调账号、本机脚本、日志及私有配置不纳入交付。

| 目录 | 文件 |
| --- | --- |
| `.` | `.env.example`、`README.md`、`docker-compose.yml` |
| `.github/workflows` | `ci.yml` |
| `assets/pixel/scenes` | `scene-alchemy-room.jpg`、`scene-market-street.jpg`、`scene-sect-hall.jpg` |
| `assets/pixel/sprites` | `sprites-v02-alchemy-1x4.jpg`、`sprites-v02-icons-2x4.jpg` |
| `assets/video/raw` | `fx-breakthrough-ascend.mp4`、`scene-cave-idle-loop.mp4`、`scene-market-street-loop.mp4`、`scene-sect-hall-loop.mp4` |
| `docs` | `V02_ACCEPTANCE.md`、`V02_PLAN.md` |
| `docs/openapi` | `schema.json` |
| `scripts` | `encode_scene_videos.py`、`slice_pixel_assets.py`、`verify-static-assets.mjs`、`verify_pixel_assets.py` |
| `server` | `pom.xml` |
| `server/src/main/java/com/wangchen/alchemy` | `AlchemyCatalog.java`、`AlchemyController.java`、`AlchemyExamService.java`、`AlchemyRoll.java`、`AlchemyService.java` |
| `server/src/main/java/com/wangchen/battle` | `BattleEngine.java`、`BattleRoll.java`、`BattleRoomManager.java`、`PlayerDeathService.java` |
| `server/src/main/java/com/wangchen/battle/ws` | `CommunitySocketHandler.java` |
| `server/src/main/java/com/wangchen/chat` | `ChatMessage.java`、`ChatMessagePersistence.java`、`ChatService.java` |
| `server/src/main/java/com/wangchen/common` | `GlobalExceptionHandler.java` |
| `server/src/main/java/com/wangchen/config` | `OpenApiConfig.java`、`WebConfig.java` |
| `server/src/main/java/com/wangchen/explore` | `ExploreService.java` |
| `server/src/main/java/com/wangchen/gm` | `GmService.java` |
| `server/src/main/java/com/wangchen/idle` | `IdleService.java` |
| `server/src/main/java/com/wangchen/item` | `ItemGrantService.java`、`ItemService.java` |
| `server/src/main/java/com/wangchen/mail` | `MailController.java`、`MailNotifier.java`、`MailService.java` |
| `server/src/main/java/com/wangchen/market` | `MarketController.java`、`MarketExpiryJob.java`、`MarketService.java` |
| `server/src/main/java/com/wangchen/moderation` | `ContentModerationService.java`、`KeywordIndex.java`、`ModerationAudit.java`、`ModerationCategory.java`、`ModerationRules.java`、`ModerationScene.java` |
| `server/src/main/java/com/wangchen/player` | `PlayerAccess.java`、`PlayerEntity.java`、`PlayerService.java`、`PlayerStatCalculator.java`、`Vitals.java` |
| `server/src/main/java/com/wangchen/sect` | `SectController.java`、`SectNotifications.java`、`SectQueries.java`、`SectService.java`、`SectSupport.java` |
| `server/src/main/java/com/wangchen/skill` | `CultivationEffects.java` |
| `server/src/main/resources/db/migration` | `V4__v02_social_economy.sql`、`V5__existing_spirit_root_traits.sql` |
| `server/src/main/resources/game-data` | `alchemy_exam.json`、`events.json`、`items.json`、`monsters.json`、`recipes.json`、`sects.json` |
| `server/src/main/resources/moderation` | `rules.json` |
| `server/src/test/java/com/wangchen` | `PhaseOneIT.java` |
| `server/src/test/java/com/wangchen/alchemy` | `AlchemyServiceIT.java` |
| `server/src/test/java/com/wangchen/battle` | `BattleEngineTest.java`、`BattleFlowIT.java` |
| `server/src/test/java/com/wangchen/battle/ws` | `CommunitySocketHandlerTest.java` |
| `server/src/test/java/com/wangchen/chat` | `ChatServiceTest.java`、`PhaseFourIT.java` |
| `server/src/test/java/com/wangchen/gamedata` | `GameDataRegistryTest.java` |
| `server/src/test/java/com/wangchen/idle` | `IdleServiceIT.java` |
| `server/src/test/java/com/wangchen/item` | `ItemServiceIT.java` |
| `server/src/test/java/com/wangchen/market` | `MailMarketIT.java` |
| `server/src/test/java/com/wangchen/moderation` | `ContentModerationTest.java`、`ModerationIT.java` |
| `server/src/test/java/com/wangchen/player` | `PlayerStatCalculatorTest.java` |
| `server/src/test/java/com/wangchen/sect` | `SectServiceIT.java` |
| `web` | `index.html`、`package-lock.json`、`package.json` |
| `web/public/assets/icons` | `icon_alchemy_pillbox.png`、`icon_badge_alchemist_jr.png`、`icon_equip_azure_jade.png`、`icon_equip_ember_orb.png`、`icon_equip_sword_box.png`、`icon_equip_wind_pendant.png`、`icon_mail_scroll.png`、`icon_market_scale.png`、`icon_mat_earth_ember.png`、`icon_mat_monster_core.png`、`icon_mat_spirit_dew.png`、`icon_sect_vein.png` |
| `web/public/assets/scenes` | `scene-alchemy-room.webp`、`scene-cave-idle-loop-poster.webp`、`scene-market-street.webp`、`scene-sect-hall.webp` |
| `web/public/assets/video` | `fx-breakthrough-ascend.mp4`、`fx-breakthrough-ascend.webm`、`scene-cave-idle-loop.mp4`、`scene-cave-idle-loop.webm`、`scene-market-street-loop.mp4`、`scene-market-street-loop.webm`、`scene-sect-hall-loop.mp4`、`scene-sect-hall-loop.webm` |
| `web/scripts` | `battle-choreography.test.mjs`、`battle-panel.test.mjs`、`battle-vfx.test.mjs`、`chat.test.mjs` |
| `web/src` | `api.ts`、`types.ts` |
| `web/src/api` | `contracts.ts` |
| `web/src/components` | `AlchemyExamModal.vue`、`AlchemyFurnace.vue`、`BreakthroughControl.vue`、`MailModal.vue`、`MarketPanel.vue`、`RankingPanel.vue`、`SectPanel.vue`、`SkillsPanel.vue` |
| `web/src/components/battle` | `BattlePanel.vue`、`BattleVfxLayer.vue`、`battle.css`、`battleChoreography.ts`、`battleSnapshot.ts` |
| `web/src/components/chat` | `ChatRoom.vue` |
| `web/src/components/pixel` | `PixelSceneMedia.vue` |
| `web/src/components/social` | `Treasure.vue`、`panel.ts`、`panels.css` |
| `web/src/composables` | `usePreferences.ts` |
| `web/src/stores` | `chat.ts` |
| `web/src/types` | `battle.ts`、`chat.ts`、`openapi.generated.ts` |
| `web/src/utils` | `sectIdentity.ts` |
| `web/src/views` | `AuthView.vue`、`GameShell.vue`、`JourneyView.vue` |
