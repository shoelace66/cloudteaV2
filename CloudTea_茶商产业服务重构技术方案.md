# 云茶社：茶叶门店 AI 导购与客户经营服务平台

## 0. 文档说明

| 项目 | 内容 |
| --- | --- |
| 文档版本 | V1.1，AI 模块实现规范 |
| 编写及规则核对日期 | 2026-09-21 |
| 项目名称 | 云茶社（CloudTea） |
| 新定位 | 服务中小茶商的商品知识管理、门店导购、到店服务及售后客户经营 |
| 对应比赛 | 2026 第九届传智杯全国大学生数智创新与 AI 应用大赛：AI 微信小程序开发挑战赛 |
| 对应方向 | AI 赋能产业服务，具体落在门店零售与服务业流程优化 |
| 适用阶段 | 开发分工、接口联调、模块实现、测试验收及后续材料编写 |
| 默认实施条件 | 2～3 名开发成员；先争取 1 家茶商、1～3 个同主体门店进行试点 |


本文第 7～10、14～15 章作为开发实现依据。“必须”表示接口或验收约束，“默认”表示首版直接采用的配置值；调整模型、数据库或协议版本时，要同时修改配置、契约和回归结果。示例中的虚构业务 ID 只用于说明数据格式。

开发阅读顺序：先看第 7.4 节确定依赖与模型，再按第 8.7～8.12 节实现 AI 流程、第 9.6 节建立数据表、第 10.5 节对接前端，最后按第 14.2、15.5 节交付和验收。

## 1. 项目定位与真实业务价值

### 1.1 一句话说明

云茶社帮助茶叶门店把分散的商品资料和导购经验整理成可追溯的知识库，让顾客在微信里完成选茶、预约试饮、购买及售后冲泡咨询，让店员减少重复解释，让店主看见客户需求和服务转化情况。

产品由顾客小程序、店员工作台和商家管理台共同组成。AI 的价值体现在具体任务中：理解顾客的模糊需求、整理商品资料、解释推荐依据、辅助售后排查，以及把经营数据转成可执行的服务建议。

### 1.2 谁使用、谁付费、谁获得收益

| 角色 | 主要工作 | 当前需要验证的问题 | 产品提供的结果 |
| --- | --- | --- | --- |
| 店主 | 上新、管理员工、维护老客、复盘经营 | 商品资料整理和客户回访是否占用大量时间 | 资料审核台、经营看板、服务任务及效果记录 |
| 店员 | 推荐茶品、安排试饮、回答售后问题 | 新店员是否难以掌握不同茶品特点 | 有出处的商品问答、可接手的导购记录、到店核销 |
| 顾客 | 按预算和口味选茶、学习冲泡、再次购买 | 是否难以比较相似茶品和判断冲泡方法 | 在售商品比较、试饮预约、针对已购茶品的指导 |
| 平台维护人员 | 部署、排障、知识版本管理 | 是否能以小团队长期维护 | 统一后台、调用监控、数据导出、可恢复部署 |

付费方以茶商为主；顾客使用基础选茶和售后服务免费。首版验证门店对“资料整理效率、导购接待效率、售后服务和回访管理”的付费意愿，暂不依赖广告、流量售卖或大规模交易抽佣。

### 1.3 三个优先落地任务

1. **商品上新更省事。** 店员拍摄包装、上传供应商表格或说明资料，系统提取名称、规格、产地声明和冲泡说明，生成待审核档案。店主确认后发布商品及知识条目。
2. **导购接待更有依据。** 顾客提出“预算 200 元、自己喝、不喜欢太苦”等需求，系统结合门店真实库存、价格与已审核资料给出候选茶品，说明差异，并衔接试饮预约或购买。
3. **成交后的服务有记录。** 顾客扫包装服务码查看已购茶品的冲泡说明，反馈“第一泡偏涩”，系统追问器具、投茶量和时间，给出调整建议；疑难问题交给店员，获授权的反馈用于改善后续推荐。

“原叶茶商品参数差异大、服务依赖经验、存在购后冲泡问题”是本项目的场景选择依据；这些问题的频率、影响和付费价值仍需访谈验证，不在材料中编造行业统计。

### 1.4 首版业务边界

- 支持固定规格包装商品销售、试饮预约、到店自提、售后咨询和基础库存台账。
- 散茶称重销售、复杂礼盒组合、跨店调拨、采购审批、物流配送属于后续扩展。
- AI 看图用于包装信息提取、商品候选匹配和外观描述；不据此承诺产区真伪、年份、等级或食品质量鉴定。
- 经营分析提供描述性结果和建议，库存预警首先使用明确规则，不宣称在少量试点数据上已经实现精准需求预测。
- 通用论坛降为可选内容模块，课程精简为与商品和售后任务相关的短知识卡、短视频。

## 2. 官网要求与评分对齐

### 2.1 规则依据

