# 《望尘大陆》v2.1.0 大型内容拓展与挂机封面联动执行文档（供 GPT 逐步施工）

> **用途**：本文件是《望尘大陆》**v2.1.0 内容拓展**的**直接可执行工程施工手册**，涵盖：
> 1. **6 张高阶野外历练/挂机地**（开放世界 `6 → 12`，覆盖 15~24 阶全空档）与 **6 只新野外妖兽 + 18 条新历练奇遇事件**；
> 2. **12 个挂机地动态封面切换联动**（切换挂机地时 `/idle` 主场景与 `切换挂机地` 选地弹窗实时展示并平滑切换对应暗墨水墨封面）；
> 3. **5 座新组队秘境**（`7 → 12`，配 5 位新首领 + 5 枚新秘境钥匙）与 **5 座新单人副本**（`3 → 8`，配 5 位新首领与首通飞书礼匣）；
> 4. **100 种新丹药 + 100 张配套丹方 + 20 种新炼丹材料**（丹药 `44 → 144`，丹方 `42 → 142`，全部 100 种丹药均配全独有暗墨古风图标，严守后端 3 材料校验规则）；
> 5. **157 份全新暗墨水墨素材**（已生成质检完毕并存放于 `.local/v2.1.0/`，全部 157 条 123 云盘直链已回填校验就绪，可直接交由 GPT 施工）。
>
> **前置基线**：`v2.0.1`（`334` 本地素材 / `323` CDN 映射 / `11` 仅本地视频；`13` 地区 / `3` 单人副本 / `8` 怪物 / `7` 秘境首领 / `127` 物品 / `42` 丹方）。
> **目标版本**：`v2.1.0`（**`491` 本地素材 / `480` CDN 映射 / `11` 仅本地视频**；`24` 地区 / `8` 单人副本 / `14` 怪物 / `12` 秘境首领 / `252` 物品 / `142` 丹方）。

---

## 0. 执行前硬性约束与踩坑警示

1. **禁止改动已执行的 Flyway 迁移（`V1 ~ V15`）**：本版本纯配置 + 少量后端策略与前端功能扩展，**无需新增数据库迁移脚本**。
2. **⚠️ 必改 2 处后端硬上限校验（高频踩坑点，不改必启动失败）**：
   - `server/src/main/java/com/wangchen/alchemy/AlchemyCatalog.java` 第 76 行：`recipes.size() > 64` 必须放宽至 `recipes.size() > 200`（本版本丹方由 42 增至 **142**）。
   - `server/src/main/java/com/wangchen/player/BreakthroughPills.java`：必须在 `CODES` 与 `bonus(String code, int order)` 中注册本次新增的 **6 种破境丹**，否则玩家突破时选用新破境丹会报 `400 请选择有效的破境丹药`。
3. **CDN 直链原样写入禁令**：123 云盘直链末尾含 `==.webp` / `==.png`，回填 §1.2 与 `cdnAssets.ts` 时禁止二次 `encodeURIComponent`。
4. **本地与远程测试**：按 [AGENTS.md](../AGENTS.md) §0.2 与 §4.3，先在本机通过 `mvn test` + 前端 4 项脚本全绿，再于远程测试服务器 `wangcheng-test` 容器化发布验收并脱敏汇报 4 项结果。

---

## Phase 1：同步 157 份新素材、更新 `cdnAssets.ts` 与 `assets.test.mjs`

### 1.1 拷贝本地回退源（必做）

```powershell
foreach ($sub in 'scenes', 'actors', 'icons') {
    Copy-Item -Path ".\.local\v2.1.0\$sub\*" -Destination ".\web\public\assets\$sub\" -Force
}
(Get-ChildItem .\web\public\assets -Recurse -File).Count
```

核验结果：文件总数必须精确等于 **`491`**（`scenes=45`、`actors=47`、`npcs=6`、`icons=318`、`vfx=64`、`video=11`）。

### 1.2 v2.1.0 全量 157 条 123 云盘 CDN 映射表（`assets.test.mjs` 权威清单 · 已全绿校验）

> ⚠️ **格式约束**：下表严格沿用 `| \`key\` | \`https://...\` |` 格式，供 `web/scripts/assets.test.mjs` 自动解析校验；全部 157 条链接原样追加至 `web/src/utils/cdnAssets.ts` 末尾（使 `CDN_ASSETS` 由 `323` 升至 **`480`**）。

| 素材键（`web/public/assets/` 相对路径） | 123 云盘 CDN 直链 | 变更类型 |
| --- | --- | --- |
| `scenes/五行天阵.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzyvn9duk9nklDIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/仙骨镇魂塔.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqsordsa6ng2dDIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/太乙瑶台.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cntv1upojshDIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/太初圣庭.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfuzli8f3a2b3DIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/寒渊镜谷.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usw8tl0a9nmg9DIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/幽冥骨海.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfuzmkpf3bhbsDIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/幽篁幻境.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p7rz5f0x1srDIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/星河秘藏.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2nx3rkunaktfDIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/星陨古域.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usw8u3ba9o1yfDIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/淬雷剑崖.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cnta3upn0saDIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/灵脉深窟.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p7qztf0wyuhDIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/焚云赤岳.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzyvmr1uk81ioDIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/玄冰玄宫.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sygsgpcac2ujlDIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/血煞魔坛.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q78d73bexwtukDIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/鸿蒙初境.webp` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sygselpac13fzDIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `scenes/鸿蒙问道台.webp` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqsoqv6a6m5heDIQwAqF0DGxPDIUvAF==.webp` | 新增文件 + CDN |
| `actors/五行镇阵圣灵.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usw8e1ya8tbc0DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `actors/冰晶雪魅.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2nwj2vumc0f5DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `actors/噬灵石王.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sygrspfab62zwDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `actors/太初圣帝法身.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q78cjmdex0v45DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `actors/幻竹妖皇.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p76dhf007zfDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `actors/幽冥骨龙.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q78ck6nex10rrDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `actors/星河守藏古神.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cnbqguotxy6DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `actors/玄冰寒尊.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqso9ada5sj63DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `actors/玄冰巨熊.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p77eff0289eDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `actors/血煞魔君.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sygrt7rab7z85DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `actors/赤岳火灵.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqso7pka5pn2yDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `actors/镇魂古仙尸.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfuynvsf2gfqjDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `actors/陨星石魔.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2nwlx2umgdrkDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `actors/雷劫剑傀.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2nwkmiumexubDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `actors/鸿蒙守道者.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sygrs73ab5mtnDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `actors/鸿蒙灵兽.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q78cijmewy73uDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/两仪归真丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfuz4h7f2rlsgDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/九叶仙参.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sygryxaabirwmDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/九霄灵泉丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2nwspcumrvexDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/乾坤养元丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usw8ktta96cqzDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/五行阵印.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqsom83a6d1x7DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/修罗弑天丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usw8pfsa9f7o6DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/八卦玄盾丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzyv7onujf6qrDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/冥火狂暴丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cnjbrup6ekyDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/冥火鬼莲.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q78cqpsexdo1nDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/冰火济世丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p77wxf03bhiDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/冰玉幽兰.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cncwouov1ciDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/冰魄回灵丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfuyourf2hfhiDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/凤凰涅槃丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqsoawaa5v800DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/剑意淬体丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2nws1pumqtmzDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/厚土固元丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p7cltf0cjfxDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/古炉余烬.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q78cltpex4y50DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/墨玉星芝.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzyve09ujrzg6DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/大乘渡劫丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cndhiuow9adDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/大乘登阶丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p78fhf04s8uDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/大乘造化丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q78cl8xex3i5sDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/太乙归元丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sygs3lgabrwtgDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/太乙混元丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q78cv04exl5dtDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/太乙玄光丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2nwxxyun0m4uDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/太乙玉髓.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfuzcepf30kj9DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/太乙诛邪丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usw8oxma9ezyxDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/太乙金身丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p7hr3f0mp3oDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/太乙长生丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzyvi5jujzkimDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/太初圣诏.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cnm8aupbspeDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/太初极道丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzyvglsujwq23DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/太初混元仙丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p7g84f0jfolDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/太初源晶.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzyvh47ujxcchDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/太初长生茶.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cnmtbupcn9pDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/太极双元丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p7h8vf0lp6dDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/太极无极丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cnne6upddzuDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/寒渊镜晶.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p79i8f065ujDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/幽冥骨精.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfuzf1if330cnDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/庚金裂空丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p78yyf05bf1DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/御风逐电丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2nwzq2un3alyDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/日月同辉丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p7fpjf0ijtvDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/星河星匙.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q78cvkxexm772DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/星河灵珠.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sygs43rabsbcqDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/星盘星尘.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfuzdakf31c9wDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/星辰凝神丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p7i9of0n5c7DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/星露返元丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2nwyioun1wthDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/朱砂灵砂.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqsootha6im2xDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/朱雀浴血丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cnqxfupja49DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/沧溟归灵丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2nwmjkumhmo2DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/沸血狂攻散.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sygruslabaw19DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/活血散.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqsoeixa62f2fDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/流云踏雪丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p7dmuf0egy0DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/清心聚气散.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cnl29up923bDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/灵光护盾散.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cniqnup5u0xDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/灵泉拓脉丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqsofkga64ec1DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/炼虚固本丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q78cq78exc3miDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/炼虚破障丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usw8kbga95jhzDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/炽焰灵草.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqsoadsa5up2qDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/烈阳淬刃丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzyvdhxujq1v1DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/焚云朱果.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usw8fn8a8we37DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/焚天剑意丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzyv8q8ujh6mkDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/玄元归春丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cnp6gupgmjfDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/玄冰凝壁丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sygs4meabt2roDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/玄冰宫钥.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p7irvf0ojzhDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/玄武重甲丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usw8pz4a9gbckDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/玄甲筑体丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqsomqia6ecacDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/玄石铁壁丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2nwz3eun29fvDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/玄雷护脉丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q78cw3eexn1bpDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/玉露回生丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q78cwlqexo43bDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/真仙引道丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usw8riua9jbg8DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/真仙蜕凡丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cnqcfupi0bzDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/碧水凝灵丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usw8ekja8u5p1DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/碧玉仙露茶.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sygrtq3ab8fnxDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/磐石镇岳丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqsog3ra65hw1DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/筑基凝液丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2nx1goun6rx4DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/紫微聚星丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usw8skha9lx3zDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/紫金圣盾丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfuzijbf37qb7DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/紫霄破阵丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usw8t2na9m3tuDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/红莲止伤丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p7a0jf07gcgDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/结丹聚华丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q78cpmnexbsefDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/苍岩不破丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q78ckpjex29k9DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/虎啸破甲丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sygrye7abh4dqDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/虚月银露.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cnojvupfohbDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/虚空瞬影丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzyvio1uk0g87DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/血煞怒战丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqson93a6fxg0DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/血煞魔令.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzyvj6guk1vl3DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/赤参续命丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sygru94ab93eiDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/赤岳玄核.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfuypmdf2igqiDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/赤炎焚脉丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzyv87oujgpckDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/赤焰斩岳丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usw8f3pa8vgi0DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/轻身行风散.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sygs0z7abm932DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/还魂续命散.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2nwnv1umjzepDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/追星赶月丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p7p05f0ta1nDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/避雷清心散.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqso9u7a5tlhyDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/金丹培元丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usw8jsua946t8DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/金仙淬道丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p7d4ff0dt1yDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/金仙证道丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cni5qup4shcDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/金刚镇海丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfuz3jwf2qll5DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/金纹道果.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzyvcz3ujp0ewDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/铁皮护身散.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cnnyyupesrtDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/锐锋散.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q78csvzexhu1fDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/锻体壮骨丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2nwn84umitf1DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/阴阳调和散.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p7ja5f0p663DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/陨星玄铁.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzyvk75uk3m35DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/雪髓灵根.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sygs5fjabucneDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/青玉灵罩丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cnkhjup88ekDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/青红双莲丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q78cr86exe01tDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/青莲悟道香.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfuz6adf2tj1uDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/青莲蕴灵丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cnjwmup7eytDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/青锋聚力丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sygrzydabk1p0DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/青露养血丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sygs0gtabl7t6DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/青风逐影丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p7e67f0f7txDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/静心聚灵香.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqsof18a63yr2DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/风灵洗足丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfuyqihf2jrgfDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/鸿蒙不灭丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzyvab9ujk860DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/鸿蒙启慧香.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0n000dlnm5usw8i9na91sebDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/鸿蒙戮仙丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cngf4up1w8oDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/鸿蒙无垢丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqsoe0ia61balDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/鸿蒙灵苔.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0l000dlnm5t8p7b15f09q33DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/鸿蒙缩地丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cngzwup22v9DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/鸿蒙造化露.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0m000dlnm5s8cnhkwup3ibsDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/鸿蒙道源丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0l000dlnm5q78cnijex7bruDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/鸿蒙镇劫丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0m000dlnm5qzyvcfoujokm7DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/鹤羽凌空丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ynf1no03t0n000dlnm5rqsobxha5x2rzDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/龙凤双修丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/ymjew503t0m000dlnm5u2nwta7ums4reDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/龙血复原丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0l000dlnm5rfuz5bbf2sud5DIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |
| `icons/龙鳞镇界丹.png` | `https://1636471.cdn.123clouddisk.com/1636471/yk6baz03t0n000dlnm5sygrzfxabj1gmDIQwAqF0DGxPDIUvAF==.png` | 新增文件 + CDN |

### 1.3 同步更新 `web/scripts/assets.test.mjs`

1. 额外读取本文件 `../../docs/V210_CONTENT_EXPANSION_EXECUTION_GUIDE.md` 提取 `v210Mappings`（`157` 条），并入 `mappings` 与 `allFiles`；
2. 更新精确计数断言：
   - `v210Mappings.length === 157`
   - `expectedCdn.size === 480`、`assets.CDN_TO_LOCAL_KEY.size === 480`
   - `inventory.length === 491`
   - `counts` 断言：`{ icons: 318, actors: 47, vfx: 64, npcs: 6, scenes: 45 }`
   - `localScenes` 维持 `[]`，`localOnly.length === 11`（仅 11 个视频）。

---

## Phase 2：后端 2 处必要代码适配

### 2.1 `server/src/main/java/com/wangchen/alchemy/AlchemyCatalog.java`（第 76 行）

将丹方数量上限由 `64` 调整为 `200`：

```java
if (recipes.size() < 4 || recipes.size() > 200) throw new IllegalStateException("丹方数量须为 4 至 200 种");
```

*(同步检查 `server/src/test/java/com/wangchen/alchemy/` 下单测中是否硬编码断言 `42` 或 `<= 64`，一并更新为 `142` / `<= 200`。)*

### 2.2 `server/src/main/java/com/wangchen/player/BreakthroughPills.java`

将 6 种新增破境丹注册至 `CODES` 与 `bonus(String code, int order)`：

```java
public static final List<String> CODES = List.of(
        "elixir_breakthrough", "elixir_bt_zhuji", "elixir_bt_jindan",
        "elixir_yuanying", "elixir_huashen", "elixir_dujie", "elixir_bt_lianxu",
        "elixir_breakthrough_supreme", "elixir_dujie_ascend", "elixir_bt_dacheng",
        "elixir_bt_zhenxian", "elixir_feisheng_supreme", "elixir_bt_jinxian");

public static BigDecimal bonus(String code, int order) {
    return new BigDecimal(switch (code(code)) {
        case "elixir_breakthrough" -> order <= 6 ? "0.20" : order <= 9 ? "0.10" : "0";
        case "elixir_bt_zhuji" -> order <= 6 ? "0.22" : order <= 8 ? "0.10" : "0";
        case "elixir_bt_jindan" -> order <= 9 ? "0.24" : order <= 12 ? "0.12" : "0";
        case "elixir_yuanying" -> order <= 9 ? "0.22" : order <= 12 ? "0.10" : "0";
        case "elixir_huashen" -> order <= 12 ? "0.20" : order <= 15 ? "0.10" : "0";
        case "elixir_dujie" -> order <= 15 ? "0.25" : order <= 20 ? "0.10" : "0";
        case "elixir_bt_lianxu" -> order <= 16 ? "0.26" : order <= 20 ? "0.12" : "0";
        case "elixir_breakthrough_supreme" -> order <= 15 ? "0.30" : order <= 20 ? "0.18" : "0.08";
        case "elixir_dujie_ascend" -> order <= 20 ? "0.24" : "0.12";
        case "elixir_bt_dacheng" -> order <= 20 ? "0.26" : "0.14";
        case "elixir_bt_zhenxian" -> order <= 22 ? "0.28" : "0.18";
        case "elixir_feisheng_supreme" -> "0.28";
        case "elixir_bt_jinxian" -> "0.30";
        default -> throw new IllegalStateException("未配置破境丹加成");
    });
}
```

*(同步检查 `BreakthroughPillsTest.java` 与前端 `web/src/utils/breakthroughPills.ts` 是否存在硬编码破境丹列表，确保前后端一致。)*

---

## Phase 3：全量静态游戏配置追加（全部 JSON 已通过 Java 规则交叉校验）

> **施工顺序**：严格按 **`items.json` → `recipes.json` → `regions.json` → `monsters.json` → `bosses.json` → `solo_dungeons.json` → `events.json`** 顺序追加，确保 `GameDataRegistry` 与 `AlchemyCatalog` 启动校验一次全绿。

### 3.1 `server/src/main/resources/game-data/items.json` — 末尾追加 125 件物品（`127 → 252`）

含 **5 枚新秘境钥匙 + 20 种新炼丹材料 + 100 种新丹药**（已逐项校验 `useEffect`、`usableInBattle`、`usableInRaid`、`requiredRealmOrder` 与图标文件名）：

