# 《望尘大陆》v0.1.x 洞府蒲团精准对齐与战斗打击感优化计划书

> **执行分工声明（重要）**
> - **已完成部分**：洞府背景图蒲团坐标像素级实测、现有全技能/妖兽动作核查，以及 **6 组 1×4 帧（共 24 帧）像素战斗与功法特效原图**已全部生成、视觉验收并归档至 `assets/pixel/vfx/`。
> - **待执行部分**：本文档中**所有切图与校验脚本扩展、洞府同步投影布局改造、后端轻量结构化战斗回合事件、前端 4 阶段打击感 VFX 演出引擎、Web Audio 像素音效与回归验证——均标注为「此部分交由 GPT 实现」**。

---

## 一、任务 1：修复洞府打坐立绘与背景石蒲团位置错位

> **此部分交由 GPT 实现**

### 1.1 实测根因定位
通过对 `web/public/assets/scenes/scene-cave-idle.webp`（`1280×720`）与三张打坐透明 PNG（`actor_cultivator_*_meditate.png`，`256×256`）进行像素级测量：
1. **蒲团真实坐标实测值**（基于 `1280×720` 原图归一化比例）：
   - 石蒲团水平跨度：`57.2% ~ 66.6%` → **精确水平中心 `x = 61.9%`**（蒲团宽约占图宽 `9.4%`）；
   - 石蒲团台面垂直范围：`68.8% ~ 73.0%` → **精确盘膝落座底线 `y = 72.5%`**（即距底 `27.5%`）；
   - 三张 `actor_cultivator_*_meditate.png` 实测底部透明留白均为 **`bottom_gap = 0px`**，即图片最底边就是盘膝底缘。
2. **现存错位的两个直接原因**（见 `web/src/views/JourneyView.vue:148, 158, 160`）：
   - **静态坐标与比例失真**：现写死 `left: 73%; bottom: 15%; height: 47%`（手机 `left: 71%; bottom: 20%; height: 43%`），不仅水平偏右超过 11%（半身悬在崖外云海），且 47% 高度相对凉亭与石蒲团过于巨大；
   - **视口宽高比漂移（根因）**：`.scene` 采用 `background-size: cover; background-position: center;`，当容器宽高比不等于 `16:9` 时背景图会被水平或垂直裁切，而 `.scene-actor` 仍按**容器百分比**定位，导致任何窗口缩放或切换手机/平板/宽屏时人物相对蒲团必然漂移！

### 1.2 全分辨率零漂移根治方案（同步 `16:9` 内层场景画布）

将背景图、人物立绘与灵气粒子统一放入同一个按原图 `16:9` 比例缩放的同步画布 `.scene-stage-canvas` 内，使人物坐标永远锚定在**场景原图坐标系**上而非容器外框上：

1. **DOM 结构改造（`web/src/views/JourneyView.vue:148`）**：
   - 保留 `.scene` 作为 `position: relative; overflow: hidden;` 视口裁剪壳，顶层 UI 浮层（`.scene-label`、`.scene-badge`、`.scene-caption`、`.reward-float`）仍直接相对于 `.scene` 定位；
   - 新增内层 `.scene-stage-canvas`（绝对定位，尺寸由 `ResizeObserver` 按 `cover` 公式精确计算）：
     ```ts
     // 原图基准尺寸：1280 × 720 (16:9)
     // 窄屏（cw / ch < 1.15，如 390×844 手机）将水平焦点轻微右移至 0.60，确保石蒲团始终留在画面内不被裁切
     const focalX = (cw / ch) < 1.15 && page.value === 'idle' ? 0.60 : 0.50
     const focalY = 0.50
     const scale = Math.max(cw / 1280, ch / 720)
     const stageW = Math.ceil(1280 * scale)
     const stageH = Math.ceil(720 * scale)
     const offsetX = Math.round((cw - stageW) * focalX)
     const offsetY = Math.round((ch - stageH) * focalY)
     ```
   - `.scene-stage-canvas` 内按从底到顶放置：
     1. `<img class="scene-bg-image" :src="sceneBackground" alt="" />`（`width: 100%; height: 100%; display: block; image-rendering: pixelated;`）
     2. `.scene-vignette`（氛围暗角）
     3. `.actor-ground-shadow`（仅 `page === 'idle'`，压在蒲团台面的椭圆像素接触影，消除悬浮贴纸感）
     4. `<img class="scene-actor" ... />`
     5. `.qi-particles`（仅 `page === 'idle'`）
