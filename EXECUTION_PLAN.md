# 《望尘大陆》项目执行计划书（v0.1 MVP 落地与演进蓝图）

> **执行分工声明（重要）**
> - **已完成部分**：核心架构定型、MVP 玩法与数据模型设计、像素风 UI 设计图与首批核心游戏视觉素材（已通过 Google Flow 生成并归档至本仓库 `docs/ui-design/` 与 `assets/pixel/`）。
> - **待执行部分**：本文档中**所有工程脚手架搭建、素材切图处理脚本、后端 Java/Maven 代码、Flyway SQL、静态配置数据、前端 Vue 3 像素风 UI 与交互实现、Docker 配置与测试验证——均标注为「此部分交由 GPT 实现」**。

---

## 一、项目定位与锁定技术栈

- **项目名称**：《望尘大陆》—— 小圈子多人在线 Web 端像素风文字修仙游戏
- **核心特色（已拍板）**：
  1. **地图渐进开放**：常规大地区随玩家**境界达到自动解锁**；部分**特殊秘境需多人组队解锁**（v0.3 开放组队破阵解锁，v0.1 提前建好数据结构与入口提示）。
  2. **挂机修炼**：时间戳懒结算产出修为与灵石，突破境界触发属性跃迁、自动开图与全服播报。
  3. **点击推进探索**：消耗精力（懒恢复）点击推进当前区域探索，触发采集、分支奇遇（防刷新丢失）或遭遇妖兽。
  4. **交互式手动战斗**：单人遇敌与后续组队/世界 Boss 共用同一套 JVM 内存战斗引擎，战斗中支持**手动释放神通（耗灵力、进冷却）、嗑丹药（实时扣库存防刷）、普攻、逃跑**。
  5. **像素国风 UI**：深墨玉 + 古铜木框 + 宣纸卷轴 + 16-bit 精致仙侠像素风。

### 锁定技术栈

| 维度 | 选型 | 备注 |
| :--- | :--- | :--- |
| **前端** | `Vue 3` + `Vite` + `TypeScript` + `Pinia` + `Vue Router` + `Tailwind CSS` | 纯 SPA，配 `@tanstack/vue-virtual` 优化日志/聊天滚动、`openapi-typescript` 同步类型 |
| **后端** | `Java 21` + `Spring Boot 3.4.x` + **Maven** | 单体模块化，使用 Spring 内置 WebSocket + JVM 内存战斗/房间态 |
| **数据库与迁移** | `PostgreSQL 16` + `Flyway` + `MyBatis-Plus` | 充分利用 `JSONB` 存奇遇、装备词条、秘境解锁元数据；乐观锁/悲观锁防并发刷物品 |
| **鉴权与文档** | `Sa-Token` + `springdoc-openapi` + `Caffeine` | Sa-Token 处理登录/顶号/WS 鉴权；Swagger 自动产出 OpenAPI 契约 |
| **部署** | `Docker Compose`（PostgreSQL + Spring Boot + Nginx/Caddy） | 小圈子单机 2核4G 即可流畅承载 |

### 目标仓库目录规划（此部分交由 GPT 实现）

```text
望尘大陆/
├── EXECUTION_PLAN.md                 # 本执行计划书
├── docker-compose.yml                # [GPT 实现] PG + server + web/nginx 编排
├── docs/
│   └── ui-design/                    # [已就位] 像素 UI 设计参考图
│       ├── ui-main-layout.jpg        # 主界面像素 UI 设计图 (2720x1530)
│       └── ui-battle-layout.jpg      # 回合制战斗交互 UI 设计图 (2720x1530)
├── assets/
│   └── pixel/                        # [已就位] 原始像素素材（供脚本切图使用）
│       ├── scenes/
│       │   ├── scene-cave-idle.jpg
│       │   └── scene-explore-wild.jpg
│       └── sprites/
│           ├── sprites-icons-4x4.jpg
│           └── sprites-actors-2x3.jpg
├── scripts/
│   └── slice_pixel_assets.py         # [GPT 实现] 切图、去底与 WebP 优化脚本
├── server/                           # [GPT 实现] Spring Boot 3 + Maven 后端
│   ├── pom.xml
│   └── src/main/
│       ├── java/com/wangchen/...
│       └── resources/
│           ├── application.yml
│           ├── db/migration/V1__init_v01.sql
│           └── game-data/*.json
└── web/                              # [GPT 实现] Vue 3 + Vite + TS 前端
    ├── package.json
    ├── public/assets/                # 切图后供前端直接引用的像素资源
    └── src/...
```

---

## 二、已就位像素风设计图与素材规范

### 2.1 素材文件清单（均已验收并存放在仓库内）

| 文件路径 | 分辨率 | 用途说明 |
| :--- | :--- | :--- |
| `docs/ui-design/ui-main-layout.jpg` | `2720×1530` | **主界面 UI 布局与视觉规范基准图**（顶栏 + 左导航 + 中舞台/卷轴日志 + 右聊天） |
| `docs/ui-design/ui-battle-layout.jpg` | `2720×1530` | **战斗交互面板 UI 布局基准图**（敌我状态框 + 回合顺序 + 战报 + 4 神通 + 3 丹药 + 普攻/逃跑） |
| `assets/pixel/scenes/scene-cave-idle.jpg` | `2720×1530` | **洞府挂机修炼背景图**（山崖凉亭、古松、灵泉、云海蒲团，无文字） |
| `assets/pixel/scenes/scene-explore-wild.jpg` | `2720×1530` | **初始探索区「青石荒野」背景图**（青石山道、青光符文古碑、灵草竹林，无文字） |
| `assets/pixel/sprites/sprites-icons-4x4.jpg` | `2048×2048` | **16 个修仙像素图标图集**（精确 4×4 网格，每格 `512×512`，自带古风回纹方框，底色 `#1B1D1E`） |
| `assets/pixel/sprites/sprites-actors-2x3.jpg` | `2048×2048` | **6 个修士与妖兽像素立绘集**（2 行 × 3 列，纯深色底 `#151B22`，无文字） |

