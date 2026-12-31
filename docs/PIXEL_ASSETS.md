# 像素素材切图清单与定位

## 当前运行时资产命名

`web/public/assets/` 当前包含 305 个运行时素材，总计 40,536,473 字节。原有 287 个文件按
[`ASSET_RENAME_GUIDE.md`](ASSET_RENAME_GUIDE.md) 统一映射，另有 18 张图片来自
[v1.0.0 境界与副本扩展](V100_REALM_DUNGEON_EXPANSION_PLAN.md)。批量重命名保留了每份文件的 SHA-256，
不改动 `assets/pixel/` 原图和 `assets/video/raw/` 源视频。前端通过 `web/src/utils/assets.ts`
构造并 UTF-8 编码资源 URL，游戏配置中的业务 `code` 保持原样。

使用 `npm --prefix web run build` 构建前端，使用 `npm --prefix web run test:assets`
验证 305 个本地文件和 286 条 CDN 映射。生产预览可将 `STATIC_BASE_URL` 设为站点地址，再运行 `node scripts/verify-static-assets.mjs`，
检查公开文件的 SHA-256、MIME、SPA 路由和构建资源。

## v0.2.5 生成记录（历史数据）

v0.2.5 归档时有 121 个运行时文件，共 23,727,733 字节。按[扩展计划](V02_OPTIMIZATION_PLAN.md)的统计方式，v0.2 已有 86 份，加上当时新增的 33 张图片为 119 份，再计入落雷的两种视频格式得到 121 份。

| 生成步骤 | 产物 | 数量 |
| --- | --- | ---: |
| `slice_pixel_assets.py` | 11 张场景、60 枚图标、12 张立绘、3 张头像、24 张战斗特效 | 110 |
| `encode_scene_videos.py` | 洞府视频首帧 1 张，3 组场景循环和 2 组特效各有 MP4、WebM 两种格式 | 11 |

### 新增原图和切图位置

用户提供的 7 张 JPEG 原图均为 2720×1530，保存在 `assets/pixel/`。下表按先行后列列出图集内容。表中业务 code 继续使用英文字段。运行时素材文件名采用当前映射指南中的名称。

| 原图相对路径 | 产物或格位顺序 | 数量 |
| --- | --- | ---: |
| `scenes/scene-thunder-abyss.jpg` | `scenes/落雷绝渊.webp`，落雷绝渊及紫霄雷宫预览 | 1 |
| `scenes/scene-void-star-sea.jpg` | `scenes/太虚星海.webp`，太虚星海、赤炎龙墟及混沌仙墟预览 | 1 |
| `sprites/sprites-v025-monsters-1x3.jpg` | `monster_thunder_leopard`、`monster_flame_wyrm`、`monster_void_sword_spirit` | 3 |
| `sprites/sprites-v025-elixirs-mats-2x4.jpg` | 首行 `elixir_hp_medium`、`elixir_mp_medium`、`elixir_thunder_ward`、`elixir_yuanying`<br>次行 `elixir_huashen`、`elixir_dujie`、`mat_thunder_wood`、`mat_star_sand` | 8 |
| `sprites/sprites-v025-equips-items-2x4.jpg` | 首行 `equip_frost_armor`、`equip_thunder_spear`、`equip_tribulation_jade`、`equip_nine_nether_seal`<br>次行 `equip_chaos_lotus_lamp`、`equip_nine_heavens_sword`、`item_lightning_talisman`、`item_substitute_doll` | 8 |
| `sprites/sprites-v025-skills-keys-2x4.jpg` | 首行 `cult_purple_star`、`cult_chaos_sutra`、`skill_frost_prison`、`skill_fire_lotus`<br>次行 `skill_star_aegis`、`key_thunder_palace`、`key_dragon_ruin`、`key_chaos_gate` | 8 |
| `sprites/sprites-v025-system-1x4.jpg` | `mat_dragon_marrow`、`recycle_furnace`、`tribulation_cloud`、`escape_ward` | 4 |

场景默认最近邻缩放到 1280×720，编码为无损 WebP。妖兽使用 256×256 透明 PNG，底部居中。新增图标使用 128×128 透明 PNG，四周至少留 6 px 给品阶框。去底从图格外缘开始，只清理与外部连通的背景，保留主体内的浅色细节。旧图标沿用原有回纹框。

### 天劫落雷

