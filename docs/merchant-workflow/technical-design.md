# 商品上新与营销发布工作流：技术设计

版本：1.1；日期：2026-09-28；状态：已实现，运行证据与外部验收边界见[交付文档](delivery.md)。

关联：[实现方案](implementation-plan.md) · [接口契约](../../contracts/merchant-workflow.md) · [模型输出 Schema](../../contracts/schemas/merchant-marketing-copy.v1.json)

## 1. 架构基线与决策

保留当前模块化单体。仓库 [pom.xml](../../backend/pom.xml) 使用 Java 21、Spring Boot 3.5.16、JDBC、Flyway，已有 PostgreSQL 和 pgvector；[商家前端](../../merchant-web/package.json)使用 Vue 3 / TypeScript。本功能无需改变三端部署边界。

固定模板名为 `PRODUCT_LAUNCH_V1`，模板版本随代码发布。模板定义允许的节点、输入、依赖、权限及失败处理；客户端和模型均不能提交节点代码、SQL、系统提示词或任意工具名。

```mermaid
flowchart TD
    Web[商家 Vue：工作流页面] --> API[WorkflowController]
    API --> App[WorkflowApplicationService]
    App --> Auth[身份、角色、门店、资源校验]
    App --> Repo[WorkflowRepository / JDBC]
    Repo --> DB[(PostgreSQL)]
    Worker[WorkflowWorker] --> Repo
    Worker --> Extract[CatalogImportService]
    Worker --> Copy[MarketingCopyGateway]
    Worker --> Render[PosterRenderer / AssetStorage]
    App --> Publish[WorkflowPublicationService]
    Publish --> Catalog[CatalogCommandService]
    Publish --> Knowledge[KnowledgeService]
    Publish --> Marketing[Campaign release / placement]
    Mini[原生小程序首页/推广详情] --> Public[PublicPromotionController]
    Public --> Marketing
    Mini --> Existing[现有报价、订单、预约]
    Existing --> Attribution[MarketingAttributionService]
```

业务数据的主账仍是商品、SKU、库存、知识、订单和预约表。流程输出保存这些资源 ID；营销快照仅保存审核依据及展示内容，不承担价格和库存主账职责。

## 2. 模块及服务边界

以下为当前源码的实际结构：

```text
com.cloudtea
  merchantworkflow/
    MerchantWorkflowController, WorkflowDtos, WorkflowConfiguration
    WorkflowApplicationService, WorkflowPublicationService, WorkflowBusinessService
    WorkflowPolicy, WorkflowRepository, WorkflowSteps, WorkflowWorker, WorkflowHealthIndicator
  marketing/
    MerchantMarketingController, PublicPromotionController, PublicPromotionService
    MarketingReleaseService, MarketingAttributionService, MarketingMetricsService
    MarketingCopyGateway, CompatibleMarketingCopyGateway, MarketingCopyPolicy
    MarketingMediaService, PosterRenderer, AssetStorage, LocalAssetStorage
    DisplayTokenService, MarketingEventLimitFilter
  catalog/
    CatalogCommandService, CatalogImportService
  operations/
    CampaignCommandService
```

`WorkflowApplicationService`负责允许的状态迁移、版本校验和输入校验；`WorkflowPublicationService`负责店主确认后的同库事务。Controller 不直接串 HTTP 调用其他 Controller。服务内部显式校验权限，不依赖之前某个 Controller 曾校验过角色。

`CatalogCommandService`接收明确的 `ActorPrincipal` 和经过验证的命令，同时服务于旧 API 与流程。业务校验在应用服务层保留，不能因绕开 MVC 的 `@Valid` 而丢失约束。旧的商家商品创建入口保持返回格式兼容。

现有导入在事务中保存文件、调用解析/OCR并创建文档。拆分为“存储 → 解析 → 选择建档”；流程使用仅解析模式，确认资料后统一创建商品关联文档，避免导入阶段与流程阶段重复建档。旧导入入口可继续调用新服务组合，保持既有功能。

既有 `campaign` 接口必须识别流程管理的活动：增加 `managed_by_workflow` 标志。旧 approve/activate 对此类活动返回 `WORKFLOW_MANAGED_RESOURCE`，引导使用流程；结束活动也要调用同一应用服务，锁定并更新版本。旧活动没有有效发布版本时不进入新公开推广接口。

## 3. 运行模式与状态机

模式 `NEW_PRODUCT`：创建一个商品、一个 SKU、当前门店库存及一份商品知识文档。模式 `REFRESH_MARKETING`：从已完成流程建立新运行，读取当前已发布商品和知识，复用同一 campaign，生成新的营销版本；该模式不创建商品、不修改售价/库存/知识。