```json
[
  {
    "code": "token_key_frost_palace",
    "name": "玄冰宫钥",
    "rarity": "RARE",
    "icon": "玄冰宫钥.png",
    "description": "开启「玄冰玄宫」秘境冰封阵门所需的寒玉古钥。",
    "category": "TOKEN",
    "usableInBattle": false
  },
  {
    "code": "token_key_blood_altar",
    "name": "血煞魔令",
    "rarity": "EPIC",
    "icon": "血煞魔令.png",
    "description": "开启「血煞魔坛」秘境血阵所需的古魔令牌。",
    "category": "TOKEN",
    "usableInBattle": false
  },
  {
    "code": "token_key_five_elements",
    "name": "五行阵印",
    "rarity": "EPIC",
    "icon": "五行阵印.png",
    "description": "开启「五行天阵」秘境所需的青铜八卦阵印。",
    "category": "TOKEN",
    "usableInBattle": false
  },
  {
    "code": "token_key_star_vault",
    "name": "星河星匙",
    "rarity": "LEGENDARY",
    "icon": "星河星匙.png",
    "description": "开启「星河秘藏」秘境所需的天枢星环古匙。",
    "category": "TOKEN",
    "usableInBattle": false
  },
  {
    "code": "token_key_taichu_court",
    "name": "太初圣诏",
    "rarity": "LEGENDARY",
    "icon": "太初圣诏.png",
    "description": "开启「太初圣庭」终极秘境所需的太初玉诏。",
    "category": "TOKEN",
    "usableInBattle": false
  },
  {
    "code": "mat_frost_mirror_crystal",
    "name": "寒渊镜晶",
    "rarity": "RARE",
    "icon": "寒渊镜晶.png",
    "description": "凝结于寒渊镜湖底部的极寒灵晶，炼制冰系与高阶防御丹药的良材。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_ice_jade_orchid",
    "name": "冰玉幽兰",
    "rarity": "RARE",
    "icon": "冰玉幽兰.png",
    "description": "绽放于玄冰绝壁的灵兰，蕴含精纯清心回灵之气。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_snow_marrow_root",
    "name": "雪髓灵根",
    "rarity": "RARE",
    "icon": "雪髓灵根.png",
    "description": "深埋冰川千年的灵参根茎，大补元气与筋骨。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_nether_bone_essence",
    "name": "幽冥骨精",
    "rarity": "EPIC",
    "icon": "幽冥骨精.png",
    "description": "取自幽冥骨海古兽骸骨的精粹，可炼制破军与狂暴灵丹。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_ghost_fire_lotus",
    "name": "冥火鬼莲",
    "rarity": "EPIC",
    "icon": "冥火鬼莲.png",
    "description": "生于冥渊寒雾中的幽青灵莲，炼制还魂与避劫丹药的核心药引。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_burning_cloud_fruit",
    "name": "焚云朱果",
    "rarity": "EPIC",
    "icon": "焚云朱果.png",
    "description": "汲取焚云赤岳霞火结成的赤红灵果，蕴含磅礴气血生机。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_crimson_basalt_core",
    "name": "赤岳玄核",
    "rarity": "EPIC",
    "icon": "赤岳玄核.png",
    "description": "赤岳火山深处凝成的赤焰岩核，可大幅激化丹火攻伐之力。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_scorching_grass",
    "name": "炽焰灵草",
    "rarity": "UNCOMMON",
    "icon": "炽焰灵草.png",
    "description": "生于炎脉岩缝的火行灵草，常用于调和丹方阳气。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_ancient_furnace_ember",
    "name": "古炉余烬",
    "rarity": "RARE",
    "icon": "古炉余烬.png",
    "description": "上古丹宗遗炉中的不灭灵炭，能显著稳固丹药火候。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_cinnabar_spirit_sand",
    "name": "朱砂灵砂",
    "rarity": "UNCOMMON",
    "icon": "朱砂灵砂.png",
    "description": "蕴含阳煞灵气的天然赤砂，炼制淬锋与护心丹药常用辅材。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_starfall_iron",
    "name": "陨星玄铁",
    "rarity": "EPIC",
    "icon": "陨星玄铁.png",
    "description": "星陨古域天外陨石析出的玄铁精砂，淬体护盾丹方珍材。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_void_moon_dew",
    "name": "虚月银露",
    "rarity": "EPIC",
    "icon": "虚月银露.png",
    "description": "凝聚星穹月华的太阴银露，调和双回与身法灵丹的圣水。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_astral_dust",
    "name": "星盘星尘",
    "rarity": "EPIC",
    "icon": "星盘星尘.png",
    "description": "洒落于星河秘藏的细碎星尘，蕴含悟道与星遁法则。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_star_jade_mushroom",
    "name": "墨玉星芝",
    "rarity": "RARE",
    "icon": "墨玉星芝.png",
    "description": "吸收星辉生长的墨玉灵芝，延寿增元的稀世灵菌。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_nebula_pearl",
    "name": "星河灵珠",
    "rarity": "LEGENDARY",
    "icon": "星河灵珠.png",
    "description": "星河秘藏深处孕育的星辰灵珠，大乘至真仙高阶丹药主材。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_taiyi_jade_marrow",
    "name": "太乙玉髓",
    "rarity": "LEGENDARY",
    "icon": "太乙玉髓.png",
    "description": "太乙瑶台灵泉千年凝结的碧玉灵髓，洗筋伐髓至宝。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_nine_petal_ginseng",
    "name": "九叶仙参",
    "rarity": "LEGENDARY",
    "icon": "九叶仙参.png",
    "description": "生长于仙界瑶台的九叶神参，生死人肉白骨的仙家灵药。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_primordial_moss",
    "name": "鸿蒙灵苔",
    "rarity": "LEGENDARY",
    "icon": "鸿蒙灵苔.png",
    "description": "鸿蒙初境太初道石上生长的灵苔，蕴含先天混沌生机。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_golden_dao_fruit",
    "name": "金纹道果",
    "rarity": "LEGENDARY",
    "icon": "金纹道果.png",
    "description": "历经万载灵气孕育的金纹道果，真仙金仙破境淬道主材。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "mat_taichu_origin_crystal",
    "name": "太初源晶",
    "rarity": "LEGENDARY",
    "icon": "太初源晶.png",
    "description": "鸿蒙初开遗留的太初道源结晶，炼制飞升仙丹的终极灵材。",
    "category": "MATERIAL",
    "usableInBattle": false
  },
  {
    "code": "elixir_hp_v2_01",
    "name": "活血散",
    "category": "ELIXIR",
    "rarity": "COMMON",
    "icon": "活血散.png",
    "description": "恢复 90 点气血与最大气血 22%，每场最多 3 颗。",
    "usableInBattle": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 1,
    "useEffect": {
      "type": "HEAL",
      "flatAmount": 90,
      "maxHpRatio": 0.22
    }
  },
  {
    "code": "elixir_hp_v2_02",
    "name": "青露养血丹",
    "category": "ELIXIR",
    "rarity": "COMMON",
    "icon": "青露养血丹.png",
    "description": "恢复 180 点气血与最大气血 25%，每场最多 3 颗。",
    "usableInBattle": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 3,
    "useEffect": {
      "type": "HEAL",
      "flatAmount": 180,
      "maxHpRatio": 0.25
    }
  },
  {
    "code": "elixir_hp_v2_03",
    "name": "红莲止伤丹",
    "category": "ELIXIR",
    "rarity": "UNCOMMON",
    "icon": "红莲止伤丹.png",
    "description": "恢复 360 点气血与最大气血 28%，每场最多 3 颗。",
    "usableInBattle": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 5,
    "useEffect": {
      "type": "HEAL",
      "flatAmount": 360,
      "maxHpRatio": 0.28
    }
  },
  {
    "code": "elixir_hp_v2_04",
    "name": "赤参续命丹",
    "category": "ELIXIR",
    "rarity": "RARE",
    "icon": "赤参续命丹.png",
    "description": "恢复 720 点气血与最大气血 32%，每场最多 3 颗。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 8,
    "useEffect": {
      "type": "HEAL",
      "flatAmount": 720,
      "maxHpRatio": 0.32
    }
  },
  {
    "code": "elixir_hp_v2_05",
    "name": "玉露回生丹",
    "category": "ELIXIR",
    "rarity": "RARE",
    "icon": "玉露回生丹.png",
    "description": "恢复 1400 点气血与最大气血 36%，每场最多 3 颗。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 11,
    "useEffect": {
      "type": "HEAL",
      "flatAmount": 1400,
      "maxHpRatio": 0.36
    }
  },
  {
    "code": "elixir_hp_v2_06",
    "name": "龙血复原丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "龙血复原丹.png",
    "description": "恢复 2800 点气血与最大气血 42%，每场最多 3 颗。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 14,
    "useEffect": {
      "type": "HEAL",
      "flatAmount": 2800,
      "maxHpRatio": 0.42
    }
  },
  {
    "code": "elixir_hp_v2_07",
    "name": "朱雀浴血丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "朱雀浴血丹.png",
    "description": "恢复 5200 点气血与最大气血 48%，每场最多 3 颗。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 16,
    "useEffect": {
      "type": "HEAL",
      "flatAmount": 5200,
      "maxHpRatio": 0.48
    }
  },
  {
    "code": "elixir_hp_v2_08",
    "name": "玄元归春丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "玄元归春丹.png",
    "description": "恢复 9500 点气血与最大气血 55%，每场最多 3 颗。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 19,
    "useEffect": {
      "type": "HEAL",
      "flatAmount": 9500,
      "maxHpRatio": 0.55
    }
  },
  {
    "code": "elixir_hp_v2_09",
    "name": "太乙长生丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "太乙长生丹.png",
    "description": "恢复 16000 点气血与最大气血 65%，每场最多 3 颗。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 21,
    "useEffect": {
      "type": "HEAL",
      "flatAmount": 16000,
      "maxHpRatio": 0.65
    }
  },
  {
    "code": "elixir_hp_v2_10",
    "name": "鸿蒙不灭丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "鸿蒙不灭丹.png",
    "description": "恢复 28000 点气血与最大气血 78%，每场最多 3 颗。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 23,
    "useEffect": {
      "type": "HEAL",
      "flatAmount": 28000,
      "maxHpRatio": 0.78
    }
  },
  {
    "code": "elixir_mp_v2_01",
    "name": "清心聚气散",
    "category": "ELIXIR",
    "rarity": "COMMON",
    "icon": "清心聚气散.png",
    "description": "恢复 55 点灵力与最大灵力 22%，每场最多 3 颗。",
    "usableInBattle": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 1,
    "useEffect": {
      "type": "RESTORE_MP",
      "flatAmount": 55,
      "maxMpRatio": 0.22
    }
  },
  {
    "code": "elixir_mp_v2_02",
    "name": "碧水凝灵丹",
    "category": "ELIXIR",
    "rarity": "COMMON",
    "icon": "碧水凝灵丹.png",
    "description": "恢复 110 点灵力与最大灵力 25%，每场最多 3 颗。",
    "usableInBattle": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 3,
    "useEffect": {
      "type": "RESTORE_MP",
      "flatAmount": 110,
      "maxMpRatio": 0.25
    }
  },
  {
    "code": "elixir_mp_v2_03",
    "name": "青莲蕴灵丹",
    "category": "ELIXIR",
    "rarity": "UNCOMMON",
    "icon": "青莲蕴灵丹.png",
    "description": "恢复 220 点灵力与最大灵力 28%，每场最多 3 颗。",
    "usableInBattle": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 5,
    "useEffect": {
      "type": "RESTORE_MP",
      "flatAmount": 220,
      "maxMpRatio": 0.28
    }
  },
  {
    "code": "elixir_mp_v2_04",
    "name": "星露返元丹",
    "category": "ELIXIR",
    "rarity": "RARE",
    "icon": "星露返元丹.png",
    "description": "恢复 420 点灵力与最大灵力 32%，每场最多 3 颗。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 8,
    "useEffect": {
      "type": "RESTORE_MP",
      "flatAmount": 420,
      "maxMpRatio": 0.32
    }
  },
  {
    "code": "elixir_mp_v2_05",
    "name": "冰魄回灵丹",
    "category": "ELIXIR",
    "rarity": "RARE",
    "icon": "冰魄回灵丹.png",
    "description": "恢复 800 点灵力与最大灵力 36%，每场最多 3 颗。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 11,
    "useEffect": {
      "type": "RESTORE_MP",
      "flatAmount": 800,
      "maxMpRatio": 0.36
    }
  },
  {
    "code": "elixir_mp_v2_06",
    "name": "沧溟归灵丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "沧溟归灵丹.png",
    "description": "恢复 1500 点灵力与最大灵力 42%，每场最多 3 颗。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 14,
    "useEffect": {
      "type": "RESTORE_MP",
      "flatAmount": 1500,
      "maxMpRatio": 0.42
    }
  },
  {
    "code": "elixir_mp_v2_07",
    "name": "紫微聚星丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "紫微聚星丹.png",
    "description": "恢复 2600 点灵力与最大灵力 48%，每场最多 3 颗。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 16,
    "useEffect": {
      "type": "RESTORE_MP",
      "flatAmount": 2600,
      "maxMpRatio": 0.48
    }
  },
  {
    "code": "elixir_mp_v2_08",
    "name": "九霄灵泉丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "九霄灵泉丹.png",
    "description": "恢复 4500 点灵力与最大灵力 55%，每场最多 3 颗。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 19,
    "useEffect": {
      "type": "RESTORE_MP",
      "flatAmount": 4500,
      "maxMpRatio": 0.55
    }
  },
  {
    "code": "elixir_mp_v2_09",
    "name": "太乙归元丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "太乙归元丹.png",
    "description": "恢复 7800 点灵力与最大灵力 65%，每场最多 3 颗。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 21,
    "useEffect": {
      "type": "RESTORE_MP",
      "flatAmount": 7800,
      "maxMpRatio": 0.65
    }
  },
  {
    "code": "elixir_mp_v2_10",
    "name": "鸿蒙道源丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "鸿蒙道源丹.png",
    "description": "恢复 13000 点灵力与最大灵力 78%，每场最多 3 颗。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 23,
    "useEffect": {
      "type": "RESTORE_MP",
      "flatAmount": 13000,
      "maxMpRatio": 0.78
    }
  },
  {
    "code": "elixir_dual_v2_01",
    "name": "阴阳调和散",
    "category": "ELIXIR",
    "rarity": "COMMON",
    "icon": "阴阳调和散.png",
    "description": "同时恢复 100 气血（+16%）与 65 灵力（+16%）。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 2,
    "useEffect": {
      "type": "DUAL_RECOVERY",
      "flatHp": 100,
      "maxHpRatio": 0.16,
      "flatMp": 65,
      "maxMpRatio": 0.16
    }
  },
  {
    "code": "elixir_dual_v2_02",
    "name": "太极双元丹",
    "category": "ELIXIR",
    "rarity": "UNCOMMON",
    "icon": "太极双元丹.png",
    "description": "同时恢复 210 气血（+19%）与 130 灵力（+19%）。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 4,
    "useEffect": {
      "type": "DUAL_RECOVERY",
      "flatHp": 210,
      "maxHpRatio": 0.19,
      "flatMp": 130,
      "maxMpRatio": 0.19
    }
  },
  {
    "code": "elixir_dual_v2_03",
    "name": "青红双莲丹",
    "category": "ELIXIR",
    "rarity": "UNCOMMON",
    "icon": "青红双莲丹.png",
    "description": "同时恢复 420 气血（+22%）与 260 灵力（+22%）。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 6,
    "useEffect": {
      "type": "DUAL_RECOVERY",
      "flatHp": 420,
      "maxHpRatio": 0.22,
      "flatMp": 260,
      "maxMpRatio": 0.22
    }
  },
  {
    "code": "elixir_dual_v2_04",
    "name": "乾坤养元丹",
    "category": "ELIXIR",
    "rarity": "RARE",
    "icon": "乾坤养元丹.png",
    "description": "同时恢复 850 气血（+26%）与 520 灵力（+26%）。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 9,
    "useEffect": {
      "type": "DUAL_RECOVERY",
      "flatHp": 850,
      "maxHpRatio": 0.26,
      "flatMp": 520,
      "maxMpRatio": 0.26
    }
  },
  {
    "code": "elixir_dual_v2_05",
    "name": "日月同辉丹",
    "category": "ELIXIR",
    "rarity": "RARE",
    "icon": "日月同辉丹.png",
    "description": "同时恢复 1650 气血（+30%）与 980 灵力（+30%）。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 12,
    "useEffect": {
      "type": "DUAL_RECOVERY",
      "flatHp": 1650,
      "maxHpRatio": 0.3,
      "flatMp": 980,
      "maxMpRatio": 0.3
    }
  },
  {
    "code": "elixir_dual_v2_06",
    "name": "龙凤双修丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "龙凤双修丹.png",
    "description": "同时恢复 3200 气血（+35%）与 1850 灵力（+35%）。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 15,
    "useEffect": {
      "type": "DUAL_RECOVERY",
      "flatHp": 3200,
      "maxHpRatio": 0.35,
      "flatMp": 1850,
      "maxMpRatio": 0.35
    }
  },
  {
    "code": "elixir_dual_v2_07",
    "name": "冰火济世丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "冰火济世丹.png",
    "description": "同时恢复 5800 气血（+40%）与 3200 灵力（+40%）。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 17,
    "useEffect": {
      "type": "DUAL_RECOVERY",
      "flatHp": 5800,
      "maxHpRatio": 0.4,
      "flatMp": 3200,
      "maxMpRatio": 0.4
    }
  },
  {
    "code": "elixir_dual_v2_08",
    "name": "两仪归真丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "两仪归真丹.png",
    "description": "同时恢复 10200 气血（+46%）与 5400 灵力（+46%）。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 19,
    "useEffect": {
      "type": "DUAL_RECOVERY",
      "flatHp": 10200,
      "maxHpRatio": 0.46,
      "flatMp": 5400,
      "maxMpRatio": 0.46
    }
  },
  {
    "code": "elixir_dual_v2_09",
    "name": "太乙混元丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "太乙混元丹.png",
    "description": "同时恢复 17500 气血（+54%）与 9000 灵力（+54%）。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 21,
    "useEffect": {
      "type": "DUAL_RECOVERY",
      "flatHp": 17500,
      "maxHpRatio": 0.54,
      "flatMp": 9000,
      "maxMpRatio": 0.54
    }
  },
  {
    "code": "elixir_dual_v2_10",
    "name": "鸿蒙造化露",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "鸿蒙造化露.png",
    "description": "同时恢复 30000 气血（+65%）与 15000 灵力（+65%）。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 3,
    "combatCooldown": 1,
    "requiredRealmOrder": 23,
    "useEffect": {
      "type": "DUAL_RECOVERY",
      "flatHp": 30000,
      "maxHpRatio": 0.65,
      "flatMp": 15000,
      "maxMpRatio": 0.65
    }
  },
  {
    "code": "elixir_atk_v2_01",
    "name": "锐锋散",
    "category": "ELIXIR",
    "rarity": "COMMON",
    "icon": "锐锋散.png",
    "description": "战斗中攻击提升 14%，持续 2 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 1,
    "useEffect": {
      "type": "ATTACK_BUFF",
      "value": 0.14,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_atk_v2_02",
    "name": "青锋聚力丹",
    "category": "ELIXIR",
    "rarity": "COMMON",
    "icon": "青锋聚力丹.png",
    "description": "战斗中攻击提升 18%，持续 2 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 3,
    "useEffect": {
      "type": "ATTACK_BUFF",
      "value": 0.18,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_atk_v2_03",
    "name": "烈阳淬刃丹",
    "category": "ELIXIR",
    "rarity": "UNCOMMON",
    "icon": "烈阳淬刃丹.png",
    "description": "战斗中攻击提升 22%，持续 2 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 6,
    "useEffect": {
      "type": "ATTACK_BUFF",
      "value": 0.22,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_atk_v2_04",
    "name": "虎啸破甲丹",
    "category": "ELIXIR",
    "rarity": "RARE",
    "icon": "虎啸破甲丹.png",
    "description": "战斗中攻击提升 26%，持续 2 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 9,
    "useEffect": {
      "type": "ATTACK_BUFF",
      "value": 0.26,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_atk_v2_05",
    "name": "赤焰斩岳丹",
    "category": "ELIXIR",
    "rarity": "RARE",
    "icon": "赤焰斩岳丹.png",
    "description": "战斗中攻击提升 30%，持续 3 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 12,
    "useEffect": {
      "type": "ATTACK_BUFF",
      "value": 0.3,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_atk_v2_06",
    "name": "庚金裂空丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "庚金裂空丹.png",
    "description": "战斗中攻击提升 34%，持续 3 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 15,
    "useEffect": {
      "type": "ATTACK_BUFF",
      "value": 0.34,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_atk_v2_07",
    "name": "焚天剑意丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "焚天剑意丹.png",
    "description": "战斗中攻击提升 38%，持续 3 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 17,
    "useEffect": {
      "type": "ATTACK_BUFF",
      "value": 0.38,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_atk_v2_08",
    "name": "紫霄破阵丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "紫霄破阵丹.png",
    "description": "战斗中攻击提升 42%，持续 3 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 19,
    "useEffect": {
      "type": "ATTACK_BUFF",
      "value": 0.42,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_atk_v2_09",
    "name": "太乙诛邪丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "太乙诛邪丹.png",
    "description": "战斗中攻击提升 48%，持续 3 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 21,
    "useEffect": {
      "type": "ATTACK_BUFF",
      "value": 0.48,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_atk_v2_10",
    "name": "鸿蒙戮仙丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "鸿蒙戮仙丹.png",
    "description": "战斗中攻击提升 55%，持续 3 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 23,
    "useEffect": {
      "type": "ATTACK_BUFF",
      "value": 0.55,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_def_v2_01",
    "name": "铁皮护身散",
    "category": "ELIXIR",
    "rarity": "COMMON",
    "icon": "铁皮护身散.png",
    "description": "战斗中受到伤害降低 20%，持续 2 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 2,
    "useEffect": {
      "type": "DEFENSE_BUFF",
      "damageReduction": 0.2,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_def_v2_02",
    "name": "厚土固元丹",
    "category": "ELIXIR",
    "rarity": "UNCOMMON",
    "icon": "厚土固元丹.png",
    "description": "战斗中受到伤害降低 24%，持续 2 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 4,
    "useEffect": {
      "type": "DEFENSE_BUFF",
      "damageReduction": 0.24,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_def_v2_03",
    "name": "玄石铁壁丹",
    "category": "ELIXIR",
    "rarity": "UNCOMMON",
    "icon": "玄石铁壁丹.png",
    "description": "战斗中受到伤害降低 28%，持续 2 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 7,
    "useEffect": {
      "type": "DEFENSE_BUFF",
      "damageReduction": 0.28,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_def_v2_04",
    "name": "磐石镇岳丹",
    "category": "ELIXIR",
    "rarity": "RARE",
    "icon": "磐石镇岳丹.png",
    "description": "战斗中受到伤害降低 32%，持续 3 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 10,
    "useEffect": {
      "type": "DEFENSE_BUFF",
      "damageReduction": 0.32,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_def_v2_05",
    "name": "玄武重甲丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "玄武重甲丹.png",
    "description": "战斗中受到伤害降低 36%，持续 3 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 14,
    "useEffect": {
      "type": "DEFENSE_BUFF",
      "damageReduction": 0.36,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_def_v2_06",
    "name": "苍岩不破丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "苍岩不破丹.png",
    "description": "战斗中受到伤害降低 40%，持续 3 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 17,
    "useEffect": {
      "type": "DEFENSE_BUFF",
      "damageReduction": 0.4,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_def_v2_07",
    "name": "金刚镇海丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "金刚镇海丹.png",
    "description": "战斗中受到伤害降低 45%，持续 3 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 20,
    "useEffect": {
      "type": "DEFENSE_BUFF",
      "damageReduction": 0.45,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_def_v2_08",
    "name": "太乙金身丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "太乙金身丹.png",
    "description": "战斗中受到伤害降低 50%，持续 3 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 22,
    "useEffect": {
      "type": "DEFENSE_BUFF",
      "damageReduction": 0.5,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_spd_v2_01",
    "name": "轻身行风散",
    "category": "ELIXIR",
    "rarity": "COMMON",
    "icon": "轻身行风散.png",
    "description": "战斗中身法提升 22%，抢占先手，持续 2 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 2,
    "useEffect": {
      "type": "SPD_BUFF",
      "spdBonusRatio": 0.22,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_spd_v2_02",
    "name": "青风逐影丹",
    "category": "ELIXIR",
    "rarity": "UNCOMMON",
    "icon": "青风逐影丹.png",
    "description": "战斗中身法提升 28%，抢占先手，持续 2 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 5,
    "useEffect": {
      "type": "SPD_BUFF",
      "spdBonusRatio": 0.28,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_spd_v2_03",
    "name": "流云踏雪丹",
    "category": "ELIXIR",
    "rarity": "RARE",
    "icon": "流云踏雪丹.png",
    "description": "战斗中身法提升 34%，抢占先手，持续 3 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 8,
    "useEffect": {
      "type": "SPD_BUFF",
      "spdBonusRatio": 0.34,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_spd_v2_04",
    "name": "御风逐电丹",
    "category": "ELIXIR",
    "rarity": "RARE",
    "icon": "御风逐电丹.png",
    "description": "战斗中身法提升 40%，抢占先手，持续 3 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 11,
    "useEffect": {
      "type": "SPD_BUFF",
      "spdBonusRatio": 0.4,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_spd_v2_05",
    "name": "鹤羽凌空丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "鹤羽凌空丹.png",
    "description": "战斗中身法提升 46%，抢占先手，持续 3 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 15,
    "useEffect": {
      "type": "SPD_BUFF",
      "spdBonusRatio": 0.46,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_spd_v2_06",
    "name": "虚空瞬影丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "虚空瞬影丹.png",
    "description": "战斗中身法提升 52%，抢占先手，持续 3 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 18,
    "useEffect": {
      "type": "SPD_BUFF",
      "spdBonusRatio": 0.52,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_spd_v2_07",
    "name": "追星赶月丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "追星赶月丹.png",
    "description": "战斗中身法提升 60%，抢占先手，持续 3 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 20,
    "useEffect": {
      "type": "SPD_BUFF",
      "spdBonusRatio": 0.6,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_spd_v2_08",
    "name": "鸿蒙缩地丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "鸿蒙缩地丹.png",
    "description": "战斗中身法提升 70%，抢占先手，持续 3 回合。",
    "usableInBattle": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 23,
    "useEffect": {
      "type": "SPD_BUFF",
      "spdBonusRatio": 0.7,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_shield_v2_01",
    "name": "灵光护盾散",
    "category": "ELIXIR",
    "rarity": "COMMON",
    "icon": "灵光护盾散.png",
    "description": "获得最大气血 16% 护盾并减伤 10%，持续 2 回合。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 3,
    "useEffect": {
      "type": "SHIELD_BUFF",
      "shieldMaxHpRatio": 0.16,
      "damageReduction": 0.1,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_shield_v2_02",
    "name": "青玉灵罩丹",
    "category": "ELIXIR",
    "rarity": "UNCOMMON",
    "icon": "青玉灵罩丹.png",
    "description": "获得最大气血 20% 护盾并减伤 12%，持续 2 回合。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 6,
    "useEffect": {
      "type": "SHIELD_BUFF",
      "shieldMaxHpRatio": 0.2,
      "damageReduction": 0.12,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_shield_v2_03",
    "name": "八卦玄盾丹",
    "category": "ELIXIR",
    "rarity": "RARE",
    "icon": "八卦玄盾丹.png",
    "description": "获得最大气血 24% 护盾并减伤 15%，持续 2 回合。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 9,
    "useEffect": {
      "type": "SHIELD_BUFF",
      "shieldMaxHpRatio": 0.24,
      "damageReduction": 0.15,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_shield_v2_04",
    "name": "玄冰凝壁丹",
    "category": "ELIXIR",
    "rarity": "RARE",
    "icon": "玄冰凝壁丹.png",
    "description": "获得最大气血 28% 护盾并减伤 18%，持续 2 回合。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 12,
    "useEffect": {
      "type": "SHIELD_BUFF",
      "shieldMaxHpRatio": 0.28,
      "damageReduction": 0.18,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_shield_v2_05",
    "name": "龙鳞镇界丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "龙鳞镇界丹.png",
    "description": "获得最大气血 32% 护盾并减伤 20%，持续 2 回合。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 15,
    "useEffect": {
      "type": "SHIELD_BUFF",
      "shieldMaxHpRatio": 0.32,
      "damageReduction": 0.2,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_shield_v2_06",
    "name": "紫金圣盾丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "紫金圣盾丹.png",
    "description": "获得最大气血 36% 护盾并减伤 22%，持续 3 回合。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 18,
    "useEffect": {
      "type": "SHIELD_BUFF",
      "shieldMaxHpRatio": 0.36,
      "damageReduction": 0.22,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_shield_v2_07",
    "name": "太乙玄光丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "太乙玄光丹.png",
    "description": "获得最大气血 42% 护盾并减伤 25%，持续 3 回合。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 21,
    "useEffect": {
      "type": "SHIELD_BUFF",
      "shieldMaxHpRatio": 0.42,
      "damageReduction": 0.25,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_shield_v2_08",
    "name": "鸿蒙无垢丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "鸿蒙无垢丹.png",
    "description": "获得最大气血 48% 护盾并减伤 28%，持续 3 回合。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 2,
    "combatCooldown": 2,
    "requiredRealmOrder": 23,
    "useEffect": {
      "type": "SHIELD_BUFF",
      "shieldMaxHpRatio": 0.48,
      "damageReduction": 0.28,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_berserk_v2_01",
    "name": "沸血狂攻散",
    "category": "ELIXIR",
    "rarity": "UNCOMMON",
    "icon": "沸血狂攻散.png",
    "description": "激燃道血，攻击 +25%、暴击率 +10%，持续 2 回合。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 1,
    "combatCooldown": 3,
    "requiredRealmOrder": 5,
    "useEffect": {
      "type": "BERSERK_BUFF",
      "attackBonus": 0.25,
      "critBonus": 0.1,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_berserk_v2_02",
    "name": "血煞怒战丹",
    "category": "ELIXIR",
    "rarity": "RARE",
    "icon": "血煞怒战丹.png",
    "description": "激燃道血，攻击 +32%、暴击率 +14%，持续 2 回合。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 1,
    "combatCooldown": 3,
    "requiredRealmOrder": 10,
    "useEffect": {
      "type": "BERSERK_BUFF",
      "attackBonus": 0.32,
      "critBonus": 0.14,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_berserk_v2_03",
    "name": "赤炎焚脉丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "赤炎焚脉丹.png",
    "description": "激燃道血，攻击 +38%、暴击率 +18%，持续 2 回合。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 1,
    "combatCooldown": 3,
    "requiredRealmOrder": 14,
    "useEffect": {
      "type": "BERSERK_BUFF",
      "attackBonus": 0.38,
      "critBonus": 0.18,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_berserk_v2_04",
    "name": "修罗弑天丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "修罗弑天丹.png",
    "description": "激燃道血，攻击 +45%、暴击率 +22%，持续 2 回合。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 1,
    "combatCooldown": 3,
    "requiredRealmOrder": 17,
    "useEffect": {
      "type": "BERSERK_BUFF",
      "attackBonus": 0.45,
      "critBonus": 0.22,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_berserk_v2_05",
    "name": "冥火狂暴丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "冥火狂暴丹.png",
    "description": "激燃道血，攻击 +52%、暴击率 +25%，持续 3 回合。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 1,
    "combatCooldown": 3,
    "requiredRealmOrder": 20,
    "useEffect": {
      "type": "BERSERK_BUFF",
      "attackBonus": 0.52,
      "critBonus": 0.25,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_berserk_v2_06",
    "name": "太初极道丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "太初极道丹.png",
    "description": "激燃道血，攻击 +60%、暴击率 +30%，持续 3 回合。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 1,
    "combatCooldown": 3,
    "requiredRealmOrder": 23,
    "useEffect": {
      "type": "BERSERK_BUFF",
      "attackBonus": 0.6,
      "critBonus": 0.3,
      "durationRounds": 3
    }
  },
  {
    "code": "elixir_perm_v2_hp",
    "name": "锻体壮骨丹",
    "category": "ELIXIR",
    "rarity": "UNCOMMON",
    "icon": "锻体壮骨丹.png",
    "description": "炼化丹元永久提升气血+45，单种最多服用 10 颗。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 4,
    "useEffect": {
      "type": "PERMANENT_STAT",
      "stats": {
        "maxHp": 45
      },
      "maxUseCount": 10
    }
  },
  {
    "code": "elixir_perm_v2_mp",
    "name": "灵泉拓脉丹",
    "category": "ELIXIR",
    "rarity": "UNCOMMON",
    "icon": "灵泉拓脉丹.png",
    "description": "炼化丹元永久提升灵力+30，单种最多服用 10 颗。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 4,
    "useEffect": {
      "type": "PERMANENT_STAT",
      "stats": {
        "maxMp": 30
      },
      "maxUseCount": 10
    }
  },
  {
    "code": "elixir_perm_v2_atk",
    "name": "剑意淬体丹",
    "category": "ELIXIR",
    "rarity": "UNCOMMON",
    "icon": "剑意淬体丹.png",
    "description": "炼化丹元永久提升攻击+8，单种最多服用 10 颗。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 5,
    "useEffect": {
      "type": "PERMANENT_STAT",
      "stats": {
        "atk": 8
      },
      "maxUseCount": 10
    }
  },
  {
    "code": "elixir_perm_v2_def",
    "name": "玄甲筑体丹",
    "category": "ELIXIR",
    "rarity": "UNCOMMON",
    "icon": "玄甲筑体丹.png",
    "description": "炼化丹元永久提升防御+7，单种最多服用 10 颗。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 5,
    "useEffect": {
      "type": "PERMANENT_STAT",
      "stats": {
        "def": 7
      },
      "maxUseCount": 10
    }
  },
  {
    "code": "elixir_perm_v2_spd",
    "name": "风灵洗足丹",
    "category": "ELIXIR",
    "rarity": "UNCOMMON",
    "icon": "风灵洗足丹.png",
    "description": "炼化丹元永久提升身法+4，单种最多服用 10 颗。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 6,
    "useEffect": {
      "type": "PERMANENT_STAT",
      "stats": {
        "spd": 4
      },
      "maxUseCount": 10
    }
  },
  {
    "code": "elixir_perm_v2_jindan",
    "name": "金丹培元丹",
    "category": "ELIXIR",
    "rarity": "RARE",
    "icon": "金丹培元丹.png",
    "description": "炼化丹元永久提升气血+80、灵力+50、攻击+12、防御+10，单种最多服用 8 颗。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 8,
    "useEffect": {
      "type": "PERMANENT_STAT",
      "stats": {
        "maxHp": 80,
        "maxMp": 50,
        "atk": 12,
        "def": 10
      },
      "maxUseCount": 8
    }
  },
  {
    "code": "elixir_perm_v2_lianxu",
    "name": "炼虚固本丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "炼虚固本丹.png",
    "description": "炼化丹元永久提升气血+220、灵力+140、攻击+28、防御+24、身法+5，单种最多服用 8 颗。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 14,
    "useEffect": {
      "type": "PERMANENT_STAT",
      "stats": {
        "maxHp": 220,
        "maxMp": 140,
        "atk": 28,
        "def": 24,
        "spd": 5
      },
      "maxUseCount": 8
    }
  },
  {
    "code": "elixir_perm_v2_dacheng",
    "name": "大乘造化丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "大乘造化丹.png",
    "description": "炼化丹元永久提升气血+520、灵力+320、攻击+65、防御+52、身法+8，单种最多服用 6 颗。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 18,
    "useEffect": {
      "type": "PERMANENT_STAT",
      "stats": {
        "maxHp": 520,
        "maxMp": 320,
        "atk": 65,
        "def": 52,
        "spd": 8
      },
      "maxUseCount": 6
    }
  },
  {
    "code": "elixir_perm_v2_zhenxian",
    "name": "真仙蜕凡丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "真仙蜕凡丹.png",
    "description": "炼化丹元永久提升气血+1100、灵力+680、攻击+135、防御+105、身法+12，单种最多服用 6 颗。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 21,
    "useEffect": {
      "type": "PERMANENT_STAT",
      "stats": {
        "maxHp": 1100,
        "maxMp": 680,
        "atk": 135,
        "def": 105,
        "spd": 12
      },
      "maxUseCount": 6
    }
  },
  {
    "code": "elixir_perm_v2_jinxian",
    "name": "金仙淬道丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "金仙淬道丹.png",
    "description": "炼化丹元永久提升气血+2200、灵力+1250、攻击+260、防御+200、身法+16，单种最多服用 5 颗。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 23,
    "useEffect": {
      "type": "PERMANENT_STAT",
      "stats": {
        "maxHp": 2200,
        "maxMp": 1250,
        "atk": 260,
        "def": 200,
        "spd": 16
      },
      "maxUseCount": 5
    }
  },
  {
    "code": "elixir_perm_v2_taiji",
    "name": "太极无极丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "太极无极丹.png",
    "description": "炼化丹元永久提升气血+900、灵力+600、攻击+110、防御+95、身法+10，单种最多服用 6 颗。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 20,
    "useEffect": {
      "type": "PERMANENT_STAT",
      "stats": {
        "maxHp": 900,
        "maxMp": 600,
        "atk": 110,
        "def": 95,
        "spd": 10
      },
      "maxUseCount": 6
    }
  },
  {
    "code": "elixir_perm_v2_taichu",
    "name": "太初混元仙丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "太初混元仙丹.png",
    "description": "炼化丹元永久提升气血+3500、灵力+2000、攻击+420、防御+320、身法+22，单种最多服用 5 颗。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 24,
    "useEffect": {
      "type": "PERMANENT_STAT",
      "stats": {
        "maxHp": 3500,
        "maxMp": 2000,
        "atk": 420,
        "def": 320,
        "spd": 22
      },
      "maxUseCount": 5
    }
  },
  {
    "code": "elixir_bt_zhuji",
    "name": "筑基凝液丹",
    "category": "ELIXIR",
    "rarity": "COMMON",
    "icon": "筑基凝液丹.png",
    "description": "高阶破境灵丹，突破成功率 +22%（受当前境界上限约束）。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 3,
    "breakthroughBonus": 0.22,
    "breakthroughTier": 1,
    "useEffect": {
      "type": "BREAKTHROUGH_RATE_BONUS",
      "value": 0.22
    }
  },
  {
    "code": "elixir_bt_jindan",
    "name": "结丹聚华丹",
    "category": "ELIXIR",
    "rarity": "UNCOMMON",
    "icon": "结丹聚华丹.png",
    "description": "高阶破境灵丹，突破成功率 +24%（受当前境界上限约束）。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 6,
    "breakthroughBonus": 0.24,
    "breakthroughTier": 2,
    "useEffect": {
      "type": "BREAKTHROUGH_RATE_BONUS",
      "value": 0.24
    }
  },
  {
    "code": "elixir_bt_lianxu",
    "name": "炼虚破障丹",
    "category": "ELIXIR",
    "rarity": "RARE",
    "icon": "炼虚破障丹.png",
    "description": "高阶破境灵丹，突破成功率 +26%（受当前境界上限约束），叩关天劫开场获 20% 护盾。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 13,
    "breakthroughBonus": 0.26,
    "breakthroughTier": 4,
    "useEffect": {
      "type": "BREAKTHROUGH_RATE_BONUS",
      "value": 0.26,
      "shieldMaxHpRatio": 0.2
    }
  },
  {
    "code": "elixir_bt_dacheng",
    "name": "大乘登阶丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "大乘登阶丹.png",
    "description": "高阶破境灵丹，突破成功率 +26%（受当前境界上限约束），叩关天劫开场获 25% 护盾。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 17,
    "breakthroughBonus": 0.26,
    "breakthroughTier": 6,
    "useEffect": {
      "type": "BREAKTHROUGH_RATE_BONUS",
      "value": 0.26,
      "shieldMaxHpRatio": 0.25
    }
  },
  {
    "code": "elixir_bt_zhenxian",
    "name": "真仙引道丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "真仙引道丹.png",
    "description": "高阶破境灵丹，突破成功率 +28%（受当前境界上限约束），叩关天劫开场获 28% 护盾。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 20,
    "breakthroughBonus": 0.28,
    "breakthroughTier": 7,
    "useEffect": {
      "type": "BREAKTHROUGH_RATE_BONUS",
      "value": 0.28,
      "shieldMaxHpRatio": 0.28
    }
  },
  {
    "code": "elixir_bt_jinxian",
    "name": "金仙证道丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "金仙证道丹.png",
    "description": "高阶破境灵丹，突破成功率 +30%（受当前境界上限约束），叩关天劫开场获 30% 护盾。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 22,
    "breakthroughBonus": 0.3,
    "breakthroughTier": 7,
    "useEffect": {
      "type": "BREAKTHROUGH_RATE_BONUS",
      "value": 0.3,
      "shieldMaxHpRatio": 0.3
    }
  },
  {
    "code": "elixir_ward_v2_01",
    "name": "避雷清心散",
    "category": "ELIXIR",
    "rarity": "UNCOMMON",
    "icon": "避雷清心散.png",
    "description": "渡劫前服用，降低天劫雷霆伤害 22%。",
    "usableInBattle": false,
    "usableInTribulation": true,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 4,
    "useEffect": {
      "type": "THUNDER_WARD",
      "value": 0.22
    }
  },
  {
    "code": "elixir_ward_v2_02",
    "name": "玄雷护脉丹",
    "category": "ELIXIR",
    "rarity": "RARE",
    "icon": "玄雷护脉丹.png",
    "description": "渡劫前服用，降低天劫雷霆伤害 32%。",
    "usableInBattle": false,
    "usableInTribulation": true,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 10,
    "useEffect": {
      "type": "THUNDER_WARD",
      "value": 0.32
    }
  },
  {
    "code": "elixir_ward_v2_03",
    "name": "大乘渡劫丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "大乘渡劫丹.png",
    "description": "渡劫前服用，降低天劫雷霆伤害 42%。",
    "usableInBattle": false,
    "usableInTribulation": true,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 17,
    "useEffect": {
      "type": "THUNDER_WARD",
      "value": 0.42
    }
  },
  {
    "code": "elixir_ward_v2_04",
    "name": "鸿蒙镇劫丹",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "鸿蒙镇劫丹.png",
    "description": "渡劫前服用，降低天劫雷霆伤害 50%。",
    "usableInBattle": false,
    "usableInTribulation": true,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 22,
    "useEffect": {
      "type": "THUNDER_WARD",
      "value": 0.5
    }
  },
  {
    "code": "elixir_exp_v2_01",
    "name": "静心聚灵香",
    "category": "ELIXIR",
    "rarity": "COMMON",
    "icon": "静心聚灵香.png",
    "description": "洞府静修增益，接下来 2 小时挂机修为收益提升 35%，最多累积 12 小时。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 2,
    "useEffect": {
      "type": "EXP_BUFF",
      "ratio": 0.35,
      "durationHours": 2,
      "maxHours": 12
    }
  },
  {
    "code": "elixir_exp_v2_02",
    "name": "青莲悟道香",
    "category": "ELIXIR",
    "rarity": "RARE",
    "icon": "青莲悟道香.png",
    "description": "洞府静修增益，接下来 3 小时挂机修为收益提升 65%，最多累积 18 小时。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 8,
    "useEffect": {
      "type": "EXP_BUFF",
      "ratio": 0.65,
      "durationHours": 3,
      "maxHours": 18
    }
  },
  {
    "code": "elixir_exp_v2_03",
    "name": "星辰凝神丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "星辰凝神丹.png",
    "description": "洞府静修增益，接下来 4 小时挂机修为收益提升 90%，最多累积 24 小时。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 15,
    "useEffect": {
      "type": "EXP_BUFF",
      "ratio": 0.9,
      "durationHours": 4,
      "maxHours": 24
    }
  },
  {
    "code": "elixir_exp_v2_04",
    "name": "鸿蒙启慧香",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "鸿蒙启慧香.png",
    "description": "洞府静修增益，接下来 6 小时挂机修为收益提升 125%，最多累积 36 小时。",
    "usableInBattle": false,
    "combatUseLimit": 0,
    "combatCooldown": 0,
    "requiredRealmOrder": 21,
    "useEffect": {
      "type": "EXP_BUFF",
      "ratio": 1.25,
      "durationHours": 6,
      "maxHours": 36
    }
  },
  {
    "code": "elixir_raid_v2_revive1",
    "name": "还魂续命散",
    "category": "ELIXIR",
    "rarity": "UNCOMMON",
    "icon": "还魂续命散.png",
    "description": "仅限组队秘境每场一次，救起倒地队友并恢复 35% 气血，无人倒地时治疗指定队友 32%。",
    "usableInBattle": false,
    "usableInRaid": true,
    "combatUseLimit": 1,
    "combatCooldown": 0,
    "requiredRealmOrder": 6,
    "useEffect": {
      "type": "RAID_REVIVE",
      "reviveRatio": 0.35,
      "maxHpRatio": 0.32
    }
  },
  {
    "code": "elixir_raid_v2_tea1",
    "name": "碧玉仙露茶",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "碧玉仙露茶.png",
    "description": "战斗或秘境每场限一次，回复 45% 气血灵力，攻击 +22%、减伤 18%，持续 2 回合。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 1,
    "combatCooldown": 3,
    "requiredRealmOrder": 14,
    "useEffect": {
      "type": "RAID_IMMORTAL_TEA",
      "maxHpRatio": 0.45,
      "maxMpRatio": 0.45,
      "attackBonus": 0.22,
      "damageReduction": 0.18,
      "durationRounds": 2
    }
  },
  {
    "code": "elixir_raid_v2_revive2",
    "name": "凤凰涅槃丹",
    "category": "ELIXIR",
    "rarity": "EPIC",
    "icon": "凤凰涅槃丹.png",
    "description": "仅限组队秘境每场一次，救起倒地队友并恢复 75% 气血，无人倒地时治疗指定队友 65%。",
    "usableInBattle": false,
    "usableInRaid": true,
    "combatUseLimit": 1,
    "combatCooldown": 0,
    "requiredRealmOrder": 18,
    "useEffect": {
      "type": "RAID_REVIVE",
      "reviveRatio": 0.75,
      "maxHpRatio": 0.65
    }
  },
  {
    "code": "elixir_raid_v2_tea2",
    "name": "太初长生茶",
    "category": "ELIXIR",
    "rarity": "LEGENDARY",
    "icon": "太初长生茶.png",
    "description": "战斗或秘境每场限一次，回复 70% 气血灵力，攻击 +35%、减伤 28%，持续 3 回合。",
    "usableInBattle": true,
    "usableInRaid": true,
    "combatUseLimit": 1,
    "combatCooldown": 3,
    "requiredRealmOrder": 22,
    "useEffect": {
      "type": "RAID_IMMORTAL_TEA",
      "maxHpRatio": 0.7,
      "maxMpRatio": 0.7,
      "attackBonus": 0.35,
      "damageReduction": 0.28,
      "durationRounds": 3
    }
  }
]
```

