# v0.1.x 洞府对齐与战斗演出验收记录

日期：2026-12-12。依据：`docs/V01_COMBAT_JUICE_PLAN.md`。

本次按切图、洞府对齐、结构化事件、前端演出的顺序完成实现。浏览器通过 Chrome 插件访问本地 `http://127.0.0.1:5182`，后端为 `18082`、隔离数据库为 `combat_juice_test`。角色均为合成验收数据；未修改生产玩家数据。本节记录本地验收，v0.1.3 发布与部署结果见下文。

## 自动检查

| 检查 | 结果 |
| --- | --- |
| `scripts/slice_pixel_assets.py` | 6 组原图切出 24 张 256×256 RGBA；既有素材无变化 |
| `scripts/verify_pixel_assets.py` | 62/62 通过；20 张 glow alpha、4 张边界 BFS；尺寸、透明边、有效前景、暗部保护和数据绑定通过 |
| `.\scripts\verify-local.ps1` | 274 单元测试、119 集成测试；失败/错误/跳过均为 0，BUILD SUCCESS |
| `npm --prefix web run api:check` | 离线 OpenAPI 快照与生成类型一致 |
| `api:check:live -- --url http://127.0.0.1:18082/v3/api-docs` | 运行中契约一致 |
| 编排测试 | 全部 15 项动作映射、资源存在、事件归属、旧战报顺序与滚动窗口、命中 HP/MP/护盾、不可变性、逃跑和时长通过 |
| 面板运行测试 | 15/15；编译实际 script setup，覆盖终局、4410、重复 revision、恢复 HUD、卸载与中途动态偏好 |
| VFX 真实模板运行测试 | 23/23；15 映射 × 4 阶段、实际资源、实体混合、护盾分层与原生左向素材通过 |
| Web Audio 测试 | 17/17；8 组音效、可信交互解锁、静音、调度、取消与重挂通过 |
| `npm --prefix web run test:combat` | 编排检查及上述 55 项运行测试全部通过，0 失败/跳过 |
| `npm --prefix web run build` | vue-tsc 与 Vite 生产构建通过 |
| `git diff --check` | 通过 |

后端全测日志：`.local/combat-full-verify.log`；素材校验报告：`.local/combat-juice-assets.json`。`.local` 为忽略目录，不进入交付。

## 浏览器布局验收

三种打坐形象（青衣、白衣、老者）均逐一检查四档尺寸。下表为场景画布坐标系中的测量值，细微差异来自 CSS 子像素取整。

| 视口 | 打坐中心 X / 底缘 Y | 打坐高度 | 探索中心 X / 底缘 Y / 高度 | 横向溢出 |
| --- | --- | --- | --- | --- |
| 390×844 | 61.8984% / 72.5000% | 约 31% | 50% / 87.9997% / 41.9975% | 无 |
| 768×1024 | 61.8999% / 72.4992% | 约 31% | 50% / 87.9963% / 41.9975% | 无 |
| 1440×900 | 61.9000% / 72.5000% | 约 31% | 50% / 88% / 42% | 无 |
| 1920×1080 | 61.8995% / 72.5000% | 约 31% | 50% / 87.9983% / 41.9996% | 无 |

打坐截图中三形象均位于石蒲团正中，缩放共用 16:9 投影画布；手机采用 0.60 水平焦点。探索站立锚点四档稳定。战斗四档均无横向溢出，手机和平板允许面板内部纵向滚动。1440×900 时战报面板实测 top=615.61、bottom=880，完整落在首屏；1920×1080 时 bottom=1060。

## 浏览器真实战斗验收

通过正常探索入口随机遭遇妖狼、石傀与灵鹿，使用隔离角色预设数值延长或缩短战斗，未改动正式事件权重或妖兽配置。DOM 采样直接读取渲染状态，未向页面注入游戏状态。

