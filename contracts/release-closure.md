# 上线测试收口：接口增量草案

版本：RC-DESIGN-1.0；日期：2026-09-28；状态：待实现，不是当前可调用接口清单。

关联：[工作范围](../docs/release-closure/README.md) · [技术设计](../docs/release-closure/technical-design.md) · [验收](../docs/release-closure/acceptance-plan.md)。

除标注“改造现有”外，下列为新增 API 设计。前缀统一 /api/v1；实施时补入 OpenAPI 3.1、请求/响应 Schema 和契约测试，不能只创建路由摘要就算完成。

## 1. 公共约定

- JSON 使用 camelCase；UUID 字符串；金额为整数分并标 currency=CNY；时间为带时区 ISO 8601，服务端 UTC，业务报表显式 timezone=Asia/Shanghai。
- 新增列表使用 limit（1–100，默认 20）和 opaque cursor，返回 items/nextCursor；排序包含唯一 ID，禁止未限定数量导出全表。既有数组响应保留兼容与有界读取，不在旧路径静默改成分页对象；需要换包结构时使用明确的新版本。
- 所有资源查询先限制当前 tenant/store/customer。跨范围返回 404，已知资源角色不允许返回 403；公开链接过期/撤回可返回 410。
- 修改已有资源携带 expectedRevision；创建及副作用命令携带 Idempotency-Key（8–100 个 ASCII 字符）。相同键不同规范化 DTO 返回 IDEMPOTENCY_KEY_REUSED。
- 登录、切店等凭据签发另行处理，不把 accessToken 存入普通明文重放表。GET 查询不得顺带触发支付或退款；主动同步使用受限 POST。
- 建议增加 business_command，保存 tenant/store/actor/operation/resource/key/request_hash/response_status/response_body/created_at；唯一键覆盖全部作用域字段。只在业务事务成功时保存最终响应。凭据和私有导出文件内容不得放在 response_body。
- HTTP 202 表示本地受理并可查询，不表示微信已支付、退款已到账、消息已送达或索引已完成。
- 错误沿用 error.code/message/retryable 和 traceId；可以补 details.currentRevision/requiredActions，不返回 SQL、密钥或供应方原始私密响应。
- 对保存结果未知的普通命令，前端保留相同 key 和同一请求体重试；明确完成后的新操作换 key。切换身份时清空旧命令缓存。

## 2. 身份、能力与门店

| 方法与路径 | 输入/身份 | 输出与规则 |
| --- | --- | --- |
| POST /auth/wechat（改造现有） | code、可选 storeId；匿名 | accessToken、expiresAt、userId、tenantId、storeId、scopeVersion；AppID 来自服务端配置 |
| GET /public/runtime（扩展现有） | 当前应用 | version、demoMode、capabilities；不返回内部凭据 |
| GET /public/stores（收紧现有） | 当前应用 | 仅绑定租户的 ACTIVE 门店，不接受客户端切换 tenantId |
| POST /auth/store-switch | storeId、expectedScopeVersion；顾客小程序会话 | 新 token/门店/scopeVersion；原会话原子撤销 |
| GET /public/scenes/{code}（改造现有） | opaque code | store、targetType、targetId、canonicalPath、可选 channelCode；只返回公开目标 |
| POST /merchant/scene-links | targetType/targetId/channelId/expiresAt；OWNER | 201 code/path、码生成状态；目标必须属于当前范围 |
| POST /merchant/scene-links/{id}/disable | expectedRevision；OWNER | 200，立即使新的公开解析失效 |
| GET /merchant/scene-links/{id}/code-image | 商家认证 | 200 图片或 409 CODE_IMAGE_NOT_READY；码内容不含私人身份 |
| GET /public/share-cards/{id}（改造现有） | 匿名 | 有限结构化目标和公开信息；旧任意 JSON 不透传 |
| POST /share-cards（收紧现有） | cardType、targetId；当前顾客/商家；key | 201 cardId/兼容分享路径；仅本范围已公开商品或活动，不接受任意 content JSON |

store-switch 不允许 ADMIN、WEB 商家会话，不接受 userId/tenantId/roles。旧会话已撤销且响应未知时返回 401，客户端以原目标门店重新微信登录；不得以“重试切店”为由重放旧支付/操作卡。

capabilities 示例为目标响应结构，布尔值仅作示意：

```json
{
  "version": "rc-design-1",
  "demoMode": false,
  "capabilities": {
    "wechatPay": {"enabled": false, "configured": false, "unavailableReason": "NOT_CONFIGURED"},
    "serviceNotifications": {"enabled": false, "configured": false, "unavailableReason": "NOT_CONFIGURED"},
    "customerAgent": {"enabled": true, "configured": false, "unavailableReason": "MODEL_DISABLED"}
  }
}
```