### 2.2 精确切图索引映射表

#### A. 图标图集 `assets/pixel/sprites/sprites-icons-4x4.jpg`（4 行 × 4 列，0-based `(row, col)`）

| 坐标 `(row, col)` | 导出文件名 | 语义与游戏内对应物品/神通 |
| :--- | :--- | :--- |
| `(0, 0)` | `icon_spirit_stone.png` | 灵石（顶栏货币 & 坊市货币） |
| `(0, 1)` | `icon_elixir_hp.png` | 回春丹（战斗/平时恢复气血） |
| `(0, 2)` | `icon_elixir_mp.png` | 回灵丹（战斗/平时恢复灵力） |
| `(0, 3)` | `icon_elixir_breakthrough.png` | 破境丹（突破境界提升成功率） |
| `(1, 0)` | `icon_equip_jade_sword.png` | 青锋玉剑（武器装备） |
| `(1, 1)` | `icon_equip_bronze_mirror.png` | 八卦护心镜（防具/法宝） |
| `(1, 2)` | `icon_skill_scroll.png` | 功法古卷（功法书/技能导航图标） |
| `(1, 3)` | `icon_talisman.png` | 灵符/八卦符箓（消耗道具/神通符） |
| `(2, 0)` | `icon_mat_spirit_herb.png` | 百年灵草（采集材料/炼丹原料） |
| `(2, 1)` | `icon_storage_bag.png` | 储物袋（背包导航图标） |
| `(2, 2)` | `icon_sect_token.png` | 宗门玉令（宗门导航/信物） |
| `(2, 3)` | `icon_secret_key.png` | 秘境古钥（组队秘境入口标识） |
| `(3, 0)` | `icon_alchemy_furnace.png` | 青铜丹炉（炼丹/洞府设施图标） |
| `(3, 1)` | `icon_skill_sword_qi.png` | 神通：青锋剑气（单体高伤） |
| `(3, 2)` | `icon_skill_thunder.png` | 神通：九霄引雷诀（爆发雷伤） |
| `(3, 3)` | `icon_skill_qi_shield.png` | 神通：八卦护体金光（护盾/减伤 Buff） |

#### B. 角色与妖兽立绘集 `assets/pixel/sprites/sprites-actors-2x3.jpg`（2 行 × 3 列）

| 坐标 `(row, col)` | 导出文件名 | 语义与游戏内角色/妖兽 |
| :--- | :--- | :--- |
| `(0, 0)` | `actor_cultivator_cyan.png` | 青衫男剑修（创角可选外观 1 + 战斗我方立绘） |
| `(0, 1)` | `actor_cultivator_white.png` | 白衣女剑修（创角可选外观 2 + 战斗我方立绘） |
| `(0, 2)` | `actor_cultivator_elder.png` | 墨袍道长（创角可选外观 3 + 战斗我方立绘） |
| `(1, 0)` | `monster_demon_wolf.png` | 赤眼妖狼（初始荒野普通妖兽） |
| `(1, 1)` | `monster_stone_golem.png` | 青苔石傀（高防精英妖兽） |
| `(1, 2)` | `monster_spirit_deer.png` | 幽林灵鹿（秘境守关灵兽 / Boss） |

### 2.3 素材预处理脚本实现要求（此部分交由 GPT 实现）

请 GPT 编写 `scripts/slice_pixel_assets.py`（使用 Python Pillow）并执行，将处理后的产物输出到 `web/public/assets/`：
1. **场景图**：将 `scene-cave-idle.jpg` 与 `scene-explore-wild.jpg` 按 **Nearest / Lanczos 保留清晰度**导出至 `web/public/assets/scenes/`（建议生成 `1280×720` 的 `.webp`，兼顾小圈子加载速度与清晰度）。
2. **图标切图**：从 `sprites-icons-4x4.jpg` 按 4×4 均分（每格 `512×512`），检测并紧裁外围纯深灰边距（保留古风回纹方框本身），统一缩放至 `128×128` 导出至 `web/public/assets/icons/*.png`。
3. **角色与妖兽去底切图**：从 `sprites-actors-2x3.jpg` 按 2 行 × 3 列切出 6 块后，采用**从图像四边向内的连通域泛洪填充（BFS flood-fill，容差 ΔRGB ≤ 28，种子色取四角背景 `#151B22`）**将外部纯背景置为完全透明（**禁止全局颜色替换**，以免误伤角色头发/衣袍/妖狼身上的深色内部描边！），紧裁透明边并统一按比例放入 `256×256` 透明画布底部居中，导出至 `web/public/assets/actors/*.png`；同时为 3 名修士从头肩部再额外裁出 3 张 `96×96` 头像图 `avatar_cultivator_*.png` 供顶栏圆形头像框与聊天使用。

---

## 三、像素风 Web UI 设计系统与交互实现规范（此部分交由 GPT 实现）

> **核心要求**：GPT 在实现前端 UI 时，必须严格参照 `docs/ui-design/ui-main-layout.jpg` 与 `docs/ui-design/ui-battle-layout.jpg` 的视觉层次、色调与空间布局，禁止做成现代扁平 SaaS 后台风格。

### 3.1 视觉 Design Tokens（Tailwind 配置）

在 `web/src/styles/pixel-theme.css` 与 `tailwind.config.ts` 中固化以下变量：

