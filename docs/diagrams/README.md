# CloudTea V2 源码结构树与业务流程图

| 图表 | 文件 | 内容 |
| --- | --- | --- |
| [当前模块架构图](module-architecture/使用说明与核对依据.md) | `module-architecture/` | 总图、四张细化图、PNG/SVG、可编辑 draw.io 与源码核对记录 |
| [真实项目架构树](cloudtea-architecture.svg) | `cloudtea-architecture.svg` | 仓库根分区 → 实际目录/模块 → 叶节点；每片叶子列技术与代码路径 |
| [架构与流程总览 JPG](cloudtea-overview.jpg) | `cloudtea-overview.jpg` | 架构树和业务流程上下拼接的单张 1900 × 7120 像素图片 |
| [三端业务总流程](cloudtea-workflow.svg) | `cloudtea-workflow.svg` | 商家、顾客、店员的主链、取消和失败分支 |

架构树由 [源码归属清单](architecture-inventory.json) 生成。一级编号是仓库根分区：`1` 微信小程序、`2` 商家 Web、`3` 统一后端、`4` 契约、`5` 部署、`6` 验证与文档；二级编号是实际目录或业务模块；三级编号是实现叶节点。各分支长度按现有代码决定，没有固定为每组三个。叶节点的“位置”显示一个起始路径；悬浮提示及 JSON 清单包含它归属的全部已跟踪文件。图中不表示尚未实现的服务，也不把模型调用误写为 Spring AI ChatModel：摘要网关实际使用 Spring RestClient。

该图是**源码结构图**，用于定位下一步开发的位置。跨模块运行关系和业务先后顺序见 [流程图](cloudtea-workflow.svg) 与 [架构决策](../architecture.md)。真实微信支付和通知网关只有接口及停用实现，腾讯云 OCR/ASR 有 SDK 适配但尚需账号联调；状态以 [功能边界](../implementation-status.md) 和 [人工操作表](../manual-actions.md) 为准。

修改清单或代码后，从仓库根目录运行：

```console
python scripts/draw-diagrams.py
python scripts/draw_architecture.py --check
```

校验命令会检查每个路径真实存在、所有 Git 跟踪文件恰好属于一个叶节点、编号连续且 SVG 与清单一致。CI 对每次提交执行同一校验。两张 SVG 均可由浏览器打开，不加载外部资源。