界面只在实际可用时展示执行入口；外部验收状态单列在交付清单，不从 configured 推断成功。

## 3. 商品、图片和库存

| 方法与路径 | 输入/权限 | 结果 |
| --- | --- | --- |
| POST /merchant/catalog/assets | multipart file；商家；Idempotency-Key | 201 私有 assetId/sha256/尺寸；JPEG/PNG，10 MB/20 MP，去元数据 |
| GET /merchant/catalog/assets/{id}/content | 本租户商家 | 认证 Blob；no-store，不暴露存储路径 |
| POST /merchant/catalog/{productId}/media-versions | imageAssetIds（1–6）、coverAssetId、expectedRevision；商家 | 201 媒体草稿及版本，封面必须在列表内 |
| POST /merchant/catalog/{productId}/media-versions/{id}/approve | expectedRevision、snapshotHash；OWNER | 200 激活审核媒体版本，递增商品版本 |
| GET /public/products（扩展现有） | 当前应用门店 | 保留原字段，增加 productId、skuId、coverImageUrl、mediaVersionId |
| GET /public/products/{skuId}（新增） | 当前应用门店 | 规格、真实售价、可售状态、图片、说明；缺货可读 |
| GET /public/catalog/{productId}/media/{versionId}/{assetId} | 当前应用门店 | 仅当前公开审核图片，失效 404/410 |
| POST /merchant/inventory/adjustments | lines（1–100 个不同 SKU）、delta、reason、expectedRevision；商家 | 201 adjustmentId 和新余额；全部成功或全部回滚 |
| POST /merchant/inventory/stocktakes | 盘点范围；商家 | 201 盘点草稿及读取版本 |
| POST /merchant/inventory/stocktakes/{id}/confirm | counts、expectedRevision、逐 SKU 基准版本；OWNER | 200 差异入账；任一库存变化返回 409，不覆盖预占 |
| GET /merchant/inventory/ledger | skuId、from/to、cursor；本店商家 | 变动、引用业务、经办人、余额；from/to 最大 31 天 |

当前商品页通过 /public/products 列表查找 SKU，没有独立详情接口；本轮新增上述详情路由，商品页改用详情接口，避免因商品缺货从列表隐藏而无法查看。旧列表字段兼容映射到新 DTO；兼容的 tenantId 参数只能等于应用绑定租户，不能作为选择其他租户的依据。库存调整单 reason 为枚举 + 备注，输入数量设整数上限，拒绝重复 SKU 与零差额无效操作。

上新 workflow 提交审核快照增加 schemaVersion 和拟发布 catalogMediaVersionId/图片哈希。新增代码不能用旧审核快照隐式授权图片公开；未完成的旧审核要求重新提交，已完成运行保留历史。

## 4. 支付与退款

| 方法与路径 | 输入/权限 | 结果及幂等 |
| --- | --- | --- |
| POST /orders/quote（保留） | items、可选 marketingTouchId；顾客 | 服务端冻结报价，不接收客户端总价 |
| POST /orders（改造现有） | quoteId、paymentMode；顾客；key | 201 单次建单及预占，保留一 quote 一 order 约束 |
| POST /payments/wechat/prepay（改造现有） | orderId、expectedRevision；订单本人；key | 200 支付参数；结果不明则 202 intentId/status |
| GET /orders/{id}/payment | 订单本人/本店商家 | 本地可信状态、intent 状态、最近确认时间；不执行外部调用 |
| POST /orders/{id}/payment-sync | 订单本人/本店商家；key | 202 查询任务，同订单合并在途请求并限制频率 |
| POST /orders/{id}/cancel（改造现有） | expectedRevision；订单本人；key | 外部收银可直接关闭；微信返回 202 CLOSE_REQUESTED，确认后才释放预占 |
| POST /payments/wechat/notify（改造现有） | 微信签名头和原始 body | 独立验签、可靠 inbox 去重，不要求 Bearer |
| POST /orders/{id}/refunds（改造现有） | amountFen、reason、expectedRevision；订单本人；key | 201 refundId，金额不能超过尚可退款额 |
| POST /refunds/{id}/approve（改造现有） | expectedRevision；OWNER；key | 202 受理；不能把受理当成功 |
| POST /refunds/{id}/reject | expectedRevision、reason；OWNER；key | 200，保留退回原因与审计 |
| POST /refunds/{id}/sync | OWNER；key | 202 查询并核实供应方结果 |
| POST /payments/wechat/refund-notify | 微信签名头和原始 body | 最终状态与查询归一；重复不重复退款/冲正 |
| POST /refunds/{id}/complete（限制现有） | 外部收银退款、expectedRevision、凭据说明；OWNER；key | 200；WECHAT 返回 REFUND_PROVIDER_CONFIRMATION_REQUIRED |
| POST /merchant/payment-reconciliations | businessDate；OWNER；key | 202 对账任务；业务查询范围来自当前门店会话 |
| GET /merchant/payment-reconciliations/{id} | 本店 OWNER | 当前授权门店的总数、金额差异、异常项；不返回其他门店或完整顾客身份 |
| POST /orders/{id}/fulfill（改造现有） | expectedRevision；本店商家；key | 200 本地交付结果和 wechatFulfillmentSyncStatus |