| 内容 | 观察结果 |
| --- | --- |
| 普攻、青锋剑气、九霄引雷诀 | CAST → RELEASE → IMPACT → FINISH；普攻桌面突进 56px；闪白、受击、轻中重震屏与命中 VFX 正常 |
| 八卦护体金光、回春灵符 | 护罩成形、低透明呼吸、灵符 normal 混合、治疗光柱正常 |
| 回春丹、回灵丹、凝元散 | 完整四阶段；先服药后敌方动作；回血、回蓝与增益飘字均在 IMPACT 出现 |
| 妖狼扑击、血啸扑咬 | 按真实顺序反击，爪痕及重击反馈正常 |
| 石傀磐石护体、山岩重拳 | 第 3/6 回合分别触发；岩石帧 normal、护体光与重拳分层正常 |
| 灵鹿青冥灵光、鹿角剑波 | 第 3/6 回合分别触发；回血与护罩在 IMPACT 同步，左向弹道与命中分层正常 |
| 护盾吸收与破盾 | 实测护盾 14 被吸收，气血 -18；同一 IMPACT 显示格挡波、碎盾帧与三行飘字；常驻罩同步消失 |
| 命中同步 | CAST/RELEASE 血蓝保持旧值，IMPACT 更新血蓝并弹数字；结束后对齐权威快照 |
| 逃跑 | 成功遁雾 normal，四阶段结束后出现离场结果；失败分支由单元/运行测试覆盖 |
| 致死与结果 | 实测敌方致命雷击、GM 保护战败；均先命中、FINISH/消散，再出现胜负结果，连接关闭不截断 |
| 操作锁与恢复 | 演出时 aria-disabled=true；收起再开恢复当前 HP/MP，不重播旧回合 |
| 减少动态 | 设置开启后仅静态 IMPACT 与飘字；角色 transform/animation 均 none，战场无震屏；设置持久化成功 |
| 音效开关 | UI 开启/关闭、重挂与实战操作无 AudioContext 错误；具体音色和静音调度由 Web Audio mock 测试确认，未做人工听音评分 |
| 资源与控制台 | 实战所用 VFX、角色、场景正常显示；无 403，浏览器 error 日志为空 |

普通账号永久销号和轮回流程未通过浏览器制造不可逆删除；由本次后端全测、面板永久死亡/4410/重复快照运行测试验证兼容。系统减少动态的中途切换由实际组件运行测试覆盖，浏览器实测的是应用设置开关。

## 验收中修复

- 恢复快照同步展示用 HP/MP/护盾副本，避免恢复后的 HUD 滞后。
- 演出中开启应用或系统减少动态时，取消剩余动画并同步权威状态。
- 狼爪、灵鹿剑波原图已朝左，敌方播放保留方向；通用斩击和右向剑气按需要镜像。
- 保留终局演出直到完成，按 revision 防止重复回合重播；缺少事件的旧快照不继承上一回合事件。

## 修改文件

- `scripts/slice_pixel_assets.py`、`scripts/verify_pixel_assets.py`。
- `server/src/main/java/com/wangchen/battle/BattleEngine.java`、`BattleRoomManager.java`。
- `server/src/test/java/com/wangchen/battle/BattleEngineTest.java`。
- `web/src/views/JourneyView.vue`。
- `web/src/components/battle/BattlePanel.vue`、`BattleVfxLayer.vue`、`battleChoreography.ts`、`battle.css`、`battleSnapshot.ts`。
- `web/src/types/battle.ts`、`web/src/services/pixelAudio.ts`、`web/package.json`。
- `web/scripts/battle-choreography.test.mjs`、`battle-panel.test.mjs`、`battle-vfx.test.mjs`、`pixel-audio.test.mjs`。
- `web/public/assets/vfx/*.png`（24 张新增成品）。
- 本验收文档。`assets/pixel/vfx/` 与计划文档为用户提供的输入，原样保留。

