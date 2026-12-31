# 《望尘大陆》CDN 优先加载 + 本地自动回退接入文档（供 GPT 执行）

> 目标：**完整保留 `web/public/assets/` 全部 287 个本地素材**，接入已上传至 123 网盘 CDN 的 **268 个图片地址**；运行时**优先加载 CDN**，当 CDN 不可用（403/404/超时/断网/防盗链/DNS 失败）时**自动无缝回退加载本地 `/assets/...`**，且不破坏现有业务 `code`、`game-data` 校验与测试。

---

## 一、资源覆盖范围与硬性约束

| 目录 | 总数 | 已配 CDN | 仅本地 | 说明 |
| --- | ---: | ---: | ---: | --- |
| `icons/` | 163 | **163** | 0 | 全部就绪（100%） |
| `actors/` | 25 | **25** | 0 | 全部就绪（100%） |
| `vfx/` | 64 | **64** | 0 | 全部就绪（100%） |
| `npcs/` | 6 | **6** | 0 | 全部就绪（100%） |
| `scenes/` | 18 | **10** | **8** | 以下 8 张暂未提供 CDN，必须走本地 |
| `video/` | 11 | 0 | **11** | 按用户要求全部保留本地，不走 CDN |
| **合计** | **287** | **268** | **19** | 本地 287 个文件全部保留不动 |

**暂留本地的 8 张 `scenes/`**：
- `scenes/九霄仙墟.webp`
- `scenes/坊市长街.webp`
- `scenes/洞府器房.webp`
- `scenes/混沌仙墟.webp`
- `scenes/灵泉洞府.webp`
- `scenes/炼丹室.webp`
- `scenes/赤炎古道.webp`
- `scenes/赤炎龙墟.webp`

**保留本地的 11 个 `video/`**：
- `video/宗门大殿循环.mp4`
- `video/宗门大殿循环.webm`
- `video/坊市长街循环.mp4`
- `video/坊市长街循环.webm`
- `video/天劫落雷特效.mp4`
- `video/天劫落雷特效.webm`
- `video/灵泉洞府循环.mp4`
- `video/灵泉洞府循环.webm`
- `video/破境飞升特效.mp4`
- `video/破境飞升特效.webm`
- `video/首领登场过场.mp4`

### 硬性约束
1. **禁止删除或重命名 `web/public/assets/` 下的任何文件**（这 287 个文件就是回退源）。
2. **禁止修改 `server/src/main/resources/game-data/*.json` 中的资源文件名或业务 `code`**；CDN 映射**仅在前端管理**（不污染后端数据和数据库）。
3. **123 网盘 URL 为随机哈希路径**，必须按**完整 `folder/filename` → 完整 `https://...` URL** 精确查表；返回 CDN URL 时**原样返回，禁止对完整 URL 再做 `encodeURIComponent`**（尤其不能破坏末尾 `==.png` / `==.webp`）。
4. **Referer / CSP 现状已核实**：
   - `deploy/nginx/default.conf` 当前 `Content-Security-Policy` 仅限制 `frame-ancestors https://auth.sulmate.cn`，**未限制 `img-src`**；
   - 但 `web/index.html`、`web/vite.config.ts`、`deploy/nginx/default.conf` 均设置了 `Referrer-Policy: no-referrer`。**实测时必须重点确认 123 网盘 CDN 是否允许空 Referer 加载**；若出现 403/防盗链拦截，立即在汇报中注明（回退逻辑仍应保证页面不破图）。
5. **遵守 `AGENTS.md`**：禁止改动已执行的 Flyway 迁移；本地验证通过后须按规则完成测试服务器 Docker Compose 部署与回归实测（严格脱敏）。

---

## 二、推荐架构设计（简洁、集中、零侵入业务组件）

### 2.1 新增 `web/src/utils/cdnAssets.ts`（唯一 CDN 映射模块）
- 导出 `CDN_ASSETS: Record<string, string>`，key 使用**带目录前缀的相对路径**（如 `'icons/宗门令牌.png'`、`'scenes/青石荒野.webp'`），共 **268 条**（严格取自本文档第五节）。
- 导出反向表 `CDN_TO_LOCAL_KEY: Map<string, string>`（或对象），将每条精确 CDN URL 映射回相对 key（再由 `localAssetUrl(key)` 生成 `/assets/<encoded-folder>/<encoded-filename>`）。

### 2.2 改造 `web/src/utils/assets.ts`
- **保留全部现有导出函数签名**（`assetUrl`、`actorPortraitPath`、`actorAvatarPath`、`actorMeditatePath`、`sectBossPortraitPath`、`vfxAsset`、`videoAsset`），新增：
  - `localAssetUrl(path: string): string`：始终返回同源编码路径 `/assets/<folder>/<encodeURIComponent(file)>`（同时拦截 `..` 路径穿越；若输入已是 `%XX` 编码，避免双重编码）。
  - `cdnAssetUrl(path: string): string | undefined`：解析归一化后的 `folder/filename`（保留旧英文别名兼容），查 `CDN_ASSETS`。
  - `failedCdnUrls`（`Set<string>`）+ 可选熔断机制：记录本次会话已确认失败的 CDN URL；当同一域名连续失败达到阈值（例如连续 5 次且期间无成功）或单张已失败时，后续请求直接返回 `localAssetUrl(path)`，避免弱网/断网时每张图都重复等待超时。
  - `resolveAssetFallback(failedUrl: string): string | undefined`：供全局错误监听与 CSS 探测复用；命中反向表时记录失败并返回对应本地 URL。
