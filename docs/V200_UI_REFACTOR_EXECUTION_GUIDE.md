# 《望尘大陆》v2.0 全站暗墨水墨极简 UI 重构与素材接入执行文档

> **用途**：本文件是全站 **14 屏视觉定稿**（`docs/ui-design/ui-v2b-main-hub.jpg` 与全部 13 张 `docs/ui-design/ui-v2c-*.jpg`，覆盖登录、注册、创角择身与局内 11 大核心页面）的**直接可执行工程施工手册**，同时合并收口 v1.0.0 本地浏览器审查遗留的 9 项缺陷。按 **Phase 1 → Phase 5** 顺序执行即可完成全站 UI 焕新、38 份新素材接入、战斗多丹药「丹匣」改造及回归验证。
>
> **基线**：`v1.0.0`（`305` 本地素材 / `286` 条 CDN 映射 / `19` 仅本地素材，三栏像素风壳层）。
> **目标**：`v2.0.0`（`328` 本地素材 / `313` 条 CDN 映射 / `15` 仅本地素材，全屏暗墨水墨留白 + 极简 1px 黯金玻璃浮层 + 底部 9 项单色金印 Dock + 战斗可展开多丹药「丹匣」 + 9 项 v1.0.0 审查缺陷修复）。

---

## 0. 执行前硬性约束与红线

1. **禁止删除 `web/public/assets/` 既有 305 个文件**：本版本为**15 个同名高质量水墨替换 + 23 个新增文件**（总数 `305 + 23 = 328`），严禁误删旧图标、怪物、NPC、VFX 或视频文件。
2. **CDN 直链原样写入禁令**：123 云盘直链末尾含 `==.webp` / `==.png` / `==.svg`，必须**逐字原样写入 `CDN_ASSETS`**，禁止二次 `encodeURIComponent`。
3. **仅改前端与少量既定后端 Bug**：不新增 Flyway 数据库迁移脚本（维持 `V15`），不改动既有 `V1 ~ V15` 迁移文件。
4. **图片渲染清晰度注意**：旧样式 `pixel-theme.css` 全局设置了 `img { image-rendering: pixelated; }`，会导致新版 1080p 水墨场景和 512px 水墨主角立绘出现锯齿失真。Phase 2 必须将 `image-rendering: pixelated` 收敛为**仅作用于旧像素小图标/旧像素怪物**，新版水墨场景、主角与 SVG 统一使用平滑插值（`image-rendering: auto`）。
5. **发布收口要求**：全部改动与本地测试（`mvn test`、`npm run build`、`npm run test:assets`、`npm run test:combat`、`npm run api:check`）通过后，必须按 [AGENTS.md](../AGENTS.md) §4.3 在远程测试服务器完成 Docker Compose 构建、部署、健康检查与 4 项脱敏汇报。

---

## Phase 1：同步 38 份 v2.0 素材、更新 `cdnAssets.ts` 与 `assets.test.mjs`

### 1.1 拷贝本地回退源（必做，`npm run test:assets` 强校验）

源目录为已完成质检并上传 123 云盘的 `.local/v2.0/`（含 `scenes/` 11、`actors/` 9、`icons/` 18，共 38 份文件）：

```powershell
foreach ($sub in 'scenes', 'actors', 'icons') {
    Copy-Item -Path ".\.local\v2.0\$sub\*" -Destination ".\web\public\assets\$sub\" -Force
}
(Get-ChildItem .\web\public\assets -Recurse -File).Count
```

核验结果：文件总数必须精确等于 **`328`**（其中 `scenes=29`、`actors=31`、`icons=187`、`vfx=64`、`npcs=6`、`video=11`）。

> **说明**：15 份同名替换（`scenes/` 6 张主场景 + `actors/` 9 张主角图）会直接覆盖旧像素图；23 份新增（`scenes/` 5 张新核心界面底图 + `icons/` 18 枚单色黯金 SVG）会补充到对应目录。

### 1.2 v2.0 全量 38 条 123 云盘 CDN 映射表（`assets.test.mjs` 权威清单）

> ⚠️ **格式约束**：下表严格沿用 `| \`key\` | \`https://...\` |` 列格式，供 `web/scripts/assets.test.mjs` 自动解析校验。

