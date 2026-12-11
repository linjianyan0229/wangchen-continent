# v0.1.1 优化验收

执行依据：[V01_OPTIMIZATION_PLAN.md](V01_OPTIMIZATION_PLAN.md)。本页记录 2026-12-11 的实际验证；发布和部署结果以 GitHub Actions 与运维记录为准。

## 实现范围

- Opt-1：四个区域探索统一消耗 1 点精力，12 秒恢复 1 点；服务端与前端使用返回的恢复间隔。
- Opt-2：六张原图生成四张场景、四个图标、三个打坐角色，完成配置、洞府、探索、秘境和榜单绑定。旧素材保持原样。
- Opt-3：天骄榜按境界、修为、角色 ID 稳定排序，展示宗门和身份，支持全局个人名次与 GM 身份编辑。
- Opt-4：可信代理链解析和注册 IP 唯一约束；普通角色战死事务删除五张表数据、保留审计和历史聊天、广播讣告。最终快照送达多标签连接后注销账号并以 4410 关闭连接，前端保留终章直至轮回重修。GM 默认受保护。
- 修正战败日志：引擎只描述战败，永久删号和 GM 保护由结算结果补充，避免死亡后仍出现“保住一线生机”。

## 最终代码验证

2026-12-11 17:55（Asia/Shanghai），clean 后执行 `scripts/verify-local.ps1`：264 项单元测试、119 项真实 PostgreSQL 集成测试，全部通过，无失败、错误或跳过。测试只使用受保护的 `_test` 数据库和隔离 schema。

覆盖同 IP 并发注册 200/409、换网登录、精力余数和满值边界、全局排名、宗门校验、永久删除和资源释放、删除失败完整回滚及相同指令重试、GM 保护/显式永久死亡、多连接最终快照/4410/旧 token 失效、观察者讣告和原 IP 重新注册。结算测试明确校验删除与保护文案互不混淆。

`npm --prefix web run build` 通过；从最终 0.1.1 JAR 生成 36 条路径的 OpenAPI，并通过离线与 live 比对。`package-release.py check-version v0.1.1` 通过，Maven/npm/lockfile 版本一致。

素材校验 38/38 通过；六张新原图独立重切与交付文件逐字节一致，原 27 张素材未变化。透明、浅色、深色背景预览已检查。公开文件共 45 个，容器和公网 HTTP/SHA256/MIME 验证由部署流程执行。

## 浏览器联调

在本机隔离验收站点完成桌面 1440×900 与移动端 390×844 验证：洞府背景/打坐图正常，榜单表格和移动卡片、导航抽屉、秘境预览正确，无横向溢出，最终控制台无错误或警告。

合成角色“优化巡检”真实战败，完整终章保留、Escape 无法关闭、唯一轮回按钮跳转 `/login?mode=register&reincarnated=1`，注册提示正确。发现的旧生还日志已修复，并由上述结算集成测试覆盖。该流程未使用生产玩家。

## 运维边界

V3 为新增字段和索引，V1/V2 保持不变；历史账号的注册 IP 保留 NULL。生产开启单 IP 注册限制、关闭首号 GM，默认保护 GM，可信代理限定实际项目子网。升级保留原数据库卷，停写后生成 custom-format 备份并验证归档与 SHA256。

后端升级会清除进程内登录会话和活动战局，玩家需要重新登录；数据库中的已提交进度保留。备份导出验证不等于恢复演练。

## 发布与服务器验收

2026-12-11 18:08（Asia/Shanghai），提交 `01f647786dfa11fbc707f64024a0b25632975bb5` 的 `v0.1.1` 镜像已部署。主分支 [CI 48759019741](https://github.com/linjianyan0229/wangchen-continent/actions/runs/48759019741) 成功；[Release 48759020009](https://github.com/linjianyan0229/wangchen-continent/actions/runs/48759020009) 成功并发布 [v0.1.1](https://github.com/linjianyan0229/wangchen-continent/releases/tag/v0.1.1)。后端镜像首次构建遇到 Maven Central 429，重试该失败任务后成功，源码和标签未改动。

两个镜像的不可变 digest：

- server：`sha256:4b29d31c100e1dddc1d319e60d3c6bf8327165531ec6765b2cd458131d516698`
- web：`sha256:9751853c9fa416131849684c8db2a64bef87c6fe0dae952921a52e064773ef90`

部署前停用 Web 与后端，保持原 PostgreSQL 容器及 `wangchen-continent_postgres_data` 卷。备份位于仓库外 `/data/workspace/wangchen-deployments/v0.1.1-01f6477/backup/pre-v011.dump`，0600、33,059 字节，归档目录可读取；SHA256 为 `aeeefac5d0531afb5b18107881ea053b0275b7227403010f5b8675e5ecf16487`。同目录保存原 `.env`、Compose 与镜像记录。

新后端健康后、重新开放 Web 前，确认 V1/V2/V3 均成功，七张关键表行数与停写快照一致：users 6、players 6、player_items 33、player_skills 20、player_region_progress 6、chat_messages 15、economy_logs 114。运行环境实际开启单 IP 注册、可信代理 `172.30.0.0/24`、关闭首号 GM、默认保护 GM。

三个服务健康，Nginx 配置检查通过；服务器回环和公网 HTTPS 的全部 45 个公开文件 SHA256/MIME、SPA 与两个应用 bundle 均通过。部署后 OpenAPI 为 0.1.1，包含榜单和宗门管理接口。专用历史合成账号的公网登录、角色连续性、12 秒恢复字段、宗门字段、个人榜单、四区 1 点消耗与 WSS 心跳均通过，并正常退出；没有对生产玩家执行战斗或删号。
