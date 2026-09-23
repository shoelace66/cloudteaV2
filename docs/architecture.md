# 架构决策：V2 模块化单体

![CloudTea V2 实际系统架构树](diagrams/cloudtea-architecture.svg)

可编辑 SVG 与三端业务流程见 [图表说明](diagrams/README.md)。架构树从真实仓库路径生成，使用 `1 → 1.1 → 1.1.1` 表示根分区、目录/模块和实现叶节点。每个叶节点包含技术选型及代码位置；完整源文件归属见 [结构清单](diagrams/architecture-inventory.json)。

CloudTea V2 使用原生小程序、Vue 商家端和一个 Spring Boot 模块化单体。商品、库存、预约、AI 工具与经营指标共享同一事务规则和 PostgreSQL 主账，旧云数据库与云函数不再作为业务写入入口。

AI 请求先持久化为 `ai_run`，Worker 领取时递增 fence；供应商调用在事务外完成，提交时必须匹配活动状态与 fence，避免取消、超时或旧 Worker 的晚响应覆盖终态。客户端只提交场景与需求，不得提交租户、角色、系统提示词或工具名。

当前本地模式在没有模型凭据时执行确定性的商品、价格、库存、已发布知识检索和证据生成，并在 AI 结果中标记降级。知识版本、订单、库存、预约、茶柜、退款、通知队列和运营事件使用同一数据库事务边界；外部模型、OCR/ASR、微信支付/消息、生产身份和 RLS 仍有明确门禁，详见 `implementation-status.md`。

P1 MCP 使用 Spring AI Streamable HTTP Server，仅在显式设置 `CLOUDTEA_MCP_ENABLED=true` 时注册三个经营查询工具。HTTP 端点复用业务会话，工具内部从认证主体读取 tenant/store，不接受模型提供的身份参数；每次调用写审计记录。
