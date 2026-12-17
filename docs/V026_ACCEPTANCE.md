# v0.2.6 验收记录

## 结果

- 后端：`scripts/verify-local.ps1` 通过；350 个单元测试与 192 个 PostgreSQL 集成测试通过，包含 Flyway V7。
- 前端：`npm --prefix web run api:check`、`npm --prefix web run build`、`npm --prefix web run test:combat` 通过（74 项）。
- 像素素材：`scripts/verify_pixel_assets.py` 通过，校验 155 项资源；`scripts/verify-static-assets.mjs` 通过，校验 162 个公开文件的响应哈希/MIME、SPA 路由和构建包。
- 浏览器：1440×900、1280×800、390×844 下检查功法、储物袋、历练、秘境、坊市、仙门与洞府，无页面横向溢出；另验证仅显示已学功法、丹药服用反馈、NPC 奇遇、耗石抉择与结局文本。
- 构建版本已更新为 v0.2.6。

## 素材计数说明

计划书的 `119 + 34 = 153` 与仓库文件清单相差 2 项：基线提交 `3ab2580` 实际包含 121 个 `web/public/assets/` 文件；本次增加的 34 项全部保留，故切图校验结果为 155 项。没有通过删除既有资源来凑数。静态 HTTP 校验另覆盖 162 个公开目录文件。
