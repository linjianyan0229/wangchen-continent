# 像素素材切图清单与定位

依据 `EXECUTION_PLAN.md` 第二节与 `V01_OPTIMIZATION_PLAN.md` Opt-2。
原图在 `assets/pixel/`，运行时产物在 `web/public/assets/`，浏览器引用前缀为 `/assets/`。
共 38 份：6 张背景、20 枚图标、9 张完整立绘、3 张头像。

## Opt-2 新增原图与产物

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
青石荒野保留 `scene-explore-wild.webp`，其余三区分别绑定竹林、赤炎古道、剑冢背景。
四区 `exploreStaminaCost` 均为 1，由素材任务统一写入，避免并行覆盖。

## 处理规则与旧素材保护

背景默认 NEAREST 缩放并无损编码；可选择 `--scene-resample lanczos`，验证时须传相同参数。
图标只紧裁外围深灰边距，保留装饰框和内部底色；角色始终使用 NEAREST 与二值 alpha。
去底仅从四边按原始四角颜色进行四向泛洪，不做全局颜色替换，不按相邻像素漂移容差。
新打坐图低容差保留头发、青衣靴子与长老黑袍；只清除暴露于外部透明区的孤立 1–2 像素
JPEG 碎点，保留八向相连轮廓与封闭内部暗纹。透明像素隐藏 RGB 均清零。

原有 27 份产物的命名与像素处理保持不变，包括狼尾/石傀共享切格边界 x=720、
六角色独立容差 `(12,12,10,10,12,28)`、边缘邻格碎片清理和头像焦点。
脚本只覆盖清单中的命名文件，保留输出目录其他文件；全部原图预检通过后才开始写入。
缺图会一次列出缺失路径；分辨率错误明确给出实际/预期尺寸并拒绝错位切图。

## 本地重切与校验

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

## 前端贴图定位建议

洞府使用 `/assets/actors/${player.avatarCode}_meditate.png`，加载失败时回退原站姿。
透明画布已底部居中，可用 `transform: translate(-50%, -100%)` 将底部中点对齐蒲团。
在完整 1280×720 洞府背景内建议底部中点 `(794,520)`，即 `left:62.03%`、`top:72.22%`，
画布边长约 176px（背景宽度的 13.75%）；三名角色的合成参考均在预览目录。
若使用 `background-size:cover`，定位必须跟随背景缩放与裁切偏移，不能直接套用容器百分比：
`s=max(W/1280,H/720)`，`dx=(W-1280*s)/2`、`dy=(H-720*s)/2`，
底部中点为 `(dx+794*s,dy+520*s)`，画布边长为 `176*s`。

剑冢使用完整场景预览；天骄榜使用 `/assets/icons/icon_rank_trophy.png` 和
`/assets/scenes/scene-ranking-hall.webp`。榜单横幅建议 `object-position:50% 43%`，
以保留中央仙碑；标题/数据宜在独立信息层，避免覆盖碑身。上述为素材接入建议，
本任务不修改 Vue、Java 或工作流。