2. **精确落座 CSS 参数（全部基于 `.scene-stage-canvas` 原图坐标系）**：
   - **洞府打坐态（`.scene-idle .actor-meditating`）**：
     ```css
     .scene-stage-canvas .scene-actor.actor-meditating {
       position: absolute;
       left: 61.9%;
       top: 72.5%;
       bottom: auto;
       height: 31%;           /* 对应 1280×720 中约 223px 宽/高，双膝自然承托于石蒲团之上，与凉亭比例协调 */
       max-height: none;
       width: auto;
       transform: translate(-50%, -100%);
       transform-origin: bottom center;
     }
     ```
   - **蒲团接触影（`.actor-ground-shadow`）**：
     ```css
     .scene-stage-canvas .actor-ground-shadow {
       position: absolute;
       left: 61.9%;
       top: 72.3%;
       width: 10.5%;
       height: 3.4%;
       transform: translate(-50%, -50%);
       background: radial-gradient(ellipse at center, rgba(8, 22, 18, 0.58) 0%, rgba(8, 22, 18, 0) 72%);
       pointer-events: none;
     }
     ```
   - **金色灵气粒子（`.qi-particles`）**：同步改锚至 `left: 61.9%; top: 71.5%; bottom: auto; transform: translate(-50%, -100%);`，使灵气粒子直接从石蒲团与打坐修士周身袅袅升起。
   - **探索页站立态（`.scene:not(.scene-idle) .scene-actor`）**：同理在 `.scene-stage-canvas` 内锚定道路前景（如 `left: 50%; top: 88%; height: 42%; transform: translate(-50%, -100%);`），全分辨率稳定不漂移。

### 1.3 任务 1 验收标准
- 在 `390×844`（手机）、`768×1024`（平板）、`1440×900`（桌面）、`1920×1080`（全高清）四档视口下，分别切换 `actor_cultivator_cyan`、`actor_cultivator_white`、`actor_cultivator_elder` 三种形象进入 `/idle`：
  - 盘膝底缘必须正中压在石蒲团上表面，不得偏移至云海或挡住凉亭灯笼；
  - 缩放窗口时立绘与石蒲团保持**零相对位移**。

---

## 二、任务 2：已就位 6 组战斗与功法像素特效原图（共 24 帧）与切图规范

### 2.1 已归档特效原图清单（`assets/pixel/vfx/`）

全部 6 组原图均已生成并逐张视觉验收通过，规格统一为 **`1344×756`（16:9，严格 1 行 × 4 列均分，每列宽 `336px`，纯黑 `#000000` 平铺底色，无文字无边框）**，覆盖游戏中**全部 4 个玩家神通、普攻、3 种战斗丹药、逃跑、3 大妖兽全部招式及通用命中/重击/格挡反馈**：