- **色彩系统**：
  - `--bg-void`: `#0F1A19`（页面最底层墨黑底）
  - `--bg-panel`: `#182D2B`（主面板深青墨玉底）
  - `--bg-panel-deep`: `#122220`（日志/聊天输入框内嵌暗底）
  - `--bg-scroll`: `#E7D9BC`（宣纸卷轴底，用于「历练日志」区）
  - `--bg-scroll-border`: `#C4AF86`（卷轴阴影与分隔线）
  - `--border-bronze-dark`: `#241C14`（像素外黑边）
  - `--border-bronze`: `#7A5E3E`（古铜木质主框）
  - `--border-bronze-light`: `#C7A87B`（古铜内高光边）
  - `--accent-jade`: `#2F7A6A`（激活 Tab / 主按钮翠玉绿）
  - `--accent-gold`: `#E2B44C`（境界徽章 / 选中神通高亮金 / EXP 条）
  - `--bar-hp`: `#C93B36`（猩红气血条）
  - `--bar-mp`: `#3584CC`（灵蓝灵力条）
  - `--text-light`: `#EFE7D3`（暗底主文字）
  - `--text-muted`: `#96ACA5`（次级说明文字）
  - `--text-ink`: `#2A2016`（宣纸底墨字）
- **字体与像素渲染规则**：
  - 引入开源中文像素字体（如 `Fusion Pixel 12px` 或 `Zpix`，放入 `web/public/fonts/` 或 CSS fallback `'Fusion Pixel', 'Zpix', 'PingFang SC', monospace`），数字与 HP/MP 读数使用等宽对齐 `font-variant-numeric: tabular-nums`。
  - 所有精灵与图标类统一施加：`image-rendering: pixelated; image-rendering: crisp-edges;`。
- **可复用像素基础组件（`web/src/components/pixel/`）**：
  1. `PixelPanel.vue`：双层古铜像素框（利用多重 `box-shadow` 画出 2px/4px 阶梯像素缺角边 + 四角古风回纹装饰，支持 `variant="jade" | "scroll" | "danger"`）。
  2. `PixelButton.vue`：像素立体按压按钮（默认态上亮下暗描边、hover 提亮、active 下沉 2px、disabled 灰度态）。
  3. `PixelBar.vue`：支持两种模式 — `smooth`（顶栏 HP/MP/EXP 像素镶边槽）与 `segmented`（战斗面板分段式像素能量格，严格还原 `ui-battle-layout.jpg`）。
  4. `PixelModal.vue`：古卷弹出层（用于突破确认、分支奇遇抉择、装备对比详情、系统设置）。

### 3.2 主界面框架实现（对齐 `docs/ui-design/ui-main-layout.jpg`）

使用 CSS Grid 实现桌面端三栏 + 顶栏全屏固定布局（`h-screen overflow-hidden`，无整页滚动条）：

1. **顶部状态栏（高度 `76px`）**：
   - **左区**：圆形像素头像框（支持悬停看完整面板）+ 道号 + 菱形古铜境界徽章（如 `炼气中期`）+ 灵根角标。
   - **中区**：三条横向 `PixelBar`（`HP` 气血、`MP` 灵力、`EXP` 修为百分比），左侧带小像素图标，右侧内嵌清晰数值。
   - **右区**：灵石计数（`icon_spirit_stone.png`）、精力计数（含下一点精力恢复倒计时 Tooltip）、快捷按钮（邮件预告/音效开关/GM 调试入口【仅 GM 角色可见】/登出）。
2. **左侧竖向导航栏（宽度 `156px`）**：
   - 按钮顺序与对应路由：
     - `洞府修行` (`/idle`) — `icon_alchemy_furnace.png`
     - `外出历练` (`/explore`) — `icon_skill_sword_qi.png`
     - `储物袋` (`/bag`) — `icon_storage_bag.png`
     - `功法神通` (`/skills`) — `icon_skill_scroll.png`
     - `秘境组队` (`/secret`) — `icon_secret_key.png`（v0.1 展示秘境预览与「v0.3 组队解锁」说明）
     - `坊市` (`/market`) — `icon_spirit_stone.png`（v0.1 展示「v0.2 开放」占位态）
     - `宗门` (`/sect`) — `icon_sect_token.png`（v0.1 展示「v0.2 开放」占位态）
   - 若角色当前处于未结束战斗中，点击任意模块顶部弹出醒目提示条「正在激战中 — 点击返回战局」。
3. **中部主舞台（自适应宽度）**：
   - 依路由切换上方视窗内容，并在洞府/探索页保持经典**上场景图（约占 55% 高度） + 下宣纸卷轴「历练日志」（约占 32% 高度） + 底部主操作按钮栏（约 13%）**的沉浸式排版。
4. **右侧联机侧栏（宽度 `280px`~`320px`）**：
   - 顶部频道 Tab：`世界` | `系统` | `宗门(v0.2)` | `队伍(v0.3)`。
   - 中间聊天消息流（使用 `@tanstack/vue-virtual` 虚拟滚动），按频道前缀着色（`[世界]` 翡翠绿、`[传闻]` 金黄、`[系统]` 淡青）。
   - 底部输入框 + 像素「发送」按钮（Enter 发送，1.5s 前端节流防刷屏）。
   - 最底部固定小块：**在线道友列表**（显示当前在线人数，点击展开弹窗列出在线道友道号、境界、当前所在区域）。
5. **移动端响应式适配（`< 1024px`）**：
   - 左侧导航转为底部 5 项固定像素 TabBar，右侧聊天栏收起为悬浮「传音」图标按钮点击滑出抽屉。

### 3.3 核心页面交互逻辑详细规格

#### (1) 登录与创角页（`/login`, `/create-role`）
- 深墨山海像素背景 + 居中古铜像素卡片；支持「登录 / 注册」切换。
- 首次登录无角色时跳转创角页：输入道号（2~10 字唯一校验）+ 选择 3 套像素修士形象之一（展示 `actor_cultivator_cyan/white/elder.png` 放大预览）+ 点击「测灵根」随机展示五行/变异灵根（后端创角接口最终签发或由预生成池选定）。

