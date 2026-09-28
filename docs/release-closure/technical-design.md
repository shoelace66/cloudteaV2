# 上线测试前收口：技术设计

版本：RC-DESIGN-1.0；日期：2026-09-28；状态：待实施。

关联：[范围与工作包](README.md) · [接口增量草案](../../contracts/release-closure.md) · [验收计划](acceptance-plan.md)。

本文中的新增类、表、字段、接口和开关均为设计目标，尚未创建。现有代码事实与拟议行为分开描述。编号 C01–C10 对应收口工作包。

## 1. 架构与共用约束（C01）

继续采用 Java 21 / Spring Boot、PostgreSQL、Vue 商家/管理端和原生小程序。固定领域工作流保留各自状态，不把支付、顾客 Agent 和商家上新强行塞进同一状态机。

建议新增或抽取的服务职责：

| 服务 | 职责 |
| --- | --- |
| WechatIdentityService / CustomerScopeService | 平台身份绑定、门店解析、顾客会话切换 |
| OrderCommandService / InventoryService | 报价、建单、取消、履约；库存预占、消耗、释放、调整 |
| PaymentApplicationService / RefundApplicationService | 微信交易意图、查询/回调归一化、退款状态 |
| PointsService / ReturnReceiptService | 赠分与退款冲正、退货收货和独立回库 |
| NotificationConsentService / NotificationDeliveryService | 逐次授权机会、模板、排队、投递、未知结果 |
| CatalogMediaService | 审核后的商品图片版本与公开读取 |
| KnowledgeIndexService / KnowledgeIndexWorker | 发布后增量索引、重建、撤回失效 |
| CustomerDataService | 个人数据导出、账号关闭、隐私任务 |

Controller 负责身份、DTO 与 HTTP 映射；业务服务做事务和状态转换；Gateway 只承担外部协议。不允许 Gateway 自行改订单/积分，也不让模型直接执行数据库写操作。

### 1.1 身份与权限

tenant/store/customer 从有效服务端会话取得；公开门店请求由服务器根据 AppID 所绑定的租户解析。客户端传 storeId 只表达选择，不授予其他租户或商家权限。外部回调使用独立验签身份，不借用顾客 token。

OWNER：审核发布、退款审批、盘点确认、配置。STAFF：商品资料、收货/履约、退货收货、人工回复。CUSTOMER：本人交易与个人信息。ADMIN：平台初始化、状态和审计，不继承经营权限。退款审批权限较旧代码收紧，需要同步 UI 与回归。

商品/知识是租户资源；库存/推广/预约/工单是门店资源；会员积分按租户；AI 私有记忆按 tenant/store/customer。通知列表必须加 store_id 范围，会员存在不能替代本门店服务关系。数据导出不得导出别的顾客信息或内部模型轨迹。

### 1.2 幂等、版本和锁

- 新增会产生业务效果的命令要求 Idempotency-Key；摘要覆盖规范化 DTO、操作类型、资源 ID，作用域包含 tenant/store/actor。相同键不同请求返回 409。
- 命令重放先检查已提交响应，再检查 expectedRevision；失败事务不保存成功响应。已有不可逆业务效果通过业务唯一键兜底，不能仅靠请求键。
- 敏感会话令牌不进入通用明文幂等响应表或日志；会话切换丢响应按第 2 节恢复。
- 业务事务内，按订单 → 退款/退货 → 按 SKU 排序的库存 → 会员账户的固定顺序加锁；命令锁在业务锁之前。批量库存按 SKU 排序，不跨门店提交。
- 写库存、金额、积分时检查实际更新行数和不变量。每次余额变化必须同事务新增台账；旧取消/过期/履约路径一并补齐。
- Worker 的输入指纹、scope、lease、fence 在提交时复查；外部请求、文件渲染、Embedding 和通知发送均在业务事务外执行。

