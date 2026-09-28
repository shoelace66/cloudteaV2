# 商品上新与营销发布工作流 API 契约

版本：1.1（已实现）；日期：2026-09-28。接口由功能开关控制，默认关闭；运行配置见[交付文档](../docs/merchant-workflow/delivery.md)。

关联：[实现方案](../docs/merchant-workflow/implementation-plan.md) · [技术设计](../docs/merchant-workflow/technical-design.md) · [文案 Schema](schemas/merchant-marketing-copy.v1.json)

## 1. 通用约定

- 商家使用既有 Bearer 会话，角色 OWNER/STAFF；租户、门店、操作者从会话取得。请求不能传身份、系统提示词或工具名称，未知属性拒绝。
- UUID 使用标准字符串；金额是整数分，净含量使用十进制字符串（最多两位小数），禁止二进制浮点承担金额。时间为 ISO 8601，必须有 `Z` 或时区偏移。
- 商家变更命令须带 `Idempotency-Key`（1～80 字符）；文件上传的重放返回原资源。编辑已有资源另带 `expectedRevision`（正整数）。已成功重放先于旧版本校验处理。
- 同键同内容重放返回原 HTTP 状态及已存响应，可加 `Idempotent-Replay: true`；同键不同内容返回 409。异步排队返回 202，重放不重新排队，客户端 GET 最新运行。
- 错误沿用 `{error:{code,message,retryable},traceId}`。本契约中的可重试标记需要新增错误码映射；客户端不得把所有 409 都自动重试。
- 店员只编辑本人未完成流程，店主可编辑本店所有未完成流程。全部商家接口都拒绝顾客和 ADMIN 身份。资源查询先限定范围，跨范围返回 404。
- 列表使用 `limit`（默认 20，上限 100）及不透明 `cursor`，按 updatedAt/id 倒序，返回 `{items,nextCursor}`；游标绑定筛选条件和门店，不接受 SQL 排序表达式。

## 2. 商家端点清单

前缀 `/api/v1/merchant/workflows`：

| 方法与路径 | 请求/权限 | 成功响应 |
| --- | --- | --- |
| GET `/templates` | 商家 | 200，模板键/版本、渠道、字段约束及能力开关 |
| POST `/source-files` | multipart file；商家；幂等键 | 201，`{id,name,mediaType,byteSize,sha256}`，仅存储、不建知识文档 |
| GET `/source-files/{id}/content` | 同店商家 | 原文件流，私有，不缓存 |
| POST `/runs` | CreateRun；商家 | 201，Run |
| GET `/runs` | status、limit、cursor；商家 | 200，分页 RunSummary |
| GET `/runs/{id}` | 本店商家 | 200，Run |
| PATCH `/runs/{id}/draft` | `{expectedRevision,draft}`；可编辑者 | 200，Run；完整替换 draft，不使用隐式深层合并 |
| POST `/runs/{id}/extract` | `{expectedRevision}`；可编辑者 | 202，Run；解析来源资料后 WAITING_INPUT |
| POST `/runs/{id}/prepare` | `{expectedRevision}`；可编辑者 | 202，Run；保存草稿，生成选定渠道并渲染 |
| POST `/runs/{id}/channels/{channel}/generate` | `{expectedRevision}`；可编辑者 | 202，Run；仅指定渠道，建立新 generation |
| POST `/runs/{id}/creatives/{channel}` | `{expectedRevision,content}`；可编辑者 | 202，Run；保存 MANUAL 新版本，排队重新渲染 |
| POST `/runs/{id}/submit` | SubmitReview；可编辑者 | 200，Run；成功转 WAITING_REVIEW |
| POST `/runs/{id}/review` | ReviewDecision；仅店主 | 200，Run；批准后 SUCCEEDED，退回 WAITING_INPUT |
| POST `/runs/{id}/retry` | `{expectedRevision,stepId}`；可编辑者 | 202，Run；仅允许服务端判定可重试的当前失败步骤 |
| POST `/runs/{id}/cancel` | `{expectedRevision,reason?}`；可编辑者 | 200，Run=CANCELLED |
| POST `/runs/{id}/revisions` | `{expectedRevision}`；商家 | 201，新 Run，mode=REFRESH_MARKETING；原运行须 SUCCEEDED |
| POST `/runs/{id}/refresh-source` | `{expectedRevision}`；可编辑者 | 200，Run；重新读取业务来源，清除事实确认，使旧素材与审核失效 |