#### (2) 洞府挂机与突破页（`/idle`）
- **场景区**：渲染 `scene-cave-idle.webp` + 在蒲团位置叠加当前角色的像素立绘 + 纯 CSS 慢速上升金色灵气像素点动画；左上角浮层展示当前挂机点名称与实时产出速率（如 `+18 修为/分钟 · +2 灵石/分钟`）。
- **懒结算跳字机制**：
  - 前端根据后端返回的 `idleSettledAt`、`idleExpPerSec`、`idleStonesPerSec` 与 `maxOfflineSeconds`，用 `setInterval(1000ms)` 本地实时递增显示「待领取修为 / 灵石」与挂机时长（达到上限后提示「灵气已满，请及时收功」）。
  - 点击底部**「收功结算」**按钮调 `POST /api/idle/settle`，写入历练日志并刷新角色真实数值。
  - 点击**「切换挂机地」**可在所有**已按境界解锁的常规大区**间切换（切换前后端自动先结算旧挂机收益）。
- **境界突破交互**：
  - 修为达到 `expRequired` 时，底部「突破境界」按钮高亮闪烁金边。
  - 点击打开 `PixelModal`：展示下一境界属性预览、基础突破成功率、下拉勾选背包中的「破境丹」（每颗增加指定成功率）。
  - 提交 `POST /api/player/breakthrough`：成功播放金色光环过渡动画 + 弹出「新地区已自动解锁」提示（若有新大区达标）；失败则提示扣减部分修为并写入日志。

#### (3) 点击推进式探索页（`/explore`）
- **顶部地区导航条**：横向像素卡片列出所有地区：
  - `OPEN_WORLD` 地区：`player.realmOrder >= region.requiredRealmOrder` 时直接亮起可点击；未达标显示灰锁及「需达到【筑基初期】自动解锁」。
  - `SECRET_REALM` 秘境：带 `icon_secret_key.png` 标记，未解锁显示「需组队解锁（2~4 人）」，已解锁可进入。
- **探索主交互**：
  - 展示当前地区像素背景（初始区用 `scene-explore-wild.webp`），右上角展示当前精力 `stamina / maxStamina` 与下次恢复倒计时。
  - 底部主按钮：**「点击探索（消耗 X 精力）」**。
  - 点击调用 `POST /api/explore/step`：
    - 若返回 `GATHER` / `LORE`：追加古风文案与获得的灵草/灵石/装备到下方宣纸卷轴日志，并弹出简短飘字提示。
    - 若返回 `CHOICE`（分支奇遇）：立刻弹出**宣纸奇遇抉择弹窗**（展示剧情描述 + 2~3 个按钮选项）；页面初始化时若检测到 `pendingEvent != null`，自动重新拉起该弹窗防刷新卡死。点击选项调 `POST /api/explore/choice`。
    - 若返回 `COMBAT`（遭遇妖兽）：带 `battleId` 与初始 `BattleState`，立刻写入遇敌日志并打开**全屏/模态像素战斗界面**！

#### (4) 交互式战斗界面（严格对齐 `docs/ui-design/ui-battle-layout.jpg`）
- **整体形态**：覆盖主界面的全屏像素战场视图（或 `z-50` 模态全屏），支持 WebSocket 实时双向交互。
- **顶部 HUD**：
  - 左上我方状态卡：道号 + 像素分段式 `HP` / `MP` 条 + 当前生效的 Buff 像素小标签（悬停显示剩余回合与效果）。
  - 中上回合徽章：`第 N 回合` + 敌我头像出手顺序条。
  - 右上敌方状态卡（猩红边框）：妖兽名称/头衔 + 像素分段式 `HP` 条 + 敌方 Buff 标签。
- **中部像素战场**：
  - 背景复用当前探索地区背景并加夜间深墨暗角滤镜；
  - 左侧渲染我方修士透明 PNG 立绘（可操作回合头顶悬浮上下微动的蓝色像素下箭头），右侧渲染敌方妖兽透明 PNG 立绘；
  - 收到 `BATTLE_UPDATE` 时，按本回合事件顺序播放轻量像素反馈：攻击方前冲位移（120ms）、受击方水平抖动 + 白光闪烁（180ms）、目标头顶弹出像素飘字（`-165` 猩红 / `+120` 翠绿回血 / `+40` 灵蓝回灵 / `护盾吸收` 金色）。
- **底部古玉指令操作台（核心交互区）**：
  - **左区（战报面板）**：深墨绿滚动日志，高亮最新回合动作，自动滚动到底部。
  - **中左区（4 个神通槽位）**：读取玩家已装配的 1~4 号战斗神通（对应 `icon_skill_sword_qi` / `thunder` / `qi_shield` / `talisman` 等），每个槽位显示：
    - 图标 + 神通名 + 左上角蓝耗（如 `20MP`）；
    - 冷却中叠加半透明暗遮罩 + 中央大号剩余回合数字；
    - 灵力不足时灰态不可点击；
    - 悬停展示完整技能描述 Tooltip；支持键盘快捷键 `1` `2` `3` `4`。
  - **中右区（3 个丹药快捷槽位）**：自动映射背包内 `usableInBattle == true` 的丹药（默认按回春丹、回灵丹、增益丹排位），显示图标、名称、右下角背包剩余库存数量、单场剩余可用次数/冷却遮罩；支持快捷键 `Q` `W` `E`。
  - **右区（基础指令）**：上「普攻（不耗灵力，快捷键 `A`）」、下「逃跑（按概率脱离战斗，快捷键 `R`）」。
- **防连点与断线恢复**：
  - 玩家点击任意动作后，前端发 WS 消息 `BATTLE_ACTION` 并置 `isAwaitingTurn = true` 禁用操作栏，直到收到服务端 `BATTLE_UPDATE` 解锁。
  - 战局结束（`VICTORY` / `DEFEAT` / `FLED`）弹出战果结算卡（展示修为、灵石、掉落物品图标列表、神通熟练度变化），点击「收剑离开」回到探索页并刷新角色/背包状态。
  - **断线重连**：WS 重连或刷新页面时调 `GET /api/battle/current`（或随握手下发），若存在进行中的 `BattleSession` 自动恢复战场与最近 20 条战报。

