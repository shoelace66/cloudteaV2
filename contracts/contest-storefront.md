# 参赛版 `/api/v1` 接口补充契约

除 `/public` 商品查询外，下述接口要求身份令牌或开发演示身份；顾客、商家、管理员权限由服务端判定。金额单位均为分，时间为 ISO 8601。商家数据按当前 `tenant_id` 与 `store_id` 隔离。

| 范围 | 方法与路径 | 核心字段/行为 |
|---|---|---|
| 顾客 | `GET/POST /me/addresses`、`DELETE /me/addresses/{id}` | 地址属当前商家下的顾客，订单保存快照 |
| 顾客 | `GET /me/cart`、`PUT/DELETE /me/cart/{sku}` | 数量 1–99；当前门店上架 SKU |
| 顾客 | `GET /me/favorites`、`PUT/DELETE /me/favorites/{product}`、`GET /me/browse-history`、`POST /me/browse-history/{product}` | 收藏及浏览记录 |
| 顾客 | `GET /me/membership`、`GET /me/points-ledger` | 余额、等级、积分流水 |
| 顾客 | `GET /me/coupons`、`GET /public/coupons?storeId=`、`POST /me/coupons/{campaignId}/claim` | 当前门店券；积分兑换原子扣分，重复领取拒绝 |
| 顾客 | `POST /orders/quote` | `items`、`addressId`、`couponId?`；按实时价格、折扣和满减券重算 |
| 顾客 | `POST /orders` | `Idempotency-Key`、`quoteId`、`paymentMode=DEMO`、`deliveryMode=EXPRESS`；预占库存、锁券 |
| 顾客 | `POST /orders/{id}/demo-payment` | `Idempotency-Key`、`outcome=SUCCESS/FAILED/CANCELLED`；服务端推进状态，重复同键回放 |
| 商家 | `POST /orders/{id}/ship` | `carrier`、`trackingNo`、演示 `events[]`；发货扣减库存，状态转 `SHIPPED` |
| 顾客 | `GET /orders/{id}/shipment`、`POST /orders/{id}/receive` | 查询物流、确认收货，茶品入柜并按净实付赠分 |
| 顾客 | `POST /orders/{id}/review-draft`、`POST/GET /orders/{id}/review` | `feeling` 生成标源草稿；顾客编辑后发布，限本人已收货订单 |
| 顾客/商家 | `POST /orders/{id}/refunds`、`POST /orders/{id}/return-received`、原有 `/refunds/{id}` 处理接口 | 退货登记、是否回库、模拟退款与积分冲正 |
| 公开 | `GET /public/products`、`GET /public/discounts`、`GET /public/gift-recommendations` | 当前门店商品、折扣和固定礼盒；礼盒按预算与口味筛选，送礼对象影响排序 |
| 商家 | `POST/GET /merchant/coupons`、`POST/GET /merchant/discounts` | 商家配置券面额、门槛、积分成本及限时折扣 |
| 商家 | `GET /merchant/members`、`GET /merchant/contest-metrics` | 本商家会员、标明模拟口径的看板 |
| 顾客 | `POST /me/tea-recognition`、`GET /me/tea-recognition/demo` | JPG/PNG 最大 4MB；真实结果 `REAL_MODEL`，预置结果 `DEMO_PRESET` |
| 顾客 | `PATCH /me/profile`、`GET/POST /me/complaints` | 资料及投诉建议 |
| 管理员 | `/admin/public-knowledge` 创建、修订、审核、发布、撤回 | 平台 PUBLIC 知识范围；商家无法修改 |
| 管理员 | `POST /admin/merchant-knowledge/{id}/withdraw` | 治理撤回商家已发布知识并记录审计 |
| 管理员 | `GET/PUT /admin/external-services`、`POST /admin/external-services/{key}/test` | TEXT_AI/VISION_AI/ASR 配置；凭据环境变量状态、无密钥连通性探测及审计 |
| 管理员 | `GET/PATCH /admin/complaints`、`GET /admin/contest-overview` | 投诉处理和演示数据汇总 |

折扣先于优惠券，最多一张满减券，默认免运费。报价、订单和退款保留原订单价格/优惠快照，订单行记录优惠券分摊额；客户端金额不被信任。真实模型、规则降级和预置演示分别标记。服务连通性探测只说明服务地址可达，不说明模型或凭据已验证。旧接口及历史订单的到店语义保持兼容。

`POST /transcriptions` 支持 Qwen `qwen3-asr-*` 模型：后端将 MP3/WAV/M4A/AAC 音频编码成 `input_audio`，调用兼容服务 `/chat/completions`；响应保留 `source=REAL_MODEL`、`requiresUserConfirmation=true`。其他兼容 ASR 模型继续走 `/audio/transcriptions`。客户端不会取得模型密钥。

同一接口新增 `Content-Type: application/json` 音频传输，供不支持二进制 multipart 的云调用链路使用。请求为 `{audioBase64, mediaType, filename?, language?}`，Base64 不含 data URI 前缀；mediaType 支持 `audio/mpeg|mp3|wav|x-wav|mp4|aac`。解码后不超过 3 MB，先检查身份，再解码和调用后端供应商；无效编码返回 `400 INVALID_AUDIO_ENCODING`，不支持的类型返回 `415 UNSUPPORTED_AUDIO_TYPE`，超限返回 `413 AUDIO_TOO_LARGE`。原 multipart 请求继续保留。此轮只增加后端传输契约，前端录音、校对和发送流程由前端任务联调。

管家请求的 `pageContext.page` 接受三端架构中全部顾客小程序页面的短名称或 `pages/<name>/index`，不接受商家、管理员页面或任意 URL。购物车、地址及资料操作仍须确认卡批准。
# 微信登录就绪检查（2026-10-02）

`GET /api/v1/public/auth-capabilities` 无需登录，返回 `wechatConfigured`、`flow=WX_LOGIN_CODE_EXCHANGE` 和 `reason=READY|WECHAT_NOT_CONFIGURED`。该标志仅检查部署配置是否齐备，不代替真实微信服务验证，不返回凭据、OpenID 或 session_key。

现有 `POST /api/v1/auth/wechat` 请求保持 `{code, storeId?}`；只接受 `wx.login` 返回的短期 code，OpenID 由后端 `jscode2session` 取得。新用户建独立账号，同一微信身份复用用户，响应返回现有业务 Bearer 会话。缺少 AppSecret/默认门店为 `503 WECHAT_NOT_CONFIGURED`，无效 code 为 `401 WECHAT_CODE_INVALID`，配置错误为 `503 WECHAT_CONFIGURATION_INVALID`，微信繁忙为 `503 WECHAT_PROVIDER_BUSY`，连接故障为 `502 WECHAT_PROVIDER_UNAVAILABLE`。不将上游带密钥 URL 的异常传给客户端。

小程序前端正由另一任务修改，本轮没有改前端配置或登录界面。现有 `app.login()` 已使用此接口；正式登录需在后端设置正确 AppSecret，关闭顾客开发身份并使用响应会话。配置缺失时不能把开发演示身份当作微信登录成功。