营销前缀 `/api/v1/merchant/marketing`：

| 方法与路径 | 请求/权限 | 成功响应 |
| --- | --- | --- |
| POST `/assets` | multipart file、kind=PRODUCT_IMAGE；商家；幂等键 | 201，READY Asset；文件解码及重新编码在数据库事务外完成 |
| GET `/assets/{id}/content` | 同店商家 | 私有图片流，包含历史预览；不授予公开发布权 |
| GET `/releases/{id}/export` | channel、format=zip/txt；同店商家 | 对有效审核版本返回文件；输出前检查来源，禁止缓存 |
| POST `/campaigns/{id}/end` | `{expectedRevision}`；店主；幂等键 | 200，`{id,status:"ENDED",revision}` |
| GET `/campaigns/{id}/metrics` | from/to（ISO 时刻，最多31天）、timezone=Asia/Shanghai；店主 | 200，指标、口径与限制 |

文件上传重放摘要包含字节哈希及规范化元数据，不含随机 multipart boundary；同店相同文件可以复用存储对象，但各工作流引用与授权单独记录。来源文件新增 store 归属，不能只用 tenant 查询。HEAD/GET 文件请求只读，下载审计不要求客户端幂等键。

## 3. 创建与编辑输入

创建请求示例中的商品和 UUID 都是合成样例，不代表仓库中已存在的业务数据。

```json
{
  "templateKey": "PRODUCT_LAUNCH_V1",
  "templateVersion": 1,
  "draft": {
    "sourceText": "商家确认：这是一款乌龙茶，规格为100克。",
    "sourceFileIds": [],
    "product": {
      "name": "山间乌龙",
      "teaType": "乌龙茶",
      "skuName": "100克罐装",
      "netContentGrams": "100.00",
      "priceFen": 12800,
      "initialStock": 20,
      "originClaim": null,
      "flavorTags": [],
      "description": "日常饮茶的新选择。"
    },
    "knowledge": {
      "title": "山间乌龙产品说明",
      "content": "山间乌龙，乌龙茶，100克罐装。",
      "facts": {}
    },
    "imageAssetIds": [],
    "confirmedFactKeys": ["productName", "teaType", "netContentGrams", "priceFen"],
    "marketing": {
      "goal": "新品介绍",
      "tone": "温和、简洁",
      "channels": ["MINIPROGRAM", "WECHAT_MOMENTS", "SOCIAL_GENERIC"]
    }
  }
}
```

首个保存允许字段不完整；准备和提交分阶段验证必填项。无主图可以保存草稿或只发布商品，选中需要图片的渠道时必须提供 READY 图片。客户端的 confirmedFactKeys 是商家确认动作，服务端记录当前操作者和时间；不能提交 confirmedBy 等审计字段。

| 字段 | 约束 |
| --- | --- |
| sourceText / sourceFileIds | 原文最多 20000 字；最多 5 个当前门店文件，单文件最多 20 MB |
| product | name≤160，teaType≤40，skuName≤180，description≤2000，originClaim≤200；flavorTags 沿用现有格式 |
| netContentGrams | `0.01`～`100000.00`，最多两位小数 |
| priceFen / initialStock | 0～10000000 分；0～1000000 件；仅 NEW_PRODUCT 可编辑 |
| knowledge | title≤200，content≤20000；首版 CUSTOMER_PUBLIC，由服务端设定；facts 使用已支持的冲泡键和现有校验 |
| imageAssetIds | 最多 5 个 READY PRODUCT_IMAGE，同店；第一张为主图 |
| marketing | goal≤300，tone≤120，channels 为三个渠道的无重复子集，可为空 |

REFRESH_MARKETING 的 product/knowledge 由服务器读取为只读快照，客户端只编辑营销目标、语气、图片和渠道；尝试修改业务字段返回 `READ_ONLY_SOURCE`。更新商品事实应通过商品业务入口，然后建立/刷新营销修订。

Run 的 `validationIssues` 返回 `{field,code,message}`，给出阶段性缺失项；草稿可保存的缺失项不作为 400，但类型错误、过长和跨范围引用始终拒绝。

## 4. Run 返回模型

