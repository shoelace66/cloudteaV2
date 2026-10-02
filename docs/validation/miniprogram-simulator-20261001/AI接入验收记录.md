# AI 接入验收记录（2026-10-02）

> 历史阶段记录：本文件保留首次真实 AI 接入时的版本、样本与测试数字；后续 ASR 选择、微信登录、当前页面及最终发布请见[发布收口索引](../release-closure-20261002/README.md)。本文中的“最终”仅指该阶段，不是最新线上版本。

本轮将用户提供的 DeepSeek 与百炼凭据注入 CloudBase Run 后端环境，前端不保存密钥，管理员页面只显示环境变量名与配置状态。此前已有图文修改、演示种子、验收截图及数据导出文件均保留；发布前另导出 [demo-data-before-ai.json](demo-data-before-ai.json)。临时数据库仍会随容器重启恢复种子，运行中新增记录不具备持久化保证。

## 配置

环境 `envofcloudtea-d5gzdwmw52e1d5aeb`，服务 `cloudtea-api`，仍为 1 核 2 GB、最小实例 0、最大实例 1。AI 调用按供应商实际用量计费，没有升级云套餐或添加专用数据库、NAT 网关。

最终线上版本 `cloudtea-api-021`，MCP 查询状态为 `normal`、流量 100%，公网出口 `ENABLE`。镜像摘要为 `sha256:0eaa12a92c902d80d089fdc3927b1f9ef91eb0be911298c7443260fe14da6359`；本轮后端 JAR 的 SHA256 为 `CC6795BAE14A0A818E34EEE445B3EC8F7E5133D7F35A89A75D996EC31EC36094`。该版本在已验证运行镜像中替换本轮构建的 JAR，保留原 PostgreSQL、JRE、字体和启动脚本。

| 功能 | 服务地址 | 模型 | 后端凭据变量 |
|---|---|---|---|
| 茶顾问、管家、茶评、商家文案 | `https://api.deepseek.com` | `deepseek-chat` | `DEEPSEEK_API_KEY` |
| 茶叶外观识别 | `https://dashscope.aliyuncs.com/compatible-mode/v1` | `qwen3-vl-flash` | `BAILIAN_API_KEY` |
| 短语音转写 | 同上 | `qwen3-asr-flash` | `BAILIAN_API_KEY` |
| 语义检索向量 | 同上 | `text-embedding-v3`，1024 维 | `CLOUDTEA_EMBEDDING_API_KEY` |

百炼当前凭据已实际验证可使用上述兼容地址。后续若使用工作空间专属域名，应从该空间控制台取得 API Host，不从密钥推测工作空间 ID。

部署默认配置通过 `ExternalServiceBootstrap` 写入文本、视觉和 ASR 服务配置，只存凭据变量名；已有管理员配置不覆盖。演示数据库重新初始化时会重新写入部署默认项。因此，在管理员界面临时修改的配置也会随数据库重建丢失，需要持久化的默认修改应同步更新部署环境变量。

## 实际故障与修复