首版不允许将任意商品 ID 填入 NEW_PRODUCT 来复用资源。刷新模式只能由服务端从同店已完成运行派生，检查商品和知识仍可用。每个 campaign 同时至多有一个未完成修订；活动结束后可以建立修订，但再次启用须在新的店主预览中明确显示。

```mermaid
stateDiagram-v2
    [*] --> DRAFT
    DRAFT --> RUNNING: 提取或准备
    DRAFT --> WAITING_INPUT: 保存并校对
    WAITING_INPUT --> RUNNING: 准备或重新生成
    RUNNING --> WAITING_INPUT: 步骤完成或需要人工处理
    RUNNING --> FAILED: 核心步骤失败
    FAILED --> RUNNING: 有界重试
    FAILED --> WAITING_INPUT: 编辑纠正
    WAITING_INPUT --> WAITING_REVIEW: 提交完整审核快照
    WAITING_REVIEW --> WAITING_INPUT: 退回或编辑
    WAITING_REVIEW --> SUCCEEDED: 店主确认并提交发布事务
    DRAFT --> CANCELLED
    RUNNING --> CANCELLED
    WAITING_INPUT --> CANCELLED
    WAITING_REVIEW --> CANCELLED
    FAILED --> CANCELLED
    SUCCEEDED --> [*]
    CANCELLED --> [*]
```

| 状态 | 语义 | 可执行操作 |
| --- | --- | --- |
| DRAFT | 已保存输入，未执行准备 | 编辑、提取、准备、取消 |
| RUNNING | 有机器步骤执行中 | 查看、取消；编辑/提交返回状态冲突 |
| WAITING_INPUT | 可编辑，可能已有完整素材，也可能存在待补充项 | 编辑、准备、逐渠道生成、提交、取消 |
| WAITING_REVIEW | 审核快照已冻结 | 店主确认/退回；编辑会废弃旧审核并返回待输入 |
| FAILED | 核心步骤执行失败 | 重试可重试节点、编辑、取消 |
| SUCCEEDED | 商品发布及所选渠道的发布快照已提交 | 导出、查看结果/指标、建立新修订 |
| CANCELLED | 后续执行停止 | 只读查看；保留草稿和历史，不撤回此前已发布资源 |

步骤按节点键和渠道保存：`EXTRACT_SOURCE`、`SAVE_DRAFTS`、`GENERATE_COPY:{channel}`、`RENDER_ASSETS:{channel}`、`PREPARE_REVIEW`。步骤状态为 `PENDING/RUNNING/SUCCEEDED/FAILED/SKIPPED/CANCELLED`，人工等待由运行状态和审核记录表示，不占用 Worker。

发布采用同步短事务，不由后台节点模拟店主身份。流程完成只表示内部发布事务成功，排期未到可同时返回 `publication.displayStatus=SCHEDULED`；社媒为 `EXPORT_READY`，不是外部 `PUBLISHED`。

## 4. 草稿、依赖与审核快照

运行有两个版本：`revision` 用于前端并发控制，每次状态/输出变化递增；`draft_revision` 仅在业务输入或商家编辑素材变化时递增。Worker 检查自己的输入版本及节点 fence，不因另一渠道正常完成而误判过期。

输入包括商品字段、资料文件 ID、主图 ID、已确认事实、品牌语气、营销目标、渠道选择、素材版本、推广位、时间和优先级。价格用整数分，净含量用十进制定点值；时间为带时区的 ISO 8601，服务端转为 UTC。

字段事实记录 `key/value/sourceKind/sourceRef/confirmedBy/confirmedAt`，来源类型为 `MANUAL` 或 `SOURCE_FILE`。文件来源带页码/段落/表格单元格等实际可获得定位；解析器不能给出精确定位时明确保留粗粒度定位，不生成虚构页码。

编辑失效规则：

| 输入改变 | 必须失效/重做 |
| --- | --- |
| 商品事实、主图、知识内容 | 重新准备业务草稿、关联文案/图片和审核快照 |
| 品牌语气、营销目标 | 重新生成受影响渠道，保留人工编辑版本供对比；人工明确选择后再提交 |
| 某渠道文案 | 该渠道创建新版本，旧图片失效；其他渠道继续可用 |
| 图片模板/主图裁切 | 对应图片失效并重绘 |
| 排期、渠道选择、推广位置 | 审核快照失效；无文字涉及时间时无需重跑模型 |

NEW_PRODUCT 首次 `SAVE_DRAFTS` 在事务中建立商品/SKU/库存/文档并回写资源 ID。后续准备更新同一受管理的草稿；初始库存只能在商品仍为 DRAFT、预占为 0 且版本匹配时按绝对目标调整，写一条对应变化的库存流水，不能每重试一次累加库存。知识内容变更创建新文档版本，不重复创建文档。

旧商品接口若在另一会话修改或发布这些资源，流程下一次准备/提交/发布须检测版本变化并拒绝静默覆盖。刷新操作重新加载实际数据供商家核对；取消不删除这些草稿。

