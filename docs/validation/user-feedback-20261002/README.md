# 用户反馈修订验收 · 2026-10-02

本轮对应用户实测提出的六项修改。此前版本的截图、测试与发布记录保留在[首次收口索引](../release-closure-20261002/README.md)，不作为本轮新功能已通过的证据。

## 修改结果

1. 微信登录继续使用微信身份绑定业务账号；“我的”显示已保存昵称和头像，首次资料未完善有明显入口。按[微信官方头像昵称填写规则](https://developers.weixin.qq.com/miniprogram/dev/framework/open-ability/userProfile.html)，头像和昵称须用户主动选择，不能静默读取微信号或头像。个人资料新增微信头像选择、拍照及相册上传，支持 JPG/PNG、最大 2 MB；服务端校验真实图片、缩放并移除元数据后存入数据库，返回可访问图片地址，不保存临时路径。
2. “我的收藏”和“最近浏览”从个人资料移出，在“我的”各有独立入口。列表左图右文，浏览时间为灰色小字；下架和当前门店不可售记录保留说明并禁止跳转到无效商品。
3. 删除“重播动画”入口、事件与重播参数处理；保留首次启动品牌动画及减少动效设置。
4. 积分页、优惠券页分开。积分页有余额、签到、积分流水与兑换区；优惠券页有免费领取和个人券包。券面采用 WXSS 茶叶图案、券额与门槛、有效期及状态，兑换先确认所需积分，明确已兑、余额不足和失效状态。
5. 每日按上海时区签到一次得 5 分；积分领取及兑换在数据库内串行校验，重复操作不重复发放或扣除。会员等级按已确认真实付款且已收货订单的退款后净实付成长：茶友、满 500 元知茶客、满 2000 元雅集会员。兑换不影响成长，退款可降低成长；不足冲回的积分记录待补扣。没有实现的折扣权益不展示。模拟付款不赠消费积分或成长，V33 修正历史误奖，保留有明确来源的 600 分演示种子。
6. 功能问题使用与源码同步的平台说明，茶知识仅在明确检索时进入候选。参考资料只显示最终答案实际引用的有效来源，运行中的候选及旧对话遗留资料不再自动展示。

## 自动回归

- [后端 PostgreSQL 回归](backend-tests.json)：232 项，失败、错误和跳过均为 0；包含头像存取、非法图片、会员迁移、并发签到/兑换、退款成长、AI 引用筛选及三轮历史隔离。
- 小程序当前 24 页、42 个 JavaScript 文件通过静态检查；新增校验阻止 WXML 表达式中错误使用 HTML 转义运算符。
- [前端回归](frontend-tests.json)：119 项全部通过，包含头像文件读取/账号切换、资料失败隔离、兑换确认和路由拆分。
- [微信原生布局](profile-native-ui.json)：7 页、16 项断言通过，零运行异常。截图使用合成 UI 数据，不冒充真实账户业务结果：[我的](ui-profile.png)、[个人资料](ui-personal.png)、[收藏](ui-favorites.png)、[浏览](ui-history.png)、[优惠券](ui-coupons.png)、[积分](ui-points.png)、[会员](ui-membership.png)。
- [官方 CLI 预览](preview-info.json)：24 页，包体 1,247,168 字节；[微信预览二维码](微信预览二维码.png)需使用有预览权限的微信扫码。仅生成预览，没有提交审核或正式发布。二维码摘要与前端源码树保留在元数据，CLI 未提供编译包摘要。

## 真实 AI 多轮复验

首次 030 发布后的[失败记录](ai-relevance-030.json)保留了完整三问：功能问题单轮已正常，但先问茶冲泡再问会员时，历史顾客问题被模型当成尚未处理的指令，重复介绍冲泡并附上茶资料。修复将历史发言明确作为已结束的指代背景，当前请求成为唯一当前问题；忘记/更正的偏好仍过滤。

031 [真实模型复验](ai-relevance.json)的 27 项检查全部通过：平台功能问题无茶检索与来源；红茶问题仅答当前问题，引用实际发布的云岭蜜香红茶说明，正文与来源 key 一致；随后询问会员只回答等级及签到、兑换、退款规则，无茶资料和历史内容复述。运行中候选不显示，恢复对话仍保持相同来源。此结果是三个真实样本，不是模型全部回答质量的保证。

## 云端与交付

- [最终云发布](cloud-release-031.json)：`cloudtea-api-031` 正常且承接 100% 流量。发布的是提交 `7f91a53` 的完整已验证 JAR，71,748,726 字节，SHA-256 `364f4d65bf4ea3c412d8925dfd634079bd2c3ff7bb597239e2b3f5569f85a2cc`，云构建实际检查摘要成功。资源保持 1 核、2 GB、最小 0 / 最大 1 实例，保留环境变量键集合、VPC 与访问方式。
- [031 业务 HTTP 验收](benefits-http.json)：24 项通过。新实例演示账户 600 分，签到后 605 分，兑换 200 分券后 405 分；重复签到、兑换不重复记账。会员成长保持 0；收藏、浏览、头像上传及匿名 JPEG 读取一致。上传使用合成小图，不使用私人照片。此前 030 记录保留为[过程证据](benefits-http-030.json)。
- 发布前合并远端新增的商家修复 `2b56a72`，保留其 7 个文件；[原作者说明](../../../merchant-web/BUGFIX-2026-10-02.md)列明订单、退款、商品与页面状态修复。另修复保存后等待列表刷新导致按钮不可用，以及命令处理中切换流程导致忙态无法解除的问题。商家 Node 测试 25 项通过，其中 5 项使用受控挂起、失败和乱序请求检查状态；TypeScript 检查和 Vite 构建通过，[完整工作流复验](merchant-workflow/verification.json)通过。新商家静态资源同步云端，再次执行公开摘要与浏览器检查。小程序源码及 031 后端 JAR 不受此合并影响。
- [微信原生云通道](wechat-release-native.json)：9 项通过，包括真实 `wx.login` 身份与权限隔离、单次预录音频真实 ASR、已发布知识 B 版本及向量可用。未将验收会话写入前端登录存储，不保存 code 或令牌；样本音频不算现场录音。
- [公开文件核对](cloud-public.json)：商家、管理端共 6 个公开文件与交付构建 SHA-256 相同，健康检查及微信配置正常。[真实浏览器验证](cloud-browser.json)：商家 9 个模块、管理 5 个模块、创建券后顾客领取、投诉后管理员受理通过。
- [解压启动](package-startup.json)：候选完整包在新目录按 `start-demo.ps1` 启动，8 项检查通过，运行 JAR 与 031 云端 JAR 相同。最后归档只加入验收材料，最终 ZIP 与逐文件哈希验证结果随发布资产提供。
- 源码业务提交的 [GitHub CI](https://github.com/shoelace66/cloudteaV2/actions/runs/37018366687) 已成功；包括后端、前端、Web 构建及跨端业务回归。最终发布对应提交的 CI 结果随 Release 的 `.ci.json` 提供，以该文件的实际 conclusion 为准。

合并后 CI `37020808699` 首次运行在准备素材按钮处超时，同提交第二次运行通过；失败截图显示已保存但列表仍加载。本地未完整重现该次网络滞留，使用受控挂起列表请求复现并修复按钮阻塞，没有延长端到端超时。新实现另经完整工作流验证。

完整包入口：[GitHub 用户反馈修订版](https://github.com/shoelace66/cloudteaV2/releases/tag/contest-feedback-20261002)。资产包括 `CloudTeaV2-feedback-20261002.zip`、整包 `.sha256`、解压与 JAR 一致性 `.verification.json`、最终 `.ci.json`。包内 `BUILD-MANIFEST.json` 逐文件记录摘要，避免把 GitHub 自动源码 ZIP 当成可运行交付包。

云端商家地址：[工作台](https://envofcloudtea-d5gzdwmw52e1d5aeb-1413943685.ap-shanghai.app.tcloudbase.com/)；管理员地址：[管理后台](https://envofcloudtea-d5gzdwmw52e1d5aeb-1413943685.ap-shanghai.app.tcloudbase.com/admin/)。小程序使用本目录新版预览二维码。

## 复验入口

```powershell
npm.cmd run check
npm.cmd run test:frontend
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verify-release.ps1 -OutputDirectory docs/validation/user-feedback-20261002
$env:CLOUDTEA_VERIFICATION_OUTPUT='docs/validation/user-feedback-20261002'
node scripts/verify-feedback-benefits.cjs
node scripts/verify-feedback-ai.cjs
# 微信开发工具自动化端口开启后，可选原生验收：
npm install --no-save --prefix .runtime/wechat-check miniprogram-automator@0.12.1
$env:NODE_PATH=(Resolve-Path .runtime/wechat-check/node_modules).Path
$env:CLOUDTEA_BACKEND_VERSION='cloudtea-api-031'
node scripts/verify-profile-ui.cjs
node scripts/verify-wechat-release.cjs
# 构建和验收完成后生成可运行完整包：
python scripts/package-contest.py --date 20261002 --output releases/CloudTeaV2-feedback-20261002.zip
python scripts/package-contest.py --verify releases/CloudTeaV2-feedback-20261002.zip
```

云端脚本使用显式演示顾客；签到、积分兑换及合成头像会写入演示数据，AI 脚本实际调用配置的模型。物理手机相机、相册与微信资料授权仍需参赛者扫码实测。云端使用临时演示 PostgreSQL，实例重建会恢复种子，已上传头像等业务数据不具备生产环境持久性；比赛以当前云端和本地交付包为演示范围。
