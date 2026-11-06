# 参赛版 `/api/v1` 接口补充契约

除 `/public` 商品查询外，下述接口要求身份令牌或开发演示身份；顾客、商家、管理员权限由服务端判定。金额单位均为分，时间为 ISO 8601。商家数据按当前 `tenant_id` 与 `store_id` 隔离。

| 范围 | 方法与路径 | 核心字段/行为 |
|---|---|---|
| 顾客 | `GET/POST /me/addresses`、`DELETE /me/addresses/{id}` | 地址属当前商家下的顾客，订单保存快照 |
| 顾客 | `GET /me/cart`、`PUT/DELETE /me/cart/{sku}` | 数量 1–99；当前门店上架 SKU |
| 顾客 | `GET /me/favorites`、`PUT/DELETE /me/favorites/{product}`、`GET /me/browse-history`、`POST /me/browse-history/{product}` | 独立收藏/浏览记录，含商品类型、当前店可访问 SKU、价格和时间；`can_view=false` 时保留记录但不跳转 |
| 顾客 | `GET /me/membership`、`GET /me/points-ledger` | 可花积分、待补扣、成长总额 `growthFen`、模拟成长 `demoGrowthFen`、已核验消费成长 `verifiedGrowthFen`、中文等级、下一等级差额及签到状态；规则版本 `PAID_DEMO_GROWTH_V3` |
| 顾客 | `POST /me/points/check-in` | 按上海自然日每商家每顾客一次，奖励 5 分；重复返回同日结果，先抵待补扣 |
| 顾客 | `GET /me/coupons`、`GET /public/coupons?storeId=`、`POST /me/coupons/{campaignId}/claim` | 当前门店券；积分兑换原子扣分，重复返回已有券且不重复扣分；账户停用/待补扣/余额不足不可兑换 |
| 顾客 | `POST /orders/quote` | `items`、`addressId`、`couponId?`；按实时价格、折扣和满减券重算 |
| 顾客 | `POST /orders` | `Idempotency-Key`、`quoteId`、`paymentMode=DEMO`、`deliveryMode=EXPRESS`；预占库存、锁券 |
| 顾客 | `POST /orders/{id}/demo-payment` | `Idempotency-Key`、`outcome=SUCCESS/FAILED/CANCELLED`；服务端推进状态，重复同键回放 |
| 商家 | `POST /orders/{id}/ship` | `carrier`、`trackingNo`、演示 `events[]`；发货扣减库存，状态转 `SHIPPED` |
| 顾客 | `GET /orders/{id}/shipment`、`POST /orders/{id}/receive` | 查询物流、确认收货，茶品入柜；真实订单按核验净实付赠分与成长；DEMO 成长已于模拟支付成功时累计，收货不重复累计、不赠消费积分 |
| 顾客 | `POST /orders/{id}/review-draft`、`POST/GET /orders/{id}/review` | `feeling` 生成标源草稿；顾客编辑后发布，限本人已收货订单 |
| 顾客/商家 | `POST /orders/{id}/refunds`、`POST /orders/{id}/return-received`、原有 `/refunds/{id}` 处理接口 | 退货登记、是否回库、模拟退款与积分冲正 |
| 公开 | `GET /public/products`、`GET /public/discounts`、`GET /public/gift-recommendations` | 当前门店商品、折扣和固定礼盒；礼盒按预算与口味筛选，送礼对象影响排序 |
| 商家 | `POST/GET /merchant/coupons`、`POST/GET /merchant/discounts` | 商家配置券面额、门槛、积分成本及限时折扣 |
| 商家 | `GET /merchant/members`、`GET /merchant/contest-metrics` | 本商家会员、标明模拟口径的看板 |
| 顾客 | `POST /me/tea-recognition`、`GET /me/tea-recognition/demo` | JPG/PNG 最大 4MB；真实结果 `REAL_MODEL`，预置结果 `DEMO_PRESET` |
| 顾客 | `PATCH /me/profile`、`GET/POST /me/complaints` | 资料及投诉建议 |
| 顾客 | `POST /me/profile/avatar` | JSON `{imageBase64,mediaType}`；JPG/PNG 不超过 2MB，校验实际内容并缩放至最长边 512px，服务端持久化当前头像 |
| 公开 | `GET /public/avatars/{id}` | 随机资产 ID 读取标准 JPEG；响应 `nosniff`、ETag；替换后旧 ID 失效，不暴露 OpenID |
| 管理员 | `/admin/public-knowledge` 创建、修订、审核、发布、撤回 | 平台 PUBLIC 知识范围；商家无法修改 |
| 管理员 | `POST /admin/merchant-knowledge/{id}/withdraw` | 治理撤回商家已发布知识并记录审计 |
| 管理员 | `GET/PUT /admin/external-services`、`POST /admin/external-services/{key}/test` | TEXT_AI/VISION_AI/ASR 配置；凭据环境变量状态、无密钥连通性探测及审计 |
| 管理员 | `GET/PATCH /admin/complaints`、`GET /admin/contest-overview` | 投诉处理和演示数据汇总 |