- **`assetUrl(path)` 优先级**：
  1. 若配置了 `VITE_ASSET_BASE_URL`（非空）：沿用原有统一前缀覆盖逻辑（兼容未来迁其他对象存储）。
  2. 否则，若 `path` 命中 `CDN_ASSETS` 且该 URL 未在 `failedCdnUrls` 中（且未触发熔断）：返回精确 `https://1636471.cdn.123clouddisk.com/...` URL。
  3. 否则：返回 `localAssetUrl(path)`（自动覆盖那 8 张未上传场景图与全部 11 个本地视频）。
- 可顺手清理 `ASSET_FILES` 中约 287 条 `"中文名.png": "中文名.png"` 的无意义恒等项（保留旧英文名 → 中文名别名即可，因为代码已用 `ASSET_FILES[part] ?? part` 透传）。

### 2.3 全局 `<img>` 自动回退（在 `web/src/main.ts` 注册）
**只改 `assetUrl()` 不会自动回退**！必须在 `main.ts` 初始化一个**捕获阶段**的全局 `error` 监听器（`<img>` 的 `error` 事件不冒泡，必须传 `true` / `{ capture: true }`）：

```ts
// 伪代码要点（请按项目 TS 规范完善）
window.addEventListener('error', event => {
  const target = event.target
  if (!(target instanceof HTMLImageElement)) return
  const current = target.currentSrc || target.getAttribute('src') || ''
  const fallback = resolveAssetFallback(current)
  if (!fallback || target.dataset.cdnFallbackFrom === current) return
  target.dataset.cdnFallbackFrom = current
  // 关键：阻止组件自身 @error 提前误判（尤其是 JourneyView 的 _meditate -> 站姿降级）
  event.stopImmediatePropagation()
  target.src = fallback
}, true)
```

**关键边界检查（必处理）**：
1. **防死循环**：使用 `target.dataset.cdnFallbackFrom === current`（而不是布尔 `'1'`），既保证同一张失败的 CDN 图不会无限重试，又保证同一个 `<img>` 后续 Vue 响应式切换为**另一张不同** CDN 图时仍会优先尝试新 CDN 图。
2. **与 `JourneyView.vue` 的 `actorError` 协作**：`JourneyView.vue` 的打坐立绘有 `@error="actorError"`（失败时回退站姿）。当 CDN 的 `青衫剑修_打坐.png` 失败时，捕获阶段监听必须调用 `event.stopImmediatePropagation()` 并换成**本地** `/assets/actors/青衫剑修_打坐.png`，只有**本地打坐图也失败**时才放行给 `actorError`。
3. **`new Image()` 预加载**：`battleChoreography.ts`、`ForgeChamberModal.vue`、`InventoryPanel.vue`、`SecretRealmPanel.vue` 中的预加载不挂载在 DOM 上，可提供轻量 `preloadAsset(path)`：CDN `onerror` 时标记失败并改用本地 URL 预加载。

### 2.4 CSS `background-image` 与 `<video poster>` 回退（最容易漏！）
CSS `url(...)` 和 `<video poster="...">` **不会触发 `<img>` 的 `error` 事件**，必须单独处理：

1. **新增响应式解析器 `useSceneBackground(path: MaybeRefOrGetter<string>)`**（或共享 `probeCache: Map<string, Promise<boolean>>`）：
   - 先返回 CDN URL（若无 CDN 或已标记失败则直接返回本地 URL）；
   - 通过 `new Image()` 探测该 CDN URL（已成功过直接命中缓存，不重复下载）；
   - **仅在探测 `onerror` 时**切换为 `localAssetUrl(path)` 并写入 `failedCdnUrls`；
   - 这样正常情况下只加载 CDN 一份流量，CDN 挂掉时自动切到本地。
2. **需要接入的 6 处“已上传 CDN 的场景背景”**：
   - 静态 CSS 改为 `:style` 绑定（并移除原硬编码 CSS `url('/assets/scenes/...')`）：
     - `web/src/components/RankingPanel.vue`（L124，`scenes/天骄仙碑殿.webp`）
     - `web/src/components/TowerPanel.vue`（L82，`scenes/锁妖塔.webp`）
     - `web/src/views/AdminView.vue`（L170，`scenes/宗门大殿.webp`）
   - 已有动态 `:style` 绑定接入回退：
     - `web/src/components/battle/BattlePanel.vue`（L359，`snapshot.background`）
     - `web/src/components/RaidBattlePanel.vue`（L221，`raid.background`）
     - `web/src/components/SecretRealmPanel.vue`（L159，`region.background`）
3. **`PixelSceneMedia.vue` 的 `poster` 属性**：
   - `MarketPanel.vue`（`scenes/坊市长街.webp`，目前仅本地）、`SectPanel.vue`（`scenes/宗门大殿.webp`，**已配 CDN**）、`JourneyView.vue`（`scenes/灵泉洞府动态首帧.webp`，**已配 CDN**；`scenes/灵泉洞府.webp` 目前仅本地）。
   - 在 `PixelSceneMedia.vue` 内部把 `props.poster` 经过同样的探测/回退逻辑输出 `resolvedPoster`，确保 `<video>` 未播放或禁用动态视频时封面图也能从 CDN 失败回退到本地。
4. **其余 3 处仅本地场景 CSS**（暂未有 CDN URL，可保留本地，也可一并接入 `useSceneBackground` 以便将来补齐 8 张 CDN URL 时零改动生效）：
   - `web/src/components/AlchemyFurnace.vue`（L150，`scenes/炼丹室.webp`）
   - `web/src/components/ForgeChamberModal.vue`（L142，`scenes/洞府器房.webp`）
   - `web/src/styles/pixel-theme.css`（L6，`scenes/灵泉洞府.webp`）