原片为 `assets/video/raw/fx-tribulation-lightning.mp4`。运行时在 `web/public/assets/video/` 提供 VP9 WebM（883,017 字节）和 H.264 MP4（897,443 字节）。两者均为 1280×720、18 fps、无音轨，每个文件上限为 1,000,000 字节。`TribulationPanel.vue` 在落雷时以 `screen` 混合模式叠加特效，渡劫成功再播放破境短片。系统减动、游戏减动或省流时停播。

### 重切与验证

在仓库根目录使用已安装 Pillow 的 Python 环境，视频编码和校验还需要 FFmpeg 或 `imageio-ffmpeg`。保留仓库中的旧视频和洞府首帧时，可以只重压落雷。若要重建全部视频和首帧，去掉 `--only fx-tribulation-lightning`。

```powershell
$python = '.\.local\pixel-venv\Scripts\python.exe'
& $python scripts/slice_pixel_assets.py
& $python scripts/encode_scene_videos.py --only fx-tribulation-lightning
& $python scripts/encode_scene_videos.py --verify-only
& $python scripts/verify_pixel_assets.py --report .local/v025-assets.json --preview-dir .local/v025-preview
```

只检查现有产物时可直接执行最后一条命令。报告记录 28 张原图与 121 份成品的 SHA-256，检查图集格位、透明通道、立绘锚点、场景像素、视频规格，以及物品、功法、妖兽和地区的配置引用。`actors-checker.png`、`actors-light.png`、`actors-dark.png` 均包含全部 12 张立绘。2026-12-13 使用 `--output-dir .local/v025-reslice` 独立重切，110 张图片与运行时成品逐字节一致。

生产构建后可另开终端运行 `npm --prefix web run preview -- --port 4185 --strictPort`，再从仓库根目录检查所有公开文件及应用入口。

```powershell
$env:STATIC_BASE_URL = 'http://127.0.0.1:4185'
node scripts/verify-static-assets.mjs
```

## 历史记录 · v0.1 Opt-2

以下保留 `EXECUTION_PLAN.md` 第二节与 `V01_OPTIMIZATION_PLAN.md` Opt-2 的原始切图记录。当时共 38 份，含 6 张背景、20 枚图标、9 张完整立绘、3 张头像。当前版本请使用上方的清单与验证步骤。

### Opt-2 新增原图与产物

| 原图（相对 `assets/pixel/`） | 输入尺寸 | 产物（相对 `web/public/assets/`） | 输出规格 |
| --- | --- | --- | --- |
| `scenes/scene-mist-bamboo.jpg` | 1344×756 | `scenes/scene-mist-bamboo.webp` | 1280×720 无损 WebP |
| `scenes/scene-crimson-ridge.jpg` | 1344×756 | `scenes/scene-crimson-ridge.webp` | 1280×720 无损 WebP |
| `scenes/scene-secret-sword-tomb.jpg` | 1344×756 | `scenes/scene-secret-sword-tomb.webp` | 1280×720 无损 WebP |
| `scenes/scene-ranking-hall.jpg` | 1344×756 | `scenes/scene-ranking-hall.webp` | 1280×720 无损 WebP |
| `sprites/sprites-actors-meditate-1x3.jpg` | 1344×756 | 下表 3 张打坐立绘 | 256×256 RGBA PNG，底部居中 |
| `sprites/sprites-icons-extra-2x2.jpg` | 1024×1024 | 下表 4 枚图标 | 128×128 不透明 PNG，保留回纹框 |

打坐图为 1 行 3 列，每格 448×756，坐标均为从 0 起算的 `(row, col)`。

| 坐标 | 产物 | 去底 RGB 欧氏距离上限 |
| --- | --- | --- |
| (0,0) | `actors/actor_cultivator_cyan_meditate.png` | 8 |
| (0,1) | `actors/actor_cultivator_white_meditate.png` | 10 |
| (0,2) | `actors/actor_cultivator_elder_meditate.png` | 8 |

新图标为 2 行 2 列，每格 512×512。

| 坐标 | 产物 | 用途/数据绑定 |
| --- | --- | --- |
| (0,0) | `icons/icon_rank_trophy.png` | 天骄榜导航，金辉玉碑 |
| (0,1) | `icons/icon_elixir_tonic.png` | `elixir_minor_tonic.icon` |
| (1,0) | `icons/icon_book_azure.png` | `book_azure_cultivation.icon` |
| (1,1) | `icons/icon_book_thunder.png` | `book_thunder_skill.icon` |