| 原图文件路径 | 列索引 (`0..3`) | 切图产物 (`web/public/assets/vfx/*.png`) | 阶段与用途 | 推荐去黑底与混合模式 |
| :--- | :---: | :--- | :--- | :--- |
| **`assets/pixel/vfx/vfx-sword-qi-1x4.jpg`**<br>*(青锋剑气 `skill_sword_qi`)* | `0` | `vfx_sword_qi_cast.png` | **施法起手**：青蓝剑气旋涡蓄力 | 亮度转 Alpha + `screen` |
| | `1` | `vfx_sword_qi_release.png` | **放出弹道**：右向破空青色剑气月牙波 | 亮度转 Alpha + `screen` |
| | `2` | `vfx_sword_qi_impact.png` | **命中斩击**：青白十字交叉剑气爆裂 | 亮度转 Alpha + `screen` |
| | `3` | `vfx_sword_qi_end.png` | **结束消散**：残留剑芒与青色星火消散 | 亮度转 Alpha + `screen` |
| **`assets/pixel/vfx/vfx-thunder-1x4.jpg`**<br>*(九霄引雷诀 `skill_thunder`)* | `0` | `vfx_thunder_cast.png` | **施法引雷**：紫金八卦雷纹法阵展开 | 亮度转 Alpha + `screen` |
| | `1` | `vfx_thunder_release.png` | **天雷放出**：乌云紫白雷柱直劈而下 | 泛洪去黑底 + `normal`*(保留乌云暗部)* |
| | `2` | `vfx_thunder_impact.png` | **雷霆轰击**：触地紫白电光柱与分叉雷弧 | 亮度转 Alpha + `screen` |
| | `3` | `vfx_thunder_end.png` | **结束余电**：紫电余弧与雷烟消散 | 亮度转 Alpha + `screen` |
| **`assets/pixel/vfx/vfx-qi-shield-1x4.jpg`**<br>*(八卦护体金光 `skill_qi_shield`)* | `0` | `vfx_shield_cast.png` | **施法结阵**：脚下透视金色太极八卦阵升光 | 亮度转 Alpha + `screen` |
| | `1` | `vfx_shield_aura.png` | **放出/常驻护罩**：金光八卦球形护盾 | 亮度转 Alpha + `screen` |
| | `2` | `vfx_shield_block.png` | **受击格挡反馈**：护盾吸收伤害时的金色震荡波 | 亮度转 Alpha + `screen` |
| | `3` | `vfx_shield_end.png` | **护盾碎裂/结束**：金色八卦光瓣崩散 | 亮度转 Alpha + `screen` |
| **`assets/pixel/vfx/vfx-heal-elixir-1x4.jpg`**<br>*(回春灵符与三大战斗丹药)* | `0` | `vfx_talisman_cast.png` | **灵符施法**：悬空古符燃起翡翠金光 | 泛洪去黑底 + `normal` |
| | `1` | `vfx_heal_aura.png` | **回春放出/结束**：翡翠灵叶螺旋回血光柱 | 亮度转 Alpha + `screen` |
| | `2` | `vfx_mana_aura.png` | **回灵放出/结束**：湛蓝灵水环绕回蓝光柱 | 亮度转 Alpha + `screen` |
| | `3` | `vfx_buff_aura.png` | **战意增益**：赤金烈焰上升攻势光焰（凝元散） | 亮度转 Alpha + `screen` |
| **`assets/pixel/vfx/vfx-monster-skills-1x4.jpg`**<br>*(三大妖兽专属招式)* | `0` | `vfx_wolf_howl_cast.png` | **赤眼妖狼·血啸施法**：暗红煞气扩散震波 | 亮度转 Alpha + `screen` |
| | `1` | `vfx_wolf_claw_slash.png` | **赤眼妖狼·血爪放出/命中**：左向猩红三连利爪痕 | 亮度转 Alpha + `screen` |
| | `2` | `vfx_golem_rock_slam.png` | **青苔石傀·山岩重拳命中**：碎石崩地冲击波 | 泛洪去黑底 + `normal`*(保留岩石实感)* |
| | `3` | `vfx_deer_sword_wave.png` | **幽林灵鹿·鹿角剑波放出**：左向青冥翡翠月牙波 | 亮度转 Alpha + `screen` |
| **`assets/pixel/vfx/vfx-hit-feedback-1x4.jpg`**<br>*(通用普攻 / 命中 / 重击 / 逃跑)* | `0` | `vfx_basic_slash.png` | **普攻放出**：银青色利刃弧光单斩 | 亮度转 Alpha + `screen` |
| | `1` | `vfx_hit_spark.png` | **普通受击反馈**：白金色放射受击星芒火花 | 亮度转 Alpha + `screen` |
| | `2` | `vfx_heavy_hit.png` | **重击/致死反馈**：赤金烈芒爆发星爆 | 亮度转 Alpha + `screen` |
| | `3` | `vfx_flee_smoke.png` | **逃跑结束**：仙侠青白遁雾烟尘 | 泛洪去黑底 + `normal` |

