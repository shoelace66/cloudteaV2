# 需要人工完成的事项

本次交付是可复现的三端参赛演示程序。下表区分账号/平台操作、人工验收与未启用的增强能力。没有真实账号的项目不以本地测试冒充开通成功。程序验收见 [交付验收](submission-readiness.md)，操作顺序见 [演示流程](demo-walkthrough.md)。

| 优先级 | 事项 | 人工需要做什么 | 程序/配置位置 | 完成凭据 |
| --- | --- | --- | --- | --- |
| 提交前必做 | 微信小程序主体与 AppID | 使用团队有权使用的小程序主体，在开发者工具中替换根目录及小程序目录配置里的 AppID；确认团队成员权限 | `project.config.json`、`wechat-miniprogram/project.config.json` | 开发者工具可编译、预览，项目成员可访问 |
| 提交前必做 | 小程序真机 UI 验收 | 按演示文档在 iOS/Android 各一台设备验证顾客和店员流程；检查底部安全区、键盘遮挡、字体、录音授权、切后台计时、断网重试 | `wechat-miniprogram/`；已有 12 页结构检查和真实后端页面逻辑回归，但不等同于微信原生渲染验收 | 真机截图、设备/系统/基础库版本、完整流程视频 |
| 云体验版必做 | 腾讯云 CloudBase 云托管 | 在自己的腾讯云账号创建环境/服务，构建后端 Dockerfile，设置容器监听 8082、健康路径 `/actuator/health`、VPC、资源上限与告警；保存环境和版本号 | `backend/Dockerfile`、`deploy/production.env.example` | 可访问的 HTTPS 健康检查与部署版本记录；[官方云托管说明](https://cloud.tencent.com/document/product/876/46901) |
| 云体验版必做 | PostgreSQL 与私有文件存储 | 创建支持 pgvector 的 PostgreSQL 17 数据库；配置 SSL/备份/内网访问。为 `/app/data/uploads` 挂载持久私有目录；不要让云实例重建丢失资料 | `DB_URL`、`DB_USERNAME`、`DB_PASSWORD`、`CLOUDTEA_FILE_DIRECTORY`；Flyway 自动迁移 V1～V11 | 迁移成功、重启资料仍可访问、备份恢复记录 |
| 云体验版必做 | HTTPS 域名与微信合法域名 | 给 API/商家端配置 HTTPS，按平台要求完成域名登记；将 API 域名加入小程序 request/uploadFile 合法域名；关闭开发工具不校验域名选项 | `wechat-miniprogram/config.js`、微信后台；本地预览脚本仅绑定回环地址 | 真机可请求业务接口，不依赖开发工具绕过校验 |
| 云体验版必做 | 真实微信登录 | 在密钥管理中注入 AppID/AppSecret 和服务租户/门店 ID，设置 `CLOUDTEA_DEV_AUTH_ENABLED=false`，验证 code 登录、会话过期与退出；密钥不要提交 GitHub | `WECHAT_APP_ID`、`WECHAT_APP_SECRET`、`WECHAT_DEFAULT_TENANT_ID`、`WECHAT_DEFAULT_STORE_ID` | 真机通过微信身份登录；`X-Dev-Actor` 在云环境无效 |
| 云体验版必做 | 首位店主授权 | 首位店主先在小程序登录，在“我的”复制账号编号；数据库管理员核对真实负责人后运行 bootstrap SQL；后续店员使用工作台一次性邀请 | `deploy/bootstrap-owner.sql` | 店主能确认电脑登录，普通顾客无法进入商家管理接口 |
| 云体验版必做 | 环境切换 | 配置小程序 HTTPS 地址、租户/门店 ID；体验/正式版自动关闭开发身份；生产启动不使用 `compose.dev.yml` | `wechat-miniprogram/config.js`、`deploy/compose.production.yml` | 三端操作对应同一租户、同一门店、同一数据库 |
| AI 展示前必做 | 百炼模型账号与预算 | 开通团队可用模型、确认区域和固定模型 ID、设置费用上限，注入 API Key 并开启 `CLOUDTEA_AI_ENABLED`；当前实现调用模型生成导购摘要，事实和价格仍由业务接口提供 | `deploy/ai.env.example`、`cloudtea.ai.chat.model` | 真实请求号、usage、超时/降级记录；不要将规则结果标成真实模型效果 |
| 展示 OCR 时必做 | 腾讯 OCR 开通与联调 | 开通高精度文字识别，创建最小权限子账号密钥；开启 OCR 配置，上传授权包装素材，对照原图审核字段；代码已接官方 SDK | `TENCENT_SECRET_ID`、`TENCENT_SECRET_KEY`、`TENCENT_REGION`、`TENCENT_OCR_ENABLED=true` | OCR 请求号与原文；[GeneralAccurateOCR](https://cloud.tencent.com/document/api/866/34937) |
| 展示语音时必做 | 腾讯 ASR 与麦克风授权 | 开通一句话识别并开启 ASR；在小程序录音后校对输入框内容，再点击发送。客户端最多 59 秒，服务端限制 3MB | `TENCENT_ASR_ENABLED=true`；共用腾讯子账号密钥 | 真实转写、失败回退、授权拒绝测试；[SentenceRecognition 官方限制](https://cloud.tencent.com/document/product/1093/35646) |
| 提交材料必做 | AI 评测人工审核 | 复核 120 条合成用例及标签；20 张包装图为项目原创测试图。用获授权真实模型/OCR执行独立评测并记录失败，不将 100 条本地结构回归当成模型正确率 | `evaluations/cases/submission-v1.jsonl`、`evaluations/fixtures/` | 人工签字/审核记录、逐例模型输出、事实和引用支持率、真实费用 |
| 经营试点必做 | 商品资料与数据授权 | 替换虚构演示门店、商品、地址和坐标；取得包装资料与试点用户授权；确认真实价格、库存、冲泡资料、售后规则 | 商家商品/知识/门店设置；种子数据明确为虚构 | 商户确认记录和资料授权，不把演示数据当作真实经营效果 |
| 提交前必做 | 视频、截图与参赛信息 | 按赛事最新表单填写团队信息、作品说明、历史迭代、AI辅助开发说明；录制顾客—店员—商家闭环，不仅展示静态页面 | `docs/demo-walkthrough.md`、`docs/evidence/` | 可播放的视频、完整作品材料、有效体验入口 |
| 提交前必做 | 体验成员与赛事提交 | 微信后台添加评委体验权限，上传体验版并验证二维码；如评委需访问私有 GitHub 仓库，添加受邀账号或按赛事要求提供 ZIP | 微信后台、GitHub 仓库设置、参赛平台 | 评委可打开体验版与源码包；最终提交回执 |

以下是**本次参赛演示未启用的范围**，不能只填写账号就声称完成，提交说明应保留这些边界：

| 能力 | 当前程序状态 | 如果之后上线需要做什么 |
| --- | --- | --- |
| 微信在线支付/自动退款 | 未启用，明确返回未配置；本次以“门店实际收银凭据登记—交付—人工退款确认”完成流程 | 有商户资质后另行实现并实测 APIv3 验签、查单、关单、退款回调和对账；本次不展示 `wx.requestPayment` 成功 |
| 微信订阅消息 | 已有授权/队列/失败状态，真实发送 Gateway 未启用 | 审批模板、配置并实现真实发送与额度对账；当前在应用内查看预约/退款/工单进度 |
| 真实 Embedding/Rerank、视觉商品判断 | 当前为本地向量占位和授权关键词/商品知识检索，未接真实向量/重排/视觉服务 | 若作为评分亮点，需要继续实现并进行单独效果验收，不将 SDK 摘要调用写成完整动态 Agent |
| 数据库 RLS、COS、病毒扫描 | 目前为应用层权限隔离、私有本地目录及文件结构检查；不声明数据库第二层隔离或杀毒完成 | 多商户商业上线前完成 RLS、账号分权、私有 COS 适配及扫描服务，并补安全测试 |
| 平台内容安全与公网限流 | 有本地规则审核、Nginx 登录限流示例 | 公开运营前接平台内容安全、网关限流、隐私保留策略；不能将本地词表视为平台合规审核 |
| 长期经营效果与负载指标 | 有事件、实验和局部回归；本地评测不是方案中 80 SKU / 5000 块 / 8 并发的负载验收 | 在授权真实数据和固定环境中执行负载/恢复/试点，保留分母、观察窗口和失败数据 |

本机 Docker Hub 拉取新基础镜像时遇到网络错误，因此本次实际运行证据采用“真实 PostgreSQL 容器 + 已构建 JAR + 已构建商家端”。完整容器构建定义已提供，需在网络可用的开发机或云构建环境运行。