### 3.2 `server/src/main/resources/game-data/recipes.json` — 末尾追加 100 张丹方（`42 → 142`）

每张丹方严格包含 **3 种不重复 `MATERIAL` 材料**、唯一 `outputItemCode` 与平滑灵石/成功率曲线：

```json
[
  {
    "code": "recipe_hp_v2_01",
    "name": "活血散",
    "outputItemCode": "elixir_hp_v2_01",
    "requiredRealmOrder": 1,
    "requiredAlchemyRank": "JUNIOR_ALCHEMIST",
    "spiritStones": 12,
    "successPercent": 93,
    "critPercent": 18,
    "materials": [
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 2
      },
      {
        "itemCode": "mat_monster_core",
        "quantity": 1
      },
      {
        "itemCode": "mat_cinnabar_spirit_sand",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_hp_v2_02",
    "name": "青露养血丹",
    "outputItemCode": "elixir_hp_v2_02",
    "requiredRealmOrder": 3,
    "requiredAlchemyRank": "JUNIOR_ALCHEMIST",
    "spiritStones": 21,
    "successPercent": 89,
    "critPercent": 17,
    "materials": [
      {
        "itemCode": "mat_spirit_dew",
        "quantity": 2
      },
      {
        "itemCode": "mat_scorching_grass",
        "quantity": 1
      },
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_hp_v2_03",
    "name": "红莲止伤丹",
    "outputItemCode": "elixir_hp_v2_03",
    "requiredRealmOrder": 5,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 36,
    "successPercent": 85,
    "critPercent": 16,
    "materials": [
      {
        "itemCode": "mat_thunder_wood",
        "quantity": 2
      },
      {
        "itemCode": "mat_frost_lotus",
        "quantity": 1
      },
      {
        "itemCode": "mat_spirit_dew",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_hp_v2_04",
    "name": "赤参续命丹",
    "outputItemCode": "elixir_hp_v2_04",
    "requiredRealmOrder": 8,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 84,
    "successPercent": 79,
    "critPercent": 14,
    "materials": [
      {
        "itemCode": "mat_ancient_furnace_ember",
        "quantity": 2
      },
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 1
      },
      {
        "itemCode": "mat_monster_core",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_hp_v2_05",
    "name": "玉露回生丹",
    "outputItemCode": "elixir_hp_v2_05",
    "requiredRealmOrder": 11,
    "requiredAlchemyRank": "SENIOR_ALCHEMIST",
    "spiritStones": 193,
    "successPercent": 74,
    "critPercent": 13,
    "materials": [
      {
        "itemCode": "mat_snow_marrow_root",
        "quantity": 2
      },
      {
        "itemCode": "mat_earth_ember",
        "quantity": 1
      },
      {
        "itemCode": "mat_thunder_wood",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_hp_v2_06",
    "name": "龙血复原丹",
    "outputItemCode": "elixir_hp_v2_06",
    "requiredRealmOrder": 14,
    "requiredAlchemyRank": "SENIOR_ALCHEMIST",
    "spiritStones": 443,
    "successPercent": 68,
    "critPercent": 11,
    "materials": [
      {
        "itemCode": "mat_star_jade_mushroom",
        "quantity": 2
      },
      {
        "itemCode": "mat_jade_marrow",
        "quantity": 1
      },
      {
        "itemCode": "mat_ancient_furnace_ember",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_hp_v2_07",
    "name": "朱雀浴血丹",
    "outputItemCode": "elixir_hp_v2_07",
    "requiredRealmOrder": 16,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 772,
    "successPercent": 64,
    "critPercent": 10,
    "materials": [
      {
        "itemCode": "mat_crimson_basalt_core",
        "quantity": 3
      },
      {
        "itemCode": "mat_dragon_marrow",
        "quantity": 2
      },
      {
        "itemCode": "mat_ice_jade_orchid",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_hp_v2_08",
    "name": "玄元归春丹",
    "outputItemCode": "elixir_hp_v2_08",
    "requiredRealmOrder": 19,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 1776,
    "successPercent": 58,
    "critPercent": 9,
    "materials": [
      {
        "itemCode": "mat_chaos_crystal",
        "quantity": 3
      },
      {
        "itemCode": "mat_phoenix_feather",
        "quantity": 2
      },
      {
        "itemCode": "mat_ghost_fire_lotus",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_hp_v2_09",
    "name": "太乙长生丹",
    "outputItemCode": "elixir_hp_v2_09",
    "requiredRealmOrder": 21,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 3095,
    "successPercent": 55,
    "critPercent": 8,
    "materials": [
      {
        "itemCode": "mat_taichu_origin_crystal",
        "quantity": 3
      },
      {
        "itemCode": "mat_immortal_jade",
        "quantity": 2
      },
      {
        "itemCode": "mat_nether_bone_essence",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_hp_v2_10",
    "name": "鸿蒙不灭丹",
    "outputItemCode": "elixir_hp_v2_10",
    "requiredRealmOrder": 23,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 5393,
    "successPercent": 51,
    "critPercent": 7,
    "materials": [
      {
        "itemCode": "mat_starfall_iron",
        "quantity": 3
      },
      {
        "itemCode": "mat_astral_dust",
        "quantity": 2
      },
      {
        "itemCode": "mat_taiyi_jade_marrow",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_mp_v2_01",
    "name": "清心聚气散",
    "outputItemCode": "elixir_mp_v2_01",
    "requiredRealmOrder": 1,
    "requiredAlchemyRank": "JUNIOR_ALCHEMIST",
    "spiritStones": 12,
    "successPercent": 93,
    "critPercent": 18,
    "materials": [
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 2
      },
      {
        "itemCode": "mat_monster_core",
        "quantity": 1
      },
      {
        "itemCode": "mat_cinnabar_spirit_sand",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_mp_v2_02",
    "name": "碧水凝灵丹",
    "outputItemCode": "elixir_mp_v2_02",
    "requiredRealmOrder": 3,
    "requiredAlchemyRank": "JUNIOR_ALCHEMIST",
    "spiritStones": 21,
    "successPercent": 89,
    "critPercent": 17,
    "materials": [
      {
        "itemCode": "mat_spirit_dew",
        "quantity": 2
      },
      {
        "itemCode": "mat_scorching_grass",
        "quantity": 1
      },
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_mp_v2_03",
    "name": "青莲蕴灵丹",
    "outputItemCode": "elixir_mp_v2_03",
    "requiredRealmOrder": 5,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 36,
    "successPercent": 85,
    "critPercent": 16,
    "materials": [
      {
        "itemCode": "mat_thunder_wood",
        "quantity": 2
      },
      {
        "itemCode": "mat_frost_lotus",
        "quantity": 1
      },
      {
        "itemCode": "mat_spirit_dew",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_mp_v2_04",
    "name": "星露返元丹",
    "outputItemCode": "elixir_mp_v2_04",
    "requiredRealmOrder": 8,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 84,
    "successPercent": 79,
    "critPercent": 14,
    "materials": [
      {
        "itemCode": "mat_ancient_furnace_ember",
        "quantity": 2
      },
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 1
      },
      {
        "itemCode": "mat_monster_core",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_mp_v2_05",
    "name": "冰魄回灵丹",
    "outputItemCode": "elixir_mp_v2_05",
    "requiredRealmOrder": 11,
    "requiredAlchemyRank": "SENIOR_ALCHEMIST",
    "spiritStones": 193,
    "successPercent": 74,
    "critPercent": 13,
    "materials": [
      {
        "itemCode": "mat_frost_mirror_crystal",
        "quantity": 2
      },
      {
        "itemCode": "mat_snow_marrow_root",
        "quantity": 1
      },
      {
        "itemCode": "mat_earth_ember",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_mp_v2_06",
    "name": "沧溟归灵丹",
    "outputItemCode": "elixir_mp_v2_06",
    "requiredRealmOrder": 14,
    "requiredAlchemyRank": "SENIOR_ALCHEMIST",
    "spiritStones": 443,
    "successPercent": 68,
    "critPercent": 11,
    "materials": [
      {
        "itemCode": "mat_ice_jade_orchid",
        "quantity": 2
      },
      {
        "itemCode": "mat_star_jade_mushroom",
        "quantity": 1
      },
      {
        "itemCode": "mat_jade_marrow",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_mp_v2_07",
    "name": "紫微聚星丹",
    "outputItemCode": "elixir_mp_v2_07",
    "requiredRealmOrder": 16,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 772,
    "successPercent": 64,
    "critPercent": 10,
    "materials": [
      {
        "itemCode": "mat_phoenix_feather",
        "quantity": 3
      },
      {
        "itemCode": "mat_ghost_fire_lotus",
        "quantity": 2
      },
      {
        "itemCode": "mat_crimson_basalt_core",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_mp_v2_08",
    "name": "九霄灵泉丹",
    "outputItemCode": "elixir_mp_v2_08",
    "requiredRealmOrder": 19,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 1776,
    "successPercent": 58,
    "critPercent": 9,
    "materials": [
      {
        "itemCode": "mat_nether_bone_essence",
        "quantity": 3
      },
      {
        "itemCode": "mat_burning_cloud_fruit",
        "quantity": 2
      },
      {
        "itemCode": "mat_star_sand",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_mp_v2_09",
    "name": "太乙归元丹",
    "outputItemCode": "elixir_mp_v2_09",
    "requiredRealmOrder": 21,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 3095,
    "successPercent": 55,
    "critPercent": 8,
    "materials": [
      {
        "itemCode": "mat_starfall_iron",
        "quantity": 3
      },
      {
        "itemCode": "mat_astral_dust",
        "quantity": 2
      },
      {
        "itemCode": "mat_taiyi_jade_marrow",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_mp_v2_10",
    "name": "鸿蒙道源丹",
    "outputItemCode": "elixir_mp_v2_10",
    "requiredRealmOrder": 23,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 5393,
    "successPercent": 51,
    "critPercent": 7,
    "materials": [
      {
        "itemCode": "mat_void_moon_dew",
        "quantity": 3
      },
      {
        "itemCode": "mat_nebula_pearl",
        "quantity": 2
      },
      {
        "itemCode": "mat_nine_petal_ginseng",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_dual_v2_01",
    "name": "阴阳调和散",
    "outputItemCode": "elixir_dual_v2_01",
    "requiredRealmOrder": 2,
    "requiredAlchemyRank": "JUNIOR_ALCHEMIST",
    "spiritStones": 16,
    "successPercent": 91,
    "critPercent": 17,
    "materials": [
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 2
      },
      {
        "itemCode": "mat_monster_core",
        "quantity": 1
      },
      {
        "itemCode": "mat_cinnabar_spirit_sand",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_dual_v2_02",
    "name": "太极双元丹",
    "outputItemCode": "elixir_dual_v2_02",
    "requiredRealmOrder": 4,
    "requiredAlchemyRank": "JUNIOR_ALCHEMIST",
    "spiritStones": 28,
    "successPercent": 87,
    "critPercent": 16,
    "materials": [
      {
        "itemCode": "mat_jade_marrow",
        "quantity": 2
      },
      {
        "itemCode": "mat_ancient_furnace_ember",
        "quantity": 1
      },
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_dual_v2_03",
    "name": "青红双莲丹",
    "outputItemCode": "elixir_dual_v2_03",
    "requiredRealmOrder": 6,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 48,
    "successPercent": 83,
    "critPercent": 15,
    "materials": [
      {
        "itemCode": "mat_thunder_wood",
        "quantity": 2
      },
      {
        "itemCode": "mat_frost_lotus",
        "quantity": 1
      },
      {
        "itemCode": "mat_spirit_dew",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_dual_v2_04",
    "name": "乾坤养元丹",
    "outputItemCode": "elixir_dual_v2_04",
    "requiredRealmOrder": 9,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 111,
    "successPercent": 77,
    "critPercent": 14,
    "materials": [
      {
        "itemCode": "mat_star_jade_mushroom",
        "quantity": 2
      },
      {
        "itemCode": "mat_jade_marrow",
        "quantity": 1
      },
      {
        "itemCode": "mat_ancient_furnace_ember",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_dual_v2_05",
    "name": "日月同辉丹",
    "outputItemCode": "elixir_dual_v2_05",
    "requiredRealmOrder": 12,
    "requiredAlchemyRank": "SENIOR_ALCHEMIST",
    "spiritStones": 254,
    "successPercent": 72,
    "critPercent": 12,
    "materials": [
      {
        "itemCode": "mat_star_sand",
        "quantity": 2
      },
      {
        "itemCode": "mat_frost_mirror_crystal",
        "quantity": 1
      },
      {
        "itemCode": "mat_snow_marrow_root",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_dual_v2_06",
    "name": "龙凤双修丹",
    "outputItemCode": "elixir_dual_v2_06",
    "requiredRealmOrder": 15,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 585,
    "successPercent": 66,
    "critPercent": 11,
    "materials": [
      {
        "itemCode": "mat_ghost_fire_lotus",
        "quantity": 3
      },
      {
        "itemCode": "mat_crimson_basalt_core",
        "quantity": 2
      },
      {
        "itemCode": "mat_dragon_marrow",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_dual_v2_07",
    "name": "冰火济世丹",
    "outputItemCode": "elixir_dual_v2_07",
    "requiredRealmOrder": 17,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 1019,
    "successPercent": 62,
    "critPercent": 10,
    "materials": [
      {
        "itemCode": "mat_burning_cloud_fruit",
        "quantity": 3
      },
      {
        "itemCode": "mat_star_sand",
        "quantity": 2
      },
      {
        "itemCode": "mat_frost_mirror_crystal",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_dual_v2_08",
    "name": "两仪归真丹",
    "outputItemCode": "elixir_dual_v2_08",
    "requiredRealmOrder": 19,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 1776,
    "successPercent": 58,
    "critPercent": 9,
    "materials": [
      {
        "itemCode": "mat_crimson_basalt_core",
        "quantity": 3
      },
      {
        "itemCode": "mat_dragon_marrow",
        "quantity": 2
      },
      {
        "itemCode": "mat_ice_jade_orchid",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_dual_v2_09",
    "name": "太乙混元丹",
    "outputItemCode": "elixir_dual_v2_09",
    "requiredRealmOrder": 21,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 3095,
    "successPercent": 55,
    "critPercent": 8,
    "materials": [
      {
        "itemCode": "mat_void_moon_dew",
        "quantity": 3
      },
      {
        "itemCode": "mat_nebula_pearl",
        "quantity": 2
      },
      {
        "itemCode": "mat_nine_petal_ginseng",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_dual_v2_10",
    "name": "鸿蒙造化露",
    "outputItemCode": "elixir_dual_v2_10",
    "requiredRealmOrder": 23,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 5393,
    "successPercent": 51,
    "critPercent": 7,
    "materials": [
      {
        "itemCode": "mat_astral_dust",
        "quantity": 3
      },
      {
        "itemCode": "mat_taiyi_jade_marrow",
        "quantity": 2
      },
      {
        "itemCode": "mat_primordial_moss",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_atk_v2_01",
    "name": "锐锋散",
    "outputItemCode": "elixir_atk_v2_01",
    "requiredRealmOrder": 1,
    "requiredAlchemyRank": "JUNIOR_ALCHEMIST",
    "spiritStones": 12,
    "successPercent": 93,
    "critPercent": 18,
    "materials": [
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 2
      },
      {
        "itemCode": "mat_monster_core",
        "quantity": 1
      },
      {
        "itemCode": "mat_cinnabar_spirit_sand",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_atk_v2_02",
    "name": "青锋聚力丹",
    "outputItemCode": "elixir_atk_v2_02",
    "requiredRealmOrder": 3,
    "requiredAlchemyRank": "JUNIOR_ALCHEMIST",
    "spiritStones": 21,
    "successPercent": 89,
    "critPercent": 17,
    "materials": [
      {
        "itemCode": "mat_spirit_dew",
        "quantity": 2
      },
      {
        "itemCode": "mat_scorching_grass",
        "quantity": 1
      },
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_atk_v2_03",
    "name": "烈阳淬刃丹",
    "outputItemCode": "elixir_atk_v2_03",
    "requiredRealmOrder": 6,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 48,
    "successPercent": 83,
    "critPercent": 15,
    "materials": [
      {
        "itemCode": "mat_thunder_wood",
        "quantity": 2
      },
      {
        "itemCode": "mat_frost_lotus",
        "quantity": 1
      },
      {
        "itemCode": "mat_spirit_dew",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_atk_v2_04",
    "name": "虎啸破甲丹",
    "outputItemCode": "elixir_atk_v2_04",
    "requiredRealmOrder": 9,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 111,
    "successPercent": 77,
    "critPercent": 14,
    "materials": [
      {
        "itemCode": "mat_ice_jade_orchid",
        "quantity": 2
      },
      {
        "itemCode": "mat_star_jade_mushroom",
        "quantity": 1
      },
      {
        "itemCode": "mat_jade_marrow",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_atk_v2_05",
    "name": "赤焰斩岳丹",
    "outputItemCode": "elixir_atk_v2_05",
    "requiredRealmOrder": 12,
    "requiredAlchemyRank": "SENIOR_ALCHEMIST",
    "spiritStones": 254,
    "successPercent": 72,
    "critPercent": 12,
    "materials": [
      {
        "itemCode": "mat_snow_marrow_root",
        "quantity": 2
      },
      {
        "itemCode": "mat_earth_ember",
        "quantity": 1
      },
      {
        "itemCode": "mat_thunder_wood",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_atk_v2_06",
    "name": "庚金裂空丹",
    "outputItemCode": "elixir_atk_v2_06",
    "requiredRealmOrder": 15,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 585,
    "successPercent": 66,
    "critPercent": 11,
    "materials": [
      {
        "itemCode": "mat_chaos_crystal",
        "quantity": 3
      },
      {
        "itemCode": "mat_phoenix_feather",
        "quantity": 2
      },
      {
        "itemCode": "mat_ghost_fire_lotus",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_atk_v2_07",
    "name": "焚天剑意丹",
    "outputItemCode": "elixir_atk_v2_07",
    "requiredRealmOrder": 17,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 1019,
    "successPercent": 62,
    "critPercent": 10,
    "materials": [
      {
        "itemCode": "mat_immortal_jade",
        "quantity": 3
      },
      {
        "itemCode": "mat_nether_bone_essence",
        "quantity": 2
      },
      {
        "itemCode": "mat_burning_cloud_fruit",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_atk_v2_08",
    "name": "紫霄破阵丹",
    "outputItemCode": "elixir_atk_v2_08",
    "requiredRealmOrder": 19,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 1776,
    "successPercent": 58,
    "critPercent": 9,
    "materials": [
      {
        "itemCode": "mat_phoenix_feather",
        "quantity": 3
      },
      {
        "itemCode": "mat_ghost_fire_lotus",
        "quantity": 2
      },
      {
        "itemCode": "mat_crimson_basalt_core",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_atk_v2_09",
    "name": "太乙诛邪丹",
    "outputItemCode": "elixir_atk_v2_09",
    "requiredRealmOrder": 21,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 3095,
    "successPercent": 55,
    "critPercent": 8,
    "materials": [
      {
        "itemCode": "mat_astral_dust",
        "quantity": 3
      },
      {
        "itemCode": "mat_taiyi_jade_marrow",
        "quantity": 2
      },
      {
        "itemCode": "mat_primordial_moss",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_atk_v2_10",
    "name": "鸿蒙戮仙丹",
    "outputItemCode": "elixir_atk_v2_10",
    "requiredRealmOrder": 23,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 5393,
    "successPercent": 51,
    "critPercent": 7,
    "materials": [
      {
        "itemCode": "mat_nebula_pearl",
        "quantity": 3
      },
      {
        "itemCode": "mat_nine_petal_ginseng",
        "quantity": 2
      },
      {
        "itemCode": "mat_golden_dao_fruit",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_def_v2_01",
    "name": "铁皮护身散",
    "outputItemCode": "elixir_def_v2_01",
    "requiredRealmOrder": 2,
    "requiredAlchemyRank": "JUNIOR_ALCHEMIST",
    "spiritStones": 16,
    "successPercent": 91,
    "critPercent": 17,
    "materials": [
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 2
      },
      {
        "itemCode": "mat_monster_core",
        "quantity": 1
      },
      {
        "itemCode": "mat_cinnabar_spirit_sand",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_def_v2_02",
    "name": "厚土固元丹",
    "outputItemCode": "elixir_def_v2_02",
    "requiredRealmOrder": 4,
    "requiredAlchemyRank": "JUNIOR_ALCHEMIST",
    "spiritStones": 28,
    "successPercent": 87,
    "critPercent": 16,
    "materials": [
      {
        "itemCode": "mat_jade_marrow",
        "quantity": 2
      },
      {
        "itemCode": "mat_ancient_furnace_ember",
        "quantity": 1
      },
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_def_v2_03",
    "name": "玄石铁壁丹",
    "outputItemCode": "elixir_def_v2_03",
    "requiredRealmOrder": 7,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 63,
    "successPercent": 81,
    "critPercent": 15,
    "materials": [
      {
        "itemCode": "mat_thunder_wood",
        "quantity": 2
      },
      {
        "itemCode": "mat_frost_lotus",
        "quantity": 1
      },
      {
        "itemCode": "mat_spirit_dew",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_def_v2_04",
    "name": "磐石镇岳丹",
    "outputItemCode": "elixir_def_v2_04",
    "requiredRealmOrder": 10,
    "requiredAlchemyRank": "SENIOR_ALCHEMIST",
    "spiritStones": 146,
    "successPercent": 75,
    "critPercent": 13,
    "materials": [
      {
        "itemCode": "mat_dragon_marrow",
        "quantity": 2
      },
      {
        "itemCode": "mat_ice_jade_orchid",
        "quantity": 1
      },
      {
        "itemCode": "mat_star_jade_mushroom",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_def_v2_05",
    "name": "玄武重甲丹",
    "outputItemCode": "elixir_def_v2_05",
    "requiredRealmOrder": 14,
    "requiredAlchemyRank": "SENIOR_ALCHEMIST",
    "spiritStones": 443,
    "successPercent": 68,
    "critPercent": 11,
    "materials": [
      {
        "itemCode": "mat_frost_mirror_crystal",
        "quantity": 2
      },
      {
        "itemCode": "mat_snow_marrow_root",
        "quantity": 1
      },
      {
        "itemCode": "mat_earth_ember",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_def_v2_06",
    "name": "苍岩不破丹",
    "outputItemCode": "elixir_def_v2_06",
    "requiredRealmOrder": 17,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 1019,
    "successPercent": 62,
    "critPercent": 10,
    "materials": [
      {
        "itemCode": "mat_nether_bone_essence",
        "quantity": 3
      },
      {
        "itemCode": "mat_burning_cloud_fruit",
        "quantity": 2
      },
      {
        "itemCode": "mat_star_sand",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_def_v2_07",
    "name": "金刚镇海丹",
    "outputItemCode": "elixir_def_v2_07",
    "requiredRealmOrder": 20,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 2345,
    "successPercent": 56,
    "critPercent": 8,
    "materials": [
      {
        "itemCode": "mat_void_moon_dew",
        "quantity": 3
      },
      {
        "itemCode": "mat_nebula_pearl",
        "quantity": 2
      },
      {
        "itemCode": "mat_nine_petal_ginseng",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_def_v2_08",
    "name": "太乙金身丹",
    "outputItemCode": "elixir_def_v2_08",
    "requiredRealmOrder": 22,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 4085,
    "successPercent": 53,
    "critPercent": 7,
    "materials": [
      {
        "itemCode": "mat_astral_dust",
        "quantity": 3
      },
      {
        "itemCode": "mat_taiyi_jade_marrow",
        "quantity": 2
      },
      {
        "itemCode": "mat_primordial_moss",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_spd_v2_01",
    "name": "轻身行风散",
    "outputItemCode": "elixir_spd_v2_01",
    "requiredRealmOrder": 2,
    "requiredAlchemyRank": "JUNIOR_ALCHEMIST",
    "spiritStones": 16,
    "successPercent": 91,
    "critPercent": 17,
    "materials": [
      {
        "itemCode": "mat_scorching_grass",
        "quantity": 2
      },
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 1
      },
      {
        "itemCode": "mat_monster_core",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_spd_v2_02",
    "name": "青风逐影丹",
    "outputItemCode": "elixir_spd_v2_02",
    "requiredRealmOrder": 5,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 36,
    "successPercent": 85,
    "critPercent": 16,
    "materials": [
      {
        "itemCode": "mat_frost_lotus",
        "quantity": 2
      },
      {
        "itemCode": "mat_spirit_dew",
        "quantity": 1
      },
      {
        "itemCode": "mat_scorching_grass",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_spd_v2_03",
    "name": "流云踏雪丹",
    "outputItemCode": "elixir_spd_v2_03",
    "requiredRealmOrder": 8,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 84,
    "successPercent": 79,
    "critPercent": 14,
    "materials": [
      {
        "itemCode": "mat_earth_ember",
        "quantity": 2
      },
      {
        "itemCode": "mat_thunder_wood",
        "quantity": 1
      },
      {
        "itemCode": "mat_frost_lotus",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_spd_v2_04",
    "name": "御风逐电丹",
    "outputItemCode": "elixir_spd_v2_04",
    "requiredRealmOrder": 11,
    "requiredAlchemyRank": "SENIOR_ALCHEMIST",
    "spiritStones": 193,
    "successPercent": 74,
    "critPercent": 13,
    "materials": [
      {
        "itemCode": "mat_ice_jade_orchid",
        "quantity": 2
      },
      {
        "itemCode": "mat_star_jade_mushroom",
        "quantity": 1
      },
      {
        "itemCode": "mat_jade_marrow",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_spd_v2_05",
    "name": "鹤羽凌空丹",
    "outputItemCode": "elixir_spd_v2_05",
    "requiredRealmOrder": 15,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 585,
    "successPercent": 66,
    "critPercent": 11,
    "materials": [
      {
        "itemCode": "mat_nether_bone_essence",
        "quantity": 3
      },
      {
        "itemCode": "mat_burning_cloud_fruit",
        "quantity": 2
      },
      {
        "itemCode": "mat_star_sand",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_spd_v2_06",
    "name": "虚空瞬影丹",
    "outputItemCode": "elixir_spd_v2_06",
    "requiredRealmOrder": 18,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 1346,
    "successPercent": 60,
    "critPercent": 9,
    "materials": [
      {
        "itemCode": "mat_ghost_fire_lotus",
        "quantity": 3
      },
      {
        "itemCode": "mat_crimson_basalt_core",
        "quantity": 2
      },
      {
        "itemCode": "mat_dragon_marrow",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_spd_v2_07",
    "name": "追星赶月丹",
    "outputItemCode": "elixir_spd_v2_07",
    "requiredRealmOrder": 20,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 2345,
    "successPercent": 56,
    "critPercent": 8,
    "materials": [
      {
        "itemCode": "mat_starfall_iron",
        "quantity": 3
      },
      {
        "itemCode": "mat_astral_dust",
        "quantity": 2
      },
      {
        "itemCode": "mat_taiyi_jade_marrow",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_spd_v2_08",
    "name": "鸿蒙缩地丹",
    "outputItemCode": "elixir_spd_v2_08",
    "requiredRealmOrder": 23,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 5393,
    "successPercent": 51,
    "critPercent": 7,
    "materials": [
      {
        "itemCode": "mat_void_moon_dew",
        "quantity": 3
      },
      {
        "itemCode": "mat_nebula_pearl",
        "quantity": 2
      },
      {
        "itemCode": "mat_nine_petal_ginseng",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_shield_v2_01",
    "name": "灵光护盾散",
    "outputItemCode": "elixir_shield_v2_01",
    "requiredRealmOrder": 3,
    "requiredAlchemyRank": "JUNIOR_ALCHEMIST",
    "spiritStones": 21,
    "successPercent": 89,
    "critPercent": 17,
    "materials": [
      {
        "itemCode": "mat_spirit_dew",
        "quantity": 2
      },
      {
        "itemCode": "mat_scorching_grass",
        "quantity": 1
      },
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_shield_v2_02",
    "name": "青玉灵罩丹",
    "outputItemCode": "elixir_shield_v2_02",
    "requiredRealmOrder": 6,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 48,
    "successPercent": 83,
    "critPercent": 15,
    "materials": [
      {
        "itemCode": "mat_thunder_wood",
        "quantity": 2
      },
      {
        "itemCode": "mat_frost_lotus",
        "quantity": 1
      },
      {
        "itemCode": "mat_spirit_dew",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_shield_v2_03",
    "name": "八卦玄盾丹",
    "outputItemCode": "elixir_shield_v2_03",
    "requiredRealmOrder": 9,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 111,
    "successPercent": 77,
    "critPercent": 14,
    "materials": [
      {
        "itemCode": "mat_snow_marrow_root",
        "quantity": 2
      },
      {
        "itemCode": "mat_earth_ember",
        "quantity": 1
      },
      {
        "itemCode": "mat_thunder_wood",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_shield_v2_04",
    "name": "玄冰凝壁丹",
    "outputItemCode": "elixir_shield_v2_04",
    "requiredRealmOrder": 12,
    "requiredAlchemyRank": "SENIOR_ALCHEMIST",
    "spiritStones": 254,
    "successPercent": 72,
    "critPercent": 12,
    "materials": [
      {
        "itemCode": "mat_star_jade_mushroom",
        "quantity": 2
      },
      {
        "itemCode": "mat_jade_marrow",
        "quantity": 1
      },
      {
        "itemCode": "mat_ancient_furnace_ember",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_shield_v2_05",
    "name": "龙鳞镇界丹",
    "outputItemCode": "elixir_shield_v2_05",
    "requiredRealmOrder": 15,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 585,
    "successPercent": 66,
    "critPercent": 11,
    "materials": [
      {
        "itemCode": "mat_ghost_fire_lotus",
        "quantity": 3
      },
      {
        "itemCode": "mat_crimson_basalt_core",
        "quantity": 2
      },
      {
        "itemCode": "mat_dragon_marrow",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_shield_v2_06",
    "name": "紫金圣盾丹",
    "outputItemCode": "elixir_shield_v2_06",
    "requiredRealmOrder": 18,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 1346,
    "successPercent": 60,
    "critPercent": 9,
    "materials": [
      {
        "itemCode": "mat_burning_cloud_fruit",
        "quantity": 3
      },
      {
        "itemCode": "mat_star_sand",
        "quantity": 2
      },
      {
        "itemCode": "mat_frost_mirror_crystal",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_shield_v2_07",
    "name": "太乙玄光丹",
    "outputItemCode": "elixir_shield_v2_07",
    "requiredRealmOrder": 21,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 3095,
    "successPercent": 55,
    "critPercent": 8,
    "materials": [
      {
        "itemCode": "mat_taichu_origin_crystal",
        "quantity": 3
      },
      {
        "itemCode": "mat_immortal_jade",
        "quantity": 2
      },
      {
        "itemCode": "mat_nether_bone_essence",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_shield_v2_08",
    "name": "鸿蒙无垢丹",
    "outputItemCode": "elixir_shield_v2_08",
    "requiredRealmOrder": 23,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 5393,
    "successPercent": 51,
    "critPercent": 7,
    "materials": [
      {
        "itemCode": "mat_starfall_iron",
        "quantity": 3
      },
      {
        "itemCode": "mat_astral_dust",
        "quantity": 2
      },
      {
        "itemCode": "mat_taiyi_jade_marrow",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_berserk_v2_01",
    "name": "沸血狂攻散",
    "outputItemCode": "elixir_berserk_v2_01",
    "requiredRealmOrder": 5,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 36,
    "successPercent": 85,
    "critPercent": 16,
    "materials": [
      {
        "itemCode": "mat_frost_lotus",
        "quantity": 2
      },
      {
        "itemCode": "mat_spirit_dew",
        "quantity": 1
      },
      {
        "itemCode": "mat_scorching_grass",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_berserk_v2_02",
    "name": "血煞怒战丹",
    "outputItemCode": "elixir_berserk_v2_02",
    "requiredRealmOrder": 10,
    "requiredAlchemyRank": "SENIOR_ALCHEMIST",
    "spiritStones": 146,
    "successPercent": 75,
    "critPercent": 13,
    "materials": [
      {
        "itemCode": "mat_star_jade_mushroom",
        "quantity": 2
      },
      {
        "itemCode": "mat_jade_marrow",
        "quantity": 1
      },
      {
        "itemCode": "mat_ancient_furnace_ember",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_berserk_v2_03",
    "name": "赤炎焚脉丹",
    "outputItemCode": "elixir_berserk_v2_03",
    "requiredRealmOrder": 14,
    "requiredAlchemyRank": "SENIOR_ALCHEMIST",
    "spiritStones": 443,
    "successPercent": 68,
    "critPercent": 11,
    "materials": [
      {
        "itemCode": "mat_star_sand",
        "quantity": 2
      },
      {
        "itemCode": "mat_frost_mirror_crystal",
        "quantity": 1
      },
      {
        "itemCode": "mat_snow_marrow_root",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_berserk_v2_04",
    "name": "修罗弑天丹",
    "outputItemCode": "elixir_berserk_v2_04",
    "requiredRealmOrder": 17,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 1019,
    "successPercent": 62,
    "critPercent": 10,
    "materials": [
      {
        "itemCode": "mat_ghost_fire_lotus",
        "quantity": 3
      },
      {
        "itemCode": "mat_crimson_basalt_core",
        "quantity": 2
      },
      {
        "itemCode": "mat_dragon_marrow",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_berserk_v2_05",
    "name": "冥火狂暴丹",
    "outputItemCode": "elixir_berserk_v2_05",
    "requiredRealmOrder": 20,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 2345,
    "successPercent": 56,
    "critPercent": 8,
    "materials": [
      {
        "itemCode": "mat_nine_petal_ginseng",
        "quantity": 3
      },
      {
        "itemCode": "mat_golden_dao_fruit",
        "quantity": 2
      },
      {
        "itemCode": "mat_chaos_crystal",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_berserk_v2_06",
    "name": "太初极道丹",
    "outputItemCode": "elixir_berserk_v2_06",
    "requiredRealmOrder": 23,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 5393,
    "successPercent": 51,
    "critPercent": 7,
    "materials": [
      {
        "itemCode": "mat_primordial_moss",
        "quantity": 3
      },
      {
        "itemCode": "mat_taichu_origin_crystal",
        "quantity": 2
      },
      {
        "itemCode": "mat_immortal_jade",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_perm_v2_hp",
    "name": "锻体壮骨丹",
    "outputItemCode": "elixir_perm_v2_hp",
    "requiredRealmOrder": 4,
    "requiredAlchemyRank": "JUNIOR_ALCHEMIST",
    "spiritStones": 28,
    "successPercent": 87,
    "critPercent": 16,
    "materials": [
      {
        "itemCode": "mat_earth_ember",
        "quantity": 2
      },
      {
        "itemCode": "mat_thunder_wood",
        "quantity": 1
      },
      {
        "itemCode": "mat_frost_lotus",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_perm_v2_mp",
    "name": "灵泉拓脉丹",
    "outputItemCode": "elixir_perm_v2_mp",
    "requiredRealmOrder": 4,
    "requiredAlchemyRank": "JUNIOR_ALCHEMIST",
    "spiritStones": 28,
    "successPercent": 87,
    "critPercent": 16,
    "materials": [
      {
        "itemCode": "mat_jade_marrow",
        "quantity": 2
      },
      {
        "itemCode": "mat_ancient_furnace_ember",
        "quantity": 1
      },
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_perm_v2_atk",
    "name": "剑意淬体丹",
    "outputItemCode": "elixir_perm_v2_atk",
    "requiredRealmOrder": 5,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 36,
    "successPercent": 85,
    "critPercent": 16,
    "materials": [
      {
        "itemCode": "mat_thunder_wood",
        "quantity": 2
      },
      {
        "itemCode": "mat_frost_lotus",
        "quantity": 1
      },
      {
        "itemCode": "mat_spirit_dew",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_perm_v2_def",
    "name": "玄甲筑体丹",
    "outputItemCode": "elixir_perm_v2_def",
    "requiredRealmOrder": 5,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 36,
    "successPercent": 85,
    "critPercent": 16,
    "materials": [
      {
        "itemCode": "mat_ancient_furnace_ember",
        "quantity": 2
      },
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 1
      },
      {
        "itemCode": "mat_monster_core",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_perm_v2_spd",
    "name": "风灵洗足丹",
    "outputItemCode": "elixir_perm_v2_spd",
    "requiredRealmOrder": 6,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 48,
    "successPercent": 83,
    "critPercent": 15,
    "materials": [
      {
        "itemCode": "mat_frost_lotus",
        "quantity": 2
      },
      {
        "itemCode": "mat_spirit_dew",
        "quantity": 1
      },
      {
        "itemCode": "mat_scorching_grass",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_perm_v2_jindan",
    "name": "金丹培元丹",
    "outputItemCode": "elixir_perm_v2_jindan",
    "requiredRealmOrder": 8,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 84,
    "successPercent": 79,
    "critPercent": 14,
    "materials": [
      {
        "itemCode": "mat_earth_ember",
        "quantity": 2
      },
      {
        "itemCode": "mat_thunder_wood",
        "quantity": 1
      },
      {
        "itemCode": "mat_frost_lotus",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_perm_v2_lianxu",
    "name": "炼虚固本丹",
    "outputItemCode": "elixir_perm_v2_lianxu",
    "requiredRealmOrder": 14,
    "requiredAlchemyRank": "SENIOR_ALCHEMIST",
    "spiritStones": 443,
    "successPercent": 68,
    "critPercent": 11,
    "materials": [
      {
        "itemCode": "mat_snow_marrow_root",
        "quantity": 2
      },
      {
        "itemCode": "mat_earth_ember",
        "quantity": 1
      },
      {
        "itemCode": "mat_thunder_wood",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_perm_v2_dacheng",
    "name": "大乘造化丹",
    "outputItemCode": "elixir_perm_v2_dacheng",
    "requiredRealmOrder": 18,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 1346,
    "successPercent": 60,
    "critPercent": 9,
    "materials": [
      {
        "itemCode": "mat_chaos_crystal",
        "quantity": 3
      },
      {
        "itemCode": "mat_phoenix_feather",
        "quantity": 2
      },
      {
        "itemCode": "mat_ghost_fire_lotus",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_perm_v2_zhenxian",
    "name": "真仙蜕凡丹",
    "outputItemCode": "elixir_perm_v2_zhenxian",
    "requiredRealmOrder": 21,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 3095,
    "successPercent": 55,
    "critPercent": 8,
    "materials": [
      {
        "itemCode": "mat_primordial_moss",
        "quantity": 3
      },
      {
        "itemCode": "mat_taichu_origin_crystal",
        "quantity": 2
      },
      {
        "itemCode": "mat_immortal_jade",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_perm_v2_jinxian",
    "name": "金仙淬道丹",
    "outputItemCode": "elixir_perm_v2_jinxian",
    "requiredRealmOrder": 23,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 5393,
    "successPercent": 51,
    "critPercent": 7,
    "materials": [
      {
        "itemCode": "mat_golden_dao_fruit",
        "quantity": 3
      },
      {
        "itemCode": "mat_chaos_crystal",
        "quantity": 2
      },
      {
        "itemCode": "mat_phoenix_feather",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_perm_v2_taiji",
    "name": "太极无极丹",
    "outputItemCode": "elixir_perm_v2_taiji",
    "requiredRealmOrder": 20,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 2345,
    "successPercent": 56,
    "critPercent": 8,
    "materials": [
      {
        "itemCode": "mat_taichu_origin_crystal",
        "quantity": 3
      },
      {
        "itemCode": "mat_immortal_jade",
        "quantity": 2
      },
      {
        "itemCode": "mat_nether_bone_essence",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_perm_v2_taichu",
    "name": "太初混元仙丹",
    "outputItemCode": "elixir_perm_v2_taichu",
    "requiredRealmOrder": 24,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 7118,
    "successPercent": 49,
    "critPercent": 6,
    "materials": [
      {
        "itemCode": "mat_starfall_iron",
        "quantity": 3
      },
      {
        "itemCode": "mat_astral_dust",
        "quantity": 2
      },
      {
        "itemCode": "mat_taiyi_jade_marrow",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_bt_zhuji",
    "name": "筑基凝液丹",
    "outputItemCode": "elixir_bt_zhuji",
    "requiredRealmOrder": 3,
    "requiredAlchemyRank": "JUNIOR_ALCHEMIST",
    "spiritStones": 21,
    "successPercent": 89,
    "critPercent": 17,
    "materials": [
      {
        "itemCode": "mat_monster_core",
        "quantity": 2
      },
      {
        "itemCode": "mat_cinnabar_spirit_sand",
        "quantity": 1
      },
      {
        "itemCode": "mat_spirit_dew",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_bt_jindan",
    "name": "结丹聚华丹",
    "outputItemCode": "elixir_bt_jindan",
    "requiredRealmOrder": 6,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 48,
    "successPercent": 83,
    "critPercent": 15,
    "materials": [
      {
        "itemCode": "mat_ancient_furnace_ember",
        "quantity": 2
      },
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 1
      },
      {
        "itemCode": "mat_monster_core",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_bt_lianxu",
    "name": "炼虚破障丹",
    "outputItemCode": "elixir_bt_lianxu",
    "requiredRealmOrder": 13,
    "requiredAlchemyRank": "SENIOR_ALCHEMIST",
    "spiritStones": 336,
    "successPercent": 70,
    "critPercent": 12,
    "materials": [
      {
        "itemCode": "mat_star_sand",
        "quantity": 2
      },
      {
        "itemCode": "mat_frost_mirror_crystal",
        "quantity": 1
      },
      {
        "itemCode": "mat_snow_marrow_root",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_bt_dacheng",
    "name": "大乘登阶丹",
    "outputItemCode": "elixir_bt_dacheng",
    "requiredRealmOrder": 17,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 1019,
    "successPercent": 62,
    "critPercent": 10,
    "materials": [
      {
        "itemCode": "mat_immortal_jade",
        "quantity": 3
      },
      {
        "itemCode": "mat_nether_bone_essence",
        "quantity": 2
      },
      {
        "itemCode": "mat_burning_cloud_fruit",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_bt_zhenxian",
    "name": "真仙引道丹",
    "outputItemCode": "elixir_bt_zhenxian",
    "requiredRealmOrder": 20,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 2345,
    "successPercent": 56,
    "critPercent": 8,
    "materials": [
      {
        "itemCode": "mat_nine_petal_ginseng",
        "quantity": 3
      },
      {
        "itemCode": "mat_golden_dao_fruit",
        "quantity": 2
      },
      {
        "itemCode": "mat_chaos_crystal",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_bt_jinxian",
    "name": "金仙证道丹",
    "outputItemCode": "elixir_bt_jinxian",
    "requiredRealmOrder": 22,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 4085,
    "successPercent": 53,
    "critPercent": 7,
    "materials": [
      {
        "itemCode": "mat_primordial_moss",
        "quantity": 3
      },
      {
        "itemCode": "mat_taichu_origin_crystal",
        "quantity": 2
      },
      {
        "itemCode": "mat_immortal_jade",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_ward_v2_01",
    "name": "避雷清心散",
    "outputItemCode": "elixir_ward_v2_01",
    "requiredRealmOrder": 4,
    "requiredAlchemyRank": "JUNIOR_ALCHEMIST",
    "spiritStones": 28,
    "successPercent": 87,
    "critPercent": 16,
    "materials": [
      {
        "itemCode": "mat_ancient_furnace_ember",
        "quantity": 2
      },
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 1
      },
      {
        "itemCode": "mat_monster_core",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_ward_v2_02",
    "name": "玄雷护脉丹",
    "outputItemCode": "elixir_ward_v2_02",
    "requiredRealmOrder": 10,
    "requiredAlchemyRank": "SENIOR_ALCHEMIST",
    "spiritStones": 146,
    "successPercent": 75,
    "critPercent": 13,
    "materials": [
      {
        "itemCode": "mat_star_jade_mushroom",
        "quantity": 2
      },
      {
        "itemCode": "mat_jade_marrow",
        "quantity": 1
      },
      {
        "itemCode": "mat_ancient_furnace_ember",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_ward_v2_03",
    "name": "大乘渡劫丹",
    "outputItemCode": "elixir_ward_v2_03",
    "requiredRealmOrder": 17,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 1019,
    "successPercent": 62,
    "critPercent": 10,
    "materials": [
      {
        "itemCode": "mat_crimson_basalt_core",
        "quantity": 3
      },
      {
        "itemCode": "mat_dragon_marrow",
        "quantity": 2
      },
      {
        "itemCode": "mat_ice_jade_orchid",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_ward_v2_04",
    "name": "鸿蒙镇劫丹",
    "outputItemCode": "elixir_ward_v2_04",
    "requiredRealmOrder": 22,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 4085,
    "successPercent": 53,
    "critPercent": 7,
    "materials": [
      {
        "itemCode": "mat_void_moon_dew",
        "quantity": 3
      },
      {
        "itemCode": "mat_nebula_pearl",
        "quantity": 2
      },
      {
        "itemCode": "mat_nine_petal_ginseng",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_exp_v2_01",
    "name": "静心聚灵香",
    "outputItemCode": "elixir_exp_v2_01",
    "requiredRealmOrder": 2,
    "requiredAlchemyRank": "JUNIOR_ALCHEMIST",
    "spiritStones": 16,
    "successPercent": 91,
    "critPercent": 17,
    "materials": [
      {
        "itemCode": "mat_monster_core",
        "quantity": 2
      },
      {
        "itemCode": "mat_cinnabar_spirit_sand",
        "quantity": 1
      },
      {
        "itemCode": "mat_spirit_dew",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_exp_v2_02",
    "name": "青莲悟道香",
    "outputItemCode": "elixir_exp_v2_02",
    "requiredRealmOrder": 8,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 84,
    "successPercent": 79,
    "critPercent": 14,
    "materials": [
      {
        "itemCode": "mat_ancient_furnace_ember",
        "quantity": 2
      },
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 1
      },
      {
        "itemCode": "mat_monster_core",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_exp_v2_03",
    "name": "星辰凝神丹",
    "outputItemCode": "elixir_exp_v2_03",
    "requiredRealmOrder": 15,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 585,
    "successPercent": 66,
    "critPercent": 11,
    "materials": [
      {
        "itemCode": "mat_nether_bone_essence",
        "quantity": 3
      },
      {
        "itemCode": "mat_burning_cloud_fruit",
        "quantity": 2
      },
      {
        "itemCode": "mat_star_sand",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_exp_v2_04",
    "name": "鸿蒙启慧香",
    "outputItemCode": "elixir_exp_v2_04",
    "requiredRealmOrder": 21,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 3095,
    "successPercent": 55,
    "critPercent": 8,
    "materials": [
      {
        "itemCode": "mat_nine_petal_ginseng",
        "quantity": 3
      },
      {
        "itemCode": "mat_golden_dao_fruit",
        "quantity": 2
      },
      {
        "itemCode": "mat_chaos_crystal",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_raid_v2_revive1",
    "name": "还魂续命散",
    "outputItemCode": "elixir_raid_v2_revive1",
    "requiredRealmOrder": 6,
    "requiredAlchemyRank": "INTERMEDIATE_ALCHEMIST",
    "spiritStones": 48,
    "successPercent": 83,
    "critPercent": 15,
    "materials": [
      {
        "itemCode": "mat_jade_marrow",
        "quantity": 2
      },
      {
        "itemCode": "mat_ancient_furnace_ember",
        "quantity": 1
      },
      {
        "itemCode": "mat_spirit_herb",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_raid_v2_tea1",
    "name": "碧玉仙露茶",
    "outputItemCode": "elixir_raid_v2_tea1",
    "requiredRealmOrder": 14,
    "requiredAlchemyRank": "SENIOR_ALCHEMIST",
    "spiritStones": 443,
    "successPercent": 68,
    "critPercent": 11,
    "materials": [
      {
        "itemCode": "mat_dragon_marrow",
        "quantity": 2
      },
      {
        "itemCode": "mat_ice_jade_orchid",
        "quantity": 1
      },
      {
        "itemCode": "mat_star_jade_mushroom",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_raid_v2_revive2",
    "name": "凤凰涅槃丹",
    "outputItemCode": "elixir_raid_v2_revive2",
    "requiredRealmOrder": 18,
    "requiredAlchemyRank": "MASTER_ALCHEMIST",
    "spiritStones": 1346,
    "successPercent": 60,
    "critPercent": 9,
    "materials": [
      {
        "itemCode": "mat_chaos_crystal",
        "quantity": 3
      },
      {
        "itemCode": "mat_phoenix_feather",
        "quantity": 2
      },
      {
        "itemCode": "mat_ghost_fire_lotus",
        "quantity": 1
      }
    ]
  },
  {
    "code": "recipe_raid_v2_tea2",
    "name": "太初长生茶",
    "outputItemCode": "elixir_raid_v2_tea2",
    "requiredRealmOrder": 22,
    "requiredAlchemyRank": "GRANDMASTER_ALCHEMIST",
    "spiritStones": 4085,
    "successPercent": 53,
    "critPercent": 7,
    "materials": [
      {
        "itemCode": "mat_starfall_iron",
        "quantity": 3
      },
      {
        "itemCode": "mat_astral_dust",
        "quantity": 2
      },
      {
        "itemCode": "mat_taiyi_jade_marrow",
        "quantity": 1
      }
    ]
  }
]
```

