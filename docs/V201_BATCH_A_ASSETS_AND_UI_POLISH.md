# 《望尘大陆》v2.0.1 Batch A + B + C 全站暗墨资源替换与 UI 细节打磨交接执行文档

> **用途**：本文件为 v2.0 视觉收官交接执行手册，完整汇总 **Batch A（19 份：`7` 张野外历练与锁妖塔底图 + `6` 位奇遇/功能 NPC 立绘 + `6` 枚单色黯金 SVG 图标）**、**Batch B（10 张秘境与单人副本暗墨底图）** 与 **Batch C（22 张野外妖兽、组队秘境首领、单人副本首领与宗门妖兽暗墨水墨立绘）** 共 **51 份暗墨水墨素材（全部 51 条 123 云盘直链已校验就绪）** 的接入流程，同时精准修复 v2.0 浏览器实机审查中发现的 **8 处残留旧像素按钮图标** 与 **7 处 UI/CSS 细节缺陷（含「山海传音」过小导致消息不可见）**。
>
> **前置基线**：`v2.0.0`（`328` 本地素材 / `313` 条 CDN 映射 / `15` 仅本地素材）。
> **完成目标**：`v2.0.1`（`334` 本地素材 / **`323` 条 CDN 映射** / `11` 仅本地素材；全站 **29 张场景底图 + 31 张角色/妖兽/首领立绘 + 6 位 NPC 100% 暗墨水墨化且全部上 CDN（`localScenes = []`）**，仅余 `11` 个视频为纯本地；实机 0 遮挡、0 低对比度、0 锯齿）。

---

## 0. 执行前约定

1. **上传与直链状态（全部就绪）**：
   - **Batch A（19 份）**：`.local/v2.0-batchA` 已上传 123 云盘，直链见 **§1.2**。
   - **Batch B（10 份）**：`.local/v2.0-batchB` 已上传 123 云盘，直链见 **§1.3**。
   - **Batch C（22 份）**：`.local/v2.0-batchC` 已上传 123 云盘，直链见 **§1.4**。
   - 全部 51 条直链均须原样写入 `web/src/utils/cdnAssets.ts`（禁止二次 `encodeURIComponent`）。
2. **禁止删除既有资产**：Batch A + B + C 合计为 **45 份同名高质量水墨覆盖 + 6 份新增 SVG 图标**（总数 `328 + 6 = 334`）。
3. **仅改前端与测试脚本**：不涉及后端 Java 或数据库 Flyway 迁移（继续维持 `V15`）。
4. **发布收口**：全部改动完成并通过本地校验后，按 [AGENTS.md](../AGENTS.md) §4.3 在远程测试服务器构建部署并脱敏汇报 4 项结果。

---

## Phase 1：同步 Batch A + B + C 共 51 份素材、更新 `cdnAssets.ts` 与 `assets.test.mjs`

### 1.1 拷贝本地回退源（必做，`npm run test:assets` 强校验）

```powershell
foreach ($sub in 'scenes', 'npcs', 'icons') {
    Copy-Item -Path ".\.local\v2.0-batchA\$sub\*" -Destination ".\web\public\assets\$sub\" -Force
}
Copy-Item -Path ".\.local\v2.0-batchB\scenes\*" -Destination ".\web\public\assets\scenes\" -Force
Copy-Item -Path ".\.local\v2.0-batchC\actors\*" -Destination ".\web\public\assets\actors\" -Force
(Get-ChildItem .\web\public\assets -Recurse -File).Count
```

核验结果：文件总数必须精确等于 **`334`**（`scenes=29`、`actors=31`、`npcs=6`、`icons=193`、`vfx=64`、`video=11`）。

### 1.2 Batch A 19 条 123 云盘 CDN 映射表（`assets.test.mjs` 权威清单）

> ⚠️ **格式约束**：下表严格沿用 `| \`key\` | \`https://...\` |` 格式，供 `web/scripts/assets.test.mjs` 自动解析校验。