### 2.2 切图与透明化脚本扩展规范（此部分交由 GPT 实现）
扩展 `scripts/slice_pixel_assets.py` 与 `scripts/verify_pixel_assets.py`，读取 `assets/pixel/vfx/*.jpg` 输出全部 **24 份 `256×256` RGBA PNG** 至 `web/public/assets/vfx/`：
1. **4 等分裁切**：每张 `1344×756` 原图按水平 4 列切分（每列 `[col*336, 0, (col+1)*336, 756]`）；
2. **双模式去黑底算法**：
   - **模式 A（发光光效类，共 20 帧）**：先检测非黑像素（`max(R, G, B) > 12`）的紧致外接框，再按亮度通道平滑计算透明度和反预乘：`alpha = clamp((max(R,G,B) - 10) / (255 - 10), 0, 1)`，将光晕外缘纯黑平滑过渡为全透明、发光核心保持高亮度；
   - **模式 B（实体材质类，共 4 帧：`vfx_thunder_release`、`vfx_talisman_cast`、`vfx_golem_rock_slam`、`vfx_flee_smoke`）**：使用与角色立绘相同的**四边连通域泛洪去黑底（BFS from edges，种子 `(0,0,0)`，容差 `ΔRGB ≤ 24`）**，保留雷云、岩石、灵符与烟雾内部阴影细节；
3. **居中缩放封装**：将去底后的非透明主体按最大边缩放入 `236×236`（留 `10px` 安全呼吸边避免旋转/放大时贴边裁切），居中贴合到 `256×256` 透明画布中导出；
4. **`verify_pixel_assets.py` 扩展**：新增校验全部 24 份 `vfx_*.png` 存在、尺寸均为 `256×256`、含非空透明像素与有效前景像素占比（避免误切空图）。

---

## 三、任务 3：精细战斗打击感演出引擎实现规范

> **此部分交由 GPT 实现**

### 3.1 后端轻量增强：结构化本回合事件 `lastTurnEvents`（推荐，零破坏兼容）
目前 `BattlePanel.vue:116-160` 通过正则解析中文战报 `recentLogs` 来反推打击动画，无法精确区分具体招式、重击、护盾破盾或逃跑成功/失败。建议在 `BattleEngine.java` 中增加一个轻量数组字段 `lastTurnEvents`（每次 `advance(...)` 清空重写，仅记录本回合按真实出手顺序发生的 1~4 个原子事件，随现有 `BATTLE_UPDATE` 快照一并下发）：

```json
"lastTurnEvents": [
  {
    "seq": 1,
    "actor": "player",
    "target": "enemy",
    "kind": "CAST_SKILL",         // ATTACK | CAST_SKILL | USE_ITEM | FLEE
    "actionCode": "skill_sword_qi",
    "actionName": "青锋剑气",
    "damage": 38,
    "shieldAbsorbed": 0,
    "shieldBroken": false,
    "healHp": 0,
    "restoreMp": 0,
    "buffCode": null,
    "fleeSuccess": false,
    "killed": false
  }
]
```
- **兼容与安全**：不影响现有 `recentLogs` 文本格式与既有单测；若前端拿到无 `lastTurnEvents` 的旧快照，降级沿用基于 `recentLogs` 招式名匹配的兜底映射。

### 3.2 四阶段动作编排状态机（`web/src/components/battle/battleChoreography.ts`）

将当前简陋的单帧位移（`120ms lunge + 180ms hit`）升级为完整的**四阶段打击感时间轴**，每个战斗事件按顺序执行：

```text
[阶段 1: CAST 施法起手] ──▶ [阶段 2: RELEASE 招式放出] ──▶ [阶段 3: IMPACT 命中顿帧+反馈] ──▶ [阶段 4: FINISH 结束收招]
      180–220ms                   200–260ms                    180–240ms (+HitStop)               140–180ms
```