发布准备将 Maven、npm、lockfile、OpenAPI 版本同步，离线契约校验和版本一致性校验通过。GitHub CI 已接入 `test:combat`，随主分支及版本发布运行。`v0.1.2` 的完整验证和前端镜像成功，后端镜像两次遭遇 Maven Central 429；保留该标签不变，修正发布流程直接使用已验证 JAR，并以 `v0.1.3` 发布。

## v0.1.3 发布与部署

2026-12-12 10:45:27（Asia/Shanghai），版本提交 `3f555c38c006ce55d5b3ab58413d55b65114c945` 已部署至原测试服务器。[主分支 CI 48919470239](https://github.com/linjianyan0229/wangchen-continent/actions/runs/48919470239) 与 [Release 48920171832](https://github.com/linjianyan0229/wangchen-continent/actions/runs/48920171832) 均成功，[v0.1.3](https://github.com/linjianyan0229/wangchen-continent/releases/tag/v0.1.3) 已公开。服务器匿名下载四个附件，三个制品的 SHA256SUMS 校验均通过。

发布修正涉及 `.github/workflows/ci.yml`、`.github/workflows/release.yml`、`deploy/server/Dockerfile.release`、`server/pom.xml`、`server/src/main/java/com/wangchen/config/OpenApiConfig.java`、`web/package-lock.json`、`docs/openapi/schema.json`、`docs/RELEASE.md`、`README.md` 及本验收记录。正式后端镜像直接使用完整验证产出的 JAR；源码构建入口保持可用。

运行镜像：

- 后端 `ghcr.io/linjianyan0229/wangchen-continent-server:v0.1.3`，digest `sha256:05073d3346127c2683ca933d32626e550816e549878dacfc9f4eb4cca86b9294`。
- 前端 `ghcr.io/linjianyan0229/wangchen-continent-web:v0.1.3`，digest `sha256:a436ce60b0a8c1a16beac2504fbf54b374f5933098632186820936363795ba17`。

部署核对两个镜像 revision 均与版本提交一致。停用 Web/后端后生成一致性备份，原 PostgreSQL 容器和 `wangchen-continent_postgres_data` 卷未重建。备份位于仓库外 `/opt/wangchen-deployments/v0.1.3-3f555c3/backup/pre-v013.dump`，权限 0600、34,291 字节，归档目录可读取，SHA256 `2273abe921da301c10688747ac2dc1bc5ade69cf650c2d67e4eeda4139f346d3`；同目录保存旧配置和镜像引用。未执行覆盖式恢复演练。升级前后 7 张业务表记录数量完全一致，Flyway V3 保持成功，IP 唯一、可信代理与 GM 保护配置检查通过。

| 线上检查 | 结果 |
| --- | --- |
| 容器与健康 | PostgreSQL、后端、Web 全部 healthy；后端 `UP`，Nginx 配置检查通过 |
| 静态资源 | 回环和公网 HTTPS 的全部 69 个公开文件 HTTP 200、SHA256、MIME 一致；含全部 24 张新 VFX，SPA 及 2 个应用 bundle 正常，无资源 403 |
| 部署契约 | OpenAPI 版本 `0.1.3`，榜单与宗门接口保留 |
| 登录与角色连续性 | 专用历史合成账号重新登录，角色 ID/道号一致，检查后退出 |
| v0.1 规则 | 12 秒精力恢复字段、所有开放世界 1 点消耗、天骄榜个人名次及名称/修为/宗门身份字段通过 |
| WebSocket | 公网 WSS 握手成功，PING/PONG reqId 对应通过 |
| 部署后浏览器 | Chrome 插件打开新版登录页并读到完整登录表单；后续 DOM/控制台读取超时，未把该次控制台检查计为通过 |

四档布局、三形象及实际战斗完整演出沿用前文同一游戏源码的本地浏览器验收；部署后未对真实玩家进行战斗或死亡测试。Windows Node 直连公网发生 TLS ECONNRESET，公网自动检查改在服务器访问相同 HTTPS 入口并通过。
