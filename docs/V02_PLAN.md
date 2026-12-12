# 《望尘大陆》v0.2 详细执行计划书（社交、经济、炼丹与动态视觉升级）

> **版本定位与执行分工**
> - **版本目标**：在稳定的 `v0.1.3` 基线（硬核 1 号 1 IP + 死亡删号 + 4 阶段打击感 + 天骄榜 + 62 份像素资源）之上，完整落地 **v0.2 社交与经济闭环**，补齐 v0.1 暴露出的续航/空白装备槽/身法深度缺口，并引入基于 **Google Flow 静态像素图 + 动态循环视频（Frames-to-Video）** 的场景视觉升级。
> - **执行分工**：
>   - **素材与动态视频采集（已完成）**：5 张 v0.2 静态像素原图（`assets/pixel/`）与 4 支 Google Flow 720p 动态循环/特效 MP4 视频（`assets/video/raw/`）**均已生成、逐一视觉验收并归档到位**；
>   - **工程实现（此部分交由 GPT 实现）**：所有 Flyway `V4` SQL 迁移、Java/Maven 后端模块、静态配置扩展、切图与 `ffmpeg` 视频压缩脚本、Vue 3/TS 前端页面与交互、OpenAPI 契约同步、单测/集成测试与部署更新。

---

## 一、v0.2 核心模块总览

```mermaid
flowchart LR
    Mail["模块 A：山门飞书\n(邮件 + 附件托管)"]
    Market["模块 B：山下坊市\n(寄售 / 购买 / 灵税 / 到期退件)"]
    Sect["模块 C：仙门宗门\n(建宗 / 供奉 / 灵脉 / 宗门频道)"]
    Alchemy["模块 D：炼丹考核 + 炼丹 & 数值补全\n(化学10题考证 / 4材料3材成丹 / 新装备 / 身法 / 调息)"]
    Mod["模块 E：全站内容合规禁制\n(严禁色情/暴露/暴力/灰产/广告/链接/政治)"]
    Media["模块 F：Google Flow 素材与动态视频\n(洞府/坊市/宗门无缝微动循环视频 + 新图标)"]

    Market -->|"成交回款 / 下架退件"| Mail
    Sect -->|"同步宗门-身份(含炼丹师)"| Rank["既有天骄榜"]
    Sect -->|"灵脉挂机与调息加成"| Alchemy
    Alchemy -->|"产出丹药/新材料/新装备"| Market
    Mod -->|"拦截聊天与自定义文本"| Sect
    Media -->|"poster 渐进增强"| Market
    Media -->|"poster 渐进增强"| Sect
```

---

## 二、模块 A：山门飞书（邮件系统）

> **此部分交由 GPT 实现**（作为坊市回款、退件、宗门通知、GM 补偿的统一底层基础设施）

### 2.1 业务规则
1. **邮件类型（`mail_type`）**：`SYSTEM`（系统/GM 通知）、`MARKET_PROCEEDS`（坊市售出回款）、`MARKET_RETURN`（坊市下架/到期退件）、`SECT_NOTICE`（宗门审批/任命/禅让通知）。
2. **附件结构（`attachments JSONB`）**：
   ```json
   {
     "spiritStones": 120,
     "items": [
       { "itemCode": "equip_jade_sword", "quantity": 1, "extraData": { "affixes": [{ "code": "keen_edge", "name": "锋锐", "stat": "atk", "value": 4 }] } }
     ]
   }
   ```
   - **关键约束**：装备退件/附件必须**完整保留原 `extraData` 随机词条**，禁止重新 Roll 词条。
3. **防并发双领**：领取附件必须在事务内 `SELECT ... FROM mails WHERE id = ? AND receiver_id = ? FOR UPDATE`，校验 `is_claimed = false` 且未过期，一次性入账灵石与物品并标记 `is_read = true, is_claimed = true`，记录 `economy_logs(source_type = 'MAIL_CLAIM')`。
4. **生命周期与上限**：默认 `30` 天过期；单玩家邮件列表分页展示最近 `100` 封；支持「一键领取全部附件」与「清理已读且无未领附件的邮件」。
5. **实时通知**：写入新邮件事务提交后，通过现有 WebSocket 向在线收件人推送 `MAIL_NOTIFY`（含最新 `unreadCount` / `unclaimedCount`），顶栏飞书图标即时显示红点数字。

### 2.2 前端交互（替换 `GameShell.vue` 原 `mailOpen` 占位弹窗）
- 点击顶栏 `✉`（含红点角标）打开 `MailModal.vue`（左列表 + 右宣纸详情阅读器，手机端上下切换）：
  - 展示已读/未读、附件图标预览（悬停看装备词条）、到期倒计时、单封「领取附件」、底部「一键领取」与「清理已读空信」。

---

## 三、模块 B：山下坊市（玩家寄售交易系统）

> **此部分交由 GPT 实现**

### 3.1 业务规则与经济防刷
1. **上架寄售**：
   - 允许上架状态为 `BAG` 的物品（已装备 `EQUIPPED` 需先卸下；活跃战斗中禁止上架/购买）；
   - 定价范围：`1 ~ 99,999,999` 灵石（整数）；可堆叠物品可指定部分数量上架；装备整件上架并将完整 `extra_data` 拷贝至 `market_listings.item_snapshot`；
   - **托管扣减**：上架在同一事务内直接扣减/删除原 `player_items` 行（杜绝上架同时服用或穿戴双花）；
   - 每名玩家最多同时挂 **`10`** 个 `ACTIVE` 寄售单，单笔有效期 **`72` 小时**。
2. **浏览与筛选**：
   - 支持按分类（`ALL` / `ELIXIR` / `EQUIP` / `MATERIAL` / `TOKEN`）、关键字搜索（匹配物品名）、排序（最新上架 / 价格从低到高 / 价格从高到低）分页查询（每页 `20` 条）。
3. **一口价购买（强事务 + 悲观锁）**：
   - 事务内严格按固定锁序加锁防死锁：先锁 `market_listings FOR UPDATE` → 校验 `status = 'ACTIVE'`、`expires_at > now`、`seller_id != buyer_id` → 锁买家 `players FOR UPDATE` 校验非战斗态且 `spirit_stones >= price_stones`；
   - 扣减买家灵石、按 `item_snapshot` 原样给买家入包（保留装备词条）；
   - 更新挂单为 `SOLD`、`buyer_id = buyerId`、`sold_at = now`、`version = version + 1`；
   - 计算坊市灵税：**`5%`**（向下取整，最低 `1` 灵石，若售价 `1` 灵石则免税，通过配置 `wangchen.market.tax-rate=0.05` 可调），净回款通过**山门飞书（`MARKET_PROCEEDS`）**发给卖家；
   - 记录买家 `economy_logs(source_type = 'MARKET_BUY')` 与卖家成交审计，事务提交后推送 `MAIL_NOTIFY` 给卖家。