| 字段 | 内容 |
| --- | --- |
| id/templateKey/templateVersion/mode/parentRunId | 运行和固定模板信息 |
| status/phase/revision/draftRevision | 状态及并发版本 |
| createdBy/createdAt/updatedAt | 发起人显示信息和时间 |
| draft | 当前草稿，商家私有 |
| artifacts | productId、skuId、documentId、documentVersionId、campaignId、releaseId，可为空 |
| steps | id、key、generation、status、attempt、retryable、errorCode、startedAt、finishedAt |
| creatives | id、channel、version、state、generationMode、content、assetIds、sourceFingerprint、warnings |
| review | id、status、snapshotHash、expiresAt、selectionSummary；未提交时 null |
| result | 商品/知识结果、站内 SCHEDULED/LIVE/DISABLED、社媒 EXPORT_READY/OMITTED；未完成时 null |
| allowedActions | 当前用户可执行动作枚举，前端不能自行扩大 |
| validationIssues/warnings | 可处理提示；不返回 Key、系统提示词、原始供应商报文或存储路径 |

列表 RunSummary 只包含身份、状态、版本、概要和资源 ID；不返回完整原文、prompt 或图片二进制。运行当前状态不覆盖历史步骤记录，前端展示进度以服务端依赖图为准，不伪造百分比。

## 5. 渠道文案

`content` 必须符合 [merchant-marketing-copy.v1.json](schemas/merchant-marketing-copy.v1.json)。每次生成只请求一个渠道，服务端另外记录模型信息；模型不能自行声明审核通过或设置发布状态。

合法文案样例：

```json
{
  "schemaVersion": "merchant-marketing-copy.v1",
  "channel": "MINIPROGRAM",
  "title": "新茶上架，来店里尝尝",
  "subtitle": "给日常留一段喝茶的时间",
  "body": "本次上新{{productName}}，{{netContentGrams}}克装，售价¥{{priceYuan}}。查看茶品，慢慢挑选。",
  "sellingPoints": [
    {"text": "这次上新的是{{teaType}}", "factKeys": ["teaType"]}
  ],
  "hashtags": [],
  "cta": {"type": "VIEW_PRODUCT", "label": "查看茶品"},
  "missingFactKeys": []
}
```

Schema 长度指 Unicode 字符数；渲染时还要以字体实际尺寸校验。数字与事实约束、占位符存在性、重复 CTA 或语言语义不全部由 Schema 覆盖，必须执行技术设计的业务校验。模型未配置时 generationMode=TEMPLATE，人工编辑为 MANUAL。

Creative `state`：DRAFT 表示内容已保存，RENDERING 表示图片准备中，READY 表示内容及所需图片准备好，FAILED 表示渲染或校验失败，STALE 表示输入来源已变化。是否已批准由 review/release 决定；不得仅凭 READY 就公开。

## 6. 提交审核与店主决策

SubmitReview：选择当前运行的具体 creative IDs，站内推广和社媒都必须逐项选中。未选渠道不属于本次发布；选择空数组且 siteEnabled=false 可仅发布商品。

```json
{
  "expectedRevision": 12,
  "selectedCreativeIds": ["81000000-0000-0000-0000-000000000001"],
  "publication": {
    "siteEnabled": true,
    "slots": ["HOME_HERO", "HOME_NEW"],
    "startsAt": "2026-10-01T10:00:00+08:00",
    "endsAt": "2026-10-08T00:00:00+08:00",
    "priority": 50
  }
}
```

startsAt/endsAt 为示例排期。立即发布传 startsAt=null，由服务端提交时确定并写入审核快照；endsAt 必须晚于实际开始，最长建议 90 天。priority 0～100。siteEnabled=true 必须选中 MINIPROGRAM creative，并具有相应 slot 的图片；false 时 slots 为空、开始/结束为空，不生成 placement。一个渠道本次最多选一个版本。

提交将选择与排期写入不可变 review.snapshot，并递增 draftRevision，返回 WAITING_REVIEW。基础 draft 不额外混入审核字段。若 startsAt=null 被规范化为提交时刻，店主晚些批准时会立即开始展示，但不会回填历史曝光。排期在审核期间已全部过期则拒绝发布。

ReviewDecision：

```json
{
  "expectedRevision": 13,
  "reviewId": "82000000-0000-0000-0000-000000000001",
  "snapshotHash": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
  "decision": "APPROVE",
  "reason": ""
}
```