### 3.3 `server/src/main/resources/game-data/regions.json` — 末尾追加 11 个地区（`13 → 24`）

1. **给既有 6 个 `OPEN_WORLD` 地区补充 `idleCover` 字段**（支持挂机地动态切换封面）：
   - `wild_bluestone`：`"idleCover": "scenes/灵泉洞府.webp"`（保留经典灵泉洞府作为初始挂机地封面）
   - `mist_bamboo`：`"idleCover": "scenes/幽雾竹林.webp"`
   - `crimson_ridge`：`"idleCover": "scenes/赤炎古道.webp"`
   - `thunder_abyss`：`"idleCover": "scenes/落雷绝渊.webp"`
   - `void_star_sea`：`"idleCover": "scenes/太虚星海.webp"`
   - `nine_heavens_ruin`：`"idleCover": "scenes/九霄仙墟.webp"`
2. **末尾追加以下 11 个新地区（6 高阶野外挂机/历练地 + 5 组队秘境）**：

```json
[
  {
    "code": "frost_mirror_valley",
    "name": "寒渊镜谷",
    "type": "OPEN_WORLD",
    "requiredRealmOrder": 15,
    "idleExpPerSec": 2.35,
    "idleStonesPerSec": 0.24,
    "exploreStaminaCost": 1,
    "background": "scenes/寒渊镜谷.webp",
    "idleCover": "scenes/寒渊镜谷.webp",
    "teamUnlockRule": null,
    "description": "极寒冰湖如镜映月，寒渊镜晶与雪髓灵根藏于冰柱深处，适合渡劫初期修士历练静修。"
  },
  {
    "code": "nether_bone_sea",
    "name": "幽冥骨海",
    "type": "OPEN_WORLD",
    "requiredRealmOrder": 17,
    "idleExpPerSec": 3.9,
    "idleStonesPerSec": 0.38,
    "exploreStaminaCost": 1,
    "background": "scenes/幽冥骨海.webp",
    "idleCover": "scenes/幽冥骨海.webp",
    "teamUnlockRule": null,
    "description": "上古太古兽骸横卧苍茫冥雾，幽冥骨龙盘踞其间，盛产冥火鬼莲与骨精。"
  },
  {
    "code": "burning_cloud_peaks",
    "name": "焚云赤岳",
    "type": "OPEN_WORLD",
    "requiredRealmOrder": 19,
    "idleExpPerSec": 6.4,
    "idleStonesPerSec": 0.58,
    "exploreStaminaCost": 1,
    "background": "scenes/焚云赤岳.webp",
    "idleCover": "scenes/焚云赤岳.webp",
    "teamUnlockRule": null,
    "description": "赤霞云海涌动于玄武绝峰之下，焚云朱果与赤岳玄核在此凝结。"
  },
  {
    "code": "starfall_ancient_domain",
    "name": "星陨古域",
    "type": "OPEN_WORLD",
    "requiredRealmOrder": 20,
    "idleExpPerSec": 9.8,
    "idleStonesPerSec": 0.85,
    "exploreStaminaCost": 1,
    "background": "scenes/星陨古域.webp",
    "idleCover": "scenes/星陨古域.webp",
    "teamUnlockRule": null,
    "description": "天外陨星砸裂上古高原，星辉流淌石缝，产出陨星玄铁与虚月银露。"
  },
  {
    "code": "celestial_jade_terrace",
    "name": "太乙瑶台",
    "type": "OPEN_WORLD",
    "requiredRealmOrder": 22,
    "idleExpPerSec": 15.5,
    "idleStonesPerSec": 1.32,
    "exploreStaminaCost": 1,
    "background": "scenes/太乙瑶台.webp",
    "idleCover": "scenes/太乙瑶台.webp",
    "teamUnlockRule": null,
    "description": "云海白玉仙阶之上灵泉飞瀑长流，太乙玉髓与九叶仙参遍生瑶池之畔。"
  },
  {
    "code": "primordial_chaos_wilds",
    "name": "鸿蒙初境",
    "type": "OPEN_WORLD",
    "requiredRealmOrder": 23,
    "idleExpPerSec": 24,
    "idleStonesPerSec": 2.05,
    "exploreStaminaCost": 1,
    "background": "scenes/鸿蒙初境.webp",
    "idleCover": "scenes/鸿蒙初境.webp",
    "teamUnlockRule": null,
    "description": "鸿蒙初辟之太初灵域，道气如金河奔涌，为金仙与飞升仙尊终极修行圣地。"
  },
  {
    "code": "secret_frost_palace",
    "name": "玄冰玄宫",
    "type": "SECRET_REALM",
    "requiredRealmOrder": 6,
    "idleExpPerSec": 0,
    "idleStonesPerSec": 0,
    "exploreStaminaCost": 1,
    "background": "scenes/玄冰玄宫.webp",
    "teamUnlockRule": {
      "minTeamSize": 2,
      "unlockMode": "PER_RAID",
      "keyItemCode": "token_key_frost_palace"
    },
    "description": "万年寒瀑封锁的冰雕仙宫，玄冰寒尊执戟守关，产出寒渊炼丹灵材与筑基高阶灵丹。"
  },
  {
    "code": "secret_blood_demon_altar",
    "name": "血煞魔坛",
    "type": "SECRET_REALM",
    "requiredRealmOrder": 11,
    "idleExpPerSec": 0,
    "idleStonesPerSec": 0,
    "exploreStaminaCost": 1,
    "background": "scenes/血煞魔坛.webp",
    "teamUnlockRule": {
      "minTeamSize": 2,
      "unlockMode": "PER_RAID",
      "keyItemCode": "token_key_blood_altar"
    },
    "description": "玄石魔柱环立的古祭坛，血煞魔君借血雾重塑肉身，高产狂暴丹方材料与元婴重宝。"
  },
  {
    "code": "secret_five_elements_array",
    "name": "五行天阵",
    "type": "SECRET_REALM",
    "requiredRealmOrder": 16,
    "idleExpPerSec": 0,
    "idleStonesPerSec": 0,
    "exploreStaminaCost": 1,
    "background": "scenes/五行天阵.webp",
    "teamUnlockRule": {
      "minTeamSize": 2,
      "unlockMode": "PER_RAID",
      "keyItemCode": "token_key_five_elements"
    },
    "description": "金木水火土五柱镇岳成阵，五行镇阵圣灵轮转生克，乃渡劫期共修试炼要地。"
  },
  {
    "code": "secret_star_river_vault",
    "name": "星河秘藏",
    "type": "SECRET_REALM",
    "requiredRealmOrder": 20,
    "idleExpPerSec": 0,
    "idleStonesPerSec": 0,
    "exploreStaminaCost": 1,
    "background": "scenes/星河秘藏.webp",
    "teamUnlockRule": {
      "minTeamSize": 2,
      "unlockMode": "PER_RAID",
      "keyItemCode": "token_key_star_vault"
    },
    "description": "悬空星窟深处的古仙宝库，星河守藏古神执浑天星杖镇守，掉落星河灵珠与大乘仙丹。"
  },
  {
    "code": "secret_taichu_sacred_court",
    "name": "太初圣庭",
    "type": "SECRET_REALM",
    "requiredRealmOrder": 23,
    "idleExpPerSec": 0,
    "idleStonesPerSec": 0,
    "exploreStaminaCost": 1,
    "background": "scenes/太初圣庭.webp",
    "teamUnlockRule": {
      "minTeamSize": 2,
      "unlockMode": "PER_RAID",
      "keyItemCode": "token_key_taichu_court"
    },
    "description": "九重云海尽头的太初仙廷，太初圣帝法身亲临考验，产出太初源晶与飞升终极仙丹。"
  }
]
```