4. **主动下架与到期退回**：
   - 卖家可下架自己仍处于 `ACTIVE` 的挂单，锁行校验状态后置为 `CANCELLED`，通过**山门飞书（`MARKET_RETURN`）**无损退回原物品（含原词条）；
   - Spring `@Scheduled(fixedDelay = 300000)` 每 5 分钟批量扫描 `status = 'ACTIVE' AND expires_at <= now` 的挂单，逐条在独立事务内改为 `EXPIRED` 并通过邮件退回物品。
5. **与「死亡删号」联动（必须处理！）**：
   - `PlayerDeathService.deleteOnDeath` 中补充：
     - 将该玩家所有 `status = 'ACTIVE'` 的坊市挂单标记为 `CANCELLED_DEAD`（托管物随主人身死道消一并销毁，避免坊市残留幽灵挂单或外键失败）；
     - 同步删除 `mails WHERE receiver_id = ?`；
     - `market_listings.seller_id` / `buyer_id` 不设强制 `ON DELETE RESTRICT` 外键（或使用 `ON DELETE SET NULL` 保留历史成交记录供查账）。

### 3.2 前端交互（替换 `/market` 占位页）
- 新增 `MarketPanel.vue`：
  - **顶部场景横幅**：使用 Google Flow 新生成的坊市动态微动循环视频（降级静态 `scene-market-street.webp`），展示当前灵石与「我的在售（X/10）」；
  - **三 Tab 切换**：「坊市淘珍（全服在售）」「我的摊位（上架/下架）」「交易记录（最近 30 条买卖明细）」；
  - 上架弹窗直接读取背包未穿戴物品，自动展示建议单价与预计扣除 5% 税后的实得灵石；购买前弹出二次确认卡（清晰展示装备完整随机词条与扣款金额）。

---

## 四、模块 C：仙门宗门（组织、灵脉、宗门频道与天骄榜联动）

> **此部分交由 GPT 实现**

### 4.1 业务规则
1. **建宗与门槛**：
   - 需境界 ≥ `炼气中期 (order >= 2)`、当前无宗门、非战斗态、消耗 **`500` 灵石**；
   - 宗门名 `2~12` 字符全服唯一；创建者自动成为 `LEADER`（默认头衔 `宗主`）。
2. **宗门等级与灵脉加成表（静态配置 `sects.json`）**：

   | 宗门 / 灵脉等级 | 升级消耗宗门资金 | 成员上限 | 全员洞府挂机修为加成 | 全员洞府自然调息加速 |
   | :---: | :---: | :---: | :---: | :---: |
   | Lv.1 | 建宗自带 | `8` 人 | `+4%` | `+10%` |
   | Lv.2 | `400` 资金 | `12` 人 | `+8%` | `+20%` |
   | Lv.3 | `1,000` 资金 | `16` 人 | `+12%` | `+30%` |
   | Lv.4 | `2,200` 资金 | `20` 人 | `+16%` | `+40%` |
   | Lv.5 | `4,500` 资金 | `25` 人 | `+20%` | `+50%` |

3. **职位与审批**：
   - 职位：`LEADER`（宗主：转让宗主、任免长老、改公告/审批方式、踢人、升灵脉、解散宗门）、`ELDER`（长老，最多 `2` 名：审批入社、踢普通弟子、升灵脉）、`DISCIPLE`（弟子）；
   - 入社方式支持 `OPEN`（免审直入）与 `APPROVAL`（需宗主/长老审批，审批结果发飞书通知）；
   - 任何入宗、退宗、被踢、职位变更、改宗名及通过**初级炼丹师考核**操作，**在同一事务内同步更新 `players.sect_name` 与 `players.sect_title`**，**既有「天骄榜」零改造自动生效**；
   - **宗门身份展示规则（与炼丹师身份联动）**：
     - 宗门成员卡同时展示**宗门职位**（`宗主` / `长老` / `内门弟子`）与**炼丹师资质徽章**（持证者显示 `初级炼丹师`）；
     - 同步到 `players.sect_title` 的拼装规范：持证宗门成员默认展示为 **`职位·初级炼丹师`**（如 `宗主·初级炼丹师`、`弟子·初级炼丹师`），散修持证展示为 **`散修 - 初级炼丹师`**；未持证保持原样（`宗主` / `长老` / `内门弟子` / `无门无派`）。
4. **每日供奉**：
   - 每名宗门成员每日（按 `Asia/Shanghai` 自然日校验 `last_checkin_date`）可执行 1 次供奉：
     - **吐纳供奉（免费）**：个人贡献 `+10`，宗门资金 `+15`；
     - **灵石供奉（耗 `50` 灵石）**：个人贡献 `+45`，宗门资金 `+60`，同时获 `50` 修为微幅回馈。
5. **宗门实时传音（激活现有 `ChatRoom.vue` 宗门 Tab）**：
   - 开放 `chat_messages(channel = 'SECT', target_id = sectId)` 的 WS 发言与历史分页拉取（`GET /api/chat/history?channel=SECT&limit=50`）；
   - 服务端发言时仅向当前同宗门在线成员的 WebSocket 连接广播，严格校验发送者宗门归属，绝不跨宗泄露；退宗/被踢后前端自动清空宗门聊天缓存。
6. **与「死亡删号」硬核法则联动（必须处理！）**：
   - 普通弟子/长老身死道消：删除其 `sect_members` 与待审 `sect_applications` 记录，并向宗门频道写入一条系统消息 `【仙门哀讯】同门【xxx】于【xxx】陨落，香消玉殒。`；
   - **宗主身死道消**：
     - 若宗门仍有其他存活成员：按 `role = 'ELDER' 优先 → contribution DESC → joined_at ASC` 自动推选新宗主，更新 `sects.leader_id`、`sect_members.role = 'LEADER'` 与新宗主的 `players.sect_title = '宗主'`，发飞书 + 宗门公告通知全宗；
     - 若宗主是最后 1 人：清理该宗门全部申请记录并删除 `sects` 行，发全服系统传闻 `【香火断绝】宗主【xxx】陨落，【xxx宗】自此消散于望尘山海。`！

### 4.2 前端交互（替换 `/sect` 占位页 + 解锁聊天栏宗门 Tab）
- 新增 `SectPanel.vue`：
  - 未入宗视图：浏览全服宗门名册（展示宗门名、宗主、人数/上限、灵脉等级、审批方式，一键申请/加入）+ 右上角「开山立派」弹窗；
  - 已入宗视图：顶部 Google Flow 宗门大殿动态视频横幅 + 宗门公告/灵脉等级与全员加成标签 + 每日供奉卡片 + 成员名册（宗主/长老可见任免/踢人/审批列表/升级灵脉操作按钮）。

