# 收口实施进度与已验证基础

日期：2026-09-28。状态：**实施中；G1 未通过；不是完整上线测试候选版**。

本记录区分已实现代码与完整收口目标。设计和验收计划仍是完成标准，不能用本记录替代 C01–C10 或 L01–L37 的验收。代码通过 `feat/release-closure-foundation` 分支交付。

## 已实现的基础

| 项目 | 当前行为 | 证据 |
| --- | --- | --- |
| 订单服务 | OrderController 转交 OrderCommandService；新建订单通过持久化 business_command 重放完整响应，幂等作用域包含门店；旧订单仍可兼容重放 | SubmissionIntegrationTest |
| 库存一致性 | 预占、取消释放、过期释放、履约扣减统一经 InventoryService；检查更新行数、固定 SKU 顺序并同事务写台账；释放使用预占记录原门店 | 并发末件、重复取消、到期、库存异常回滚用例 |
| 退款限制 | 审批和人工完成限 OWNER；WECHAT 禁止人工完成；线上订单不能走外部收银取消路径直接释放库存 | 角色拒绝回归；真实微信恢复尚未实现 |
| 积分 | PointsService 按累计净实付计算赠分及退款冲正；余额不足记 points_adjustment_debt，未来赠分先抵扣；增加本人台账接口与会员规则信息 | 12800 → 退款3300保留95 → 全退保留0；历史升级测试 |
| 微信身份 | jscode2session 在事务外；独立 AppID/openid 映射；并发首次登录复用账号；仅匹配已知 AppID 的历史标识；返回租户、门店、scopeVersion | 并发登录服务集成测试；未调用真实微信 |
| 门店切换 | 小程序有效会话切同租户有效门店；原令牌撤销；事务入口复查会话；取消旧门店活跃 Agent/待确认动作；前端丢响应后清凭据并保留目标门店用于重登 | 后端真实会话测试、小程序 4 项切店测试 |
| 公开目录 | 门店/商品请求受服务端应用租户限制；新增独立商品详情，缺货仍可读，禁缓存；小程序详情接新接口 | 零库存、跨租户拒绝测试 |
| 库存经营 | 批量调整1–100个不同SKU，整批回滚/重放；盘点持久草稿；确认限 OWNER，任何基准版本冲突拒绝整单；门店台账查询 | 新增批量与盘点集成用例；实际浏览器验收 |
| 商家页面 | 库存盘点入口、批量数量、盘点草稿、差异确认、库存台账；退款按钮按 OWNER 收紧 | 构建、商家端16项测试、库存端到端测试 |

## 当前迁移顺序

没有修改 V1–V18。实际编号按实现顺序使用，替代设计中的建议编号：

- V19：订单积分投影、历史赠分回填、积分调整欠额。
- V20：微信应用绑定、独立身份、会话范围版本。
- V21：通用持久业务命令。
- V22：建单幂等唯一约束增加 store_id。
- V23：库存盘点单与基准行。

MigrationIntegrationTest 覆盖新库及带历史赠分/演示身份的 V18 → V23 升级，不凭空新增微信身份、不重复赠分。

## 接口已落地范围

新增：POST `/auth/store-switch`、GET `/public/products/{skuId}`、POST `/merchant/inventory/adjustments`、POST/GET `/merchant/inventory/stocktakes`、POST `/merchant/inventory/stocktakes/{id}/confirm`、GET `/merchant/inventory/ledger`、GET `/me/points-ledger`。均以 `/api/v1` 为前缀。

库存调整体：`{lines:[{skuId,delta,expectedRevision}],reason,note}`；reason 限 RECEIPT / DAMAGE / CORRECTION。盘点创建体：`{skuIds:[...]}`；确认体：`{expectedRevision,counts:[{skuId,onHand,stockRevision}]}`。写命令需要 Idempotency-Key。

库存台账当前是 days（1–31）和可选 skuId，最多返回最近200条；尚未完成设计要求的 from/to 与游标分页。积分台账支持本人 cursor、每页50条。

## 未完成项，不能转移为“外部待验收”

| 工作包 | 尚需实施 |
| --- | --- |
| C01 | 退款服务抽取；其他旧写接口统一幂等/版本；全部写路径会话串行审计；服务层清理 |
| C02 | 完整历史身份异常报告；分享/扫码门店上下文；全部竞态验收 |
| C03 | 审核商品媒体版本、目录图片授权；旧分享卡兼容；小程序码和入口页 |
| C04 | 微信支付真实网关、交易意图、查单关单、可靠通知收件箱、退款查询与回调、对账、履约同步 |
| C05 | 模板注册、逐次授权机会、持久通知投递、UNKNOWN 与租约恢复 |
| C06 | 退货收货/回库与茶柜联动；完整盘点生命周期；初始化；全量库存台账游标与筛选；债务等更多异常测试 |
| C07 | 个人资料导出、账号关闭、授权交互与保留策略 |
| C08 | 后台知识索引、移出检索事务的模型调用、规模检索、反馈与统一观测 |
| C09 | 渠道码、复购口径、实验入口收敛 |
| C10 | 完整 OpenAPI3.1及响应验证、37项本地门禁、规模恢复、完整候选构建与交付清单 |

真实微信支付/订阅消息、真实模型评估和 iOS/Android 真机测试另属 G2/G3，本次未执行。代码未实现项仍是 NOT_IMPLEMENTED，不能冒充 BLOCKED_EXTERNAL。

## 已执行验证

- 后端完整 `verify`：160项通过，0失败/错误/跳过，包含迁移至 V23；随后新增 V18 升级用例，单独运行迁移套件2项通过。
- 小程序：原有38项 + 切店新增4项，共42项通过；注册12页与22个 JavaScript 文件静态检查通过。
- 商家端：16项测试通过，TypeScript/Vue/Vite 构建通过。
- 实际 Edge + 本地后端 + PostgreSQL：调整请求在服务端提交后丢响应，界面冻结编辑，同键重试只入账一次；店主盘点差异入账；无页面脚本错误。
- [浏览器报告](../evidence/release-closure/foundation/inventory-browser.json)；[页面截图](../evidence/release-closure/foundation/inventory-desktop.png)。仅合成测试数据。

新增脚本 `scripts/release-closure-scope.test.cjs` 和 `scripts/release-closure-inventory-e2e.cjs` 已加入 CI。远程 CI 本次未执行。本地浏览器脚本需要独立 demo 实例，默认 API 18083、商家页面18084，模型关闭。旧上新工作流 ZIP 不包含本次改动；本次不将未收口版本标为正式候选包。