预支付成功响应只返回客户端调用所需字段，如 timeStamp/nonceStr/package/signType/paySign；私钥、APIv3 Key 不下发。订单时间限制由服务器决定。仅请求重放不自动延长库存预占或支付期限。

供应方回调使用其规范的 HTTP 应答，不把普通业务 error JSON 当作必然可接受的回执；回调存储未提交时不能应答成功。严格核对交易主体、金额、币种、状态及事件/订单关系。缺少回调仍通过查询恢复，不能要求用户再次付款。

## 5. 退货与积分

| 方法与路径 | 输入/权限 | 结果 |
| --- | --- | --- |
| POST /merchant/returns | orderId、orderItemId/quantity 列表、reason；本店商家；key | 201 returnId 草稿，不直接入库 |
| POST /merchant/returns/{id}/receive | expectedRevision、逐行 receivedQuantity/disposition、备注；本店商家；key | 200 收货记录；可再售项入库，重复不增库存 |
| GET /me/membership（扩展现有） | 顾客 | level、pointsBalance、adjustmentDebt、规则版本 |
| GET /me/points-ledger | 顾客、cursor | 本人赠分、退款冲正、欠调整抵扣及业务引用 |

disposition 限 RESTOCKABLE / NOT_RESTOCKABLE；当前员工有收货权但无退款最终审批权。退货入库不代表款项已退。积分端本轮不提供消费/兑换接口。

退款冲正规则及 12800 分订单示例以技术设计第 5 节为准。积分台账需用稳定 refund_id 唯一约束，重复供应方事件不会再次扣分。正式积分不包含 DEMO/测试交易。

## 6. 服务订阅消息

| 方法与路径 | 输入/权限 | 结果 |
| --- | --- | --- |
| POST /me/notification-subscriptions/challenges | purpose、businessId；顾客 | challengeId、受限模板列表、5 分钟 expiresAt；不增加机会 |
| POST /me/notification-subscriptions/results | challengeId、各 templateId 的 accept/reject/ban 结果；顾客；key | 201 已记录结果；同一 challenge/template 只记一次 |
| GET /me/notification-consents（兼容现有） | 顾客 | 已知授权状态与本地机会摘要，注明以微信结果为准 |
| POST /me/notification-subscriptions/revoke | purpose；顾客；key | 200 停止应用内未来可选投递，不声称替用户修改微信设置 |
| GET /merchant/notifications（收紧现有） | 本店商家、status、cursor | 状态、业务引用、失败原因；不显示原始 openid |
| POST /merchant/notifications/{id}/retry | expectedRevision；OWNER；key | 仅明确可重试状态；UNKNOWN 返回 DELIVERY_RESULT_UNKNOWN |

新服务消息由订单/预约/退款/工单事件产生。旧 POST /merchant/notifications 的自由 payload 路径不再开放真实发送，迁移为模板和 businessId 校验；不能保留一个绕过服务事件与授权预留的旧入口。

客户端重复授权回调、服务端重复业务事件、Worker 多实例并发分别通过 challenge、business event、grant/delivery 约束去重。供应方超时不等于未发送。

## 7. 知识、反馈和个人数据