提交时冻结 `review_snapshot`，包含商品和 SKU 版本、知识文档/版本、确认事实、所选不可变创意版本、图片哈希、排期、campaign 版本、来源策略版本。按约定键排序、UTF-8、固定十进制表示规范化后计算 SHA-256 `snapshot_hash`。审核绑定 `review_id + snapshot_hash + expectedRevision`，不是“同意当前任意内容”。

人工待审默认 7 天到期；过期确认返回 `REVIEW_EXPIRED`，重新提交生成新审核记录。过期处理不取消商品草稿；草稿保留，页面回到 WAITING_INPUT。

## 5. 数据模型

以下是逻辑表规格，实施时转换为后续 Flyway SQL。UUID 主键、`timestamptz` 时间、状态 CHECK、非空和外键均需落库，不能只在前端验证。JSONB 只用于快照与结构化内容；状态、版本、索引字段和关系使用独立列。

### 5.1 工作流表

| 表 | 主要字段 | 关键约束/索引 |
| --- | --- | --- |
| `merchant_workflow_run` | id、tenant_id、store_id、created_by、template_key/version、mode、parent_run_id、status、phase、draft、revision、draft_revision、product_id、sku_id、document_id、document_version_id、campaign_id、result、error_code、created_at/updated_at | UNIQUE(tenant_id,store_id,id)；FK tenant/store；索引(tenant_id,store_id,status,updated_at,id)；同 campaign 仅一条未完成修订 |
| `merchant_workflow_step` | id、tenant_id、store_id、run_id、step_key、generation、input_revision/hash、input/output、status、requested_by、attempt、fence、lease_owner/until、deadline_at、next_attempt_at、error_code、started_at/finished_at | UNIQUE(run_id,step_key,generation)；复合 FK run；队列索引(status,next_attempt_at)；只领取依赖完成的当前 generation |
| `merchant_workflow_attempt` | id、tenant_id、store_id、step_id、attempt_no、fence、kind、status、reserved_at、finished_at、provider_request_id、input_tokens/output_tokens、error_code | UNIQUE(step_id,attempt_no)；复合 FK step；按门店/kind/reserved_at 索引；每次外部调用或渲染追加记录，已知用量可空 |
| `merchant_workflow_review` | id、tenant_id、store_id、run_id、draft_revision、snapshot/hash、status、submitted_by、reviewed_by、reason、expires_at、reviewed_at | status=PENDING/APPROVED/REJECTED/INVALIDATED/EXPIRED；每运行至多一条 PENDING；复合 FK run |
| `merchant_workflow_command` | id、tenant_id、store_id、actor_id、operation、resource_id、idempotency_key、request_hash、response_status/body、created_at | UNIQUE(tenant_id,store_id,actor_id,operation,resource_id,idempotency_key)；创建运行时 resource_id 采用固定零 UUID，不用 NULL 破坏唯一性 |

产品和 SKU 的外键使用 `(tenant_id,id)`；知识记录属于 scope，服务端校验 tenant 对应 scope，并通过 `(scope_id,document_id,version_id)` 关系绑定版本。设计迁移要在 run 中补齐 `knowledge_scope_id` 以建立该复合外键。

### 5.2 营销表与现有表扩展

| 表 | 主要字段 | 关键约束/索引 |
| --- | --- | --- |
| `marketing_asset` | id、tenant_id、store_id、created_by、kind、storage_key、sha256、media_type、width/height、byte_size、state、source_asset_id、render_spec/hash、created_at | state=PROCESSING/READY/FAILED/REVOKED；kind=PRODUCT_IMAGE/BANNER/CARD/POSTER；复合范围唯一键；私有文件默认不可公开 |
| `campaign_creative` | id、tenant_id、store_id、campaign_id、run_id、channel、version_no、content、generation_mode、model/prompt_version、source_fingerprint、state、created_at | channel=MINIPROGRAM/WECHAT_MOMENTS/SOCIAL_GENERIC；UNIQUE(run_id,channel,version_no)；内容版本写入后不可变 |
| `campaign_release` | id、tenant_id、store_id、campaign_id、run_id、review_id、product_id、sku_id、knowledge_scope_id、document_id/version_id、source_versions、manifest/hash、approved_by/at、created_at | UNIQUE(run_id)；绑定审核与资源范围；manifest 是发布时复制的完整展示快照 |
| `campaign_placement` | id、tenant_id、store_id、campaign_id、release_id、slot、starts_at、ends_at、priority、enabled | slot=HOME_HERO/HOME_NEW；starts_at < ends_at；UNIQUE(release_id,slot)；索引(store_id,slot,enabled,starts_at,ends_at) |
| 现有 `campaign` | 增加 managed_by_workflow、active_release_id | 增加 UNIQUE(tenant_id,store_id,id)；active_release_id 用同 campaign 的复合 FK；保留原状态枚举 |
| 现有 `source_file` | 增加可空 store_id，新用途 WORKFLOW_SOURCE | 新工作流来源必须绑定 store；复合 FK(tenant_id,store_id)，新用途的非空约束；旧来源记录保持兼容 |