### 2.5 Favicon（`web/index.html` L9，`icons/宗门令牌.png`）
- 保留 `<link rel="icon" type="image/png" href="/assets/icons/宗门令牌.png" />`（本域 29 KB 秒开，永不缺图标）；或可选在 `main.ts` 探测 CDN `icons/宗门令牌.png` 成功后才切换 `link.href`。

### 2.6 测试与校验脚本兼容注意
- `web/scripts/assets.test.mjs` 当前断言 `assetUrl(...) === '/assets/...'`（旧断言未考虑默认走 CDN），请同步更新：
  - 断言 `localAssetUrl(...)` 返回编码后的 `/assets/...`；
  - 断言 **268 个**已配置项 `assetUrl(...)` 返回精确 `https://1636471.cdn.123clouddisk.com/...`；
  - 断言 **8 张未上传 `scenes/` + 11 个 `video/`** 的 `assetUrl(...)` 仍返回本地 `/assets/...`；
  - 断言 `CDN_TO_LOCAL_KEY` 恰好 268 条且对应文件在 `web/public/assets/` 真实存在；
  - 断言 `resolveAssetFallback(cdnUrl)` 正确返回本地 URL、标记失败后 `assetUrl(...)` 直接返回本地 URL、且对非 CDN URL 返回 `undefined`；
  - 断言全局 `error` 回退逻辑不会死循环、会在首次 CDN 失败时 `stopImmediatePropagation()`；
  - 断言 `VITE_ASSET_BASE_URL` 覆盖行为仍正常。
- `battle-panel.test.mjs`、`battle-vfx.test.mjs`、`battle-choreography.test.mjs`：确保 mock/兼容新增导出，并继续验证本地 `web/public/assets/vfx/*.png` 存在且为 `256×256` PNG。

---

## 三、推荐执行步骤

1. 新增 `web/src/utils/cdnAssets.ts`，录入本文档第五节全部 **268 条**映射并生成反向表。
2. 改造 `web/src/utils/assets.ts`：实现 `localAssetUrl`、`cdnAssetUrl`、`resolveAssetFallback`、失败缓存/轻量熔断、`preloadAsset` 与 CDN 优先的 `assetUrl`；顺手清理无意义的恒等映射。
3. 新增 `installAssetFallback()`（在 `web/src/main.ts` 调用）处理全局 `<img>` 捕获阶段回退（含 `JourneyView.actorError` 协作）。
4. 新增 `useSceneBackground()` / 图片探测缓存，改造 `RankingPanel.vue`、`TowerPanel.vue`、`AdminView.vue`、`BattlePanel.vue`、`RaidBattlePanel.vue`、`SecretRealmPanel.vue`、`PixelSceneMedia.vue`（可选一并处理 3 处仅本地场景）。
5. 核对 `web/src/components/battle/battleSnapshot.ts`：确保 L113 的 `source.includes(':')` 只检查相对路径入参，不拦截 `assetUrl()` 返回的 `https://...` CDN URL。
6. 更新 `web/scripts/assets.test.mjs` 并确保战斗测试脚本兼容新导出。
7. **本地静态与单元校验**：
   - `npm --prefix web run test:assets`
   - `npm --prefix web run test:combat`
   - `npm --prefix web run api:check`
   - `npm --prefix web run build`
   - `mvn test`（在 `server/`，确认后端未被误改）
   - 本地预览后运行 `node scripts/verify-static-assets.mjs`（核验 287 个本地文件仍在且完整）
8. **浏览器双场景实测（必测两遍！）**：
   - **场景 A（CDN 正常）**：确认 `icons/actors/vfx/npcs` 及 10 张 `scenes` 请求 `1636471.cdn.123clouddisk.com` 返回 `200`（尤其核验 `Referrer-Policy: no-referrer` 下是否被 403 拦截！）；确认 8 张未上传 `scenes` 与 11 个 `video` 请求本地 `/assets/`。
   - **场景 B（CDN 故障回退）**：在浏览器中拦截/阻断 `*123clouddisk.com*`（模拟断网/403/404），刷新并遍历登录、创角、洞府（含打坐与 `洞府器房`/`炼丹炉`/`突破境界`/`山门飞书`）、探索与战斗 VFX、锁妖塔、储物袋、功法、天骄榜、秘境组队、坊市、宗门——确认**所有图片自动回退本地 `/assets/...`，零破图、零死循环、控制台无未处理异常**。
9. **测试服务器部署与汇报（按 `AGENTS.md`）**：Docker Compose 部署健康后汇报访问地址、目录与项目名、容器状态及双场景实测结果。

---

## 四、验收标准

- [ ] `web/public/assets/` 287 个本地文件完整保留（SHA-256 未变）
- [ ] `CDN_ASSETS` 与反向表均为 **268 条**，1:1 无重复、无漏配、无拼写错误
- [ ] 8 张未上传 `scenes/` 与 11 个 `video/` 默认直连本地 `/assets/`，不发起无效 CDN 请求
- [ ] `1636471.cdn.123clouddisk.com` 在 `no-referrer` 策略下的实际返回状态已核实记录
- [ ] CDN 正常时图片优先走 CDN；阻断 CDN 后 `<img>`、CSS 背景图、`<video poster>`、`JourneyView` 打坐立绘全部无缝回退本地且无无限循环
- [ ] `test:assets`、`test:combat`、`api:check`、`build`、`mvn test`、`verify-static-assets.mjs` 全部通过
- [ ] 测试服容器部署健康并完成实测验收

---

## 五、已核验 CDN 映射全表（共 268 条，已校验零缺失、零重复）

### 5.1 `icons/`（163 / 163）