只有当前店主可执行。APPROVE 原子发布并返回 SUCCEEDED；REJECT 必须提供 1～500 字原因，保留素材，返回 WAITING_INPUT。审核过期、内容已改或商品资源版本变化都返回 409，不替换为“批准最新版本”。实际准备阶段使知识版本 READY；最终公开由本次审批决定。

`POST /runs/{id}/revisions` 仅从 SUCCEEDED 派生；返回 mode=REFRESH_MARKETING、parentRunId 和原商品/campaign 引用，当前最新事实和源版本重新读取。原记录不重开；已有未完成修订返回 409 `REVISION_ALREADY_OPEN`。

## 7. 顾客公开接口

| 方法与路径 | 参数 | 响应 |
| --- | --- | --- |
| GET `/api/v1/public/promotions` | storeId；可选 slot=HOME_HERO/HOME_NEW | `{asOf,storeId,items}`；主位最多1张，新品最多4张 |
| GET `/api/v1/public/promotions/{campaignId}` | storeId | 当前有效公开详情；售罄可返回 availability=SOLD_OUT、purchaseEnabled=false |
| GET `/api/v1/public/promotions/{campaignId}/releases/{releaseId}/assets/{assetId}` | storeId | 属于当前有效公开 release 的图片，否则 404 |
| POST `/api/v1/public/marketing/events` | 最多20个客户端事件 | `{accepted,duplicates,rejected,rejections}` |

列表元素包括 campaignId、releaseId、placementId、slot、title、subtitle、imageUrl、skuId、priceFen、availability、detailPath、displayToken。只有公开展示字段；detailPath 由服务端固定路由装配。列表隐藏无库存推广；已打开的当前有效详情可显示售罄。

详情另含 body、sellingPoints、storeName、endsAt、CTA及分享标题/图片；无效活动统一 404 `PROMOTION_NOT_AVAILABLE`。公共接口不得回传来源文档原文、内部审核、供应商结果和客户信息。

displayToken 是服务端签名的短期投放上下文，建议有效 10 分钟。事件示例：

```json
{
  "events": [
    {
      "eventId": "83000000-0000-0000-0000-000000000001",
      "sessionId": "83000000-0000-0000-0000-000000000002",
      "type": "CLICK",
      "displayToken": "opaque-server-signed-token"
    }
  ]
}
```

仅接收 IMPRESSION/CLICK；时间以服务端 receivedAt 为准。签名解析获得范围和素材，不让客户端任选活动归属。过期/无效签名的单个事件计入 rejected，不中断用户购买；整个包格式无效返回 400。客户端暂存失败事件时保留 eventId，重试超过签名有效期就丢弃，不阻塞页面。

公开资产需要当前 release 存在有效站内 placement；在其任一有效站内展示期间可提供关联公开图片，售罄不影响旧详情必要图片读取，但商品撤回/内容失效/门店停用/排期结束时拒绝。没有站内 placement 的社媒-only release 不提供公开图片地址。

## 8. 顾客触点与已有业务扩展

POST `/api/v1/marketing/touches`：认证顾客，带 Idempotency-Key，请求 `{displayToken,action}`，action 为 VIEW_PRODUCT/BOOK_TASTING；返回 201 `{id,expiresAt,skuId}`。服务端将当前用户和门店绑定到触点，不接收 customerId。touch 命令复用幂等存储策略，但不赋予顾客商家权限。

GET 公开详情可提供新 displayToken，顾客从社媒链接直接进入仍可建立合法触点；来源若不是经过已实现的渠道签名验证，统一记为 DIRECT_PROMOTION，不能仅凭 query 的 channel 字段声称来自朋友圈。

现有接口新增可选参数，不带参数的旧客户端行为保持不变：

- POST `/api/v1/orders/quote` 增加 `marketingTouchId`，校验同用户、同店、触点未过期且订单含对应 SKU，冻结到 quote。
- POST `/api/v1/orders` 请求仍用 quoteId；服务端从 quote 写入 ORDER conversion，同一订单唯一。
- POST `/api/v1/bookings` 增加 `marketingTouchId`，校验预约场景、范围和有效期；请求幂等摘要包含该字段；同事务写 BOOKING conversion。

订单和预约本身失败时不写 conversion。活动在触点创建后结束，不自动删除已建立的合法归因；24小时有效期及业务可购买/可预约条件仍适用。触点无效返回 `INVALID_MARKETING_TOUCH`，客户端显式移除触点后可正常重试业务；不能把统计错误伪装成支付成功。

