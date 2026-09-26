# CloudTea V2 云茶社

面向茶商的三端参赛项目：原生微信顾客小程序、Vue 商家工作台、独立 Vue 管理后台，由 Spring Boot 统一提供服务。商家员工业务统一在 Web 工作台办理，管理员使用独立身份，不能继承商家或顾客权限。

三端重构与顾客智能体代码已实现，当前正在完成外部环境验收。先读 [顾客智能体实现与接手说明](docs/customer-agent-handoff.md)：包括 agent loop、图谱/RAG、百炼配置和逐项验收状态。139 项后端测试、31 项小程序行为测试、13 项商家测试及两个 Web 构建通过；真实百炼和微信原生渲染尚未验证。旧版验收文档只代表历史版本，不是本轮智能体的运行证明。

## 快速演示

准备 Java 21、Node.js 22、Docker Desktop。本轮修改尚未重新打包发布 ZIP；请先构建当前源码：

```powershell
backend\mvnw.cmd -f backend\pom.xml verify
npm.cmd ci --prefix merchant-web
npm.cmd run build --prefix merchant-web
npm.cmd ci --prefix admin-web
npm.cmd run build --prefix admin-web
```

启动与停止：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/start-demo.ps1
powershell -ExecutionPolicy Bypass -File scripts/stop-demo.ps1
```

商家端 `http://127.0.0.1:8080`，管理后台 `http://127.0.0.1:8081`，后端 `http://127.0.0.1:8082`。微信开发者工具导入根目录 `project.config.json`，接口地址在 `wechat-miniprogram/config.js`。演示身份与模拟收款有明确标记，发布版关闭开发身份。正式管理账号通过 `CLOUDTEA_ADMIN_BOOTSTRAP_USERNAME` 和 BCrypt 格式的 `CLOUDTEA_ADMIN_BOOTSTRAP_PASSWORD_HASH` 初始化，没有内置生产密码。

## 交付文档

- [本轮：顾客智能体实现、配置与验收](docs/customer-agent-handoff.md)
- [实际系统架构树与三端流程图（SVG）](docs/diagrams/README.md)
- [人工操作表：微信、腾讯云、真机与参赛提交](docs/manual-actions.md)
- [功能状态与边界](docs/implementation-status.md)
- [部署与回退](docs/deployment.md)
- [来源与 AI 辅助说明](docs/history-and-ai-use.md)
- [原始技术方案](CloudTea_茶商产业服务重构技术方案.md)

`backend/` 为 Java 服务；`merchant-web/` 为商家 UI；`admin-web/` 为独立管理后台；`wechat-miniprogram/` 为顾客小程序；`contracts/` 为接口契约；`evaluations/` 为合成评测及报告；`scripts/` 为启动、验证和打包工具。

## 验证

```powershell
python -m pip install -r scripts/requirements.txt
npm.cmd ci
npm.cmd run check
python scripts/check-contracts.py
backend\mvnw.cmd -f backend\pom.xml clean verify
npm.cmd run build --prefix merchant-web
# 启动演示后运行；Windows 可指定本机 Edge
$env:CLOUDTEA_BROWSER_CHANNEL='msedge'
npm.cmd run test:e2e
```

GitHub Actions 执行后端、契约、小程序静态检查、120 条评测与三端流程，并上传证据。评测须使用全新演示数据库：100 条本地规则用例通过，20 条 OCR 等待真实云账号；不代表真实模型准确率。

真实微信登录、模型、腾讯 OCR/ASR 已有适配入口，需配置并实测。自动微信交易、自动订阅发送、真实向量重排、视觉识别等未启用能力详列于人工操作表，不作为已实现云效果展示。