#### (5) 储物袋与装备页（`/bag`） & 功法神通页（`/skills`）
- **储物袋**：左侧 4 槽装备人形/面板（武器、护甲、饰品、法宝）+ 当前汇总属性（气血、灵力、攻击、防御、速度）；右侧分类标签（全部/丹药/法器/材料/信物）+ 像素物品网格（按品质给边框染色：凡品灰、灵品绿、玄品蓝、地品紫、天品金）。点击物品右侧弹出详情卡：展示词条对比、支持「穿戴/卸下」「服用」「丢弃」。
- **功法神通**：上方选择当前「主修修炼功法」（影响挂机速率与灵力上限）；下方将已学战斗神通拖放或点击装配进 1~4 号战斗槽位（立即生效于下场战斗），展示功法重数与熟练度进度条。

### 3.4 前端 Pinia Store 规划（此部分交由 GPT 实现）
- `useAuthStore`：Token 管理（持久化 `localStorage`）、账号信息、登录/注册/登出。
- `useGameDataStore`：启动时拉取并缓存后端静态配置表（`GET /api/game-data/bundle`，带版本号缓存），供全站翻译 `realmCode`/`itemCode`/`skillCode`/`regionCode`。
- `usePlayerStore`：角色主档、汇总属性、背包列表、已学功法、挂机本地跳字计算与精力倒计时。
- `useExploreStore`：各地区解锁状态、探索日志队列（最多保留 200 条防内存涨爆）、`pendingEvent` 奇遇状态。
- `useBattleStore`：当前 `BattleSession` 状态、回合锁、飘字动画队列、发送 `BATTLE_ACTION`。
- `useChatStore`：按频道分桶存储消息、在线道友列表。
- `useWsStore`：全局唯一原生 WebSocket 管理器（连接 `ws://<host>/ws/game?token=<satoken>`，25 秒定时心跳 `PING/PONG`，断线指数退避重连 `1s -> 2s -> 5s -> 10s`，消息按 `type` 路由分发到各 Store）。

---

## 四、后端架构与代码实现规范（Maven + Spring Boot 3，此部分交由 GPT 实现）

### 4.1 Maven 工程与核心依赖（`server/pom.xml`）
- **Parent**: `org.springframework.boot:spring-boot-starter-parent:3.4.x`
- **Java Version**: `21`
- **核心依赖**：
  - `spring-boot-starter-web`、`spring-boot-starter-websocket`、`spring-boot-starter-validation`、`spring-boot-starter-actuator`
  - `org.postgresql:postgresql`
  - `org.flywaydb:flyway-core` + `org.flywaydb:flyway-database-postgresql`
  - `com.baomidou:mybatis-plus-spring-boot3-starter`
  - `cn.dev33:sa-token-spring-boot3-starter`
  - `org.springdoc:springdoc-openapi-starter-webmvc-ui`
  - `com.github.ben-manes.caffeine:caffeine`
  - `org.projectlombok:lombok`
  - 测试：`spring-boot-starter-test`

### 4.2 后端包结构规范（`com.wangchen`）

```text
com.wangchen
├── WangchenApplication.java
├── config/            # MyBatis-Plus 乐观锁/JSONB TypeHandler, WebSocket, Sa-Token, CORS, OpenAPI
├── common/            # ApiResponse<T>, BusinessException, GlobalExceptionHandler, TimeProvider
├── gamedata/          # 静态配置加载器 GameDataRegistry（启动读取 + 校验 + GM热重载）
├── auth/              # 登录、注册、Sa-Token 鉴权、WS 握手拦截器
├── player/            # 创角、属性重算器 PlayerStatCalculator、境界突破、精力懒恢复
├── idle/              # 挂机点切换、时间戳懒结算服务
├── explore/           # 地区解锁判定、点击探索事件引擎、pending_event 分支奇遇提交
├── battle/            # 统一 JVM 内存战斗引擎 BattleRoomManager / BattleSession / TurnResolver
├── item/              # 背包读写、丹药服用、装备穿脱与随机词条生成器、economy_logs 记账
├── skill/             # 功法学习、主修切换、战斗神通槽装配、熟练度升级
├── chat/              # 聊天落库、历史拉取、全服系统播报服务
├── ws/                # GameWebSocketHandler, OnlineSessionRegistry, WsEnvelope, 消息分发
└── gm/                # 仅 role=GM 可调的调试接口（加修为/发物品/补精力/重载配置）
```

### 4.3 Flyway 数据库迁移脚本规范（`server/src/main/resources/db/migration/V1__init_v01.sql`）

GPT 直接按以下 PostgreSQL DDL 创建 `V1__init_v01.sql`（严格包含约束与索引）：