### 3.4 `server/src/main/resources/game-data/monsters.json` — 末尾追加 6 只高阶野外妖兽（`8 → 14`）

```json
[
  {
    "code": "monster_frost_spirit",
    "name": "冰晶雪魅",
    "title": "寒湖幻影",
    "portrait": "actors/冰晶雪魅.png",
    "regionCodes": [
      "frost_mirror_valley"
    ],
    "minRealmOrder": 15,
    "isElite": false,
    "baseStats": {
      "maxHp": 26500,
      "atk": 1220,
      "def": 740,
      "spd": 130
    },
    "skills": [
      {
        "code": "monster_frost_spirit_s1",
        "name": "冰扇寒芒",
        "type": "DAMAGE",
        "damageMultiplier": 1.75,
        "description": "挥扇凝冰刺骨。"
      },
      {
        "code": "monster_frost_spirit_s2",
        "name": "玄冰护体",
        "type": "DEFENSE_BUFF",
        "damageReduction": 0.25,
        "durationRounds": 2,
        "description": "凝寒霜为盾。"
      }
    ],
    "rewards": {
      "expRange": [
        26000,
        35000
      ],
      "spiritStonesRange": [
        3000,
        4400
      ]
    },
    "drops": [
      {
        "itemCode": "mat_frost_mirror_crystal",
        "chance": 0.85,
        "quantityRange": [
          1,
          3
        ]
      },
      {
        "itemCode": "mat_ice_jade_orchid",
        "chance": 0.72,
        "quantityRange": [
          1,
          2
        ]
      },
      {
        "itemCode": "mat_snow_marrow_root",
        "chance": 0.55,
        "quantityRange": [
          1,
          2
        ]
      },
      {
        "itemCode": "elixir_hp_v2_07",
        "chance": 0.22,
        "quantityRange": [
          1,
          1
        ]
      },
      {
        "itemCode": "token_key_five_elements",
        "chance": 0.14,
        "quantityRange": [
          1,
          1
        ]
      }
    ]
  },
  {
    "code": "monster_frost_bear",
    "name": "玄冰巨熊",
    "title": "冻原霸主",
    "portrait": "actors/玄冰巨熊.png",
    "regionCodes": [
      "frost_mirror_valley",
      "nether_bone_sea"
    ],
    "minRealmOrder": 16,
    "isElite": true,
    "baseStats": {
      "maxHp": 42000,
      "atk": 1560,
      "def": 1020,
      "spd": 126
    },
    "skills": [
      {
        "code": "monster_frost_bear_s1",
        "name": "裂冰重掌",
        "type": "DAMAGE",
        "damageMultiplier": 1.95,
        "description": "携玄冰巨力拍击。"
      },
      {
        "code": "monster_frost_bear_s2",
        "name": "冰甲复苏",
        "type": "HEAL_AND_SHIELD",
        "healMaxHpRatio": 0.1,
        "shieldMaxHpRatio": 0.15,
        "durationRounds": 2,
        "description": "厚冰裹体回血。"
      }
    ],
    "rewards": {
      "expRange": [
        42000,
        56000
      ],
      "spiritStonesRange": [
        4800,
        6800
      ]
    },
    "drops": [
      {
        "itemCode": "mat_snow_marrow_root",
        "chance": 0.85,
        "quantityRange": [
          1,
          3
        ]
      },
      {
        "itemCode": "mat_frost_mirror_crystal",
        "chance": 0.75,
        "quantityRange": [
          1,
          2
        ]
      },
      {
        "itemCode": "elixir_def_v2_06",
        "chance": 0.2,
        "quantityRange": [
          1,
          1
        ]
      },
      {
        "itemCode": "token_key_five_elements",
        "chance": 0.2,
        "quantityRange": [
          1,
          1
        ]
      }
    ]
  },
  {
    "code": "monster_nether_bone_dragon",
    "name": "幽冥骨龙",
    "title": "古骸残威",
    "portrait": "actors/幽冥骨龙.png",
    "regionCodes": [
      "nether_bone_sea"
    ],
    "minRealmOrder": 17,
    "isElite": true,
    "baseStats": {
      "maxHp": 64000,
      "atk": 2150,
      "def": 1320,
      "spd": 148
    },
    "skills": [
      {
        "code": "monster_nether_bone_dragon_s1",
        "name": "冥火吐息",
        "type": "DAMAGE",
        "damageMultiplier": 2.05,
        "description": "喷吐幽冥鬼炎。"
      },
      {
        "code": "monster_nether_bone_dragon_s2",
        "name": "骨甲护魂",
        "type": "DEFENSE_BUFF",
        "damageReduction": 0.28,
        "durationRounds": 2,
        "description": "骨纹凝盾减伤。"
      }
    ],
    "rewards": {
      "expRange": [
        68000,
        92000
      ],
      "spiritStonesRange": [
        7400,
        10200
      ]
    },
    "drops": [
      {
        "itemCode": "mat_nether_bone_essence",
        "chance": 0.88,
        "quantityRange": [
          1,
          3
        ]
      },
      {
        "itemCode": "mat_ghost_fire_lotus",
        "chance": 0.75,
        "quantityRange": [
          1,
          2
        ]
      },
      {
        "itemCode": "elixir_berserk_v2_04",
        "chance": 0.18,
        "quantityRange": [
          1,
          1
        ]
      },
      {
        "itemCode": "elixir_bt_dacheng",
        "chance": 0.08,
        "quantityRange": [
          1,
          1
        ],
        "broadcast": true
      }
    ]
  },
  {
    "code": "monster_burning_spirit",
    "name": "赤岳火灵",
    "title": "焚云炎魄",
    "portrait": "actors/赤岳火灵.png",
    "regionCodes": [
      "burning_cloud_peaks"
    ],
    "minRealmOrder": 19,
    "isElite": true,
    "baseStats": {
      "maxHp": 108000,
      "atk": 3250,
      "def": 1850,
      "spd": 168
    },
    "skills": [
      {
        "code": "monster_burning_spirit_s1",
        "name": "赤炎贯枪",
        "type": "DAMAGE",
        "damageMultiplier": 2.1,
        "description": "炽焰长枪突刺。"
      },
      {
        "code": "monster_burning_spirit_s2",
        "name": "焚云护火",
        "type": "HEAL_AND_SHIELD",
        "healMaxHpRatio": 0.1,
        "shieldMaxHpRatio": 0.14,
        "durationRounds": 2,
        "description": "引霞火凝盾。"
      }
    ],
    "rewards": {
      "expRange": [
        125000,
        168000
      ],
      "spiritStonesRange": [
        13000,
        18500
      ]
    },
    "drops": [
      {
        "itemCode": "mat_burning_cloud_fruit",
        "chance": 0.88,
        "quantityRange": [
          1,
          3
        ]
      },
      {
        "itemCode": "mat_crimson_basalt_core",
        "chance": 0.78,
        "quantityRange": [
          1,
          2
        ]
      },
      {
        "itemCode": "mat_ancient_furnace_ember",
        "chance": 0.65,
        "quantityRange": [
          1,
          2
        ]
      },
      {
        "itemCode": "token_key_star_vault",
        "chance": 0.16,
        "quantityRange": [
          1,
          1
        ]
      },
      {
        "itemCode": "elixir_hp_v2_08",
        "chance": 0.22,
        "quantityRange": [
          1,
          1
        ]
      }
    ]
  },
  {
    "code": "monster_starfall_golem",
    "name": "陨星石魔",
    "title": "坠星巨傀",
    "portrait": "actors/陨星石魔.png",
    "regionCodes": [
      "starfall_ancient_domain"
    ],
    "minRealmOrder": 20,
    "isElite": true,
    "baseStats": {
      "maxHp": 168000,
      "atk": 4600,
      "def": 2700,
      "spd": 182
    },
    "skills": [
      {
        "code": "monster_starfall_golem_s1",
        "name": "陨星重拳",
        "type": "DAMAGE",
        "damageMultiplier": 2.15,
        "description": "星铁重拳震岳。"
      },
      {
        "code": "monster_starfall_golem_s2",
        "name": "星砂岩壁",
        "type": "DEFENSE_BUFF",
        "damageReduction": 0.3,
        "durationRounds": 2,
        "description": "星铁护甲硬化。"
      }
    ],
    "rewards": {
      "expRange": [
        215000,
        290000
      ],
      "spiritStonesRange": [
        22000,
        31000
      ]
    },
    "drops": [
      {
        "itemCode": "mat_starfall_iron",
        "chance": 0.88,
        "quantityRange": [
          1,
          3
        ]
      },
      {
        "itemCode": "mat_void_moon_dew",
        "chance": 0.78,
        "quantityRange": [
          1,
          2
        ]
      },
      {
        "itemCode": "mat_astral_dust",
        "chance": 0.7,
        "quantityRange": [
          1,
          2
        ]
      },
      {
        "itemCode": "mat_star_jade_mushroom",
        "chance": 0.6,
        "quantityRange": [
          1,
          2
        ]
      },
      {
        "itemCode": "token_key_star_vault",
        "chance": 0.22,
        "quantityRange": [
          1,
          1
        ]
      }
    ]
  },
  {
    "code": "monster_primordial_beast",
    "name": "鸿蒙灵兽",
    "title": "太初瑞兽",
    "portrait": "actors/鸿蒙灵兽.png",
    "regionCodes": [
      "celestial_jade_terrace",
      "primordial_chaos_wilds"
    ],
    "minRealmOrder": 22,
    "isElite": true,
    "baseStats": {
      "maxHp": 285000,
      "atk": 6900,
      "def": 3800,
      "spd": 215
    },
    "skills": [
      {
        "code": "monster_primordial_beast_s1",
        "name": "太初道角",
        "type": "DAMAGE",
        "damageMultiplier": 2.25,
        "description": "引鸿蒙道气冲撞。"
      },
      {
        "code": "monster_primordial_beast_s2",
        "name": "瑞气回春",
        "type": "HEAL_AND_SHIELD",
        "healMaxHpRatio": 0.12,
        "shieldMaxHpRatio": 0.16,
        "durationRounds": 2,
        "description": "引先天生机护体。"
      }
    ],
    "rewards": {
      "expRange": [
        380000,
        520000
      ],
      "spiritStonesRange": [
        38000,
        55000
      ]
    },
    "drops": [
      {
        "itemCode": "mat_taiyi_jade_marrow",
        "chance": 0.82,
        "quantityRange": [
          1,
          2
        ]
      },
      {
        "itemCode": "mat_nine_petal_ginseng",
        "chance": 0.72,
        "quantityRange": [
          1,
          2
        ]
      },
      {
        "itemCode": "mat_primordial_moss",
        "chance": 0.68,
        "quantityRange": [
          1,
          2
        ]
      },
      {
        "itemCode": "mat_golden_dao_fruit",
        "chance": 0.55,
        "quantityRange": [
          1,
          2
        ]
      },
      {
        "itemCode": "mat_taichu_origin_crystal",
        "chance": 0.38,
        "quantityRange": [
          1,
          1
        ],
        "broadcast": true
      },
      {
        "itemCode": "token_key_taichu_court",
        "chance": 0.18,
        "quantityRange": [
          1,
          1
        ],
        "broadcast": true
      }
    ]
  }
]
```