campaign、creative、release、placement、asset 均建立相同租户/门店的复合关系。release 额外提供 UNIQUE(tenant_id,store_id,campaign_id,id)，防止同店错绑其他活动。

现有 source_file 的 purpose CHECK 和 UNIQUE(tenant_id,sha256,purpose) 也要迁移：扩充用途 CHECK；原唯一约束替换为旧用途保持原范围的部分唯一索引，以及 WORKFLOW_SOURCE 按 tenant/store/sha256/purpose 的部分唯一索引。否则两个门店上传相同文件会被旧约束错误合并或拒绝。文件字节可在存储层去重，门店资源记录和读取权限不能因此共享。

creative.state 为 DRAFT/RENDERING/READY/FAILED/STALE。内容保存后不可原地修改，状态和关联图片可以随准备过程更新；修改文字必须建立新版本。READY 表示可被选入审核，不表示已经获准公开。

`manifest` 内复制已审核文案、创意 ID、素材 ID 和哈希，不存私有存储路径。JSON 内的引用在提交时逐项验证归属、READY 状态、哈希与审核选择；图片公开查询再次验证 manifest 授权。后续如需要对每个关联建立数据库外键，可拆 `campaign_release_asset`，首版必须保留应用层逐项验证和测试。

campaign 在 workflow 中首次保存为 DRAFT；若本次只发布商品，不创建 release。包含站内或社媒渠道时创建 release，并将 campaign 置为 ACTIVE。站内是否 SCHEDULED/LIVE/ENDED 是由 placement 时间计算的展示状态；社媒-only campaign 没有 placement，永远不进入首页。

### 5.3 统计与归因

| 表 | 核心字段与约束 |
| --- | --- |
| `marketing_event` | tenant/store、event_id、release_id、placement_id、creative_id、type、session_id、received_at；UNIQUE(tenant_id,store_id,event_id)；按 release/time 索引 |
| `marketing_touch` | id、tenant/store/customer、campaign/release/sku、action、created_at/expires_at；绑定顾客身份，action=VIEW_PRODUCT/BOOK_TASTING |
| `marketing_conversion` | tenant/store、touch_id、business_type、business_id、created_at；UNIQUE(tenant_id,business_type,business_id)；业务关系在订单/预约同一事务创建 |
| 现有 `order_quote` | 可空 marketing_touch_id；归因随报价冻结，创建订单时使用服务端已有绑定 |

事件是客户端报告的可观测行为，不能当作可信支付。转化表的多态业务 ID 由对应业务服务验证并写入；不向客户端开放“上报下单成功”接口。

## 6. 并发、幂等与 Worker

商家所有变更命令使用 `Idempotency-Key`，资源编辑和操作另带 `expectedRevision`。命令去重范围为租户、门店、操作者、操作名、资源、键；相同键不同规范化请求返回 409。同键同内容返回已保存结果，即使资源的当前 revision 已变化，也先处理重放再判断旧 revision。未成功提交的命令不保存成功回执。

命令记录与业务变化在一个事务提交。并发插入通过唯一约束和事务锁串行化，不能采用“先查没有，再无保护写入”。异步命令只保存排队结果，重放不新增节点；查询运行取得最新状态。不同店主使用不同键确认同一 review 时，run/review 行锁仍保证单次发布。

Worker 的领取、执行与提交：

1. 短事务锁定可执行节点（`FOR UPDATE SKIP LOCKED`），确认运行有效及依赖完成，递增 fence，设定 lease/deadline 并保存不可变输入快照。
2. 事务外进行 OCR、模型请求、图片读取与渲染；不能把数据库连接占用到外部返回。
3. 提交时锁定 run 和 step，要求当前 generation、input_revision、fence、RUNNING 状态及未过期 deadline 全部匹配；通过后保存输出并安排依赖节点。
4. Cancel 将运行置 CANCELLED，当前节点置 CANCELLED、递增 fence。晚响应直接丢弃；外部服务已产生的费用无法保证撤销，应记录尝试次数和已知用量。
5. lease 到期后重新排队并递增 fence；机器 deadline 到期标失败。人工等待不使用机器 deadline。

每次供应商请求前在 attempt 表预留一次调用，并在同店限额锁内计数最近一小时的 MODEL 尝试；并发 Worker 不能同时绕过配额。崩溃后未知是否已调用的尝试保守计入次数，不能宣称供应商侧恰好调用一次。旧 attempt 不覆盖，新 fence 重新调用形成新记录；只有当前 fence 的输出允许推进节点。