| 相对路径（`assets/` 下） | CDN URL |
| --- | --- |
| `icons/组队战旗.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn7lglx1y3lxDIQwAqF0DGxPDIUvAF==.png` |
| `icons/宗门令牌.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjco5kwz1gv8DIQwAqF0DGxPDIUvAF==.png` |
| `icons/宗门灵脉.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7h9nf1vn2k9DIQwAqF0DGxPDIUvAF==.png` |
| `icons/宗门藏宝阁.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eoyevhfls9yDIQwAqF0DGxPDIUvAF==.png` |
| `icons/紫元聚灵丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcnn0wz0ca7DIQwAqF0DGxPDIUvAF==.png` |
| `icons/紫霄雷冠.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7h9511vmjj5DIQwAqF0DGxPDIUvAF==.png` |
| `icons/紫霄雷宫玉钥.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eoxu2hfk02jDIQwAqF0DGxPDIUvAF==.png` |
| `icons/紫微星辰诀.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6honsx1q874pDIQwAqF0DGxPDIUvAF==.png` |
| `icons/紫微断星刃.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcmlnwyyrptDIQwAqF0DGxPDIUvAF==.png` |
| `icons/紫电龙吟枪.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrrvw2x4b98sDIQwAqF0DGxPDIUvAF==.png` |
| `icons/紫电金丝甲.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn7igux1v0gaDIQwAqF0DGxPDIUvAF==.png` |
| `icons/周天星斗阵.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrrvdlx4a3igDIQwAqF0DGxPDIUvAF==.png` |
| `icons/镇宗号角.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8ga4ge1t47r0DIQwAqF0DGxPDIUvAF==.png` |
| `icons/造化玉碟残片.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3v1nhck9hpDIQwAqF0DGxPDIUvAF==.png` |
| `icons/造化回生丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82bkj7hhwhluDIQwAqF0DGxPDIUvAF==.png` |
| `icons/元婴洗脉丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3suchcjfnbDIQwAqF0DGxPDIUvAF==.png` |
| `icons/玉髓双生丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hom9c1q5ujdDIQwAqF0DGxPDIUvAF==.png` |
| `icons/引雷避劫符.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eovgjhfgt8jDIQwAqF0DGxPDIUvAF==.png` |
| `icons/妖兽内丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn7gx8x1seuiDIQwAqF0DGxPDIUvAF==.png` |
| `icons/演武双剑.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrrtslx47329DIQwAqF0DGxPDIUvAF==.png` |
| `icons/玄武镇海阵图.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hol811q3xg4DIQwAqF0DGxPDIUvAF==.png` |
| `icons/玄武镇海阵.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcjy0wyt8kuDIQwAqF0DGxPDIUvAF==.png` |
| `icons/玄武天罡铠.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7h4rv1vfu81DIQwAqF0DGxPDIUvAF==.png` |
| `icons/玄武龟息功_秘籍.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8ga22m1t04dtDIQwAqF0DGxPDIUvAF==.png` |
| `icons/玄武龟息功.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3q6fhcgeliDIQwAqF0DGxPDIUvAF==.png` |
| `icons/玄铁八卦盘.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrrscox45uxxDIQwAqF0DGxPDIUvAF==.png` |
| `icons/玄水灵潮术残卷.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hokpf1q2yzcDIQwAqF0DGxPDIUvAF==.png` |
| `icons/玄水灵潮术.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82bi4ohhsr5uDIQwAqF0DGxPDIUvAF==.png` |
| `icons/玄霜星纹甲.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn7fwnx1q216DIQwAqF0DGxPDIUvAF==.png` |
| `icons/玄冥护盾丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcjfmwysteqDIQwAqF0DGxPDIUvAF==.png` |
| `icons/玄龟护元丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7h49g1ve8k5DIQwAqF0DGxPDIUvAF==.png` |
| `icons/玄冰镇狱印.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eotmqhfdp91DIQwAqF0DGxPDIUvAF==.png` |
| `icons/星渊玉心戒.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3nsmhcfjkmDIQwAqF0DGxPDIUvAF==.png` |
| `icons/星河聚灵坠.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8ga1k01szk1zDIQwAqF0DGxPDIUvAF==.png` |
| `icons/星遁流光丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hok6c1q1y47DIQwAqF0DGxPDIUvAF==.png` |
| `icons/仙源凝露丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrrrrkx44vw6DIQwAqF0DGxPDIUvAF==.png` |
| `icons/洗练灵石.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82bhjwhhrrr3DIQwAqF0DGxPDIUvAF==.png` |
| `icons/悟道灵香.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn7fe9x1p3l4DIQwAqF0DGxPDIUvAF==.png` |
| `icons/无量登仙丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcitqwyr8e1DIQwAqF0DGxPDIUvAF==.png` |
| `icons/天劫雷云.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eot1vhfcq13DIQwAqF0DGxPDIUvAF==.png` |
| `icons/天骄玉碑.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7h3qg1vdjsrDIQwAqF0DGxPDIUvAF==.png` |
| `icons/天罡破军丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3n7chce01zDIQwAqF0DGxPDIUvAF==.png` |
| `icons/替劫灵偶.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrrptsx43tqwDIQwAqF0DGxPDIUvAF==.png` |
| `icons/太乙避劫仙丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eosg4hfbwxyDIQwAqF0DGxPDIUvAF==.png` |
| `icons/太虚诛仙剑图.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hojnw1q07tgDIQwAqF0DGxPDIUvAF==.png` |
| `icons/太虚诛仙剑.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82bgxvhhq0yvDIQwAqF0DGxPDIUvAF==.png` |
| `icons/太虚星砂.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8ga0j61sxhjeDIQwAqF0DGxPDIUvAF==.png` |
| `icons/太虚聚灵丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcibbwyq50iDIQwAqF0DGxPDIUvAF==.png` |
| `icons/太虚剑匣.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7h3821vchjzDIQwAqF0DGxPDIUvAF==.png` |
| `icons/太虚混沌经.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn7ed1x1nca9DIQwAqF0DGxPDIUvAF==.png` |
| `icons/太初斩道剑.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3mmdhcdpznDIQwAqF0DGxPDIUvAF==.png` |
| `icons/太初星环.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrrno4x42sv4DIQwAqF0DGxPDIUvAF==.png` |
| `icons/太初仙元露.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eoruehfa4y7DIQwAqF0DGxPDIUvAF==.png` |
| `icons/太初悟道香.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8ga00k1swprxDIQwAqF0DGxPDIUvAF==.png` |
| `icons/太初道源冠.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82bgczhhpkomDIQwAqF0DGxPDIUvAF==.png` |
| `icons/拓脉聚元丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hoil11pyqpvDIQwAqF0DGxPDIUvAF==.png` |
| `icons/锁妖塔印.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hog7t1pxampDIQwAqF0DGxPDIUvAF==.png` |
| `icons/缩地神行丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7h1oo1v96hmDIQwAqF0DGxPDIUvAF==.png` |
| `icons/首领骷髅.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eoq2vhf7iczDIQwAqF0DGxPDIUvAF==.png` |
| `icons/生生造化丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcg9bwymgg7DIQwAqF0DGxPDIUvAF==.png` |
| `icons/山门飞书.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcf8cwyk642DIQwAqF0DGxPDIUvAF==.png` |
| `icons/散功避劫符印.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3je7hc7hqpDIQwAqF0DGxPDIUvAF==.png` |
| `icons/燃血天罡丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82bcphhhjk7uDIQwAqF0DGxPDIUvAF==.png` |
| `icons/清风玉佩.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6ho2vh1ps01jDIQwAqF0DGxPDIUvAF==.png` |
| `icons/青竹云纹袍.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjce5qwyi6yiDIQwAqF0DGxPDIUvAF==.png` |
| `icons/青竹灵露.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8g9rsf1sphwdDIQwAqF0DGxPDIUvAF==.png` |
| `icons/青云吐纳功.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7gz3n1v4b3rDIQwAqF0DGxPDIUvAF==.png` |
| `icons/青云灵佩.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3id7hc5yc4DIQwAqF0DGxPDIUvAF==.png` |
| `icons/青玉石髓.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrrdf1x3uew9DIQwAqF0DGxPDIUvAF==.png` |
| `icons/青木枯荣印残卷.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn7a78x1f11aDIQwAqF0DGxPDIUvAF==.png` |
| `icons/青木枯荣印.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eon6whf2x6qDIQwAqF0DGxPDIUvAF==.png` |
| `icons/青露调息丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6ho1k91przf4DIQwAqF0DGxPDIUvAF==.png` |
| `icons/青莲净世心经_秘籍.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82bbgehhhd9iDIQwAqF0DGxPDIUvAF==.png` |
| `icons/青莲净世心经.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8g9r9q1soobcDIQwAqF0DGxPDIUvAF==.png` |
| `icons/青莲甘霖术残卷.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcdnbwyh2vhDIQwAqF0DGxPDIUvAF==.png` |
| `icons/青莲甘霖术.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7gyl81v37yoDIQwAqF0DGxPDIUvAF==.png` |
| `icons/青莲拂尘.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn79otx1e9zpDIQwAqF0DGxPDIUvAF==.png` |
| `icons/青锋玉剑.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3hushc4dewDIQwAqF0DGxPDIUvAF==.png` |
| `icons/青锋剑气.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrrcwix3teqqDIQwAqF0DGxPDIUvAF==.png` |
| `icons/破境丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eomm2hf1snnDIQwAqF0DGxPDIUvAF==.png` |
| `icons/凝元散.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6ho11t1pqasvDIQwAqF0DGxPDIUvAF==.png` |
| `icons/凝婴灵丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82bavohhg48zDIQwAqF0DGxPDIUvAF==.png` |
| `icons/涅槃玄凰镜.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8g9qrd1sn24qDIQwAqF0DGxPDIUvAF==.png` |
| `icons/秘境古钥.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcd4zwygjuyDIQwAqF0DGxPDIUvAF==.png` |
| `icons/灵石.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7gy2q1v2493DIQwAqF0DGxPDIUvAF==.png` |
| `icons/炼丹炉.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn7968x1dgn0DIQwAqF0DGxPDIUvAF==.png` |
| `icons/雷击桃木.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3hc4hc3gdfDIQwAqF0DGxPDIUvAF==.png` |
| `icons/九转回天丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6ho0j21pph2cDIQwAqF0DGxPDIUvAF==.png` |
| `icons/九转还魂露.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrrcd3x3s3foDIQwAqF0DGxPDIUvAF==.png` |
| `icons/九转渡劫金丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eom19hf0pudDIQwAqF0DGxPDIUvAF==.png` |
| `icons/九幽镇岳印.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjccm4wyfp41DIQwAqF0DGxPDIUvAF==.png` |
| `icons/九霄御雷剑.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82baayhhfvm3DIQwAqF0DGxPDIUvAF==.png` |
| `icons/九霄引雷诀.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8g9q831smhpcDIQwAqF0DGxPDIUvAF==.png` |
| `icons/九霄引雷残卷.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3gtwhc29jjDIQwAqF0DGxPDIUvAF==.png` |
| `icons/九霄玄仙甲.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7gxix1v18boDIQwAqF0DGxPDIUvAF==.png` |
| `icons/九霄仙玉.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn78nrx1c196DIQwAqF0DGxPDIUvAF==.png` |
| `icons/九霄太初真经_秘籍.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6ho00n1poxnfDIQwAqF0DGxPDIUvAF==.png` |
| `icons/九霄太初真经.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eolgehez1xiDIQwAqF0DGxPDIUvAF==.png` |
| `icons/九霄避劫金丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3gbkhc1wa0DIQwAqF0DGxPDIUvAF==.png` |
| `icons/九天清源丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrrbc5x3qgsxDIQwAqF0DGxPDIUvAF==.png` |
| `icons/惊雷铁壁甲.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eokvaheyr7gDIQwAqF0DGxPDIUvAF==.png` |
| `icons/剑尊残锋剑.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hnzi71pn6qgDIQwAqF0DGxPDIUvAF==.png` |
| `icons/疾风洗髓丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82b91thhd6vhDIQwAqF0DGxPDIUvAF==.png` |
| `icons/疾风断空刃残卷.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8g9owr1skrphDIQwAqF0DGxPDIUvAF==.png` |
| `icons/疾风断空刃.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcblgwydze0DIQwAqF0DGxPDIUvAF==.png` |
| `icons/混沌镇界钟.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7gwgw1uz2qhDIQwAqF0DGxPDIUvAF==.png` |
| `icons/混沌造化丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn77mqx1ahnkDIQwAqF0DGxPDIUvAF==.png` |
| `icons/混沌仙门金钥.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3ft7hc0imxDIQwAqF0DGxPDIUvAF==.png` |
| `icons/混沌仙晶.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hnyzq1pmod1DIQwAqF0DGxPDIUvAF==.png` |
| `icons/混沌青莲灯.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrratkx3pid3DIQwAqF0DGxPDIUvAF==.png` |
| `icons/回收熔炉.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82b8gzhhc83hDIQwAqF0DGxPDIUvAF==.png` |
| `icons/回灵丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eokalhexwfmDIQwAqF0DGxPDIUvAF==.png` |
| `icons/回春灵符.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcb2uwycdj0DIQwAqF0DGxPDIUvAF==.png` |
| `icons/回春丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7gvwx1uy0t6DIQwAqF0DGxPDIUvAF==.png` |
| `icons/徽章_中级炼丹师.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8g9obm1sj079DIQwAqF0DGxPDIUvAF==.png` |
| `icons/徽章_高级炼丹师.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3fawhbzpmqDIQwAqF0DGxPDIUvAF==.png` |
| `icons/徽章_丹圣.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hnygz1plutqDIQwAqF0DGxPDIUvAF==.png` |
| `icons/徽章_丹道宗师.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrrab1x3osg0DIQwAqF0DGxPDIUvAF==.png` |
| `icons/徽章_初级炼丹师.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn774ex19a26DIQwAqF0DGxPDIUvAF==.png` |
| `icons/化神天丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eojpvhewiiaDIQwAqF0DGxPDIUvAF==.png` |
| `icons/化神凝元丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcajuwybhvwDIQwAqF0DGxPDIUvAF==.png` |
| `icons/护心避雷丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82b7w4hhbzyjDIQwAqF0DGxPDIUvAF==.png` |
| `icons/厚土镇岳诀残卷.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7gvco1uxht8DIQwAqF0DGxPDIUvAF==.png` |
| `icons/厚土镇岳诀.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eoj37hevab5DIQwAqF0DGxPDIUvAF==.png` |
| `icons/厚土金刚丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hnxyk1pk28lDIQwAqF0DGxPDIUvAF==.png` |
| `icons/鸿蒙混元丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrr9slx3neheDIQwAqF0DGxPDIUvAF==.png` |
| `icons/寒玉玄甲丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3e72hbx2l3DIQwAqF0DGxPDIUvAF==.png` |
| `icons/寒潭冰莲.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7guub1uwh0eDIQwAqF0DGxPDIUvAF==.png` |
| `icons/古龙镇魂印.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3dnrhbwjc6DIQwAqF0DGxPDIUvAF==.png` |
| `icons/古蛟真髓.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hnwxb1pit1jDIQwAqF0DGxPDIUvAF==.png` |
| `icons/功法书卷.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrr8rxx3lrqhDIQwAqF0DGxPDIUvAF==.png` |
| `icons/庚金剑阵残卷.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82b65mhh8i20DIQwAqF0DGxPDIUvAF==.png` |
| `icons/庚金剑阵.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrr88mx3kssfDIQwAqF0DGxPDIUvAF==.png` |
| `icons/庚金淬锋丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eohcnhesm9aDIQwAqF0DGxPDIUvAF==.png` |
| `icons/风云御虚诀_秘籍.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7gt5b1ut23pDIQwAqF0DGxPDIUvAF==.png` |
| `icons/风云御虚诀.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8g9kkx1sdcvtDIQwAqF0DGxPDIUvAF==.png` |
| `icons/焚岳重戟.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrr77qx3ig43DIQwAqF0DGxPDIUvAF==.png` |
| `icons/焚天青莲斩.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrr6o8x3hu6uDIQwAqF0DGxPDIUvAF==.png` |
| `icons/焚天龙鳞袍.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hnuv81pe7vyDIQwAqF0DGxPDIUvAF==.png` |
| `icons/焚天凰羽衣.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82b3tnhh4nghDIQwAqF0DGxPDIUvAF==.png` |
| `icons/坊市秤砣.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjc6cxwy3nmzDIQwAqF0DGxPDIUvAF==.png` |
| `icons/锻骨血参丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eof1dheopgcDIQwAqF0DGxPDIUvAF==.png` |
| `icons/渡劫证道经_秘籍.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3akfhbqq1pDIQwAqF0DGxPDIUvAF==.png` |
| `icons/渡劫证道经.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrr5ndx3fa87DIQwAqF0DGxPDIUvAF==.png` |
| `icons/渡劫破道剑.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8g9i001sawrdDIQwAqF0DGxPDIUvAF==.png` |
| `icons/渡劫护心佩.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn72ihx109v7DIQwAqF0DGxPDIUvAF==.png` |
| `icons/洞府锻砧.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hntu61pcrp5DIQwAqF0DGxPDIUvAF==.png` |
| `icons/地火玉珏.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82b2o0hh25kzDIQwAqF0DGxPDIUvAF==.png` |
| `icons/地火赤晶.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjc5uawy27gmDIQwAqF0DGxPDIUvAF==.png` |
| `icons/丹匣.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7gqfu1uohi8DIQwAqF0DGxPDIUvAF==.png` |
| `icons/大还丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eoegnhen4qaDIQwAqF0DGxPDIUvAF==.png` |
| `icons/储物袋.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3a21hbpfmxDIQwAqF0DGxPDIUvAF==.png` |
| `icons/赤阳炼气诀_秘籍.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrr550x3eig4DIQwAqF0DGxPDIUvAF==.png` |
| `icons/赤阳炼气诀.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8g9ez21s9pe5DIQwAqF0DGxPDIUvAF==.png` |
| `icons/赤焰焚锋丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hntbj1pbrdqDIQwAqF0DGxPDIUvAF==.png` |
| `icons/赤炎龙墟赤钥.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82b224hh1ep2DIQwAqF0DGxPDIUvAF==.png` |
| `icons/赤炎火珠.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn71zdx0zqu2DIQwAqF0DGxPDIUvAF==.png` |
| `icons/赤炎断岳刀.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjc59uwy1l98DIQwAqF0DGxPDIUvAF==.png` |
| `icons/赤龙鳞心甲.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eodu8hem70hDIQwAqF0DGxPDIUvAF==.png` |
| `icons/赤凰灵羽.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp39jfhbo1c9DIQwAqF0DGxPDIUvAF==.png` |
| `icons/百年灵草.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7gpvb1unr6bDIQwAqF0DGxPDIUvAF==.png` |
| `icons/八卦护心镜.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8g9dca1s88v3DIQwAqF0DGxPDIUvAF==.png` |
| `icons/八卦护体金光.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hnsrw1pa9q1DIQwAqF0DGxPDIUvAF==.png` |

