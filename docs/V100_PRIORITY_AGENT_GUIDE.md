# 《望尘大陆》v1.0.0 优先事项 Agent 操作手册

适用于 GPT、Codex、Claude 等编码 Agent。基线为 `c29eb41`，本手册记录待实施任务。勾选前须附对应验证结果。

## 1. 统计与交接指令

来源为《望尘大陆_v1.0.0_游戏数值与优化建议.xlsx》工作表「优化验收」的 `A5:F15`。第 5 行是表头，按 A 列精确等于「优先」筛选。

| 原表优先级 | 条数 | 占比 | 原表数据行 | 本次范围 |
| --- | ---: | ---: | --- | --- |
| 优先 | 5 | 50% | 6～10 | 全部执行 |
| 建议 | 5 | 50% | 11～15 | 暂不执行 |
| 合计 | 10 | 100% | 6～15 | 5 项 |

按功能分，挂机结算 1 项、丹药规则与扣除 2 项、突破交互 1 项、注册风险提示 1 项。任务编号沿用原表行号。

| 任务 | 原表问题 | 原始证据 | 实施依赖 |
| --- | --- | --- | --- |
| 06 | 分次收功损失灵石 | 测试服实测 | 先统一结算与预估 |
| 07 | 丹药说明与实际不符 | 浏览器及服务端 | 提供共享预览规则 |
| 08 | 满概率后仍可多耗丹 | 浏览器及代码 | 复用 07 的规则 |
| 09 | 待领足够仍显示缺口 | 本地浏览器 | 复用 06 的待领值与 07、08 的预览 |
| 10 | 永久死亡提示顺序 | 测试服浏览器 | 独立，可并行 |

### 可直接复制给 Agent 的指令

> 阅读仓库根目录的 AGENTS.md 与 docs/V100_PRIORITY_AGENT_GUIDE.md。只实施第 06～10 项。先用测试复现，再逐项修复并回归。保留现有升级门槛、收益倍率、丹药概率、死亡规则和明确的突破确认。不要加入保底、调整地图产出或实施其余 5 条建议。按照仓库规则完成本地测试、指定测试服 Docker Compose 部署和浏览器验证。交付代码、必要的新增迁移、测试及逐项脱敏证据。区分已通过、失败和未验证。不得把本手册中的基线数据当作改完后的结果。

## 2. 开工前核对

1. 在仓库根目录运行 `git status --short --branch` 和 `git rev-parse --short HEAD`，保留他人改动。核对 [AGENTS.md](../AGENTS.md) 和 [测试编排](../docker-compose.test.yml)。若代码已变，先判断哪些问题仍可复现。
2. 先完成 06 和 07 的公共逻辑，再做 08 和 09。若多人并行，指定一人合并 `BreakthroughControl.vue`、接口类型与预览状态。10 可独立提交。
3. 约定下文 Java 路径相对 `server/src/main/java/com/wangchen/`，测试类在对应的 `server/src/test/java/com/wangchen/` 包下，Vue 路径相对 `web/src/`。文中新增字段是实现建议，实际命名以项目约定为准。
4. 用可控时钟、固定随机数和独立测试角色准备数据。记录变更前的资源、库存和状态。仅对自己的测试数据操作，禁止复用真实玩家存档。

## 3. 逐项实施与验收

### 06　分次收功损失灵石

**复现**　在青石荒野，主修一重引气诀，无宗门和临时增益。修为每秒 0.126，灵石每秒 0.015。原版本分两次各收功 34 秒，共得 8 修为、0 灵石。一次收功 68 秒得 8 修为、1 灵石。

**修改入口**　[IdleService.java](../server/src/main/java/com/wangchen/idle/IdleService.java) 的 `lockCurrentPlayer`、`settleAndSave` 和 `reward`。同步检查 `idle/IdleResult.java`、`player/PlayerEntity.java`、`player/PlayerAccess.java`、`player/PlayerService.java` 及 [JourneyView.vue](../web/src/views/JourneyView.vue)。

1. 分别持久化每个角色的修为余数和灵石余数。建议在 `players` 新增两个精确小数字段，默认 0，约束为大于等于 0 且小于 1。检查 [Flyway 目录](../server/src/main/resources/db/migration/) 的最新版本。基线为 V15，若 V16 未占用可新增 `V16__idle_reward_remainders.sql`。保留所有已执行迁移，不追补无法核实的历史损失。
2. 持有角色行锁后取时间和旧余数。沿用原有整数秒、43,200 秒上限及悟道香实际覆盖秒数。用 `BigDecimal` 分别计算两种资源，禁止先取整再加余数。

   ```text
   精确总额 = 旧余数 + 本段未取整收益
   入账整数 = floor(精确总额)
   新余数   = 精确总额 − 入账整数
   ```

