# 《望尘大陆》秘境副本特效消失与延迟加载修复文档（已适配 CDN + 自动回退）

> **文档定位**
> - **目标**：彻底解决组队秘境（副本）中「开打后才临时加载特效资源」以及「特效播放时直接消失 / 看不见」的问题，并**完整适配已上线的 123 网盘 CDN 优先加载 + 本地 `/assets/` 自动回退架构**（见 [CDN_FALLBACK_GUIDE.md](CDN_FALLBACK_GUIDE.md)）。
> - **执行方**：交由 GPT 按本文档完成前端、静态资源缓存及可选测试/视频优化改动；本次文档更新未修改业务代码。
> - **基线事实（截至 CDN 接入后）**：
>   - `web/public/assets/vfx/` 共 **64** 张本地 PNG（回退源），总计 **4.66 MB**，且 **64/64 已全部配置 123 网盘 CDN**（见 `web/src/utils/cdnAssets.ts`）。
>   - `web/public/assets/video/` 共 **11** 个文件（含 `首领登场过场.mp4`，**1.45 MB**，暂无 `.webm`），**全部仅走本地，不走 CDN**。
>   - 已有统一资源层：`web/src/utils/assets.ts`（`assetUrl`、`vfxAsset`、`videoAsset`、`localAssetUrl`、`cdnAssetUrl`、`availableAssetUrl`、`resolveAssetFallback`、`recordCdnLoad`、`CDN_FAILURE_LIMIT = 5`）、`web/src/utils/assetFallback.ts`（`preloadAsset`、`installAssetFallback`、`IMAGE_TIMEOUT_MS = 5000`）以及 `web/src/composables/useSceneBackground.ts`。
>   - **硬性约束**：严禁绕过 `preloadAsset` / `assetFallback.ts` 直接创建裸 `new Image().src = ...` 预加载；严禁删除或重命名 `web/public/assets/` 下任何本地回退文件；严禁将 CDN URL 写死或做二次 `encodeURIComponent`。

---

## 一、已定位根因清单（已按最新代码核对行号）