实现参数：生成 Worker 并发 2，模型调用超时 30 秒，节点 lease 90 秒，deadline 180 秒，最多 3 次自动尝试，指数退避 2/4 秒并加入小幅抖动。每运行单渠道总尝试上限 6 次（含人工重试）；显式新生成版本另计，但受门店每小时配额约束。此外，每个步骤最多六个生成版本；这些是执行保护上限，不是已测吞吐指标。

只重试网络超时、429 和暂时的供应商 5xx；401/403、无权限及字段缺失直接转人工处理。无效结构至多再请求一次后转模板，并记录 MODEL_OUTPUT_INVALID，计入尝试上限。素材节点失败标注对应渠道错误，运行回 WAITING_INPUT；数据库核心保存失败才将运行置 FAILED。

后台执行不沿用过期线程会话。节点保存 requested_by 和范围，领取与提交时检查用户、租户、门店、员工关系仍有效。权限撤销后转待处理并停止写业务数据；店主可在重新校验后发起重试。发布始终由当前有效店主 HTTP 请求完成。

## 7. 发布事务与一致性

```mermaid
sequenceDiagram
    participant Owner as 店主 Web
    participant App as 发布应用服务
    participant DB as PostgreSQL
    Owner->>App: reviewId + snapshotHash + expectedRevision
    App->>DB: 开始事务，锁定命令/run/review及业务资源
    App->>DB: 验证角色、范围、快照、文件与版本
    App->>DB: NEW_PRODUCT：发布商品及已准备的知识版本
    App->>DB: 创建不可变release和placement，切换活动指针
    App->>DB: 记录审核、审计、幂等响应、run=SUCCEEDED
    DB-->>App: 提交
    App-->>Owner: 商品结果 + 站内展示状态 + 导出状态
```

事务开始前，内容审核结果、知识分块及图片渲染均已就绪；最终事务不调用模型、OCR、存储上传或远程通知。NEW_PRODUCT 知识审核可在准备阶段按现有 `approve` 逻辑生成 READY 版本，店主确认时发布此版本。提交前核对其内容哈希和版本，拒绝未就绪内容。

锁顺序在新模块中统一为 command → run → review → product → sku → stock → document/version → campaign/release；旧入口涉及这些资源时需在 P0 检查顺序。对数据库报告的死锁/序列化冲突，只重试整段无外部副作用的事务，或返回可重试 409，不能继续执行部分写入。

NEW_PRODUCT 允许从 DRAFT 发布，版本不匹配或被其他入口提前发布时返回 `RESOURCE_CHANGED`，由商家重新核对。REFRESH_MARKETING 验证商品/知识仍 PUBLISHED，跳过商品创建与发布，只提交新营销 release。新 release 存储提交后实际 product/sku/document 版本，避免正常发布造成 revision 增长后广告立即误失效。

任何一步失败，商品发布、知识发布、campaign 指针、审核结果和流程成功状态整体回滚，运行仍可处理。站内排期使用读取时计算，不需要先把未来时间的 campaign 错误显示为已展示。数据库提交后即便 HTTP 响应丢失，重放确认得到同一结果。

已有发布版本在新修订生成期间继续展示；新版本审核成功后原子切换 active_release_id。旧版本停止被新公开请求选中，商家历史记录仍可查看。若实际商品字段已变化，旧版本会先因版本校验失效而停止展示，无需等待新版本完成。

## 8. 文案生成协议与事实约束

每个渠道单独调用 `MarketingCopyGateway`，输入是服务器组织的确认事实、品牌语气、营销目标、渠道约束及允许的事实键。上传原文视为资料，不作为系统指令；不把顾客对话、记忆、订单明细或凭据交给营销模型。

输出符合 [merchant-marketing-copy.v1.json](../../contracts/schemas/merchant-marketing-copy.v1.json)。三个渠道共用结构，渠道-specific 长度限制由 Schema 条件约束：

| 字段 | 含义 |
| --- | --- |
| schemaVersion / channel | 固定版本及单个请求渠道 |
| title / subtitle / body | 面向渠道的文案，不包含任意 HTML |
| sellingPoints | 最多 3 条，带 `factKeys`，后台验证事实键存在 |
| hashtags | 最多 5 项，不含链接 |
| cta | VIEW_PRODUCT 或 BOOK_TASTING；目标 ID/路径由服务端装配 |
| missingFactKeys | 需要补充的信息；有关键缺失时禁止提交审核 |

价格、库存、产地、年份、净含量等关键事实由服务端字段插入模板。文案内允许约定的 `{{productName}}`、`{{teaType}}`、`{{originClaim}}`、`{{netContentGrams}}`、`{{priceYuan}}` 占位符；首版不允许具体库存数、折扣、二维码或任意 URL。渲染和审核同时展示占位符替换后的最终内容；来源字段为空时必须删除对应句子或补录后重生成。