```sql
-- 1. 账号表
CREATE TABLE users (
    id            BIGSERIAL PRIMARY KEY,
    username      VARCHAR(32)  NOT NULL UNIQUE,
    password_hash VARCHAR(128) NOT NULL,
    role          VARCHAR(16)  NOT NULL DEFAULT 'PLAYER', -- PLAYER | GM
    status        SMALLINT     NOT NULL DEFAULT 1,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

-- 2. 角色主档
CREATE TABLE players (
    id                 BIGSERIAL PRIMARY KEY,
    user_id            BIGINT       NOT NULL UNIQUE REFERENCES users(id),
    dao_name           VARCHAR(24)  NOT NULL UNIQUE,
    avatar_code        VARCHAR(32)  NOT NULL DEFAULT 'actor_cultivator_cyan',
    spirit_root        VARCHAR(32)  NOT NULL,
    realm_code         VARCHAR(32)  NOT NULL,
    realm_order        INT          NOT NULL DEFAULT 1,
    exp                BIGINT       NOT NULL DEFAULT 0 CHECK (exp >= 0),
    spirit_stones      BIGINT       NOT NULL DEFAULT 0 CHECK (spirit_stones >= 0),
    stamina            INT          NOT NULL DEFAULT 100 CHECK (stamina >= 0),
    max_stamina        INT          NOT NULL DEFAULT 100,
    stamina_updated_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    hp                 INT          NOT NULL,
    max_hp             INT          NOT NULL,
    mp                 INT          NOT NULL,
    max_mp             INT          NOT NULL,
    atk                INT          NOT NULL,
    def                INT          NOT NULL,
    spd                INT          NOT NULL,
    idle_region_code   VARCHAR(64)  NOT NULL,
    idle_settled_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    flags              JSONB        NOT NULL DEFAULT '{}'::jsonb,
    version            INT          NOT NULL DEFAULT 0,
    last_online_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

-- 3. 背包与已装备统一表
CREATE TABLE player_items (
    id          BIGSERIAL PRIMARY KEY,
    player_id   BIGINT      NOT NULL REFERENCES players(id),
    item_code   VARCHAR(64) NOT NULL,
    category    VARCHAR(24) NOT NULL, -- ELIXIR | EQUIP | MATERIAL | TOKEN
    quantity    INT         NOT NULL DEFAULT 1 CHECK (quantity > 0),
    equip_slot  VARCHAR(24),          -- WEAPON | ARMOR | ACCESSORY | ARTIFACT
    status      VARCHAR(16) NOT NULL DEFAULT 'BAG', -- BAG | EQUIPPED | LISTED
    extra_data  JSONB       NOT NULL DEFAULT '{}'::jsonb,
    version     INT         NOT NULL DEFAULT 0,
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_player_items_player_status ON player_items(player_id, status);

-- 4. 探索记录与组队秘境解锁表
CREATE TABLE player_region_progress (
    id                    BIGSERIAL PRIMARY KEY,
    player_id             BIGINT      NOT NULL REFERENCES players(id),
    region_code           VARCHAR(64) NOT NULL,
    secret_unlocked       BOOLEAN     NOT NULL DEFAULT FALSE,
    unlocked_at           TIMESTAMPTZ,
    explore_count         INT         NOT NULL DEFAULT 0,
    triggered_once_events JSONB       NOT NULL DEFAULT '[]'::jsonb,
    pending_event         JSONB,
    extra_meta            JSONB       NOT NULL DEFAULT '{}'::jsonb,
    updated_at            TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_player_region UNIQUE (player_id, region_code)
);

-- 5. 已学功法与战斗神通表
CREATE TABLE player_skills (
    id                  BIGSERIAL PRIMARY KEY,
    player_id           BIGINT      NOT NULL REFERENCES players(id),
    skill_code          VARCHAR(64) NOT NULL,
    level               INT         NOT NULL DEFAULT 1,
    proficiency         INT         NOT NULL DEFAULT 0,
    is_main_cultivation BOOLEAN     NOT NULL DEFAULT FALSE,
    combat_slot         SMALLINT    CHECK (combat_slot BETWEEN 1 AND 4),
    CONSTRAINT uq_player_skill UNIQUE (player_id, skill_code)
);

-- 6. 聊天与系统播报记录表
CREATE TABLE chat_messages (
    id          BIGSERIAL PRIMARY KEY,
    channel     VARCHAR(16)  NOT NULL, -- WORLD | SECT | TEAM | SYSTEM
    target_id   BIGINT,
    sender_id   BIGINT,
    sender_name VARCHAR(24)  NOT NULL,
    content     VARCHAR(500) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_chat_channel_time ON chat_messages(channel, target_id, created_at DESC);

-- 7. 资源审计流水表
CREATE TABLE economy_logs (
    id           BIGSERIAL PRIMARY KEY,
    player_id    BIGINT      NOT NULL,
    source_type  VARCHAR(32) NOT NULL, -- IDLE | EXPLORE | BATTLE_LOOT | BATTLE_POTION | BREAKTHROUGH | GM
    delta_stones BIGINT      NOT NULL DEFAULT 0,
    item_changes JSONB       NOT NULL DEFAULT '[]'::jsonb,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_economy_player_time ON economy_logs(player_id, created_at DESC);
```

### 4.4 v0.1 首批静态配置数据基线（`resources/game-data/*.json`，此部分交由 GPT 实现）

为保证 v0.1 启动即可畅玩完整闭环，请 GPT 预填以下高质量国风修仙配置：
1. **`realms.json`**（至少 7 阶）：`LIANQI_1`(炼气初期, order=1) → `LIANQI_2`(炼气中期, 2) → `LIANQI_3`(炼气后期, 3) → `LIANQI_4`(炼气大圆满, 4) → `ZHUJI_1`(筑基初期, 5) → `ZHUJI_2`(筑基中期, 6) → `JINDAN_1`(金丹初期, 7)。
2. **`regions.json`**（3 个境界自动解锁大区 + 1 个组队解锁秘境预告）：
   - `wild_bluestone`（青石荒野，`OPEN_WORLD`, `requiredRealmOrder=1`, 背景 `scene-explore-wild.webp`）
   - `mist_bamboo`（幽雾竹林，`OPEN_WORLD`, `requiredRealmOrder=3`）
   - `crimson_ridge`（赤炎古道，`OPEN_WORLD`, `requiredRealmOrder=5`）
   - `secret_sword_tomb`（太虚剑冢，`SECRET_REALM`, `requiredRealmOrder=4`, `teamUnlockRule: { minTeamSize: 2, unlockMode: "PERMANENT" }`）
