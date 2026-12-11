# 《望尘大陆》v0.1 实机浏览器巡检修补清单

> **巡检时间**：2026-12-11（实机访问 `http://127.0.0.1:5173`，覆盖桌面 `1440×900` 与移动 `390×844`）
> **分工说明**：以下 6 项均为实机浏览器验收定位出的前端 UI/交互打磨项，**全部交由 GPT 实现与复测**。后端接口与整体核心玩法均已跑通、控制台 0 报错，本次仅涉及前端样式与轻量状态联动优化。

> **修补状态（2026-12-11）**：6 项均已实现并完成本机浏览器回归。两个子代理分别处理战斗读数/浮层和战局共享/移动传音入口，主线负责样式整合与实机验收。下文保留原始问题、定位与修改方案供追溯，行号与旧样式不代表修改后的代码。

---

## P1 — 必须修复（直接影响视觉整洁度与核心交互）

### 1. `PixelPanel` 四角回纹装饰压住面板内部文字
- **现象**：
  - 右侧聊天框「山海传音」的「山」、底部「在线道友 2」与「查看名册 ›」（右缘轻微被裁）压在四角装饰方块上；
  - 右下角「修行手札」的「修」被左上角回纹压住；
  - 战斗面板（临阵斗法）中的「气息平稳 · 无附加状态」「神通 / 四式 · 1/2/3/4」「丹药」「战报卷宗」均与四角回纹重叠。
- **定位**：
  - `web/src/styles/phase-five.css:21`：`.pixel-panel .corner` 为 `width: 17px; height: 17px; border-width: 4px;`（距边 `5px`，实际占位至面板内 `22px`）。
  - 以下容器内边距小于 `22px`：
    - `web/src/components/chat/ChatRoom.vue:150`（`.chat-room { padding: 11px; }`）
    - `web/src/styles/phase-five.css:95`（`.journey-note { padding: 18px; }`）
    - `web/src/components/battle/BattleUnitCard.vue:38`（`.battle-unit-card { padding: 14px 17px 12px; }`）
    - `web/src/components/battle/battle.css:40`（`.battle-console > .pixel-panel { padding: 13px 12px; }`）
- **修改方案**：
  1. 收敛 `.pixel-panel .corner` 尺寸至 `width: 11px; height: 11px; border-width: 2px;`，四角偏移 `4px`（外缘占位降至 `15px`）；
  2. 为上述 4 处 `PixelPanel` 容器设置安全内边距（建议上下左右 ≥ `18px`，或标题行/底栏左右留足内边距避开 `15px` 角标）；
  3. 调整 `ChatRoom.vue` 底部 `.room-online` 左右间距，确保「查看名册 ›」完整展示且不贴边。
- **验收标准**：桌面 `1440×900` 与移动 `390×844` 下，主界面、聊天抽屉、修行手札与战斗面板所有文字和按钮均与四角回纹保持 ≥ `4px` 净空。

---

### 2. 战斗分段血/蓝条数字对比度偏低
- **现象**：战斗面板中 `120 / 120`、`80 / 80`、`95 / 95` 白色文字直接叠在亮色分段格子和深色 5% 竖分隔线上，识别费力。
- **定位**：
  - `web/src/components/pixel/PixelBar.vue:8`
  - `web/src/components/battle/BattleUnitCard.vue:49-58`
- **修改方案（推荐方案 A，还原 `docs/ui-design/ui-battle-layout.jpg`）**：
  - 给 `PixelBar.vue` 增加可选 prop `valuePosition?: 'inside' | 'outside'`（默认 `'inside'` 保持顶栏不变）；
  - 在 `BattleUnitCard.vue` 中传入 `value-position="outside"`，将 `.bar-row` 改为 3 列网格（`grid-template-columns: 52px minmax(0, 1fr) auto;`），让 `{{ value }} / {{ max }}` 显示在分段条右侧深底区域，彻底脱离格线干扰（`< 700px` 小屏可放到标签行右侧，如 `气血 HP  120 / 120`）。
- **验收标准**：战斗界面满血、半血、残血状态下，敌我 HP/MP 读数在桌面与手机视口均一眼清晰，无竖格穿透文字。

---