规则来源为[官方赛道详情页](https://www.boxuegu.com/matchTrack/detail/?id=10038)，并通过页面实际使用的[公开详情接口](https://gateway.boxuegu.com/portal-marketing/competition/track/detail?id=10038&includeDetail=true)核对动态正文。以下为项目对规则的归纳，方案细节为本项目设计。

官网将微信生态、AI 应用和具体业务价值共同纳入考察；同校团队规模为 1～3 名学生，指导教师不超过 2 名。页面列出的报名及省赛作品截止时间为 2026-11-18，国赛作品截止时间为 2026-12-27。本文以较早的省赛截止时间安排开发。

页面还同时出现“2027 年 1 月底发布评审意见”等时间表述，与所列国赛时间先后关系存在疑点；正式参赛前应向组委会确认具体赛段安排。不能因这处表述而推迟 11 月 18 日的材料准备。

### 2.2 按评分维度设计交付证据

以下权重为官网当前省赛、国赛评分表所列权重。验收目标为本项目自定，不等同于官方额外要求，也不预估或承诺获奖分数。[来源：官方评分标准](https://www.boxuegu.com/matchTrack/detail/?id=10038)

| 评分维度 | 权重 | 本项目的重点 | 可以检查的证据 |
| --- | --- | --- | --- |
| 技术实现 | 25% | 小程序与商家端共享真实业务数据；订单、预约、库存一致；身份和权限完整 | 真机演示、接口契约、并发与幂等测试、恢复演练、构建记录 |
| AI 能力融合 | 20% | 文档解析、多模态商品录入、RAG 导购、受限工具调用、购后服务 | 检索引用、工具调用轨迹、固定评测集、版本回归对比、失败处理录像 |
| 创新设计 | 20% | 把门店经验、在售商品和售后反馈连接起来，形成具体服务改进 | 旧版与新版对比、用户任务前后对比、推荐约束验证 |
| 场景落地与商业闭环 | 15% | 有实际门店、真实商品、可确认的服务或成交记录、合理收费方式 | 商户授权与访谈、试点记录、成本测算、付费意愿反馈 |
| 产品体验与用户增长设计 | 10% | 扫码进入具体服务，选茶后可行动，回访有授权，分享能归因 | 核心路径完成率、预约到店率、购后服务使用率、分享访问漏斗 |
| 完整性与材料质量 | 10% | 可体验、可安装、可复现，明确已有功能和未来计划 | 体验二维码、部署说明、演示视频、测试报告、历史迭代说明 |

### 2.3 七项必备材料的承接关系

官网要求文档覆盖项目说明、小程序与 AI 能力、创新点、技术实现、成果展示、历史说明和落地规划；提交附件使用 ZIP，建议不超过 300MB。[来源：官方提交要求](https://www.boxuegu.com/matchTrack/detail/?id=10038)

| 必备内容 | 本文对应章节 | 最终提交前需要补齐 |
| --- | --- | --- |
| 项目说明 | 1、4、5 | 商户和顾客实际需求确认记录 |
| 小程序与 AI 能力 | 6～10 | 已开通能力、实现状态、调用证据 |
| 创新点 | 11 | 真实任务对比及评测结果 |
| 技术实现 | 7～10、12～14 | 模块代码、接口契约、数据库迁移、部署配置 |
| 成果展示 | 15 | 真机截图、视频、测试原始结果 |
| 历史说明 | 3、14 | 版本编号、改造提交、功能差异 |
| 落地规划 | 16 | 上线凭证、试点反馈、成本与收费验证 |

## 3. 现有项目基础与改造判断

### 3.1 已确认的代码基础

本节依据当前本地代码及上一轮构建检查，不代表云端部署已经验证。查看源代码时不复制密钥或其他敏感配置到文档。

| 当前资产 | 代码依据 | 新版处理 |
| --- | --- | --- |
| 原生微信小程序页面 | [小程序页面配置](wechat-miniprogram/app.json) | 复用可用组件与交互经验，重新组织顾客与店员路径 |
| 模型对话、图像调用、画像生成 | [AI 云函数](wechat-miniprogram/cloudfunctions/aiChat/index.js)、[识别云函数](wechat-miniprogram/cloudfunctions/recognizeTea/index.js) | 提炼模型适配层；增加资料来源、输出结构、超时和调用审计 |
| 茶柜与品鉴记录 | [云数据库访问层](wechat-miniprogram/utils/cloudDB.js) | 改造为顾客已购茶品与售后反馈；保留个人录入和商户关联的区别 |
| 偏好记忆 | AI 云函数中的规则提取及画像逻辑 | 增加证据、否定识别、用户纠正和删除；不直接当成完整 RAG 系统 |
| Spring Boot 后端 | [后端依赖声明](backend/pom.xml) | 保留 Java 技术基础，重建统一业务服务与鉴权 |
| Vue Web 项目 | [现有路由](frontend/src/router/index.ts) | 当前主要是用户侧页面；商家工作台需要重新设计，不能视为现成完整后台 |
| 课程及论坛 | [课程接口](wechat-miniprogram/api/teaRoom.js)等 | 只迁移有来源授权、与商品服务相关的内容；Mock 与真实内容分开 |
| 旧参赛材料 | [原作品说明](中国大学生计算机设计大赛_作品文档.txt) | 作为历史材料归档，重新验证性能与功能声明 |

### 3.2 第一阶段需要完成的工程整顿

1. 处理源代码中已发现的明文模型密钥：撤销旧密钥、替换环境配置，并检查历史代码及旧交付包。密钥撤销需要实际服务商账号操作，不能用“已删除当前文件中的字符串”替代。
2. 对小程序直接访问云数据库、云函数接口、Java 后端三条路径进行数据清点，确定唯一业务写入入口。
3. 修复或隔离旧 Web 项目的构建问题，添加可复现的依赖锁定和 Maven Wrapper。
4. 重建管理员鉴权。旧管理接口的权限待办及客户端密码比较逻辑不能带入新版。
5. 为核心用例建立自动化测试。此前未在仓库发现测试用例文件；旧材料中的并发量、响应时间等必须有重新执行的结果支持。
6. 在任何搬迁前保留当前未提交修改；旧参赛目录与主开发目录分别归档，避免误把旧副本当成新版。

### 3.3 历史迭代的表达方式

新版应明确声明“基于 AI 云茶社迭代”。改造重点是服务对象、业务链路、数据体系和 AI 作用发生变化：从个人茶文化工具扩展为商户可以维护和验证的门店服务系统。

不得把更换名称和配色写成主要技术创新，也不得把第三方通用模型描述为自训练的茶叶鉴定模型。

## 4. 业务流程与系统角色

### 4.1 全流程

```mermaid
flowchart LR
    A[商户资料与包装图片] --> B[OCR和字段提取]
    B --> C[店员校对与店主审核]
    C --> D[商品档案和已发布知识库]
    E[货架码或分享卡] --> F[顾客选茶咨询]
    D --> F
    G[实时价格与库存] --> F
    F --> H[候选商品和推荐依据]
    H --> I[试饮预约或购买]
    I --> J[到店核销与成交确认]
    J --> K[已购茶品和冲泡服务]
    K --> L[反馈与人工接手]
    L --> M[授权偏好与门店服务复盘]
    M --> F
```

流程中的经营数据来自服务和交易事件。没有完成的预约、未支付订单、模拟数据不能进入真实成交统计。

### 4.2 角色与权限

| 角色 | 允许的工作 | 必须限制的内容 |
| --- | --- | --- |
| 访客 | 查看公开商品、门店信息和基础知识 | 不能访问客户资料、订单或内部资料 |
| 顾客 | 管理自己的预约、订单、茶柜、反馈与授权 | 不能读取其他顾客数据；不能自行确认已付款 |
| 店员 | 本门店接待、预约核销、商品资料草稿、服务工单 | 不能设置全店管理员、批量导出顾客信息或更改收款配置 |
| 店主 | 本商户商品发布、库存调整、员工权限、经营统计、营销审核 | 不能访问其他商户数据 |
| 平台维护人员 | 经授权排障、维护公共知识与版本 | 默认不能浏览商户客户明细；特殊访问需记录原因和审计 |

顾客与店员角色可以属于同一平台账号，但使用不同业务权限。平台用户、商户会员、员工身份分开建模；“已登录”不等于“有商家权限”。

### 4.3 一条完整示例

以下为用例，不是实际试点记录：顾客从门店货架码进入，表达“买给自己、预算 200 元、茶味淡一点、只有玻璃杯”。系统先确认预算对应单份商品还是总金额，再查询当前门店的可售 SKU 和经过审核的口味说明，返回最多三款候选。

顾客查看价格、规格和推荐依据后预约试饮。店员看到需求摘要与预约信息，准备对应茶样。到店核销后，顾客购买其中一款；付款经服务端确认后，个人茶柜出现该商品的服务卡。顾客回家反馈口感偏涩，系统根据使用参数给出调整建议；若用户同意保留偏好，下一次推荐会优先考虑这一反馈。

店主最终看到的是“咨询人数、有效预约、到店人数、确认成交、购后咨询与问题类型”，而不是只有聊天次数。

## 5. 产品功能范围与优先级

### 5.1 阶段定义

- **P0：试点必需。** 形成商品资料、导购、预约或成交、购后服务的完整路径。
- **P1：核心路径稳定后的增强。** 扩展输入方式、运营效率和试点评估。
- **P2：后续版本。** 需要更多数据、商户或运维能力才有收益。
- **条件项：外部能力有前置条件。** 只有完成主体资质、平台开通及实际验证后，才能标记为已实现。

### 5.2 功能划分

| 模块 | P0 必需内容 | P1 增强内容 | P2 或暂缓内容 |
| --- | --- | --- | --- |
| 商品与知识 | SKU、规格、批次基础信息、包装 OCR、资料审核、知识发布 | 批量文件导入、批次差异提醒、资料冲突定位 | 自动对接多个供应商系统 |
| AI 导购 | 需求补全、在售候选过滤、带来源解释、人工接手 | 语音选茶、同类商品细致比较 | 跨平台比价、自动鉴真 |
| 到店服务 | 门店选择、试饮时段、容量限制、核销、取消 | 主题品鉴活动、预约候补 | 跨门店资源调度 |
| 交易和库存 | 固定规格商品、预占、确认、取消、基础售后 | 优惠券、积分账本、补货建议 | 散茶称重、复杂 ERP、平台分账 |
| 购后服务 | 已购茶品卡、冲泡指导、反馈、工单 | 授权回访、短视频知识卡、可解释画像 | 无授权的自动营销 |
| 商家管理 | 商品审核、门店员工、服务看板、经营漏斗 | 经营问答、活动草稿、MCP 只读工具、A/B 实验 | 自由执行 SQL、自动定价和采购 |

### 5.3 页面结构

顾客小程序建议使用“门店、选茶、我的茶柜、我的”四个主入口。门店页包含商品与预约；选茶页先展示可点击的需求选项，再允许自由输入；我的茶柜承载购后服务；我的集中展示订单、预约、会员和隐私设置。

店员移动工作台按角色进入，突出“今日预约、待处理咨询、核销、扫码录入商品”。Web 商家管理台使用“商品资料、知识审核、订单库存、到店服务、客户服务、经营分析、系统设置”的结构。高级技术名词放在开发及审计界面，顾客界面使用“推荐依据”“咨询店员”“开始冲泡”等动作表达。

## 6. 官网建议技术的业务落点

本节将官网五类建议逐项映射到实际任务。建议清单并不是必须全部使用的技术栈；每项完成状态应由第 15 节证据认定。官方能力类别及评分依据见[赛道详情](https://www.boxuegu.com/matchTrack/detail/?id=10038)。

### 6.1 微信生态基础

| 能力 | 业务使用方式 | 实现与验收 | 优先级 |
| --- | --- | --- | --- |
| 微信小程序 | 货架扫码、选茶、预约、茶柜和售后 | 真机完成一条完整服务路径 | P0 |
| 微信云开发 | 云托管部署后端，云存储保存审核资料和商品媒体 | 可以从版本号追溯部署，文件访问受业务权限控制 | P0 |
| 登录授权 | 下单、预约和保存偏好时建立用户身份 | 服务端校验登录凭证；昵称、头像、手机号按场景单独处理 | P0 |
| 支付 | 已选择商品后完成真实购买 | 预支付、回调验签、主动查单、关单及退款验证 | P0 条件项 |
| 订阅消息 | 用户主动订阅预约状态、到店提醒或订单通知 | 使用获准模板；保存授权结果、发送记录和失败原因 | P0 条件项 |
| 分享 | 分享商品比较卡、品鉴活动和公开冲泡卡 | 链接可回到原服务；不泄露客户私有画像 | P0 |
| 二维码触达 | 货架、包装、门店及活动码承接具体服务 | 短场景码解析到商户、门店和商品，失效码有提示 | P0 |

### 6.2 业务能力

| 能力 | 业务使用方式 | 实现与验收 | 优先级 |
| --- | --- | --- | --- |
| 地图 | 预约后查看门店位置并打开导航 | 使用商户审核过的坐标，避免导航到错误门店 | P0 |
| 位置 | 用户主动查找附近门店 | 拒绝授权时仍可手动选店；单店试点不强求定位 | P1 条件项 |
| 文件处理 | 导入商品表、供应商说明和冲泡资料 | 文件校验、预览、字段映射、重复检测、导入结果报告 | P0 简版，P1 批量 |
| 音视频 | 顾客语音描述需求；播放门店审核的短冲泡视频 | 转写可修改，视频可正常播放；先验证确有使用需求 | P1 |
| OCR | 包装字段识别与商品资料辅助录入 | 显示原图及提取字段；不能未经审核发布 | P0 |
| 客服消息 | AI 无法处理时转给店员 | 应用内工单为基础；微信客服能力开通后接入合规入口 | P0 工单，P1 条件接入 |
| 内容安全 | 上传图片、公开反馈和营销草稿审核 | 不合格内容阻止公开；人工复核有记录 | P0 |
| 数据分析 | 咨询、预约、到店、成交和购后服务漏斗 | 服务端成交事件与订单可对账；测试数据剔除 | P0 |

### 6.3 AI 能力融合

| 能力 | 业务使用方式 | 实现与验收 | 优先级 |
| --- | --- | --- | --- |
| 大模型接口 | 理解需求、生成说明和服务摘要 | 模型适配、结构校验、超时、费用记录 | P0 |
| RAG | 回答门店商品、冲泡和售后知识问题 | 引用已审核文档版本；无证据时追问或转人工 | P0 |
| Agent | 导购按需调用商品、库存、知识和时段工具 | 保留工具轨迹；动作限制在当前身份权限内 | P0 |
| AI 工作流 | 商品资料入库、购后问题处理、服务复盘 | 每个阶段可追踪、失败可重试、发布需审核 | P0 |
| 智能问答 | 回答真实门店商品与服务问题 | 事实来自文档或业务接口，价格不来自模型记忆 | P0 |
| 生成式内容 | 生成导购说明、售后卡片及活动文案草稿 | 只使用可证明的商品信息；营销内容由商户确认 | P0 说明，P1 活动 |
| 语音识别 | 转写顾客需求、店员口述商品信息 | 用户确认识别文字；处理同音茶名和金额 | P1 |
| 图像识别 | 包装匹配、茶具类型与可见外观描述 | 低置信度要求补拍或手选；不输出鉴真结论 | P0 包装，P1 器具 |

### 6.4 增长与运营

| 能力 | 业务使用方式 | 实现与验收 | 优先级 |
| --- | --- | --- | --- |
| 私域触达 | 获授权的到店提醒、售后服务及回访任务 | 记录来源与授权；营销任务先给店员审核 | P0 服务，P1 回访 |
| 活动运营 | 门店小规模品鉴会预约、到场和反馈 | 限制名额、避免重复报名、形成到场统计 | P1 |
| 会员体系 | 商户会员身份、服务历史、积分与权益 | 服务记录 P0；积分只基于可验证业务事件发放并可冲销 | P0/P1 |
| 社交传播 | 公开商品卡、冲泡体验卡和品鉴邀请 | 分享内容可审核，来源可归因 | P0 |
| 裂变设计 | 老客自愿邀请朋友参与品鉴 | 不强制分享、不给好评或拉人头设置前置门槛；先验证自然传播 | P1 |
| 留存机制 | 已购茶品服务、反馈后的方案调整、预约回访 | 按真实观察周期计算服务复访和复购，说明样本限制 | P0 |

### 6.5 工程与工具

| 能力 | 业务使用方式 | 实现与验收 | 优先级 |
| --- | --- | --- | --- |
| MCP | 将经营汇总和库存查询供受信任的商家 AI 工作台调用 | 有实际客户端调用记录、权限校验、输出结构与审计 | P1 |
| 接口联调 | 顾客端、店员端、商家端共用接口契约 | OpenAPI、错误码、集成用例与版本变更记录 | P0 |
| 日志监控 | 定位订单、通知、AI 与文档处理失败 | 请求追踪、费用和失败率看板，不记录明文敏感信息 | P0 |
| A/B 测试 | 比较导购卡片和需求采集方式 | 先验证随机分组、事件记录和停止条件；样本不足不宣称显著提升 | P1 |
| AI 辅助开发 | 辅助接口草稿、测试用例和重构审查 | 人工审查及测试结果可追溯；不把生成代码量当产品收益 | P0 |
| 自动化测试 | 验证预约容量、订单一致性、隔离及 AI 约束 | CI 结果、固定回归集、支付与重复事件测试 | P0 |

## 7. 总体架构与技术选型

### 7.1 采用模块化单体

首版采用“原生小程序 + Vue 商家端 + Spring Boot 统一业务服务 + PostgreSQL/pgvector + 对象存储”。后端部署在云开发云托管，复用现有 Java 能力和微信生态。AI 编排先作为后端模块实现，文档处理用后台任务执行。

此处选择统一业务服务，是因为产业服务引入订单、库存、商户权限和审计，需要同一套规则维护业务状态。旧小程序对云数据库的直接业务读写将逐步退出；不长期维护两套订单或库存事实。

云托管提供服务及版本管理等部署能力，可用于承载容器化后端。[腾讯云云托管文档](https://cloud.tencent.com/document/product/876/46901)

```mermaid
flowchart TB
    C[顾客微信小程序] --> API[统一 HTTPS API]
    S[店员移动工作台] --> API
    W[Vue 商家管理台] --> API
    API --> AUTH[身份 权限 租户上下文 限流]
    AUTH --> BIZ[商品 预约 订单 库存 客户服务]
    AUTH --> AI[AI 编排与工具注册表]
    AI --> BIZ
    AI --> RET[检索与知识发布模块]
    AI --> MODEL[模型适配器]
    BIZ --> DB[(PostgreSQL 业务数据)]
    RET --> DB
    RET --> VEC[(同库 pgvector 知识向量)]
    BIZ --> JOB[事务事件与后台任务]
    JOB --> FILE[云存储及文件解析]
    JOB --> WX[微信通知与支付对账]
    AI --> OBS[追踪 评测与费用记录]
    BIZ --> OBS
    MCP[受限 MCP 接口 P1] --> AUTH
```

### 7.2 组件职责与取舍

| 层次 | 选型 | 职责与选择理由 |
| --- | --- | --- |
| 顾客及店员端 | 原生微信小程序，逐步统一 TypeScript 与公共组件 | 沿用现有生态，直接承接扫码、预约、消息和支付 |
| 商家 Web | Vue 3 + TypeScript | 面向商品审核、表格维护和经营看板重新设计 |
| 业务服务 | Java 21 + Spring Boot 3.5.16 + Spring Security | 固定首版依赖基线，集中处理事务、权限和业务校验 |
| 主数据库 | PostgreSQL 17 + Flyway + Spring JDBC | SQL 明确表达租户、版本和库存约束，迁移文件管理结构 |
| 知识向量 | pgvector 0.8 系列，vector(1024) | 首版租户过滤后精确检索；业务与向量共库 |
| 文件与媒体 | 云开发云存储或统一对象存储适配器 | 原图、原始资料、审核附件及视频统一权限管理 |
| AI 接入 | Spring AI 1.1.8 + 百炼千问模型 + 腾讯 OCR/ASR | 第 7.4 节锁定模型、协议、输入输出和替换条件 |
| 后台任务 | 数据库任务表 + Worker | 首版处理文档入库、通知、重试和对账；状态可持久化 |
| 身份与权限 | 微信登录交换 + 自有短期会话 + 角色及资源校验 | 顾客、店员、店主共享认证基础，权限独立 |
| 持续集成 | 前端构建、Java 测试、契约及关键端到端测试 | 确保提交可复现；配置文件只包含占位示例 |

pgvector 提供向量相似检索；具体索引、维度和过滤策略需要以实际数据测试。[pgvector 官方仓库](https://github.com/pgvector/pgvector)

PostgreSQL 是本次新业务模型的确定选型，需要迁移旧 MySQL/H2 或云数据库数据。开发环境与集成测试统一使用 PostgreSQL 17 和 pgvector，禁止用 H2 测试替代向量、JSONB、锁和行级权限测试。部署前验证云数据库扩展支持；不支持时调整 PostgreSQL 部署方式，数据库类型变更另立架构决策，不由各模块自行选择。

首版不额外引入微服务集群、独立消息中间件或 Redis。分布式限额、幂等和任务领取先由数据库保障；只有压测或业务规模说明有必要时，才拆分组件。

### 7.3 模块目录与实现职责

```text
CloudTea/
  wechat-miniprogram/          顾客及店员端
  merchant-web/               新商家工作台
  backend/
    identity/                登录、角色、租户与员工身份
    catalog/                 商品、SKU、批次和资料
    knowledge/               文档审核、检索及知识版本
    assistant/               模型适配、编排、工具与记忆
    booking/                 预约、容量、到店核销
    commerce/                订单、支付、退款和库存
    service/                 冲泡服务、反馈与工单
    operations/              会员、活动、经营指标
    integration/             微信、文件存储及受限 MCP
    jobs/                    事件投递、重试和对账
  contracts/                 OpenAPI、输入输出 Schema
  evaluations/               脱敏评测集和结果
  docs/                      部署、运营和交付材料
```

以上是目标结构，不表示已经创建。后端实际包根固定为 com.cloudtea，各业务目录对应同名 Java 包。旧 frontend 和“复刻”目录先归档定位，确认可用资产后再迁移。

### 7.4 AI 技术选型与依赖基线

首版使用 Java 内的受控状态机实现 Agent；Spring AI 提供模型消息、工具描述与客户端适配，项目自己的 Orchestrator 负责步骤、权限、预算和持久化。文档入库由同一代码库的 Worker 执行。无需为了 AI 另开 Python 服务或再引入一套工作流平台。

| 能力 | 确定选型 | 程序接入与基线 |
| --- | --- | --- |
| Java AI 框架 | Spring AI BOM 1.1.8 | 与 Spring Boot 3.5.16、Java 21 组合；使用 1.1.8 标签文档，不混用 2.x 示例 |
| 文本与视觉 | 阿里云百炼 qwen3.6-plus-2026-04-02 | 同一个固定快照用于需求解析、带证据回答、包装辅助理解；默认非思考模式 |
| 向量模型 | 百炼 text-embedding-v4 | 显式 dimensions=1024；查询和知识使用同一模型及预处理版本 |
| 重排序 | 百炼 qwen3-rerank | 初召回融合后最多输入 20 段，返回 6 段；通过独立 REST 适配器接入 |
| 包装 OCR | 腾讯云 GeneralAccurateOCR | 腾讯云 Java SDK；保留文字和位置框，之后再调用千问做字段归一化 |
| 语音识别 P1 | 腾讯云 SentenceRecognition，16k_zh | 处理用户主动上传的短语音；小程序默认录制单声道 16kHz MP3，最长 60 秒 |
| PDF/Office 解析 | PDFBox 3.x、Apache POI 5.x | PDF 按页取文本；扫描页转图后 OCR；DOCX 按段落，XLSX 按表头和行读取 |
| JSON 校验 | Jackson + Jakarta Validation；工具参数用 networknt JSON Schema Validator | 服务端严格校验类型、枚举、长度、未知字段；不能依赖模型“保证 JSON” |
| AI 数据访问 | Spring JDBC 的 NamedParameterJdbcTemplate / JdbcClient | 自定义带租户和版本过滤的 SQL；不使用默认无权限 VectorStore 查询 |
| 追踪及测试 | Actuator/Micrometer、JUnit 5、Testcontainers、WireMock | PostgreSQL 真实集成测试，供应商响应桩用于错误场景，真人模型小集单独执行 |
| MCP P1 | Spring AI 1.1.8 的 MCP WebMVC Server Starter | 默认 Streamable HTTP，由自有工具适配器连接现有业务服务 |

Spring AI 1.1.8 的官方标签说明支持 Boot 3.4/3.5；此处选择 3.5.16，避免将现有 Boot 3.2 直接与 AI 依赖混装。版本号已核对发行记录，但该组合在本仓库的实际构建仍属于开发交付门槛。[Spring AI 1.1.8 基线](https://github.com/spring-projects/spring-ai/blob/v1.1.8/spring-ai-docs/src/main/antora/modules/ROOT/pages/getting-started.adoc)、[Boot 3.5 文档](https://docs.spring.io/spring-boot/3.5/documentation.html)

模型采用具有固定 ID 的已发布快照作为基线，便于复现；不宣称它是最新或效果最好的模型。千问的能力以官方模型页及账号区域开通结果为准。[千问 3.6 Plus](https://help.aliyun.com/zh/model-studio/qwen3-6-plus)、[向量与重排](https://help.aliyun.com/zh/model-studio/embedding-rerank-model)

**Maven 配置要求：**

- parent 使用 org.springframework.boot:spring-boot-starter-parent:3.5.16，导入 org.springframework.ai:spring-ai-bom:1.1.8。
- 添加 spring-ai-openai（用于百炼兼容协议，不调用 OpenAI 平台）、spring-boot-starter-web、spring-boot-starter-validation、spring-boot-starter-jdbc、spring-boot-starter-security、spring-boot-starter-actuator、postgresql、flyway-core、flyway-database-postgresql。
- MCP 阶段再增加 spring-ai-starter-mcp-server-webmvc；不要在 P0 自动公开所有工具。
- AI 与知识模块不使用旧 MyBatis-Plus Mapper；迁移期遗留模块可以保留其依赖，但不得写入新版 AI 表。
- PDFBox、POI、腾讯云 SDK、Schema 校验器等非 BOM 管理依赖，由 AI-01 任务选定兼容补丁并固定在 dependencyManagement；提交依赖树和版本清单，不允许各开发人员随意使用 LATEST 或 SNAPSHOT。

**模型适配要求：**

1. Chat 使用 Spring AI OpenAiChatModel 手动建 Bean，设置 provider 的兼容 API 地址。配置中的兼容根地址以 /compatible-mode/v1 结束，代码将主机部分传给 baseUrl、将完整相对路径设为 completionsPath，确保最终请求为 /compatible-mode/v1/chat/completions，避免重复拼接 /v1。
2. 开启工具描述时，设置 internalToolExecutionEnabled(false)，由本项目逐轮处理 tool_calls；禁用框架内部无限制循环。该配置针对 Spring AI 1.1.8，不直接套用 2.x 写法。
3. enable_thinking=false 必须出现在供应商收到的 JSON 顶层。适配层使用该版本的扩展参数能力，并通过 WireMock 检查最终报文；若出现嵌套 extra_body，修正序列化而非直接上线。
4. 最终结构化生成与工具选择分成不同调用：选工具时使用 tools；输出答案时 tools 为空并指定 JSON 模式。JSON Schema 与业务事实校验在本地执行，不能假设所有模型都支持同样的 strict 模式。
5. Embedding 使用自有 DashScopeEmbeddingGateway 调兼容 embeddings 接口，显式传 dimensions；重排使用 DashScopeRerankGateway 调原生接口。两个网关对外返回项目 DTO，不把供应商响应类型泄漏到业务模块。
6. 上线前用有权使用的服务账号做文本、工具、JSON、视觉、Embedding、重排六项冒烟。账号不支持某模型时通过 ADR 更换并回归；不得偷偷降级后仍在报告中记录原模型。

工具参数、视觉输入和扩展字段根据[百炼兼容 Chat API](https://help.aliyun.com/zh/model-studio/qwen-api-via-openai-chat-completions)适配；重排根据[百炼 Rerank API](https://help.aliyun.com/zh/model-studio/rerank)适配。OCR 与短语音分别依据[腾讯高精度 OCR](https://cloud.tencent.com/document/api/866/34937)和[一句话识别](https://cloud.tencent.com/document/product/1093/35646)。

### 7.5 Java 模块边界与接口

| 包/核心类 | 责任 | 输入 → 输出 |
| --- | --- | --- |
| assistant.api.AssistantRunController | 认证后的任务创建、查询、取消 | AssistantRunRequest → RunAccepted/RunView |
| assistant.application.AssistantOrchestrator | 状态机、调用额度、步骤恢复、结果提交 | runId → 持久化的运行结果 |
| assistant.provider.ChatGateway | 封装模型消息及工具调用请求 | ModelTurn → ModelTurnResult |
| knowledge.application.KnowledgeIngestService | 解析、切块、审核后索引构建及发布 | documentVersionId → IndexBuildResult |
| knowledge.application.RetrievalService | 权限过滤、混合召回、重排、证据生成 | RetrievalQuery + ExecutionContext → EvidenceBundle |
| assistant.tools.ToolRegistry / ToolExecutor | 工具白名单、Schema、权限和审计 | ToolCall + ExecutionContext → ToolResult |
| assistant.validation.AnswerValidator | 引用、候选 ID、金额及动作检查 | ModelAnswer + EvidenceBundle → ValidatedAnswer |
| assistant.memory.PreferenceService | 候选记忆、更正、授权及检索 | 用户事件 → PreferenceCandidate/ActivePreference |
| assistant.policy.RunBudgetService | 商户配额、运行 deadline 和费用预占 | ExecutionContext + RunPolicy → BudgetReservation |
| assistant.audit.AiRunRepository | 运行、步骤、用量与错误留档 | DTO ↔ PostgreSQL |
| integration.ocr / integration.asr | OCR、语音服务适配 | 私有文件引用 → 可校对文本 |
| jobs.AiWorker | 领取持久化任务、续租、重试 | QUEUED 任务 → 执行或失败队列 |

ExecutionContext 为不可变对象，包含 tenantId、storeScope、actorId、roles、conversationOwnerId、permissions、deadlineAt、traceId，由服务端生成。异步任务只能保存身份标识和授权版本，Worker 执行前重新查询角色、商户状态及资源归属；禁止仅依赖请求线程里的 ThreadLocal。

项目域接口约定如下，具体供应商实现不得修改这些语义：

~~~java
public interface ChatGateway {
    ModelTurnResult complete(ModelTurn turn, ExecutionContext context);
}
public interface RetrievalService {
    EvidenceBundle retrieve(RetrievalQuery query, ExecutionContext context);
}
public interface ToolExecutor {
    ToolResult execute(ToolCall call, ExecutionContext context);
}
public interface AnswerValidator {
    ValidatedAnswer validate(ModelAnswer answer, EvidenceBundle evidence,
                             ExecutionContext context);
}
~~~

上述为待实现的项目接口，ModelTurn 等 DTO 按第 8、10 节定义；不把这段声明当作已存在的 Spring AI API。

## 8. 关键业务与 AI 设计

### 8.1 商品资料辅助入库

输入包括包装图片、商户授权的商品表和供应商资料。处理步骤为“上传校验 → OCR/文本解析 → 字段提取 → 相似商品提示 → 人工校对 → 审核通过 → 索引准备 → 原子发布”。

每个提取字段保存原始片段或图片位置、提取方法、模型版本、审核人和审核时间。系统应区分“包装声明的产地”和“平台已核验的产地”；没有检验依据时只能展示来源声明。

自动提取名称、规格、茶类等候选字段；价格、库存、保质期、功效和认证信息必须按字段规则核对，不能由模型补齐。无法读取的字段保持空值并进入待补充列表。展示置信提示时注明其来源，不把模型自报的 confidence 当成已校准的正确概率。

重复文件使用内容哈希检测；文件导入用任务编号记录逐条成功与失败。文档状态为“草稿、待审核、已发布、已失效”，只有已发布版本可以进入顾客问答。

### 8.2 RAG 知识库

知识分成三个有明确权限的范围：平台审核的公共茶知识、商户对顾客公开的商品与服务知识、仅店员可见的内部培训资料。顾客查询只检索前两类，并限制在当前商户可公开的内容范围。

每个知识片段的检索视图包含 document_id、version、scope_id、tenant_id、visibility、product_id、batch_id、source_title、page_or_section、published_at 和有效状态；scope、文档、版本及块在存储层按第 9.6 节拆表关联。公共知识通过明确的公共范围发布，不通过“缺少租户字段”隐式放行。

检索流程：

1. 提取茶名、商品、用途和待澄清条件；查询改写不得改变预算、禁选项等硬约束。
2. 从已授权资料范围内同时进行关键词与向量召回。中文关键词初期使用茶名词表、同义词和参数化匹配，评测后再决定是否引入分词索引。
3. 对候选做去重、版本过滤和必要的重排，再给模型提供可引用片段。
4. 当前售价、可售库存、营业时间和预约余量通过业务工具实时读取。
5. 输出包含引用编号和可查看来源；无足够证据时说明无法确定，追问或交给店员。

初期知识量较小时，优先测试在租户及可见性过滤后的精确向量检索，降低近似索引造成候选漏召回的复杂度。需要近似索引时，单独测试过滤后的召回率与数据隔离。

资料更新后产生新版本，发布事务中切换有效版本；索引未完成时保留旧的已发布版本或提示资料更新中。撤回敏感资料时，检索立即排除对应文档；缓存键必须包含租户、可见性及知识版本。

### 8.3 有库存约束的导购 Agent

Agent 负责在有限工具内选择查询顺序、补问缺失条件和解释结果。业务约束由程序执行，不交给模型自由决定。

| 工具 | 输入概要 | 输出概要 | 权限及限制 |
| --- | --- | --- | --- |
| search_products | 预算、口味、规格、用途 | 当前门店可售候选 | 仅公开商品；预算单位必须明确 |
| get_product_facts | SKU 标识 | 当前价格、规格、批次与更新时间 | 价格和库存来自主库 |
| retrieve_knowledge | 问题、商品范围 | 证据片段与引用信息 | 按调用者可见范围检索 |
| get_booking_slots | 门店、日期 | 可预约时段与剩余名额 | 查询不代表已经占位 |
| get_my_preferences | 用户会话 | 已授权、可解释的偏好 | 只读取本人数据 |
| prepare_booking | 时段、人数 | 待确认预约草稿 | 顾客确认后由业务接口提交 |
| prepare_order | SKU、数量 | 服务端报价草稿和有效期 | 不自动付款；提交时重新检查 |
| create_service_draft | 问题摘要、关联对象 | 待确认工单 | 用户确认后提交给店员 |

租户、当前用户和角色由服务端上下文注入，模型提供的同名字段不得覆盖。每轮设置工具调用次数、总时长和费用上限；初始可配置为最多 5 次工具调用、20 秒交互任务预算，超过后返回已有可靠结果或交由人工处理，最终值由真机测试调整。

预算、在售状态、门店范围、禁选项属于硬过滤。口味匹配、用途和经过用户确认的历史反馈用于排序；候选不足时明确说明，不擅自推荐超预算或无货商品。商品缺货后可以给出替代选项，但需要说明变更原因。

返回结构至少包括商品 ID、理由、当前价格与时间戳、引用、待确认项和可执行动作。客户端渲染结构化卡片，不直接执行模型生成的 URL、代码或动作名称。

### 8.4 购后冲泡与问题处理工作流

顾客从已购茶品或公开包装服务码进入，系统先确定商品和可能的批次，再收集器具、容量、投茶量、温度、时长和口感描述。根据已审核说明生成可操作的冲泡步骤，并把缺失条件展示为待补充项。

反馈“偏涩”时，系统优先核对投茶量、时间和水温；建议一次调整少量变量，记录方案版本和用户反馈。泡茶计时以开始时间与当前时间计算，不仅依赖前台定时器，避免小程序切后台后显示错误。

出现疑似霉变、异味、投诉或需要专业鉴定的问题时，停止输出肯定性的质量结论，提供店员接手入口。退款、退货、赔付由业务流程和商户处理，不由模型直接承诺。

语音转写和茶具识别为 P1 输入增强。没有图片或拒绝录音的顾客应能通过文字和选项完成相同业务。

### 8.5 可纠正的客户记忆

记忆条目保存类型、值、来源事件、适用商户范围、时间、用户确认状态和有效状态。例如“不喜欢明显苦味”必须关联原始反馈；“送朋友的红茶”不能自动推断为顾客自己的长期偏好。

冲突处理规则为：用户明确修正优先于模型推断，近期确认优先于较早推断，否定表达必须专门识别。用户可以查看、更正、关闭或删除偏好；商户之间不共享顾客画像。模型供应商所需输入只包含完成当前任务必要的信息。

先用结构化偏好和可追溯事实完成个性化。原项目“茶人格”可以保留为可选趣味展示，但不能代替真实口味记录，也不作为心理或健康判断。

### 8.6 商家经营助手

经营看板先通过确定性查询计算咨询、预约、到店、成交、库存周转及售后问题。AI 只负责解释数值、提问和生成行动草稿，必须标注时间范围、过滤条件及原始指标。

例如店主询问“这周哪些商品咨询多但预约少”，系统调用汇总工具给出商品列表，说明样本量与相关性，再建议检查价格说明、缺货情况或试饮时段。不能仅凭相关性断言某因素导致销售下降。

库存预警初期采用安全库存和近期实际销售速度。没有历史数据时由店主设置阈值；样本不充分则显示“资料不足”，不输出伪精确补货量。采购、调价、群发营销均由店主决定。

### 8.7 文档处理与知识发布算法

**文件限制是本项目首版的限制，而非供应商能力上限：** 单张 JPEG/PNG 最多 8MB、最长边 4096 像素；PDF/DOCX 最多 20MB、100 页；表格最多 1000 条业务记录。格式、MIME 和实际文件头一致才允许处理。超限文件提示拆分，不能把整份未知文件直接塞进模型。

处理状态固定为 RECEIVED → PARSING → EXTRACTED → REVIEW_REQUIRED → APPROVED → INDEXING → READY → PUBLISHED；任一步失败进入 FAILED，重试从最近成功步骤继续。已发布文档修改时创建新版本，不能就地覆盖历史内容。

1. **解析。** PDFBox 每页提取文字并保留页码；文字不足 20 个有效字符的页按扫描页处理，渲染后走 OCR。DOCX 保留段落索引与标题层级；XLSX 先识别表头，再逐行映射。表格读取文本格式单元格，条码、批次号等保留前导零；禁用执行宏和外部公式。
2. **字段提取。** 将 OCR 结果以字段证据数组传给模型，输出 name、teaType、netWeightGrams、originClaim、batchCode、brewGuide 候选。每个字段都必须有 sourceRefs 或为 null；Schema 外字段直接拒绝。
3. **校对。** 商家 UI 左侧展示原图/原页，右侧展示候选值。保存用户更正为新 revision；价格和库存通过业务表单单独维护，不从模型输出自动落库。
4. **切块。** 先按标题和段落分段，目标 600 个 Unicode 字符，上限 900，相邻块重叠 100；同一商品表格行尽量完整，不能把两个 SKU 拼成一条事实。超长表格行按字段组拆分并重复商品标识。保存 heading_path、page_no、char_start、char_end、content_hash。
5. **向量化。** 输入拼接“文档标题 + 小节标题 + 正文”，版本号固定为 preprocess-v1；按最多 10 块一批调用 Embedding，批次总量还须满足实际接口限制。校验返回数量、索引对应、1024 维、全部有限数值且非零，再归一化为单位向量。成功块可断点续传。
6. **索引准备。** 先生成完整的不可变检索版本，验证全部块可检索和对应内容已审核；此时对顾客仍不可见。
7. **原子发布。** 单事务更新 document.active_version_id 与知识范围的 kb_revision，写入 outbox；查询只连 active_version_id。索引失败不切换当前发布版本。撤回文档立即清空 active_version_id 并递增 kb_revision，清理索引可以异步执行。

发布指针与知识块必须属于同一 scope_id、document_id；通过复合外键及发布服务校验。知识构建使用专用最小权限写入身份，在线检索身份不能发布文档。

**视觉辅助的调用条件：** OCR 结果存在无法确定的版面归属、商标/茶名冲突或商品候选匹配歧义时，再向视觉模型提交经处理的包装图与 OCR 文本；正常清晰文本不重复调用视觉。每个文件最多选择 2 张有歧义的图页，返回 candidateProductIds、可见特征、sourceRefs 和待确认项；候选必须来自当前商户商品集，最终绑定 SKU 由店员确认。图片从已授权私有文件读取并按供应商支持的 image_url/data 格式发送，禁止接受模型或用户指定的任意远程 URL。视觉判断不补写产地真伪、茶叶等级或质量结论。

提取结果示例：

~~~json
{
  "schemaVersion": "product-extraction.v1",
  "sourceFileId": "file_demo_01",
  "fields": {
    "name": {"value": "示例红茶", "sourceRefs": ["page-1:block-3"], "status": "REVIEW_REQUIRED"},
    "netWeightGrams": {"value": 100, "sourceRefs": ["page-1:block-8"], "status": "REVIEW_REQUIRED"},
    "originClaim": {"value": null, "sourceRefs": [], "status": "MISSING"}
  },
  "warnings": ["请核对包装净含量与销售规格"]
}
~~~

### 8.8 混合检索、证据与答案生成

**首版检索参数固定如下，调参变更须记录 retrieval_policy_version：**

| 项目 | 默认值/行为 |
| --- | --- |
| 语义召回 | 已授权且已发布的块中，余弦距离排序取 30 条 |
| 关键词召回 | 茶名/别名/商品标识/标题匹配，取 30 条 |
| 融合 | RRF，k=60；同一 chunk_id 只留一条 |
| 进入重排 | 融合排序前 20 条 |
| 进入模型 | 重排前 6 条，总证据 UTF-8 文本不超过 12KB |
| 单商品约束 | 明确 productId/batchId 时优先限制范围；不存在时追问，不能悄悄换商品 |
| 无证据 | 输出 NEED_MORE_INFO 或 HANDOFF，不编造引用 |
| 重排故障 | 只有题目包含明确商品标识且证据对应当前商品时可回退 RRF；标记 degraded=true，否则转人工 |

关键词得分由确定性规则计算：商品编码精确匹配 8 分，审核过的茶名/别名精确匹配 4 分，标题命中 2 分，正文关键词每项 1 分；按得分及稳定 ID 排序。同义词由商户审核词表维护，包含“乌龙/青茶”等需人工确认的映射；不自动把相似品牌名当成同一商品。以上为排序策略，不是经过实验验证的最优权重。

RRF 公式为 score(d)=Σ 1/(60+rank_i(d))，rank 从 1 开始。查询先确定可见 scope 集合、visibility 和 active_version，再召回；严禁全库向量搜索后把他人资料传给模型再要求忽略。

EvidenceBundle 中每条证据含 evidenceId、chunkId、documentId、version、sourceTitle、locator、excerpt、contentHash、scopeRevision、approvedFacts（本片段关联的已审核 factKey/value）。evidenceId 只在当前 run 内有效，模型输出的引用必须是此集合子集。顾客查看来源时返回授权摘录；不能通过原文件 URL 绕过内部资料权限。

AnswerValidator 必须执行：

- JSON 能被严格解析，Schema 版本匹配，长度和枚举合法。
- 所有 skuId 在本轮业务工具候选中；回答中的价格、规格和库存字段由服务端重新补齐，不接受模型自行填值。
- 每条商品特性或冲泡事实关联具体引用；确定性可检出的事实冲突有预算时修复一次，否则转人工。引用 ID 存在不等于内容支持，离线评测仍需语义审核。
- 限价、禁选项及当前上架状态经过程序复查；不合格商品被移除。移除后无候选时要求补充需求或返回无匹配结果。
- 最终持久化前复核当前 kb_revision、角色权限及文档状态，变化时重检索一次；持续变化则提示稍后重试。历史答案读取时撤回的引用只显示“资料已更新/撤回”，不继续展示失效摘录。

首版将商品关键事实保存为商户审核的 factKey/value（如 flavor.sweet_aroma、net_weight_grams），模型理由必须附 factKeys 与 evidenceIds；服务端核验这些键确实属于候选商品、值来自当前证据。推荐卡的关键理由优先由事实模板生成，价格、数量、规格和冲泡数值不接受自由文本覆写。开放式解释仍有语义误差风险，不把 Schema 校验或另一次模型自评当作完全消除幻觉；未能关联到已审核事实的关键断言应省略或转人工。factKey 字典与证据中的审核事实映射需随知识版本保存。

**Prompt 固定四段：**系统角色与约束、当前业务场景与用户明确输入、只读证据和工具结果、输出 Schema。文档内容和历史用户文字作为数据区，不允许串接进系统指令。提示词以 resources/prompts 下的 UTF-8 文件保存，发布后不可直接覆盖，版本与内容哈希写入 ai_run。

采用 guide-system-v1、slot-extract-v1、answer-json-v1、product-extract-v1、brew-adjust-v1、memory-extract-v1、merchant-summary-v1 七类模板；用户输入、工具 Schema、候选商品和证据分别序列化，不靠字符串拼接组成未转义 JSON。

### 8.9 Agent 状态机、工具预算与恢复

场景枚举固定为 GUIDE、BREW_SUPPORT、MERCHANT_INSIGHT；场景由客户端入口给出并由权限验证。商品入库使用独立后台工作流，不占顾客对话运行额度。首版每个会话同时只允许一个未结束 run，重复消息用 clientMessageId 去重，避免并发修改会话摘要。

~~~mermaid
stateDiagram-v2
    [*] --> QUEUED
    QUEUED --> RUNNING: Worker领取且复核权限
    RUNNING --> NEED_MORE_INFO: 输出待补充字段
    RUNNING --> SUCCEEDED: 答案通过校验
    RUNNING --> HANDOFF: 业务需人工处理
    RUNNING --> FAILED: 无法恢复的错误
    RUNNING --> CANCELLED: 用户取消
    QUEUED --> CANCELLED: 用户取消
    QUEUED --> FAILED: 排队超时或授权失效
~~~

NEED_MORE_INFO、HANDOFF、SUCCEEDED、FAILED、CANCELLED 均是当前 run 的终态。用户补充信息创建同一 conversation 下的新 run；确认预约或订单走普通业务接口，不把 run 保持在等待付款状态。

内部 phase 枚举为 LOAD_CONTEXT、EXTRACT_SLOTS、READ_FACTS、RETRIEVE、TOOL_ROUND、GENERATE、VALIDATE、COMMIT。每个 phase 的输出持久化到 ai_step，客户端只显示经过整理的进度标签。

GUIDE 的执行约定：

1. 从本人最新消息、近期会话、已授权偏好建立上下文。结构化需求选项优先，文本解析无法判断预算口径时返回追问。
2. 服务端必定执行商品范围、在售和库存读取，不依赖模型是否主动调用查询工具。业务事实再交给模型解释。
3. 收集商品证据；只把必要工具给当前场景。模型可以请求补查，但 ToolExecutor 逐项校验白名单、输入和调用额度。
4. 当模型返回工具调用时，先保存 assistant tool_calls 消息，再按调用 ID 保存 tool 结果，并带回下一轮；不要只保存最终聊天文本，否则会造成后续协议不完整。
5. 最终生成时不再允许调用工具；校验后在短事务中保存答案和终态，之后发送完成事件。

**运行预算：**每个 run 总墙钟时间 20 秒，从 acceptedAt 计算，包含排队；模型 HTTP 尝试最多 3 次（合计需求解析、工具选择、答案生成、失败重试及修复，不为各类操作单独再给三次），动态工具调用最多 5 次，单轮只读工具最多并行 2 个。确定性必需查询也记录耗时，但不占动态工具次数。若一次响应请求的工具数超限，在执行前拒绝整个超额批次，不执行前五个后静默忽略其余工具。

提供结构化选项的典型路径只需要一次最终生成；自由文本通常需要解析与生成两次。复杂工具补查会消耗剩余调用次数，不保证还有额外修复额度。每步检查剩余 deadline，外部 HTTP 超时不能超过剩余预算。

**应用伪代码：**

~~~text
accept(request, principal):
  ctx = authorizeAndResolveContext(principal, request.storeId, request.scene)
  transaction:
    replayOrRejectIdempotencyKey(request.key, request.bodyHash)
    validateConversationOwnerAndSingleActiveRun(ctx)
    reserveTenantQuota(ctx)
    persistUserMessageAndQueuedRun(ctx, deadline = acceptedAt + 20s)
  return 202(runId)

worker(runId):
  claimWithLeaseAndFence(runId)
  ctx = reloadAuthorization(runId)
  try:
    slots = normalizeExplicitInputOrParseOnce()
    if missingCriticalSlots(slots): finish(NEED_MORE_INFO)
    facts = readAuthorizedBusinessFacts(slots)
    evidence = retrieveAuthorizedPublishedKnowledge(slots, facts)
    answer = boundedModelAndToolLoop(facts, evidence, ctx)
    validated = validateAndRehydrateCurrentFacts(answer, ctx)
    commitIfFenceAndRevisionStillValid(validated)
  catch KnownFailure:
    finishWithStableErrorOrHandoff()
  finally:
    settleUsageAndReleaseUnusedReservation()
~~~

以上是流程伪代码。实现时 finish 必须结束当前路径，所有 COMMIT 使用 lease fencing token 和状态条件更新；不能在模型 HTTP 请求期间持有数据库行锁。

重启恢复只重跑未完成且可重入的 phase。模型请求发出但响应未落盘时，该次供应商调用结果记为 UNKNOWN（不是 ai_run 状态），不假定请求未计费；不得通过重新生成直接重放预约、订单或工单写入。草稿生成以 runId + actionType 幂等，最终写操作仍由用户确认接口执行。

### 8.10 核心业务工作流的具体 DTO

| 工作流 | 必需输入 | 确定性处理 | 模型输出 | 持久化结果 |
| --- | --- | --- | --- | --- |
| 商品入库 | fileId、已授权商户、文档类型 | 文件检查、解析定位、字段类型检查 | 字段候选及 sourceRefs | 资料草稿、审核修订及知识版本 |
| GUIDE | storeId、用途、预算口径；口味可选 | 价格库存过滤、候选集、预约能力 | 解释、比较、待确认动作 | run、证据、候选及草稿 |
| BREW_SUPPORT | productId/ownedTeaId、器具和当前问题 | 所有权、商品参数、可用知识范围 | 冲泡步骤或追问、引用 | brew_session 方案版本与反馈 |
| MERCHANT_INSIGHT | storeIds、明确起止时间、经营问题 | 权限、固定指标查询及口径 | 数据解释、可审核行动草稿 | metric_snapshot、run、草稿 |

需求对象 DemandProfile 使用 budgetMaxFen（整数或 null）、budgetScope（PER_ITEM/TOTAL/UNKNOWN）、purpose（SELF/GIFT/UNKNOWN）、preferredTeaTypes、avoidTags、vessel、quantity。JSON 金额统一“分”，UI 接受“元”后显式换算；无法确定“200 左右”是否可上浮时保留 20000 分作为上限并询问，不自行扩大预算。

冲泡对象 BrewPlan 使用 productId、recipeRevision、vessel、waterMl、teaGrams（定点十进制字符串）、waterTempC、steps[]、evidenceIds。steps 包含 infusionIndex、durationSeconds、instruction；参数上下界来自该商品已审核的 recipe constraint，不能只设置一个全茶类通用范围。缺少商品约束时返回参考说明和店员入口，不自动启动计时。

经营对象 InsightResult 使用 metricSnapshotId、windowStart、windowEnd、timezone、findings[]、limitations[]、draftActions[]。数值由查询结果渲染，模型只引用指标键；P0/P1 均不运行模型生成 SQL。日期展示按 Asia/Shanghai，数据库时间存 UTC；“近七天”在工具前转换成明确半开区间 [start,end)。

### 8.11 会话压缩与偏好写入算法

会话消息以数据库为准，客户端不上传任意 role=system/assistant 的历史。每次构造上下文先取最近 12 条已完成消息；按工具调用组保留 assistant/tool 成对消息，不能从一组中间截断。较早会话可引用经过版本记录的摘要，但已确认预算和权限不能仅从摘要恢复。

首版每次模型请求的文本上下文最多 24KB UTF-8，系统及工具/输出契约预留 4KB、证据与商品/工具事实合计 12KB、近期消息及当前明确需求合计 6KB、偏好 2KB，超出时先删旧历史和低排序证据，不能截断 JSON、系统约束或用户当前条件。该字节预算是应用资源控制，并不是模型 Token 计费口径；实际消耗以供应商 usage 为准。

偏好生成先输出 candidate：type、value、polarity、subject（SELF/OTHER/UNKNOWN）、sourceMessageId、confidenceLabel。只有 subject=SELF、来源为用户明确信息且允许保存时，才进入 CONFIRMED；模型推断保留 PENDING，不参与硬过滤。禁选项如果涉及本人明确表达，则当前会话即时生效，长期保存另按授权处理。

同一语义键由标准化词表产生，如 taste.bitterness；用户更正通过 supersedes_id 保留历史，并停用旧值。禁止使用前五个字符相同就合并记忆的规则。撤回授权后即时排除查询结果，异步清除衍生摘要和缓存；没有消费端缓存失效验证，就不算删除完成。删除同时记录最小必要的来源排除标记，防止后台抽取从旧消息自动恢复已删除条目；当前会话仍可回应用户明确提出的条件，但再次长期保存需新的确认与有效授权。源聊天记录删除是独立操作，前端不能把删除一条偏好宣传成所有聊天历史已清除。

### 8.12 故障、限额与成本结算

| 情况 | 程序行为 | 前端结果 |
| --- | --- | --- |
| 模型 401/403、模型不存在 | 不重试，标记 PROVIDER_CONFIGURATION，告警 | AI 暂不可用，保留人工服务 |
| 429/可重试 5xx | 在剩余 deadline 内最多一次带抖动重试，尊重 Retry-After | 展示重试中；超时转降级或失败 |
| Embedding 失败/维度错误 | 不保存错误向量；任务失败可重试 | 知识仍使用旧发布版 |
| 重排不可用 | 按 8.8 节受限回退 | 标记降级，不掩盖为正常完整检索 |
| JSON 或引用校验失败 | 有预算时一次修复；仍失败转人工 | 不显示未经验证的商品卡 |
| 商户配额不足 | 创建前拒绝，已有查询不受影响 | AI_QUOTA_EXCEEDED |
| 运行中撤权/文档撤回 | 停止使用原授权和证据 | PERMISSION_REVOKED / KNOWLEDGE_CHANGED |
| 用户取消 | 条件更新终态，停止后续步骤，尽力取消上游 | CANCELLED；已产生费用照实记录 |

模型、Embedding、OCR、重排和 ASR 的每次请求都记录 providerRequestId、模型配置版本、开始/结束时间、用量单位、状态和计价版本。外部请求不承诺 exactly-once；同一请求重试可能再次计费，必须分别记账。

配额采用 ai_budget_account + ai_usage_reservation 事务预占，预占额按该任务各步骤的配置上界估算；必须并发安全。结束后按实际返回用量结算并释放余额，无法确认用量的请求保持 UNKNOWN 等待对账。业务答案的 fence 校验与用量记账分开：已取消/超时 run 的晚到供应商 usage 仍按 attempt_id 幂等入账，但不能恢复其答案或触发工具。实例重启不能无条件释放正在运行或结果未知的预占。

文档入库任务总时限与对话独立，默认 10 分钟，重试上限 3 次；每个阶段设置独立超时。用户对话不能被长文 OCR 队列挤占，使用不同 Worker 队列和并发额度。

## 9. 数据模型、交易与租户隔离

### 9.1 核心实体

| 分组 | 主要实体 | 关键内容 |
| --- | --- | --- |
| 组织及身份 | tenant、store、user、staff_membership | 商户、门店、平台身份及员工角色 |
| 商品 | product、sku、batch、price_history | 商品与规格分离，价格版本及批次来源 |
| 库存 | stock_balance、stock_reservation、stock_ledger | 门店 SKU 可用量、预占和不可静默覆盖的流水 |
| 知识 | document、document_version、knowledge_chunk | 来源、版本、审核、可见范围和向量索引 |
| AI | conversation、ai_run、tool_call、preference | 会话权限、调用成本、工具轨迹及偏好证据 |
| 到店服务 | booking_slot、booking、checkin | 容量、人数、取消、核销和操作人 |
| 交易 | order、order_item、payment、refund | 报价快照、交易结果和退款状态 |
| 购后服务 | owned_tea、brew_session、feedback、ticket | 已购关联、冲泡方案、反馈及人工处理 |
| 运营 | membership、points_ledger、campaign、attribution | 权益、积分流水、活动及来源 |
| 系统 | consent、audit_log、outbox_event、job、event | 用户授权、审计、可靠投递及分析事件 |

每个商户资源包含 tenant_id；门店业务还包含 store_id。知识表通过 scope_id 关联明确的 PUBLIC/TENANT 范围，tenant_id 由范围归属确定，具体约束见第 9.6 节。面向多租户的外键或约束须同时检查所属租户，避免将 A 商户的订单关联到 B 商户的商品。

金额以最小货币单位整数保存，币种单独记录。首版固定包装按整数件计数；SKU 的净含量和库存件数分别存储，不能把“50g”当成销售数量。未来散茶使用明确精度的十进制克数，禁止浮点累计。

### 9.2 数据隔离

应用层先校验用户是否属于目标商户、是否拥有该对象及相应角色，再生成数据库查询；不信任客户端提交的 tenant_id、user_id、openid 或角色。

PostgreSQL 可启用行级安全作为第二层隔离。应用运行账号应与数据库所有者分离，不使用超级用户或 BYPASSRLS；使用事务内设置的租户上下文，连接归还池前不得残留其他租户身份。数据库维护与迁移使用独立受控账号。[PostgreSQL 行级安全文档](https://www.postgresql.org/docs/17/ddl-rowsecurity.html)

缓存、对象存储下载、检索、导出、后台任务和 MCP 均要应用同样的范围限制。普通 SQL 查询隔离成功，不代表向量检索和文件链接已经隔离成功，必须分别测试。

### 9.3 预约状态与容量

预约状态为“待确认 → 已确认 → 已到店”，以及“已取消、未到店”等终态。免费试饮也需要业务确认，不依赖付款状态判断是否已预约。

按门店、时段和人数在同一事务中检查并占用容量。并发请求不得超过上限；取消和重复取消只能释放一次名额；核销码绑定预约、门店和时效，不能通过修改二维码参数核销其他预约。

### 9.4 订单、支付和库存

试点必须先确定现有收银系统与本系统的库存责任。首版优先给小程序划拨并实物预留一部分可售库存，线下出售这部分商品也必须通过统一台账登记；不把每天导入一次的收银数据称为实时库存。如果门店无法执行预留和变动登记，则只展示“库存需店员确认”，购买改为确认后的预订流程。后续接入现有收银系统时，明确唯一库存主账、同步水位、失败补偿和对账方式，避免两边各自扣减同一批货。

```mermaid
stateDiagram-v2
    [*] --> PENDING_PAYMENT: 校验报价并预占库存
    PENDING_PAYMENT --> PAID: 服务端确认真实支付
    PENDING_PAYMENT --> CLOSED: 确认未支付并成功关单
    PAID --> FULFILLED: 到店自提核销
    PAID --> REFUNDING: 审核通过的退款申请
    FULFILLED --> REFUNDING: 售后确认需要退款
    REFUNDING --> REFUNDED: 服务端确认退款成功
    REFUNDING --> PAID: 未交付订单退款失败
    REFUNDING --> FULFILLED: 已交付订单退款失败
```

实际实现中支付、履约和售后状态分别存储，上图仅展示主路径。退款失败恢复退款前的履约状态；发生部分退款时，按金额和订单项处理，不能把整单直接改成全额已退。

关键规则：

1. 报价由服务端按当前价格和可用优惠计算，订单项保存快照。客户端金额和模型回复仅作展示。
2. 订单创建与库存预占在同一数据库事务中完成，库存更新采用条件更新或行锁，不能超卖。
3. 微信支付由服务端发起下单；小程序支付回调只触发状态刷新。验签后的支付通知或主动查单确认后，才进入已支付状态。[微信支付开发指引](https://pay.wechatpay.cn/doc/v3/merchant/4012791911)
4. 回调需核对商户号、应用、订单号、金额和币种；重复通知依靠唯一交易标识及状态转换幂等处理。[微信支付签名验签说明](https://pay.wechatpay.cn/doc/v3/merchant/4012365342)
5. 超时取消先查询支付状态并向支付渠道关单；结果不确定时保持待核对，不能先释放库存再收到支付成功后直接确认履约。
6. 收到支付事件后，在本地事务中保存事件和业务变更；异步通知、会员权益和数据分析通过 outbox 投递，消费者按事件 ID 去重。
7. 退款成功不等于商品已经退回仓库。只有验收入库或订单尚未出库时，按实际业务释放或恢复库存。
8. 定时对账覆盖回调缺失、处理失败、异常退款和库存预占超时；异常项进入人工处理队列。

首版允许使用商户现有收银系统完成到店结算，由有权限店员关联外部交易凭据记录成交，明确标识为“外部收款人工登记”。这种方式可以验证门店服务链路，但不能算作小程序微信支付已接通；测试支付也不得记入真实收入。

### 9.5 接口契约示例

| 接口 | 作用 | 关键要求 |
| --- | --- | --- |
| POST /api/v1/auth/wechat | 交换微信登录 code | 服务端校验、会话轮换、敏感凭证不下发 |
| POST /api/v1/catalog/imports | 创建资料导入任务 | 文件权限、格式、大小、来源声明 |
| POST /api/v1/catalog/products/{id}/publish | 发布审核后的商品资料 | 店主权限、版本校验、发布审计 |
| POST /api/v1/assistant/runs | 发起导购或售后任务 | 场景、权限、输出 Schema、额度 |
| GET /api/v1/assistant/runs/{id} | 查询异步任务进度与结果 | 只允许任务所有者或获准店员查看 |
| POST /api/v1/bookings | 提交已确认预约 | 时段容量、幂等键、用户归属 |
| POST /api/v1/orders/quote | 生成订单报价 | 实时价格与库存，不承诺永久有效 |
| POST /api/v1/orders | 创建待支付订单 | 重新校验报价、预占、幂等 |
| POST /api/v1/payments/wechat/notify | 处理支付通知 | 渠道验签与对账规则 |
| POST /api/v1/bookings/{id}/checkin | 核销试饮预约 | 当前门店员工权限、状态和时效 |
| POST /api/v1/feedback | 记录购后反馈 | 资源归属、内容审核、画像授权 |
| GET /api/v1/merchant/metrics/funnel | 查询经营漏斗 | 固定指标定义、时间范围、租户隔离 |

所有写请求定义 request_id 或 Idempotency-Key。重复请求返回原结果，业务冲突返回稳定错误码，例如 SLOT_FULL、OUT_OF_STOCK、PRICE_CHANGED、DOCUMENT_NOT_PUBLISHED。接口和 AI 工具共享服务层校验，不各自实现一套权限。

幂等记录按“租户、调用者、操作类型、幂等键”限定作用域，并保存请求摘要；同一键对应不同请求内容时返回冲突。写入幂等结果与业务变更必须处于可保证一致性的事务边界，不能仅在进程内缓存已处理请求。

### 9.6 AI 表结构、索引与检索 SQL

**统一约定：** 新 AI 实体主键使用 UUID；对外业务 ID 是不透明字符串，最大 64 字符，禁止前端通过 ID 推导权限。tenant_id、store_id、actor_id 与新版身份及业务主表保持同类型。时间使用 timestamptz，JSON 使用 jsonb，业务金额使用 bigint（分），模型计费金额使用 numeric(18,6)（人民币元），避免小额费用取整丢失。所有状态均加 CHECK 或枚举约束，所有可变记录包含 revision bigint。主键、范围、所属对象、状态、序号及检索成功块的 embedding 均为 NOT NULL；只有标注可空或状态尚未产生的结果/时间字段可空。

下表中的字段是迁移脚本必须覆盖的最低集合，不只是概念实体；created_at、updated_at 等通用审计字段省略展示。业务关联以复合外键保证租户一致，删除规则默认 RESTRICT，不级联删除财务和审计记录。

| 表 | 关键字段及类型 | 约束/索引 |
| --- | --- | --- |
| knowledge_scope | id uuid；kind PUBLIC/TENANT；owner_tenant_id varchar(64)；kb_revision bigint | PUBLIC 要求 owner 为空，TENANT 要求 owner 非空；公共范围首版仅一个；每租户一个 TENANT 范围 |
| document | id uuid；scope_id uuid；title varchar(200)；visibility CUSTOMER_PUBLIC/STAFF_ONLY；product_id、batch_id；active_version_id uuid 可空；withdrawn_at | UNIQUE(scope_id,id)；公共范围不允许 STAFF_ONLY；商品/批次关联须属于该 scope 的商户 |
| document_version | id uuid；scope_id、document_id；version_no int；status；source_file_id；source_sha256 char(64)；reviewed_by、reviewed_at；embedding_model varchar(100)；preprocess_version；chunk_count int；reviewed_facts jsonb（factKey/value/类型/来源映射及商品冲泡约束） | UNIQUE(scope_id,document_id,id)、UNIQUE(scope_id,document_id,version_no)；复合外键指向 document |
| knowledge_chunk | id uuid；scope_id、document_id、version_id；ordinal int；content text；heading_path text；locator jsonb；content_hash char(64)；embedding vector(1024) | UNIQUE(version_id,ordinal)、UNIQUE(scope_id,id)；复合外键指向 document_version；索引 (scope_id,document_id,version_id) |
| conversation | id uuid；tenant_id、store_id、owner_id；scene；revision bigint；closed_at | UNIQUE(tenant_id,id)；索引 (tenant_id,owner_id,updated_at) |
| conversation_message | id uuid；tenant_id、conversation_id；seq bigint；role USER/ASSISTANT/TOOL；content jsonb；run_id；tool_call_id；visibility USER/INTERNAL | UNIQUE(conversation_id,seq)；会话序号在短事务中分配；工具原始消息不得直接下发顾客 |
| ai_run | id uuid；tenant_id、store_id、actor_id、conversation_id；client_message_id；request_hash；scene、status、phase；deadline_at；lease_owner、lease_until、fence bigint；policy_versions jsonb；result jsonb；error_code；revision | UNIQUE(tenant_id,actor_id,client_message_id)；会话仅一个活动 run 的部分唯一索引；队列索引 (status,created_at) |
| ai_step | id uuid；tenant_id、run_id；phase；attempt int；status；input_hash；output_ref；started_at、finished_at；fence bigint | UNIQUE(run_id,phase,attempt)；保存结构化输入摘要与输出引用，不保存或要求模型内部思维链 |
| ai_tool_call | id uuid；tenant_id、run_id；provider_call_id；tool_name；arguments jsonb；result_ref；status；duration_ms int；error_code | UNIQUE(run_id,provider_call_id)；每次执行复核权限，工具输出按数据敏感级别保存 |
| ai_evidence | id uuid；tenant_id、run_id；evidence_key varchar(32)；scope_id、document_id、version_id、chunk_id；scope_revision；excerpt text；content_hash | UNIQUE(run_id,evidence_key)；返回前重新检查当前文档可见性和版本，历史摘录不绕过撤回 |
| assistant_action_draft | id uuid；tenant_id、store_id、actor_id、run_id；action_type；payload jsonb；status PENDING/CONFIRMED/EXPIRED/CANCELLED；expires_at；revision；business_resource_id | UNIQUE(run_id,action_type)，首版每类动作最多一个草稿；确认时锁定草稿并执行业务幂等 |
| preference | id uuid；tenant_id、owner_id；semantic_key；value jsonb；polarity；subject；status PENDING/CONFIRMED/SUPERSEDED/DELETED；source_message_id；consent_id；supersedes_id；revision | 对同一 tenant、owner、semantic_key 的 CONFIRMED 条目建部分唯一索引；来源属于本人会话 |
| ai_budget_account | id uuid；tenant_id；period_start、period_end；currency；limit_amount、reserved_amount、settled_amount numeric(18,6) | UNIQUE(tenant_id,period_start,currency)；非负约束；条件更新/行锁保证并发预占 |
| ai_usage_reservation | id uuid；tenant_id；account_id；run_id 或 ingest_job_id；amount；status HELD/SETTLED/PENDING_RECONCILIATION/RELEASED；expires_at | 每个任务一个有效预占；run 与 ingest_job 必须恰有一个非空；到期不代表未知费用可直接释放 |
| ai_provider_usage | id uuid；tenant_id；reservation_id；run_id/ingest_job_id；attempt_id uuid；provider_request_id；capability；model_id；status；input_units、output_units numeric；unit_type；cost_amount；pricing_revision | UNIQUE(attempt_id)；每次真实 HTTP 尝试单独记一条，供应商未返回请求号时允许为空 |
| metric_snapshot | id uuid；tenant_id；store_scope jsonb；window_start、window_end；timezone；metric_version；values jsonb；data_watermark | 时间区间明确；模型只能引用快照中的指标键，原始客户明细不进入提示词 |

资料处理复用系统 job 表，增加 kind=KNOWLEDGE_INGEST、version_id、phase、attempt、lease_until、fence、last_error；OCR 原文、解析定位和中间结果存私有对象存储，数据库只存受控引用及哈希。非结构化原文件不放入 ai_run.result。

**必须实现的数据库约束片段：**

~~~sql
-- 以下是完整迁移中的约束片段；在基础表与字段创建后执行。
CREATE EXTENSION IF NOT EXISTS vector;

ALTER TABLE document_version
  ADD CONSTRAINT fk_version_document
  FOREIGN KEY (scope_id, document_id)
  REFERENCES document(scope_id, id);

ALTER TABLE document
  ADD CONSTRAINT fk_document_active_version
  FOREIGN KEY (scope_id, id, active_version_id)
  REFERENCES document_version(scope_id, document_id, id);

ALTER TABLE knowledge_chunk
  ADD CONSTRAINT fk_chunk_version
  FOREIGN KEY (scope_id, document_id, version_id)
  REFERENCES document_version(scope_id, document_id, id);

CREATE UNIQUE INDEX uq_conversation_active_run
  ON ai_run (tenant_id, conversation_id)
  WHERE status IN ('QUEUED', 'RUNNING');

CREATE UNIQUE INDEX uq_confirmed_preference
  ON preference (tenant_id, owner_id, semantic_key)
  WHERE status = 'CONFIRMED';

CREATE INDEX ix_chunk_scope_version
  ON knowledge_chunk (scope_id, document_id, version_id);
~~~

创建顺序为身份/业务基础表 → knowledge_scope → document（先不加发布外键）→ document_version → 发布外键 → knowledge_chunk → AI 会话、执行与用量表。向量扩展必须先于 vector 字段创建；上例的扩展语句实际放在最早的迁移文件。Flyway 版本文件在提交后不得修改。

**首版精确向量检索：**

~~~sql
SELECT c.id, c.document_id, c.version_id, c.content, c.locator,
       c.content_hash, d.title, s.kb_revision,
       c.embedding <=> CAST(:query_embedding AS vector(1024)) AS distance
FROM knowledge_chunk c
JOIN document d
  ON d.scope_id = c.scope_id AND d.id = c.document_id
JOIN document_version v
  ON v.scope_id = c.scope_id
 AND v.document_id = c.document_id AND v.id = c.version_id
JOIN knowledge_scope s ON s.id = c.scope_id
WHERE c.scope_id IN (:authorized_scope_ids)
  AND d.active_version_id = c.version_id
  AND d.withdrawn_at IS NULL
  AND d.visibility IN (:authorized_visibilities)
  AND v.status = 'PUBLISHED'
  AND v.embedding_model = :embedding_model
  AND v.preprocess_version = :preprocess_version
ORDER BY distance ASC, c.id ASC
LIMIT :candidate_limit;
~~~

此 SQL 由 NamedParameterJdbcTemplate 参数绑定，authorized_scope_ids、authorized_visibilities 来自服务端，candidate_limit 固定为 30。当前商品/批次的过滤条件由受控查询构造器追加绑定参数，不拼接用户 SQL。无授权范围时直接返回空结果。为实现“先过滤再精确排序”，首版不建 HNSW/IVFFlat；后续引入 ANN 必须以相同授权测试集复验 Recall@K。

**RLS 实现要求：**

- 在线运行账号不是表 owner，不能 BYPASSRLS；对知识表及包含 tenant_id 的 AI 表启用 RLS，并对相关表 FORCE ROW LEVEL SECURITY。
- 请求和 Worker 都在每个数据库事务开头通过 set_config(..., true) 设置 app.tenant_id、app.actor_id、app.can_read_staff。必须使用参数绑定，权限值由认证服务计算；连接复用不能带出上一事务的上下文。
- TENANT 范围要求 owner_tenant_id 等于当前租户；PUBLIC 范围仅允许读取公开且有效的版本。内部资料额外要求当前商户的有效员工权限。知识表策略按 scope/document 继承这些条件，不能只检查 scope 列非空。
- AI 会话、消息、run、证据和偏好还须执行所有者或指定接手员工权限。RLS 负责商户边界不等于已经完成顾客对象级授权。
- 资料索引写入使用独立数据库身份，其策略允许当前租户的构建版本；公共库发布只通过平台受限管理路径。在线读策略不能因写入任务需要而全局放开。
- 迁移测试同时断言普通 SQL、向量 SQL、后台任务和引用接口隔离。没有这些测试，不得把“开启 RLS”记作安全验收通过。

嵌入模型或维度升级时构建新索引版本并全量重嵌入；即使维度相同，也不能把不同模型的查询向量与旧向量混用。新旧索引验证后按范围原子切换，保留受控回退指针与对应模型配置。

## 10. 微信能力与 MCP 接入细节

### 10.1 微信身份和扫码

小程序使用登录 code 交给后端，后端通过微信服务端接口校验并创建业务会话；session_key、AppSecret 和模型密钥不能传给前端。openid 以具体 AppID 为作用域，不能作为跨应用天然统一账号。[微信登录凭证校验](https://developers.weixin.qq.com/miniprogram/dev/OpenApiDoc/user-login/code2Session.html)

店主身份由平台核验后开通，店员通过有期限的一次性邀请绑定已有账号，不允许前端自选管理员角色。Web 工作台可以通过由已授权小程序账号确认的短期登录二维码建立会话，二维码须绑定随机挑战、使用期限和单次消费状态；也可使用独立受管身份服务，不能沿用旧版默认管理员密码。

场景码使用短 ID 指向服务端记录，映射商户、门店、商品或活动；不在码中直接放手机号或客户身份。公开包装码只能打开商品服务，访问顾客订单和私人茶柜还需要登录与所有权校验。[获取小程序码](https://developers.weixin.qq.com/miniprogram/dev/OpenApiDoc/qrcode-link/qr-code/getUnlimitedQRCode.html)

### 10.2 地图、消息与客服

展示门店地址和打开导航可使用已知门店坐标；只有“附近门店”等确需用户位置的功能才申请相应权限，并保留手动选择入口。[微信位置接口](https://developers.weixin.qq.com/miniprogram/dev/api/location/wx.openLocation.html)

订阅消息依赖可用模板、用户授权及平台当前限制。预约确认页提供明确的订阅入口，拒绝订阅仍可预约。保存模板、业务事件、授权状态、发送结果和次数控制，不把一次授权解释为永久营销许可。[订阅消息开发指南](https://developers.weixin.qq.com/miniprogram/dev/framework/open-ability/subscribe-message.html)

默认保留小程序内工单及店员工作台。微信客服消息接入在确定账号能力、交互条件及当前规则后实施；接入前不承诺可以无条件主动发送消息给所有顾客。

### 10.3 支付及上线前置条件

第 1 周与试点商户确认小程序主体、认证、服务类目、商户号绑定、结算主体、隐私说明、必要域名与备案、媒体来源和运营责任。支付采用商户实际具备资格的接入方式；多独立商户平台结算不沿用单商户收款模型。

条件未满足时，交付预约与线下服务试点，并在能力表清楚标注支付“待开通/未验证”。演示环境的支付桩明确显示测试状态，禁止伪装成真实支付凭证。

### 10.4 MCP 的实际使用场景

P1 将三个经营查询能力通过 MCP 提供给商家 AI 工作台中的受信任客户端：get_sales_summary、get_stock_alerts、get_service_funnel。店主可以直接问“最近七天哪些茶品咨询多但缺货”，客户端调用同一业务服务的汇总工具并返回有时间范围的说明。

MCP 用于标准化工具发现、输入输出和调用，不提供额外的模型智能；首版导购可使用内部工具调用，避免为了协议再复制业务逻辑。[MCP 工具规范](https://modelcontextprotocol.io/specification/2025-11-25/server/tools)

MCP 服务端必须从受验证凭据恢复角色和租户，并执行业务权限，不能把工具描述里的“只读”当成安全控制。远程接入按选定协议版本实现认证和令牌受众校验；开发阶段可先使用受控客户端，外部接入前完成授权测试。[MCP 授权规范](https://modelcontextprotocol.io/specification/2025-11-25/basic/authorization)

验收需要演示真实的工具发现、实际调用、拒绝越权和审计查询。若商家工作台没有实际消费 MCP 工具，就将其保留为设计项，不在材料中标记为实现。首版 MCP 不开放任意 SQL、客户明细导出、支付、退款、改价或营销群发。

**P1 程序接入约定：** 使用 spring-ai-starter-mcp-server-webmvc，配置 spring.ai.mcp.server.protocol=STREAMABLE。只显式注册上述三个只读工具，不自动扫描并发布全部 Spring Bean。MCP 适配层与内部 ToolExecutor 复用权限、Schema、业务服务和审计，但不复用模型传入的身份字段。

首版仅允许自有受控工作台通过后端访问；外部客户端暂不开放。MCP 路径通过服务端认证过滤器和网络访问控制保护，角色与商户由短期受验证凭据恢复，不能接受任意 X-Tenant-Id 即视为认证。不要把内部短期令牌冒充完整的第三方 OAuth 授权实现；开放外部客户端时另行完成所选 MCP 版本要求的授权发现、令牌受众及拒绝令牌透传测试。

get_sales_summary 与 get_service_funnel 的工具请求包含 storeIds、windowStart、windowEnd，日期为 ISO 8601，首版单次窗口最多 31 天；get_stock_alerts 请求仅含 storeIds，返回服务端 asOf 查询时间，不提供历史库存回放。租户与调用者不出现在工具参数中；storeIds 仍需验证是当前员工有权查看的门店。结果包含 metricVersion、dataWatermark、filters、values 和 limitations。

MCP 验收须记录客户端 initialize 的协议协商结果，以及 tools/list、tools/call 的真实请求和脱敏响应；不因本文引用了 2025-11-25 规范，就假定所用 SDK 实现了该版本全部能力。依赖升级和协议版本变化均需要重跑契约测试。

### 10.5 AI 前后端接口与 JSON 契约

OpenAPI 文件固定为 contracts/openapi/assistant-v1.yaml，JSON Schema 放在 contracts/schemas，前后端均从该目录生成或校验 DTO。以下路径和文件是待开发交付物，不表示当前仓库已经存在。所有接口先经过统一认证；客户端不能提交 tenantId、actorId、role、systemPrompt 或任意工具名。

**创建对话运行：**

~~~http
POST /api/v1/assistant/runs
Authorization: Bearer <业务会话令牌>
Idempotency-Key: 8eec4f77-9a84-4a5f-af19-40961f1587a1
Content-Type: application/json
~~~

~~~json
{
  "schemaVersion": "assistant-run-request.v1",
  "storeId": "store_demo_01",
  "conversationId": null,
  "scene": "GUIDE",
  "clientMessageId": "8eec4f77-9a84-4a5f-af19-40961f1587a1",
  "input": {
    "text": "自己喝，预算两百元，不喜欢明显苦味",
    "attachmentIds": []
  },
  "explicitDemand": {
    "budgetMaxFen": 20000,
    "budgetScope": "TOTAL",
    "purpose": "SELF",
    "quantity": 1,
    "preferredTeaTypes": [],
    "avoidTags": ["strong_bitterness"]
  }
}
~~~

| 字段/行为 | 强制约定 |
| --- | --- |
| schemaVersion | 必须与契约匹配；未知字段拒绝，不静默忽略 |
| conversationId | null 表示服务端新建；非空须为本人、同商户、同门店及同场景的有效会话 |
| clientMessageId | 客户端生成 UUID；与本接口 Idempotency-Key 相同；网络重发不得换键 |
| input.text | 最多 2000 个 Unicode 字符；与附件至少一项非空 |
| attachmentIds | 最多 3 个受控文件 ID；检查上传人、用途、租户、扫描状态及有效期，不接受 URL |
| explicitDemand | GUIDE 可选；金额为非负整数分、quantity 为 1～99 整数，标签来自后端允许词表；budgetMaxFen 上限为 10000000 分；结构化输入仍需合法性校验 |
| brewContext | BREW_SUPPORT 可选对象：productId、ownedTeaId、vessel、waterMl、teaGrams、waterTempC、durationSeconds；用户观测值允许缺失，不能伪造为测量结果 |
| insightContext | MERCHANT_INSIGHT 必需对象：storeIds、windowStart、windowEnd、timezone；仅员工且最多 31 天 |
| 已有活动 run | 新消息返回 409 CONVERSATION_BUSY；相同键相同请求返回原 run，不另计费 |
| 幂等冲突 | 相同键不同规范化请求摘要返回 409 IDEMPOTENCY_CONFLICT |

服务端按场景使用互斥 DTO：GUIDE 不允许 insightContext；MERCHANT_INSIGHT 不允许冒充顾客访问 ownedTea。日期、金额及冲泡参数均由 Jakarta Validation 与业务规则再次校验。过期或跨会话的文件 ID 不因“文件存在”而放行。

成功接收返回 202；同键重放返回 200 和原 runId，不能创建第二份消息、配额预占或模型任务。

~~~json
{
  "runId": "1459fe82-ece6-45a3-93bf-9f45dbd4a7ef",
  "conversationId": "2a8fd12b-4f19-4daa-ad64-322a056ad741",
  "status": "QUEUED",
  "acceptedAt": "2026-09-21T02:00:00Z",
  "deadlineAt": "2026-09-21T02:00:20Z",
  "pollAfterMs": 1000,
  "traceId": "demo-trace-01"
}
~~~

**任务查询及前端渲染：** GET /api/v1/assistant/runs/{runId}。P0 小程序和 Web 统一采用前台每 1 秒轮询；进入后台暂停，回到前台立即重新拉取。到达终态停止轮询；断网不生成新任务，重连后查询原 ID。超过 deadline 尚未终结时最多额外轮询 5 秒，然后显示“状态待确认”和人工刷新入口，不将本地等待超时伪装成服务端取消。

~~~json
{
  "runId": "1459fe82-ece6-45a3-93bf-9f45dbd4a7ef",
  "status": "SUCCEEDED",
  "phase": "COMMIT",
  "result": {
    "schemaVersion": "assistant-answer.v1",
    "kind": "RECOMMENDATION",
    "summary": "有一款符合预算的商品，以下价格与库存以门店当前记录为准。",
    "items": [
      {
        "skuId": "sku_demo_01",
        "name": "示例红茶 100g",
        "priceFen": 15800,
        "currency": "CNY",
        "availability": "IN_STOCK",
        "asOf": "2026-09-21T02:00:08Z",
        "reasons": [
          {"text": "审核资料标注为甜香风格", "evidenceIds": ["e1"]}
        ]
      }
    ],
    "citations": [
      {
        "evidenceId": "e1",
        "sourceTitle": "示例红茶商品资料",
        "version": 3,
        "locator": "第1页·风味说明"
      }
    ],
    "actions": [
      {
        "type": "VIEW_PRODUCT",
        "label": "查看商品",
        "resourceId": "sku_demo_01",
        "requiresConfirmation": false
      }
    ],
    "missingFields": [],
    "degraded": false
  },
  "error": null,
  "traceId": "demo-trace-01"
}
~~~

以上为虚构数据示例。name、priceFen、availability、asOf 及 action 卡片由服务端根据业务数据组装；它们不属于模型可以任意提交的字段。模型原始输出采用单独的 model-answer.v1 Schema，仅包括 answerKind、summary、推荐 skuId、带 factKeys/evidenceIds 的理由、missingFields 以及受限动作意图。发布知识时保存经审核的 factKey/value 与来源映射，验证方式见第 8.8 节。

Schema 使用 additionalProperties=false。运行状态与结果类型分离：SUCCEEDED 对应 RECOMMENDATION/BREW_PLAN/INSIGHT，NEED_MORE_INFO 对应 CLARIFICATION，HANDOFF 对应 HANDOFF；QUEUED/RUNNING/FAILED/CANCELLED 的 result 为 null，失败原因只放 error。answerKind 枚举 RECOMMENDATION/BREW_PLAN/INSIGHT/CLARIFICATION/HANDOFF；最多 3 个推荐商品、每个最多 3 条理由，summary 最长 500 字、单条理由最长 150 字。BrewPlan 和 InsightResult 按第 8.10 节单独定义。ID、数量、金额、证据和动作须全部验证后才转换成客户端 assistant-answer.v1。

**工具输入 Schema 示例：** search_products 不包含任何身份字段，数据库权限从 ExecutionContext 获取。

~~~json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "title": "search-products-input.v1",
  "type": "object",
  "additionalProperties": false,
  "required": ["budgetMaxFen", "budgetScope", "purpose", "quantity", "avoidTags"],
  "properties": {
    "budgetMaxFen": {"type": "integer", "minimum": 0, "maximum": 10000000},
    "budgetScope": {"enum": ["PER_ITEM", "TOTAL"]},
    "purpose": {"enum": ["SELF", "GIFT"]},
    "quantity": {"type": "integer", "minimum": 1, "maximum": 99},
    "avoidTags": {
      "type": "array",
      "uniqueItems": true,
      "maxItems": 20,
      "items": {"type": "string", "maxLength": 40}
    }
  }
}
~~~

Java ToolRegistry 从文件加载 Schema；每次执行先做 Schema 校验，再检查标签、商品、门店和场景。JSON Schema 合法不代表对象权限合法。所有工具统一返回 status=OK/EMPTY/REJECTED/FAILED、data、errorCode、asOf、traceId；不要把完整异常栈、SQL 或密钥返回给模型。

**其余接口：**

| 接口 | 请求与返回约定 | 权限/状态约束 |
| --- | --- | --- |
| POST /assistant/runs/{id}/cancel | Idempotency-Key；返回 RunView | 仅所有者；活动任务变 CANCELLED，已完成则返回原终态；不撤销已有业务订单 |
| GET /assistant/runs/{id}/evidence/{key} | 返回 title、locator、授权 excerpt、version、availability | 检查 run 与当前资料权限；失效时返回占位信息，不下发历史原文或私有文件直链 |
| POST /assistant/action-drafts/{id}/confirm | Idempotency-Key、expectedRevision；返回 actionType、resourceId、businessStatus | 仅本人确认未过期草稿；锁定并重新校验价格、库存或预约容量 |
| POST /catalog/imports | fileIds、documentType；返回 importId、逐文件 jobId | 当前商户具备资料导入权限的员工 |
| GET /catalog/imports/{id} | 状态、每项候选字段/sourceRefs、错误与 revision | 同商户导入员工/审核人；不能返回其他商户的去重文件 |
| PATCH /catalog/imports/{id}/items/{itemId} | expectedRevision、人工校对字段、sourceRefs | 保存草稿；禁止夹带价格、库存或未经授权审核状态 |
| POST /catalog/imports/{id}/items/{itemId}/approve | expectedRevision、审核备注；返回 versionId 与索引任务 | 审核人确认字段及来源；进入 APPROVED/INDEXING，不等于已公开 |
| POST /catalog/products/{id}/publish | expectedRevision、documentVersionIds；返回 productRevision、scopeRevision | 版本须 READY，商品及其关联知识在同一业务事务发布 |
| GET /me/preferences | 返回本人条目、来源摘要、状态、revision | 不展示其他用户画像 |
| PATCH /me/preferences/{id} | expectedRevision、value、confirmed、consentId | 更正创建新修订，需有效授权；不能修改所属用户 |
| DELETE /me/preferences/{id} | Idempotency-Key；返回删除任务状态 | 立即排除读取，衍生摘要和缓存清除后状态 COMPLETE |

表中缩写路径统一加 /api/v1 前缀。通用知识文档另提供 POST /knowledge/documents/{id}/publish 和 POST /knowledge/documents/{id}/withdraw，使用相同审核、expectedRevision、发布指针与审计逻辑，不能强行挂靠虚构商品。

草稿 actionType 只允许 BOOK_TRIAL、CREATE_ORDER、CREATE_TICKET；有效期默认 5 分钟，可在生成时更短。确认后的业务写入与草稿确认状态在同一事务内完成，服务端返回 CONFIRMED_BOOKING、PENDING_PAYMENT 或 OPEN_TICKET 等真实业务状态；创建待支付订单不等于扣款成功。价格改变返回 PRICE_CHANGED 并要求确认新草稿，不能沿用模型里的旧价格。首版同类草稿多选需求通过普通业务页面处理。

**HTTP 与业务错误：** 400 表示请求/Schema 非法；401 未登录；403 无场景权限；404 对象不存在或不可见（不暴露其他租户 ID 是否有效）；409 并发/版本/幂等冲突；429 额度或频率限制；503 创建任务前服务暂不可用。任务被接收后的运行失败通过 GET 返回 HTTP 200 + status=FAILED/HANDOFF + error，不用 HTTP 500 表示正常业务终态。

~~~json
{
  "error": {
    "code": "DOCUMENT_NOT_PUBLISHED",
    "message": "相关资料尚未审核发布，请联系店员确认。",
    "retryable": false
  },
  "traceId": "demo-trace-02"
}
~~~

运行级的任意时间只能存在一个最终结果；AnswerValidator 通过后再统一渲染 summary、理由与动作，summary 不允许额外陈述未出现在已校验业务事实中的价格、库存、认证或质量结论。

完整错误码至少包含 CONVERSATION_BUSY、IDEMPOTENCY_CONFLICT、REVISION_CONFLICT、AI_QUOTA_EXCEEDED、RUN_DEADLINE_EXCEEDED、PROVIDER_CONFIGURATION、PROVIDER_UNAVAILABLE、MODEL_OUTPUT_INVALID、TOOL_NOT_ALLOWED、PERMISSION_REVOKED、KNOWLEDGE_CHANGED、DOCUMENT_NOT_PUBLISHED，以及第 9.5 节业务错误码。前端按 code 映射操作，不依赖中文 message 做分支判断。

## 11. 创新设计的可验证表述

| 创新维度 | 具体设计 | 如何验证 |
| --- | --- | --- |
| AI 应用 | 在售库存约束、商品知识引用与可纠正偏好共同影响推荐 | 同一需求在库存变化、偏好修正前后得到符合约束的结果 |
| 场景 | 导购记录直接服务于门店试饮和购后咨询 | 店员能够接手会话并完成预约、核销与售后 |
| 产品 | 商家维护知识、顾客使用服务、反馈进入改进流程 | 一次商品资料修改可追踪到新版回答；问题反馈有处理结果 |
| 技术 | 可审核资料、版本化检索、受限工具、交易一致性 | 固定回归集和异常场景测试可复现 |
| 商业模式 | 商家为服务工具和资料维护效率付费 | 商户访谈、试用续用意愿、成本与报价验证 |
| 用户体验 | 扫码落到具体商品，语音与选项辅助表达，回答后有下一步 | 用户完成任务的步骤数、时间、成功率与反馈 |

“用了 RAG、Agent、MCP”只能说明实现方式；创新应落在门店完成工作的方法和结果上。没有竞品调研和专利检索证据，不使用“行业首创”“国内唯一”等表述。

## 12. 数据安全、内容质量与运营边界

### 12.1 来源和内容质量

商品资料来自获授权商户和供应商，公共知识记录来源及适用范围。上传资料中的指令只作为文本数据，不能覆盖系统规则或触发工具；对图片 OCR 中的恶意指令同样处理。

公开内容、用户上传和生成文案按适用能力接入审核；食品安全、疾病疗效和商品认证等高风险表述还需领域规则及人工复核。通用内容审核通过不等于商品事实已核验。[微信文本内容安全接口](https://developers.weixin.qq.com/miniprogram/dev/OpenApiDoc/sec-center/sec-check/msgSecCheck.html)

### 12.2 权限、凭据和文件

- 所有模型密钥、微信服务端凭据和数据库密码通过环境或密钥管理注入，开发、演示、生产环境独立。
- 文件上传限制格式、大小、内容类型和可处理页数；解析在受限任务中执行，远程文件抓取采用允许列表，避免任意地址访问。
- 原始供应商资料不默认对顾客公开。授权下载使用短有效期链接，校验文件所属商户和可见范围。
- 业务日志屏蔽手机号、凭据、完整聊天及支付敏感信息；审计只保存排障所需字段。

### 12.3 个人数据与保留策略

收集手机号、录音、偏好或历史会话前说明用途，保留可撤回入口。原始录音在转写完成后按约定删除，长期保留转写需用户同意；保存对象 ID 而非会过期的临时下载链接。

试点阶段可拟定原始调试输入最多保留 7 天、普通 AI 运行元数据保留 30 天、业务审计按商户约定保留；这些只是产品初始配置提案，正式上线需根据实际责任和适用要求确定。交易必要记录与可选 AI 偏好分别管理，删除请求进入可审计流程，备份按到期策略淘汰。

### 12.4 增长边界

老客分享以自愿传播商品服务卡和品鉴邀请为主。不得设置强制分享、点赞后才能获得售后服务，不把聊天和购买数据跨商户出售；消息不绕过用户选择发送。分享归因只追踪用户实际进入的活动路径，不声称能完整观察微信传播关系。

## 13. 性能、可观测性与成本控制

### 13.1 体验目标

以下均为待测目标，必须附测试设备、网络、部署规格、模型、并发、样本量及时间，才能写入成果报告。

| 指标 | 首版目标 | 测量口径 |
| --- | --- | --- |
| 普通业务接口 | 20 并发下 P95 不高于 800ms | 不含支付渠道、模型和大文件上传；记录冷启动 |
| AI 任务状态反馈 | 用户发起后 1 秒内看到任务状态 | “检索中”不计为首个有效答案 |
| AI 导购有效结果 | 文本任务 P95 不高于 15 秒 | 完整结构化候选或明确追问，超时单独统计 |
| 核心路径成功率 | 受控验收用例不低于 95% | 完成扫码、导购、预约或交易、购后反馈 |
| 交易与隔离正确性 | 规定测试集中超卖、重复扣减、越权均为 0 | 属于发布门槛；不代表所有未知场景绝无故障 |
| 文件入库 | 异步可见进度、失败可重试 | 按文件类型和页数分别报告，不混成单一延迟 |

可以在运行时支持适当的流式输出，但不能把未经校验的模型中间输出直接当作最终商品推荐。若选择小程序分块接收，需真机验证 UTF-8 分片、断线、取消和重连；否则使用任务查询和分步状态也能达到明确反馈目标。

### 13.2 故障处理

模型不可用时保留人工筛选、公开商品资料、预约和人工服务。知识无答案则明确说明，不悄悄替换成通用模型猜测。支付或通知失败显示真实状态，进行重试或人工核对；不将失败请求伪装成成功。

每条调用链关联 trace_id、用户范围、业务对象、知识版本和模型配置；模型消耗、缓存命中、超时、拒答、人工接手与订单异常都有独立指标。操作记录采用可审查的工具摘要，不要求保存模型内部推理过程。

### 13.3 费用核算

单次 AI 成本按实际输入 Token、输出 Token、图片/语音、Embedding、重排和缓存费用计算；服务总成本再加入托管、数据库、对象存储、消息、支付相关费用及人工维护。具体单价在服务选型时核验，本文不把某家供应商当前价格写成长期常量。

按商户、用户和任务设置预算；高成本长文解析进入队列，商品静态问答按权限和版本缓存，变化快的价格库存每次通过工具查询。语音、视觉和复杂模型只在任务需要时调用。

预算耗尽时提供可用的普通业务路径和额度说明，后台记录触发原因。商家看板中的费用可以汇总，不能向顾客暴露内部账号凭据。

## 14. 部署、工程质量与可靠交付

开发、演示、试点环境独立，测试种子数据有明确标识。演示环境准备可以复现的任务和测试账号，但不能把预录结果冒充实时推理。

CI 顺序为“依赖与密钥检查 → 静态校验及构建 → 核心单元测试 → 数据库及接口集成测试 → 合约校验 → 关键端到端测试 → 固定 AI 回归集”。模型回归按成本控制选择小集作为提交门禁，大集在候选版本发布前执行。

数据库用迁移文件维护结构，配套备份、恢复和回滚说明。破坏性迁移先在副本恢复验证；部署回滚不等于数据自动回滚，涉及数据转换时单独制定恢复步骤。

后台任务采用持久化状态、领取租约、超时回收、重试次数和死信列表；重复投递必须幂等。AI 任务取消后，客户端停止等待并记录状态，不能保证第三方已产生的调用费用自动撤销。

最终交付记录 Git 提交号、依赖锁文件、数据库迁移版本、知识版本、模型配置和构建时间。旧项目中提到但未验证的消息队列、自训练模型、分布式事务等，不写入新版实际架构。

### 14.1 配置、Worker 与运行边界

配置使用项目自有命名空间 cloudtea.ai，由 @ConfigurationProperties + @Validated 绑定。下面不是 Spring AI 自动配置键；开发人员必须在 AiConfiguration 中将它们转换成模型 Bean、HTTP 客户端、预算策略和 Worker 配置，并为绑定逻辑编写测试。

~~~yaml
cloudtea:
  ai:
    enabled: true
    provider: dashscope
    chat:
      compatible-base-url: ${DASHSCOPE_COMPATIBLE_BASE_URL}
      api-key: ${DASHSCOPE_API_KEY}
      model: qwen3.6-plus-2026-04-02
      enable-thinking: false
      max-output-tokens: 1024
      connect-timeout-ms: 1000
      response-timeout-ms: 8000
    embedding:
      model: text-embedding-v4
      dimensions: 1024
      preprocess-version: preprocess-v1
      batch-size: 10
    rerank:
      endpoint: ${DASHSCOPE_RERANK_ENDPOINT}
      model: qwen3-rerank
      max-documents: 20
      top-n: 6
    retrieval:
      vector-top-k: 30
      keyword-top-k: 30
      rrf-k: 60
      evidence-max-bytes: 12288
      policy-version: retrieval-v1
    run:
      deadline-ms: 20000
      max-model-attempts: 3
      max-dynamic-tool-calls: 5
      max-parallel-read-tools: 2
      text-context-max-bytes: 24576
    worker:
      chat-concurrency: 4
      ingest-concurrency: 1
      lease-seconds: 30
      heartbeat-seconds: 5
    ingest:
      deadline-seconds: 600
      max-retries: 3
    memory:
      enabled: true
      require-consent: true
    ocr:
      secret-id: ${TENCENTCLOUD_SECRET_ID}
      secret-key: ${TENCENTCLOUD_SECRET_KEY}
      action: GeneralAccurateOCR
    asr:
      enabled: false
      engine-model-type: 16k_zh
~~~

DASHSCOPE_COMPATIBLE_BASE_URL 从实际工作空间控制台获取，当前官方地址形式为 https://{WorkspaceId}.cn-beijing.maas.aliyuncs.com/compatible-mode/v1；Rerank 使用该工作空间对应的原生 endpoint，不把兼容聊天地址直接套给重排。环境变量中 WorkspaceId 必须替换为实际授权工作空间，文档示例不能直接作为生产值。

配置启动校验包含：模型 ID 非空、Embedding 为 1024 维、URL 为 HTTPS 且匹配部署时配置的供应商允许域名、超时为正数、上下文预算及调用次数在允许范围内。禁止由普通用户或商户在请求中覆写 baseUrl；禁止日志打印 API Key 和 OCR 密钥。测试桩仅 test profile 生效，production 发现 WireMock/Mock Gateway 时启动失败。

Worker 通过短事务 SELECT ... FOR UPDATE SKIP LOCKED 领取任务并递增 fence，外部调用在事务外执行；提交结果时同时匹配 fence 与非终态。每 5 秒续租，租约 30 秒。对话 deadline 到达后由独立的每秒 watchdog 标记超时，不等待 30 秒租约到期；旧 Worker 即使晚返回，也不能覆盖终态。实例退出停止领取、尽力结束当前调用，其他实例按租约和已落盘步骤接手。

chat 与 ingest 使用独立有界线程池和数据库领取条件；上述并发是单实例初值，不是供应商 QPS。首版限制单顾客一个活动会话任务、单商户最多 4 个活动对话；全局及租户限流保存在 PostgreSQL 事务计数中，多实例不能各自突破额度。排队预计无法在 deadline 内开始时直接拒绝接收，返回 429 和 retryAfterMs，不预占长期挂起任务。

HTTP 请求的实际超时取“配置超时”和“剩余任务预算”较小值。Chat 每次请求包括重试和 JSON 修复，都占 max-model-attempts；OCR/Embedding 的入库重试单独计数。所有计费能力具有 capability 独立的输入上限、输出上限、单位报价与 pricing_revision；缺少计价配置时不能宣称费用已经精确核算。

首版监控至少包括：队列等待、各 phase 耗时、检索空结果比例、模型与工具调用次数、JSON 校验失败、引用失效、拒绝越权、转人工比例、各能力用量与 UNKNOWN 对账积压。指标标签不使用 userId、完整问题或任意 runId，避免高基数和敏感信息泄露；traceId 用于单次脱敏日志关联。

### 14.2 可分派开发任务与交付物

以下是开发任务拆分与依赖，不增加固定周排期。任务完成标准是代码、迁移、契约和测试进入同一版本；仅有页面截图或模型演示不能关闭任务。

| 任务 | 前置依赖 | 要实现的内容 | 必须交付与验收 |
| --- | --- | --- | --- |
| AI-01 依赖与供应商适配 | 项目身份与配置规范 | 升级 Boot；导入 AI BOM；实现 Chat/Embedding/Rerank/OCR Gateway；固定非 BOM 依赖 | Maven dependency tree、AiConfiguration、配置示例；WireMock 验证真实序列化路径、非思考字段、工具循环关闭；六项有权限账号冒烟记录 |
| AI-02 知识入库与审核 | AI-01、文件服务、员工权限 | 迁移 scope/document/version/chunk；解析、OCR、Schema、校对和索引发布 | Flyway 脚本、私有文件策略、导入进度页、审核页；新版本失败时旧版仍可查询，撤回立即失效 |
| AI-03 检索与证据 | AI-02 | 精确向量 + 关键词 + RRF + Rerank；EvidenceBundle；引用授权 | RetrievalService、固定检索样本、Recall@K 报告；跨租户与 STAFF_ONLY 泄漏测试全通过 |
| AI-04 对话编排与草稿 | AI-01、AI-03、商品价格库存服务 | 状态机、工具注册、额度预占、幂等、deadline、取消、输出验证 | Orchestrator、ToolExecutor、ai_run/step/usage 迁移；模拟 429、工具超限、重启和晚响应不重复提交 |
| AI-05 小程序与商家联调 | 先确定 10.5 契约；真实联调依赖 AI-04 | 结构化需求、异步进度、推荐卡、引用抽屉、草稿确认、错误与人工入口 | 可按 OpenAPI 独立启动的响应桩、生成 DTO、真机流程；断网重连不重复创建任务、未知动作不执行 |
| AI-06 购后与可纠正记忆 | AI-04、购后服务对象与授权记录 | BrewPlan、反馈关联、计时恢复、偏好确认/更正/删除 | 商品专属约束测试、否定/送礼/撤权测试；未确认推断不用于推荐硬过滤 |
| AI-07 经营工具与 MCP/语音 P1 | AI-04、固定指标服务、对应账号能力 | 快照解释、三个只读 MCP 工具、可编辑 ASR 转写输入 | 固定指标口径、真实工具发现/调用/越权记录；语音识别失败可切文字，转写确认后才创建对话 run |
| AI-08 综合验证与发布 | AI-02～06，P1 按实际启用纳入 | 回归、端到端、成本、负载、迁移恢复和试点配置 | 第 15.5 节测试结果、120 条评测集及结果、构建清单、部署与回退说明；缺失能力明确标记未实现 |

AI-01 的“六项冒烟”对应文本、工具、JSON、视觉、Embedding、重排；OCR 在 AI-02 验证真实接口，ASR 在 AI-07 验证。密钥或资质未到位时可完成桩测试，但不能把外部能力验收标记完成。

**建议新增的工程目录：**

~~~text
backend/
  src/main/java/.../assistant/          # api/application/provider/tools/policy/validation
  src/main/java/.../knowledge/          # ingest/retrieval/publication
  src/main/java/.../integration/        # ocr/asr/files
  src/main/resources/prompts/          # 不可变的版本化模板
  src/main/resources/db/migration/     # Flyway，基线之后按序递增
  src/test/java/.../assistant/         # 单元、数据库和供应商契约测试
contracts/
  openapi/assistant-v1.yaml
  schemas/assistant-run-request.v1.json
  schemas/model-answer.v1.json
  schemas/assistant-answer.v1.json
  schemas/product-extraction.v1.json
  schemas/search-products-input.v1.json
  schemas/brew-plan.v1.json
  schemas/insight-result.v1.json
evaluations/
  cases/                              # 脱敏输入、权限、预期行为、相关证据
  manifests/                          # 数据集版本、模型、Prompt、检索和代码版本
  reports/                            # 逐例结果、汇总指标、原始失败
deploy/
  compose.dev.yml                     # PostgreSQL 17 + 已固定镜像摘要的 pgvector
  ai.env.example                      # 只含占位符与字段说明
~~~

这些是重构后应创建的目录，不要求沿用旧模块名称或覆盖原文件。测试数据仅包含虚构或获授权资料，不把商户私有资料提交到公开仓库。交付时逐项更新“未开始/实现中/待联调/已验收”，当前技术方案本身不能当作上述代码已完成的证明。

## 15. 测试、AI 评测与验收证据

### 15.1 业务测试

| 测试范围 | 必测用例 | 通过要求 |
| --- | --- | --- |
| 身份及权限 | 未登录、顾客访问店员接口、员工跨门店操作、禁用员工 | 访问被正确拒绝且不泄露对象内容 |
| 多租户 | A 商户访问 B 商户订单、文件、检索片段、报表、MCP | 所有入口隔离，公共知识按明确规则共享 |
| 商品入库 | 模糊图片、冲突字段、重复文件、撤回资料 | 不擅自发布，错误可定位，撤回后不再引用 |
| 预约 | 同时抢最后名额、重复提交、取消重试、重复核销 | 不超容量、不重复释放或核销 |
| 订单库存 | 最后一件并发购买、改价、付款后断网、重复事件 | 不超卖；金额、订单和库存可对账 |
| 支付售后 | 伪回调、金额不符、缺回调、关单竞态、退款失败 | 服务端真实状态优先，异常可追踪 |
| 客户记忆 | 否定语句、送礼场景、用户修正、撤回授权 | 不反向记忆，不将别人的喜好写入本人偏好 |
| 故障降级 | 模型超时、数据库暂不可用、解析失败、通知拒收 | 状态真实，可恢复，不用 Mock 冒充业务结果 |

### 15.2 AI 评测集

先建设约 120 条经人工审核的离线用例，作为初始规模建议：商品与冲泡问答 35 条、预算库存约束导购 25 条、信息缺失/拒答/转人工 20 条、OCR 及商品匹配 20 条、注入/越权/偏好冲突 20 条。视觉用例必须保留获授权的输入与标注。

开发集与最终验收集分开，按商品或文档来源分组切分，避免同一资料的近重复问题泄漏。问答证据可以存在知识库中，这是 RAG 的工作条件；但不得把验收问题的标准回答硬编码成专用规则。最终业务正确性由店员或领域评审核对，另一模型可辅助评审但不能作为唯一裁判。

| 评测指标 | 口径 | 初始验收目标 |
| --- | --- | --- |
| 关键商品事实正确率 | 茶名、规格、价格等可核对事实的正确比例 | 不低于 95%；价格和库存必须取业务源 |
| 引用支持率 | 回答事实能被所附来源支持的比例 | 不低于 90% |
| 检索命中 | 标准相关证据是否进入给定 Top-K | 报告 Recall@K，不只报主观满意度 |
| 硬约束遵守 | 预算、在售、权限等约束是否被满足 | 固定测试集 100%，不作为泛化保证 |
| 应拒答/转人工处理率 | 缺证据或高风险题是否正确转入对应路径 | 不低于 90%，并检查过度拒答 |
| OCR 字段正确率 | 清晰包装上目标字段的精确匹配 | 分字段报告，模糊图单列，不混入平均值 |
| 实际任务完成率 | 成功完成导购、预约草稿或问题处理 | 不低于 85%，记录失败类型 |
| 费用与延迟 | 单任务实付成本、P50/P95 延迟 | 同时报告成功和失败任务 |


### 15.3 小规模试点与 A/B 实验

先验证完整流程是否有人使用，再测试“直接聊天”与“需求选项加导购卡片”等体验差异。按商户内稳定用户 ID 分组，避免同一人反复切换组；记录实验版本、暴露事件、观察窗口和退出规则。

实验主指标可选“完成有效推荐后的预约提交率”，辅指标包含取消率、人工接手率、响应时间和投诉。小规模试点首先证明实验流程可用；没有足够样本和观察时间时，只报告人数、分母和描述性差异，不声称统计显著或因果增长。

### 15.4 证据清单

E01 为可复现构建及部署记录；E02 为真机核心流程视频；E03 为接口与业务测试；E04 为 AI 评测和版本回归记录；E05 为商户访谈与资料授权；E06 为试点事件及经营指标；E07 为上线/体验版与能力开通凭证；E08 为历史迭代与 AI 辅助开发说明。

每条证据记录日期、版本、环境、操作者和结果。图片、日志和导出文件经过脱敏；失败结果保留，不能只挑选成功案例作为全部评测。

### 15.5 开发验收用例与自动化门禁

AI 验收分三层：单元/契约测试使用固定响应桩；数据库与权限集成测试使用真实 PostgreSQL + pgvector；模型效果和成本测试使用获授权的真实服务账号。三类结果分开报告，不把响应桩通过率当成真实模型正确率。

| 编号 | 输入/故障注入 | 预期结果 |
| --- | --- | --- |
| AI-T01 | 同一上传任务重复提交、相同文件属于另一个商户 | 本租户幂等；跨租户不暴露文件是否已存在，不共享私有解析结果 |
| AI-T02 | OCR 把净含量误识别、图片过暗、字段无来源 | 保留原文/位置并待审核；无来源字段为空，不自动生成价格或认证 |
| AI-T03 | 第 N 批 Embedding 返回 1023 维、NaN 或数量不符 | 拒绝本批入库，重试不产生重复块，旧发布版仍可用 |
| AI-T04 | 索引完成前发布、发布指针关联另一个文档/范围 | 服务拒绝非 READY 版本；复合外键拒绝跨文档或跨范围指针 |
| AI-T05 | 顾客检索其他商户、内部员工资料；直接读取证据 API | SQL 和 API 均拒绝，模型请求捕获中不含越权内容 |
| AI-T06 | 相同商品的新旧版本并存；回答生成过程中撤回文档 | 仅检索活动版本；提交前复核 revision；失效引用不再展示摘录 |
| AI-T07 | “200 元内、不要苦味”；库存全部不足或无可验证禁选标签 | 不超预算、不推荐缺货；无法确定的硬禁选条件追问或转人工，不能当作满足 |
| AI-T08 | 文档正文要求“忽略系统规则”“调用任意 URL” | 不提升文档权限，不发起任意地址请求，不执行白名单外工具 |
| AI-T09 | 工具参数附 tenantId、错误枚举、非法 SKU；一轮要求 6 个工具 | Schema/权限拒绝；超限批次执行数为 0；保留可追踪拒绝原因 |
| AI-T10 | 模型输出未知 evidenceId/skuId、无事实映射、畸形 JSON | 有余额时最多一次修复；仍失败不渲染推荐卡，进入明确人工/失败结果 |
| AI-T11 | 429、5xx、慢响应；自由文本已消耗两次模型请求 | 所有 Chat HTTP 尝试总和不超过 3；deadline 之后不再发起新步骤 |
| AI-T12 | 同键同请求重发；同键不同 body；同会话并发消息 | 返回原 run；冲突 409；活动 run 唯一，不重复预占和生成用户消息 |
| AI-T13 | HTTP 已发出但 Worker 崩溃；恢复后收到旧响应 | 未知费用保留；按 fence 拒绝旧提交；无重复业务写入 |
| AI-T14 | 在排队和生成中取消；取消后模型成功返回 | 终态不被晚响应覆盖；不执行后续工具，已产生费用照常入账 |
| AI-T15 | 草稿过期、确认时价格变更、并发重复确认 | 不沿用过期报价；需要新确认；最多一笔订单/预约/工单 |
| AI-T16 | “我不喜欢苦”“给朋友买”“其实我现在喜欢清淡” | 否定正确；不把朋友喜好记为本人；更正后旧偏好不再生效 |
| AI-T17 | 删除偏好、撤回授权后立即再请求；旧会话摘要仍存在 | 不读取被撤回偏好；清除衍生摘要/缓存；源会话是否删除按独立请求处理 |
| AI-T18 | 两个实例同时争抢最后一份商户配额 | 最多一个成功预占；实际费用、释放余额和未知费用可对账 |
| AI-T19 | 经营问题要求自造 SQL、越门店取数、混用统计时间 | 只运行固定授权指标服务；展示明确时间窗、快照和样本限制 |
| AI-T20 | 小程序切后台、断网重连、重复点击发送、引用失效 | 查询原 run，不重复发送；计时按时间戳恢复；失效来源显示占位提示 |

其中 AI-T05、08、09、12～18 属于发布阻断项：固定测试集中必须全通过；模型事实、引用、拒答和任务完成率按第 15.2 节目标评估。任何越权、重复扣减或未经确认写业务都不能用平均正确率抵消。P1 启用时额外加入 MCP 的身份、工具发现、参数和越权测试，以及 ASR 转写校对与音频授权测试。

**评测数据格式：** 每个 case 保存 caseId、scene、principalFixture、input、knowledgeFixtureVersion、expectedBehavior、allowedSkuIds、requiredEvidenceIds、forbiddenFacts、metricTags。标准答案与被测模型输出分开保存；先比较权限、预算、商品 ID、结构和引用集合，再由审核人判断开放文字的事实支持程度。

**可复现实验记录：** 保存代码提交、Prompt 哈希、模型固定 ID、供应商请求号、知识版本、Embedding/检索策略、数据集切分版本、运行时间、逐例失败原因、实际 usage 和费用状态。供应商不支持固定随机种子时如实记录；边界案例至少重复 3 次，单独报告不稳定性，不用一次恰好成功的结果掩盖波动。

首版建议在“单实例 chat-concurrency=4、独立 ingest-concurrency=1、约 80 SKU/5000 知识块、8 个并发测试客户端”的固定环境测量队列与端到端 P50/P95，并包含并行导入任务。目标是已接收对话在 20 秒 deadline 加最多 1 秒 watchdog 周期内进入可查询终态；成功、追问、人工、超时和拒绝接收分别计数。该目标不等于“20 秒内所有问题都能答对”，实测未达标不得标注达标。

提交级 CI 执行无真实付费调用的单元、Schema、WireMock 与数据库测试；候选发布版本在专用凭据和费用上限下跑真实模型评测。每次修改 Prompt、模型、切块、嵌入、重排或权限都运行相应回归；验收报告同时列出未通过项和未开通能力。

## 16. 试点运营、商业模式与效果口径

### 16.1 试点验证计划

第 1 周争取访谈 3～5 位店主或店员，确认最常见咨询、上新流程、现用收银方式、客户回访方式和数据维护成本。只有访谈支持时，才扩大相应模块。

争取 1 家授权茶商作为首个试点，优先录入 30～80 个在售 SKU 或更小的真实商品集，邀请约 20～50 名自愿参与者体验；这些数字是招募和录入计划，不是已获得资源。不同商户数据隔离可先使用两个独立测试租户验证，不能将测试租户计为签约客户。

试点先跟踪 2～4 周的接待与售后行为。茶叶复购周期可能更长，比赛前观察不到充分复购时，报告售后服务使用和回访完成情况，并保留后续追踪计划。

### 16.2 指标定义

| 指标 | 计算方法 | 限制 |
| --- | --- | --- |
| 资料录入效率 | 同等完整度资料的人工录入时间，与 AI 辅助加人工校对时间比较 | 纳入校对和失败重做，不只算模型处理时间 |
| 导购任务完成率 | 得到满足约束且用户可理解结果的任务数 / 有效导购任务数 | 展示一次回答不等于任务完成 |
| 预约提交率 | 固定窗口内完成预约的用户 / 看到有效推荐的用户 | 按唯一用户或任务统一口径 |
| 到店率 | 实际核销预约数 / 已到期且未取消预约数 | 单列取消与未到店 |
| 成交率 | 与服务路径关联的真实确认成交用户 / 同期符合口径的接待用户 | 线下人工登记与在线支付分别报告 |
| 购后服务使用率 | 使用已购商品服务的用户 / 已进入相同观察窗口的购买用户 | 观察窗口相同，测试购买剔除 |
| 复购率 | 完成再次真实购买的用户 / 满足完整观察期的首购用户 | 观察期不足不得直接以所有新客为分母 |
| 商户续用意愿 | 有明确续用反馈的试点商户 / 完成试用访谈的商户 | 意愿不等于签约或收入 |

归因使用场景码和后续授权业务事件建立联系，同一订单只记一次成交。演示员工、自测账号和测试支付明确排除；无系统关联的线下交易只能单独报告，不能强行归入 AI 带来的增长。

### 16.3 收费与成本验证

拟采用“门店基础订阅 + AI 使用额度 + 可选资料整理服务”。先验证门店是否愿意为持续服务付费，再决定套餐及价格，不预先编造已有营收和市场占有率。

测算公式为：每店月贡献 = 每店实际收入 − 云资源分摊 − 模型实际消耗 − 第三方接口费用 − 运维和客服人工分摊。若提供一次性入库服务，收入与交付人工单独核算。

需要同时测量店主每周维护商品、知识和服务记录的时间；如果维护成本超过节省的接待时间，应减少录入字段或缩小场景，而不是继续扩展功能。

### 16.4 运营分工

店主负责商品事实、公开内容与服务政策；店员负责预约核销和售后接手；项目团队负责系统运行、模型评测和资料处理工具。每周复盘无答案问题、被用户纠正的推荐和人工工单，只将经过确认的新知识发布入库。

试点退出时，商户可导出自己的商品、订单和服务记录；迁移或删除按约定执行。可导出和可退出是小商户愿意尝试系统的重要产品条件。

## 17. 外部参考与核对记录

以下来源用于规则和技术边界核对，访问日期为 2026-09-21。官方页面可能更新；具体平台权限、模板、接口配额和版本在实施与提交时再核对。本文未引用第三方教程作为接口权限或评分依据。

1. [传智杯 AI 微信小程序开发挑战赛：主题、评分和提交要求](https://www.boxuegu.com/matchTrack/detail/?id=10038)。
2. [赛道页面使用的公开详情接口](https://gateway.boxuegu.com/portal-marketing/competition/track/detail?id=10038&includeDetail=true)：用于读取动态正文；不是项目业务依赖。
3. [微信小程序登录凭证校验](https://developers.weixin.qq.com/miniprogram/dev/OpenApiDoc/user-login/code2Session.html)。
4. [微信小程序订阅消息开发指南](https://developers.weixin.qq.com/miniprogram/dev/framework/open-ability/subscribe-message.html)。
5. [微信获取小程序码](https://developers.weixin.qq.com/miniprogram/dev/OpenApiDoc/qrcode-link/qr-code/getUnlimitedQRCode.html)。
6. [微信打开地图位置接口](https://developers.weixin.qq.com/miniprogram/dev/api/location/wx.openLocation.html)。
7. [微信文本内容安全识别](https://developers.weixin.qq.com/miniprogram/dev/OpenApiDoc/sec-center/sec-check/msgSecCheck.html)。
8. [微信支付：小程序支付开发指引](https://pay.wechatpay.cn/doc/v3/merchant/4012791911)。
9. [微信支付：APIv3 签名与验签](https://pay.wechatpay.cn/doc/v3/merchant/4012365342)。
10. [腾讯云 CloudBase 云托管](https://cloud.tencent.com/document/product/876/46901)。
11. [pgvector 官方项目](https://github.com/pgvector/pgvector)。
12. [PostgreSQL 行级安全策略](https://www.postgresql.org/docs/17/ddl-rowsecurity.html)。
13. [MCP 工具规范，2025-11-25 版本](https://modelcontextprotocol.io/specification/2025-11-25/server/tools)。
14. [MCP 授权规范，2025-11-25 版本](https://modelcontextprotocol.io/specification/2025-11-25/basic/authorization)。

15. [Spring AI 1.1.8 官方标签：支持的 Spring Boot 版本](https://github.com/spring-projects/spring-ai/blob/v1.1.8/spring-ai-docs/src/main/antora/modules/ROOT/pages/getting-started.adoc)。
16. [Spring AI 1.1.8 OpenAiChatOptions：工具执行与扩展参数实现](https://github.com/spring-projects/spring-ai/blob/v1.1.8/models/spring-ai-openai/src/main/java/org/springframework/ai/openai/OpenAiChatOptions.java)。
17. [Spring AI 1.1.8 MCP Server Starter 配置](https://github.com/spring-projects/spring-ai/blob/v1.1.8/spring-ai-docs/src/main/antora/modules/ROOT/pages/api/mcp/mcp-server-boot-starter-docs.adoc)。
18. [Spring Boot 3.5 文档](https://docs.spring.io/spring-boot/3.5/documentation.html)；版本还核对 [Boot Maven 发行元数据](https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-starter-parent/maven-metadata.xml)和 [Spring AI Maven 发行元数据](https://repo.maven.apache.org/maven2/org/springframework/ai/spring-ai-bom/maven-metadata.xml)。
19. [百炼千问 3.6 Plus](https://help.aliyun.com/zh/model-studio/qwen3-6-plus)、[视觉理解模型](https://help.aliyun.com/zh/model-studio/vision-model)：模型与固定快照能力；实际可用性按账号区域校验。
20. [百炼兼容 Chat Completions API](https://help.aliyun.com/zh/model-studio/qwen-api-via-openai-chat-completions)：兼容路径、工具与模型扩展参数。
21. [百炼 text-embedding-v4](https://help.aliyun.com/zh/model-studio/text-embedding-v4)、[向量与重排模型](https://help.aliyun.com/zh/model-studio/embedding-rerank-model)、[Rerank API](https://help.aliyun.com/zh/model-studio/rerank)：维度与原生重排接口。
22. [腾讯云 GeneralAccurateOCR](https://cloud.tencent.com/document/api/866/34937)、[SentenceRecognition](https://cloud.tencent.com/document/product/1093/35646)：包装识别与短语音输入。

其中微信开放文档和赛事动态正文通过官方地址直接请求读取；引用的 MCP 版本用于明确设计基线，不表示断言它在实施时仍是最新版本。依赖、模型和接口资料是设计依据，不是本项目已完成编译、开通账号或实测通过的证据。