3. **`skills.json`**（与切图图标一一对应）：
   - 主修功法：`cult_basic_breath`（引气诀）、`cult_azure_cloud`（青云吐纳功）
   - 战斗神通（创角先赠 2 个，探索/突破解锁更多）：
     - `skill_sword_qi`（青锋剑气：`icon_skill_sword_qi.png`, 消耗 15 MP, CD 1 回合, 1.6×ATK 伤害）
     - `skill_thunder`（九霄引雷诀：`icon_skill_thunder.png`, 消耗 30 MP, CD 3 回合, 2.4×ATK 伤害）
     - `skill_qi_shield`（八卦护体金光：`icon_skill_qi_shield.png`, 消耗 20 MP, CD 3 回合, 2 回合减伤 40% + 护盾）
     - `skill_talisman_heal`（回春灵符：`icon_talisman.png`, 消耗 18 MP, CD 2 回合, 恢复 30% 最大气血）
4. **`items.json`**（严格映射 4×4 图标集）：
   - 丹药：`elixir_hp_small`（回春丹，战中可用，单场限 3 次，CD 1 回合）、`elixir_mp_small`（回灵丹，战中可用，单场限 3 次）、`elixir_breakthrough`（破境丹，突破时 +20% 成功率）
   - 装备：`equip_jade_sword`（青锋玉剑，武器槽，随机攻击/速度词条）、`equip_bronze_mirror`（八卦护心镜，防具槽，随机气血/防御词条）
   - 材料/功法书：`mat_spirit_herb`（百年灵草）、`book_thunder_skill`（《九霄引雷残卷》，使用后学会对应神通）
5. **`monsters.json`**（严格映射 2×3 妖兽立绘）：
   - `monster_demon_wolf`（赤眼妖狼，`monster_demon_wolf.png`，带技能「血啸扑咬」）
   - `monster_stone_golem`（青苔石傀，`monster_stone_golem.png`，高防带技能「磐石护体」）
   - `monster_spirit_deer`（幽林灵鹿，`monster_spirit_deer.png`，精英/秘境灵兽，带技能「青冥灵光」）
6. **`events.json`**：为青石荒野与后续大区配置至少 10 条丰富文字事件（含采集灵草、拾获灵石、遭遇妖狼/石傀、3 个以上带 2~3 分支抉择的奇遇事件）。

### 4.5 核心业务逻辑与并发安全契约

1. **时间戳懒计算（挂机修为 + 精力 + 洞府自然回血回蓝）**：
   - `deltaSec = min(ChronoUnit.SECONDS.between(settledAt, now), MAX_OFFLINE_SECONDS)`（例如 12 小时 = `43200s`）。
   - 精力按固定速率恢复（如每 5 分钟 +1，上限 `max_stamina`），仅在读取或消耗精力时结算并推进 `stamina_updated_at`（保留余数秒避免吞时间！）。
2. **统一内存战斗引擎（`BattleRoomManager` & `BattleSession`）**：
   - 每个 `BattleSession` 持有独立 `ReentrantLock`（或单线程执行器），严格串行处理同一战局的 `BATTLE_ACTION`。
   - 玩家同时只能处于 1 场活跃战局（`Map<Long, String> playerBattleIndex`），战斗期间调用 `/api/explore/step` 返回业务错误提示先结束当前战斗。
   - **嗑药防刷单机制**：`actionType == USE_ITEM` 时，先在 `BattleSession` 校验冷却与单场次数限制，再调用带 `@Transactional` + 乐观锁的 `ItemService.consumeItem(playerId, itemId, 1, "BATTLE_POTION")` **立即落库扣减 1 颗丹药**，扣除成功后再恢复战斗单元 HP/MP 并推进回合。
   - **回合结算**：
     - 校验神通是否已装配、MP 是否足够、CD 是否归零；
     - 按 `spd` 比较决定敌我出手顺序，计算伤害公式 `max(1, round((atk * multiplier - targetDef * 0.5) * rand(0.92, 1.08) * buffFactor))`；
     - 回合末递减双方所有 Buff 剩余回合与神通/丹药 CD，将本回合战报写入 `recentLogs`（上限 50 条）；
     - 胜负判定：敌方全灭 → 事务落库掉落物品、修为/灵石、神通熟练度、写回最新 `hp`/`mp` 并记录 `economy_logs`；我方战败 → 保留 `hp = max(1, maxHp * 10%)` 并结束战斗；逃跑成功（默认 65% 成功率，可配置）→ 写回当前 `hp`/`mp` 并释放战局。
   - 后台定时清理超过 15 分钟无操作的过期 `BattleSession`（自动按逃跑结算血蓝，避免内存泄漏）。

### 4.6 REST API & WebSocket 协议契约

#### REST API（前缀 `/api`）
| 模块 | 方法与路径 | 说明 |
| :--- | :--- | :--- |
| 认证 | `POST /api/auth/register`、`POST /api/auth/login`、`POST /api/auth/logout` | 注册（首位注册用户可默认或配置为 GM）、登录返回 Sa-Token |
| 静态配置 | `GET /api/game-data/bundle` | 返回全部静态配置 JSON 与 `versionHash` |
| 角色 | `POST /api/player/create`、`GET /api/player/me`、`POST /api/player/breakthrough` | 创角、获取角色全量快照（含已解锁区域与当前精力/待领挂机预览）、突破境界 |
| 挂机 | `POST /api/idle/settle`、`POST /api/idle/switch-region` | 结算挂机收益、切换挂机大区（自动先结算） |
| 探索 | `GET /api/explore/regions`、`POST /api/explore/step`、`POST /api/explore/choice` | 获取大区/秘境解锁态、点击推进探索、提交分支奇遇选项 |
| 战斗 | `GET /api/battle/current` | 刷新页面/重连时恢复进行中的 `BattleSession` 快照 |
| 背包 | `GET /api/items`、`POST /api/items/{id}/use`、`POST /api/items/{id}/equip`、`POST /api/items/unequip/{slot}` | 背包列表、非战斗服用丹药/学习功法书、穿脱装备（自动触发属性重算） |
| 功法 | `GET /api/skills`、`POST /api/skills/main`、`POST /api/skills/equip-slot` | 已学功法列表、切换主修功法、装配 1~4 号战斗神通槽 |
| 聊天 | `GET /api/chat/history?channel=WORLD&limit=50`、`GET /api/chat/online` | 拉取历史聊天记录与当前在线道友列表 |
| GM | `POST /api/gm/grant`、`POST /api/gm/reload-data` | 仅 `GM` 权限：加修为/灵石/精力/物品、热重载配置 |

