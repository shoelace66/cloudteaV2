# CloudTea V2 云茶社

面向茶商的三端参赛项目：Vue 商家工作台、原生微信顾客端与店员端、Spring Boot 统一服务。覆盖商品与知识发布、带引用导购、报价下单、收银登记、履约入茶柜、退款、工单、预约核销、活动与员工邀请。

本次交付重点是多端界面适配与业务闭环。已通过 31 项后端测试、11 项跨端流程/浏览器检查和商家端 320～1440 px 五种宽度检查。小程序流程检查调用真实页面逻辑与后端，原生渲染及真机验收仍需微信工具。完整证据见 [交付验收说明](docs/submission-readiness.md)。

## 快速演示

准备 Java 21、Node.js 22、Docker Desktop。交付 ZIP 已包含后端 JAR 和商家构建产物；从 Git 克隆时先构建：

```powershell
backend\mvnw.cmd -f backend\pom.xml verify
npm.cmd ci --prefix merchant-web
npm.cmd run build --prefix merchant-web
```

启动与停止：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/start-demo.ps1
powershell -ExecutionPolicy Bypass -File scripts/stop-demo.ps1
```

商家端 `http://127.0.0.1:8080`，后端 `http://127.0.0.1:8082`。微信开发者工具导入根目录 `project.config.json`，接口地址在 `wechat-miniprogram/config.js`。演示身份与模拟收款有明确标记，发布版关闭开发身份。逐步操作见 [三端演示手册](docs/demo-walkthrough.md)。

## 交付文档

- [按角色功能层次结构图与三端流程图（SVG）](docs/diagrams/README.md)
- [人工操作表：微信、腾讯云、真机与参赛提交](docs/manual-actions.md)
- [功能状态与边界](docs/implementation-status.md)
- [部署与回退](docs/deployment.md)
- [来源与 AI 辅助说明](docs/history-and-ai-use.md)
- [原始技术方案](CloudTea_茶商产业服务重构技术方案.md)

`backend/` 为 Java 服务；`merchant-web/` 为商家 UI；`wechat-miniprogram/` 为顾客与店员小程序；`contracts/` 为接口契约；`evaluations/` 为合成评测及报告；`scripts/` 为启动、验证和打包工具。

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
