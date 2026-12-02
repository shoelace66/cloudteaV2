# CloudTea V2 云茶社

面向茶商的三端参赛项目：原生微信顾客小程序、Vue 商家工作台、独立 Vue 管理后台，由同一 Spring Boot 服务提供业务接口。顾客端当前注册 **24 个页面**，五个底栏入口为首页、选购、AI 茶顾问、订单、我的。收藏、最近浏览、积分和会员各有独立页面。店主和店员使用商家 Web，平台管理员使用独立身份。

先读[七项参赛说明](docs/contest-submission.md)、[演示手册](docs/contest-demo.md)和[用户反馈修订验收](docs/validation/user-feedback-20261002/README.md)。[首次收口验收](docs/validation/release-closure-20261002/README.md)保留先前发布记录，历史构建号不作为本轮发布结果。

## 已验证范围与边界

2026-10-02 已有真实文本、视觉、ASR、语义向量及知识发布生效的调用证据；微信开发者工具原生 SDK 的真实微信 code 换业务会话、重复登录和顾客权限隔离已通过。当前小程序视觉与导航已在模拟器核对，Chromium 样式预览单独标记。见[后端与知识验收](docs/validation/ai-backend-20261002/后端接入与知识生效验收.md)、[AI 接入](docs/validation/miniprogram-simulator-20261001/AI接入验收记录.md)、[模拟器操作与录屏](docs/validation/contest-ui-20261002/README.md)、[当前界面核对](docs/validation/refined-ui-20261002/README.md)。

**真机仍待验收**，包括登录按钮、相机、相册、麦克风、录音校对发送与系统安全区。支付和退款为明确标注的演示交易；茶包装 OCR、自动微信通知及正式收款未接通。单次真实模型成功不能证明分类准确率或所有回答质量。云端使用临时演示数据库，容器重建可能恢复种子，不能承载真实经营数据。

## 解压运行

交付包包含三端源码、`runtime/cloudtea-backend.jar`、商家和管理 Web 构建、字体、部署配置与 SHA-256 清单。准备 Java 21、Node.js 22、Docker Desktop；本地一键演示默认关闭真实模型，不需要密钥。

```powershell
# 在解压后的 cloudteaV2 根目录执行；Python 3.11+ 用于可选清单校验
python scripts/package-contest.py --verify-dir .
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/start-demo.ps1
# 结束演示
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/stop-demo.ps1
```

商家端 `http://127.0.0.1:8080`，管理端 `http://127.0.0.1:8081`，后端 `http://127.0.0.1:8082`。首次运行需能下载 PostgreSQL 容器。微信开发者工具导入根目录 `project.config.json`；云端模式沿用已有配置，连接本地后端时按[演示手册](docs/contest-demo.md)设置传输方式和地址。

开发身份与模拟收款均有标记。正式部署关闭开发身份；管理员通过 `CLOUDTEA_ADMIN_BOOTSTRAP_USERNAME` 和 BCrypt 格式的 `CLOUDTEA_ADMIN_BOOTSTRAP_PASSWORD_HASH` 初始化，没有内置生产密码。真实凭据只在后端环境中设置，不随交付包分发。

## 源码构建与验证

### 顾客端网页体验版

在仓库根目录运行 `python h5-app/build.py`，再运行 `python h5-app/serve.py`，打开 `http://127.0.0.1:8100/`。构建复用 `wechat-miniprogram/` 的顾客端源码，预览服务器将 `/api/` 请求转发到 CloudBase。默认可浏览公开内容，也可以在「我的」中使用顾客账号登录。

如需自动登录，构建前在当前终端设置 `CLOUDTEA_H5_DEMO_USERNAME`、`CLOUDTEA_H5_DEMO_PASSWORD` 和 `CLOUDTEA_H5_DEMO_STORE_ID`。这三个值会写入浏览器可读的构建产物，仅适用于允许公开的演示顾客账号。部署时将 `h5-app/dist/` 的内容上传到 CloudBase 静态托管的 `/h5/`，并确保同源的 `/api/` 指向演示后端。

### 参赛版构建

准备 Java 21、Node.js 22、Python 3.11+ 与 Docker Desktop，安装依赖后执行收口验证脚本。脚本用隔离数据库运行后端完整回归，再验证前端并构建两个 Web；实际结果以验收索引链接的报告为准。

```powershell
python -m pip install -r scripts/requirements.txt
npm.cmd ci
npm.cmd ci --prefix merchant-web
npm.cmd ci --prefix admin-web
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verify-release.ps1 -OutputDirectory docs/validation/user-feedback-20261002
# 单独复查前端及契约
npm.cmd run check
npm.cmd run test:frontend
python scripts/check-contracts.py
```

合成评测、模拟供应商协议测试、真实云端调用与手机验收是不同范围；历史 120 条评测含 OCR 待验证项，不是模型准确率指标。CI 配置不代表未经运行的当前远端流水线已通过。

## 打包与提交

先完成构建与验收，再执行：

```powershell
python scripts/package-contest.py --date 20261002 --check-only
python scripts/package-contest.py --date 20261002 --output releases/CloudTeaV2-feedback-20261002.zip
python scripts/package-contest.py --verify releases/CloudTeaV2-feedback-20261002.zip
```

脚本检查启动必需项、常见凭据特征，逐文件核对包内 SHA-256；`.zip.sha256` 记录整包摘要。包不含依赖缓存、Git 历史、临时 `work/`、私有环境文件或旧压缩包；旧角色图大位图不收录，保留矢量与源数据。提交时采用赛事要求的“第九届传智杯-AI小程序赛道-云茶社.zip”；最终文件名、大小及摘要以[验收索引](docs/validation/user-feedback-20261002/README.md)为准。

## 交付文档

- [七项参赛说明与待填写信息](docs/contest-submission.md)
- [当前模块架构图与源码依据](docs/diagrams/module-architecture/使用说明与核对依据.md)
- [参赛版架构与接口](docs/contest-architecture.md) · [功能编号对应表](docs/contest-function-mapping.md)
- [顾客与商城接口契约](contracts/contest-storefront.md)
- [商家上新工作流交付](docs/merchant-workflow/delivery.md)
- [顾客智能体实现说明](docs/customer-agent-handoff.md)
- [人工操作表](docs/manual-actions.md) · [部署与回退](docs/deployment.md)
- [来源、历史与 AI 辅助说明](docs/history-and-ai-use.md)

`docs/release-closure/` 和较早交付文档是阶段设计与历史记录；其测试数字、页面数量或待验证状态与当前索引不同时，应结合文件日期阅读，不覆盖后续已留证结果。