### 3.5 `server/src/main/resources/game-data/bosses.json` — 末尾追加 5 位组队秘境首领（`7 → 12`）

```json
[
  {
    "code": "boss_frost_sovereign",
    "regionCode": "secret_frost_palace",
    "name": "玄冰寒尊",
    "title": "冻渊执戟",
    "portrait": "actors/玄冰寒尊.png",
    "recommendedRealmOrder": 6,
    "baseStats": {
      "maxHp": 11500,
      "atk": 245,
      "def": 135,
      "spd": 64
    },
    "sizeHpScale": {
      "2": 1,
      "3": 1.4,
      "4": 1.8
    },
    "phases": [
      {
        "hpRatio": 0.7,
        "text": "寒渊冰封，万载霜凝",
        "attackBonus": 0.1
      },
      {
        "hpRatio": 0.35,
        "text": "玄冰破界，寒尊显威",
        "attackBonus": 0.22
      }
    ],
    "skills": [
      {
        "code": "boss_frost_sovereign_0",
        "name": "寒戟裂霜",
        "targetType": "SINGLE",
        "damageMultiplier": 1,
        "telegraph": false,
        "vfxCode": "",
        "debuff": null
      },
      {
        "code": "boss_frost_sovereign_1",
        "name": "冰晶寒潮",
        "targetType": "TWO_RANDOM",
        "damageMultiplier": 1.12,
        "telegraph": false,
        "vfxCode": "",
        "debuff": {
          "attackReduction": 0.1,
          "durationRounds": 1
        }
      },
      {
        "code": "boss_frost_sovereign_2",
        "name": "万里绝冰狱",
        "targetType": "ALL",
        "damageMultiplier": 1.45,
        "telegraph": true,
        "vfxCode": "vfx_boss_purple_tribulation",
        "debuff": null
      }
    ],
    "rewards": {
      "expRange": [
        16000,
        22000
      ],
      "spiritStonesRange": [
        2400,
        3400
      ],
      "drops": [
        {
          "itemCode": "mat_frost_mirror_crystal",
          "chance": 0.95,
          "quantityRange": [
            2,
            4
          ]
        },
        {
          "itemCode": "mat_ice_jade_orchid",
          "chance": 0.85,
          "quantityRange": [
            1,
            3
          ]
        },
        {
          "itemCode": "elixir_bt_jindan",
          "chance": 0.3,
          "quantityRange": [
            1,
            1
          ]
        },
        {
          "itemCode": "elixir_raid_v2_revive1",
          "chance": 0.35,
          "quantityRange": [
            1,
            1
          ]
        },
        {
          "itemCode": "token_key_blood_altar",
          "chance": 0.25,
          "quantityRange": [
            1,
            1
          ]
        }
      ]
    }
  },
  {
    "code": "boss_blood_demon_lord",
    "regionCode": "secret_blood_demon_altar",
    "name": "血煞魔君",
    "title": "赤坛镇魔",
    "portrait": "actors/血煞魔君.png",
    "recommendedRealmOrder": 11,
    "baseStats": {
      "maxHp": 62000,
      "atk": 980,
      "def": 480,
      "spd": 102
    },
    "sizeHpScale": {
      "2": 1,
      "3": 1.4,
      "4": 1.8
    },
    "phases": [
      {
        "hpRatio": 0.7,
        "text": "血雾升腾，魔刀嗜魂",
        "attackBonus": 0.12
      },
      {
        "hpRatio": 0.35,
        "text": "血煞焚坛，百战不休",
        "attackBonus": 0.24
      }
    ],
    "skills": [
      {
        "code": "boss_blood_demon_lord_0",
        "name": "血刃横斩",
        "targetType": "SINGLE",
        "damageMultiplier": 1.05,
        "telegraph": false,
        "vfxCode": "",
        "debuff": null
      },
      {
        "code": "boss_blood_demon_lord_1",
        "name": "魔煞锁脉",
        "targetType": "HIGHEST_ATK",
        "damageMultiplier": 1.2,
        "telegraph": false,
        "vfxCode": "",
        "debuff": {
          "attackReduction": 0.12,
          "durationRounds": 1
        }
      },
      {
        "code": "boss_blood_demon_lord_2",
        "name": "血海修罗灭",
        "targetType": "ALL",
        "damageMultiplier": 1.55,
        "telegraph": true,
        "vfxCode": "vfx_boss_dragon_inferno",
        "debuff": null
      }
    ],
    "rewards": {
      "expRange": [
        65000,
        88000
      ],
      "spiritStonesRange": [
        7500,
        10800
      ],
      "drops": [
        {
          "itemCode": "mat_crimson_basalt_core",
          "chance": 0.92,
          "quantityRange": [
            2,
            4
          ]
        },
        {
          "itemCode": "mat_cinnabar_spirit_sand",
          "chance": 0.9,
          "quantityRange": [
            2,
            4
          ]
        },
        {
          "itemCode": "elixir_berserk_v2_02",
          "chance": 0.38,
          "quantityRange": [
            1,
            2
          ]
        },
        {
          "itemCode": "elixir_bt_lianxu",
          "chance": 0.24,
          "quantityRange": [
            1,
            1
          ]
        },
        {
          "itemCode": "token_key_five_elements",
          "chance": 0.25,
          "quantityRange": [
            1,
            1
          ]
        }
      ]
    }
  },
  {
    "code": "boss_five_elements_spirit",
    "regionCode": "secret_five_elements_array",
    "name": "五行镇阵圣灵",
    "title": "五气朝元",
    "portrait": "actors/五行镇阵圣灵.png",
    "recommendedRealmOrder": 16,
    "baseStats": {
      "maxHp": 240000,
      "atk": 2750,
      "def": 1380,
      "spd": 148
    },
    "sizeHpScale": {
      "2": 1,
      "3": 1.4,
      "4": 1.8
    },
    "phases": [
      {
        "hpRatio": 0.7,
        "text": "五行相生，道轮初转",
        "attackBonus": 0.12
      },
      {
        "hpRatio": 0.35,
        "text": "五气逆转，镇阵神威",
        "attackBonus": 0.25
      }
    ],
    "skills": [
      {
        "code": "boss_five_elements_spirit_0",
        "name": "八卦镇印",
        "targetType": "SINGLE",
        "damageMultiplier": 1.05,
        "telegraph": false,
        "vfxCode": "",
        "debuff": null
      },
      {
        "code": "boss_five_elements_spirit_1",
        "name": "五行轮劫",
        "targetType": "TWO_RANDOM",
        "damageMultiplier": 1.2,
        "telegraph": false,
        "vfxCode": "",
        "debuff": {
          "attackReduction": 0.12,
          "durationRounds": 2
        }
      },
      {
        "code": "boss_five_elements_spirit_2",
        "name": "混元五绝灭",
        "targetType": "ALL",
        "damageMultiplier": 1.6,
        "telegraph": true,
        "vfxCode": "vfx_boss_chaos_annihilation",
        "debuff": null
      }
    ],
    "rewards": {
      "expRange": [
        185000,
        250000
      ],
      "spiritStonesRange": [
        18000,
        26000
      ],
      "drops": [
        {
          "itemCode": "mat_nether_bone_essence",
          "chance": 0.92,
          "quantityRange": [
            2,
            4
          ]
        },
        {
          "itemCode": "mat_burning_cloud_fruit",
          "chance": 0.85,
          "quantityRange": [
            2,
            3
          ]
        },
        {
          "itemCode": "elixir_bt_dacheng",
          "chance": 0.28,
          "quantityRange": [
            1,
            1
          ]
        },
        {
          "itemCode": "elixir_raid_v2_tea1",
          "chance": 0.3,
          "quantityRange": [
            1,
            1
          ]
        },
        {
          "itemCode": "token_key_star_vault",
          "chance": 0.28,
          "quantityRange": [
            1,
            1
          ]
        }
      ]
    }
  },
  {
    "code": "boss_star_vault_deity",
    "regionCode": "secret_star_river_vault",
    "name": "星河守藏古神",
    "title": "浑天司星",
    "portrait": "actors/星河守藏古神.png",
    "recommendedRealmOrder": 20,
    "baseStats": {
      "maxHp": 560000,
      "atk": 6200,
      "def": 2650,
      "spd": 196
    },
    "sizeHpScale": {
      "2": 1,
      "3": 1.4,
      "4": 1.8
    },
    "phases": [
      {
        "hpRatio": 0.7,
        "text": "星轨移位，秘藏封门",
        "attackBonus": 0.14
      },
      {
        "hpRatio": 0.35,
        "text": "周天星坠，古神降罚",
        "attackBonus": 0.26
      }
    ],
    "skills": [
      {
        "code": "boss_star_vault_deity_0",
        "name": "星环镇压",
        "targetType": "SINGLE",
        "damageMultiplier": 1.08,
        "telegraph": false,
        "vfxCode": "",
        "debuff": null
      },
      {
        "code": "boss_star_vault_deity_1",
        "name": "流光碎星",
        "targetType": "TWO_RANDOM",
        "damageMultiplier": 1.22,
        "telegraph": false,
        "vfxCode": "",
        "debuff": {
          "attackReduction": 0.14,
          "durationRounds": 2
        }
      },
      {
        "code": "boss_star_vault_deity_2",
        "name": "银河倾落劫",
        "targetType": "ALL",
        "damageMultiplier": 1.65,
        "telegraph": true,
        "vfxCode": "vfx_boss_purple_tribulation",
        "debuff": null
      }
    ],
    "rewards": {
      "expRange": [
        420000,
        580000
      ],
      "spiritStonesRange": [
        42000,
        62000
      ],
      "drops": [
        {
          "itemCode": "mat_nebula_pearl",
          "chance": 0.92,
          "quantityRange": [
            2,
            3
          ]
        },
        {
          "itemCode": "mat_starfall_iron",
          "chance": 0.9,
          "quantityRange": [
            2,
            4
          ]
        },
        {
          "itemCode": "elixir_bt_zhenxian",
          "chance": 0.3,
          "quantityRange": [
            1,
            1
          ]
        },
        {
          "itemCode": "elixir_raid_v2_revive2",
          "chance": 0.32,
          "quantityRange": [
            1,
            1
          ]
        },
        {
          "itemCode": "token_key_taichu_court",
          "chance": 0.28,
          "quantityRange": [
            1,
            1
          ]
        }
      ]
    }
  },
  {
    "code": "boss_taichu_emperor",
    "regionCode": "secret_taichu_sacred_court",
    "name": "太初圣帝法身",
    "title": "万道圣尊",
    "portrait": "actors/太初圣帝法身.png",
    "recommendedRealmOrder": 23,
    "baseStats": {
      "maxHp": 1180000,
      "atk": 10800,
      "def": 4600,
      "spd": 242
    },
    "sizeHpScale": {
      "2": 1,
      "3": 1.4,
      "4": 1.8
    },
    "phases": [
      {
        "hpRatio": 0.7,
        "text": "圣诏垂天，太初道现",
        "attackBonus": 0.15
      },
      {
        "hpRatio": 0.35,
        "text": "鸿蒙归一，圣帝亲临",
        "attackBonus": 0.28
      }
    ],
    "skills": [
      {
        "code": "boss_taichu_emperor_0",
        "name": "圣帝玉剑",
        "targetType": "SINGLE",
        "damageMultiplier": 1.1,
        "telegraph": false,
        "vfxCode": "",
        "debuff": null
      },
      {
        "code": "boss_taichu_emperor_1",
        "name": "太初言法",
        "targetType": "TWO_RANDOM",
        "damageMultiplier": 1.25,
        "telegraph": false,
        "vfxCode": "",
        "debuff": {
          "attackReduction": 0.15,
          "durationRounds": 2
        }
      },
      {
        "code": "boss_taichu_emperor_2",
        "name": "太初开天斩",
        "targetType": "ALL",
        "damageMultiplier": 1.75,
        "telegraph": true,
        "vfxCode": "vfx_boss_ten_thousand_swords",
        "debuff": null
      }
    ],
    "rewards": {
      "expRange": [
        880000,
        1250000
      ],
      "spiritStonesRange": [
        88000,
        130000
      ],
      "drops": [
        {
          "itemCode": "mat_taichu_origin_crystal",
          "chance": 0.95,
          "quantityRange": [
            2,
            4
          ]
        },
        {
          "itemCode": "mat_golden_dao_fruit",
          "chance": 0.9,
          "quantityRange": [
            2,
            3
          ]
        },
        {
          "itemCode": "mat_nine_petal_ginseng",
          "chance": 0.85,
          "quantityRange": [
            2,
            3
          ]
        },
        {
          "itemCode": "elixir_bt_jinxian",
          "chance": 0.32,
          "quantityRange": [
            1,
            1
          ]
        },
        {
          "itemCode": "elixir_raid_v2_tea2",
          "chance": 0.35,
          "quantityRange": [
            1,
            1
          ]
        },
        {
          "itemCode": "elixir_perm_v2_taichu",
          "chance": 0.18,
          "quantityRange": [
            1,
            1
          ]
        }
      ]
    }
  }
]
```