#### 各阶段具体表现细节
1. **阶段 1 · `CAST`（施法起手，`180~220ms`）**：
   - 施法单位轻微后蓄力（`translateX(calc(var(--lunge) * -0.35)) scale(1.03)`）并叠加 `cast` 特效帧（定位在施法者自身/脚下）；
   - 释放高阶神通（如 `skill_thunder` / `skill_sword_qi`）时，战场背景短暂压暗 `18%` 并弹出极简招式名浮标（如 `【九霄引雷诀】` `360ms` 淡入滑出），强化出招仪式感。
2. **阶段 2 · `RELEASE`（招式放出，`200~260ms`）**：
   - **弹道飞射型**（`skill_sword_qi`、`antler_sword_wave`）：`release` 特效帧从施法者中段沿水平轨迹飞向目标（`left: 24% -> 76%` 或反向），带轻微拖尾缩放；
   - **天降雷击型**（`skill_thunder`）：`vfx_thunder_release.png` 直接锁定敌方上方自顶劈落；
   - **近战突进型**（`ATTACK`、`扑击`、`blood_howl_pounce`、`stone_fist`）：攻击方快速前冲（桌面端 `56px`，手机端 `28px`）并在目标前挥出 `vfx_basic_slash` / `vfx_wolf_claw_slash` / `vfx_golem_rock_slam`；
   - **自身术法/服药型**（`skill_qi_shield`、`skill_talisman_heal`、`mossy_stone_guard`、`azure_spirit_glow`、三大丹药）：直接包裹施法者自身播放光柱或护罩展开动画。
3. **阶段 3 · `IMPACT`（命中打击反馈，`180~240ms`）**：
   - **命中顿帧（Hit-Stop）**：重击/神通命中瞬间冻结突进姿态 **`65ms`**，紧接释放弹回，显著增强拳拳到肉的重量感；
   - **受击体反馈**：受击角色叠加高对比闪白（`filter: brightness(2.4) saturate(0.25)` `80ms`）+ 快速受击后仰抖动（普攻 `±6px`、神通/重击 `±11px`）；
   - **战场屏幕微震（`.battle-arena.shake-light | .shake-medium | .shake-heavy`）**：
     - `shake-light`（普攻）：`±2px`，`120ms`；
     - `shake-medium`（青锋剑气 / 血啸扑咬 / 山岩重拳）：`±5px`，`180ms`；
     - `shake-heavy`（九霄引雷诀 / 致死终结一击）：`±8px`，`240ms`；
   - **分层命中 VFX 叠放**：
     - 叠放该招式对应的 `impact` 特效帧；
     - 若 `shieldAbsorbed > 0`：在受击方外侧同步炸开 **`vfx_shield_block.png`**（金色格挡波纹）；若 `shieldBroken === true`，紧接触发 **`vfx_shield_end.png`**（护盾崩散）！
     - 普攻额外叠加 `vfx_hit_spark.png`；神通伤害或 `killed === true` 叠加 **`vfx_heavy_hit.png`** 爆发星芒；
   - **伤害/回血飘字严格对齐命中帧弹出**：重击伤害字号放大 `1.2x` 并带初帧弹性放大（`scale(1.35 -> 1.0)`），确保「击中瞬间跳血条 + 弹数字 + 响音效」三感合一！
4. **阶段 4 · `FINISH`（结束收招，`140~180ms`）**：
   - 播放对应 `end` 消散帧（如 `vfx_sword_qi_end` / `vfx_thunder_end` / `vfx_flee_smoke`），攻击者平滑回位；
   - 若 `killed === true`，倒下单位播放 `350ms` 像素灰度下沉消散过渡，随后再弹出胜负/道消身陨结算弹窗。
5. **常驻护盾视觉态（持续反馈）**：
   - 当我方或敌方单位当前 `unit.shield > 0` 时，在角色立绘外层叠加一层低透明度呼吸脉冲的 `vfx_shield_aura.png`（`opacity: 0.42~0.58; mix-blend-mode: screen`），让玩家无需盯数字就能直观看到「八卦护体金光」仍在护身！

