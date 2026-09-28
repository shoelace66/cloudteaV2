# CloudTea V2 云茶社

面向茶商的三端参赛项目：原生微信顾客小程序、Vue 商家工作台、独立 Vue 管理后台，由 Spring Boot 统一提供服务。商家员工业务统一在 Web 工作台办理，管理员使用独立身份，不能继承商家或顾客权限。

三端、顾客智能体及商家商品上新工作流已实现。工作流支持资料确认、三渠道内容生成、店主审核、小程序推广与订单/预约归因。先读 [工作流交付与验收](docs/merchant-workflow/delivery.md) 和 [顾客智能体说明](docs/customer-agent-handoff.md)。本轮 153 项后端测试、38 项小程序行为测试、16 项商家测试及两个 Web 构建通过；真实百炼和微信原生渲染仍待外部环境验证。

## 快速演示

准备 Java 21、Node.js 22、Docker Desktop。交付包 `releases/CloudTeaV2-merchant-workflow-20260928.zip` 附逐文件构建清单和归档 SHA-256，含可启动的后端与两个 Web 构建。使用源码时先构建；运行全部集成测试需指定隔离 PostgreSQL 参数，详见交付文档：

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

- [下一轮：上线测试前收口技术文档（待实施，含接口与验收计划）](docs/release-closure/README.md)
- [本轮交付：商品上新工作流、配置、测试证据与使用说明](docs/merchant-workflow/delivery.md)
- [商品上新工作流：实现方案、技术设计与接口契约](docs/merchant-workflow-design.md)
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
# 工作流验收默认连接 18080/18082；可按交付文档指定实际端口
node scripts/merchant-workflow-e2e.cjs
```

GitHub Actions 执行后端、契约、小程序静态检查、120 条评测与三端流程，并上传证据。评测须使用全新演示数据库：100 条本地规则用例通过，20 条 OCR 等待真实云账号；不代表真实模型准确率。

真实微信登录、模型、腾讯 OCR/ASR 已有适配入口，需配置并实测。自动微信交易、自动订阅发送、真实向量重排、视觉识别等未启用能力详列于人工操作表，不作为已实现云效果展示。