3. 余额、余数和结算时间在同一事务内写回。经济日志只计实际入账整数。切换地区先按旧地区结算，切换主修和使用增益时核对 `skill/SkillService.java`、`item/ItemService.java` 的结算调用。余数不能因换区、换功法、重登或重启被清零。
4. 玩家快照、结算返回值与洞府待领显示使用相同口径，向 09 提供共享的待领计算。预览只读，最终以服务端实际入账为准。

**验收**　以下对照组均从相同的零余数状态独立开始，按服务端有效秒数比较。长时段用可控时钟测试，测试服实测短时段。

| 操作 | 应得修为 | 应得灵石 | 期末修为余数 | 期末灵石余数 |
| --- | ---: | ---: | ---: | ---: |
| 收功 34 秒一次 | 4 | 0 | 0.284 | 0.510 |
| 34 秒两次或 68 秒一次 | 8 | 1 | 0.568 | 0.020 |
| 每 60 秒收功一次共 60 次，或 3,600 秒一次 | 453 | 54 | 0.600 | 0.000 |

- [ ] 在 `IdleServiceTest`、`IdleServiceIT` 覆盖上表、换区、主修切换、增益部分重叠、12 小时封顶、同刻重复请求、并发和回滚。
- [ ] 第一段收功后重登或重启，再收第二段仍可拿到第 1 颗灵石。两名角色余数互不影响。

### 07　丹药说明与实际不符

**复现**　炼丹炉把无量登仙丹描述为全境界提高 30%。[BreakthroughPills.java](../server/src/main/java/com/wangchen/player/BreakthroughPills.java) 的 `bonus` 与 `rate` 已按阶序衰减，并受两层上限限制。

**修改入口**　`player/BreakthroughService.java` 的 `preview`、[items.json](../server/src/main/resources/game-data/items.json)、[AlchemyFurnace.vue](../web/src/components/AlchemyFurnace.vue)、[InventoryPanel.vue](../web/src/components/InventoryPanel.vue) 和 [BreakthroughControl.vue](../web/src/components/BreakthroughControl.vue)。

1. 让 `GET /api/v1/player/breakthrough-preview` 的 `pillOptions` 提供同一套可用性、当前阶序加成、首颗实际净增、有效上限及开劫护盾。按需提供各有效颗数对应的最终成功率。区分境界不足、该阶无效、库存不足和已封顶。保留已有兼容字段。
2. 丹炉、储物袋、突破弹窗共用同一份预览和格式化逻辑。无库存时仍可查药效。修正两种丹药的静态原文，避免预览失败时回退到错误承诺。当前境界变化、收功或库存变化后刷新。
3. 以百分点表达概率的增量。只有进入天劫且用丹时才有开场护盾，同类多颗不叠加。叩关成功率与渡劫存活率分开表达。

| 丹药 | 单颗配置加成，尚未套用上限 | 开劫护盾 |
| --- | --- | --- |
| 无量登仙丹 | 第 14～15 阶加 30 个百分点，第 16～20 阶加 18，第 21～23 阶加 8 | 最大气血的 25% |
| 九转渡劫金丹 | 第 12～15 阶加 25 个百分点，第 16～20 阶加 10，第 21 阶起无效 | 最大气血的 20% |

- [ ] 金仙初期用无量登仙丹，0、1、2、3 颗依次显示 **8%、16%、24%、26%**。第三颗只增加 2 个百分点。三处界面的药效说明一致。
- [ ] 第 21 阶九转渡劫金丹显示无效且不能选。覆盖第 15／16、20／21 阶边界、七种破境丹和第 24 阶封顶。补充 `BreakthroughPillsTest` 与预览接口断言。

### 08　满概率后仍可多耗丹

**复现**　炼气初期基础成功率 92%，一颗普通破境丹标称加 20 个百分点，实际只需 8 个百分点即可到顶。原输入上限只受库存与 100 的限制。

**修改入口**　复用 07 的 `BreakthroughPills`，同时检查 `player/BreakthroughService.breakthrough`、[TribulationService.start](../server/src/main/java/com/wangchen/tribulation/TribulationService.java) 与 `BreakthroughControl.vue` 的 `maxPills`、`setPills`、`loadPreview`。

1. 在服务端集中计算，使用精确小数。若无下一境界、丹药不可用、单颗加成为零或剩余增益为零，最大有效颗数为 0。其余情况按下式计算。若已有 `rate` 方法，可直接复用其双重封顶逻辑。

   ```text
   可增加概率 = max(0, min(本阶丹药加成上限, 本阶总成功率上限 − 基础率))
   达到上限的最少颗数 = ceil(可增加概率 ÷ 本阶单颗加成)
   可选上限 = min(达到上限的最少颗数, 当前背包持有量, 100)
   ```

