"""Generate standalone, editable SVG diagrams of the delivered CloudTea V2."""
from html import escape
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'docs/diagrams'
OUT.mkdir(parents=True, exist_ok=True)
INK = '#193f36'
MUTED = '#60746c'
LINE = '#719387'
COLORS = {'商家端': '#245748', '顾客端': '#386aa2', '店员端': '#86603f', '业务服务': '#665486'}


class Svg:
    def __init__(self, height, title, desc):
        self.parts = [f'''<svg xmlns="http://www.w3.org/2000/svg" width="1680" height="{height}" viewBox="0 0 1680 {height}" role="img" aria-labelledby="title description">
<title id="title">{escape(title)}</title><desc id="description">{escape(desc)}</desc>
<defs><marker id="arrow" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="8" markerHeight="8" orient="auto-start-reverse"><path d="M 0 0 L 10 5 L 0 10 z" fill="{LINE}"/></marker>
<marker id="cloud-arrow" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="8" markerHeight="8" orient="auto"><path d="M 0 0 L 10 5 L 0 10 z" fill="#b18a43"/></marker></defs>
<style>text {{font-family:'Microsoft YaHei','PingFang SC','Noto Sans CJK SC',sans-serif}} .edge {{fill:none;stroke:{LINE};stroke-width:2.4;stroke-linejoin:round;stroke-linecap:round}} .cloud {{stroke:#b18a43;stroke-dasharray:8 7}}</style>''']
        self.rect(0, 0, 1680, height, '#f5f6f0', radius=0)
        self.text(60, 58, 'CLOUDTEA V2 / 云茶社', 18, MUTED, 700)
        self.text(60, 114, title, 38, INK, 700)

    def rect(self, x, y, w, h, fill='#fff', stroke='none', radius=18, dashed=False):
        self.parts.append(f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{radius}" fill="{fill}" stroke="{stroke}" stroke-width="1.5"'+(' stroke-dasharray="8 6"' if dashed else '')+'/>')

    def text(self, x, y, value, size=20, color=INK, weight=400, anchor='start'):
        self.parts.append(f'<text x="{x}" y="{y}" fill="{color}" font-size="{size}" font-weight="{weight}" text-anchor="{anchor}">{escape(value)}</text>')

    def lines(self, x, y, values, size=19, color=MUTED, gap=29):
        for i, value in enumerate(values): self.text(x, y+i*gap, value, size, color)

    def edge(self, points, arrow=True, cloud=False):
        d = 'M '+' L '.join(f'{x} {y}' for x,y in points)
        self.parts.append(f'<path d="{d}" class="edge'+(' cloud' if cloud else '')+'"'+(f' marker-end="url(#{"cloud-arrow" if cloud else "arrow"})"' if arrow else '')+'/>')

    def card(self, x, y, w, h, title, body, fill='#fff', accent=INK, tag=None):
        self.rect(x,y,w,h,fill,'#d7e2da')
        self.rect(x+19,y+22,5,h-44,accent,radius=2)
        if tag:
            self.text(x+38,y+32,tag,16,accent,700)
            self.text(x+38,y+66,title,24,INK,700)
            self.lines(x+38,y+100,body,19,gap=27)
        else:
            self.text(x+38,y+40,title,24,INK,700)
            self.lines(x+38,y+76,body,19,gap=29)

    def save(self, name):
        (OUT/name).write_text('\n'.join(self.parts)+ '\n</svg>\n',encoding='utf-8')


def architecture():
    s=Svg(2260,'按角色划分的功能层次结构图','CloudTea V2 按顾客、店员、商家和平台服务四类角色拆分一级模块、二级业务子模块与三级功能节点；各角色模块同时标注实际技术选型。')
    s.text(60,157,'功能分解视图 · 编号即模块层级 · 以当前源码和交付验证为准',20,MUTED)
    s.text(960,157,'层级：1 角色模块  →  1.1 业务子模块  →  1.1.1 功能节点',18,MUTED)

    s.rect(60,205,1560,118,'#245748')
    s.text(90,245,'CloudTea V2 茶商产业服务平台',29,'#fff',700)
    s.text(90,281,'角色端通过统一 JSON API 协作；业务状态由 Spring Boot 服务与 PostgreSQL 主账维护',21,'#e7f0ea')
    s.text(90,306,'顾客体验  ·  门店履约  ·  商家经营  ·  平台一致性与外部适配',17,'#cfe0d6')

    sections = [
        (365,'1','顾客端角色','面向消费者的选茶、购买与服务闭环',COLORS['顾客端'],
         ['技术选型','原生微信小程序','WXML · WXSS · JavaScript','wx.login · RecorderManager'],[
            ('1.1','选茶与购买',[
                ('1.1.1','门店货架与商品详情','只展示已发布且有货商品'),
                ('1.1.2','AI 导购与证据引用','预算口味筛选 · 来源可查'),
                ('1.1.3','服务端报价与确认下单','确认金额后预占库存')]),
            ('1.2','订单与购后',[
                ('1.2.1','订单状态与退款申请','填写原因 · 查看处理进度'),
                ('1.2.2','茶柜冲泡与反馈','购买记录关联 · 计时可恢复'),
                ('1.2.3','个人偏好管理','本人确认 · 更正 · 删除')]),
            ('1.3','到店与客户服务',[
                ('1.3.1','日常预约与取消','选择时段人数 · 容量防重'),
                ('1.3.2','品鉴报名与候补','限额 · 候补 · 取消释放'),
                ('1.3.3','顾客工单与回复记录','提交问题 · 查看店员原文')])]),
        (745,'2','店员端角色','面向门店一线的履约、核销与客户响应',COLORS['店员端'],
         ['技术选型','原生微信小程序','共享 WXML / WXSS / JS 基础层','业务角色与门店权限校验'],[
            ('2.1','收款与履约',[
                ('2.1.1','待处理订单工作台','按业务状态筛选待办'),
                ('2.1.2','实际收款凭据登记','演示与真实收银明确区分'),
                ('2.1.3','交付确认','单次履约 · 防重复扣减')]),
            ('2.2','到店服务',[
                ('2.2.1','日常预约核销','核对顾客与预约人数'),
                ('2.2.2','品鉴活动核销','确认报名及候补转正结果'),
                ('2.2.3','时间窗与重复校验','服务端控制可核销状态')]),
            ('2.3','客户支持与身份',[
                ('2.3.1','工单接手','门店范围内领取处理'),
                ('2.3.2','真实回复与解决','填写回复原文 · 更新状态'),
                ('2.3.3','员工邀请接受','一次性邀请 · 分配角色')])]),
        (1125,'3','商家端角色','面向店主与管理人员的资料、服务和经营协作',COLORS['商家端'],
         ['技术选型','Vue 3 · TypeScript · Vite','响应式 CSS：320～1440 px','浏览器同源 API 代理'],[
            ('3.1','商品与库存',[
                ('3.1.1','商品草稿与发布','创建 · 审核 · 发布 · 撤回'),
                ('3.1.2','SKU 价格与库存','价格历史 · 库存修正'),
                ('3.1.3','库存提醒','可售数量与异常状态')]),
            ('3.2','知识与 AI 资料',[
                ('3.2.1','资料录入与导入','文本 / 文档 / 图片候选'),
                ('3.2.2','审核索引与版本发布','人工复核 · 发布 · 撤回'),
                ('3.2.3','来源事实与商品关联','冲泡参数有来源才填写')]),
            ('3.3','交易与门店服务',[
                ('3.3.1','订单与人工退款','审核 · 渠道凭据 · 进度'),
                ('3.3.2','预约时段与品鉴名单','容量 · 候补 · 到场情况'),
                ('3.3.3','工单与服务漏斗','处理结果 · 经营事件')]),
            ('3.4','运营与团队',[
                ('3.4.1','营销活动生命周期','草稿 · 审核 · 启用 · 结束'),
                ('3.4.2','实验生命周期','创建 · 启停 · 查看结果'),
                ('3.4.3','员工邀请与设置','店主权限 · 门店协作')])]),
        (1617,'4','平台服务角色','为三端提供身份、业务一致性、AI 证据和数据能力',COLORS['业务服务'],
         ['核心技术选型','Java 21 · Spring Boot 3.5','Spring AI 1.1 · JDBC','PostgreSQL 17 · Flyway V11'],[
            ('4.1','身份与安全',[
                ('4.1.1','微信与电脑授权登录','code2session · 登录码确认'),
                ('4.1.2','业务会话与退出','Bearer 会话 · 单次兑换'),
                ('4.1.3','租户门店角色与审计','应用层权限边界')]),
            ('4.2','核心业务引擎',[
                ('4.2.1','报价库存与幂等','价格重检 · 并发库存控制'),
                ('4.2.2','业务状态机','履约 · 退款 · 预约 · 工单'),
                ('4.2.3','后台任务与事件','过期释放 · Outbox · 审计')]),
            ('4.3','AI 任务与证据',[
                ('4.3.1','授权知识检索','已发布资料 · 本地确定性降级'),
                ('4.3.2','任务编排','取消 · Deadline · Lease / Fence'),
                ('4.3.3','证据复核与安全转交','失效引用拦截 · 硬约束转人工')]),
            ('4.4','数据与外部适配',[
                ('4.4.1','主账与迁移','pgvector · Flyway V1～V11'),
                ('4.4.2','文件与接口契约','私有目录 · OpenAPI · Schema'),
                ('4.4.3','云服务与可选接口','微信 / 百炼 / OCR / ASR / MCP')])])]

    def leaf(x,y,number,title,detail,accent):
        s.rect(x,y,250,86,'#fff','#d7e2da',14)
        s.text(x+16,y+24,number,14,accent,700)
        s.text(x+16,y+50,title,19,INK,700)
        s.text(x+16,y+73,detail,14,MUTED)

    def role_section(y,number,title,summary,accent,tech,groups):
        rows=len(groups); role_h=(rows-1)*112+88; bg_h=role_h+36
        s.rect(45,y-18,1590,bg_h,'#edf1ea','#d4dfd6',20)
        role_center=y+role_h/2
        s.edge([(30,role_center),(60,role_center)])
        first=y+43; last=y+(rows-1)*112+43
        s.edge([(370,role_center),(390,role_center),(390,first)],False)
        if last!=first:s.edge([(390,first),(390,last)],False)
        for i in range(rows):
            row_y=y+i*112; center=row_y+43
            s.edge([(390,center),(420,center)])
            s.edge([(720,center),(746,center),(746,row_y-9)],False)
            s.edge([(746,row_y-9),(1455,row_y-9)],False)
            for cx in (905,1180,1455):s.edge([(cx,row_y-9),(cx,row_y)],True)
        s.rect(60,y,310,role_h,'#fff','#d7e2da',18)
        s.rect(60,y,310,68,accent,radius=18)
        s.rect(60,y+50,310,18,accent,radius=0)
        s.text(82,y+25,f'{number}  角色模块',15,'#e9f1ec',700)
        s.text(82,y+59,title,25,'#fff',700)
        s.text(82,y+98,summary,16,MUTED)
        tech_y=y+role_h-124
        s.rect(78,tech_y,274,106,'#f1f4ef','#d7e2da',12)
        for i,line in enumerate(tech):s.text(94,tech_y+25+i*23,line,15,accent,700 if i==0 else 400)
        for i,(sub,title2,items) in enumerate(groups):
            row_y=y+i*112
            s.rect(420,row_y,300,86,'#fff','#d7e2da',14)
            s.rect(420,row_y,7,86,accent,radius=3)
            s.text(445,row_y+28,sub,15,accent,700)
            s.text(445,row_y+60,title2,22,INK,700)
            for j,item in enumerate(items):leaf(780+j*275,row_y,*item,accent)

    # Root tree spine and four role branches are drawn behind the module cards.
    s.edge([(90,323),(90,345),(30,345),(30,2040)],False)
    for section in sections:role_section(*section)

    s.rect(60,2110,1560,92,'#fff6e6','#e2ceaa',16)
    s.text(84,2144,'技术与交付边界',20,'#806029',700)
    s.text(84,2174,'真实微信身份、百炼模型、腾讯 OCR / ASR 已有适配但需账号联调；自动微信交易 / 消息、RLS / COS / 病毒扫描未启用。',17,'#806029')
    s.text(60,2237,'CLOUDTEA V2  ·  按角色划分的功能层次结构',16,MUTED)
    s.text(1620,2237,'配置与人工事项：docs/manual-actions.md',16,MUTED,anchor='end')
    s.save('cloudtea-architecture.svg')


def workflow():
    s=Svg(1710,'三端业务总流程图','主链路从商家发布商品和知识开始，经顾客导购、服务端报价与库存重检、店员收银履约进入顾客茶柜和经营反馈。附退款、预约核销、工单协作及异常路径。')
    s.text(60,155,'从资料准备到服务交付 · 主链路按箭头蛇形阅读 · 辅助流程各自独立发起',20,MUTED)
    for i,(role,color) in enumerate(COLORS.items()):
        x=60+i*186
        s.rect(x,178,164,32,color,radius=16)
        s.text(x+82,201,role,17,'#fff',700,'middle')
    s.text(1100,201,'角色标签代表执行方；编号表示主链顺序',17,MUTED)
    xs=[60,470,880,1290]
    steps=[
        (0,246,'01','商家端','准备可售商品与资料',['录入价格、库存及来源','审核并发布商品和知识']),
        (1,246,'02','顾客端','表达选茶需求',['浏览货架，输入预算与口味','可选语音：先转写并校对']),
        (2,246,'03','业务服务','检索与推荐',['校验授权知识、库存与预算','返回商品建议及可查看引用']),
        (3,246,'04','顾客端','选择商品与数量',['查看详情和知识来源','请求服务端报价']),
        (3,457,'05','业务服务','确认报价并创建订单',['顾客确认金额后重检价格','幂等下单，原子预占库存']),
        (2,457,'06','顾客端','查看待付款购买单',['核对订单及到店安排','可取消并释放预占库存']),
        (1,457,'07','店员端','核对收款并登记',['实际收银：填写真实凭据','演示模式：明确标记模拟']),
        (0,457,'08','店员端','核对并确认交付',['从已登记收款订单履约','防止重复交付和重复扣减']),
        (0,668,'09','业务服务','完成履约并写入茶柜',['扣减库存，记录业务事件','顾客茶柜关联真实购买记录']),
        (1,668,'10','顾客端','冲泡与口感反馈',['查看有来源方案或通用提示','计时可恢复，提交冲泡反馈']),
        (2,668,'11','顾客端','管理个人偏好',['本人确认后保存偏好','支持更正和删除']),
        (3,668,'12','商家端','查看经营与服务结果',['订单、库存与服务漏斗','据实际事件调整经营安排'])]
    for col,y,no,role,title,body in steps:
        s.card(xs[col],y,330,151,title,body,accent=COLORS[role],tag=f'{no}  /  {role}')
    for y,reverse in [(321,False),(532,True),(743,False)]:
        for i in range(3):
            start,end=(xs[i]+330,xs[i+1]) if not reverse else (xs[i+1],xs[i]+330)
            s.edge([(start,y),(end,y)])
    s.edge([(1455,397),(1455,457)])
    s.edge([(225,608),(225,668)])
    s.text(1478,433,'确认',17,MUTED)
    s.text(248,644,'履约完成',17,MUTED)
    s.rect(60,847,1560,102,'#fff6e6','#e4d3b2')
    s.text(82,880,'主链异常分支',21,'#806029',700)
    s.text(82,913,'③ 无可靠证据 / 硬约束无法核实 → 转人工；⑤ 改价 / 库存不足 → 刷新报价；⑥ 取消或 30 分钟未付款 → 释放库存。',19,'#806029')
    s.text(82,937,'自动超时释放仅作用于未付款的演示单和外部收银单；不代表已实现微信自动关单。',16,'#806029')
    s.text(60,999,'服务支线  /  三端持续协作',26,INK,700)
    tracks=[
        (1040,'A  退款与售后',[
            ('顾客端','提交退款申请',['订单页填写原因']),
            ('商家端','审核申请',['不通过：说明原因并反馈']),
            ('商家端','按实际渠道退款',['审核通过后填写处理凭据']),
            ('顾客端','查看售后进度',['失败如实保留，库存另行处理'])]),
        (1218,'B  到店预约',[
            ('商家端','开放预约时段',['设置未来时间与容量']),
            ('顾客端','选择人数并预约',['服务端校验容量并防重']),
            ('店员端','核对到店并核销',['校验权限及允许核销时间']),
            ('业务服务','记录到店结果',['同步状态及经营服务事件'])]),
        (1396,'C  顾客工单',[
            ('顾客端','提交问题',['填写实际需求或异常']),
            ('店员端','接手处理',['按门店权限查看与跟进']),
            ('店员端','回复并解决',['填写真实回复，更新状态']),
            ('顾客端','查看处理记录',['看到回复原文及解决状态'])])]
    for y,label,cards in tracks:
        s.text(60,y-12,label,21,INK,700)
        for i,(role,title,body) in enumerate(cards):
            s.card(xs[i],y,330,126,title,body,accent=COLORS[role],tag=role)
            if i<3:s.edge([(xs[i]+330,y+65),(xs[i+1],y+65)])
    s.rect(60,1553,1560,102,'#e9eee6')
    s.text(84,1588,'其他经营协作',21,INK,700)
    s.text(84,1620,'商家：员工邀请 → 店员接受；活动草稿 → 审核 → 启用 → 结束；实验创建 → 启动 → 查看结果 → 停止。',20,MUTED)
    s.text(84,1644,'品鉴活动支持限额报名、候补及核销；取消报名释放名额。通知队列已具备，当前通过应用内页面查看进度。',17,MUTED)
    s.text(60,1687,'CLOUDTEA V2  ·  业务状态以服务端与数据库为准',16,MUTED)
    s.text(1620,1687,'详细操作：docs/demo-walkthrough.md',16,MUTED,anchor='end')
    s.save('cloudtea-workflow.svg')


if __name__=='__main__':
    architecture()
    workflow()
    print('Generated docs/diagrams/cloudtea-architecture.svg and cloudtea-workflow.svg')