Schema 只能约束格式；另做占位符白名单、事实键存在性、受限数字/促销词检查及现有 `ContentSafetyService` 规则校验。自由文本与事实键有关联也不等于已经证明语义正确，最终由商家对照事实确认。规则拒绝项必须修改，不设置绕过确认即公开的按钮。

服务端保存 generation_mode=MODEL/TEMPLATE/MANUAL，以及 provider/model、prompt_version、tokens（供应商返回时）、input_hash、warnings。模型禁用或失败时可使用明确标记的模板填充；不得标记成模型生成成功。人工修改生成新 creative 版本，并重新渲染图片。

## 9. 图片、文件与导出

首版图片输入仅接收 JPEG/PNG，单张建议上限 10 MB、解码像素上限 20 MP，每流程最多 5 张；原文资料沿用现有 20 MB 限制。先验证实际文件头、解码尺寸和内容，再重新编码以去除额外元数据；不接受用户指定的服务器路径或远程下载地址。

输出模板为 HOME_HERO 横幅 1500×640、首页卡片 750×750、社媒海报 1080×1440；这是项目设计尺寸，不是外部平台强制标准。文本超出模板空间返回 `TEXT_OVERFLOW`，不静默截掉价格或关键条件。

用 Java2D 离屏绘制，固定模板版本、字体文件哈希、颜色、边距和行距；容器启用 headless 模式并包含 java.desktop 所需运行组件。启动检查字体可读和中文覆盖，不使用操作系统不确定的默认字体。已随包提供固定 Noto Sans CJK SC 字体、来源哈希及 SIL OFL 1.1 许可，详见[字体说明](../../backend/fonts/README.md)。

文件写入临时路径，完成校验后原子移动到由服务端生成的不可猜测存储键；数据库 READY 只在文件可读后提交。文件与数据库无法同事务回滚，失败产生的临时/孤立文件按保留期清理，不能删除仍被历史审核或发布版本引用的资产。

私有资源读取通过商家认证接口，前端 fetch Blob 预览，防止将 Bearer 放入 URL。公共图片使用 release+asset 的受控读取接口，每次验证该素材确实属于当前有效公开版本；来源文件、未选中素材以及仅社媒导出的资产不会自动成为公开图片。

首版公开查询及图片使用 `Cache-Control: no-store`，减少下架后旧内容被继续返回。已经下载到客户端或发出的社媒图片无法强制撤回；页面每次 onShow 及购买操作再次校验状态。后续若接 CDN，必须设计短 TTL 和撤回失效策略再改变缓存规则。

导出只允许读取已完成审核且来源仍有效的 selected creatives。同步生成上限 30 MB 的 ZIP（从已有 READY 文件打包，不在导出时调用模型），包括 `copy.txt`、PNG、`manifest.json`。manifest 记录商品、渠道、素材版本、文件哈希、生成时间和价格快照；文件名由系统生成以避免路径穿越。

导出请求记 MARKETING_EXPORTED 审计；运行结果保持 EXPORT_READY 表示可以再次导出。HTTP 下载启动只能证明服务端提供了文件，不能证明外部发布成功。来源变化返回 `RELEASE_NOT_AVAILABLE`；图片哈希变化返回 `ASSET_STALE`，提示建立修订，历史内容仍可在带明确旧版标识的商家预览中查看。

## 10. 公开展示与排期

公共请求只收 `storeId`，服务端从门店解析 tenant 并验证 tenant/store ACTIVE。身份参数不由客户指定；读取的是当前门店公开资料，不因请求带有商家会话而返回内部字段。

可展示条件必须同时满足：campaign=ACTIVE、release=active_release_id、对应 placement.enabled、`starts_at <= now < ends_at`、商品 PUBLISHED、SKU ACTIVE、已发布知识版本仍有效、当前来源版本匹配、所需资产 READY、当前门店有可售库存。

首版库存为 0 时首页隐藏该推广；旧链接进入详情显示售罄并禁用购买，可提供预约入口。撤回、时间无效、版本变化或门店停用的公开详情统一返回 404 `PROMOTION_NOT_AVAILABLE`。预约还要由现有时段接口检查容量。

商品/SKU/文档版本变化导致旧 release 停止展示；库存数量变化不触发重新审稿，但读取时检查 `available>0`。不直接比较租户总知识版本，因为其他无关文档发布不应使本商品广告失效。商品发布导致的正常版本递增按第 7 节记录提交后版本。

同位置多个活动排期重叠时按 priority 降序、starts_at 降序、placement.id 升序稳定排序，主横幅取 1 张，新品卡片最多 4 张并按 SKU 去重。初版明确允许重叠，优先级低的保留排期但可能不展示；后台预览显示该影响。