### 5.2 `actors/`（25 / 25）

| 相对路径（`assets/` 下） | CDN URL |
| --- | --- |
| `actors/紫霄雷帝法相.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8ga86v1tbzmhDIQwAqF0DGxPDIUvAF==.png` |
| `actors/幽林灵鹿.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3ynihcrmehDIQwAqF0DGxPDIUvAF==.png` |
| `actors/太虚剑尊残魂.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrryk1x4guypDIQwAqF0DGxPDIUvAF==.png` |
| `actors/太虚剑灵.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn7phex21l65DIQwAqF0DGxPDIUvAF==.png` |
| `actors/噬脉玄虎.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcp6lwz37fuDIQwAqF0DGxPDIUvAF==.png` |
| `actors/太初焚天凰.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hoqdi1qdu9gDIQwAqF0DGxPDIUvAF==.png` |
| `actors/青苔石傀.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82boovhi3v57DIQwAqF0DGxPDIUvAF==.png` |
| `actors/青衫剑修_头像.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2ep05ahfo3ekDIQwAqF0DGxPDIUvAF==.png` |
| `actors/青衫剑修_打坐.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3y55hcq5hlDIQwAqF0DGxPDIUvAF==.png` |
| `actors/青衫剑修.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7hapr1vpephDIQwAqF0DGxPDIUvAF==.png` |
| `actors/墨袍道长_头像.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8ga7oh1tak4wDIQwAqF0DGxPDIUvAF==.png` |
| `actors/墨袍道长_打坐.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hopv01qcyg9DIQwAqF0DGxPDIUvAF==.png` |
| `actors/墨袍道长.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrry1ax4fg8oDIQwAqF0DGxPDIUvAF==.png` |
| `actors/雷纹玄豹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn7orlx20paxDIQwAqF0DGxPDIUvAF==.png` |
| `actors/九幽镇岳魔猿.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcoo5wz2ta1DIQwAqF0DGxPDIUvAF==.png` |
| `actors/九霄镇天傀.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82bo1lhi2fo7DIQwAqF0DGxPDIUvAF==.png` |
| `actors/混沌星兽.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8ga75p1t9w5oDIQwAqF0DGxPDIUvAF==.png` |
| `actors/混沌天魔投影.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn7m35x1zy70DIQwAqF0DGxPDIUvAF==.png` |
| `actors/焚天古龙残躯.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7ha7f1vo3h5DIQwAqF0DGxPDIUvAF==.png` |
| `actors/赤眼妖狼.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2eoyzshfm5h3DIQwAqF0DGxPDIUvAF==.png` |
| `actors/赤炎蛟蛇.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3xmihcpzdcDIQwAqF0DGxPDIUvAF==.png` |
| `actors/赤炎煌蛟.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrrxi5x4ex0cDIQwAqF0DGxPDIUvAF==.png` |
| `actors/白衣剑修_头像.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8ga6nb1t8s88DIQwAqF0DGxPDIUvAF==.png` |
| `actors/白衣剑修_打坐.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hopca1qbhalDIQwAqF0DGxPDIUvAF==.png` |
| `actors/白衣剑修.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82bngphi1yglDIQwAqF0DGxPDIUvAF==.png` |