### 3. 战斗点击神通/丹药后 Tooltip 残留遮挡战场
- **现象**：鼠标点击释放神通或嗑丹药后，按钮进入冷却态（使用 `aria-disabled="true"` 保持可聚焦），焦点仍停留在按钮上，导致上方大号 `.battle-slot-tooltip` 持续显示并挡住战场底部角色名与提示语。
- **定位**：
  - `web/src/components/battle/battle.css:72`（`.battle-slot-wrap:focus-within > .battle-slot-tooltip { visibility: visible; }`）
  - `web/src/components/battle/BattlePanel.vue:220-221`（`performSkill` / `performItem`）
- **修改方案**：
  1. 将 `battle.css:72` 的 `:focus-within` 收窄为 **仅键盘聚焦可见**：`.battle-slot:focus-visible ~ .battle-slot-tooltip { visibility: visible; }`（鼠标点击不常驻）；
  2. 在 `isAwaitingTurn` 或 `isPresenting` 为 `true` 时，为 `.battle-console` 附加状态类（如 `.is-busy`）统一隐藏 `.battle-slot-tooltip`，避免回合演出期间浮层遮挡战况；
  3. 鼠标点击触发 `performSkill` / `performItem` 时，对鼠标触发的按钮执行 `blur()`。
- **验收标准**：鼠标点击 `青锋剑气` 或 `回春丹` 后，浮层立即消失、不遮挡战场；鼠标移入或键盘 `Tab` 聚焦槽位时仍可正常查看技能/丹药说明。

---

### 4. 移动端（`390×844`）悬浮「传音 · N」遮挡底部按钮 & 日志首行顶边微裁
- **现象**：
  - 在 `390×844` 视口的 `/idle` 与 `/explore` 页面中，右下角悬浮按钮 `.mobile-chat`（「传音 · 2」）直接压住底部右侧的「外出历练 →」按钮；
  - 移动端「历练日志」滚动容器首行文字上沿偶有轻微贴边裁剪。
- **定位**：
  - `web/src/views/GameShell.vue:140`
  - `web/src/styles/phase-five.css:198, 209, 249`
- **修改方案**：
  1. 推荐方案：`< 1024px` 时将「传音 · N」移入顶部 `.topbar-actions`（或置为独立紧凑顶栏入口，与设置/离山并列），取消右下角悬浮定位，彻底消除对主操作区的遮挡；
     - *备选方案*：若保留悬浮按钮，则需给 `.main-stage` 底部增加 `padding-bottom: 64px` 确保底部按钮可滚出遮挡区；
  2. 为 `.journal-entries` 补充 `padding-top: 4px`，确保首条日志上沿不被裁切。
- **验收标准**：`390×844` 下 `/idle`、`/explore`、`/bag`、`/skills` 四个页面所有操作按钮 100% 无遮挡可点击，且零横向溢出。

---

## P2 — 体验与状态联动打磨

### 5. 激战中返回探索页未禁用探索按钮，且 409 告警条不自动清除
- **现象**：战斗进行中点「收起」回到 `/explore` 后，「点击探索 · 5 精力」仍可点击并触发 `POST /api/explore/step -> 409 Conflict` 红色报错条；战局胜利结束后回到探索页，该旧报错条仍停留在顶部直到手动点 `✕`。
- **定位**：
  - `web/src/views/GameShell.vue:26`（`battle` 状态仅在壳组件局部维护）
  - `web/src/views/JourneyView.vue:70-77, 94, 96`
- **修改方案**：
  1. 将活跃战局状态（至少 `inActiveBattle: boolean` 与 `reopenBattle()`）提升至 Pinia store（或通过 `provide/inject` 由 `GameShell.vue` 注入给 `JourneyView.vue`）；
  2. `JourneyView.vue` 检测到 `inActiveBattle === true` 时：
     - 探索区主按钮切换为「返回当前战局」（点击直接重开 `BattlePanel`），不再允许触发 `/api/explore/step`；
     - 禁用探索换区按钮；
  3. 监听 `inActiveBattle` 由 `true` 变为 `false` 时，自动清空 `error.value = ''` 并刷新 `loadRegions()`。
- **验收标准**：战斗中收起面板切回 `/explore`，探索按钮直接引导返回战局、不产生 409 请求；战局结束回到 `/explore` 无残留错误提示。

---