| 素材键（`web/public/assets/` 相对路径） | 123 云盘 CDN 直链 | 变更类型 |
| --- | --- | --- |
| `scenes/宗门大殿.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqoweds4psb57DIQwAqF0DGxPDIUvAF==.webp` | 替换既有 CDN |
| `scenes/问道剑巅.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usso70r4sqntxDIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/天劫雷台.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2k3n1fp6cr44DIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/天骄仙碑殿.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5syd5lhb4v5wymDIQwAqF0DGxPDIUvAF==.webp` | 替换既有 CDN |
| `scenes/秘境试炼台.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usso59w4spl8gDIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/灵泉洞府.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s88e598p8qaufDIQwAqF0DGxPDIUvAF==.webp` | 原仅本地 → 升级 CDN |
| `scenes/炼丹室.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8lgjh79jxvqgDIQwAqF0DGxPDIUvAF==.webp` | 原仅本地 → 升级 CDN |
| `scenes/坊市长街.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q7481ct9gx35fDIQwAqF0DGxPDIUvAF==.webp` | 原仅本地 → 升级 CDN |
| `scenes/洞府器房.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfcd88d9mbtssDIQwAqF0DGxPDIUvAF==.webp` | 原仅本地 → 升级 CDN |
| `scenes/洞府静室.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8lgigd9jv9f9DIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/藏经阁.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqowbsi4pnj27DIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `actors/青衫剑修.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2k35hwp5z5e2DIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/青衫剑修_打坐.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s88dyw4p8flwuDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/青衫剑修_头像.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2k37bfp60xc6DIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/白衣剑修.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5ussnr504sa37gDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/白衣剑修_打坐.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqow61x4pchtqDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/白衣剑修_头像.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8lgcqy9jkn8fDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/墨袍道长.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5syd5e9e4urb0yDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/墨袍道长_打坐.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s88dyaxp8e7l5DIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/墨袍道长_头像.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5syd5eru4ushxvDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `icons/nav-idle.svg` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q747ysx9gskp7DIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/nav-explore.svg` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8lgfuk9jqguuDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/nav-bag.svg` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q747yad9gr84tDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/nav-skills.svg` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzustvlp38y9aDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/nav-ranking.svg` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s88e2dup8lel0DIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/nav-secret.svg` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzustcqp37yz0DIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/nav-market.svg` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8lggd09jrviqDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/nav-sect.svg` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqowarq4pljzkDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/nav-solo-dungeon.svg` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8lghdq9jtwtkDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/hud-spirit-stone.svg` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q747xrf9gq10aDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/hud-stamina.svg` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfcd5499m5hsvDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/hud-mail.svg` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqow7mv4pf0a4DIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/hud-sound-on.svg` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2k390kp627rpDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/hud-sound-off.svg` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzusrb4p33jyyDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/hud-settings.svg` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5ussntow4sf0idDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/hud-pillbox.svg` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5syd5fsl4uusnsDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/ornament-corner-fret.svg` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8lghwy9juqvcDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/ornament-divider.svg` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfcd7q09ma85uDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |

### 1.3 更新 `web/src/utils/cdnAssets.ts`

1. **原地替换 11 条既有键的 URL**（不可出现重复键）：
   - `scenes/宗门大殿.webp`、`scenes/天骄仙碑殿.webp`
   - `actors/青衫剑修.png`、`actors/青衫剑修_打坐.png`、`actors/青衫剑修_头像.png`
   - `actors/白衣剑修.png`、`actors/白衣剑修_打坐.png`、`actors/白衣剑修_头像.png`
   - `actors/墨袍道长.png`、`actors/墨袍道长_打坐.png`、`actors/墨袍道长_头像.png`
2. **末尾追加 27 条新键**（4 条原仅本地升级为 CDN 的场景 + 5 条全新场景 + 18 条全新 SVG 图标），最终 `CDN_ASSETS` 键数由 `286` 升至 **`313`**。

### 1.4 同步更新 `web/scripts/assets.test.mjs`（必改，否则 `npm run test:assets` 报错）

在 `web/scripts/assets.test.mjs` 中：
1. 读取本文件 `../../docs/V200_UI_REFACTOR_EXECUTION_GUIDE.md` 并提取 `v200Mappings`（共 `38` 条）：
   ```js
   const v200Guide = await readFile(new URL('../../docs/V200_UI_REFACTOR_EXECUTION_GUIDE.md', import.meta.url), 'utf8')
   const v200Mappings = [...v200Guide.matchAll(mappingRow)]
   // 按版本先后合并，使 v2.0 同名替换的 11 条 URL 覆盖旧版映射：
   const mappings = [...baselineMappings, ...v100Mappings, ...v200Mappings]
   const expectedCdn = new Map(mappings.map(([, key, url]) => [key, url]))
   ```
2. 更新 `localScenes`（4 个场景已升级到 CDN）：
   ```js
   const localScenes = ['九霄仙墟', '混沌仙墟', '赤炎古道', '赤炎龙墟']
   ```
3. 将 `allFiles` 合并并按 `key` 去重（避免 v2.0 替换旧键时重复计数），将 CDN URL 校验正则放宽为支持 `.svg`：
   ```js
   assert.match(cdn, /^https:\/\/1636471\.cdn\.123clouddisk\.com\/1636471\/[a-z\d]+==\.(png|webp|svg)$/i)
   ```
4. 更新精确计数断言：
   - `v200Mappings.length === 38`
   - `expectedCdn.size === 313`、`assets.CDN_TO_LOCAL_KEY.size === 313`
   - `inventory.length === 328`
   - `counts` 断言：`{ icons: 187, actors: 31, vfx: 64, npcs: 6, scenes: 25 }`
   - `localOnly.length === 15`（4 张仅本地场景 + 11 个视频）
5. 执行验证：`cd web && npm.cmd run test:assets` 必须 100% 通过。

---

## Phase 2：全局暗墨水墨极简 Design Tokens 与全站外壳改造

> **视觉基准**：严格对齐 [ui-v2b-main-hub.jpg](../docs/ui-design/ui-v2b-main-hub.jpg)（主界面）与全部 10 张 `docs/ui-design/ui-v2c-*.jpg` 副屏定稿。

### 2.1 `web/src/styles/pixel-theme.css` — 全面切换暗墨玻璃 Tokens

1. **CSS Custom Properties（`:root`）**：
   ```css
   :root {
     /* 核心墨色与半透明玻璃层 */
     --ink-void: #0a0f12;
     --ink-glass: rgba(14, 19, 22, 0.78);
     --ink-glass-strong: rgba(12, 17, 20, 0.88);
     --ink-glass-soft: rgba(18, 25, 29, 0.62);
     --ink-blur: blur(8px);

     /* 极简双色克制强调体系 */
     --gold-line: rgba(188, 166, 118, 0.35);
     --gold-line-active: rgba(201, 176, 120, 0.85);
     --gold-accent: #c9b078;
     --gold-bright: #e7d3a3;
     --cinnabar: #8e3228;
     --cinnabar-hover: #a63d31;

     /* 文本与语义色阶 */
     --text-primary: #ebe6da;
     --text-secondary: #9ea6a3;
     --text-muted: #78827f;
     --stat-buff: #7cc39e;
     --stat-warn: #d47462;
     --bar-hp: linear-gradient(90deg, #91362c, #b94a3d);
     --bar-mp: linear-gradient(90deg, #2e5d7a, #4a84a6);
     --bar-exp: linear-gradient(90deg, #8e7442, #c9b078);

     /* 字体：衬线宋体/楷体标题 + 清晰无衬线正文（去掉像素块字体违和感） */
     --font-display: 'Noto Serif SC', 'Source Han Serif SC', 'STSong', 'STKaiti', serif;
     --font-ui: 'PingFang SC', 'Microsoft YaHei', system-ui, sans-serif;
     font-family: var(--font-ui);
     color: var(--text-primary);
     background: var(--ink-void);
   }
   ```
2. **修复全局图片锯齿**：移除 `img { image-rendering: pixelated; image-rendering: crisp-edges; }`，改为仅在 `.pixel-sprite, .item-icon img, .vfx-layer img` 上按需保留，确保 1080p 水墨场景、512px 水墨主角与 SVG 图标边缘丝滑锐利。
3. **废除厚重木框与亮黄羊皮纸**：
   - `.pixel-panel`：改为 `background: var(--ink-glass); backdrop-filter: var(--ink-blur); border: 1px solid var(--gold-line); box-shadow: 0 12px 32px rgba(0, 0, 0, 0.45);`
   - `.panel-scroll`：不再使用 `#f0e5cb` 亮黄羊皮纸，统一为 `background: var(--ink-glass-strong); color: var(--text-primary); border-color: rgba(188, 166, 118, 0.5);`（**同时检查弹窗内曾写死 `#503c22` / `#614726` 深棕文字的组件，全部改为 `var(--text-primary)` / `var(--text-secondary)`，确保对比度 ≥ 7:1**）。
   - `.pixel-button`：去掉 3D 凸起阴影和饱和亮绿渐变，改为极简暗墨金边按钮（常规：`rgba(20, 29, 33, 0.85)` + `1px solid var(--gold-line)`；主按钮 `.button-gold`：`rgba(42, 36, 24, 0.88)` + `1px solid var(--gold-accent)`；渡劫/高危主钮 `.button-cinnabar`：`var(--cinnabar)` + 极细黯金边）。

### 2.2 升级基础组件（`PixelPanel.vue` / `PixelModal.vue` / `PixelBar.vue`）

- **`web/src/components/pixel/PixelPanel.vue`**：
  - 将 4 个 `.corner` 的 `3px double` 粗边改为轻量 `16×16` 内联或 `assetUrl('icons/ornament-corner-fret.svg')` 四角镜像回纹（`scaleX(-1)` / `scaleY(-1)`），仅在主要面板与弹窗显示。
- **`web/src/components/pixel/PixelModal.vue`**：
  - 保留既有 Focus Trap、Esc 关闭、ARIA 语义与 `Teleport`；将外层遮罩改为 `rgba(5, 9, 11, 0.72)` + `backdrop-filter: blur(6px)`；标题栏下方使用 `ornament-divider.svg` 风格极细金线。
- **`web/src/components/pixel/PixelBar.vue`**：
  - 改为 `6px–8px` 纤细暗槽数值条（去掉 2px 粗边框与亮色高光顶边），右侧或上方以等宽数字清晰显示 `当前 / 上限`。

### 2.3 重构全站主壳层 `web/src/views/GameShell.vue`（去三栏框化 → 全屏水墨留白）

对照定稿 [ui-v2b-main-hub.jpg](../docs/ui-design/ui-v2b-main-hub.jpg)，将旧版 `156px 左栏 + 中间主栏 + 284px 右聊天栏` 彻底重构为**全屏场景铺底 + 悬浮轻薄 HUD**：

1. **全屏动态场景底层（`position: fixed; inset: 0; z-index: 0;`）**：
   - 新增路由 → 场景底图映射（借助 `useSceneBackground` 自动走 CDN + 失败回退）：
     - `/idle` → `scenes/灵泉洞府.webp`
     - `/explore` → 当前历练地区 `region.background`（默认 `scenes/秘境试炼台.webp`）
     - `/secret` & `/solo-dungeon` → `scenes/秘境试炼台.webp`
     - `/bag` → `scenes/洞府静室.webp`
     - `/skills` → `scenes/藏经阁.webp`
     - `/sect` → `scenes/宗门大殿.webp`
     - `/market` → `scenes/坊市长街.webp`
     - `/ranking` → `scenes/天骄仙碑殿.webp`
   - 叠加柔和暗角渐变遮罩（顶部 `0.45`、底部 `0.62`、中部透明），保证全屏留白美感同时文字绝不发虚。
2. **顶部悬浮极简 HUD（`height: 58px`，左右两侧悬浮，中间留白显山色）**：
   - **左上**：44px 圆形细金框头像（新版 `actorAvatarPath`）+ 道号（衬线体）+ 暗朱砂/黯金境界印章 + 灵根小标；紧邻紧凑横排 `气血 / 灵力 / 修为` 三条纤细数值条。
   - **右上**：灵石（`icons/hud-spirit-stone.svg`）+ 精力（`icons/hud-stamina.svg`）+ 轻图标组：山门飞书（`icons/hud-mail.svg`，保留未读红点）、音效（`icons/hud-sound-on.svg` / `off`）、设置（`icons/hud-settings.svg`）、天机阁（GM 入口）、离山。
3. **底部居中单行 9 项单色黯金 Dock（彻底解决旧版左侧边栏 9 项在 800px 高度被裁切的问题）**：
   - 悬浮于底部中央（`bottom: 14px`），半透明暗墨胶囊/细金回纹长条，依次排列 `navs` 9 项并使用新版单色黯金 SVG：
     - `idle` → `icons/nav-idle.svg`（洞府）
     - `explore` → `icons/nav-explore.svg`（历练）
     - `bag` → `icons/nav-bag.svg`（储物）
     - `skills` → `icons/nav-skills.svg`（功法）
     - `ranking` → `icons/nav-ranking.svg`（天骄）
     - `secret` → `icons/nav-secret.svg`（秘境）
     - `market` → `icons/nav-market.svg`（坊市）
     - `sect` → `icons/nav-sect.svg`（宗门）
     - `solo-dungeon` → `icons/nav-solo-dungeon.svg`（副本）
   - 选中项底部亮 `2px` 黯金线 + 图标提亮至 `#f0dcac`；移动端（`< 768px`）横向平滑滚动或保留 5 项 +「山海」抽屉。
4. **左下角可折叠半透明「山海传音 / 修行手札」抽屉**：
   - 默认收起为左下角轻薄半透明提示条（显示最新 1 条传音或在线道友数 +「山海奇缘录」快捷入口），点击平滑展开为 `320×340` 暗墨玻璃浮层，不再常驻挤占 284px 主舞台宽度。

---

## Phase 3：全站 11 屏逐页施工明细

| # | 核心界面 | 视觉定稿参考 | 绑定底图 | 主要改造 Vue 文件 | 核心布局与交互改造要点 |
| --- | --- | --- | --- | --- | --- |
| 1 | **主界面 · 洞府修行** | `ui-v2b-main-hub.jpg` | `scenes/灵泉洞府.webp` | `JourneyView.vue` | 去除大块外框 `.scene-panel` 和黄纸 `.journal-panel`；中央偏右青石台直接叠加新版 `*_打坐.png` 透明水墨立绘与淡金灵气微粒；左下轻薄半透明「修行日志」折叠条；右下极简功能浮层卡（洞府修为累计、`收功`、`突破`、`炼丹`、`器房` 快捷入口）。 |
| 2 | **秘境试炼 / 单人副本** | `ui-v2c-dungeon-hall.jpg` | `scenes/秘境试炼台.webp` | `SecretRealmPanel.vue`, `SoloDungeonPanel.vue`, `SoloDungeonCard.vue` | 顶部轻薄页签切换；**左侧垂直轻薄墨条列表**选关（选中态左边缘 `2px` 黯金竖条 + 朱砂「已通」印章），中间大面积保留剑崖云海留白，**右侧/右下悬浮暗墨详情卡**展示怪物波次、消耗、掉率与「挑战 / 扫荡 / 令牌加次」按钮；修复 `.solo-stats` 桌面端 3 列均匀排布（消除 2 列孤格）及高对比度印章。 |
| 3 | **境界突破 / 四道青雷劫** | `ui-v2c-breakthrough.jpg` | `scenes/天劫雷台.webp` | `BreakthroughControl.vue`, `TribulationPanel.vue` | 弹窗铺设暗化 `天劫雷台.webp` 氛围底图；中央对称展示当前境界 → 目标境界与属性增幅对比；**水平细金成功率刻度尺**（清晰标示 `90%` 上限与各丹药加成）；下方并排丹药槽 + 避雷丹开关（单行紧凑排版，解决 `<select>` 箭头换行）；底部暗朱砂主按钮「叩关渡劫 / 运转突破」。 |
| 4 | **回合战斗 + 多丹药「丹匣」** | `ui-v2c-battle.jpg` | `scenes/问道剑巅.webp`（优先用战斗 `snapshot.background`） | `BattlePanel.vue`, `BattleUnitCard.vue`, `battle.css` | 顶部瘦长左右双方气血/灵力与出手顺序条；中部全开阔水墨山巅站位（新版 `512px` 水墨主角立绘 vs 敌方，移除厚重卡片底框，仅脚下微弱墨影 + 浮空状态标签）；底部暗墨动作条：`1-4` 神通 + `A` 普攻 + `R` 逃跑 + **`Q/W/E` 快捷丹位 + `icons/hud-pillbox.svg`「丹匣」展开按钮**（详见 §3.1）。 |
| 5 | **储物袋** | `ui-v2c-bag.jpg` | `scenes/洞府静室.webp` | `InventoryPanel.vue`, `EquipmentSetProgress.vue` | 左右双浮层：左侧纵向 4 槽法器（武器/护甲/饰品/法宝）+ 五维属性简表 + 套装共鸣条；右侧顶部筛选分类（全部/装备/丹药/材料/秘籍）+ `4×6` 细金方格物品阵 + 底部选中物品详情条（装备/服用/炼化/批量炼化）。 |
| 6 | **宗门大殿** | `ui-v2c-sect.jpg` | `scenes/宗门大殿.webp` | `SectPanel.vue` | 上方宗门名匾与暗朱砂职位印（宗主/长老/弟子）；左侧 5 项轻薄墨条子导航（宗门总览/每日事务/镇宗妖兽/同门名录/宗门藏阁）；右侧悬浮半透明内容卡展示贡献、灵脉供奉与镇宗妖兽进度条。 |
| 7 | **山海坊市** | `ui-v2c-market.jpg` | `scenes/坊市长街.webp` | `MarketPanel.vue` | 顶部极简搜索框、分类筛选、价格排序与「我要寄售」按钮；中部双列 `2×4` 半透明货架卡片（高亮品质细边、数量、一口价灵石、购买按钮）；底部紧凑分页条与 `5% 灵税` 细字说明。 |
| 8 | **功法神通** | `ui-v2c-skills.jpg` | `scenes/藏经阁.webp` | `SkillsPanel.vue` | 顶部横向 4 格「出战神通栏」（直观展示快捷键 `1-4` 与卸下/替换）；下方左栏已学/可领悟功法清单（含心法与神通切换），右栏悬浮详情卡展示熟练度条、消耗灵力、倍率效果与「参悟/装配」按钮。 |
| 9 | **洞府炼丹** | `ui-v2c-alchemy.jpg` | `scenes/炼丹室.webp` | `AlchemyFurnace.vue`, `AlchemyExamModal.vue` | 中央留白露出背景青铜丹炉与幽青丹火；左侧轻薄丹方清单（含品阶筛选与丹师品阶朱砂印）；右侧悬浮炼制卡展示所需药材存量、当前成功率、批量炼制数与「起炉炼丹」主按钮；顶部右侧保留丹师考核入口。 |
| 10 | **洞府器房** | `ui-v2c-forge.jpg` | `scenes/洞府器房.webp` | `ForgeChamberModal.vue` | 保持模态或升级为全屏暗墨浮层，背景铺设 `洞府器房.webp`；顶部「锻造法器 / 法器强化」双页签切换；左栏器谱或待强化装备列表，右栏展示耗材、词条区间/品质概率条与「开炉锻造 / 淬炼强化」主钮。 |
| 11 | **天骄仙碑（排行 / 切磋）** | `ui-v2c-ranking.jpg` | `scenes/天骄仙碑殿.webp` | `RankingPanel.vue`, `FallenHall.vue` | 中央微微透出云巅仙碑剪影；顶部「战力榜 / 境界榜 / 同阶切磋 / 英灵碑」极简页签；主体为轻薄半透明榜单行（前三名淡金序印 + 境界 + 宗门 + 切磋按钮）与底部置顶条显示「我的当前名次」。 |
| 12 | **登录 / 注册山门页** | `ui-v2c-login.jpg`, `ui-v2c-register.jpg` | `scenes/灵泉洞府.webp` | `AuthView.vue`, `HardcoreNotice.vue` | 彻底废弃写死本地路径的 `.welcome-scenery` 与旧版厚绿边框 `.auth-card`；改用 `useSceneBackground('scenes/灵泉洞府.webp')` 走 CDN 铺底，左留白水墨山门标题 + 朱砂「问道」竖印，右悬浮半透明暗墨玻璃登录/注册卡（登录钮暖金内晕暗墨框、注册钮暗朱砂实底 + 朱砂左竖条硬核提示，详见 §3.2）。 |
| 13 | **创角择身页** | `ui-v2c-create-role.jpg` | `scenes/灵泉洞府.webp` | `CreateRoleView.vue` | 同底图加暗角；居中半透明暗墨玻璃卡（1px 黯金回纹框）；中部 3 列竖版水墨立绘卡展示新版 `512px` 主角（选中态亮金细边 + 左上暗朱砂竖印「已择」）；底部单行并排「你的道号」细线输入框 + 暗朱砂主按钮「测灵根 · 踏入仙途」 + 「‹ 返回山门」。 |

### 3.2 登录 / 注册与创角界面专项施工规格（`AuthView.vue` / `CreateRoleView.vue`）

1. **修复底图未走 CDN 的历史问题**：
   - 旧 `pixel-theme.css` 将 `.welcome-scenery` 写死为 `background: url('/assets/scenes/灵泉洞府.webp')` 且带 `image-rendering: pixelated`。
   - 改为在 `AuthView.vue` 与 `CreateRoleView.vue` 中通过 `useSceneBackground('scenes/灵泉洞府.webp')` 绑定内联背景样式（自动命中 123 云盘 CDN 并在失败时回退本地），移除 `image-rendering: pixelated`，配合多层暗墨渐晕（左略透显山色、右略沉保表单对比度）。
2. **`AuthView.vue` 视觉与文案焕新（对齐 [ui-v2c-login.jpg](../docs/ui-design/ui-v2c-login.jpg) 与 [ui-v2c-register.jpg](../docs/ui-design/ui-v2c-register.jpg)）**：
   - **左侧山门题字区（无任何卡片框，纯浮于云海之上）**：上方极细小字 `山海无垠 · 问道有期`；主标题 `望尘大陆` 使用衬线宋体/楷体（`var(--font-display)`，温润象牙金 `#ebe6da`，去掉硬像素投影），右侧紧邻一枚暗朱砂竖框印章（`问道`）；下方副题 `一念入山海，千载问长生。`。
   - **右侧登录 / 注册浮层卡（`width: 396px`，`rgba(14, 19, 22, 0.80)` + `backdrop-filter: blur(10px)` + `1px solid var(--gold-line)` + 四角 `ornament-corner-fret.svg`）**：
     - 顶部眉标更新为 `v2.0 · 水墨山海`；
     - 表单输入框改为深墨底 `rgba(8, 12, 14, 0.72)` + `1px solid rgba(188, 166, 118, 0.32)`（聚焦态过渡至 `var(--gold-line-active)`），移除内凹像素阴影；
     - **登录态主钮**「推门入山 →」：深墨底 + 中心微弱暖琥珀金晕 + 细金切角边框（克制沉稳）；**注册态主钮**「登记仙籍 · 即刻启程 →」：暗朱砂实底 `var(--cinnabar)` + 极细黯金切角边框（强化开山仪式感）；
     - 底部以 `ornament-divider.svg` 分隔，脚注更新为 `墨玉古卷 · 水墨山海 · 文字修仙`；
     - `HardcoreNotice.vue`（注册时的硬核删号提示）改为深墨底 + `2px` 暗朱砂左竖条（标题 `仙途险恶 · 身陨道消` 使用暗朱砂红亮色），完全对齐 `ui-v2c-register.jpg`。
3. **`CreateRoleView.vue` 对齐 [ui-v2c-create-role.jpg](../docs/ui-design/ui-v2c-create-role.jpg)**：
   - 3 张角色卡（`青衫剑修` / `白衣剑修` / `墨袍道长`）使用新版 `512×512` 透明水墨立绘（`height: 240px; object-fit: contain; image-rendering: auto;`），选中态为 `1px solid var(--gold-bright)` + 微弱金晕 + 左上角暗朱砂竖印 `已择`；
   - 底部操作行在桌面端单行三列对齐：`你的道号` 输入框 | `测灵根 · 踏入仙途`（暗朱砂主钮，上方附小字 `灵根将在入门时感应天机，由山门测定`） | `‹ 返回山门`；移动端（`< 640px`）自动回落为纵向堆叠。

### 3.1 战斗可展开多丹药「丹匣」专项施工规格（`BattlePanel.vue`）

针对「战斗可用丹药超过 18 种，旧版 3 个下拉框难以切换」的问题，按 [ui-v2c-battle.jpg](../docs/ui-design/ui-v2c-battle.jpg) 实现：

1. **快捷栏保留与兼容**：继续保留 `Q / W / E` 三个常用快捷丹位，避免破坏既有快捷键肌肉记忆与 `npm run test:combat` 键盘断言。
2. **「丹匣」触发按钮**：位于 `Q/W/E` 右侧，显示 `icons/hud-pillbox.svg` +「丹匣」+ 当前可用丹药种数角标；支持快捷键 `B`（仅当未聚焦输入框时）或点击开关。
3. **悬浮抽屉结构（向上展开，不遮挡战场主体）**：
   - **背景**：`rgba(14, 19, 22, 0.92)` + `1px solid var(--gold-line-active)` + 轻回纹角花。
   - **顶部分类页签**：`全部` / `恢复（气血·灵力·双回）` / `增益（攻防·护盾·身法·破军）`。
   - **中部 `2×5` 可滚动方格阵**：列出 `snapshot.items.filter(i => i.usableInBattle !== false && itemStock(i) > 0)` 全部去重丹药，每格展示图标、丹名、持有数 `×N` 及本场限用提示；点击直接调用 `useItem(item)` 服用（若不可用则展示 `itemDisabledReason(item)` 提示）；右键或「设为快捷」可将任意丹药钉选至 `Q/W/E`。
   - **键盘与焦点**：按 `Esc` 优先关闭丹匣抽屉（不触发收起战斗面板）；点击外部区域自动收起。

---

## Phase 4：顺带收口 v1.0.0 本地审查遗留的 9 项缺陷

| 优先级 | 问题定位 | 精确修改方案 |
| --- | --- | --- |
| **P1-1** | `server/src/main/java/com/wangchen/dungeon/SoloDungeonService.java`（约 L284 `UPDATE players` 语句） | 在扣除精力与结算奖励更新 `players` 表时补齐 `version = version + 1`，与全服乐观锁机制保持一致，防止并发结算相互覆写。 |
| **P1-2** | `server/src/main/resources/game-data/realms.json` 第 4 阶（金丹期）天劫配置 | 第 4 阶天劫波次已调高为 `4` 波，将 `tribulationName` 由 `三道青雷劫` 校准为 `四道青雷劫`（并同步核对后端单测断言中是否硬编码旧文案）。 |
| **P1-3** | `web/src/components/BreakthroughControl.vue` / 后端突破失败提示 | 突破失败时检查后端返回 `result.message` 是否已包含损失修为说明，前端避免在日志和弹窗中重复拼接两遍失败文案。 |
| **P2-4** | `web/src/components/MailModal.vue` 领取附件回调 | 领取邮件附件（含单人副本首通奖励「孤星试炼令」）成功后立即调用 `usePlayerStore().refresh()`，确保 `SoloDungeonPanel.vue` 的「持有令牌」计数实时更新，无需手动刷新。 |
| **P2-5** | `web/src/components/GmPanel.vue` 境界下拉 `<select>` | 检查 `<select>` 宽度与选项文案格式，确保 24 阶全部境界（含高阶 `大乘` / `渡劫` / `真仙` / `金仙` / `太乙` / `大罗` / `混元` / `鸿蒙`）完整可读且不被截断。 |
| **P3-6** | `web/src/components/SoloDungeonCard.vue` `.solo-stats` 网格 | 在 Phase 3 改造中改为桌面端 3 列均匀排布（或弹性单行统计条），消除 2 列底部孤格。 |
| **P3-7** | `web/src/components/SoloDungeonCard.vue` 副本徽章对比度 | 统一改用暗墨底 + 黯金细边 / 暗朱砂印章，保证所有副本卡片在暗墨背景下对比度 ≥ 4.5:1。 |
| **P3-8** | `web/src/views/GameShell.vue` 左侧边栏 800px 视口折叠溢出 | 在 Phase 2.3 中由底部单行 9 项 Dock 彻底替代左侧边栏，根治 800px 高度裁切问题。 |
| **P3-9** | `web/src/components/BreakthroughControl.vue` 丹药 `<select>` 箭头换行 | 改用单行 `display: flex; align-items: center; white-space: nowrap;` 紧凑选择器，消除下拉箭头折行错位。 |

---

## Phase 5：本地全量验证与远程测试服务器发布

### 5.1 本地校验命令（全绿后方可推送部署）

```powershell
# 1. 后端单测（覆盖 P1-1 乐观锁与 P1-2 天劫名称校准）
cd server
mvn test

# 2. 前端资产契约、战斗单测、API 契约与生产构建
cd ..\web
npm.cmd run test:assets
npm.cmd run test:combat
npm.cmd run api:check
npm.cmd run build
```

### 5.2 本地浏览器全屏视觉与交互走查清单

1. **11 屏逐一巡检**（`1440×900` 桌面 + `390×844` 移动端）：
   - 控制台 0 报错、Network 0 失败请求；确认 38 份新 CDN URL 全部 HTTP `200` 加载。
   - 确认 11 张水墨底图无模糊锯齿、3 大主角透明底在暗墨背景下无白边黑框、18 枚 SVG 图标渲染清晰。
2. **关键交互回归**：
   - 主界面洞府挂机 → 收功 → 打开左下折叠传音与奇缘录。
   - 突破弹窗 → 切换丹药无折行 → 检查第 4 阶「四道青雷劫」4 波一致性与失败日志不重复。
   - 进入战斗 → 点击「丹匣」展开抽屉 → 切换 `全部 / 恢复 / 增益` → 服用非默认丹药并验证数量实时扣减与 `Esc` 优先关闭抽屉。
   - 单人副本首通 → 山门飞书领奖 → 返回单人副本页验证「持有令牌」即时 +1。

### 5.3 远程测试服务器部署与标准化汇报

严格按 [AGENTS.md](../AGENTS.md) §4.3 在远程测试服务器使用 `wangcheng-test`（`/data/config/wangcheng-test.env`、`1panel-network`）以新 `IMAGE_TAG` 构建并启动，等待 `server`（`/actuator/health`）与 `web`（`/healthz`）全部 `healthy`，完成后按规定脱敏汇报 **访问地址、部署目录与项目名、容器状态、测试结果** 4 项。