---

## 五、模块 D：炼丹师考核、洞府炼丹与 v0.1 数值闭环补全

> **此部分交由 GPT 实现**（引入「格物丹道」现代化学考核、新增 3 种丹药材料形成 3 材炼丹经济循环，并补全空白装备槽与身法/续航闭环）

### 5.1 新增 3 种丹药材料（共 4 种炼丹材料，全覆盖探索与打怪）
在既有 `mat_spirit_herb`（百年灵草）基础上，在 `items.json` 中新增 **3 种丹药材料**，并按地区与妖兽梯度接入 `events.json` 与 `monsters.json` 掉落，促成探索、打怪与坊市交易的真实互补：

| 编码 | 名称 | 图标 | 定位 | 产出途径（同步更新 `events.json` & `monsters.json`） |
| :--- | :--- | :--- | :--- | :--- |
| `mat_spirit_herb` *(已有)* | 百年灵草 | `icon_mat_spirit_herb.png` | 主药草材 | 青石荒野/幽雾竹林/赤炎古道采集与奇遇；赤眼妖狼、青苔石傀掉落 |
| `mat_spirit_dew` *(新增 1)* | 青竹灵露 | `icon_mat_spirit_dew.png` | 调和灵液 | 青石荒野「竹露收集」/ 幽雾竹林「竹叶灵露」采集；赤眼妖狼 (`18%`)、幽林灵鹿 (`45%`) 掉落 |
| `mat_earth_ember` *(新增 2)* | 地火赤晶 | `icon_mat_earth_ember.png` | 凝丹火材 | 青石荒野「岩缝火砾」/ 赤炎古道「地火余烬」采集；青苔石傀 (`38%`)、赤眼妖狼 (`12%`) 掉落 |
| `mat_monster_core` *(新增 3)* | 妖兽内丹 | `icon_mat_monster_core.png` | 精纯妖元 | 击杀妖兽核心产出：赤眼妖狼 (`45%` ×1)、青苔石傀 (`60%` ×1~2)、幽林灵鹿 (`85%` ×2~3) |

### 5.2 初级炼丹师考核（炼丹前置门槛：5 现代化学 + 5 化学方程式）
玩家**必须先通过考核获得「初级炼丹师」身份**，方可解锁开炉炼丹功能（未持证调用 `POST /api/alchemy/brew` 返回 `403` 提示先通过考核）。

1. **考核内容与题库规范（`server/src/main/resources/game-data/alchemy_exam.json`）**：
   - 题库严格分为两类，每类预置 **≥ 25 道**高质量、无歧义的中文单选题（每题 4 选项 + 唯一正解 + 简短解析）：
     - **`generalChemistry`（现代化学基础题）**：每次考核随机抽 **5 题**（覆盖元素周期表与化合价、酸碱与 pH、氧化还原概念、常见物质性质与俗名、溶液浓度/沉淀反应、焰色反应、实验室安全等）；
     - **`chemicalEquations`（化学方程式选择题）**：每次考核随机抽 **5 题**（覆盖方程式配平系数、产物与反应条件判断、离子方程式正误辨析、质量守恒推断、常见无机/氧化还原方程式等）。
2. **服务端权威出题与防作弊判卷**：
   - **开启考核（`POST /api/alchemy/exam/start`）**：
     - 校验玩家尚未持证、非活跃战斗、未处于重考冷却期（未通过后冷却 **`5` 分钟**，防止暴力脚本枚举）；
     - 服务端随机抽取 `5 + 5 = 10` 题，**打乱每题 4 个选项顺序**，将试卷（含服务端正解映射与 `10` 分钟超时时间）落库至 `alchemy_exams`，**仅向前端返回题目与选项文本，绝不下发答案索引**。
   - **提交答卷（`POST /api/alchemy/exam/submit`）**：
     - 校验归属、未提交且未超时；核对全部 10 题答案，分别统计「现代化学得分（`/5`）」「化学方程式得分（`/5`）」与「总分（`/10`）」；
     - **及格标准**：**总分 ≥ `8 / 10`，且现代化学题 ≥ `3 / 5`、化学方程式题 ≥ `3 / 5`**（两项均衡达标，防偏科蒙混）；
     - **考核通过**：
       1. 事务内写入 `players.alchemy_rank = 'JUNIOR_ALCHEMIST'`，同步更新 `players.sect_title`（若在宗门中展示为 `职位·初级炼丹师` 并在宗门成员名册点亮 `icon_badge_alchemist_jr.png` 炼丹师身份标；若为散修则展示为 `散修 - 初级炼丹师`）；
       2. 解锁洞府「开炉炼丹」；
       3. 发布系统/宗门播报：`【丹道初成】道友【xxx】格物致知，通过炼丹师考核，获授「初级炼丹师」身份！`；
     - **考核未通过**：交卷后返回各题对错与简要解析供复盘学习，并写入 `5` 分钟重考冷却（下次重考重新随机抽题）。
   - **与死亡删号联动**：炼丹师资质绑定角色，身死道消后随角色删除，轮回重修需重新考核。
3. **前端考核交互（`AlchemyExamModal.vue`）**：
   - 未持证玩家在洞府点「开炉炼丹」时，弹出古风卷轴「丹道格物考核」入口页（说明考核规则：现代化学 5 题 + 化学方程式 5 题，10 分钟限时，总分 8 分且分项 ≥ 3 分及格，通过即授「初级炼丹师」宗门身份）；
   - 答题界面支持 1~10 题号切换、清晰标注当前题型（`现代化学` / `化学方程式`）、顶部倒计时、全部作答后提交并展示分项得分与解析。

### 5.3 洞府炼丹炉（现有 4 种丹药均需 3 种材料参与）
新增静态配置 `server/src/main/resources/game-data/recipes.json`，持「初级炼丹师」资质后可在 `/idle` 洞府开启「开炉炼丹」弹窗（使用 `icon_alchemy_furnace.png` 与 `scene-alchemy-room.webp` 装饰头图）：