`items.json` 的 icon 字段只存文件名。`regions.json` 的 background 存 `scenes/...webp`：
青石荒野、幽雾竹林、赤炎古道和太虚剑冢分别使用 `青石荒野.webp`、`幽雾竹林.webp`、
`赤炎古道.webp` 和 `太虚剑冢.webp`。
四区 `exploreStaminaCost` 均为 1，由素材任务统一写入，避免并行覆盖。

### 处理规则与旧素材保护

背景默认 NEAREST 缩放并无损编码；可选择 `--scene-resample lanczos`，验证时须传相同参数。
图标只紧裁外围深灰边距，保留装饰框和内部底色；角色始终使用 NEAREST 与二值 alpha。
去底仅从四边按原始四角颜色进行四向泛洪，不做全局颜色替换，不按相邻像素漂移容差。
新打坐图低容差保留头发、青衣靴子与长老黑袍；只清除暴露于外部透明区的孤立 1–2 像素
JPEG 碎点，保留八向相连轮廓与封闭内部暗纹。透明像素隐藏 RGB 均清零。

原有 27 份产物的命名与像素处理保持不变，包括狼尾/石傀共享切格边界 x=720、
六角色独立容差 `(12,12,10,10,12,28)`、边缘邻格碎片清理和头像焦点。
脚本只覆盖清单中的命名文件，保留输出目录其他文件；全部原图预检通过后才开始写入。
缺图会一次列出缺失路径；分辨率错误明确给出实际/预期尺寸并拒绝错位切图。

### 本地重切与校验

在仓库根目录用已有 Pillow 环境运行（无需激活或全局安装）：

```powershell
.local/pixel-venv/Scripts/python.exe scripts/slice_pixel_assets.py
.local/pixel-venv/Scripts/python.exe scripts/verify_pixel_assets.py --report .local/pixel-opt2/report.json --preview-dir .local/pixel-opt2/previews
```

默认输入输出按脚本所在仓库解析，与当前工作目录无关。支持 `--source-dir` / `--output-dir`；
校验可用 `--data-dir` 指向另一个 `game-data` 目录。
报告记录 10 张原图与 38 份产物的 SHA-256、尺寸、透明度、源裁剪范围和配置绑定。
校验包含旧暗纹/狼尾/石傀回归、新打坐 11 处 3×3 暗色块、底部居中、角点/源图四边、
隐藏 RGB、透明连通性、图标精确格位/回纹框、无损场景像素和四区消耗值。

预览包括 `actors-checker.png`、`actors-light.png`、`actors-dark.png`、`icons.png`、
`avatars.png`、`scenes.png` 和三张 `cave-actor_cultivator_*_meditate.png`。
这些 QA 文件写入忽略的 `.local/`，不作为线上素材。

2026-12-11 验证结果：38/38 产物通过，总计 7,483,617 字节；在另一工作目录重切至独立
目录后，38 份文件 SHA-256 全部一致，原 27 份与修改前逐字节一致。缺少 6 张新原图、
图集尺寸错误、产物缺失三类失败测试均能非零退出并给出清晰路径，输入预检失败没有写入
半套素材。已目视检查浅底/深底/棋盘格、图标/场景拼图及三角色蒲团合成。
复现与失败测试明细分别为 `.local/pixel-opt2/reproducibility.json`、
`.local/pixel-opt2/failure-tests.json`。

### 前端贴图定位建议

洞府通过 `actorMeditatePath(player.avatarCode)` 读取打坐立绘，加载失败时回退原站姿。
透明画布已底部居中，可用 `transform: translate(-50%, -100%)` 将底部中点对齐蒲团。
在完整 1280×720 洞府背景内建议底部中点 `(794,520)`，即 `left:62.03%`、`top:72.22%`，
画布边长约 176px（背景宽度的 13.75%）；三名角色的合成参考均在预览目录。
若使用 `background-size:cover`，定位必须跟随背景缩放与裁切偏移，不能直接套用容器百分比：
`s=max(W/1280,H/720)`，`dx=(W-1280*s)/2`、`dy=(H-720*s)/2`，
底部中点为 `(dx+794*s,dy+520*s)`，画布边长为 `176*s`。

剑冢使用完整场景预览；天骄榜图标和场景由 `assetUrl()` 按映射指南解析。榜单横幅建议 `object-position:50% 43%`，
以保留中央仙碑；标题/数据宜在独立信息层，避免覆盖碑身。上述为素材接入建议，
图标与场景 URL 不应直接拼接旧文件名。