营销指标响应应有 `metricVersion="launch-marketing-v1"`、window、asOf、values 和 limitations。values 至少区分 impressionPv、clickPv、sessionCount、createdOrders、verifiedPaidOrders、grossRevenueFen、completedRefundFen、createdBookings、checkedInBookings。点击率为 clicks/impressions，仅在分母>0时返回数值；其他情况下为 null。金额与支付状态来自业务表，排除 DEMO 收款。

## 9. 错误码与客户端处理

| HTTP / code | 原因 | 客户端处理 |
| --- | --- | --- |
| 400 VALIDATION_ERROR / MALFORMED_REQUEST | 格式、未知字段、参数范围错误 | 标出字段，不自动重试 |
| 400 READ_ONLY_SOURCE | 修订模式修改只读商品字段 | 跳转商品业务入口处理 |
| 400 INVALID_MARKETING_TOUCH | 无效、过期或不匹配触点 | 移除归因并允许重新发起正常业务 |
| 401 UNAUTHENTICATED | 登录失效 | 清会话、取消轮询、重新登录 |
| 403 MERCHANT_PERMISSION_REQUIRED / OWNER_PERMISSION_REQUIRED | 角色不足 | 刷新身份和允许操作 |
| 404 WORKFLOW_NOT_FOUND / ASSET_NOT_FOUND | 不存在或跨范围 | 显示不可访问，不泄露所属门店 |
| 404 PROMOTION_NOT_AVAILABLE | 推广失效 | 返回门店商品或默认首页 |
| 409 IDEMPOTENCY_CONFLICT | 同键不同请求 | 保留输入，正确生成新的操作键 |
| 409 REVISION_CONFLICT / RESOURCE_CHANGED | 并发修改或业务来源变化 | GET 最新内容，人工核对后重新操作 |
| 409 INVALID_WORKFLOW_STATE / STEP_NOT_RETRYABLE | 当前状态不允许 | 刷新状态和 allowedActions |
| 409 REVIEW_EXPIRED / REVIEW_INVALIDATED | 旧审核不可确认 | 重新生成审核快照 |
| 409 ASSET_STALE / CHANNEL_NOT_READY | 素材来源变化或未准备好 | 重新生成、补全或取消选择该渠道 |
| 409 REVISION_ALREADY_OPEN / WORKFLOW_MANAGED_RESOURCE | 已有修订或用了旧入口 | 打开正在进行的工作流 |
| 409 TRANSIENT_TRANSACTION_CONFLICT | 可重试数据库事务冲突 | 同键有限退避重试 |
| 413 FILE_TOO_LARGE / IMAGE_TOO_LARGE | 大小或解码像素超限 | 更换素材 |
| 422 COPY_POLICY_REJECTED / TEXT_OVERFLOW | 文案规则或模板空间不满足 | 编辑后重新预览 |
| 429 GENERATION_QUOTA_EXCEEDED | 门店或运行生成次数用尽 | 显示等待时间，保留人工编辑 |
| 503 WORKFLOW_DISABLED / MEDIA_RENDERER_UNAVAILABLE | 开关关闭或字体/存储不可用 | 显示明确状态，不能假报完成 |

`RELEASE_NOT_AVAILABLE` 表示导出版本已被替换或业务来源失效（404）；`DRAFTS_NOT_PREPARED` 表示尚未准备当前商品资料（409）；`GENERATION_LIMIT_REACHED` 表示该步骤的六个生成版本用尽（409）。事件接口另有单请求 128 KiB、每服务进程每来源地址每分钟 200 个请求的上限，返回 413/429。

模型超时、模型结构错误和 OCR 未配置通常记录为运行/步骤结果与 warnings，不把已成功保存的异步排队请求倒改为 HTTP 失败。无密钥降级为模板路径时明确 generationMode=TEMPLATE。

## 10. 兼容与联调顺序

先按契约实现后端和类型，再联调商家人工主流程；随后接入模板图片、模型生成、小程序公开接口和归因。新字段保持可选，旧商品/下单/预约响应不破坏；新增错误码只用于新增行为。

合同验证覆盖：Schema 合法性、合法/非法文案样例、请求版本冲突、重复命令、公开字段过滤、来源变化、租户/门店隔离、无模型路径。完整功能仍需真实数据库和原生页面联调；本文件不是接口实现的测试报告。