| 丹方编码 | 产出丹药 | 最低境界 | 消耗材料（均严格为 **3 种材料** + 灵石） | 基础成功率 | 暴击双倍率 |
| :--- | :--- | :---: | :--- | :---: | :---: |
| `recipe_hp_small` | 回春丹 ×1 | `炼气初期 (1)` | `百年灵草 ×2` + `青竹灵露 ×1` + `妖兽内丹 ×1` + `灵石 ×8` | `90%` | `15%` |
| `recipe_mp_small` | 回灵丹 ×1 | `炼气初期 (1)` | `青竹灵露 ×2` + `百年灵草 ×1` + `地火赤晶 ×1` + `灵石 ×10` | `90%` | `15%` |
| `recipe_minor_tonic` | 凝元散 ×1 | `炼气中期 (2)` | `地火赤晶 ×2` + `百年灵草 ×1` + `妖兽内丹 ×1` + `灵石 ×18` | `85%` | `12%` |
| `recipe_breakthrough` | 破境丹 ×1 | `炼气后期 (3)` | `百年灵草 ×4` + `地火赤晶 ×3` + `妖兽内丹 ×2` + `灵石 ×80` | `75%` | `10%` |

- 失败仅消耗材料并返还小额炼丹心得（修为 `+5`），成功/暴击双倍写入 `economy_logs(source_type = 'ALCHEMY')`；
- 宗门灵脉每升 1 级，成丹基础成功率额外 `+2%`（总上限 `98%`）。

### 5.4 补齐 `ACCESSORY`（饰品）与 `ARTIFACT`（法宝）4 件新装备
在 `items.json` 中新增以下 4 件装备，并接入幽雾竹林、赤炎古道妖兽掉落与探索奇遇（同步标记稀有掉落 `broadcast: true`），丰富坊市高价值流通品：

| 编码 | 名称 | 槽位 | 图标 | 基础属性 | 随机词条池（1 条） |
| :--- | :--- | :---: | :--- | :--- | :--- |
| `equip_wind_pendant` | 清风玉佩 | `ACCESSORY` | `icon_equip_wind_pendant.png` | `spd +3, def +2` | `疾风 (spd +2~4, 60%)` / `灵护 (def +2~5, 40%)` |
| `equip_azure_jade` | 青云灵佩 | `ACCESSORY` | `icon_equip_azure_jade.png` | `maxMp +35, maxHp +20` | `聚灵 (maxMp +15~35, 60%)` / `生息 (maxHp +15~35, 40%)` |
| `equip_ember_orb` | 赤炎火珠 | `ARTIFACT` | `icon_equip_ember_orb.png` | `atk +10, maxHp +30` | `焚天 (atk +4~9, 65%)` / `地火 (maxHp +20~45, 35%)` |
| `equip_sword_box` | 太虚剑匣 | `ARTIFACT` | `icon_equip_sword_box.png` | `atk +12, spd +4` | `御剑 (atk +5~10, 55%)` / `流光 (spd +2~5, 45%)` |

### 5.5 身法（`spd`）战斗深化 + 洞府自然调息 + 灵根/熟练度轻度接通
1. **身法接入逃跑、闪避与会心（`BattleEngine.java`）**：
   - **先手顺序**：保持 `player.spd >= enemy.spd` 先手（服药仍固定最先）；
   - **逃跑成功率**：
     $$\text{fleeChance} = \text{clamp}\big(0.65 + (\text{playerSpd} - \text{enemySpd}) \times 0.02,\ 0.35,\ 0.95\big)$$
   - **闪避率**（攻防双方均生效，仅针对伤害类攻击）：
     $$\text{dodgeChance} = \text{clamp}\big(0.03 + \max(0,\ \text{defenderSpd} - \text{attackerSpd}) \times 0.012,\ 0.03,\ 0.25\big)$$
     闪避成功伤害归零，在 `lastTurnEvents` 标记 `dodged: true`，前端触发角色轻微后撤半透明残影 + 青色「闪避」飘字；
   - **会心暴击率**（伤害类攻击生效）：
     $$\text{critChance} = \text{clamp}\big(0.05 + \max(0,\ \text{attackerSpd} - \text{defenderSpd}) \times 0.005,\ 0.05,\ 0.20\big)$$
     会心造成 **`1.5×`** 伤害，在 `lastTurnEvents` 标记 `crit: true`，前端自动复用 `vfx_heavy_hit` 爆发星芒 + 强震屏 + 金红大字「会心 -XX」飘字！
2. **洞府自然调息（时间戳懒恢复，解决续航缺口）**：
   - `players` 表新增 `vitals_updated_at TIMESTAMPTZ`；
   - **非活跃战斗状态**下，每 `30` 秒自动恢复 `3%` 最大气血（至少 `+4`）与 `4%` 最大灵力（至少 `+3`），宗门灵脉加成同步加速恢复速率；
   - 在拉取 `/api/player/me`、进入探索/战斗前、收功结算时按时间差懒结算，绝不跑定时扫表。
3. **灵根特质 & 功法重数进阶（轻度数值化）**：
   - **8 灵根小特质**（接入 `PlayerStatCalculator` / `IdleService` / `BattleEngine`）：
     - `METAL(金)` 攻击 `+3%` · `WOOD(木)` 治疗/回春效果 `+10%` · `WATER(水)` 灵力上限 `+8%` · `FIRE(火)` 会心伤害 `+10%`（即 `1.6×`） · `EARTH(土)` 防御 `+6%` · `THUNDER(雷)` 雷系神通伤害 `+10%` · `ICE(冰)` 护盾量 `+12%` · `WIND(风)` 身法 `+2`；
   - **战斗神通熟练度升重**：累计施放熟练度达 `10 / 30 / 80` 自动升至 `2 / 3 / 4` 重，每重使该神通伤害/治疗/护盾倍率 **`+8%`**。

---

---

## 六、模块 E：全站发言与文本内容合规审核（山门禁制）

> **此部分交由 GPT 实现**（服务端强拦截，绝不仅靠前端校验）

### 6.1 覆盖场景与 7 大严禁红线
所有用户可输入的公开/半公开文本入口均强制经过统一的 **`com.wangchen.moderation.ContentModerationService`** 校验：
- **拦截入口**：世界聊天（`WORLD`）、宗门聊天（`SECT`）、创角道号（`daoName`）、宗门名（`sectName`）、宗门公告（`notice`）、宗门入社留言（`message`）。
- **7 大严禁题材分类（`ModerationCategory`）**：
  1. **`PORN`（色情）**：明确色情词汇、性交易/成人站点及常见谐音变体；
  2. **`EXPLICIT`（暴露/低俗擦边）**：明确裸露、低俗露骨诱导描述词；
  3. **`VIOLENCE`（暴力/血腥/违法危害）**：现实暴力威胁、自残/虐杀、违禁危化/爆炸制造等（**必须配置修仙游戏词白名单**，如 `击杀`、`斩杀`、`血啸`、`身死道消`、`引雷`、`赤炎`，避免误伤正常游戏交流！）；
  4. **`GREY_MARKET`（灰产/诈骗/外挂）**：刷单、外挂/脚本售卖、私服、博彩/棋牌/赌球、跑分/洗钱/黑卡、代练代充、账号交易等；
  5. **`AD`（广告引流/联系方式）**：加微/加V/VX/扣扣群/电报/TG/蝙蝠/私聊发福利、引导扫码，以及正则识别变体手机号、微信号/QQ 群引流模式；
  6. **`LINK`（一切外部链接与域名）**：严格正则拦截 `http://`、`https://`、`ftp://`、`www.`、裸域名（`.com/.cn/.net/.org/.top/.xyz/.cc/.vip/.me/.io/.gg/.tv/.app/.link` 等）、短链、IP+端口，以及带空格或汉字替换混淆的链接（如 `w w w . xxx . com`、`xxx点com`）；
  7. **`POLITICS`（政治题材）**：涉政敏感人物、组织、历史/现实政治事件、违禁口号与常见谐音缩写。