- 模型供应商直连验证成功，但云端文本、视觉、ASR 均失败；后台无密钥 HEAD 检查也返回 `UNREACHABLE`。服务的 `PublicNetStatus` 为 `DISABLE`，未能通过 VPC 路径访问外部 API。通过 MCP 将平台默认公网出口设为 `ENABLE` 后，真实业务调用恢复。配置更新会发布新版本。[CloudBase 公网出访说明](https://docs.cloudbase.net/run/deploy/networking/egress)
- 首次新镜像发布在应用就绪前被平台判为失败；保留旧版本流量，调整启动探测初始等待为 60 秒后重新发布成功。
- 百炼 Qwen ASR 使用 `/chat/completions` 的 `input_audio` 数据格式，增加独立适配器，保留原通用 ASR 与腾讯 ASR 路径。[百炼 ASR 文档](https://help.aliyun.com/zh/model-studio/qwen-asr-api-reference)
- 推荐摘要现在接收已经检索出的发布知识，并约束模型保持知识中的冲泡参数；此前只有商品价格和库存，模型可能自行补充冲泡细节。
- 管家新增购物车、地址和昵称确认卡的可核对明细；补齐新顾客页面上下文名单，继续拒绝管理员、商家入口、外部网址和路径穿越。
- 小程序出现待确认操作时滚动到确认卡，显示商品明细与两个操作按钮；遮罩阻止背景触摸，内部对话保留滚动。
- 末轮发现一次原生通道连接超时，重试后恢复。同期直连健康检查为 200，网关重试也恢复；没有把所有暂时连接异常一律归因于冷启动。

## 验证证据

[ai-live-results.json](ai-live-results.json) 保存云端业务响应；[ai-merchant-live-results.json](ai-merchant-live-results.json) 保存商家上新草稿与文案结果。所有测试交易仍为演示交易。

| 项目 | 已验证结果 | 范围 |
|---|---|---|
| 管家咨询 | 查询真实演示门店红茶 SKU、价格库存，回答包含发布知识引用 | 云端真实模型 |
| 操作确认 | 生成 `CART_ADD`，停在 `WAITING_CONFIRMATION`；原生点击确认后动作变为 `CONFIRMED`，购物车显示红茶一件 | 原生小程序云通道、实际点击与模拟器截图 |
| 茶顾问 | `SUCCEEDED`，`degraded=false`，显示在售茶品与资料入口 | 云端真实模型、模拟器截图 |
| 外观识茶 | 包装文字图片返回“无法判断”、`confidence=LOW`、`source=REAL_MODEL` | 云端及原生小程序上传；不是茶叶分类准确率验收 |
| 语音 | 三秒合成中文 WAV 转写为“请推荐一款适合日常喝的红茶。”，`requiresUserConfirmation=true` | 云端真实 ASR；不是手机麦克风验收 |
| 茶评草稿 | `source=REAL_MODEL`，不自动发布 | 本人已收货演示订单 |
| 语义向量 | 供应商返回 1024 维向量，管家成功回答无向量不可用告警 | 实际百炼接口、云端管家 |
| 商家文案 | `generationMode=MODEL`，卡片和横幅素材为 `READY` | 草稿留在待输入状态；未审核发布 |

商家文案第一轮输出被文案校验拒绝后使用标明来源的模板，第二轮真实模型生成通过；不能把模板结果记成真实模型成功。

已人工观察最终开发者工具截图：[茶顾问及知识参数](65-ai-adviser-evidence-desktop.png)、[完整确认卡](64-ai-agent-details-desktop.png)、[确认后的购物车](66-ai-cart-confirmed-desktop.png)、[识茶](62-ai-vision-desktop.png)。手机测试请使用本轮新预览二维码 [phone-preview-ai.png](phone-preview-ai.png)。旧预览包不会自动包含新的确认卡细节。最新演示数据另存 [demo-data-after-ai.json](demo-data-after-ai.json)，原有导出文件保留。

后端全量默认测试运行 166 项：120 通过、46 因未设置专用测试数据库参数而跳过、无失败。修改后另通过知识传入、页面上下文、默认配置和 Qwen ASR 的针对性测试 21 项。最终小程序管家、请求和页面行为测试 40 项通过，静态检查 19 页面、29 JavaScript 文件通过；CLI 生成新预览包成功，大小 190372 字节。

## 待验证与边界

- 用户手机的相册、拍照、麦克风权限，以及录音—转写—校对—发送完整操作待真机验证。
- 清晰干茶或叶底实拍照片的候选茶类准确性待验证；当前只验证了没有叶片时拒绝推断。
- 既有茶包装 OCR 未配置腾讯 OCR 凭据，仍不可用；与本轮茶叶外观识茶是两个入口。
- 后端 AppSecret 已于 2026-10-02 补齐，并通过原生 SDK 的真实微信 code 换会话、重复登录和权限验证，见 [后端验收记录](../ai-backend-20261002/后端接入与知识生效验收.md)。手机体验版/发布版的登录按钮及页面流程仍需前端单独验收；本文件此前的界面验证使用开发演示身份。
- 模型输出仍需顾客或店主核对；真实模型成功不代表所有内容质量和所有菜单流程均已完成验收。
- 本轮茶评草稿有扩写用户未描述感受的现象；购物车动作确认后的历史模型回答仍可能显示确认前措辞，应以动作状态和购物车业务数据为准。两项属于内容与反馈体验的后续改进，不能据此宣称输出完全可靠。

MCP 会话连接不可用时，本轮调用本机已安装 CloudBase MCP 包的同名工具处理器完成查询、配置更新与部署。