2. 界面初次选择丹药时按可选上限建议用量，明确展示将消耗几颗。允许改为 0。刷新预览时保留玩家手动选择并按最新库存收紧，禁止静默追加用量。输入框、确认区和提交参数保持一致。
3. 对 `POST /api/v1/player/breakthrough` 与 `POST /api/v1/player/tribulation/start` 及原有兼容路由，在事务内锁定当前角色、复核阶序和库存。无效或超量请求返回明确业务错误。渡劫入口须在 `consumeWard` 之前校验，避免消耗避雷丹。保留合法请求失败时的原扣费规则。

**回归重点**　[TribulationServiceIT](../server/src/test/java/com/wangchen/tribulation/TribulationServiceIT.java) 的 `masterWardAndSupremePillApplyFullReductionAndOneShield` 当前在第 14 阶使用两颗无量登仙丹。该阶基础 18%，加成上限 22 个百分点，一颗即达 40%。将原成功用例改为一颗，保留最大气血 10,000、护盾 2,500、避雷抗性 45% 的断言。另测两颗被拒绝。用第 22 阶两颗仍有效的场景验证护盾只生效一次。

- [ ] 炼气初期持有 5 颗破境丹，上限 1 颗。选择 0 颗为 92%，1 颗为 100%。直接提交 2 颗被拒，库存仍为 5。
- [ ] 两个入口均覆盖超量、库存变化、无效药、零颗和合法请求。非法请求不得改变修为、灵石、丹药、避雷丹、境界或天劫会话。合法的概率失败仍按规则结算一次。
- [ ] 补充 `BreakthroughServiceIT`、`TribulationServiceIT`、[progression.test.mjs](../web/scripts/progression.test.mjs)，保留失败日志只显示一次的断言。

### 09　待领足够仍显示缺口

**复现**　炼气初期已入账 108／120 修为，洞府待领 12，弹窗仍写尚缺 12。玩家需要关窗、收功、重开。

**修改入口**　`JourneyView.vue` 的 `idleExp`、`idleStones`、`settle` 和 `actionLocked`，以及 `BreakthroughControl.vue` 的 `missingResources` 与 `loadPreview`。

1. 复用 06 的待领值，分别展示修为与灵石的已入账、待领、预计收功后缺口。两项缺口均按 `max(0, 门槛 − 已入账 − 待领整数)` 计算。弹窗打开时随洞府计时更新。
2. 已入账不足但两项待领后均足额时，显示「收功并刷新预览」。点击后顺序执行一次 `POST /api/idle/settle`、刷新角色、重新获取突破预览。弹窗保持打开，结算日志只写一次。
3. 收功和突破分成两个操作。仅在服务端返回 `ready` 且当前无锁定状态时开放突破确认。网络失败先刷新权威余额，禁用重复提交或盲目重试。冲突时保留解释并允许刷新。

| 操作 | 验收结果 |
| --- | --- |
| 108 已入账，待领从 11 增至 12 | 缺口从 1 变为 0，出现「收功并刷新预览」 |
| 点击一次或快速双击收功 | 同一轮只发一次结算，余额更新至至少 120，未调用突破或渡劫接口，未扣丹 |
| 修为足够，灵石仍不足 | 明示收功后还差几颗灵石，不能进入突破 |
| 请求失败、战斗中或天劫中 | 不得错误显示已具备突破条件，状态恢复后可重新预览 |

- [ ] 在 `progression.test.mjs` 验证请求顺序、按钮状态和零额外扣费。浏览器复测一次 108 加 12 的完整流程，单独确认后才允许提交突破。

### 10　永久死亡提示顺序

**复现**　测试服注册页在 375 × 667 窗口下，提交按钮纵坐标约为 541～586 像素，「望尘法则」在 604～839 像素。玩家提交前可能看不到完整风险。

**修改入口**　[AuthView.vue](../web/src/views/AuthView.vue)、[HardcoreNotice.vue](../web/src/components/HardcoreNotice.vue)、[CreateRoleView.vue](../web/src/views/CreateRoleView.vue)。用 `styles/phase-five.css` 和 `styles/pixel-theme.css` 核对窄屏布局。

1. 在注册表单提交按钮前放置两条常显摘要。必要时压缩装饰留白，允许文字自然换行，避免截断、遮挡和过小字号。建议文案如下。

   > 同一 IP 仅限 1 个存活账号，共用网络会共用名额。
   >
   > 普通修士野外战败身亡且未获替劫保护时，账号、角色和物品会被永久删除。