### 6.2 防绕过归一化、匹配引擎与词库安全管理
1. **文本归一化流水线**（仅用于检测副本，不篡改合法发言原文）：
   - `Normalizer.normalize(text, NFKC)`（全角转半角、变体字母还原）→ 转小写 → 剥离零宽字符与不可见控制符 → 生成「去分隔干扰符副本」（剔除穿插在汉字/字母间的 `* / . _ - ~ 空格` 等符号），对**标准副本**与**去干扰符副本**同步扫描！
2. **高性能匹配引擎**：
   - 基于 **Aho-Corasick 多模式自动机**（词库匹配）+ 预编译正则（链接、广告联系方式、混淆域名），单条 500 字文本检测耗时 `< 0.5ms`；
   - **词库配置与公开仓库安全隔离**：
     - 仓库内置 `server/src/main/resources/moderation/rules.json`（含完整正则规则、游戏白名单及基础安全示范词库）；
     - 强烈支持通过环境变量 `MODERATION_EXTRA_RULES_PATH` 挂载服务器本机私密完整词库 JSON（不提交至公开 Git 仓库），启动加载并支持 GM 热重载（`POST /api/gm/reload-data` 一并校验重载）。
3. **拦截处置、审计与累犯自动禁言**：
   - 命中任意红线即**立即拒绝发送/保存**，抛出统一业务异常（HTTP `400` / WS `ERROR` `code=40020`）：`发言或文本包含违规内容（严禁色情、暴露、暴力、灰产、广告、链接、政治等题材），已被山门禁制拦截。`；绝不写入 `chat_messages`、绝不广播；
   - 将违规记录落库至 `moderation_logs`（含 `user_id`, `player_id`, `scene`, `category`, `matched_rule`, `content_excerpt`, `created_at`）；
   - **累犯自动禁言**：同一玩家 `10` 分钟内累计触发拦截 **≥ `5` 次**，自动设置 `players.muted_until = now + 10 分钟`（禁言期间拒绝 `WORLD`/`SECT` 发言并提示剩余解禁时间），防止脚本反复试探词库。

---

## 七、模块 F：Google Flow 素材与动态循环视频升级方案

> **视觉策略**：继续坚持 16-bit 精致国风像素统一画风；对核心驻留场景引入 **Google Flow「静图 → Frames-to-Video」微动循环视频**，让洞府、坊市、宗门“活起来”，同时保证**镜头绝对固定**、**静态 WebP 秒开 poster**、**省流/减少动效无痛降级**。

### 7.1 v0.2 静态像素原图清单（均已生成、视觉验收并归档至 `assets/pixel/`）

| 序号 | 已归档原图路径 | 实际分辨率 / 大小 | 切图产物（`web/public/assets/...`） | 内容与切图说明 |
| :---: | :--- | :---: | :--- | :--- |
| **1** | `assets/pixel/scenes/scene-market-street.jpg` | `1344×756`<br>(`804 KB`) | `scenes/scene-market-street.webp` (`1280×720`) | **山下坊市**静图（暮色云海崖台集市、木质丹药/法剑摊位、暖黄纸灯笼，无文字无人物；同时为坊市视频精确首尾帧） |
| **2** | `assets/pixel/scenes/scene-sect-hall.jpg` | `1344×756`<br>(`820 KB`) | `scenes/scene-sect-hall.webp` (`1280×720`) | **仙门宗门大殿**静图（云海之巅青瓦大殿、中央法阵翡翠灵脉晶柱、古松宫灯；同时为宗门视频精确首尾帧） |
| **3** | `assets/pixel/scenes/scene-alchemy-room.jpg` | `1344×756`<br>(`815 KB`) | `scenes/scene-alchemy-room.webp` (`1280×720`) | **洞府炼丹房**静图（山洞石室、中央青铜三足龙纹丹炉与青橙灵火、药架灵草卷轴与室内灵泉） |
| **4** | `assets/pixel/sprites/sprites-v02-icons-2x4.jpg` | `1344×756`<br>(`592 KB`) | 8 枚 `128×128` 图标（2 行 × 4 列）：<br>Row 0: `icon_equip_wind_pendant`、`icon_equip_azure_jade`、`icon_equip_ember_orb`、`icon_equip_sword_box`<br>Row 1: `icon_mail_scroll`、`icon_sect_vein`、`icon_market_scale`、`icon_alchemy_pillbox` | 2×4 古风回纹方框像素图标集，纯深灰底 `#1B1D1E`，无文字 |
| **5** | `assets/pixel/sprites/sprites-v02-alchemy-1x4.jpg` | `1344×756`<br>(`427 KB`) | 4 枚 `128×128` 炼丹材料与徽章图标（1 行 × 4 列）：<br>`icon_mat_spirit_dew`、`icon_mat_earth_ember`、`icon_mat_monster_core`、`icon_badge_alchemist_jr` | 1×4 炼丹材料与初级炼丹师玉徽（青竹灵露 / 地火赤晶 / 妖兽内丹 / 丹炉六边形格物徽章），纯深灰底 `#1B1D1E`，无文字 |

### 7.2 Google Flow 动态循环/特效视频清单（均已生成、逐帧验收并归档至 `assets/video/raw/`）

> **验收结论**：4 支 720p 原片（均 8 秒 16:9 固定机位）已逐帧验收完毕，像素画风完整保留、镜头零漂移、3 支场景视频均由首尾同帧生成可无缝循环，破境视频为纯黑底金莲冲霄光柱可直接叠加 `mix-blend-mode: screen`。

