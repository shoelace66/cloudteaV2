# 2026-10-02 发布收口验收索引

本文件汇总当前交付范围，并区分既有实测证据与本次最终回归。**本次最终发布结果尚待执行后回填**；下表“待记录”不计为通过，不沿用历史构建号冒充新版本。

## 当前交付与本轮结果

| 项目 | 当前状态 | 完成后需要记录 |
| --- | --- | --- |
| 源码范围 | 三端、统一后端、20 个注册小程序页面 | 最终源码提交或工作区清单 |
| 后端完整回归 | 待本轮记录 | 总数、失败/错误/跳过数、隔离数据库说明、报告 |
| 小程序与 Web 检查 | 待本轮记录 | 静态检查、前端行为测试、商家测试、两个 Web 构建 |
| 本轮云端发布 | 待本轮记录 | 版本、任务状态、流量、健康检查及完整 JAR 摘要 |
| 发布后冒烟 | 待本轮记录 | 真实 AI、微信登录、语音链路、业务与失败场景 |
| 全量 ZIP | 待最终打包 | 文件名、大小、SHA-256、包内文件数、运行 JAR 摘要 |
| 解压后运行 | 待本轮记录 | 清单校验、启动环境、三端状态与停止结果 |
| 物理手机 | 待用户持设备验收 | 手机型号、微信版本、登录/键盘/权限/拍摄/录音结果 |

本轮正式归档应在这里引用具体机器可读报告，不将计划执行的命令写成已通过。ZIP 自身摘要不能写进该 ZIP 内部文档形成循环依赖：包内 `BUILD-MANIFEST.json` 记录文件与 JAR 摘要，ZIP 外部 `.zip.sha256` 记录整包摘要。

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
