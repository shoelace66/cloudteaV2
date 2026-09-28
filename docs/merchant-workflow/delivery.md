# 商品上新工作流：交付与验收

版本：2.0.0-merchant-workflow；日期：2026-09-28。首版代码、数据库迁移、三端接入及本地验收已完成；未部署生产环境。

关联：[实现方案](implementation-plan.md) · [技术设计](technical-design.md) · [接口契约](../../contracts/merchant-workflow.md) · [机器可读验收记录](../evidence/merchant-workflow/test-summary.json)

## 1. 已交付的使用路径

商家 Web 新增“上新工作流”：店员录入商品及知识资料、上传主图、确认事实，生成小程序/朋友圈/通用社媒内容，调整文案与排期，提交店主审核。店主确认冻结版本后，商品、知识和营销发布记录在同一事务中提交。

小程序首页展示当前门店的主横幅和新品卡片，推广详情进入现有购买或预约。购买仍经过真实报价与用户确认。商家可查看曝光、点击、关联订单/预约及核验收款，导出已审核的文案、图片和校验清单。素材导出不会自动向朋友圈或其他平台发帖。

支持只发布商品、单渠道失败后取消选择、人工编辑、重试、取消、审核退回、来源变化后的重新确认、从已完成运行创建营销修订。修订复用商品并替换当前营销发布，历史运行保留。

## 2. 代码位置

| 内容 | 入口 |
| --- | --- |
| 流程、版本、队列、审核与原子发布 | [merchantworkflow](../../backend/src/main/java/com/cloudtea/merchantworkflow/) |
| 文案校验、模型适配、图片、素材授权、推广与归因 | [marketing](../../backend/src/main/java/com/cloudtea/marketing/) |
| 复用商品/导入/活动业务命令 | [CatalogCommandService](../../backend/src/main/java/com/cloudtea/catalog/CatalogCommandService.java)、[CatalogImportService](../../backend/src/main/java/com/cloudtea/catalog/CatalogImportService.java)、[CampaignCommandService](../../backend/src/main/java/com/cloudtea/operations/CampaignCommandService.java) |
| 商家工作台、幂等命令与私有图片预览 | [workflows](../../merchant-web/src/workflows/) |
| 顾客首页与推广详情 | [store](../../wechat-miniprogram/pages/store/)、[promotion](../../wechat-miniprogram/pages/promotion/)、[推广组件](../../wechat-miniprogram/components/promotion-banner/) |
| 小程序事件和触点状态 | [marketing.js](../../wechat-miniprogram/utils/marketing.js) |
| 增量迁移 | [V16](../../backend/src/main/resources/db/migration/V16__merchant_workflow.sql)、[V17](../../backend/src/main/resources/db/migration/V17__marketing_publication.sql)、[V18](../../backend/src/main/resources/db/migration/V18__marketing_attribution.sql) |
| 文案结构契约 | [merchant-marketing-copy.v1.json](../../contracts/schemas/merchant-marketing-copy.v1.json) |

没有引入独立工作流平台。数据库保存运行、节点、尝试、审核和幂等响应；Worker 在短事务中领取任务，模型/OCR/图片渲染在事务外运行。输入版本、lease 与 fence 防止取消后的晚响应提交。

## 3. 本地启动与交付包

交付包：`releases/CloudTeaV2-merchant-workflow-20260928.zip`，校验文件为同名 `.zip.sha256`。包内包含源码、两个 Web 构建、`runtime/cloudtea-backend.jar`、小程序、中文字体及许可、文档和验收证据。`BUILD-MANIFEST.json` 逐文件记录 SHA-256，并明确本次包含未提交的工作树修改，不将基准 Git 提交当作本次构建提交。

解压到可写目录后，准备 Java 21、Node.js 22 和 Docker Desktop，在项目根目录运行：

```powershell
# 按本机安装位置设置 Java 21；已配置 JAVA_HOME 时省略
$env:JAVA_HOME='D:\Android Studio\jbr'
$env:PATH="$env:JAVA_HOME\bin;$env:PATH"
powershell -ExecutionPolicy Bypass -File scripts/start-demo.ps1
# 使用完毕后停止本项目演示进程
powershell -ExecutionPolicy Bypass -File scripts/stop-demo.ps1
```

默认商家端 `http://127.0.0.1:8080`，管理员端 `http://127.0.0.1:8081`，后端 `http://127.0.0.1:8082`，数据库端口 55432。占用时通过 `-MerchantPort`、`-AdminPort`、`-BackendPort`、`-DatabasePort` 指定空闲端口。脚本仅启动本地演示；开启工作流、队列及公开展示，关闭真实文案模型，生成本次演示签名密钥。`-DisableMerchantWorkflow` 可关闭新功能。小程序开发者工具导入根目录 `project.config.json`，核对 `wechat-miniprogram/config.js` 接口地址。

