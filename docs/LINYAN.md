# 望尘大陆接入 star-wangcheng

## 管理员配置

使用独立的公网 HTTPS 域名。下表使用示例域名，录入平台时请替换为游戏实际域名。

| 平台字段 | 填写值 |
| --- | --- |
| 游戏标识 | `star-wangcheng` |
| 游戏入口 | `https://game.example.com/game` |
| 签名推送地址 | `https://game.example.com/api/auth/linyan/push` |
| 推送鉴权 | `HMAC_SHA256` |
| 票据参数 | `ly_ticket` |
| 邮箱共享 | 关闭 |

游戏方生成独立的高强度接入 Key，通过安全渠道交给平台管理员。平台方交付游戏 ID 和一次性 Secret。两种密钥用途不同，不可混用。服务端通过环境变量读取配置。

| 变量 | 用途 |
| --- | --- |
| `LINYAN_GAME_ID` | 平台分配的游戏 ID，与 slug 分开填写 |
| `LINYAN_PLATFORM_SECRET` | 平台签发的 Secret，用于服务端验证、核销和回执 |
| `LINYAN_PROVIDER_KEY` | 游戏方接入 Key，推送模式必填，仅使用查询票据时可留空 |
| `LINYAN_SLUG` | 默认 `star-wangcheng` |
| `LINYAN_AUTH_MODE` | 默认 `HMAC_SHA256`，仅在平台明确选择 Bearer 时设置为 `BEARER_KEY` |

可用现有密钥管理系统注入变量。使用 Compose 时，也可以把配置放入权限受限的 `.local/linyan.env`，在原有编排文件之后追加 `-f docker-compose.linyan.yml`。该文件只为 server 追加 env_file，保留原编排的数据库、网络和端口设置。避免将变量写入前端构建、日志、Git 或公开的 Compose 输出。

服务启动时向 `https://auth.sulmate.cn/api/v1/games/provider/verify` 提交版本 `1.0`。需返回 HTTP 200、`ok: true` 和匹配的 ID、slug。未配置时无需联网，独立登录照常可用。验证失败时平台入口暂时关闭，检查配置和网络，修正后重启后端。验证成功后，由管理员完成平台握手和内嵌检测，再上架。

## 启动和账号

- 签名推送只接受 JSON 原文。按文档发送游戏 ID、时间戳、Nonce 和签名。时间窗口为正负 300 秒。服务端核对消息体中的游戏 ID、slug、时间戳。
- `HANDSHAKE` 成功时返回 `ok=true` 和中英文自动化访问提示 `aiNotice`。`PLAYER_LAUNCH` 还会返回 `playerId` 和有效期 60 秒的一次性 `sessionToken`。这些字段都位于响应顶层。平台将 `sessionToken` 放在游戏入口的 `#ly_ticket` 片段中。
- 查询模式使用 `/game?ly_ticket=…&ly_game=…`。浏览器先清理地址，再由游戏后端核对游戏 ID，立即调用 `tickets/exchange`。平台负责票据的 60 秒有效期。成功后向 `players/ack` 回传游戏 UID。回执失败不会撤销已成功的登录。
- 两种凭证都由网页 POST 到 `/api/auth/linyan/login`。数据库按平台游戏 ID 与 openId 唯一建号，回传 UID 为游戏账号 ID。首次进入由玩家自行创角，再次进入保留原角色。忽略昵称、邮箱和 isNewPlayer，不自动合并独立账号。平台新号固定为普通玩家。
- 沿用当前服务器的 IP 限制设置。开启时按浏览器首次成功登录的 IP 占用名额。战败永久销号同时删除身份映射及关联的入口码，再次启动需重新创角。
- 数据库迁移 V12 自动生效。Nonce、入口码和已兑换票据只存摘要并定期清理。平台登录会话仅保存于当前标签页的 sessionStorage，存储受限时退回内存，刷新后可能需要从游戏中心重启。

## 上架检查

1. 确认游戏入口的最终 HTML 响应允许 `frame-ancestors https://auth.sulmate.cn`，外层代理没有追加冲突的 X-Frame-Options 或 CSP。保留 `/api` 请求头、原始请求体、`/ws` 升级和正确的客户端 IP。所有代理层均应省略查询串和敏感请求信息。
2. 确认后端提示平台凭据验证通过。完成平台握手，分别启动新老玩家，确认创角、重进及在线连接。重复打开同一启动链接应提示重新启动。
3. 本地回归使用 `mvn test`、`mvn verify -Pintegration` 和前端 `npm run test:platform`、`npm run api:check`、`npm run build`。集成测试只连接隔离的专用测试库，使用模拟平台响应，不发送真实平台凭据。