折扣先于优惠券，最多一张满减券，默认免运费。报价、订单和退款保留原订单价格/优惠快照，订单行记录优惠券分摊额；客户端金额不被信任。真实模型、规则降级和预置演示分别标记。服务连通性探测只说明服务地址可达，不说明模型或凭据已验证。旧接口及历史订单的到店语义保持兼容。

会员成长按订单净额（分）累计：真实订单要求已核验、已履约；DEMO 订单有金额匹配的成功支付记录即计入，无需等待履约，不发放消费积分。V34 迁移补计历史成功模拟订单，扣除成功退款，不改变积分钱包及债务。失败、取消、未支付不累计；重复支付请求、收货不重复累计，成功退款降低成长及等级。茶友从 0 元起，知茶客从 500 元起，雅集会员从 2000 元起。真实订单每净实付 1 元积 1 分，部分退款按累计净额重算，余额不足冲回时记录待补扣。签到与兑换不改变成长；有效已用券在全额退款后返还同一张券，不退兑换该券时消耗的积分。等级只是成长标识，不承诺尚未实现的权益；模拟成长不代表真实消费。

微信登录仅交换身份，昵称用微信 `nickname` 输入确认，头像用 `chooseAvatar` 或拍照/相册选择后上传。资料接口不接受临时文件路径或任意外部头像链接；仅改昵称时保留当前头像。收藏和最近浏览各自有独立页面，不嵌在个人资料内。

AI 的检索结果是候选资料，只有最终答案实际引用且仍有效的来源才进入结果 `evidence`。功能问题使用服务端维护的平台能力说明，不附加茶品冲泡文档；茶知识问题通过 `search_knowledge` 取得当前已发布资料。

`POST /transcriptions` 支持 Qwen `qwen3-asr-*` 模型：后端将 MP3/WAV/M4A/AAC 音频编码成 `input_audio`，调用兼容服务 `/chat/completions`；响应保留 `source=REAL_MODEL`、`requiresUserConfirmation=true`。其他兼容 ASR 模型继续走 `/audio/transcriptions`。客户端不会取得模型密钥。

同一接口新增 `Content-Type: application/json` 音频传输，供不支持二进制 multipart 的云调用链路使用。请求为 `{audioBase64, mediaType, filename?, language?}`，Base64 不含 data URI 前缀；mediaType 支持 `audio/mpeg|mp3|wav|x-wav|mp4|aac`。解码后不超过 3 MB，先检查身份，再解码和调用后端供应商；无效编码返回 `400 INVALID_AUDIO_ENCODING`，不支持的类型返回 `415 UNSUPPORTED_AUDIO_TYPE`，超限返回 `413 AUDIO_TOO_LARGE`。原 multipart 请求继续保留。此轮只增加后端传输契约，前端录音、校对和发送流程由前端任务联调。

管家请求的 `pageContext.page` 接受三端架构中全部顾客小程序页面的短名称或 `pages/<name>/index`，不接受商家、管理员页面或任意 URL。购物车、地址及资料操作仍须确认卡批准。
# 微信登录就绪检查（2026-10-02）

`GET /api/v1/public/auth-capabilities` 无需登录，返回 `wechatConfigured`、`flow=WX_LOGIN_CODE_EXCHANGE` 和 `reason=READY|WECHAT_NOT_CONFIGURED`。该标志仅检查部署配置是否齐备，不代替真实微信服务验证，不返回凭据、OpenID 或 session_key。

现有 `POST /api/v1/auth/wechat` 请求保持 `{code, storeId?}`；只接受 `wx.login` 返回的短期 code，OpenID 由后端 `jscode2session` 取得。新用户建独立账号，同一微信身份复用用户，响应返回现有业务 Bearer 会话。缺少 AppSecret/默认门店为 `503 WECHAT_NOT_CONFIGURED`，无效 code 为 `401 WECHAT_CODE_INVALID`，配置错误为 `503 WECHAT_CONFIGURATION_INVALID`，微信繁忙为 `503 WECHAT_PROVIDER_BUSY`，连接故障为 `502 WECHAT_PROVIDER_UNAVAILABLE`。不将上游带密钥 URL 的异常传给客户端。

小程序前端正由另一任务修改，本轮没有改前端配置或登录界面。现有 `app.login()` 已使用此接口；正式登录需在后端设置正确 AppSecret，关闭顾客开发身份并使用响应会话。配置缺失时不能把开发演示身份当作微信登录成功。