本轮验收使用独立 Compose 项目 `cloudtea-workflow` 的 PostgreSQL 17.8（端口 55439），每个后端测试类使用独立 schema；浏览器演示使用 `cloudtea_workflow_demo`。后端容器和浏览器代理端口为 18082、18080，没有改用本机已占用的 8080 服务。

## 4. 配置与运行限制

完整配置见[技术设计第 13 节](technical-design.md#13-配置迁移与运行)、[生产示例](../../deploy/production.env.example)和[本地示例](../../deploy/merchant-workflow.local.env.example)。配置示例本身不会被 Java 自动加载，需交给启动脚本/环境变量或 Compose。

| 配置 | 作用 |
| --- | --- |
| `CLOUDTEA_MERCHANT_WORKFLOW_ENABLED` | 商家流程开关，生产默认 false |
| `CLOUDTEA_MERCHANT_WORKFLOW_WORKER_ENABLED` | 领取新机器节点，生产默认 false |
| `CLOUDTEA_MARKETING_PUBLIC_ENABLED` | 小程序公开推广，生产默认 false |
| `CLOUDTEA_MARKETING_COPY_ENABLED` | 真实营销文案调用，生产默认 false |
| `CLOUDTEA_AI_ENABLED` 与 `DASHSCOPE_*` | 真实文案同时要求 AI 总开关和有效地址、型号、Key；不满足时明确标记 TEMPLATE |
| `CLOUDTEA_MARKETING_EVENT_SIGNING_KEY` | 随机服务端签名密钥，至少 32 字节；生产没有默认值 |
| `CLOUDTEA_MARKETING_FONT_PATH` | 固定中文字体文件；容器中为 `/app/fonts/NotoSansCJKsc-Regular.otf` |
| `CLOUDTEA_MARKETING_ASSET_DIRECTORY` | 营销图片持久目录，与原始资料目录分开 |

默认并发 2、模型超时 30 秒、每店每小时最多预留 30 次模型调用。普通可恢复模型错误最多自动尝试三次；无效结构最多两次后使用有标记的模板。一次生成及其人工重试累计最多六次尝试；达到限制后可人工编辑或建立新的生成版本。图片不能容纳全部内容时明确失败，不静默裁掉文字。

字体是随包固定的 Noto Sans CJK SC，附 [来源与哈希](../../backend/fonts/README.md)和 [SIL OFL 1.1 原文](../../backend/fonts/OFL.txt)。Windows 与 Linux 容器均实际生成过中文图片。构建容器安装 Java2D 所需组件，使用非 root 用户运行；Compose 为原始资料和营销图片各配置独立持久卷。多后端实例必须共享同一受控素材存储；当前本地文件实现不支持彼此独立磁盘上的多副本发布。

公开图片按有效发布授权，并使用 no-store；不可通过公共接口读取来源文件、未选中素材或仅社媒渠道图片。签名展示令牌有效 10 分钟，触点有效 24 小时。更换签名密钥后旧展示令牌立即失效，客户端应刷新推广。事件单批最多 20 条，服务端限制 128 KiB/请求、每进程每来源地址 200 请求/分钟；多实例统一限流应由入口网关承担。

图片原件应为商家实拍。验收用的是明确标注“合成测试图”的绘制图片，不作为真实商品图。当前功能没有让模型生成商品包装、价格图或二维码。

## 5. 健康、观测与回退

`/actuator/health` 包含数据库和 merchantWorkflow 检查。启用时验证持久目录读写、固定字体中文覆盖，以及公开展示所需签名密钥；生产应保持 Actuator 仅通过受控运维入口访问。

Micrometer 注册 `cloudtea.workflow.steps`、`attempts`、`oldest.wait.seconds`、`timeouts`、`template.creatives`、`render.failures`，前几项是数据库中当前/累计记录的 gauge，不是每秒速率。`cloudtea.workflow.publish.conflicts` 与 `cloudtea.marketing.public.rejected` 是进程内 counter，重启后归零；公开拒绝理由区分接口不可用与资产/快照失败，SQL 中因来源或排期失效被排除的记录不会逐条上报计数。按 runId、stepId、attempt、fence 与耗时关联 Worker 日志和数据库错误码，不记录完整原始资料、密钥或 Bearer。

迁移 V16–V18 仅增加新表、可空字段及必要约束，保留 V1–V15。备份 PostgreSQL 与文件卷时需要一致的业务时间点。首版没有自动清理营销事件；统计查询最长 31 天。计划清理前需单独制定保留与归档策略，不能删除明细后仍声称历史统计完整。

回退先关闭公开展示、流程开关和 Worker 开关，再等待已领取操作结束；关闭开关不自动撤回已发布商品。保留扩展表结构和素材卷，不运行破坏性降级迁移。需要撤回商品时通过原有显式业务入口操作；需要停止活动时由店主在效果页停止推广。

## 6. 验收结果与证据

本轮结果：后端 **153 项**（包含 11 项工作流集成测试、3 项文案策略测试）通过，零失败/跳过；小程序 **38 项**（含 7 项营销行为测试）、商家 **16 项**（含 3 项工作流 API 测试）通过。两个 Web 构建、8 个 Schema/契约检查、12 页小程序静态检查和 Linux 容器构建通过。精确时间、环境与哈希见 [test-summary.json](../evidence/merchant-workflow/test-summary.json)。

浏览器端到端测试使用真实后端、PostgreSQL、HTTP、图片渲染和商家 UI；顾客侧执行真实小程序页面控制器，但 wx 导航、生命周期和网络桥接采用测试壳。覆盖保存成功但响应丢失后的相同幂等键重放、三渠道生成、店主审核、素材下载、关联下单、统计，以及 1440/1024/768/375 像素视口。

| 验收项 | 证据与覆盖方式 |
| --- | --- |
| W01 正常上新 | productOnlyAtomicPublishIdempotencyAndStaffBoundary；浏览器完整链路 |
| W02 幂等与并发审核 | createReplayConflictAndCancellation、twoOwnersApprovingTheSameSnapshotPublishOnlyOnce；浏览器故意丢失保存响应 |
| W03 取消与恢复 | cancelledInFlightModelCannotCommitLateOutput、expiredWorkerLeaseRecoversWithoutDuplicatingBusinessArtifacts；通过注入过期 lease 模拟进程中断，无真实断电测试 |
| W04 版本与审核失效 | sourceChangeRejectsFrozenReviewAndRefreshRequiresConfirmation；旧响应丢弃与前端保留编辑 |
| W05 身份及范围 | tenantStoreAndPrivateFileAuthorizationAreEnforcedOverHttp；原有管理员身份隔离测试 |
| W06 模型降级与事实校验 | invalidModelOutputRetriesWithinBudgetThenMarksTemplateFallback、MarketingCopyPolicyTest；真实云端响应未验证 |
| W07 单渠道失败 | oneChannelRenderFailureCanBeOmittedWhileProductAndOtherChannelPublish，注入排版失败 |
| W08 原子发布 | finalPublishFailureRollsBackProductKnowledgeAndRun，在最后更新注入数据库约束失败并验证回滚与重试 |
| W09 字体、图片与导出 | allThreeTemplateChannelsRenderAndPublish 校验 ZIP 文件及 manifest 哈希；Linux 渲染与截图人工检查 |
| W10 私有与公共素材 | 跨范围文件读取被拒，原始图片不能通过公开推广路径获取 |
| W11 排期及来源失效 | 集成测试覆盖未开始、已结束、门店停用、撤回、售罄、改价和修订替换 |
| W12 降级与切店 | marketing.test.cjs 覆盖列表失败、切店/身份变更后的晚响应、匹配当前门店 |
| W13 归因可信边界 | 同事件重复/伪造令牌、订单与预约业务关联、DEMO 收款不计收入；原有订单幂等回归 |
| W14 内容修订 | 集成测试复用商品和知识版本、只保留一个未完成修订、替换发布并保留旧运行 |
| W15 既有业务 | 完整 Java、顾客智能体/小程序行为、商家 API 回归及管理员构建 |

查看[完整浏览器记录](../evidence/merchant-workflow/verification.json)、[审核截图](../evidence/merchant-workflow/merchant-review.png)、[中文横幅](../evidence/merchant-workflow/published-banner.png)、[发布结果](../evidence/merchant-workflow/merchant-result.png)、[移动端截图](../evidence/merchant-workflow/merchant-mobile.png)。

这些结果不代表真实百炼内容质量、腾讯 OCR/ASR、微信登录与真机原生渲染已验收。上线前仍需在真实账号验证域名、图片、分享和真实模型；本轮没有调用付费模型或自动发布到外部社媒。

## 7. 复验命令

```powershell
# 测试数据库需为独立开发实例；此处对应本轮已启动的 55439
backend\mvnw.cmd -f backend\pom.xml '-Dcloudtea.test.jdbc-url=jdbc:postgresql://127.0.0.1:55439/cloudtea' '-Dcloudtea.test.jdbc-username=cloudtea' '-Dcloudtea.test.jdbc-password=cloudtea_dev_only' verify
node --test scripts/customer-agent.test.cjs scripts/customer-surface.test.cjs scripts/marketing.test.cjs
npm.cmd test --prefix merchant-web
npm.cmd run build:web
python scripts/check-contracts.py
npm.cmd run check
# 仅对开启开发身份的隔离演示服务执行
$env:CLOUDTEA_BROWSER_CHANNEL='msedge'
$env:CLOUDTEA_TEST_API='http://127.0.0.1:18082'
$env:CLOUDTEA_TEST_WEB='http://127.0.0.1:18080'
node scripts/merchant-workflow-e2e.cjs
# 必须先完成当前源码构建，再生成含逐文件哈希的归档
python scripts/package-submission.py
```

无 JDBC 参数时，部分集成测试会跳过，不能据此声称本轮 153 项均通过。真实模型测试应使用单独的商家测试商品、明确预算和有效密钥，避免把模板演示误记为模型验收。
