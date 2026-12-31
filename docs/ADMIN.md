# 望尘大陆管理后台

后台使用独立账号登录，入口为站点的 `/admin`。未登录时会跳转至现有登录页。管理账号无需创建游戏角色，登录后自动进入后台。

## 开通与撤销

1. 先部署包含 Flyway V13 的后端和配套前端。确认迁移成功。生产环境保持 `FIRST_USER_GM=false`。
2. 让指定人员用独立入口注册专用账号，设置独有密码，停在创角页并退出。注册仍受原有 IP 限制。由数据库运维人员核实该账号归属、UID 和账号名，避免误授予同名或相似账号。无需提供密码给运维人员。
3. 由运维人员在目标数据库的 `psql` 中执行下面的语句。只允许从启用且未创角的独立玩家账号开通，返回一行后核对 UID、账号和角色。若返回零行，先检查账号信息和条件。

```sql
\prompt '已核实的 UID ' admin_uid
\prompt '已核实的独立账号名 ' admin_name
UPDATE users AS u
SET role = 'ADMIN'
WHERE u.id = :'admin_uid'::bigint AND u.username = :'admin_name'
  AND u.role = 'PLAYER' AND u.status = 1 AND u.linyan_game_id IS NULL
  AND NOT EXISTS (SELECT 1 FROM players p WHERE p.user_id = u.id)
RETURNING u.id, u.username, u.role;
```

4. 让指定人员重新登录。原有玩家会话不能直接获得后台权限。平台账号无法开通，GM 也不能直接使用后台。

需要停止访问时，由运维人员重新核实 UID 与账号后执行以下操作。已停用的账号不能再登录，下次受保护请求会被拒绝。已打开页面上先前读取的内容可能仍然可见。

```sql
\prompt '待停用的管理员 UID ' admin_uid
\prompt '待停用的管理员账号名 ' admin_name
UPDATE users SET status = 0, role = 'PLAYER'
WHERE id = :'admin_uid'::bigint AND username = :'admin_name' AND role = 'ADMIN'
RETURNING id, username, role, status;
```

## 三项功能

| 功能 | 使用与权限 |
| --- | --- |
| 用户列表 | 按 UID、独立账号或角色道号查询，按 UID 倒序分页。未创角账号也会列出。平台账号显示为「平台用户」，以游戏 UID 区分。列表不返回登录凭据、IP 或平台身份原文。 |
| 发布广告 | 输入 1 至 200 字单行纯文本，核对预览后点击「确认发布」。系统会加上「【广告】」并保存至系统频道，在线玩家可在世界频道看到提示，之后可在「山海传音 → 系统」回看。沿用文字审核，拦截外链、引流和其他违规内容。发送后无法从后台编辑或撤回。 |
| 大陆全物资 | 查看当前游戏配置中的全部物资定义，可按分类、品阶和关键词筛选，点击条目查看详情。功法书卷单列。目录不统计玩家背包或全服持有数量。 |

后台只开放 `GET /api/admin/users`、`POST /api/admin/ads` 和 `GET /api/admin/items`。每次访问都核对服务端会话和数据库中的角色、启用状态。管理账号不能进入游戏、连接游戏 WebSocket 或使用 GM 调试功能，后台没有用户修改、封禁、删除、发放、宗门设置和配置重载入口。

## 上线自查

使用独立测试账号验证管理员登录后进入后台，普通玩家与 GM 访问管理接口返回 403。确认管理员不能调用创角和 GM 接口。用玩家账号在线接收测试广告，刷新后在系统频道核对同一条记录。将目录总数与当前游戏数据中的 `items` 数量比较。最后退出管理账号。