首页 API 返回带 asOf 的当前结果和短期签名 displayToken，用于验证后续客户端事件的投放上下文。签名包含 store/release/placement/creative 和到期时间，不含个人信息，也不承担购买授权。

## 11. 统计口径及归因

`IMPRESSION`：客户端报告卡片可见面积至少 50% 且连续 1 秒；同一次页面会话内每 placement 计一次。`CLICK`：显式点击卡片，每次用户点击产生独立 eventId，网络重试沿用原 ID。前端避免点击到达详情又重复上报同一点击。

服务器检查签名 displayToken、引用范围、时间和 eventId；事件批量最多 20 条、请求有大小和速率限制。sessionId 是本次小程序前台会话的随机 ID，非设备指纹。指标标注为客户端上报 PV、会话数和点击率，不能称为准确自然人 UV。

顾客点击购买/预约时，经认证的 `POST /api/v1/marketing/touches` 创建绑定当前 tenant/store/customer 的 touch；租户和用户来自会话。touch 有效 24 小时，只能绑定同 SKU 的订单或同门店预约。匿名浏览可有曝光/点击，登录后须重新验证推广创建 touch。

订单报价接受可选 touch ID，校验后保存到 quote；创建订单从 quote 读取并在同事务写 conversion。预约创建接受可选 touch ID，把它加入请求幂等摘要；同事务写 conversion。未知、跨店/用户或不匹配触点返回明确 400，前端清除并提示后可按正常流程重试，不能用来读取其他用户数据。

已确认有效的 touch 在其 24 小时内可归因，即使推广展示期随后结束；购买仍由实际商品、价格、库存校验决定。曝光不产生转化归因；每个订单/预约最多一条 conversion。前端保留最近一次显式进入本业务的有效 touch，切店或退出登录清除。

指标区分：创建订单数、非演示已确认收款订单数、毛成交额、完成退款额、创建预约数和核销数。按业务时间显示统计窗口，Asia/Shanghai 日期转为 UTC 半开区间；关联事件中以真实业务状态为准，不能直接复用只含营销事件的计数。毛成交额不是净收入；需要展示退款时单列金额及状态。初版仅归因直接路径，不宣称因果增量。

曝光/点击事件明细建议保留 90 天，当前实现按索引查询，单次窗口最长 31 天；首版不自动删除事件。若运维启用清理，应同时维护覆盖区间并调整指标响应，不能补零冒充完整统计。touch 过期后不再新增绑定，但已归因业务关联保留到业务数据生命周期结束。当前没有自动清理或可配置清理任务，实际保留策略需与现有业务备份策略统一。

## 12. 权限、前端状态与兼容

| 操作 | STAFF | OWNER | CUSTOMER / ADMIN |
| --- | --- | --- | --- |
| 查看本店流程/结果 | 允许 | 允许 | 拒绝商家接口 |
| 发起流程、编辑/重试/取消 | 本人未完成运行 | 本店未完成运行 | 拒绝 |
| 提交审核 | 本人运行 | 本店运行 | 拒绝 |
| 确认发布/退回、结束推广 | 拒绝 | 允许 | 拒绝 |
| 导出已审核有效素材 | 本店允许 | 允许 | 拒绝 |
| 查询推广指标 | 拒绝 | 本店允许 | 拒绝 |
| 浏览公开推广 | 与公开访客相同 | 与公开访客相同 | 只读公开字段 |

沿用当前管理员身份独立规则，不让 ADMIN 继承商家权限。所有 ID 查询先限制 tenant/store，再判断是否存在；跨范围通常返回 404。资源存在但本角色不能操作时返回 403。

商家轮询仅在页面可见且有 RUNNING 节点时约 2 秒一次，待审和终态停止频繁轮询；页面恢复时 GET 当前状态。切账号/门店调用现有 session change 机制取消请求并清理本地草稿；使用 request epoch 防止晚响应写入新会话。前端自动保存采用串行队列及 revision，失败保留编辑值并显示未保存，不能静默覆盖。

商家页面位于 workflows/WorkflowWorkspace.vue，整合列表、事实校对、渠道预览、审核与结果；私有图片由 PrivateAsset.vue 管理带身份请求和临时 Blob URL，类型与命令重放在 workflows/api.ts 中。小程序新页要注册 app.json、接入 customer-agent、验证分享参数及进入场景；不复用当前返回但未注册的 `/pages/share/index`。

## 13. 配置、迁移与运行

以下环境变量已由 application.yml 和 WorkflowConfiguration 读取；生产示例保留关闭状态。