| 序号 | 已归档原视频路径（`assets/video/raw/`） | 原片大小 | Web 压缩产物（`web/public/assets/video/`） | 画面内容与前端对接要点 |
| :---: | :--- | :---: | :--- | :--- |
| **1** | `assets/video/raw/scene-cave-idle-loop.mp4` | `3.32 MB` | `scene-cave-idle-loop.webm` + `.mp4`（去音轨，`≤ 1.5MB`）<br>+ 第 0 帧 `scenes/scene-cave-idle-loop-poster.webp` | **灵泉洞府循环视频**：固定机位，翡翠瀑布倾泻、凉亭灯笼轻晃、金色灵气粒子自中央石蒲团螺旋升腾、云海慢涌。<br>**重要坐标提醒**：本视频采用石栏玉台版洞府构图，其石蒲团中心约在 **`(45.6%, 72.2%)`**（GPT 请在切图脚本导出第 0 帧后以像素网格精确核准）；**动态视频开启时**采用该视频第 0 帧作 `poster` 并将打坐立绘锚定至视频蒲团坐标（且视频自带金色灵气旋涡，可适当减弱/隐藏 CSS `.qi-particles` 防重叠），**静态模式**继续使用原 `scene-cave-idle.webp` 与 `(61.9%, 72.5%)`！ |
| **2** | `assets/video/raw/scene-market-street-loop.mp4` | `3.45 MB` | `scene-market-street-loop.webm` + `.mp4`（去音轨，`≤ 1.5MB`） | **山下坊市循环视频**：与 `scene-market-street.webp` 像素级同帧，暖黄灯笼轻曳、丹炉青烟袅袅升起、灵晶微闪、云海缓流；直接以 `scene-market-street.webp` 作 `poster`。 |
| **3** | `assets/video/raw/scene-sect-hall-loop.mp4` | `4.09 MB` | `scene-sect-hall-loop.webm` + `.mp4`（去音轨，`≤ 1.5MB`） | **仙门大殿循环视频**：与 `scene-sect-hall.webp` 像素级同帧，中央翡翠灵脉晶柱呼吸发光、灵气光点升腾、法阵符文微亮、云海涌动；直接以 `scene-sect-hall.webp` 作 `poster`。 |
| **4** | `assets/video/raw/fx-breakthrough-ascend.mp4` | `5.07 MB` | `fx-breakthrough-ascend.webm` + `.mp4`（去音轨，`≤ 1.0MB`，可保留完整 8s 或裁剪核心 0.5s~6.5s 高潮段） | **破境金光冲霄短片**：纯黑 `#000000` 底，金色火星燃起 → 像素金莲绽放 → 金青双色仙光柱冲霄而起 → 星尘回落消散；前端突破成功时全屏半透明叠加 `mix-blend-mode: screen` 播放一次（减少动效模式自动跳过）。 |

### 7.3 视频转码脚本与前端渐进增强规范（此部分交由 GPT 实现）
1. **新增转码脚本 `scripts/encode_scene_videos.py`**（调用 `ffmpeg`）：
   - 将 `assets/video/raw/*.mp4` 统一转码为无音轨（`-an`）、`1280×720`、`18fps`、`VP9 WebM`（`-crf 34 -b:v 0`）+ `H.264 MP4`（`-crf 26 -movflags +faststart -pix_fmt yuv420p`）输出至 `web/public/assets/video/`；
   - 自动校验单支体积不超过 `2.0MB`，并保留缺失原视频时的优雅跳过提示。
2. **新增通用组件 `web/src/components/pixel/PixelSceneMedia.vue`**：
   - Props：`poster`（必传静态 `.webp`）、`videoBase`（可选，如 `/assets/video/scene-cave-idle-loop`）、`loop`（默认 `true`）；
   - **渲染策略**：
     - 若开启「动态场景视频」且非 `reduceMotion` 且浏览器非 `saveData` 省流模式，并且视频资源可加载：渲染 `<video autoplay muted playsinline :loop="loop" :poster="poster" preload="metadata">`（含 `<source .webm>` + `<source .mp4>`），`@error` 自动回退 `<img>`；
     - 否则直接渲染静态 `<img :src="poster">`，保证零流量浪费、零白屏闪烁；
   - **突破升阶短片**：境界突破成功时，在 `reduceMotion === false` 且 `dynamicVideo === true` 时以 `mix-blend-mode: screen` 短暂叠加播放 `fx-breakthrough-ascend`（`3s` 自动卸载），为破境带来震撼演出感！
   - 在 `usePreferences` 与「修行设置」弹窗中新增 **`动态场景视频`** 开关（桌面默认 `true`，移动端默认 `false` 可手动开启）。

---

## 八、数据库迁移规范（`V4__v02_social_economy.sql`，此部分交由 GPT 实现）