### 5.3 `vfx/`（64 / 64）

| 相对路径（`assets/` 下） | CDN URL |
| --- | --- |
| `vfx/特效_周天星斗_收尾.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2ep7o4hg1rc9DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_周天星斗_释放.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8gaee51tn3ruDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_周天星斗_起手.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6howln1qpmyjDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_周天星斗_命中.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82bw1shifj8yDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_重击爆裂.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2ep73ghg0243DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_增益光环.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8gadvu1tm3vkDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_妖兽星盾.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcvgxwzfxkxDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_妖狼血啸.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp44oehd28bjDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_妖狼利爪.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7hkxx1w1qf0DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_玄武镇海_群体.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn80wux2c1kbDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_玄水灵潮术.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6how331qoaa5DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_玄冰镇狱_收尾.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcuykwzegj8DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_玄冰镇狱_释放.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrsbrlx4rp00DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_玄冰镇狱_起手.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82bvdahie9j2DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_玄冰镇狱_命中.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2ep6iyhfz13wDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_玄豹奔雷.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp442uhd14n2DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_洗练星辉.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7hkfg1w0f7yDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_逃跑烟雾.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8gadb51tlkxqDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_太虚诛仙剑.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hovkj1qnd3dDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_太虚剑雨.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn80ecx2bxznDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_首领蓄力警示.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrsb79x4qaanDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_首领_万剑归宗.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcuf3wzdor9DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_首领_九天劫雷.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2ep5xwhfyf87DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_首领_混沌湮灭.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82buq1hidycxDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_首领_焚天龙息.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp43jmhd0eayDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_石傀重拳.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7hjvb1vz3f7DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_青木枯荣印.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8gacsu1tk3qzDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_青莲甘霖_群体.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hov1s1qmkrhDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_青锋剑气_收尾.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn7zvvx2atqbDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_青锋剑气_释放.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjctwqwzck3iDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_青锋剑气_起手.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2ep5d4hfx5jwDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_青锋剑气_命中.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp431chczv7aDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_普攻挥砍.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrsa6ex4oum3DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_命中火花.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn7zd9x298n9DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_灵鹿剑波.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82btikhib203DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_九霄引雷_收尾.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjctdqwzbx5wDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_九霄引雷_释放.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcsvfwzakshDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_九霄引雷_起手.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2ep47chfvn0yDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_九霄引雷_命中.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcsckwz9cc9DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_蛟蛇焚海.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp41dmhcwqteDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_疾风断空刃.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2ep31ihftj5fDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_回血灵光.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hosgs1qheg2DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_回灵波纹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp409xhcuifvDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_护盾起阵.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8ga9pz1tevfvDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_护盾破碎.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcqrywz6cp0DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_护盾格挡.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82bqf7hi6l1dDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_护盾常驻.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7hcdu1vsg79DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_厚土镇岳诀.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8ga97n1td802DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_还魂光柱.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp3zohhctzefDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_庚金剑阵.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn7sz8x23gqxDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_符箓施法.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrs6u1x4iojdDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_焚天青莲_收尾.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6horei1qfo0rDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_焚天青莲_释放.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcq88wz5hefDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_焚天青莲_起手.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82bpubhi5zh8DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_焚天青莲_命中.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2ep1ayhfqrr4DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_锻造失败黑烟.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8ga8p61tc8m1DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_锻造落锤.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7hbtb1vrg5iDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_锻造成功.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hoqw31qexshDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_丹药玄甲护体.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrrz2fx4h1unDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_丹药属性爆发.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn7q9ix22rrhDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_丹药狂怒.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjcpprwz4crcDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_丹药护盾.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82bp9lhi4k2zDIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_丹药大回血.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7hb9x1vqxb8DIQwAqF0DGxPDIUvAF==.png` |
| `vfx/特效_丹药大回灵.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2ep0pzhfp0o5DIQwAqF0DGxPDIUvAF==.png` |

