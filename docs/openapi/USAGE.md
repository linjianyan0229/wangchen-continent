# OpenAPI 类型与契约检查

`schema.json` 来自运行后端 `/v3/api-docs`，使用固定版本 `openapi-typescript@7.13.0` 生成 `web/src/types/openapi.generated.ts`。依赖及传递依赖由 `web/package-lock.json` 固定；安装使用 `npm ci`。工具运行于 Node.js 20.19+ 或 22.12+（与当前 Vite 要求一致）。

在仓库根目录执行：

| 命令 | 行为 | 是否写文件 |
| --- | --- | --- |
| `npm --prefix web run api:generate` | 从已提交的 schema 离线生成类型并规范化 schema | 是 |
| `npm --prefix web run api:check` | 离线校验 schema 规范化与生成类型 | 否 |
| `npm --prefix web run api:update` | 从运行后端抓取 schema 并重新生成类型 | 是 |
| `npm --prefix web run api:check:live` | 对比后端、已提交 schema 与生成类型 | 否 |

在线命令默认读取 `http://127.0.0.1:18080/v3/api-docs`，可以通过 `OPENAPI_URL` 环境变量或命令参数覆盖（参数优先）：

```sh
npm --prefix web run api:update -- --url http://127.0.0.1:18080/v3/api-docs
npm --prefix web run api:check:live -- --url http://127.0.0.1:18080/v3/api-docs
```

`npm --prefix web run api:check -- --url <完整文档地址>` 等同在线检查。文档地址无须认证，不要附加访问凭证。生成和检查均不登录、不操作游戏数据。

CI 至少执行以下离线检查；检查失败退出码为 1，不会自动覆盖文件：

```sh
npm --prefix web ci
npm --prefix web run api:check
npm --prefix web run build
```

仅离线检查无法发现 Java 源码相对快照发生的变化。后端 CI 启动应用并等待可用后，还应执行 `api:check:live`，显式传入该 CI 后端的完整文档地址。发现漂移后，本地运行 `api:update` 并审阅、一起提交 schema 和类型；不要让 CI 使用 `api:update` 自动接受新契约。

规范化规则为：递归排序对象键，保留数组顺序，JSON 两空格缩进与结尾 LF，并将根级 `servers` 固定为同源 `/`（Springdoc 会根据请求主机动态生成该值）。其余描述、路径、操作、schema 均保留，以便后端契约变更进入审阅。检查兼容 Windows checkout 的 CRLF。仅接受文档内 `#/` 引用；外部引用需先合并，确保离线生成不依赖网络。输出不含抓取时间或后端主机信息。

前端的 `web/src/api/contracts.ts` 从生成类型提取 API 路径、POST 请求体、响应 data 和 schema。`api()` 保持现有 GET/POST 规则，并校验现有 REST 调用的路径与请求体；聊天/在线类型及角色挂机字段引用生成定义。生成文件反映后端现状：多数业务响应仍是 `Map<String,Object>` 或 `Object`，相应业务展示类型继续手写；WebSocket 战斗协议不属于 OpenAPI。Springdoc 未标记必填字段，UI 在已有验证或既有服务端约定处使用 `Required` 收窄；系统消息 `senderId` 的实际空值亦在聊天适配层显式保留。