### 3.6 `server/src/main/resources/game-data/solo_dungeons.json` — 末尾追加 5 座单人副本（`3 → 8`）

```json
[
  {
    "code": "solo_bamboo_illusion",
    "name": "幽篁幻境",
    "description": "月雾竹林深处藏有幻阵古门，连破竹影哨卫后迎战幻竹妖皇，为炼气后期修士首座单人试炼。",
    "requiredRealmOrder": 3,
    "staminaCost": 3,
    "dailyFreeAttempts": 2,
    "dailyExtraLimit": 3,
    "extraPassItemCode": "token_solo_trial_pass",
    "maxRoundsPerWave": 25,
    "background": "scenes/幽篁幻境.webp",
    "boss": {
      "name": "幻竹妖皇",
      "title": "青影迷心",
      "portrait": "actors/幻竹妖皇.png",
      "baseStats": {
        "maxHp": 1150,
        "atk": 68,
        "def": 32,
        "spd": 34
      }
    },
    "waves": [
      {
        "name": "竹影傀儡",
        "scale": 0.45
      },
      {
        "name": "青篁护法",
        "scale": 0.68
      },
      {
        "name": "幻竹妖皇",
        "scale": 1
      }
    ],
    "rewards": {
      "expRange": [
        1400,
        2100
      ],
      "spiritStonesRange": [
        180,
        280
      ],
      "drops": [
        {
          "itemCode": "elixir_hp_v2_02",
          "chance": 0.7,
          "quantityRange": [
            1,
            2
          ]
        },
        {
          "itemCode": "elixir_mp_v2_02",
          "chance": 0.7,
          "quantityRange": [
            1,
            2
          ]
        },
        {
          "itemCode": "mat_scorching_grass",
          "chance": 0.85,
          "quantityRange": [
            2,
            4
          ]
        },
        {
          "itemCode": "mat_cinnabar_spirit_sand",
          "chance": 0.75,
          "quantityRange": [
            1,
            3
          ]
        },
        {
          "itemCode": "elixir_bt_zhuji",
          "chance": 0.25,
          "quantityRange": [
            1,
            1
          ]
        }
      ]
    },
    "firstClearMail": {
      "spiritStones": 600,
      "items": [
        {
          "itemCode": "elixir_bt_zhuji",
          "quantity": 2
        },
        {
          "itemCode": "elixir_exp_v2_01",
          "quantity": 2
        },
        {
          "itemCode": "token_solo_trial_pass",
          "quantity": 1
        }
      ]
    }
  },
  {
    "code": "solo_thunder_temper_cliff",
    "name": "淬雷剑崖",
    "description": "万剑引雷立于黑岩悬崖，破开雷傀守阵后迎战雷劫剑傀，产金丹高阶炼丹灵材与玄冰宫钥。",
    "requiredRealmOrder": 8,
    "staminaCost": 4,
    "dailyFreeAttempts": 2,
    "dailyExtraLimit": 3,
    "extraPassItemCode": "token_solo_trial_pass",
    "maxRoundsPerWave": 25,
    "background": "scenes/淬雷剑崖.webp",
    "boss": {
      "name": "雷劫剑傀",
      "title": "引雷断锋",
      "portrait": "actors/雷劫剑傀.png",
      "baseStats": {
        "maxHp": 9800,
        "atk": 295,
        "def": 165,
        "spd": 68
      }
    },
    "waves": [
      {
        "name": "引雷铁傀",
        "scale": 0.45
      },
      {
        "name": "断雷剑卫",
        "scale": 0.68
      },
      {
        "name": "雷劫剑傀",
        "scale": 1
      }
    ],
    "rewards": {
      "expRange": [
        11000,
        16000
      ],
      "spiritStonesRange": [
        1200,
        1800
      ],
      "drops": [
        {
          "itemCode": "mat_ancient_furnace_ember",
          "chance": 0.9,
          "quantityRange": [
            2,
            4
          ]
        },
        {
          "itemCode": "mat_thunder_wood",
          "chance": 0.85,
          "quantityRange": [
            2,
            3
          ]
        },
        {
          "itemCode": "elixir_dual_v2_04",
          "chance": 0.55,
          "quantityRange": [
            1,
            1
          ]
        },
        {
          "itemCode": "token_key_frost_palace",
          "chance": 0.3,
          "quantityRange": [
            1,
            1
          ]
        },
        {
          "itemCode": "elixir_ward_v2_02",
          "chance": 0.2,
          "quantityRange": [
            1,
            1
          ]
        }
      ]
    },
    "firstClearMail": {
      "spiritStones": 2800,
      "items": [
        {
          "itemCode": "elixir_perm_v2_jindan",
          "quantity": 2
        },
        {
          "itemCode": "token_key_frost_palace",
          "quantity": 2
        },
        {
          "itemCode": "token_solo_trial_pass",
          "quantity": 2
        }
      ]
    }
  },
  {
    "code": "solo_spirit_vein_abyss",
    "name": "灵脉深窟",
    "description": "地底灵晶古河纵横交错，连破灵石守卫后迎战噬灵石王，盛产化神期炼丹珍材与血煞魔令。",
    "requiredRealmOrder": 13,
    "staminaCost": 5,
    "dailyFreeAttempts": 2,
    "dailyExtraLimit": 3,
    "extraPassItemCode": "token_solo_trial_pass",
    "maxRoundsPerWave": 25,
    "background": "scenes/灵脉深窟.webp",
    "boss": {
      "name": "噬灵石王",
      "title": "地脉晶皇",
      "portrait": "actors/噬灵石王.png",
      "baseStats": {
        "maxHp": 46000,
        "atk": 880,
        "def": 520,
        "spd": 108
      }
    },
    "waves": [
      {
        "name": "晶岩守卫",
        "scale": 0.45
      },
      {
        "name": "灵脉巨像",
        "scale": 0.68
      },
      {
        "name": "噬灵石王",
        "scale": 1
      }
    ],
    "rewards": {
      "expRange": [
        38000,
        54000
      ],
      "spiritStonesRange": [
        3800,
        5600
      ],
      "drops": [
        {
          "itemCode": "mat_frost_mirror_crystal",
          "chance": 0.92,
          "quantityRange": [
            2,
            3
          ]
        },
        {
          "itemCode": "mat_star_jade_mushroom",
          "chance": 0.85,
          "quantityRange": [
            2,
            3
          ]
        },
        {
          "itemCode": "elixir_bt_lianxu",
          "chance": 0.22,
          "quantityRange": [
            1,
            1
          ]
        },
        {
          "itemCode": "token_key_blood_altar",
          "chance": 0.3,
          "quantityRange": [
            1,
            1
          ]
        },
        {
          "itemCode": "elixir_perm_v2_lianxu",
          "chance": 0.14,
          "quantityRange": [
            1,
            1
          ]
        }
      ]
    },
    "firstClearMail": {
      "spiritStones": 7500,
      "items": [
        {
          "itemCode": "elixir_bt_lianxu",
          "quantity": 2
        },
        {
          "itemCode": "token_key_blood_altar",
          "quantity": 2
        },
        {
          "itemCode": "token_solo_trial_pass",
          "quantity": 2
        }
      ]
    }
  },
  {
    "code": "solo_immortal_bone_tower",
    "name": "仙骨镇魂塔",
    "description": "贴满镇魂古符的玄石高塔，破开守塔冥将后直面镇魂古仙尸，产大乘期核心丹材与星河星匙。",
    "requiredRealmOrder": 19,
    "staminaCost": 6,
    "dailyFreeAttempts": 2,
    "dailyExtraLimit": 3,
    "extraPassItemCode": "token_solo_trial_pass",
    "maxRoundsPerWave": 25,
    "background": "scenes/仙骨镇魂塔.webp",
    "boss": {
      "name": "镇魂古仙尸",
      "title": "古符遗骸",
      "portrait": "actors/镇魂古仙尸.png",
      "baseStats": {
        "maxHp": 215000,
        "atk": 3450,
        "def": 1950,
        "spd": 172
      }
    },
    "waves": [
      {
        "name": "镇塔符卫",
        "scale": 0.45
      },
      {
        "name": "古棺冥将",
        "scale": 0.68
      },
      {
        "name": "镇魂古仙尸",
        "scale": 1
      }
    ],
    "rewards": {
      "expRange": [
        165000,
        235000
      ],
      "spiritStonesRange": [
        16500,
        24000
      ],
      "drops": [
        {
          "itemCode": "mat_nether_bone_essence",
          "chance": 0.95,
          "quantityRange": [
            2,
            4
          ]
        },
        {
          "itemCode": "mat_ghost_fire_lotus",
          "chance": 0.88,
          "quantityRange": [
            2,
            3
          ]
        },
        {
          "itemCode": "mat_void_moon_dew",
          "chance": 0.8,
          "quantityRange": [
            2,
            3
          ]
        },
        {
          "itemCode": "token_key_star_vault",
          "chance": 0.3,
          "quantityRange": [
            1,
            1
          ]
        },
        {
          "itemCode": "elixir_bt_zhenxian",
          "chance": 0.18,
          "quantityRange": [
            1,
            1
          ],
          "broadcast": true
        }
      ]
    },
    "firstClearMail": {
      "spiritStones": 28000,
      "items": [
        {
          "itemCode": "elixir_bt_zhenxian",
          "quantity": 2
        },
        {
          "itemCode": "token_key_star_vault",
          "quantity": 2
        },
        {
          "itemCode": "token_solo_trial_pass",
          "quantity": 2
        }
      ]
    }
  },
  {
    "code": "solo_primordial_dao_trial",
    "name": "鸿蒙问道台",
    "description": "太极八卦悬浮云巅的终极单人问道台，斩破道傀后迎战鸿蒙守道者，产太初源晶与飞升至宝。",
    "requiredRealmOrder": 22,
    "staminaCost": 6,
    "dailyFreeAttempts": 2,
    "dailyExtraLimit": 3,
    "extraPassItemCode": "token_solo_trial_pass",
    "maxRoundsPerWave": 25,
    "background": "scenes/鸿蒙问道台.webp",
    "boss": {
      "name": "鸿蒙守道者",
      "title": "太初执剑",
      "portrait": "actors/鸿蒙守道者.png",
      "baseStats": {
        "maxHp": 460000,
        "atk": 6800,
        "def": 3650,
        "spd": 218
      }
    },
    "waves": [
      {
        "name": "太极道傀",
        "scale": 0.45
      },
      {
        "name": "混沌护道使",
        "scale": 0.68
      },
      {
        "name": "鸿蒙守道者",
        "scale": 1
      }
    ],
    "rewards": {
      "expRange": [
        380000,
        540000
      ],
      "spiritStonesRange": [
        38000,
        56000
      ],
      "drops": [
        {
          "itemCode": "mat_taiyi_jade_marrow",
          "chance": 0.95,
          "quantityRange": [
            2,
            4
          ]
        },
        {
          "itemCode": "mat_primordial_moss",
          "chance": 0.9,
          "quantityRange": [
            2,
            3
          ]
        },
        {
          "itemCode": "mat_taichu_origin_crystal",
          "chance": 0.65,
          "quantityRange": [
            1,
            2
          ],
          "broadcast": true
        },
        {
          "itemCode": "token_key_taichu_court",
          "chance": 0.3,
          "quantityRange": [
            1,
            1
          ],
          "broadcast": true
        },
        {
          "itemCode": "elixir_bt_jinxian",
          "chance": 0.2,
          "quantityRange": [
            1,
            1
          ],
          "broadcast": true
        }
      ]
    },
    "firstClearMail": {
      "spiritStones": 65000,
      "items": [
        {
          "itemCode": "elixir_bt_jinxian",
          "quantity": 2
        },
        {
          "itemCode": "mat_taichu_origin_crystal",
          "quantity": 4
        },
        {
          "itemCode": "token_key_taichu_court",
          "quantity": 2
        },
        {
          "itemCode": "token_solo_trial_pass",
          "quantity": 2
        }
      ]
    }
  }
]
```