### 6. `/explore` 页「精力每 5 分钟恢复 1 点」桌面端断行不佳
- **现象**：桌面端「1」和「点」被折成两行。
- **定位**：`web/src/styles/pixel-theme.css:7` 中 `.main-actions > small { max-width: 100px; }` 过窄。
- **修改方案**：桌面端改为 `max-width: none; white-space: nowrap; flex-shrink: 0;`（移动端维持现有 `grid-column: 1 / -1; text-align: center;`）。
- **验收标准**：`1440×900` 与 `1280×800` 下探索页精力恢复说明单行完整显示。

---

## 回归验证要求（GPT 修改后执行）
1. `npm --prefix web run build`（TypeScript 校验 + Vite 生产构建 0 错误）；
2. 桌面 `1440×900` 与手机 `390×844` 下复检 `/idle`、`/explore`、`/bag`、`/skills` 及活跃战斗界面，确认上述 6 项全部消除且控制台 `0 error`。

---

## 修补与验收记录（2026-12-11）

| 项目 | 实现结果 | 实机验收 |
| --- | --- | --- |
| 1. 四角压字 | 角标缩为 11px、2px 边框、4px 偏移；聊天、手札与战斗面板采用 20px 安全内边距，在线名册入口不折行 | 桌面主界面及战斗、手机聊天抽屉与战斗文字避开角标 |
| 2. 血蓝读数 | `PixelBar` 新增可选外置数值；战斗桌面读数在条右侧深底区域，手机读数在标签行右侧 | 满血、半血与残血读数清晰，无分段格线穿透数值 |
| 3. 浮层残留 | 鼠标点击后隐藏说明并将焦点移至战斗面板；回合等待、演出与恢复期间隐藏浮层，保留键盘焦点说明 | 青锋剑气、回春丹、回灵丹点击后无残留浮层；Tab 聚焦仍显示说明 |
| 4. 手机传音与日志 | 传音入口迁入顶栏操作区，取消浮动遮挡；日志顶部增加 4px 留白 | 390×844 四个页面与聊天抽屉通过；补查 320×740 布局无横向溢出，抽屉关闭后焦点返回入口 |
| 5. 激战探索联动 | 壳层通过类型化 `provide/inject` 共享活跃战局；探索显示返回战局、禁用换区；结束清错刷新并拒绝过期响应 | 收起后切换背包、功法、探索保持收起；返回同一战局；胜利离场后恢复探索且无残留告警 |
| 6. 精力提示断行 | 取消说明最大宽度并保持单行 | 1440×900、1280×800 下完整单行显示 |

### 构建检查

`npm.cmd --prefix web run build` 通过 TypeScript 校验及 Vite 生产构建。构建日志保存在忽略提交的 `.local/ui-polish-build.log`。本轮只改前端与文档，未在本机重复执行后端 Maven 测试。

### 浏览器与实战检查

使用独立合成 PLAYER 账号，在本机 Chrome 完成 1440×900、390×844 的所列页面与战斗检查，补查 320×740 布局及 1280×800 精力说明；所测页面没有横向溢出。与赤眼妖狼的真实 8 回合战斗覆盖施法、生命/灵力丹药与普攻，胜利时我方 HP 37/120、MP 50/80，敌方 HP 0/95；结算修为 +36、灵石 +5、灵草 ×1，收剑离场后探索恢复正常。最终整页刷新后控制台 `error/warn=[]`。验收账号已登出，临时视口已恢复。

本记录覆盖这 6 项本机 UI 回归；Phase 6 完整双浏览器界面全流程仍按其独立验收记录保留待验状态。

### 测试服务器部署检查

2026-12-11 已部署固定提交 `a13570e3591ffb799956b973450a95e8e23907b6` 的前端镜像 `wangchen-continent-web:ui-a13570e`。三个容器 healthy，后端及数据库容器未重启；公网页面和静态文件内容校验、游戏数据 API、登录及 WSS 心跳通过。数据库备份与旧前端配置已保存在仓库外，正式 v0.1.0 标签保持原提交。

随后补修部署素材权限：原镜像中图片和字体 0600 引起 403，现由 Dockerfile 固定静态目录 0755、文件 0644，使用修补镜像 `wangchen-continent-web:ui-a13570e-perms1`。已补查全部公开文件，CI 同时加入受限权限下构建及重启后的全量静态检查。