```sql
-- V4: v0.2 邮件、坊市、宗门、炼丹考核、内容合规与洞府自然调息

-- 1. 洞府气血/灵力懒恢复、炼丹师资质与违规自动禁言字段
ALTER TABLE players
    ADD COLUMN vitals_updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    ADD COLUMN alchemy_rank      VARCHAR(32) NOT NULL DEFAULT 'NONE', -- NONE | JUNIOR_ALCHEMIST
    ADD COLUMN muted_until       TIMESTAMPTZ,
    ADD CONSTRAINT ck_players_alchemy_rank CHECK (alchemy_rank IN ('NONE', 'JUNIOR_ALCHEMIST'));

-- 2. 山门飞书（邮件表）
CREATE TABLE mails (
    id           BIGSERIAL    PRIMARY KEY,
    receiver_id  BIGINT       NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    mail_type    VARCHAR(32)  NOT NULL, -- SYSTEM | MARKET_PROCEEDS | MARKET_RETURN | SECT_NOTICE
    title        VARCHAR(80)  NOT NULL,
    content      VARCHAR(800) NOT NULL,
    attachments  JSONB        NOT NULL DEFAULT '{"spiritStones":0,"items":[]}'::jsonb,
    is_read      BOOLEAN      NOT NULL DEFAULT FALSE,
    is_claimed   BOOLEAN      NOT NULL DEFAULT FALSE,
    expires_at   TIMESTAMPTZ  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_mails_type CHECK (mail_type IN ('SYSTEM', 'MARKET_PROCEEDS', 'MARKET_RETURN', 'SECT_NOTICE')),
    CONSTRAINT ck_mails_attachments_object CHECK (jsonb_typeof(attachments) = 'object')
);
CREATE INDEX idx_mails_receiver_time ON mails(receiver_id, created_at DESC, id DESC);
CREATE INDEX idx_mails_receiver_unread ON mails(receiver_id) WHERE NOT is_read OR NOT is_claimed;

-- 3. 山下坊市寄售单（seller_id / buyer_id 不强外键锁死，兼容死亡删号保留交易历史）
CREATE TABLE market_listings (
    id            BIGSERIAL    PRIMARY KEY,
    seller_id     BIGINT       NOT NULL,
    seller_name   VARCHAR(24)  NOT NULL,
    item_code     VARCHAR(64)  NOT NULL,
    category      VARCHAR(24)  NOT NULL,
    quantity      INT          NOT NULL CHECK (quantity > 0),
    item_snapshot JSONB        NOT NULL DEFAULT '{}'::jsonb,
    price_stones  BIGINT       NOT NULL CHECK (price_stones BETWEEN 1 AND 99999999),
    status        VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE', -- ACTIVE | SOLD | CANCELLED | EXPIRED | CANCELLED_DEAD
    buyer_id      BIGINT,
    buyer_name    VARCHAR(24),
    tax_stones    BIGINT       NOT NULL DEFAULT 0 CHECK (tax_stones >= 0),
    version       INT          NOT NULL DEFAULT 0,
    expires_at    TIMESTAMPTZ  NOT NULL,
    sold_at       TIMESTAMPTZ,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_market_status CHECK (status IN ('ACTIVE', 'SOLD', 'CANCELLED', 'EXPIRED', 'CANCELLED_DEAD')),
    CONSTRAINT ck_market_snapshot_object CHECK (jsonb_typeof(item_snapshot) = 'object')
);
CREATE INDEX idx_market_active_browse ON market_listings(status, category, created_at DESC) WHERE status = 'ACTIVE';
CREATE INDEX idx_market_seller ON market_listings(seller_id, status, created_at DESC);
CREATE INDEX idx_market_expiry ON market_listings(expires_at) WHERE status = 'ACTIVE';

-- 4. 宗门表
CREATE TABLE sects (
    id                BIGSERIAL    PRIMARY KEY,
    name              VARCHAR(32)  NOT NULL UNIQUE,
    leader_id         BIGINT       NOT NULL REFERENCES players(id),
    level             INT          NOT NULL DEFAULT 1 CHECK (level BETWEEN 1 AND 5),
    member_cap        INT          NOT NULL DEFAULT 8 CHECK (member_cap > 0),
    spirit_vein_level INT          NOT NULL DEFAULT 1 CHECK (spirit_vein_level BETWEEN 1 AND 5),
    funds             BIGINT       NOT NULL DEFAULT 0 CHECK (funds >= 0),
    join_mode         VARCHAR(16)  NOT NULL DEFAULT 'APPROVAL', -- OPEN | APPROVAL
    notice            VARCHAR(300) NOT NULL DEFAULT '同门共修，大道可期。',
    version           INT          NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_sects_join_mode CHECK (join_mode IN ('OPEN', 'APPROVAL'))
);

-- 5. 宗门成员表
CREATE TABLE sect_members (
    id                BIGSERIAL   PRIMARY KEY,
    sect_id           BIGINT      NOT NULL REFERENCES sects(id) ON DELETE CASCADE,
    player_id         BIGINT      NOT NULL UNIQUE REFERENCES players(id) ON DELETE CASCADE,
    role              VARCHAR(16) NOT NULL DEFAULT 'DISCIPLE', -- LEADER | ELDER | DISCIPLE
    custom_title      VARCHAR(24) NOT NULL DEFAULT '内门弟子',
    contribution      BIGINT      NOT NULL DEFAULT 0 CHECK (contribution >= 0),
    last_checkin_date DATE,
    joined_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_sect_members_role CHECK (role IN ('LEADER', 'ELDER', 'DISCIPLE'))
);
CREATE INDEX idx_sect_members_sect ON sect_members(sect_id, role, contribution DESC);

-- 6. 宗门入社申请表
CREATE TABLE sect_applications (
    id          BIGSERIAL    PRIMARY KEY,
    sect_id     BIGINT       NOT NULL REFERENCES sects(id) ON DELETE CASCADE,
    player_id   BIGINT       NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    message     VARCHAR(120) NOT NULL DEFAULT '',
    status      VARCHAR(16)  NOT NULL DEFAULT 'PENDING', -- PENDING | APPROVED | REJECTED | CANCELLED
    handled_by  BIGINT,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    handled_at  TIMESTAMPTZ,
    CONSTRAINT ck_sect_apps_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED'))
);
CREATE UNIQUE INDEX uq_sect_app_pending ON sect_applications(sect_id, player_id) WHERE status = 'PENDING';

-- 7. 炼丹师考核试卷与成绩表（防作弊：答案仅存服务端，不返给前端）
CREATE TABLE alchemy_exams (
    id                 BIGSERIAL   PRIMARY KEY,
    player_id          BIGINT      NOT NULL REFERENCES players(id) ON DELETE CASCADE,
    target_rank        VARCHAR(32) NOT NULL DEFAULT 'JUNIOR_ALCHEMIST',
    questions_snapshot JSONB       NOT NULL, -- 10 题（5 现代化学 + 5 化学方程式）及打乱后选项与服务端正解
    status             VARCHAR(16) NOT NULL DEFAULT 'IN_PROGRESS', -- IN_PROGRESS | PASSED | FAILED | EXPIRED
    general_score      INT         NOT NULL DEFAULT 0,
    equation_score     INT         NOT NULL DEFAULT 0,
    total_score        INT         NOT NULL DEFAULT 0,
    expires_at         TIMESTAMPTZ NOT NULL,
    submitted_at       TIMESTAMPTZ,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_alchemy_exam_status CHECK (status IN ('IN_PROGRESS', 'PASSED', 'FAILED', 'EXPIRED'))
);
CREATE INDEX idx_alchemy_exams_player_time ON alchemy_exams(player_id, created_at DESC);

-- 8. 内容合规拦截审计日志表（保留审计记录，不强外键锁死以兼容死亡删号）
CREATE TABLE moderation_logs (
    id              BIGSERIAL    PRIMARY KEY,
    user_id         BIGINT       NOT NULL,
    player_id       BIGINT,
    scene           VARCHAR(24)  NOT NULL, -- WORLD_CHAT | SECT_CHAT | DAO_NAME | SECT_NAME | SECT_NOTICE | SECT_APP
    category        VARCHAR(24)  NOT NULL, -- PORN | EXPLICIT | VIOLENCE | GREY_MARKET | AD | LINK | POLITICS
    matched_rule    VARCHAR(120) NOT NULL,
    content_excerpt VARCHAR(200) NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_moderation_player_time ON moderation_logs(player_id, created_at DESC);
```

---

## 九、新增 REST API 与 WebSocket 契约（此部分交由 GPT 实现）