| 级别 | 问题现象 | 精确位置 | 根因说明 |
| :-: | :--- | :--- | :--- |
| **P0** | 开打后才临时拉取特效 | [SecretRealmPanel.vue](../web/src/components/SecretRealmPanel.vue#L127-L131)<br>[RaidBattlePanel.vue](../web/src/components/RaidBattlePanel.vue#L259-L267)<br>[battleChoreography.ts](../web/src/components/battle/battleChoreography.ts#L195-L203) | 营帐页已改用 `preloadAsset` 预加载 `boss.portrait` 与 `region.background`，但**完全未预加载任何 VFX**；`RaidBattlePanel` 未调用 `preloadBattleVfx`；`<img :src="vfxAsset(...)">` 直到服务端返回 `raid.effects` 才挂载请求；且 `preloadBattleVfx` 本身未包含副本专属特效（组队技、复活光柱、首领大招、警示符）。 |
| **P0** | 首次拉图（或 CDN 慢/回退）时特效直接消失 | [RaidBattlePanel.vue](../web/src/components/RaidBattlePanel.vue#L596-L603)<br>[RaidBattlePanel.vue](../web/src/components/RaidBattlePanel.vue#L708) | `.effects img` 基础样式 `opacity: 0`，挂载瞬间即启动 `animation: flash 0.6s ease-out both`，**不等图片下载/解码完成**。CDN 首次拉取、弱网或触发 `5s` 超时回退本地时，图片显出前 `0.6s` 动画早已结束并锁死在 `opacity: 0`！ |
| **P0** | 开启「减少动态效果」时特效 100% 隐形 | [RaidBattlePanel.vue](../web/src/components/RaidBattlePanel.vue#L717-L720) | `.reduced *` 与 `@media (prefers-reduced-motion: reduce)` 强制 `animation: none !important`，但 `.effects img` 基础 `opacity: 0` 未被覆盖，导致全隐形（单人战斗 [BattleVfxLayer.vue](../web/src/components/battle/BattleVfxLayer.vue#L66-L68) 有 `vfx-static` 保底，副本漏写）。 |
| **P1** | 首领蓄力大招错位到我方左侧 & 未知 code 404 | [RaidBattlePanel.vue](../web/src/components/RaidBattlePanel.vue#L144-L152)<br>[RaidBattlePanel.vue](../web/src/components/RaidBattlePanel.vue#L265) | `frames` 中 `ally: !move || ...` 会把不在 `actionVfx` 内的 `vfx_boss_*` 首领大招误判到我方左侧（`ally: true`）；未来若遇到未映射的 code 会直接拼 `/assets/vfx/<code>.png` 报 404（且不命中 `CDN_ASSETS`）。 |
| **P1** | 第 1 回合特效被过场视频盖住播完 | [RaidBattlePanel.vue](../web/src/components/RaidBattlePanel.vue#L35-L40)<br>[RaidBattlePanel.vue](../web/src/components/RaidBattlePanel.vue#L206) | `.intro` 覆盖在战斗区上方最长 `4.6s`（`z-index: 4`），第 1 回合结算/蓄力特效在视频底下直接播完；且视频硬编码单个 `1.45 MB` 本地 `.mp4` 文件，无 `.webm` 源。 |
| **P1** | `preloadAsset` 未做解码、`imageProbes` 无同步就绪查询、Nginx 本地回退无缓存头 | [assetFallback.ts](../web/src/utils/assetFallback.ts#L7-L40)<br>[default.conf](../deploy/nginx/default.conf#L38-L40) | `preloadAsset` 只等 `onload` 未做 `decode()`，且不暴露同步 `isReady`；在 CDN 失效/防盗链回退或访问本地 8 张场景与 11 个视频时，Nginx `location /assets/` 缺乏 `Cache-Control` / `expires`。 |

> **好消息（CDN 改造已解决的部分，无需重复改）**：
> - `RaidBattlePanel.vue`（L16、L223）与 `SecretRealmPanel.vue`（L36、L162）的背景图已接入 `useSceneBackground`。
> - `installAssetFallback()`（在 `main.ts` 注册）已全局接管 `<img>` 的捕获阶段错误回退（`stopImmediatePropagation()` + `5s` 超时 + `CDN_FAILURE_LIMIT = 5` 熔断）。
> - `battleChoreography.ts`（L202）的 `preloadBattleVfx` 已改用 `preloadAsset(vfxAsset(frame))`。

---

## 二、修复方案（严格复用现有 CDN 回退层，零后端改动）

### 1. 轻度增强 `web/src/utils/assetFallback.ts`（保留既有签名）

- 在 `probeImage(url)` 成功触发 `onload` 后，尽力执行一次 `await image.decode?.().catch(() => {})` 再 `resolve(true)`（仅兼容老浏览器/SVG 失败时忽略异常，不把已下载好的图判为失败），避免首帧出现“图已下载但尚未解码闪烁”。
- 保留既有 `imageProbes`、`IMAGE_TIMEOUT_MS = 5000`、`recordCdnLoad`、`resolveAssetFallback`、`availableAssetUrl` 和 `preloadAsset(url): Promise<string>` 行为不变。
- 可新增导出 `isAssetProbedReady(url: string): boolean`（维护一个 `readyUrls: Set<string>`，仅在 `probeImage` 最终 `resolve(true)` 时加入），供 `vfxPreload.ts` 同步判断某张 VFX（无论是 CDN 还是已回退的本地 URL）是否已就绪。

### 2. 新增副本/战斗 VFX 协调层：`web/src/utils/vfxPreload.ts`（复用 `preloadAsset`，**绝不另建裸 `Image` 缓存**）

设计要点：
- **必须调用 `preloadAsset(vfxAsset(code))`**，从而天然共享：
  - `assetFallback.ts` 的 `imageProbes` 去重缓存与 `5s` 超时；
  - `assets.ts` 的 `failedCdnUrls` 与连续 5 次失败自动熔断切换本地（避免 123 网盘出现 `no-referrer` 403 或弱网时 64 张图逐张超时！）；
  - `recordCdnLoad` 成功重置连续失败计数。
- 维护轻量结果表 `resolvedVfxUrls = new Map<string, string>()`（`code → preloadAsset 返回的最终可用 URL`，即 CDN 成功则存 CDN URL，CDN 失败已回退则存本地 `/assets/vfx/...`）和 `readyCodes = new Set<string>()`。
- **并发限流**：`preloadVfx(codes: Iterable<string>, concurrency = 4)` 限制并发 4～6 路（避免一次性向 123 网盘 CDN 打出 64 个并发请求触发限流或抢占营帐接口带宽）。
- 导出接口：
  - `preloadVfx(codes: Iterable<string>, concurrency?: number): Promise<void>`（去重、限流、吞异常，永远 resolve）
  - `ensureVfxReady(code: string): Promise<string>`（单帧等待就绪并返回最终可用 URL；若传入未知 code 且 `!hasVfxAsset(code)`，直接按 `vfx_hit_spark` 解析）
  - `isVfxReady(code: string): boolean`
  - `resolvedVfxUrl(code: string): string`（若已有 `resolvedVfxUrls` 命中则返回最终获胜 URL，避免二次尝试已失败 CDN URL；否则返回 `availableAssetUrl(vfxAsset(code))`）
- **注意与熔断协作**：当 `preloadVfx` 逐批推进时，每批都重新调用 `vfxAsset(code)` / `availableAssetUrl(...)`，这样一旦前 5 张 CDN 触发熔断，后续 59 张会**直接零等待走本地 `/assets/vfx/`**！

### 3. 更新资源工具：`web/src/utils/assets.ts`

- 导出 `hasVfxAsset(code: string): boolean`（检查去 `.png` 后缀的 stem 是否在 `VFX_FILES` 中）和 `allVfxCodes(): string[]`（返回 `Object.keys(VFX_FILES)`）。
- 保留全部现有导出与 CDN/回退逻辑不变，确保 [assets.test.mjs](../web/scripts/assets.test.mjs) 继续通过。

### 4. 更新编排与预加载集合：`web/src/components/battle/battleChoreography.ts`

- `preloadBattleVfx(state)` 改调 `preloadVfx(frames)`（复用限流 + `resolvedVfxUrls` 缓存）。
- 新增并导出 `collectRaidVfxCodes(bossVfxCodes: string[] = [], extraActionCodes: string[] = []): string[]`：
  - **必含公共与副本专属 VFX**：
    - `vfx_hit_spark`、`vfx_heavy_hit`、`vfx_basic_slash`
    - `vfx_heal_aura`、`vfx_mana_aura`、`vfx_buff_aura`
    - `vfx_shield_aura`、`vfx_shield_block`、`vfx_shield_end`、`vfx_shield_cast`
    - `vfx_elixir_great_heal`、`vfx_elixir_great_mana`、`vfx_elixir_shield_ward`、`vfx_elixir_fury_aura`、`vfx_elixir_iron_ward`、`vfx_elixir_stat_burst`
    - `vfx_lotus_rain_team`、`vfx_xuanwu_array_team`、`vfx_revive_pillar`、`vfx_boss_warning_sigil`
  - **首领蓄力大招 VFX**（来自 `data.bundle.bosses[].skills[].vfxCode`，覆盖 `vfx_boss_ten_thousand_swords`、`vfx_boss_purple_tribulation`、`vfx_boss_dragon_inferno`、`vfx_boss_chaos_annihilation`）。
  - **动作码展开**：将 `extraActionCodes`（自身已学技能/背包丹药 code）通过 `actionVfx[code]` 展开 `[cast, release, impact, end]`。
- 新增并导出纯函数 `resolveRaidVfx(code: string)`：
  - 若 `code.startsWith('vfx_boss_')`（含 `vfx_boss_warning_sigil`）：固定返回 `[{ frame: hasVfxAsset(code) ? code : 'vfx_hit_spark', ally: false }]`（右侧首领身位）；
  - 若 `actionVfx[code]` 存在：展开 `[cast, release, impact, end]`，过滤空值与未知资源（回退 `vfx_hit_spark`），按既有规则判定 `ally`；
  - 若 `actionVfx[code]` 不存在：若 `hasVfxAsset(code)` 为 `true`，返回 `[{ frame: code, ally: code === 'vfx_revive_pillar' || isSupportVfx(code) }]`；否则回退 `[{ frame: 'vfx_hit_spark', ally: false }]`，杜绝 404。

### 5. 预加载时机前移：`web/src/components/SecretRealmPanel.vue`

- 保留现有 `preloadAsset(assetUrl(b.portrait))` 和 `preloadAsset(assetUrl(r.background))`（L129–130）。
- 新增两阶段预热（均通过 `preloadVfx` 走 CDN + 自动回退 + 并发限流）：
  1. **进入营帐页立即预热核心子集**：`void preloadVfx(collectRaidVfxCodes(allBossVfxCodes, selfActionCodes), 4)`。
  2. **空闲时分批预热剩余战斗/副本 VFX**：通过 `requestIdleCallback`（降级 `setTimeout(..., 800)`）分批预加载 `allVfxCodes()` 中剔除 `vfx_forge_*` / `vfx_reforge_*` 的其余项。**必须遵守省流判断**：若 `navigator.connection?.saveData === true`（当前 `usePreferences()` 无 `dataSaver` 字段，如需统一响应可在 `usePreferences.ts` 导出 `savingData` 或直接读取 `navigator.connection?.saveData`），跳过全量空闲预热，仅加载当前副本必选子集。
- 当 `region.code` 切换或 `team` 出现时，优先确保该副本首领的 `vfxCode` 已触发 `preloadVfx`。

### 6. 修复播放时序、CDN 回退协同、减动模式与过场遮挡：`web/src/components/RaidBattlePanel.vue`

1. **挂载与回合更新兜底预加载**：
   - `onMounted` 和 `watch(() => props.raid.effects)` 对当前回合 `frames` 调用 `preloadVfx(...)` 并确保 `vfx_boss_warning_sigil` 提前就绪；
   - `<img>` 的 `:src` 改为 `:src="resolvedVfxUrl(fx.frame)"`：若营帐页已预加载完，**直接绑定获胜 URL**（CDN 正常绑定 CDN URL，已回退绑定本地 URL），消除二次等待/二次超时！
2. **解码就绪后再开跑动画（解决 CDN 慢/回退时动画早已结束的核心 Bug）**：
   - `.effects img` 默认 `opacity: 0; animation: none;`，只有对应帧通过 `ensureVfxReady(fx.frame)`（或 `@load`）且 `!intro.value` 时，才加上 `.play` 启动 `animation: flash 0.65s ease-out both;`（建议略微放宽至 `0.65s~0.75s` 提升辨识度）。
   - **与 `installAssetFallback()` 捕获监听协同**：
     - 当某个 `<img class="effects">` 的 CDN URL 失败或超时（`5s`）时，`installAssetFallback()` 会先于组件 `@error` 执行 `event.stopImmediatePropagation()` 并替换为本地 `/assets/vfx/...`；
     - 组件自身的 `@error` **仅在连本地 URL 也失败时才触发**，此时将 `src` 回退为 `resolvedVfxUrl('vfx_hit_spark')`（加 `dataset.vfxFallback` 标记防死循环），不会误杀正常的 CDN→本地回退！
   - **批次防打断**：使用 `batchKey = `${raid.round}-${raid.status}-${effectsSignature}`` 控制待播批次，不要让同回合无关字段（如其他队友 `actionSubmitted`、`revision` 变化）重置或截断正在播放的特效；新回合若 `effects` 为空且当前批次仍在播放窗口内，允许播完再清。
   - **不阻断操作**：等待某帧 `ensureVfxReady` 期间绝对不锁定行动按钮；若在等待过程中已经切换到下一回合（`batchId` 过期），丢弃旧批次动画。
3. **修复减动模式彻底隐形 Bug**：
   - `.reduced .effects img.play` 与 `@media (prefers-reduced-motion: reduce) { .effects img.play { ... } }` 必须显式覆盖可见样式（对齐 [BattleVfxLayer.vue](../web/src/components/battle/BattleVfxLayer.vue#L66-L68)）：如 `animation: vfx-static 0.55s linear both !important;`（`opacity: 0.4 → 1 → 0` 或 JS 定时展示 `0.9` 约 `500ms` 后隐藏），**严禁出现 `animation: none` 且 `opacity: 0`！**
4. **解耦第 1 回合过场视频与特效**：
   - `intro.value === true` 时暂存当前待播批次，等 `intro` 变为 `false`（播完、`@error`、点击「跳过破封」或 `4.6s` 兜底超时）后再启动第 1 回合特效播放。
   - **视频严格保持本地**（不走 CDN）：先保持 `videoAsset('fx-boss-encounter', 'mp4')`；若后续按第 7 节补压 `.webm`，再补上 `<source :src="videoAsset('fx-boss-encounter', 'webm')" type="video/webm" />` + `<source :src="videoAsset('fx-boss-encounter', 'mp4')" type="video/mp4" />` 双源回退（与 [TribulationPanel.vue](../web/src/components/TribulationPanel.vue#L166-L167) 一致）。
5. **替换内联 `frames` 计算**：调用 `resolveRaidVfx(code)`，修正首领大招（`vfx_boss_*`）错站我方左侧与未知 code 404。

### 7. Nginx 本地回退资源缓存：`deploy/nginx/default.conf`

说明：正常情况下 `icons/actors/vfx/npcs` 和 10 张 `scenes` 由 123 网盘 CDN 承载；Nginx `/assets/` 负责 **8 张仅本地场景、11 个本地视频以及 CDN 故障时的全部本地回退流量**。因本地文件名无内容 hash，**禁止**使用 `immutable` 一年，建议配置 7 天缓存：

```nginx
location ~ ^/assets/(?:vfx|icons|actors|scenes)/ {
    try_files $uri =404;
    expires 7d;
    add_header Cache-Control "public, max-age=604800";
}

location /assets/ {
    try_files $uri =404;
}
```

### 8. 可选增强（P2，按需执行）

- **压制本地 `首领登场过场.webm`**：当前仅本地保留 `1.45 MB` 的 `首领登场过场.mp4`，若有 FFmpeg，参照 [PIXEL_ASSETS.md](../docs/PIXEL_ASSETS.md) 压制一版 `< 900 KB` 的 720p 无音轨 VP9 `.webm`（保持仅本地，不传 CDN）。
- **团队冷门技能精准预热**：若希望去掉 `/secret` 空闲全量预热，可在后端 `Team` / `Raid` 成员快照中附带 `skillCodes` 与 `itemCodes`（并同步 `npm --prefix web run api:update`）。

---

## 三、测试与验收标准

### 1. 自动化检查（改动后必跑）
- 扩展 `web/scripts/battle-vfx.test.mjs` 或新增 `web/scripts/raid-vfx.test.mjs`，覆盖：
  1. `hasVfxAsset` 对已知/未知 code 返回准确，`allVfxCodes()` 数量为 64 且全部在 `CDN_ASSETS` 有对应条目；
  2. `resolveRaidVfx` 对 4 个 `vfx_boss_*` 返回 `ally: false`，对 `vfx_revive_pillar` / `vfx_lotus_rain_team` / `vfx_xuanwu_array_team` 返回 `ally: true`，对未知 code 回退 `vfx_hit_spark`；
  3. `collectRaidVfxCodes` 无重复且全部有效；
  4. `vfxPreload` 走 `preloadAsset`（验证 CDN 失败后会切换并缓存本地 URL、熔断开启后不再请求失败 CDN、单张失败不抛未捕获异常且限流生效）；
  5. `RaidBattlePanel` 组件级 `@error` 不干扰 `assetFallback.ts` 的首次 CDN→本地回退。
- 必跑命令：
  - `npm --prefix web run test:assets`
  - `npm --prefix web run test:combat`
  - `npm --prefix web run api:check`（若未动后端契约也作回归）
  - `npm --prefix web run build`
  - 若改动 `deploy/nginx/default.conf` 且恢复远程测试环境，按 [AGENTS.md](../AGENTS.md) 执行 Docker Compose 部署与回归；本机验证库遵循 `AGENTS.md` §0.2 连接 `127.0.0.1:5432`。

### 2. 浏览器双场景实测验收（DevTools `Network` 勾选 `Disable cache` + `Slow 4G`）
1. **场景 A（CDN 正常）**：
   - 进入 `/secret` 营帐页即开始限量并发预加载 `1636471.cdn.123clouddisk.com` 的 VFX（确认 `no-referrer` 下状态码为 `200`，而非 `403`）；
   - 开启秘境后，战斗回合直接命中内存/解码缓存，不再临时首次拉取 `vfx/*.png`；
   - `首领登场过场.mp4` 走本地 `/assets/video/`（不发起无效 CDN 请求）。
2. **场景 B（阻断 `*123clouddisk.com*`，模拟 CDN 挂掉/防盗链/超时）**：
   - 营帐页预加载自动触发回退并在连续 5 次失败后熔断，后续 VFX 零等待直连本地 `/assets/vfx/`；
   - 即使跳过营帐直接重连进入正在进行的秘境，**特效仍等待本地回退图解码完成后才开启动画**，完整可见，不会在 CDN 超时期间把 `0.6s` 动画提前播完消失；
   - 无死循环请求、无未捕获 Promise 报错、无 404。
3. **减动模式与遮挡/站位验收**：
   - 开启游戏内「减少动态效果」及模拟系统 `prefers-reduced-motion: reduce` 时，副本特效仍清晰可见并正常退场；
   - 第 1 回合点「跳过破封」或视频播完后能完整看到第 1 回合特效；
   - 首领蓄力大招（`vfx_boss_*`）落在右侧首领身位，我方治疗/护盾/组队/复活落在左侧。