| 方法与路径 | 输入/权限 | 结果 |
| --- | --- | --- |
| GET /merchant/knowledge/index-status | scopeId/documentId；本租户商家 | 当前模型代、覆盖、待处理、失败和过期数量 |
| POST /merchant/knowledge/reindex | scopeId、可选 documentId；OWNER；key | 202 jobId；同代同内容合并任务，不能指定任意模型 URL |
| POST /me/ai-feedback | responseId 或 creativeId、类型、comment、shareWithMerchant；顾客；key | 201 feedbackId；资源先检查本人可见范围 |
| GET /merchant/ai-feedback | 本店商家、cursor | 仅显式共享的反馈及授权快照，不公开私人完整历史 |
| POST /merchant/ai-feedback/{id}/resolve | expectedRevision、resolution、可选 knowledgeDraftId；商家；key | 200，知识仍须另行审核发布 |
| POST /me/data-requests | type=EXPORT/CLOSE_ACCOUNT、confirmation、policyVersion；顾客；key | 202 requestId/status，或 409 待处理业务列表 |
| GET /me/data-requests/{id} | 请求本人 | 状态及有限结果；账号关闭后不依赖下载确认才能生效 |
| GET /me/data-requests/{id}/download | 请求本人认证、有效期内 | 私有下载，10 分钟过期；不把 token 放 query |
| POST /me/privacy-acknowledgements | policyVersion、purpose、decision；顾客；key | 201 审计记录；不代替微信侧授权，也不授予全部 AI 记忆权限 |

账号关闭提交后自动取消任务并撤销会话；前端收到 202 后清除本地私人状态。结果未知时不得重新提交无关操作。失败任务由受控后台处理，用户通过服务支持查询，不为已关闭账号留下长期访问令牌。

## 8. 运营与商家初始化

| 方法与路径 | 输入/权限 | 结果 |
| --- | --- | --- |
| GET /merchant/onboarding | OWNER | 门店信息、收款模式、商品/知识、服务规则、员工和能力配置完成度；不展示密钥 |
| POST /admin/tenant-onboarding | 平台 ADMIN；key | 幂等创建租户/首店/待认领邀请；不可在响应中给出长期默认密码 |
| POST /merchant/acquisition-links | campaignId/channel/target/expiry；OWNER；key | 201 可分享 code，绑定本店有效公开目标 |
| GET /public/acquisition-links/{code} | 匿名 | 经授权过滤的落地目标；点击不自动创建购买触点 |
| GET /merchant/marketing/overview | from/to、timezone、storeId；OWNER | 渠道漏斗、新客/复购、收款/退款；统计窗口不超过 31 天 |

租户/首店初始化也可由受控 CLI 实现，但必须走同一幂等服务并生成审计；不得让普通顾客调用管理初始化。商家完成检查提供跳转到既有设置/邀请/商品页面的入口，不复制第二套资料维护。

## 9. 错误码与恢复

| HTTP / code | 含义 | 客户端动作 |
| --- | --- | --- |
| 401 SESSION_EXPIRED / SESSION_SCOPE_CHANGED | 会话已过期或已切换 | 清旧状态；重新登录，不自动重复旧业务命令 |
| 404 STORE_NOT_AVAILABLE / RESOURCE_NOT_FOUND | 不可见或不存在 | 返回可选门店/列表，不展示其他范围信息 |
| 409 IDEMPOTENCY_KEY_REUSED | 同键不同请求 | 保留编辑，明确发起新操作后换 key |
| 409 REVISION_CONFLICT / STOCK_CONFLICT | 数据已变 | 展示最新版本并重新确认，不静默覆盖 |
| 409 PAYMENT_RESULT_UNKNOWN / PAYMENT_CLOSE_PENDING | 交易在核实中 | 展示等待，查询同一订单，不再次支付新订单 |
| 409 REFUND_PROVIDER_CONFIRMATION_REQUIRED | 在线退款需渠道确认 | 显示查询入口，禁止人工完成 |
| 409 DELIVERY_RESULT_UNKNOWN | 通知可能已发 | 禁止自动重发，展示待核对 |
| 409 ACCOUNT_HAS_OPEN_BUSINESS / ACCOUNT_HAS_MERCHANT_ROLE | 账号关闭存在待办 | 列出本人可见处理项，不删除账务 |
| 410 LINK_EXPIRED / EXPORT_EXPIRED | 链接或导出过期 | 返回门店或重新申请 |
| 422 COPY_POLICY_REJECTED / INVALID_SCOPE_INPUT | 业务校验不通过 | 显示具体字段，不调用真实供应方 |
| 429 RATE_LIMITED / AI_BUDGET_EXCEEDED | 调用上限 | 有界等待/人工回退，不无限重试 |
| 503 CAPABILITY_DISABLED / PROVIDER_NOT_CONFIGURED | 能力关闭或配置缺失 | 保留可用替代路径，不能显示模拟成功 |

供应方未知结果也可通过 202 任务状态返回；409 用于拒绝冲突的后续操作，不用 500 模糊表示已知状态。