### 9.1 REST API（前缀 `/api`）
| 模块 | 方法与路径 | 说明 |
| :--- | :--- | :--- |
| **飞书邮件** | `GET /api/mails`、`POST /api/mails/{id}/read`、`POST /api/mails/{id}/claim`、`POST /api/mails/claim-all`、`DELETE /api/mails/cleanup` | 邮件列表（含未读/未领计数）、标记已读、单封领附件、一键全领、清理已读空信 |
| **山下坊市** | `GET /api/market/listings`、`GET /api/market/my-listings`、`GET /api/market/history`、`POST /api/market/listings`、`POST /api/market/listings/{id}/buy`、`POST /api/market/listings/{id}/cancel` | 分页筛选浏览、我的摊位、成交记录、上架、一口价购买、下架退件 |
| **仙门宗门** | `GET /api/sects`、`GET /api/sects/me`、`POST /api/sects`、`POST /api/sects/{id}/apply`、`POST /api/sects/me/applications/{appId}/review`、`POST /api/sects/me/checkin`、`POST /api/sects/me/upgrade-vein`、`POST /api/sects/me/members/{playerId}/role`、`DELETE /api/sects/me/members/{playerId}`、`POST /api/sects/me/leave`、`PUT /api/sects/me/settings` | 宗门列表、我的宗门、建宗、申请/直入、审批、每日供奉、升级灵脉、任免/禅让、踢人、退宗、改公告与审批模式（建宗/改公告/留言均走合规审核） |
| **炼丹与考核** | `GET /api/alchemy/status`、`POST /api/alchemy/exam/start`、`POST /api/alchemy/exam/submit`、`GET /api/alchemy/recipes`、`POST /api/alchemy/brew` | 查询炼丹师资质与重考冷却、开启 10 题现代化学考核、交卷判分授证、获取 3 材料丹方列表、开炉炼丹 |
| **聊天扩展** | `GET /api/chat/history?channel=WORLD\|SYSTEM\|SECT` | 新增 `SECT` 宗门频道历史查询（仅同宗可查）；全部发言强制走 7 大题材合规审核与累犯禁言 |

### 9.2 WebSocket 新增消息类型
- **Client → Server**：`CHAT_SEND` 新增支持 `channel: "SECT"`；
- **Server → Client**：
  - `MAIL_NOTIFY`：`{ unreadCount, unclaimedCount, latestTitle }`（新飞书实时红点）；
  - `SECT_UPDATE`：`{ sectId, reason }`（宗门升级、成员变动、职位任免/禅让时刷新宗门页）；
  - `CHAT_MSG`：支持 `channel: "SECT"` 定向推送同宗门在线成员；
  - `BATTLE_UPDATE.lastTurnEvents[]`：补充 `dodged: boolean` 与 `crit: boolean` 字段。

---

## 十、分阶段实施顺序与验收清单（此部分交由 GPT 实现）

| 阶段 | 交付内容 | 验收标准 |
| :--- | :--- | :--- |
| **Phase 1：v0.2 素材切图与视频压制** | 基于已就绪的 `assets/pixel/` 5 张新原图与 `assets/video/raw/` 4 支原视频，扩展 `slice_pixel_assets.py`、`encode_scene_videos.py`、`verify_pixel_assets.py` 产出静态 WebP/PNG 与无音轨双格式 WebM/MP4（含洞府视频第 0 帧 poster 及蒲团坐标核准） | 静态 WebP/PNG（含 3 种新材料与炼丹师徽章）与双格式 WebM/MP4 全部校验通过；单支场景视频 ≤ `2MB`；洞府动态/静态两种模式打坐立绘均精准落座石蒲团零漂移 |
| **Phase 2：DB `V4` + 合规禁制 + 邮件 + 坊市后端** | 落地 `V4__v02_social_economy.sql`、`ContentModerationService`（7 类红线 + 归一化 + 白名单 + 累犯禁言）、`com.wangchen.mail`、`com.wangchen.market`、到期退件定时任务、与 `PlayerDeathService` 死号清理联动 | 集成测试通过：① 7 类违规文本（含带空格/点号混淆链接与广告）全被拦截且正常修仙词不误杀，连触 5 次自动禁言；② 坊市并发双买防双花、5% 税飞书回款、下架/过期无损退件、挂单者战死自动销毁挂单 |
| **Phase 3：宗门 + 宗门频道后端** | 落地 `com.wangchen.sect`、宗门灵脉接入 `IdleService`、宗门 WS 频道隔离广播（走合规审核）、同步更新 `players.sect_name/sect_title`（联动天骄榜与炼丹师身份拼装）、宗主战死自动禅让/最后一人解散逻辑 | 集成测试通过：建宗扣 500 灵石 → 审批入宗 → 每日供奉与升级灵脉挂机速率正确提升 → 双宗门聊天严格隔离 → 宗主战死自动禅让给长老/最高贡献弟子 |
| **Phase 4：炼丹考核、3 材炼丹、新装备、身法与调息** | 落地 `alchemy_exam.json`（≥25 现代化学 + ≥25 化学方程式题库）、`recipes.json`（4 丹均耗 3 材料）、3 种新材料与 4 件饰品/法宝掉落、`com.wangchen.alchemy`、身法接入逃跑/闪避/会心、洞府 30s 懒回血回蓝、灵根特质与神通熟练度升重；同步 OpenAPI | 集成测试通过：① 未持证炼丹返回 `403`；② 抽题 5+5 答案不泄露、答对 ≥8 且分项 ≥3 授「初级炼丹师」并同步宗门/天骄榜身份、不及格进 5 分钟冷却；③ 3 材料扣除原子防刷；④ `npm --prefix web run api:check` 通过 |
| **Phase 5：前端全量页面与动态视频接入** | 落地 `PixelSceneMedia.vue`、`MailModal.vue`、`MarketPanel.vue`、`SectPanel.vue`、`AlchemyExamModal.vue`（10 题限时考核）与洞府炼丹炉弹窗、激活 `ChatRoom.vue` 宗门 Tab（含违规拦截与禁言提示）、战斗闪避/会心反馈与「动态场景视频」开关 | `npm --prefix web run build` 0 错误；桌面 `1440×900` 与手机 `390×844` 全页零压字、零溢出、静态/动态视频切换平滑且 `reduceMotion` 正确降级 |
| **Phase 6：双账号全链路实机验收与发布** | 双浏览器账号联调：建宗 → 入宗 → 宗门频道互聊 & 验证违规词/链接拦截 → 通过 10 题化学考核获「初级炼丹师」宗门身份 → 攒 3 种材料炼丹 → 坊市挂售极品词条装备 → 另一号购买 → 收飞书回款 → 战斗触发身法闪避/会心 → 宗主战死验证自动禅让与删号清理 | 控制台 0 报错；全栈 Docker Compose 重启后邮件/坊市/宗门/炼丹师资质存档 100% 持久保留 |