认证层补 AuthenticatedSessionContext，携带 sessionId、clientType、appId、scopeVersion，作为现有 ActorPrincipal 的配套上下文。旧 API 的用户/角色判断继续复用 ActorPrincipal；需要与切店/注销串行的写命令使用会话上下文加锁复查，不能只相信请求入口早先解析出的 actor。

### 1.3 外部结果不确定

请求超时可能发生在供应方已成功之后。交易通过稳定 out_trade_no/out_refund_no 查询确认；通知在没有供应方幂等保证时标 UNKNOWN，不自动再次发送。进程重启只恢复持久任务，不凭内存状态判断是否已付款或已发送。

## 2. 微信身份、门店与落地（C02、C03）

### 2.1 身份映射与迁移

增加 wechat_identity：id、user_id、app_id、open_id、union_id(nullable)、status、created_at，唯一键 (app_id,open_id)。增加 wechat_app_binding：app_id、tenant_id、default_store_id、status；本轮同一 AppID 只绑定一个租户。

现有 platform_user.wechat_openid 可能是 AppID:openid。迁移仅拆分经过已知 AppID 核对的值；演示别名/不明格式留在异常清单，不伪造微信身份。保留旧列过渡读取，真实支付/消息统一读取独立 open_id，不能向微信发送带 AppID 前缀的字符串。未经验证不通过 union_id 自动合并账户。

jscode2session 在事务外执行；成功后短事务按唯一键创建/读取用户并签发会话，覆盖同时首次登录的冲突。返回 tenantId、storeId、scopeVersion、expiresAt。微信 code 和 session_key 不记录到日志，session_key 不返回前端。

### 2.2 门店选择与切换

未登录可查看本 AppID 租户的有效门店；登录可传经过服务端校验的 storeId。缺省使用应用默认门店。门店无效时明确提示重选，不悄悄把扫码订单转到另一个门店。

切店使用当前有效 MINIPROGRAM 会话：验证目标属于同租户且 ACTIVE，签发新 token，在同一事务撤销旧 token，返回新 scopeVersion。不得切换 ADMIN 或商家 Web 会话。顾客选择门店不新增 staff_membership。

客户端先冻结下单/确认操作；切换完成后统一清空商品报价、未提交动作、营销触点、AI 会话显示和旧请求 epoch。服务端取消旧会话范围的活跃 Agent 与待确认动作，保留历史已提交订单。所有业务写事务在执行时重检 session 有效性，并与切店锁串行化：切店前已提交的操作保留，切店后不能用旧 token 新增操作。

若切店已经提交但响应丢失，旧 token 会失效。客户端保留目标门店并提示重新微信登录，以该门店恢复；不重复付款/提交原动作，也不将旧身份请求移植到新门店。切店接口因此不承诺使用已撤销令牌重放凭据响应。

分享进入其他门店时先只读展示，再由用户确认切店后购买/预约；同租户限制仍成立。匿名分享落地不能携带私人 conversationId、touchId、token。

### 2.3 场景码和旧分享兼容

保留现有 /public/scenes/{code}，增加经权限校验的创建/停用及微信码生成任务。opaque code 绑定 tenant/store/目标类型/目标 ID/有效期/可选 channelId，不直接把用户身份或原始业务 JSON 放进 scene。

补 pages/share/index 作为旧分享卡兼容页，并增加统一 pages/entry/index 处理扫码 scene：解析 → 检查店铺与公开目标 → 导向商品/品鉴/推广。无效、撤回、过期、跨租户目标显示可返回门店的状态页。所有新页注册 app.json 并挂载现有 customer-agent。

新生成分享卡仅保存允许的结构化目标，不能接受任意 content 后直接公开。存量卡读取时重新执行字段白名单、公开状态与所属门店校验；无法确定的旧卡返回 410。对已有任意 JSON 的卡，不直接套新页面暴露内容。

## 3. 商品媒体与维护（C03、C06）

