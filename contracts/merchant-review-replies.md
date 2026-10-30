# 商家订单评价与 AI 回复

## 使用入口

商家端进入「订单管理 → 顾客评价」。评分、评价、商品和订单编号按评价时间倒序展示，每页 20 条，可筛选全部、未回复、已回复。店主和员工可人工发布或修改回复。顾客在「订单 → 查看评价」下方看到商家回复，重新打开页面或下拉刷新获取最新结果；来源为「AI 自动回复」或「商家回复」。本功能沿用评分与文字，不包含图片上传。

「AI 自动回复」是门店独立设置，默认关闭，仅店主可调整。开启时会处理本店已有及后续新增的 4～5 星未回复评价；1～3 星交给人工。开启操作会弹出确认说明，生成成功后直接发布。关闭开关会撤销未完成任务，已发回复保留。人工回复会取消该条自动任务，AI 不覆盖人工内容；人工修改 AI 回复后，对外来源变为商家回复。每条评价只保留一条当前回复，历次修改存入历史表。

## 接口

所有路径以 `/api/v1` 为前缀，使用项目既有身份认证，服务端按租户与门店隔离。

| 方法与路径 | 请求 / 响应 |
|---|---|
| `GET /merchant/reviews?filter=ALL&page=1` | filter 为 ALL / UNREPLIED / REPLIED；返回 items、total、page、pageSize（固定 20）。items 含 id、rating、content、createdAt、orderId、orderNo、customerName、productNames、replyContent、replySource、repliedAt、replyRevision、replyStatus、replyError |
| `GET /merchant/review-reply-policy` | enabled、revision、modelAvailable、pendingCount |
| `PUT /merchant/review-reply-policy` | 店主提交 `{enabled, revision}`，返回最新设置；版本过期或模型不可用返回 409 |
| `PUT /merchant/reviews/{id}/reply` | `{content, revision}`；文本 1～1000 字，首次 revision=0，后续使用列表返回版本。返回新 revision。冲突返回 409，前端保留草稿并要求核对最新内容 |
| `POST /merchant/reviews/{id}/retry` | 仅已开启开关、未回复的 4～5 星 FAILED 任务可重试；返回 status=QUEUED |
| `GET /orders/{id}/review` | 保留原 rating / content / created_at，新增 id / reply_content / reply_source / replied_at；顾客只可读本人当前门店订单 |

replyStatus 为 MANUAL / QUEUED / RUNNING / FAILED / CANCELLED / REPLIED。replySource 为 AI / MANUAL；未发布时为空。重复提交同一订单评价返回 `409 REVIEW_ALREADY_EXISTS`。

## 后台处理

新迁移 `V35__merchant_review_replies.sql` 不占用 V34。门店设置、当前回复、修改历史、任务、调用记录分别持久化于 review_reply_policy、review_reply、review_reply_history、review_reply_job、review_reply_attempt。门店资料保存不会覆盖自动回复开关。

评价提交事务内仅登记任务，模型在事务外后台调用。后台每秒领取任务，默认两条并发；通过数据库行锁、60 秒租约和递增 fence 防止重复发布。异常退出后过期任务可重新领取；发布前再次检查租户及门店状态、开关版本、任务版本、评分和已有回复。相同评价的设置变更、人工回复、领取与完成按相同锁顺序执行。

每店滚动一小时最多预留 30 次模型调用，配额已满时任务延后排队。429、5xx、连接超时等临时故障最多尝试三次，首次与第二次失败分别等待 5 秒和 30 秒；重启恢复也计入尝试。失败耗尽后需商家点击重试，关闭再开启不会自动重试失败项。拒绝输出、空内容、过长文本和未经允许的承诺直接留给人工，不用模板替代模型回复。

回复复用 `ExternalAiService` 的 TEXT_AI 管理配置及环境变量回退规则。没有可用模型凭据时禁止开启。模型只收到评分、评价文字和商品名称，排除订单地址、手机号等字段，评价正文中的电话号码、邮箱和链接会做脱敏；不向模型提供业务执行工具。

可选环境配置：`CLOUDTEA_REVIEWS_WORKER_ENABLED`（默认 true）、`CLOUDTEA_REVIEWS_CONCURRENCY`（默认 2）、`CLOUDTEA_REVIEWS_MODEL_CALLS_PER_STORE_HOUR`（默认 30）。模型超时复用现有 `cloudtea.ai.chat` 配置。

## 验证

- `ReviewReplyIntegrationTest`：默认关闭、人工回复版本及历史、新旧高分入队、低分不入队、关闭后迟到结果、人工与模型并发、租约恢复、重复领取、限流、重试上限、模型不可用、跨门店/跨租户/顾客权限、员工权限、分页与重复提交。
- `CompatibleReviewReplyGatewayTest`：本地 HTTP 模型替身验证协议、输入脱敏、429/401 分类、危险与空输出拦截、未配置不发请求。不是供应商真实模型测试。
- `merchant-web/tests/review_browser_test.py`：Playwright 拦截 API，检查回复编辑、权限开关、筛选分页、冲突草稿保留、重试及窄屏；同时执行现有商家端回归。
- `scripts/miniprogram-commerce.test.cjs`：用户端回复来源、重新打开/刷新、迟到响应隔离，以及原订单和茶柜逻辑回归。

本次不自动部署云端。若云端仍显示旧页面，需要另行构建、部署后端及商家端，并上传小程序版本。