### 3.3 全招式 → 特效素材精确映射表

| 动作 / `actionCode` | 阶段 1（施法） | 阶段 2（放出） | 阶段 3（命中反馈） | 阶段 4（结束） | 震屏强度 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **玩家普攻 (`ATTACK`)** | 微蓄力 | `vfx_basic_slash`（目标前斜斩） | `vfx_hit_spark`（受击火花） | 淡出回位 | `light` |
| **青锋剑气 (`skill_sword_qi`)** | `vfx_sword_qi_cast` | `vfx_sword_qi_release`（右向弹道） | `vfx_sword_qi_impact` + `vfx_hit_spark` | `vfx_sword_qi_end` | `medium` |
| **九霄引雷诀 (`skill_thunder`)** | `vfx_thunder_cast` | `vfx_thunder_release`（天降雷柱） | `vfx_thunder_impact` + `vfx_heavy_hit` | `vfx_thunder_end` | `heavy` |
| **八卦护体金光 (`skill_qi_shield`)** | `vfx_shield_cast` | `vfx_shield_aura`（护罩成形） | 护盾常驻态开启（被击触发 `vfx_shield_block`） | 柔和金光收束 | 无 |
| **回春灵符 (`skill_talisman_heal`)** | `vfx_talisman_cast` | `vfx_heal_aura`（翡翠回春柱） | 绿字回血飘字 | 灵叶消散 | 无 |
| **回春丹 (`elixir_hp_small`)** | 丹气微闪 | `vfx_heal_aura` | 绿字回血飘字 | 灵光淡出 | 无 |
| **回灵丹 (`elixir_mp_small`)** | 丹气微闪 | `vfx_mana_aura` | 蓝字回灵飘字 | 灵波淡出 | 无 |
| **凝元散 (`elixir_minor_tonic`)** | 丹气微闪 | `vfx_buff_aura` | 金字加持飘字 | 战意余焰 | `light` |
| **逃跑 (`FLEE`)** | 蓄势转身 | 成功：`vfx_flee_smoke` + 角色左掠淡出<br>失败：`vfx_flee_smoke` 受阻回弹 | — | 离开/受阻 | 无 |
| **妖兽扑击 (`ENEMY_ATTACK`)** | 妖兽后缩 | 左向扑击 + `vfx_basic_slash`*(水平镜像)* | `vfx_hit_spark`*(护盾吸收则叠 `vfx_shield_block`)* | 回位 | `light` |
| **赤眼妖狼·血啸扑咬 (`blood_howl_pounce`)** | `vfx_wolf_howl_cast` | `vfx_wolf_claw_slash`（猩红三爪） | `vfx_heavy_hit`*(护盾吸收叠 `vfx_shield_block`)* | 红雾消散 | `medium` |
| **青苔石傀·山岩重拳 (`stone_fist`)** | 岩拳蓄力 | 突进砸地 | `vfx_golem_rock_slam` + `vfx_heavy_hit` | 碎石落尘 | `medium` |
| **青苔石傀·磐石护体 (`mossy_stone_guard`)** | `vfx_golem_rock_slam`*(脚下聚岩)* | 岩盾闪耀 | 金/灰加持飘字 | 稳定态 | `light` |
| **幽林灵鹿·鹿角剑波 (`antler_sword_wave`)** | 灵鹿聚光 | `vfx_deer_sword_wave`（左向剑波） | `vfx_sword_qi_impact` + `vfx_heavy_hit` | 青冥星散 | `medium` |
| **幽林灵鹿·青冥灵光 (`azure_spirit_glow`)** | `vfx_heal_aura` | `vfx_shield_aura` | 绿字回血 + 护盾飘字 | 灵光常驻 | 无 |