#### WebSocket 协议（端点 `/ws/game?token=<satoken>`）
- 统一 JSON 信封：`{ "type": "...", "reqId": "可选", "ts": 1765368000000, "payload": { ... } }`
- **Client → Server**：
  - `PING`（心跳）
  - `CHAT_SEND`（`{ channel: "WORLD", content: "..." }`）
  - `BATTLE_ACTION`（`{ battleId, actionType: "ATTACK"|"CAST_SKILL"|"USE_ITEM"|"FLEE", skillCode?, itemId?, targetUnitId? }`）
- **Server → Client**：
  - `PONG`
  - `ERROR`（统一错误提示 `{ code, message, reqId }`）
  - `CHAT_MSG` / `SYSTEM_BROADCAST`（聊天消息与突破/极品掉落全服播报）
  - `ONLINE_LIST`（在线道友列表更新）
  - `BATTLE_UPDATE`（回合战报、双方血蓝/CD/Buff、战局状态与结算奖励）
  - `PLAYER_SYNC`（关键属性或解锁大区同步推送）

---

## 五、分步执行顺序与验收标准（此部分交由 GPT 实现）

请 GPT 按以下 6 个里程碑顺序推进，每完成一阶段即自测验收通过后再进入下一阶段：

| 阶段 | 交付内容 | 必须通过的验收标准 |
| :--- | :--- | :--- |
| **Phase 1：工程骨架与数据层** | `docker-compose.yml`（PG 16）、Maven `server/` 工程、Flyway `V1__init_v01.sql`、静态配置 `game-data/*.json` 与 `GameDataRegistry`、Sa-Token 登录/注册 + 创角 | `docker compose up -d postgres` 后 `mvn spring-boot:run` 零报错启动；Flyway 7 张表建表成功；Swagger `/swagger-ui.html` 可访问；注册 → 登录 → 创角流程跑通 |
| **Phase 2：挂机、突破、背包与功法** | 挂机懒结算与换图、精力懒恢复、突破境界（含破境丹与自动开图）、背包/装备穿脱属性重算、功法主修与神通槽装配、GM 调试接口 | 单元测试覆盖懒结算边界（离线超上限截断、精力余数不丢失）、装备穿脱属性重算准确、境界达标后 `/api/explore/regions` 自动解锁对应大区 |
| **Phase 3：探索与统一交互战斗引擎** | 点击推进探索（采集/分支奇遇 `pending_event`/遇敌）、`BattleRoomManager` 与 `BattleSession`、WS 鉴权握手与 `BATTLE_ACTION` ↔ `BATTLE_UPDATE` | 集成测试跑通：遇敌 → 释放神通扣 MP 进 CD → 嗑回春丹即时扣库存并回血 → 击杀结算发奖落库；模拟断线重连后 `/api/battle/current` 完整恢复战局 |
| **Phase 4：世界聊天与全服播报** | `CHAT_SEND`/`CHAT_MSG`、`chat_messages` 落库与历史拉取、在线道友列表、突破/极品掉落 `SYSTEM_BROADCAST` | 两个账号同时连接 WS：互发世界聊天实时可见、在线列表同步更新、其中一人突破境界时另一人实时收到全服金字播报 |
| **Phase 5：素材切图与像素风前端** | 执行 `scripts/slice_pixel_assets.py` 生成切图与透明精灵；搭建 `web/` Vue 3 + Vite + TS + Tailwind 像素主题，严格还原 `ui-main-layout.jpg` 与 `ui-battle-layout.jpg` 实现全部页面与交互 | `npm run build` 零 TS/构建错误；浏览器打开视觉还原度高（无背景穿帮、图标清晰无拉伸、战斗 4 神通 + 3 丹药快捷键与冷却遮罩均可用、移动端不溢出） |
| **Phase 6：全链路联调与部署** | 补充前端 `openapi-typescript` 脚本、完整 `docker-compose.yml`（含前端静态构建与 Nginx/Caddy 反代 `/api` 及 `/ws` 升级头）、撰写 `README.md` 启动说明 | `docker compose up --build` 一键拉起全栈；双浏览器窗口实测创角 → 挂机收菜 → 探索触发奇遇与战斗 → 手动放神通/嗑药击杀 → 穿装备突破解锁新地图 → 世界聊天全流程无报错 |

---

## 六、后续版本演进指引（v0.2 & v0.3，待 v0.1 稳定后由 GPT 承接）

- **v0.2（邮件 + 坊市 + 宗门）**：新增 `V2__social_economy.sql`（`mails`、`market_listings`、`sects`、`sect_members`），坊市交易统一走悲观锁/乐观锁事务 + 邮件打款/退件，宗门聊天直接复用 `chat_messages(channel='SECT')` 与 WS 分组广播。
- **v0.3（组队 + 组队秘境解锁 + 世界 Boss + 定时活动）**：新增 `TeamRoomManager` 内存组队房间；组队挑战 `SECRET_REALM` 复用 `BattleSession(mode=TEAM_SECRET)`（切为 10 秒短回合倒计时、超时自动普攻兜底），首通后批量写回全队 `player_region_progress.secret_unlocked = true`；世界 Boss 与定时活动由 Spring `TaskScheduler` 驱动并在结束时通过 `mails` 异步发奖。