新增租户级 catalog_asset 和 product_media_version；图片列表、封面、内容哈希与审核人组成不可变版本，product 指向 active_media_version_id。素材存储复用 AssetStorage 抽象，命名空间与原始资料、营销渲染资产隔离。

现有工作流 imageAssetIds 是店内私有来源图，不能通过普通商品接口直接公开。店主审核时显式把选定的规范化商品图提升为租户商品资产，保存来源映射和哈希；商品发布事务引用已完成文件，不在事务内解码/写盘。文件准备成功但事务失败时，通过无引用资产回收任务处理。

商品详情返回 productId、skuId、规格/价格/可售状态、描述、审核图 URL 和媒体版本；保持既有字段兼容。展示纯文本说明，不新增任意 HTML 富文本。列表、详情、上新预览使用同一审核主图来源；营销海报仍是独立衍生资产。

公开图逐次校验商品 PUBLISHED、租户/门店 ACTIVE、该门店确有商品关系（库存记录可为零）、资产属于当前媒体版本。零库存允许看详情，禁止购买；草稿/旧私有来源不公开。首版继续 no-store，下载到客户端的图片无法追溯收回。

价格/商品信息变化递增相应 revision，已有工作流审核和 release 按现有来源指纹规则失效。修改图片同样进入审核，不能在已审核快照下原地替换文件。

库存页提供带原因的任意数量调整、批量调整及盘点差异预览。盘点需冻结读取版本，确认时发现库存变化则重新核对，不能覆盖最新预占。商品批次保持现有元数据能力，本轮不承诺批次库存分摊、成本核算或先进先出。

## 4. 微信支付、退款与履约（C04）

### 4.1 Gateway 与本地状态

新增真实 WechatPaymentGateway 实现，保留 Disabled 实现，使用条件配置保证只有一个实现注入。优先使用官方协议/SDK，锁定依赖版本并补签名/响应协议测试。扩展网关能力：createPrepay、queryOrder、closeOrder、createRefund、queryRefund、verifyPaymentNotification、verifyRefundNotification、downloadBill。使用类型化结果与明确的 UNKNOWN/可重试错误。

新增 payment_intent 保存 provider、appid、mchid、out_trade_no、预支付标识、request_hash、amount_fen、currency、状态、版本及查询计划；新增 payment_attempt 保存每次请求、供应方请求号、耗时和安全错误码。不能把 prepay_id 当作已完成交易号。

保留 customer_order.payment_status 原有聚合状态；未知网络结果记在 payment_intent，不把网络失败写成 CLOSED。订单、退款、履约分别维护状态，退款金额按成功台账聚合，避免部分退款被误当全额退款。

| 情况 | 本地处理 |
| --- | --- |
| 下单请求已发出、结果未知 | intent=UNKNOWN；使用原 out_trade_no 查询或按协议重取预支付，不新建第二笔业务订单 |
| 前端支付完成/取消 | 只触发服务端同步，前端回调不直接改 PAID |
| 验签后的 SUCCESS / 主动查单已支付 | 校验主体、金额、币种、订单号，锁订单后只记一次成功支付与业务事件 |
| 用户取消或本地付款期结束 | 请求关单流程；确认供应方已关闭/确未创建且不存在在途创建请求后再释放库存 |
| 未知/在途关单 | 禁止履约，保持待核实；不能仅因本地计时结束释放预占 |
| 本地已关闭却收到有效支付成功 | 记录异常待处理，禁止忽略或自动发货；查单确认后按受控退款或重新预占处理 |
| 退款已受理 | PROCESSING；仅经供应方成功通知/查询后记 SUCCEEDED |

现有微信订单不在 OrderExpiryWorker 的本地过期释放范围，下一轮必须增加查询/关单 Worker，保留这个区别。

### 4.2 请求、回调与记账