### 3.4 Web Audio API 复古像素战斗音效（`web/src/services/pixelAudio.ts`）
目前「修行设置」与顶栏已有 `preferences.sound` 开关，建议用纯浏览器内置 `Web Audio API` 合成轻量 16-bit 像素音效（无需引入任何外部 MP3/WAV 文件，总代码 < 140 行）：
- 严格遵循 `preferences.sound === true` 才发声；用户首次点击或按键时惰性初始化/恢复 `AudioContext`；
- 合成 8 组短促清脆的复古音效并绑定至 4 阶段时间轴：
  1. `playSlash()`（白噪高频滤波扫频 `90ms` — 普攻/剑气放出）；
  2. `playCastChime()`（三角波上行双音 `120ms` — 施法起手）；
  3. `playHitLight()` / `playHitHeavy()`（方波+低频噪音瞬态冲撞 `70~140ms` — 命中顿帧同步触发）；
  4. `playThunder()`（低频隆隆噪声 + 高频锯齿劈裂 `260ms` — 九霄引雷诀）；
  5. `playShieldBlock()`（高音清脆金属双泛音 `130ms` — 八卦护盾成形与格挡）；
  6. `playHeal()`（五声音阶柔和上行琶音 `180ms` — 回春灵符/丹药）；
  7. `playFlee()`（下降气流感扫频 `140ms` — 逃跑遁雾）。

### 3.5 无障碍、性能与首屏细节收口
1. **减少动效模式（`preferences.reduceMotion` / `prefers-reduced-motion`）**：
   - 自动禁用屏震、位移与连续缩放动画，仅以简洁 `180ms` 静态淡入展示命中特效帧与飘字，保持可读性与流畅度。
2. **资源预加载**：进入 `BattlePanel` 挂载时静默预加载当前战局涉及的 VFX PNG（`new Image().src = ...`），避免首次施放神通时出现首帧加载空白。
3. **顺带收口战斗首屏可视性（桌面 `1440×900`）**：
   - 将 `.battle-basic-actions` 底部较高的「望尘法则」多行框改为紧凑 2 行或移至顶部 `.battle-heading` 的警示胶囊标签（悬停显示完整法则），释放约 `65px` 垂直高度，使 `1440×900` 桌面端 `战报卷宗` 完整落入首屏无需滚动。

---

## 四、建议实施顺序与验收标准（此部分交由 GPT 实现）

| 阶段 | 交付内容 | 验收标准 |
| :--- | :--- | :--- |
| **Step 1：VFX 切图与校验** | 扩展 `scripts/slice_pixel_assets.py` 与 `verify_pixel_assets.py`，从 `assets/pixel/vfx/*.jpg` 产出 24 张 `256×256` 透明 PNG 至 `web/public/assets/vfx/` | `verify_pixel_assets.py` 全部通过（共 `27 + 11 + 24 = 62` 份成品资源 0 缺失、无黑边矩形框） |
| **Step 2：洞府蒲团零漂移对齐** | 改造 `JourneyView.vue` 引入 `ResizeObserver` 同步 `16:9` `.scene-stage-canvas`、精确锚点 `(61.9%, 72.5%)`、蒲团接触影与同步灵气粒子 | `390×844`、`768×1024`、`1440×900`、`1920×1080` 下三名修士均稳坐石蒲团正中，拖动缩放窗口零漂移 |
| **Step 3：后端 `lastTurnEvents`（推荐）** | `BattleEngine.java` 补充每回合结构化 `lastTurnEvents` 快照字段，保持 100% 向下兼容与 OpenAPI/测试通过 | 后端全部单测 + 集成测试 0 失败；单回合多次动作（如先服药后受击、护盾吸收/破盾）事件顺序与战报完全一致 |
| **Step 4：战斗 4 阶段打击感引擎与音效** | 实现 `battleChoreography.ts`、`BattleVfxLayer.vue`、`pixelAudio.ts` 与 `BattlePanel.vue` 集成，含 4 阶段动画、顿帧、受击闪白、分层屏震、护盾常驻/格挡反馈、减少动效降级与战斗首屏高度收口 | `npm --prefix web run build` 0 错误；浏览器实机验证：普攻、青锋剑气、九霄引雷诀、八卦护体金光（含被攻击格挡金波）、回春丹/回灵丹、妖兽普攻与技能均呈现清晰 4 阶段特效与同步飘字，控制台 0 报错 |
