# 2026-10-02 发布收口验收索引

本轮本地回归、三端构建、试打包解压运行及云端完整 JAR 发布后验收已完成。后端与业务回归源码基线为 `4677eaed2ff20522235976edac39634e4177b1d8`，其后补充商家库存页面的窄屏 CSS 修复并重新构建发布；最终源码以交付发布标签指向的提交为准。当前云版本为 **`cloudtea-api-029`**，真实微信登录、语音转写、知识问答及演示交易均已有本轮证据。物理手机尚未验收。

## 当前交付与本轮结果

| 项目 | 本轮结果 | 证据与范围 |
| --- | --- | --- |
| 源码范围 | 三端、统一后端、20 个注册页面；Flyway V1–V31 | 业务基线 `4677eae`，后续商家 CSS 与文档收口随最终发布标签；[当前模块与源码依据](../../diagrams/module-architecture/使用说明与核对依据.md) |
| 后端完整回归 | **202 项通过，失败 0、错误 0、跳过 0** | [后端报告](backend-tests.json)；隔离的真实 PostgreSQL/pgvector，包含数据库与协议回归 |
| 前端行为与静态检查 | **86 项通过，失败 0**；知识恢复工具另 **4 项通过**；20 页、35 个 JS 文件通过静态检查 | [前端验证报告](frontend-validation.json)；末轮 14 项请求测试是相关子集重跑，不重复加总 |
| 两个 Web 构建与发布 | 商家端、管理员端生产构建完成并发布；**6 个静态文件 SHA-256 与本机构建一致** | [公网产物核对](cloud-public.json)；包含两端 HTML、JS、CSS，后端健康为 `UP` |
| 合成评测 | **100 项通过、失败 0、20 项待外部验证** | [评测报告](local-regression.json)；关闭付费模型的本地规则评测，未把 OCR 待验证项记为通过 |
| 主业务 E2E | **11 项通过** | [主流程报告](../../evidence/e2e-report.json)；实际后端与页面 JS，小程序 wx 外壳为模拟 |
| 顾客智能体 | **5 项检查通过** | [智能体 HTTP 记录](../../evidence/customer-agent-live.json)；跨页状态、真实工单与恢复，模型关闭 |
| 商家上新工作流 | **7 项检查通过** | [工作流报告](../../evidence/merchant-workflow/verification.json)；实际浏览器、审核发布与推广归因，文案使用模板降级 |
| 库存操作 | **4 项检查通过** | [盘点浏览器报告](../../evidence/release-closure/foundation/inventory-browser.json)；重试不重复调整、盘点只入账一次、无页面异常 |
| 库存页面最终布局 | **21 组字体与窗口宽度组合无页面横向溢出** | [最终布局记录](inventory-layout-final.json)；使用实际构建、长 SKU 标签和三种字体，表格保留容器内部滚动 |
| 解压后运行 | 候选包实际解压启动通过；**商家 9 个模块、管理 5 个模块**连接实际 API 渲染通过 | [候选包运行报告](package-runtime.json)；JAR、管理员产物与最终一致。商家包早于最后窄屏 CSS 修复，小程序早于推广归因修复；最终商家产物由公网核对与发布附件的最终包校验覆盖 |
| 新小程序预览 | 当前项目 CLI 预览完成，包大小 **1,203,252 字节** | [预览与源码哈希](frontend-validation.json)、[预览信息](phone-preview-info.json)、[手机预览码](phone-preview.png)；需要预览权限，未提交审核或正式发布 |
| 本轮云端发布 | **`cloudtea-api-029` 正常，流量 100%，任务 `2275132` 已完成** | [云发布记录](cloud-release.json)；完整 JAR 在镜像构建中校验 SHA-256，不再采用 class 补丁方式 |
| 原生微信与 AI 复验 | **9 项检查全部通过** | [原生 SDK 验收](wechat-release-native.json)；真实顾客登录、越权拒绝、一次真实 ASR、已发布知识回答和引用、无向量不可用告警 |
| 云端交易冒烟 | 演示下单、收货、全退后茶柜归档、还券均通过；茶评来源 `REAL_MODEL` | [交易结果](cloud-business.json)；最终支付状态 `REFUNDED`、履约状态 `CANCELLED`，无真实扣款 |
| 最终云端浏览器 | **商家 9 模块、管理员 5 模块及券/投诉链路全部通过** | [云端浏览器记录](cloud-browser.json)；实际线上页面，无 JavaScript 异常 |
| 最终全量 ZIP | [交付发布页：contest-20261002](https://github.com/shoelace66/cloudteaV2/releases/tag/contest-20261002) | 以发布附件的 ZIP、外部 `.zip.sha256` 及最终包校验记录为准；包内 `BUILD-MANIFEST.json` 提供逐文件摘要，候选运行包不作为正式交付 |
| 物理手机 | **待用户持设备验收** | 手机型号、微信版本、登录、键盘、权限、拍摄与现场录音尚无本轮通过记录 |

上述测试分别记录覆盖范围，不把前端、数据库、模拟供应商或业务脚本的通过数量合并成“模型准确率”。V31 修正历史全退订单仍保留有效茶柜资产、方案/计时及券状态的问题；全退茶品归档，未收货的订单不会因演示种子自动拥有有效茶柜资产。

ZIP 自身摘要不能写进该 ZIP 内部文档形成循环依赖：包内 `BUILD-MANIFEST.json` 记录文件与 JAR 摘要，ZIP 外部 `.zip.sha256` 记录整包摘要，最终包校验记录作为 GitHub 发布附件单独提供。候选包验证了启动链路，JAR 与管理员产物保持一致；其商家产物早于 `.shell main { min-width: 0 }` 修复，不能再声称与最终商家包一致。小程序推广归因代码也在候选打包后变更；这些差异已保留在候选报告中，最终归档与解压文件以外部最终校验记录为准。

最终提交的 GitHub Actions 执行链接与报告同样作为发布附件提供，避免“写入 CI 结果后再次提交”形成循环。此处只陈述已有本地与云端实测，不预先声明最终 CI 已通过。

## 云端发布与真实服务验收

2026-10-02 15:23（北京时间），`cloudtea-api-029` 发布完成。服务继续使用原有 1 CPU、2 GB、最少 0 实例、最多 1 实例，原后端环境变量名集合保留，验收文件不保存密钥值。发布记录包含完整 JAR 的 `COPY`、镜像内 `sha256sum` 成功和任务 `finished`、服务 `normal`、流量 100% 的结果；公网健康检查返回 `UP`，微信配置检查返回 `READY`。

完整 JAR 共 **71,724,370 字节**，构建、候选解压包及实际启动副本 SHA-256 一致，云镜像构建也核对同一摘要：

```text
0d1c20c8df1144f4d88496d81a9bbe1f042048506c4abd544c473097bbd46044
```

依据为[云端构建与发布证明](cloud-release.json)、[候选包运行与同构件核对](package-runtime.json)、[两个 Web 公网文件核对](cloud-public.json)。最终发布附件中的 `BUILD-MANIFEST.json` 应记录同一 `runtime/cloudtea-backend.jar` 摘要。

商家窄屏修复后的最终静态产物为 `index-co-Oy-Yl.js`、`index-B92XqpnU.css`，已重新发布；[公网核对记录](cloud-public.json)覆盖这组新文件及管理员产物，共 6 个文件与本地最终构建摘要一致。[云端浏览器验收](cloud-browser.json)已在实际站点核对 9 个商家模块、5 个管理模块及优惠券领取、投诉处理。

浏览器首次访问 CloudBase 测试域名可能先显示平台访问提示。实际观察到此提示时，点击页面上的 **“确定访问”** 后进入项目；这不是项目登录失败。保持当前测试域名即可，无需为本次演示另购域名或修改收费配置。

部署后先按防覆盖规则恢复演示知识 B，记录见[知识恢复结果](knowledge-restored.json)，随后通过开发工具原生 SDK 使用真实微信 code 换取业务会话，返回 HTTP 200、角色仅 `CUSTOMER`，顾客访问商家接口返回 HTTP 403。验收会话未写入小程序登录存储；凭据与 code 未进入验收文件。

同轮使用当前 `uploadAudio` 和原生文件系统读取预录 MP3，通过 JSON 云通道只发送 **1 次**音频请求，真实 ASR 返回 HTTP 200、`source=REAL_MODEL`、正确转写和需用户确认标志。音频明确采用演示身份，不能把它写成新微信会话上传或手机现场录音。真实知识问答使用新登录顾客会话，状态为 `SUCCEEDED`，回答规则 B 并引用本次恢复的 document/version，warnings 为空。以上 9 项检查全部为 true，见[发布后原生验收](wechat-release-native.json)；规则 B 的演示数值仅用于版本验证，不是实际泡茶建议。

此前预发布原生 ASR 的 7 项通过记录保留在 [frontend-asr-native.json](frontend-asr-native.json)，作为修复过程证据；当前发布结果以 `wechat-release-native.json` 为准。原生 SDK 接口通过不等于手机麦克风、相机或录音界面通过。复验方法见[微信原生验收复现](微信原生验收复现.md)。

## 已有实测证据

| 范围 | 证据 | 可支持的结论与限制 |
| --- | --- | --- |
| 真实文本、视觉、语音及向量 | [AI 接入记录](../miniprogram-simulator-20261001/AI接入验收记录.md) | 真供应商调用成功；各样本不等于模型普遍准确率 |
| 知识发布与回答生效 | [版本生效响应](../ai-backend-20261002/knowledge-effect-results.json) | 未发布版本不泄漏、发布后回答/引用切换、撤回后不使用 |
| 微信真实身份链路 | [真实微信登录结果](../ai-backend-20261002/wechat-real-login-results.json) | 原生 SDK code 换会话、重复登录、顾客权限隔离；非手机界面验收 |
| 原生云通道 JSON 音频 | [微信接入后云端结果](../ai-backend-20261002/cloud-after-wechat-results.json) | 后端 JSON/Base64 入口真实 ASR 成功；手机录音采集另验 |
| 后端适配修复 | [后端接入与知识验收](../ai-backend-20261002/后端接入与知识生效验收.md) | 保留历史 028 class 补丁发布事实，不冒充本次完整 JAR 发布 |
| 原生模拟器业务与 AI 操作 | [操作记录与成功录屏](../contest-ui-20261002/README.md) | 历史界面的真实调用、确认加购、演示交易；预录语音与素材照片明确区分 |
| 当前界面 | [布局与导航核对](../refined-ui-20261002/README.md) | 模拟器结构/导航核对；PNG 样式预览来自 Chromium，非真机截图 |
| 早期商城回归 | [2026-10-01 模拟器记录](../miniprogram-simulator-20261001/验收记录.md) | 历史商城与售后样本；页面数量和 AI 状态以其当时版本为准 |

## 仍需人工填写或设备验收

- 团队、学校、组别、指导教师、联系人与往届参赛情况由参赛者确认，不能从代码推断。
- 手机体验版/发布版登录、照片与麦克风权限、录音校对发送、不同系统安全区与键盘遮挡。
- 支付和退款仍为演示；OCR、自动订阅消息与真实经营数据不作为已完成能力。
- 真实用户规模、门店合作、收入、留存、推荐准确率等尚无可核实数据，不填造数值。
- 云环境使用临时 PostgreSQL，实例重建可能恢复演示种子；赛前演示数据应导出并核对。

## 复验入口

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verify-release.ps1
python scripts/package-contest.py --date 20261002 --check-only
python scripts/package-contest.py --date 20261002 --output releases/CloudTeaV2-contest-20261002.zip
python scripts/package-contest.py --verify releases/CloudTeaV2-contest-20261002.zip
# 解压至新目录后，在 cloudteaV2 根目录执行：
python scripts/package-contest.py --verify-dir .
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/start-demo.ps1
```

对应参赛说明：[七项材料](../../contest-submission.md)；操作细节：[演示手册](../../contest-demo.md)。历史材料中的 `work/` 指向开发时临时脚本，不包含于正式包；正式交付入口统一使用 `scripts/`。