| 素材键（`web/public/assets/` 相对路径） | 123 云盘 CDN 直链 | 变更类型 |
| --- | --- | --- |
| `scenes/青石荒野.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s893dwpq4tu42DIQwAqF0DGxPDIUvAF==.webp` | 替换既有 CDN |
| `scenes/幽雾竹林.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfcue7zaih31mDIQwAqF0DGxPDIUvAF==.webp` | 替换既有 CDN |
| `scenes/赤炎古道.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q74uj4sacytfkDIQwAqF0DGxPDIUvAF==.webp` | 原仅本地 → 升级 CDN |
| `scenes/落雷绝渊.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfcud71aifc9zDIQwAqF0DGxPDIUvAF==.webp` | 替换既有 CDN |
| `scenes/太虚星海.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8m285aag0rqyDIQwAqF0DGxPDIUvAF==.webp` | 替换既有 CDN |
| `scenes/九霄仙墟.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzvg5kgpzcqy1DIQwAqF0DGxPDIUvAF==.webp` | 原仅本地 → 升级 CDN |
| `scenes/锁妖塔.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzvg6l0pze0lsDIQwAqF0DGxPDIUvAF==.webp` | 替换既有 CDN |
| `npcs/钱多宝.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfcub5faib14aDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `npcs/炎无极.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s893cp3q4ryi5DIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `npcs/林悬壶.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2kpiyrq28377DIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `npcs/沈沧澜.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzvg3ztpz9wglDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `npcs/玄微子.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2kpk49q2aqj5DIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `npcs/苏清音.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sydrd8f5r3js5DIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `icons/hud-alchemy.svg` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8939q9q4mze4DIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/hud-forge.svg` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sydrc395r17ebDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/hud-tower.svg` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q74uhk3acvuuxDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/hud-duel.svg` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usta6tu5okhhmDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/hud-recruit.svg` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzvg2ywpz7a4yDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |
| `icons/hud-scales.svg` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8m2507afu5ruDIQwAqF0DGxPDIUvAF==.svg` | 新增文件 + CDN |

### 1.3 Batch B 10 条秘境与单人副本暗墨底图 CDN 映射表（`assets.test.mjs` 权威清单）

> ⚠️ **格式约束**：下表严格沿用 `| \`key\` | \`https://...\` |` 格式，供 `web/scripts/assets.test.mjs` 自动解析校验。接入后，全站最后 2 张仅本地场景（`赤炎龙墟`、`混沌仙墟`）也正式升级为 CDN！

| 素材键（`web/public/assets/` 相对路径） | 123 云盘 CDN 直链 | 变更类型 |
| --- | --- | --- |
| `scenes/赤炎龙墟.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q74xi9faguef1DIQwAqF0DGxPDIUvAF==.webp` | 原仅本地 → 升级 CDN |
| `scenes/太虚剑冢.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8967vmq8syo3DIQwAqF0DGxPDIUvAF==.webp` | 替换既有 CDN |
| `scenes/紫霄雷宫.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sydtyfn5v7903DIQwAqF0DGxPDIUvAF==.webp` | 替换既有 CDN |
| `scenes/混沌仙墟.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q74xjzfagxtxgDIQwAqF0DGxPDIUvAF==.webp` | 原仅本地 → 升级 CDN |
| `scenes/九幽冥渊.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5ustd2uv5sporsDIQwAqF0DGxPDIUvAF==.webp` | 替换既有 CDN |
| `scenes/瑶池仙宫.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzviw02q3d7yyDIQwAqF0DGxPDIUvAF==.webp` | 替换既有 CDN |
| `scenes/鸿蒙星殿.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q74xjh0agwovqDIQwAqF0DGxPDIUvAF==.webp` | 替换既有 CDN |
| `scenes/古剑试炼台.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8965awq8p8suDIQwAqF0DGxPDIUvAF==.webp` | 替换既有 CDN |
| `scenes/丹火心魔塔.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8m4z0tajvu3fDIQwAqF0DGxPDIUvAF==.webp` | 替换既有 CDN |
| `scenes/太虚孤星狱.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sydtxep5v52hjDIQwAqF0DGxPDIUvAF==.webp` | 替换既有 CDN |

### 1.4 Batch C 22 条妖兽与首领暗墨立绘 CDN 映射表（`assets.test.mjs` 权威清单）

> ⚠️ **说明**：以下 22 张均为同名替换既有 `actors/*.png` 的 CDN 直链，接入后全站全部 31 张角色/妖兽/首领立绘实现 100% 暗墨水墨化（`actors` 总数维持 `31`，`CDN_ASSETS` 总数维持 `323`）。

