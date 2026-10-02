# 云茶社界面改版与验证 · 2026-10-02

[打开多页面样式预览](preview.html) · [首页](home-preview.png) · [AI 茶顾问](guide-preview.png) · [首页长图](home-full-preview.png)

## 本次改动

- 按用户草图实现五栏自定义导航：中央 AI 入口与导航栏上沿形成连续拱形，包含选中状态、键盘事件处理和底部安全区。
- 重画“一芽一盏”图标，以茶芽与茶杯组成标志；导航、快捷入口、个人中心与商品操作共用同一套线性图标。原笑脸样式已移除。
- 首页缩短横幅，改为四个轻量快捷入口，优先展示茶叶；积分与优惠券移到下方，保留门店切换、推广归因、商品和到店服务。
- AI 页移除重复品牌标题，精简功能入口，整理欢迎语、问题卡、会话工具和输入区，保留资料依据、操作确认、语音、记忆及人工服务。
- 四类核心演示商品改用原创插画，分别绘制白瓷盖碗、红茶罐、乌龙茶罐和礼盒。配图明确标为插画，未作为实拍图展示。
- 商品页增加“问问茶顾问”入口：仅填入可编辑草稿，不自动发送；商品页与结算页收起悬浮入口。
- “我的”中待付款、待收货、评价晒单分别进入对应订单分类，全部订单清除上次入口筛选。
- 茶柜整理为茶品信息、冲泡方案、计时与反馈的明确层级；未生成方案时显示说明，不虚构水温或投茶量。

## 验证结果与边界

- [前端行为测试](frontend-tests.txt)：74 项通过，0 失败。
- 静态检查：20 个注册页面、35 个 JavaScript 文件，以及自定义导航的文件、事件和引用检查通过。
- [微信模拟器布局与导航核对](layout-qa.json)：五个入口实际跳转、选中状态、触达尺寸、中央隆起、页面范围、悬浮入口收敛、购物车与 AI 输入区避让、订单分类跳转及商品配图。
- [茶柜独立核对](cabinet-qa.json)：已读取演示茶柜与选中的茶品，无接口错误。
- 本目录 `*-preview.png` 和 `*-preview.html` 是按当前 WXML/WXSS 在 Chromium 中生成的样式预览，覆盖 320、390、430 px 宽度。**不是微信或真机截图**。对话预览展示空会话；个人中心使用明确的演示资料。
- 当前开发者工具原生截图接口未返回结果，窗口捕获也未得到有效画面，因此未将其标记为截图验收。模拟器数据与布局核对独立完成。部分页面切换需等待开发者工具完成转场，茶柜采用独立启动核对。
- 本次未连接物理手机。真机键盘、字体、系统安全区和相机/麦克风等原生能力仍需设备验证。

## 源文件与复验

- [自定义导航](../../../wechat-miniprogram/custom-tab-bar/index.wxml)
- [图标 SVG 原稿](../../../wechat-miniprogram/assets/icons/tea-green.svg)
- [图标与商品插画生成脚本](../../../scripts/draw-refined-ui.py)：SVG 原稿导出透明 PNG，供微信使用；需要 Python、Node、项目 Playwright 和本机 Edge。若先运行旧素材脚本，再运行本脚本覆盖导航素材。
- [新增交互测试](../../../scripts/refined-ui.test.cjs)
- [模拟器核对脚本](../../../work/wechat-automation/refined-layout-qa.cjs)、[茶柜核对](../../../work/wechat-automation/refined-cabinet-qa.cjs)
- [浏览器样式预览生成](../../../work/render-refined-preview.cjs)

```powershell
node scripts/check-miniprogram.cjs
node --test scripts/customer-agent.test.cjs scripts/customer-surface.test.cjs scripts/miniprogram-commerce.test.cjs scripts/miniprogram-request.test.cjs scripts/marketing.test.cjs scripts/release-closure-scope.test.cjs scripts/contest-ui.test.cjs scripts/refined-ui.test.cjs
python scripts/draw-refined-ui.py
```

图标和四张商品插画为本项目原创矢量绘制。保留的首页场景照片来源见[原素材清单](../contest-ui-20261002/素材来源清单.md)。
