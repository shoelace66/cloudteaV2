# CloudTea V2 架构与流程图

两张图依据本次交付代码、功能状态和演示流程绘制。文件为独立 SVG，文字可编辑，可直接用浏览器打开，也可导入支持 SVG 的排版软件。无需联网加载图片或脚本。中文采用本机字体回退；推荐微软雅黑、苹方或 Noto Sans CJK SC。

| 图表 | 文件 | 尺寸 | 内容 |
| --- | --- | --- | --- |
| 总体架构图 | [cloudtea-architecture.svg](cloudtea-architecture.svg) | 1680 × 1390 | 顾客/店员/商家三端、统一会话权限、六个业务模块、数据库与私有文件、微信/百炼/腾讯云适配、可选 MCP |
| 三端业务总流程图 | [cloudtea-workflow.svg](cloudtea-workflow.svg) | 1680 × 1710 | 12 步主链、角色分工、失败与取消路径、退款/预约/工单支线，以及活动/实验/员工协作 |

## 总体架构

![CloudTea V2 总体架构图](cloudtea-architecture.svg)

实线为内部调用，金色虚线为已有适配但需账号配置与真实联调的外部平台。模块共享服务端身份和 PostgreSQL 主账，不表示独立部署的微服务。底部列出部署条件及未启用能力，避免将设计目标误标为上线事实。

## 三端业务流程

![CloudTea V2 三端业务总流程图](cloudtea-workflow.svg)

主链按 01～12 和箭头蛇形阅读。颜色区分商家、顾客、店员与业务服务。图中表示业务衔接，不要求顾客完成冲泡和偏好设置后商家才能查看订单数据。退款、预约、工单各自独立发起。异常说明与未启用能力以 [人工操作表](../manual-actions.md) 为准。

## 编辑与重绘

修改 `scripts/draw-diagrams.py` 的节点、文本或坐标，然后在项目根目录执行：

```console
python scripts/draw-diagrams.py
```

生成脚本只使用 Python 标准库。SVG 已通过 XML 解析、浏览器文本边界/重叠检查与人工渲染检查。