同一订单只允许一个有效支付意图。支付金额来自冻结报价，不接收前端付款金额。预支付请求前短事务检查订单、范围、库存预占、支付模式与超时；写入意图后释放事务再调用微信；回填时验证版本。

回调在解析业务前按供应方协议验签/解密，验证 appid、mchid、currency、trade_state 及订单关联；按 (provider,mchid,event_id) 去重，同时按 (provider,mchid,transaction_id) 防止同一成功交易重复入账。相同 event_id 不同 payload hash 进入异常审计，不能简单返回“重复成功”。

先可靠保存已验证回调 inbox，再由业务事务处理；数据库写失败返回失败应答让供应方重试。重复有效事件可返回成功。验签失败不进入业务状态机。原始回调如需留存应受控加密、限制期限，普通日志仅存摘要和关联 ID。

支付成功、payment_record、ORDER_PAID、通知 outbox 同事务；下游通过业务唯一键消费。履约只允许实际已付且无在途退款的订单；每行库存扣减、reservation 消耗、茶柜记录、积分与 ORDER_FULFILLED 同事务，全部行数与唯一键检查。

退款审批限 OWNER；STAFF 可登记服务问题和退货收货。在线退款沿用稳定 out_refund_no，增加单笔查询与退款回调。/refunds/{id}/complete 仅保留给外部人工收银，不允许将 WECHAT 人工标为成功。退款失败/异常要明确展示并允许查状态或按规范重新处理，不能换退款号盲目重发。

### 4.3 取消/付款并发和对账

创建预支付、取消、履约按同一订单锁串行，取消进入 closeRequested 后拒绝新增预支付；已经在途的供应方请求需先完成查询确认。付款和关单竞态以验证后的供应方结果为准。

增加 payment_reconciliation_run/item：按商户/账单日检查订单、成功收款、退款和账单一致性。金额不符、漏单、重复单、退款结果不符进入异常列表，禁止自动用账单覆盖原始记录；店主可发起同步查询，平台管理员只审计不越权操作商家资金。查询与账单下载在事务外执行。

系统对账任务可处理已配置商户的完整账单；商家 API 必须按当前授权门店过滤行项目与汇总。同商户号覆盖多门店不代表单店店主可以读取其他门店的交易。

### 4.4 微信履约同步

新增 WechatFulfillmentGateway 与 durable delivery 状态，业务履约提交后产生同步事件。按门店到店自提/服务实际类型使用微信要求的订单履约能力，不编造物流单号。同步失败保留本地实际交付记录，进入补发/人工核对队列，不能重复扣库存。