| 素材键（`web/public/assets/` 相对路径） | 123 云盘 CDN 直链 | 变更类型 |
| --- | --- | --- |
| `actors/赤眼妖狼.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5ustn4kx66zs4uDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/青苔石傀.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8mf9wrayehxiDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/幽林灵鹿.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5ustnec8678ug0DIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/赤炎蛟蛇.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8mf6ayay77wrDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/雷纹玄豹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sye3epz69kv3gDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/太虚剑灵.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5ustndtr677b8mDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/九霄镇天傀.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s89ijucqn5e14DIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/太初焚天凰.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8mfaf5ayf11dDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/太虚剑尊残魂.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfriou4b0v5tjDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/紫霄雷帝法相.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2l32tpqkvocsDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/焚天古龙残躯.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q757zc5av9hcsDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/混沌天魔投影.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzvtxppqhptopDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/九幽冥帝.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2l2zk4qkqma9DIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/瑶池玄后残魂.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2l3259qku0roDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/鸿蒙太初道尊.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzvtx7aqhoaxiDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/试剑傀儡统领.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sye3fas69ljtnDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/焚心丹魔.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8mf7btay9zelDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/孤星狱主.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqpw8k16413cuDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/噬脉玄虎.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzvu15dqhs404DIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/赤炎煌蛟.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sye3awa69ecwtDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/九幽镇岳魔猿.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8mf9djaydiezDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |
| `actors/混沌星兽.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqpw9l06439ayDIQwAqF0DGxPDIUvAF==.png` | 替换既有 CDN |

### 1.5 更新 `web/src/utils/cdnAssets.ts`

1. **原地替换 41 条既有键的 URL**（Batch A `11` 条 + Batch B `8` 条 + Batch C `22` 条，不可出现重复键）：
   - Batch A（11 条）：`scenes/青石荒野.webp`、`scenes/幽雾竹林.webp`、`scenes/落雷绝渊.webp`、`scenes/太虚星海.webp`、`scenes/锁妖塔.webp` + 6 位 `npcs/*.png`
   - Batch B（8 条）：`scenes/太虚剑冢.webp`、`scenes/紫霄雷宫.webp`、`scenes/九幽冥渊.webp`、`scenes/瑶池仙宫.webp`、`scenes/鸿蒙星殿.webp`、`scenes/古剑试炼台.webp`、`scenes/丹火心魔塔.webp`、`scenes/太虚孤星狱.webp`
   - Batch C（22 条）：上方 §1.4 全部 22 条 `actors/*.png`
2. **末尾追加 10 条新键**（4 张原仅本地升级为 CDN 的场景 `scenes/赤炎古道.webp`、`scenes/九霄仙墟.webp`、`scenes/赤炎龙墟.webp`、`scenes/混沌仙墟.webp` + 6 枚新增 SVG 图标 `icons/hud-*.svg`），使 `CDN_ASSETS` 键数由 `313` 升至 **`323`**。

### 1.6 同步更新 `web/scripts/assets.test.mjs`

1. 额外读取本文件 `../../docs/V201_BATCH_A_ASSETS_AND_UI_POLISH.md` 提取 `v201Mappings`（Batch A `19` + Batch B `10` + Batch C `22` = **`51` 条**），按顺序合并覆盖旧映射：
   ```js
   const v201Guide = await readFile(new URL('../../docs/V201_BATCH_A_ASSETS_AND_UI_POLISH.md', import.meta.url), 'utf8')
   const v201Mappings = [...v201Guide.matchAll(mappingRow)]
   const mappings = [...baselineMappings, ...v100Mappings, ...v200Mappings, ...v201Mappings]
   ```
2. 更新 `localScenes`（全部 29 张场景均已上 CDN）：
   ```js
   const localScenes = []
   ```
3. 更新精确断言计数：
   - `v201Mappings.length === 51`
   - `expectedCdn.size === 323`、`assets.CDN_TO_LOCAL_KEY.size === 323`
   - `inventory.length === 334`
   - `counts` 断言：`{ icons: 193, actors: 31, vfx: 64, npcs: 6, scenes: 29 }`
   - `localOnly.length === 11`（仅剩 `11` 个本地视频文件，场景 `0` 个仅本地）

---

## Phase 2：替换 8 处残留旧像素 UI 图标 + 取消新版 NPC 立绘锯齿

### 2.1 8 处按钮 / 标题图标统一替换为单色黯金 SVG

| # | 文件与行号 | 旧像素图标路径 | 替换为（单色黯金 SVG） | 备注 |
| --- | --- | --- | --- | --- |
| 1 | `web/src/views/JourneyView.vue` (L192) | `icons/炼丹炉.png` | `icons/hud-alchemy.svg` | 洞府「炼丹炉」快捷按钮 |
| 2 | `web/src/views/JourneyView.vue` (L193) | `icons/洞府锻砧.png` | `icons/hud-forge.svg` | 洞府「洞府器房」快捷按钮 |
| 3 | `web/src/views/JourneyView.vue` (L196) | `icons/锁妖塔印.png` | `icons/hud-tower.svg` | 历练「锁妖塔 · 试锋」按钮 |
| 4 | `web/src/components/MarketPanel.vue` (L130) | `icons/坊市秤砣.png` | `icons/hud-scales.svg` | 坊市「我的在售 0/10」图标 |
| 5 | `web/src/components/MarketPanel.vue` (L133) | `icons/灵石.png` | `icons/hud-spirit-stone.svg` | 复用 v2.0 已有灵石 SVG，消除旧蓝水晶割裂感 |
| 6 | `web/src/components/SectPanel.vue` (L187) | `icons/宗门令牌.png` | `icons/nav-sect.svg` | 复用 v2.0 已有宗门令牌 SVG |
| 7 | `web/src/components/RankingPanel.vue` (L78) | `icons/演武双剑.png` | `icons/hud-duel.svg` | 天骄榜「演武战报」按钮 |
| 8 | `web/src/components/SecretRealmPanel.vue` (L308) & `web/src/views/GameShell.vue` (L316) | `icons/组队战旗.png` | `icons/hud-recruit.svg` | 秘境「招募大厅」标题与邀战弹窗 |

> **顺手检查 `BattlePanel.vue` 丹匣按钮图标**：浏览器审查发现 `icons/hud-pillbox.svg` 按钮处曾显示偏亮黄的箱子观感（或受父级滤镜/阴影影响），请核对 `BattlePanel.vue` 中丹匣按钮是否确实引用 `assetUrl('icons/hud-pillbox.svg')`，并保持与底栏一致的 `width: 28px; height: 28px; image-rendering: auto;` 尺寸比例（无需放大到 `46px` 显粗）。

### 2.2 取消新版 6 位 NPC 与 22 只妖兽/首领水墨立绘的 `pixelated` 锯齿

全部 6 位 NPC 与 22 只妖兽/首领已升级为 `512×512` 高清水墨立绘，必须移除强制像素化属性，避免水墨勾线出现锯齿发毛：
- **NPC 立绘**：`web/src/views/JourneyView.vue` (L213 `.encounter-npc img`)、`web/src/components/ForgeChamberModal.vue`（`炎无极.png`）、`web/src/components/StoryCodexModal.vue`（6 位奇遇人物图鉴）均改为 `image-rendering: auto;`。
- **战斗敌方与首领立绘**：
  - `web/src/components/battle/BattlePanel.vue` / `battle.css` (L185 `.battle-actor > img.pixel-sprite`)：移除敌方立绘的 `.pixel-sprite` / `image-rendering: pixelated`，统一使用 `image-rendering: auto;`；
  - `web/src/components/SoloDungeonCard.vue` (L59 `.solo-card-heading img`)、`web/src/components/SecretRealmPanel.vue`、`web/src/components/RaidBattlePanel.vue`、`web/src/components/SectPanel.vue`（镇宗妖兽立绘）：同步改为 `image-rendering: auto;`。

---

## Phase 3：修复浏览器实机审查发现的 7 处 UI / CSS 细节问题

### 问题 1：`/sect` 无宗门空态文字对比度过低（高优）
- **位置**：`web/src/components/SectPanel.vue` (L210) 与 `web/src/components/social/panels.css`
- **现象**：`"尚无宗门，静候道友开山立派。"` 直接浮于明亮云海山峰之上，无暗墨玻璃底衬，文字极淡难辨。
- **修复**：为 `.sc-empty` 统一补充暗墨玻璃容器样式：
  ```css
  .sc-empty {
    padding: 24px 20px;
    background: var(--ink-glass-strong);
    backdrop-filter: var(--ink-blur);
    border: 1px solid var(--gold-line);
    color: var(--text-primary);
    text-align: center;
  }
  ```

### 问题 2：`BattlePanel` 回合指示三角压字 + 展开「随身丹匣」遮挡普攻/逃跑（高优）
- **位置**：`web/src/components/battle/BattlePanel.vue` (L409, L459) 与 `web/src/components/battle/battle.css` (L200-L245)
- **现象**：
  1. 战场上角色头顶的回合指示三角 `▼` 轻微重叠到顶部 `"青锋出鞘 · 生死一瞬"` 末尾 `"瞬"` 字；
  2. 展开 `随身丹匣`（`.box-drawer`）时，抽屉右边缘或底部位置压住同行的 `普攻 A / 逃跑 R` 操作区。
- **修复**：
  1. 给 `.battle-arena` 顶部增加留白或将 `.battle-arena-caption` 固定在 `top: 6px; pointer-events: none;`，并将 `.battle-actor` 顶部与标题拉开至少 `28px` 间距，彻底消除 `▼` 与标题文字碰撞；
  2. 调整 `.box-drawer` 定位，使其**严格悬浮在整条 `.battle-console` 操作栏上方**而不压住相邻的 `普攻 / 逃跑` 列：
     ```css
     .box-drawer {
       position: absolute;
       right: 0;
       bottom: calc(100% + 18px);
       z-index: 25;
       width: min(568px, 88vw);
       background: rgba(12, 17, 20, 0.96);
       border: 1px solid var(--gold-line-active);
       box-shadow: 0 12px 36px rgba(0, 0, 0, 0.65);
     }
     ```
     *(同时确认 `.battle-potions` 与 `.battle-console` 不设置 `overflow: hidden`，保证抽屉完整向上弹出且完全不遮挡下方 4 列任何按钮。)*

### 问题 3：`/explore` 「锁妖塔 · 试锋」按钮文字折行 + 顶部地区条横向滚动条丑陋
- **位置**：`web/src/views/JourneyView.vue` (L196) 与 `web/src/styles/pixel-theme.css` (`.main-actions`, `.region-strip`)
- **现象**：按钮 `"锁妖塔 · 试锋"` 的 `"锋"` 字被挤到第二行；顶部地区选择条出现浏览器原生粗滚动条。
- **修复**：
  1. 给历练动作按钮增加 `white-space: nowrap; gap: 6px;`，图标设为 `width="20" height="20"`，禁止单字折行；
  2. 给 `.region-strip` 增加细暗金自定义滚动条（`scrollbar-width: thin; scrollbar-color: var(--gold-line) transparent;`）并合理收敛 `min-width`，使常用地区更舒展。

### 问题 4：`/ranking` 底部「我的排名」与底栏间距拥挤、遮挡第 5/6 行「切磋」按钮
- **位置**：`web/src/components/RankingPanel.vue` (L104, L130-L150)
- **现象**：固定/粘性定位的「我的排名」条与页面底栏叠加，遮住了榜单中下部行的「切磋」按钮；同时 `.ranking-tabs` 与 `.ranking-mine` 仍残留旧绿色 `#162b26` / `#233d30` 背景。
- **修复**：
  1. 给 `.ranking-page` 底部增加 `padding-bottom: 92px;`（或确保 `.ranking-list` 下方预留充足空间），保证榜单最后一行及所有「切磋」按钮滚动后均可完整露出；
  2. 顺手将 `.ranking-tabs button`、`.ranking-mine`、`.duel` 的旧绿背景（`#162b26` / `#233d30` / `#344633`）统一替换为暗墨玻璃 `var(--ink-glass)` 与 `var(--gold-line)`，彻底对齐全站暗墨规范。

### 问题 5：`/solo-dungeon` 右上角首领立绘尺寸偏小
- **位置**：`web/src/components/SoloDungeonCard.vue` (L59)
- **现象**：`.solo-card-heading img` 在 `1440px` 宽屏下因 `width: clamp(42px, 5vw, 74px)` 缩至约 `51×51px`，视觉存在感过弱。
- **修复**：调整为 `width: clamp(68px, 6.5vw, 88px); height: auto; image-rendering: auto;`（配合 Batch C 新版 `512px` 水墨首领立绘，精致清晰）。

### 问题 6：`/idle` 设置弹窗文字粘连 &「动态场景视频」文案校准
- **位置**：`web/src/views/GameShell.vue` (L310) 与设置弹窗样式
- **现象**：`<label><span><strong>动态场景视频</strong><small>...</small></span>` 中 `<strong>` 与 `<small>` 紧贴同行无间距；且 v2.0 洞府已全面采用暗墨静图 `灵泉洞府.webp`，默认勾选「动态场景视频」容易误导玩家。
- **修复**：
  1. 给 `.settings-options label > span` 添加 `display: flex; flex-direction: column; gap: 3px;`；
  2. 同步将 `usePreferences.ts` 中 `dynamicVideo` 默认值调整为 `false`（或将小字说明改为「仅在支持动态特效的界面播放，默认使用高清水墨静图」）。

### 问题 7：「山海传音」抽屉尺寸过小，消息列表区被压扁导致看不到消息（高优）
- **位置**：`web/src/styles/mountain.css` (L88–L91, L176) 与 `web/src/components/chat/ChatRoom.vue` (L88, L181)
- **根因**：
  - `mountain.css` L88 将 `.chat-sidebar` 硬限制为 `width: min(320px, 96vw); height: min(340px, 90dvh);`，且 L91 将 `.room-scroll` 压至 `min-height: 36px`；
  - 而 `ChatRoom.vue` 内部固定头尾（标题栏 + 4 频道页签 + 连接状态 + 山门告示 + 历史提示 + 2 行输入框 + 发送栏 + 在线道友底栏）合计占用 **`305px ~ 350px`**，直接把消息滚动区挤到不足 `36px`（甚至 `0px`），配合 `@tanstack/vue-virtual` 的 `contain: strict` 导致完全看不到消息！
- **修复**：
  1. **放大 `.chat-sidebar` 尺寸并避开底部 Dock**（`web/src/styles/mountain.css` L88–L91 & L176）：
     ```css
     .chat-sidebar {
       width: min(440px, calc(100vw - 32px));
       height: min(640px, calc(100dvh - 116px));
       position: fixed;
       bottom: 84px;
       left: var(--gutter);
       z-index: 55;
     }
     .chat-sidebar .chat-room {
       display: flex;
       flex-direction: column;
       padding: 14px 16px;
       height: 100%;
       background: var(--ink-glass-strong);
       gap: 6px;
     }
     .chat-sidebar .room-scroll {
       flex: 1 1 auto;
       min-height: 220px;
       overflow: auto;
     }
     @media (max-width: 640px) {
       .chat-sidebar {
         width: calc(100vw - 24px);
         height: min(76dvh, 560px);
         bottom: 76px;
       }
       .chat-sidebar .room-scroll { min-height: 180px; }
     }
     ```
  2. **打开抽屉时强制重测虚拟列表高度**（`web/src/components/chat/ChatRoom.vue` L88）：
     ```ts
     watch(() => props.open, async open => {
       if (!open) return
       await nextTick()
       virtualizer.value.measure()
       await bottom()
       input.value?.focus()
     })
     ```
  3. **顺手统一聊天室内残留旧绿配色**（`ChatRoom.vue` L181）：将 `.room-tabs .selected`（`#2a4f3c`）、`.room-compose textarea`（`#10261e`）、`.room-new`（`#355640`）统一改为暗墨玻璃 `rgba(14, 19, 22, 0.85)` + `var(--gold-line)`，并将 `textarea` 最小高度收敛至 `44px`，让消息视口更宽敞清晰。

---

## Phase 4：本地全量校验与远程发布验收

```powershell
# 1. 前端资源契约、战斗、API 契约与构建全量验证
cd web
npm.cmd run test:assets
npm.cmd run test:combat
npm.cmd run api:check
npm.cmd run build
```

**浏览器实机走查要点**：
1. 打开 `/explore` 确认 `青石荒野.webp` 已焕新为暗墨水墨古道，点击「锁妖塔 · 试锋」无折行、进入 `/tower` 确认 `锁妖塔.webp` 水墨九层锁妖塔正常加载；
2. 触发历练战斗确认战场背景为新版暗墨 `青石荒野`，且回合三角 `▼` 不压 `"生死一瞬"`，展开「随身丹匣」完全不遮挡 `普攻 A / 逃跑 R`；
3. 触发奇遇或打开洞府器房，确认 `钱多宝` / `炎无极` 等新版水墨 NPC 清晰无锯齿、无白边；
4. 检查 `/sect` 空态对比度、`/market` 灵石与秤砣 SVG 图标、`/ranking` 底部「切磋」按钮不被遮挡、设置弹窗文字间距正常；打开左下角「山海传音」确认浮层宽高充足（`440×640`）、历史与新发消息完整清晰可见、不压底栏；
5. 本地全绿后，按 [AGENTS.md](../AGENTS.md) §4.3 发布至远程测试服务器 `wangcheng-test` 并提交脱敏 4 项验收汇报。