2. 摘要下提供可键盘展开的完整规则。分别说明替劫灵偶、高阶渡劫风险、普通突破失败、逃跑成功和超时撤退。单人副本与组队秘境的失败保护单列。保留创角页提醒与现有登录、注册逻辑。
3. 保留普通战斗中的紧凑提示，避免改动共享组件影响其他页面。不增加强制勾选或修改注册资格。

- [ ] 在 **375 × 667** 和 **390 × 844** 两种视口的注册页首屏，核对摘要在按钮前完整可读，页面无横向滚动。通过 DOM 记录摘要底部、按钮顶部及视口高度，必要时补截图。
- [ ] 展开规则后内容可读、收起后可继续填写。切换登录、键盘提交与创角提示正常。无需触发真实死亡来验收文案。

## 4. 本地验证与测试服交付

### 本地

从仓库根目录使用 PowerShell。先运行与修改相关的单测，交付前完成以下检查。确认本机 PostgreSQL 为 `127.0.0.1:5432`，集成测试只允许连接独立的 `wangchen_test`。集成测试会重置该测试库内的测试表。

```powershell
& ./scripts/with-local-postgres.ps1 -Action { & ./scripts/mvn.ps1 test }
& ./scripts/verify-local.ps1
npm.cmd --prefix web run test:progression
npm.cmd --prefix web run test:platform
npm.cmd --prefix web run test:combat
npm.cmd --prefix web run api:check
npm.cmd --prefix web run build
git diff --check
```

- 若接口变更，先用 `./scripts/start-local.ps1 -UseSystemPostgres` 启动本机后端，按 [OpenAPI 说明](openapi/USAGE.md) 运行 `npm.cmd --prefix web run api:update` 和 `npm.cmd --prefix web run api:check:live`，再做离线校验和构建。同步检查 `web/src/types.ts`、`web/src/api/contracts.ts`。返回 Map 的预览字段需额外断言响应内容。
- 若涉及资源映射或 CDN 回退，加跑 `npm.cmd --prefix web run test:assets`。任一检查失败时保留脱敏错误、修复并重测，不能把失败写成通过。

### 测试服

按 [AGENTS.md 第 4.3 节](../AGENTS.md) 操作。以下步骤供实施游戏改动的 Agent 使用。

1. 核对当前 Compose 项目 `wangcheng-test` 的运行目录、旧镜像标签、端口、CORS 和网络。仅发布 `server`、`web`。后端接入项目内部网络与 `1panel-network`，前端只接内部网络。使用已有独立配置与 `panel-pg`。保持 Redis 前缀 `wangcheng_test:`，不创建数据库或 Redis 容器。
2. 若 06 涉及表结构变更，迁移前在 1Panel 备份目标库并确认回退方案。仅新增迁移，检查旧镜像兼容性。将待测源码送至独立发布目录，使用新标签和 BuildKit，执行 Compose 配置校验、构建和健康等待。不得将凭据写入命令示例、发布包、日志或报告。
3. 两容器均为 `healthy` 后检查前端 `/healthz`、首页、静态资源、后端容器内 `/actuator/health`、Flyway、PostgreSQL 业务读写及 `/ws/game` 登录心跳。当前未接入 Redis 时注明未使用。浏览器执行 06～10 的可见流程，检查控制台。
4. 只用专用测试账号。按任务保留输入、期望、实得和脱敏证据。对需要精确时间的用例记录接口返回的 `deltaSec`，禁止改服务器时钟。对网络耗时造成的偏差按实际有效秒数核算。失败时按仓库回退流程处理，禁止清库、删卷或覆盖其他项目。

### 交付模板

在下表记录结果，每项填写通过、失败或未验证，并附测试名称或证据位置。

| 编号 | 必交证据 | 结果 | 证据位置 |
| --- | --- | --- | --- |
| 06 | 分次与一次的资源、余数对照，重登与并发结果 | 未验证 | 待填 |
| 07 | 三处展示一致，金仙初期四档概率和失效阶序 | 未验证 | 待填 |
| 08 | 普通突破及渡劫超量拒绝前后余额、库存与护盾断言 | 未验证 | 待填 |
| 09 | 待领足额、收功刷新、独立确认的请求顺序 | 未验证 | 待填 |
| 10 | 两种手机视口的摘要和按钮位置、登录创角回归 | 未验证 | 待填 |

最终回复列出 **访问地址与本地转发端口、部署目录与项目名及镜像标签、容器状态、测试结果**。汇总 5 项中通过、失败、未验证各几项。记录迁移版本与可回退镜像，说明遗留风险。