是否适用、支持的履约类型以及账号能力应作为支付真实验收项核对。交易类小程序的支付接入还涉及对应的订单发货管理要求，详见[微信支付官方开发指引](https://pay.wechatpay.cn/doc/v3/merchant/4012791911)。本节不承诺已开通任何平台权限。

## 5. 售后、库存与积分（C06）

退款代表资金，退货收货代表实物，两者不能相互代替。新增 return_receipt/return_item：关联已履约订单行、收货数量、质量处置、经办人、确认人、版本。未履约取消/全额退款释放仍有效的预占；已履约仅退款不自动增加库存；经确认可再售退货才增加 on_hand，并产生唯一 RETURN_RECEIVED 台账。

累计退货数量不得超过订单行实际履约数量。退货确认采用 request key + return_item 唯一业务键；重复点击/换请求键也不重复入库。已完全退回的订单行对应茶柜来源标记 RETURNED，保留历史冲泡记录，不继续作为顾客当前拥有商品参与推荐；部分退货按未消费可对应数量调整，已消费数据交人工核对。

积分仍是租户级。新增 points_order_projection，保存该订单已赠积分、累计成功退款、已冲正积分与退款前余额基线；points_ledger 补 order_id/refund_id/idempotency 关联。余额是台账投影，不允许后台直接改余额。

本轮沿用非 DEMO 已履约订单按实付分值计算赠分：原可赠 P=floor(实付金额分/100)。累计成功退款 R 后，目标保留积分=floor(max(0,实付金额分-R)/100)。应冲正差额=已经净赠出的积分-目标保留积分；同一退款成功事件只处理一次，计算累计额防止多次部分退款舍入漂移。

例：支付 12800 分、已履约获 128 分；累计退 3300 分后保留 95 分，再退 9500 分后保留 0 分。退款在履约前成功时，不产生尚未获得积分的扣减；之后若允许剩余交易履约，按当时净成功收款赠分。

首版不开积分消费，仍需处理历史数据不足：若应扣超过余额，扣到零并记 points_adjustment_debt，后续赠分先抵减欠调整额；不能因积分异常阻断真实退款入账，也不能悄悄截断后丢失差额。兑换功能未来必须纳入这套规则再启用。

## 6. 服务订阅消息（C05）

真实发送 Gateway 与模板注册表分离。template_key 映射 appid/外部 template_id/字段规则/跳转页面/用途；服务端从真实业务事件组装字段，不接受顾客或店员提交任意营销 payload。

补 WechatAccessTokenProvider，供消息、码生成和适用履约接口共用：按 AppID 缓存，使用供应方 expires_in 计算提前刷新时刻，合并并发刷新；密钥与 token 不落普通日志。只有明确的 token 失效拒绝才可刷新后有界重试一次；网络超时仍按发送结果未知处理，不能因换 token 直接再发通知。

小程序在预约确认、订单服务、工单等合适的用户操作后请求订阅；遵循用户主动触发与授权结果。[腾讯官方说明](https://cloud.tencent.com/document/product/1301/103770)

新增 notification_subscription_grant 记录一次授权结果：challenge_id、appid、tenant/store/customer、identity_id、template_id、result、状态、claimed_delivery_id、created_at。challenge 短期有效且一次使用，客户端重复回调不新增机会。客户端返回 ACCEPT 只是本地记录，实际是否可发送以微信响应为准；应用不得声称能独立证明微信侧授权。

同一通知按 (tenant,store,business_event,template_key,customer) 唯一。排队时锁授权机会并原子从 AVAILABLE → RESERVED 绑定 delivery，不能多个任务共享同一机会。拒绝/撤回后不再领取新的机会；发送前再检查已知的撤回与业务失效状态。

投递状态：PENDING → SENDING → SENT / RETRY_WAIT / UNKNOWN / FAILED / SKIPPED。领取采用 lease/fence；调用在事务外。确定未被供应方接受的临时错误才允许有上限的重试；明确拒绝记录结果并按错误码处理机会。已经发送但响应丢失或进程在发送中退出，标 UNKNOWN 并保留占用，不自动再次发送或返还机会。不得把“恰好一次本地记账”宣传为外部恰好一次送达。

STAFF/OWNER 只能看本店投递摘要，不能查询全租户顾客 openid。用户撤回已有会话/营销授权不自动取消必要业务数据，但会阻止新的可选触达。仅模板许可的服务场景可用；商品上新工作流不会直接触发服务消息群发。

## 7. 隐私交互与账号处理（C07）

新增小程序隐私说明/设置入口，按实际使用的微信接口接入隐私授权事件；拒绝时保留公开浏览和文字输入，录音等依赖能力显示明确替代操作。接口能否调用须与平台隐私指引声明一致。[腾讯官方适配说明](https://cloud.tencent.com/document/product/1301/97930)

用户界面分别提供退出登录、关闭长期记忆、删除指定会话/记忆、请求数据导出、申请账号关闭。普通退出不删除业务记录；关闭长期记忆继续遵守现有每条提取与确认规则，不能在首次弹窗中一揽子授权全部 AI 历史。

新增 customer_data_request：类型 EXPORT/CLOSE_ACCOUNT、范围、状态、结果引用、版本、失败码。导出只取本人允许访问的数据，文件通过认证下载、10 分钟有效，不提供包含 token 的公开链接；结果不得包含其他顾客、商家内部备注、模型系统提示或密钥。

账号关闭须二次明确确认。存在未完成支付/退款/预约，或账户持有店主/员工权限时，返回待处理事项并走相应处理，不能造成无人管理门店。确认关闭后撤销相关会话，取消 AI 任务和待确认动作、提升记忆版本、阻止新触达，删除私人记忆/可删除资料，并按表级保留清单去标识化保留必要业务台账。

保留清单必须给出数据类型、用途、期限、处理动作和负责人；保留期限由经营方确定并在真实测试前确认，本设计不臆定统一法定期限。技术上提供可重试、可审计的清理任务；不得级联删除财务订单。检测到跨 AppID/其他主体关联时转人工处理，不误停其他主体账户。

## 8. AI 与知识索引（C08）

### 8.1 查询与索引分开

知识发布短事务写 knowledge_index_job/outbox，唯一键 (document_version_id,chunk_id,content_hash,model,dimensions)。Worker 领取后在事务外调用 Embedding，回填前复核文档仍为当前公开版本、哈希一致、权限未撤回。

job 记录 PENDING/RUNNING/READY/FAILED/STALE、attempt、lease/fence、next_attempt_at、provider_request_id、usage、错误码。已撤回内容即使旧向量尚未物理删除，也必须在检索 SQL 中被排除。

查询分三步：短事务获取可用知识/记忆版本 → 事务外生成查询向量 → 短事务授权检索并复查版本。生成期间记忆/知识改变则重新取一次当前上下文或终止本次任务，不能继续返回过期证据。

改为数据库内先按授权条件限定词项/向量候选，再融合图谱结果；不先读取固定前 400 块当作全库。后台重建使用游标分页、进度与错误列表；覆盖目标至少为验收中的 80 SKU/5000 片段。若使用近似索引，必须验证过滤后召回与补检，不能因后置范围过滤得到空结果就认定无知识。

图谱投影更新采用变更版本与当前候选集合增量维护，查询只围绕当前顾客已授权节点做有界遍历；不得把扩大后的全库在每次请求中重新复制为顾客私有图谱。共享知识和私人关系仍分别检查来源权限，查询候选上限限制单次成本，不限制可被检索的全库覆盖。

现有 1024 维保持不变，模型与维度参与索引键；模型切换建立新索引代，达到覆盖后切换，旧索引不被当作新模型输出。模式如实区分 GRAPH_LEXICAL、GRAPH_HYBRID 和索引未完成；真实服务关闭时保留可解释降级。

### 8.2 事实、反馈与观测

现有选茶、顾客 Agent、上新工作流共同使用商品/库存/知识查询与业务命令；模型仅提出工具调用或草稿。金额来自报价，营销事实来自确认快照，引用来自当前授权证据。保留现有工具白名单、确认动作和人工接管。

统一调用记录字段：scope、scene、run/step、provider/model、prompt_version、knowledge_version、开始/结束、usage、provider_request_id、降级原因。供应方未返回 usage 时记未知，不填零冒充无成本；费用按带版本的价格表估算并标明估算口径。

增加 ai_feedback：关联回答/素材版本、反馈类型、用户明确选择的共享范围、处理状态。顾客私人对话仅在显式同意下共享给商家；商家修正生成知识候选，仍经知识审核发布，不直接改用户记忆或公开文案。

本轮不增加自主支付、自动退款、自动发帖工具。真实模型评测的样本、阈值和费用记录见[验收计划](acceptance-plan.md)。

## 9. 增长与运营（C09）

在现有 promotion/marketing_touch/conversion 上扩展 acquisition_link：随机 code、tenant/store/campaign/channel、目标和有效期。微信码/分享链接只携带 code；服务器解析归属，不能靠客户端任意 channelId 给其他门店记业绩。

记录可验证的落地访问、站内曝光、点击、关联订单/预约；未携带渠道码则标 DIRECT/UNKNOWN。购买触点仍使用当前 24 小时规则，切店/退出清空；不能把一次分享点击追踪为整个社交平台曝光。模型和报表不把归因成交描述为因果增量。

提供按渠道/活动的基础漏斗、租户内新客/复购概览。正式经营报表剔除 DEMO 和显式 is_test 数据。不同指标按事件时间、支付时间或订单创建批次统计时必须标明，避免当前付款状态变化与历史窗口混淆。积分、退款、销售金额取业务账本。

首测看板默认当前授权门店：新客为首次有效确认付款发生在窗口内的顾客；复购顾客为窗口内有付款且截至窗口结束在本店至少有两笔有效付款的顾客，两者可重叠。付款取确认时间而非建单时间，顾客按业务 customerId 去重；退款单独显示，不擦除曾经付款的事件。跨店租户汇总只给拥有对应全部门店权限的角色；历史数据覆盖不足要标明，不能补零当完整历史。

现有实验入口在未接入真实页面分流前保持“测试/未投放”或关闭，不宣称已有线上 A/B 效果。会员权益、优惠券、实验投放属于后续版本，不阻塞本轮首测，也不在页面暴露无效入口。

## 10. 迁移与兼容顺序

V1–V18 原地不修改；下表是迁移内容分组，编号仅拟定，合入前重新检查最大版本，不能为文档预先建立空迁移。

| 拟定版本 | 内容 | 兼容重点 |
| --- | --- | --- |
| V19 | wechat_app_binding、wechat_identity、会话 scope/client-purpose、business_command | 旧身份映射校验；保留旧列过渡；不让顾客切店新增角色 |
| V20 | catalog_asset、product_media_version、product.active_media_version_id | 旧商品无图可读，新增审核主图后切换 |
| V21 | payment_intent/attempt、回调 inbox 扩展、退款/对账/履约同步状态 | 旧收银记录保留；新唯一键先审计历史重复 |
| V22 | notification_subscription_grant、模板注册、delivery scope/状态/租约 | 旧 consent 次数不自动当作可验证新授权；旧无 store 记录隔离处理 |
| V23 | 库存调整/盘点单、退货收货、积分订单投影/欠调整、台账业务唯一键 | 不凭空重算历史赠分；校验后回填，异常进入清单 |
| V24 | knowledge_index_job、索引代/进度、ai_feedback/调用观测 | 旧向量保留；按模型与哈希建立新索引 |
| V25 | customer_data_request、privacy_policy_ack、渠道 link/event | 不把营销授权当隐私授权；保留明确范围 |

先增加表/可空字段并双读兼容，再完成有审计的回填，最后启用新代码路径和必要约束。历史会话没有 AppID 时只对可确定映射回填，不能猜测；不能确认的要求重新登录。旧版顾客客户端可继续外部收银/浏览，使用新能力须通过 runtime 能力字段判定。

不能通过关开关终止已支付订单的回调、查单或已受理退款。回退只停止新业务入口，保留结算恢复 Worker 至在途交易清零；数据扩展保留，不执行破坏性 down migration。

## 11. 配置与能力发现

下列新开关为拟议名称，当前尚未读取，实施时同步 application.yml、配置示例与契约：

| 开关 | 默认 | 作用 |
| --- | --- | --- |
| CLOUDTEA_WECHAT_PAY_ENABLED | false | 接受新的微信支付意图 |
| CLOUDTEA_WECHAT_REFUND_ENABLED | false | 接受新的自动退款命令 |
| CLOUDTEA_WECHAT_NOTIFICATION_ENABLED | false | 领取新的服务消息投递 |
| CLOUDTEA_WECHAT_FULFILLMENT_ENABLED | false | 同步适用的微信履约记录 |
| CLOUDTEA_KNOWLEDGE_INDEX_WORKER_ENABLED | false | 后台索引任务 |
| CLOUDTEA_CUSTOMER_DATA_REQUEST_ENABLED | false | 个人数据请求入口 |

已存在的 AI、Embedding、商家 workflow 和 marketing 开关继续复用，不另造同义配置。Key/证书私钥、商户号、AppID、模板映射和模型 ID 按实际账号核对；不写入 Markdown、前端 bundle 或样例凭据。

真实微信配置的拟议映射如下。仅定义变量用途，不提供真实值；IMPLEMENTED 状态须由配置绑定测试证明。

| 变量/配置 | 用途与预检 |
| --- | --- |
| WECHAT_APP_ID / WECHAT_APP_SECRET（已有） | 登录和应用级接口；绑定经营租户；后台校验 AppID 与商户关联 |
| WECHAT_PAY_MCH_ID | 本租户普通商户号；前端不能覆盖 |
| WECHAT_PAY_MERCHANT_SERIAL_NO / WECHAT_PAY_PRIVATE_KEY_PATH | 请求签名的商户证书序列号与私钥文件；启动验证可读取与格式 |
| WECHAT_PAY_API_V3_KEY | 受控读取的回调解密 Key；禁止进入公开 runtime |
| WECHAT_PAY_VERIFY_MODE | PUBLIC_KEY 或 PLATFORM_CERT；按账号实际验签模式实现与测试 |
| WECHAT_PAY_PLATFORM_PUBLIC_KEY_ID / WECHAT_PAY_PLATFORM_PUBLIC_KEY_PATH | 公钥模式对应材料；核对 key ID，支持受控轮换 |
| WECHAT_PAY_PLATFORM_CERT_DIRECTORY | 证书模式信任材料；使用 SDK 校验与更新机制，不接受任意回调携带的证书 |
| WECHAT_PAY_NOTIFY_URL / WECHAT_REFUND_NOTIFY_URL | 测试环境实际回调地址；不由顾客请求指定 |
| notification_template 映射 | appid + purpose + templateId + 字段白名单 + 固定页面；仅 OWNER/受控配置可改，保留版本 |

支付/退款的请求参数与通知解密使用不同材料，不能混用 AppSecret、APIv3 Key 和商户签名私钥。secret 缺失时保持能力不可用；证书/公钥轮换要覆盖新旧合法通知并有明确过渡期，禁止关闭验签来恢复服务。上述变量是本项目拟议命名，不是微信 SDK 自动识别的通用环境变量。

/public/runtime 增加 capabilities：每项返回 enabled/configured 和有限的 unavailableReason；不暴露密钥或内部地址。开关开着不等于账号已验收，验收状态写入交付清单。真实测试可按后端 allowlist 限定用户和门店，不以客户端参数作为放行依据。

## 12. 官方依据与本项目选择

核对日期：2026-09-28。外部页面随平台更新；下列是协议依据，本文的任务状态、配额、表结构和验收阈值属于本项目工程选择。

- 支付前端结果需由服务端确认，交易包含查单、关单、退款及对账：[微信支付开发指引](https://pay.wechatpay.cn/doc/v3/merchant/4012791911)。
- 退款受理与最终结果分开，以查询/通知确认：[微信退款指引](https://pay.wechatpay.cn/doc/v3/merchant/4013071031)。
- 订阅机会来自用户主动授权：[腾讯订阅消息说明](https://cloud.tencent.com/document/product/1301/103770)。
- 隐私接口需匹配声明与授权流程：[腾讯隐私适配说明](https://cloud.tencent.com/document/product/1301/97930)。
- 模型返回工具选择后由应用执行并反馈观察：[百炼 Function Calling](https://help.aliyun.com/zh/model-studio/qwen-function-calling)。

供应方 SDK 的具体版本、微信模板字段、履约类型、模型可用 ID 和实际限额在实施/真实账号验收时再次核对；不得从设计文档中的示例推断账号已获得权限。