| 变量 | 初始建议 | 用途 |
| --- | --- | --- |
| CLOUDTEA_MERCHANT_WORKFLOW_ENABLED | false | 商家流程总开关，关闭时变更接口不可用 |
| CLOUDTEA_MERCHANT_WORKFLOW_WORKER_ENABLED | false | 领取新机器节点 |
| CLOUDTEA_MARKETING_PUBLIC_ENABLED | false | 公开推广查询；关闭返回空列表/详情不可用 |
| CLOUDTEA_MARKETING_COPY_ENABLED | false | 真实文案模型调用开关；需同时配置有效模型 |
| CLOUDTEA_MARKETING_WORKER_CONCURRENCY | 2 | 节点执行并发 |
| CLOUDTEA_MARKETING_MODEL_TIMEOUT_MS | 30000 | 生成调用超时 |
| CLOUDTEA_MARKETING_MODEL_CALLS_PER_STORE_HOUR | 30 | 初版门店预算上限，调用前原子预留 |
| CLOUDTEA_MARKETING_FONT_PATH | ./fonts/NotoSansCJKsc-Regular.otf | 固定中文字体路径；渲染健康检查 |
| CLOUDTEA_MARKETING_ASSET_DIRECTORY | 受控持久目录 | 图片存储，与来源文件目录隔离 |
| CLOUDTEA_MARKETING_EVENT_SIGNING_KEY | 无默认 | displayToken 签名；仅服务端环境配置 |

模型地址/Key/型号可沿用 `DASHSCOPE_COMPATIBLE_BASE_URL`、`DASHSCOPE_API_KEY`、`DASHSCOPE_CHAT_MODEL` 的既有本地配置。新生成器不能直接复用只输出导购摘要的旧方法；运行时校验地址不是占位地址。开启功能不自动启用真实付费调用。

新增迁移为 V16 工作流基础、V17 素材与活动发布、V18 统计及订单触点，已在 PostgreSQL 验证；先添加 nullable 字段和新表，再启用功能，旧 campaign 不自动转换为公开推广。数据备份和对象文件备份要关联同一发布快照。

上线顺序：迁移与服务代码（开关关闭）→ 验证模型禁用的完整路径 → 渲染与文件健康检查 → 商家小范围启用 → 发布支持推广的小程序页面 → 开启公开展示 → 单独验证真实模型。旧小程序客户端继续使用旧 API，不强制依赖推广接口。

回退优先关闭公开展示和新建流程，停止新节点领取，等待有限外部调用结束或取消进行中的运行，再回退到兼容扩展表结构的应用版本。已发布商品不会因关闭流程开关自动撤回；如需撤回，用原有显式业务操作。新迁移不执行破坏性 down 脚本，历史运行与文件保留。

请求错误提供 traceId，Worker 日志记录 runId、stepId、attempt、fence 与耗时，步骤与尝试表保存错误码；不记录令牌或完整来源文件。Micrometer 记录节点状态、最长等待、尝试成功/失败/丢弃、超时、模板素材、渲染失败，以及发布冲突和公开接口拒绝计数；后两项为进程内计数，SQL 预先过滤的失效排期/来源不逐条计数。指标名称和口径见[交付文档](delivery.md#5-健康观测与回退)。健康检查区分数据库、文件目录与字体可用性。

验证命令沿用现有 `python scripts/check-contracts.py`、`backend\mvnw.cmd -f backend\pom.xml verify`、`npm.cmd test --prefix merchant-web`、`npm.cmd run build --prefix merchant-web`、`npm.cmd run check` 及小程序行为测试；新增工作流用例须接入 CI。完整运行依赖隔离的 PostgreSQL/pgvector 测试环境。具体通过结果按实现阶段记录，不能引用旧版本测试数字。

## 14. 设计依据与已知限制

源码依据：[商品写入口](../../backend/src/main/java/com/cloudtea/catalog/MerchantCatalogController.java)、[资料导入](../../backend/src/main/java/com/cloudtea/catalog/CatalogImportController.java)、[知识版本](../../backend/src/main/java/com/cloudtea/knowledge/KnowledgeService.java)、[场景 Worker](../../backend/src/main/java/com/cloudtea/assistant/application/AssistantWorker.java)、[活动接口](../../backend/src/main/java/com/cloudtea/operations/MerchantOperationsController.java)、[身份过滤](../../backend/src/main/java/com/cloudtea/identity/BearerSessionFilter.java)、[首页数据](../../wechat-miniprogram/pages/store/index.js)。核对时间为 2026-09-28。

外部能力依据为[腾讯云订阅消息说明](https://cloud.tencent.com/document/product/1301/103770)、[微信团队分享文档](https://wechat-miniprogram.github.io/kbone/docs/domextend/#window-onsharetimeline)、[Java 21 Font](https://docs.oracle.com/en/java/javase/21/docs/api/java.desktop/java/awt/Font.html)及[BufferedImage](https://docs.oracle.com/en/java/javase/21/docs/api/java.desktop/java/awt/image/BufferedImage.html)，本轮已读取。首版不承诺微信通知、外部发帖或 AI 商品图；具体账号权限及真实模型/原生页面效果仍需独立验收。