### 5.4 `npcs/`（6 / 6）

| 相对路径（`assets/` 下） | CDN URL |
| --- | --- |
| `npcs/炎无极.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjd0xvwzmem9DIQwAqF0DGxPDIUvAF==.png` |
| `npcs/玄微子.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrsfzcx4zzt8DIQwAqF0DGxPDIUvAF==.png` |
| `npcs/苏清音.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2epbp3hg7d4xDIQwAqF0DGxPDIUvAF==.png` |
| `npcs/沈沧澜.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp4c6vhd9nn1DIQwAqF0DGxPDIUvAF==.png` |
| `npcs/钱多宝.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82c0hjhim5c5DIQwAqF0DGxPDIUvAF==.png` |
| `npcs/林悬壶.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8gahhh1ttk36DIQwAqF0DGxPDIUvAF==.png` |

### 5.5 `scenes/`（10 / 18，其余 8 张暂留本地）

| 相对路径（`assets/` 下） | CDN URL |
| --- | --- |
| `scenes/宗门大殿.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7hot91w8guwDIQwAqF0DGxPDIUvAF==.webp` |
| `scenes/紫霄雷宫.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usn84iax2jf35DIQwAqF0DGxPDIUvAF==.webp` |
| `scenes/幽雾竹林.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q6hozq31qvgszDIQwAqF0DGxPDIUvAF==.webp` |
| `scenes/天骄仙碑殿.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sxrsferx4yf7wDIQwAqF0DGxPDIUvAF==.webp` |
| `scenes/太虚星海.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2epb35hg649kDIQwAqF0DGxPDIUvAF==.webp` |
| `scenes/太虚剑冢.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqjd0fdwzlhufDIQwAqF0DGxPDIUvAF==.webp` |
| `scenes/锁妖塔.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s82bzu3hilxy2DIQwAqF0DGxPDIUvAF==.webp` |
| `scenes/青石荒野.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8gagz31ts4esDIQwAqF0DGxPDIUvAF==.webp` |
| `scenes/落雷绝渊.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzp4bevhd82doDIQwAqF0DGxPDIUvAF==.webp` |
| `scenes/灵泉洞府动态首帧.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rf7hoav1w71m0DIQwAqF0DGxPDIUvAF==.webp` |