### 3.7 `server/src/main/resources/game-data/events.json` — 末尾追加 18 条高阶历练事件（每新图 3 条）

```json
[
  {
    "code": "evt_frost_gather",
    "regionCode": "frost_mirror_valley",
    "type": "GATHER",
    "weight": 32,
    "text": "你在寒渊镜湖冰裂处拾得数枚寒渊镜晶与冰玉幽兰。",
    "rewards": {
      "exp": 18000,
      "spiritStones": 2200,
      "items": [
        {
          "itemCode": "mat_frost_mirror_crystal",
          "quantity": 2
        },
        {
          "itemCode": "mat_ice_jade_orchid",
          "quantity": 1
        }
      ]
    }
  },
  {
    "code": "evt_frost_combat",
    "regionCode": "frost_mirror_valley",
    "type": "COMBAT",
    "weight": 46,
    "monsterCode": "monster_frost_spirit",
    "text": "冰柱后闪出一道霜影，冰晶雪魅持扇袭来！",
    "rewards": {
      "exp": 0,
      "spiritStones": 0,
      "items": []
    }
  },
  {
    "code": "evt_frost_choice",
    "regionCode": "frost_mirror_valley",
    "type": "CHOICE",
    "weight": 22,
    "text": "冰湖深处封存着一株千年雪髓灵根，寒气逼人。",
    "choices": [
      {
        "code": "melt_ice",
        "text": "运功破冰取根",
        "outcomeText": "你以灵力震裂坚冰，完好采得雪髓灵根。",
        "rewards": {
          "exp": 22000,
          "spiritStones": 1800,
          "items": [
            {
              "itemCode": "mat_snow_marrow_root",
              "quantity": 2
            }
          ]
        }
      },
      {
        "code": "meditate_ice",
        "text": "静坐湖畔感悟寒意",
        "outcomeText": "冰心澄澈，修为小有精进。",
        "rewards": {
          "exp": 32000,
          "spiritStones": 1200,
          "items": [
            {
              "itemCode": "elixir_mp_v2_06",
              "quantity": 1
            }
          ]
        }
      }
    ],
    "rewards": {
      "exp": 0,
      "spiritStones": 0,
      "items": []
    }
  },
  {
    "code": "evt_nether_gather",
    "regionCode": "nether_bone_sea",
    "type": "GATHER",
    "weight": 30,
    "text": "古兽遗骸阴影下幽光闪烁，你采得幽冥骨精与冥火鬼莲。",
    "rewards": {
      "exp": 42000,
      "spiritStones": 4800,
      "items": [
        {
          "itemCode": "mat_nether_bone_essence",
          "quantity": 2
        },
        {
          "itemCode": "mat_ghost_fire_lotus",
          "quantity": 1
        }
      ]
    }
  },
  {
    "code": "evt_nether_combat",
    "regionCode": "nether_bone_sea",
    "type": "COMBAT",
    "weight": 48,
    "monsterCode": "monster_nether_bone_dragon",
    "text": "苍茫冥雾翻涌，一头幽冥骨龙昂首嘶鸣扑杀而来！",
    "rewards": {
      "exp": 0,
      "spiritStones": 0,
      "items": []
    }
  },
  {
    "code": "evt_nether_choice",
    "regionCode": "nether_bone_sea",
    "type": "CHOICE",
    "weight": 22,
    "text": "荒原残塔下埋着一枚古丹师遗留的暗金丹匣。",
    "choices": [
      {
        "code": "open_box",
        "text": "破除禁制启匣",
        "outcomeText": "匣中封存着完好的冥火灵材与战丹。",
        "rewards": {
          "exp": 48000,
          "spiritStones": 5500,
          "items": [
            {
              "itemCode": "mat_ghost_fire_lotus",
              "quantity": 2
            },
            {
              "itemCode": "elixir_berserk_v2_04",
              "quantity": 1
            }
          ]
        }
      },
      {
        "code": "salute_bone",
        "text": "行道礼祭奠古修",
        "outcomeText": "残魂轻叹化作灵息汇入丹田。",
        "rewards": {
          "exp": 76000,
          "spiritStones": 3000,
          "items": []
        }
      }
    ],
    "rewards": {
      "exp": 0,
      "spiritStones": 0,
      "items": []
    }
  },
  {
    "code": "evt_burn_gather",
    "regionCode": "burning_cloud_peaks",
    "type": "GATHER",
    "weight": 30,
    "text": "赤霞岩壁间火灵凝聚，你摘得焚云朱果与赤岳玄核。",
    "rewards": {
      "exp": 88000,
      "spiritStones": 9600,
      "items": [
        {
          "itemCode": "mat_burning_cloud_fruit",
          "quantity": 2
        },
        {
          "itemCode": "mat_crimson_basalt_core",
          "quantity": 1
        }
      ]
    }
  },
  {
    "code": "evt_burn_combat",
    "regionCode": "burning_cloud_peaks",
    "type": "COMBAT",
    "weight": 48,
    "monsterCode": "monster_burning_spirit",
    "text": "云海霞火倒卷，赤岳火灵手提炎枪拦路！",
    "rewards": {
      "exp": 0,
      "spiritStones": 0,
      "items": []
    }
  },
  {
    "code": "evt_burn_choice",
    "regionCode": "burning_cloud_peaks",
    "type": "CHOICE",
    "weight": 22,
    "text": "绝峰古炉遗迹尚余暗红灵炭，隐隐有丹香逸出。",
    "choices": [
      {
        "code": "collect_ember",
        "text": "收取古炉余烬",
        "outcomeText": "收得上乘古炉余烬与朱砂灵砂。",
        "rewards": {
          "exp": 95000,
          "spiritStones": 11000,
          "items": [
            {
              "itemCode": "mat_ancient_furnace_ember",
              "quantity": 3
            }
          ]
        }
      },
      {
        "code": "temper_body",
        "text": "借霞火淬炼气血",
        "outcomeText": "肉身气血翻涌，修为大增。",
        "rewards": {
          "exp": 145000,
          "spiritStones": 6000,
          "items": [
            {
              "itemCode": "elixir_hp_v2_08",
              "quantity": 1
            }
          ]
        }
      }
    ],
    "rewards": {
      "exp": 0,
      "spiritStones": 0,
      "items": []
    }
  },
  {
    "code": "evt_star_gather",
    "regionCode": "starfall_ancient_domain",
    "type": "GATHER",
    "weight": 30,
    "text": "陨坑裂隙中星辉点点，你收得陨星玄铁与虚月银露。",
    "rewards": {
      "exp": 155000,
      "spiritStones": 16500,
      "items": [
        {
          "itemCode": "mat_starfall_iron",
          "quantity": 2
        },
        {
          "itemCode": "mat_void_moon_dew",
          "quantity": 2
        }
      ]
    }
  },
  {
    "code": "evt_star_combat",
    "regionCode": "starfall_ancient_domain",
    "type": "COMBAT",
    "weight": 48,
    "monsterCode": "monster_starfall_golem",
    "text": "巨型陨石轰然站起，陨星石魔挥拳震裂大地！",
    "rewards": {
      "exp": 0,
      "spiritStones": 0,
      "items": []
    }
  },
  {
    "code": "evt_star_choice",
    "regionCode": "starfall_ancient_domain",
    "type": "CHOICE",
    "weight": 22,
    "text": "一座残破星盘正对银河，洒下点点淡金星尘。",
    "choices": [
      {
        "code": "gather_dust",
        "text": "以玉瓶接取星尘",
        "outcomeText": "满瓶星盘星尘与墨玉星芝入手。",
        "rewards": {
          "exp": 175000,
          "spiritStones": 18000,
          "items": [
            {
              "itemCode": "mat_astral_dust",
              "quantity": 2
            },
            {
              "itemCode": "mat_star_jade_mushroom",
              "quantity": 2
            }
          ]
        }
      },
      {
        "code": "comprehend_star",
        "text": "观星悟道半刻",
        "outcomeText": "神识澄明，修为骤进。",
        "rewards": {
          "exp": 260000,
          "spiritStones": 10000,
          "items": []
        }
      }
    ],
    "rewards": {
      "exp": 0,
      "spiritStones": 0,
      "items": []
    }
  },
  {
    "code": "evt_taiyi_gather",
    "regionCode": "celestial_jade_terrace",
    "type": "GATHER",
    "weight": 32,
    "text": "瑶台玉阶灵泉旁云雾缭绕，你采得太乙玉髓与九叶仙参。",
    "rewards": {
      "exp": 265000,
      "spiritStones": 28000,
      "items": [
        {
          "itemCode": "mat_taiyi_jade_marrow",
          "quantity": 2
        },
        {
          "itemCode": "mat_nine_petal_ginseng",
          "quantity": 1
        }
      ]
    }
  },
  {
    "code": "evt_taiyi_combat",
    "regionCode": "celestial_jade_terrace",
    "type": "COMBAT",
    "weight": 46,
    "monsterCode": "monster_primordial_beast",
    "text": "云瀑之上瑞兽踏雾而来，鸿蒙灵兽欲试你真仙剑锋！",
    "rewards": {
      "exp": 0,
      "spiritStones": 0,
      "items": []
    }
  },
  {
    "code": "evt_taiyi_choice",
    "regionCode": "celestial_jade_terrace",
    "type": "CHOICE",
    "weight": 22,
    "text": "八角仙亭石案上留有一盏未冷的碧玉仙露。",
    "choices": [
      {
        "code": "drink_tea",
        "text": "举盏品饮仙露",
        "outcomeText": "灵息贯通百脉，修为大进。",
        "rewards": {
          "exp": 390000,
          "spiritStones": 22000,
          "items": [
            {
              "itemCode": "elixir_dual_v2_09",
              "quantity": 1
            }
          ]
        }
      },
      {
        "code": "take_marrow",
        "text": "采亭旁太乙玉髓",
        "outcomeText": "收得凝炼太乙玉髓与星河灵珠。",
        "rewards": {
          "exp": 280000,
          "spiritStones": 30000,
          "items": [
            {
              "itemCode": "mat_taiyi_jade_marrow",
              "quantity": 2
            },
            {
              "itemCode": "mat_nebula_pearl",
              "quantity": 1
            }
          ]
        }
      }
    ],
    "rewards": {
      "exp": 0,
      "spiritStones": 0,
      "items": []
    }
  },
  {
    "code": "evt_primordial_gather",
    "regionCode": "primordial_chaos_wilds",
    "type": "GATHER",
    "weight": 32,
    "text": "太初浮岩灵流交汇处，你收获鸿蒙灵苔与金纹道果。",
    "rewards": {
      "exp": 420000,
      "spiritStones": 45000,
      "items": [
        {
          "itemCode": "mat_primordial_moss",
          "quantity": 2
        },
        {
          "itemCode": "mat_golden_dao_fruit",
          "quantity": 2
        }
      ]
    }
  },
  {
    "code": "evt_primordial_combat",
    "regionCode": "primordial_chaos_wilds",
    "type": "COMBAT",
    "weight": 46,
    "monsterCode": "monster_primordial_beast",
    "text": "金河云海激荡，一尊镇守太初灵脉的鸿蒙灵兽现身！",
    "rewards": {
      "exp": 0,
      "spiritStones": 0,
      "items": []
    }
  },
  {
    "code": "evt_primordial_choice",
    "regionCode": "primordial_chaos_wilds",
    "type": "CHOICE",
    "weight": 22,
    "text": "浮空道石裂开一线金光，显露出凝结万载的太初源晶。",
    "choices": [
      {
        "code": "harvest_crystal",
        "text": "以道力摄取源晶",
        "outcomeText": "太初源晶落入储物袋中！",
        "rewards": {
          "exp": 460000,
          "spiritStones": 50000,
          "items": [
            {
              "itemCode": "mat_taichu_origin_crystal",
              "quantity": 2
            }
          ]
        }
      },
      {
        "code": "absorb_qi",
        "text": "引鸿蒙道气入体",
        "outcomeText": "道心通明，修为暴涨。",
        "rewards": {
          "exp": 680000,
          "spiritStones": 32000,
          "items": [
            {
              "itemCode": "elixir_hp_v2_10",
              "quantity": 1
            }
          ]
        }
      }
    ],
    "rewards": {
      "exp": 0,
      "spiritStones": 0,
      "items": []
    }
  }
]
```

---

## Phase 4：前端「挂机地动态封面切换」与「百丹炼丹炉」交互升级

### 4.1 挂机地动态切换封面（`web/src/views/GameShell.vue` & `web/src/types.ts`）

1. 在 `web/src/types.ts` 的 `Region` 接口中补充可选字段：`idleCover?: string`。
2. 修改 `web/src/views/GameShell.vue` 的 `backdrop` 计算属性（约 L56–L60），让 `/idle` **随 `store.player.idleRegionCode` 实时切换封面**：
   ```ts
   const backdrop = useSceneBackground(() => {
     const path = router.currentRoute.value.path
     if (path === '/idle') {
       const idleRegion = gameData.bundle?.regions.find(r => r.code === store.player?.idleRegionCode)
       const cover = idleRegion?.idleCover
         || (idleRegion && idleRegion.code !== 'wild_bluestone' ? idleRegion.background : 'scenes/灵泉洞府.webp')
       return assetUrl(cover)
     }
     if (path === '/explore') {
       const region = gameData.bundle?.regions.find(r => r.code === (journal.exploreRegionCode || store.player?.idleRegionCode))
       if (region?.background) return assetUrl(region.background)
     }
     return assetUrl('scenes/' + (routeScenes[path] ?? '秘境试炼台') + '.webp')
   })
   ```
3. 为全屏场景底图层（`mountain.css` 中背景层）增加平滑过渡：`transition: background-image 0.45s ease-in-out, opacity 0.35s ease;`（同时在切换挂机地时通过 `preloadAsset` 预加载目标封面，杜绝闪黑）。

### 4.2 「切换挂机地」弹窗封面可视化卡片（`web/src/views/JourneyView.vue`）

将 `chooseRegion` 弹窗（`寻一处灵地`）由纯文字按钮升级为 **2 列暗墨封面预览卡**：
- 每张卡以 `useSceneBackground` / `assetUrl(region.idleCover || region.background)` 渲染 `16:9` 缩略封面图 + 暗角渐变；
- 右上角标注当前状态（「正在此地修行」亮金细边 / 未解锁标注 `第 X 阶解锁` 灰态）；
- 底部显示每分钟 `修为` 与 `灵石` 挂机产出，点击即可一键结算并切换挂机地与主界面封面。

### 4.3 「百丹炼丹炉」分类筛选与搜索优化（`web/src/components/AlchemyFurnace.vue`）

丹方从 `42` 扩充至 **`142`** 后，必须在炼丹炉左侧列表顶部增加轻量过滤条（暗墨细金极简风格）：
- **分类页签**：`全部` / `气血灵力`（`HEAL`/`RESTORE_MP`/`DUAL_RECOVERY`）/ `战斗增益`（`ATTACK_BUFF`/`DEFENSE_BUFF`/`SPD_BUFF`/`SHIELD_BUFF`/`BERSERK_BUFF`）/ `永久淬体`（`PERMANENT_STAT`）/ `破境渡劫`（`BREAKTHROUGH_RATE_BONUS`/`THUNDER_WARD`）/ `悟道秘境`（`EXP_BUFF`/`RAID_REVIVE`/`RAID_IMMORTAL_TEA`）；
- **品阶筛选 / 关键词搜索框**（按丹名或材料名模糊搜索）+ 勾选「仅看材料充足可炼」快捷开关；
- 所有新版 `128px` 丹药与材料图标统一使用 `image-rendering: auto;` 保证高清暗墨质感。

### 4.4 「战斗丹匣」与「储物袋」体验核验

- `BattlePanel.vue` 的「随身丹匣」已支持 `全部 / 恢复 / 增益` 分类与滚动网格，确认新增 72 种战斗可用丹药均能正常归类显示、服用与钉选至 `Q/W/E`；
- `InventoryPanel.vue` 确认 20 种新材料、5 枚新钥匙与 100 种新丹药在对应分类页签下清晰展示且图标 `image-rendering: auto;`。

---

## Phase 5：本地全量校验、浏览器实测与远程部署验收

### 5.1 本地自动化校验（全部全绿后方可发布）

```powershell
# 1. 后端单测与全量 GameDataRegistry / AlchemyCatalog 校验
cd server
mvn test

# 2. 前端资源契约（491 文件 / 480 CDN）、战斗单测、API 契约与构建
cd ..\web
npm.cmd run test:assets
npm.cmd run test:combat
npm.cmd run api:check
npm.cmd run build
```

### 5.2 浏览器实机验收要点

1. **挂机封面联动**：在 `/idle` 点击「切换挂机地」，依次切换 `青石荒野`（灵泉洞府）→ `幽雾竹林` → `寒渊镜谷` → `鸿蒙初境`，确认主界面全屏背景平滑切换且无黑屏/404。
2. **百丹炼丹炉**：打开炼丹炉确认共 `142` 张丹方，测试分类页签、关键词搜索与「仅看可炼」，炼制 1 颗新丹药并在储物袋/战斗丹匣中正常使用。
3. **12 组队秘境 & 8 单人副本**：确认 `/secret` 左侧列出全部 12 座组队秘境（含 5 座新秘境与新钥匙/首领）、`/solo-dungeon` 列出全部 8 座单人副本（含 5 座新单人本与新首领/首通礼匣），并实测挑战 1 次新单人本确认回放与首通飞书正常。
4. **远程部署**：按 [AGENTS.md](../AGENTS.md) §4.3 发布至测试服务器 `wangcheng-test`，确认 `/actuator/health` 与 `/healthz` 全绿并输出 4 项脱敏汇报。
