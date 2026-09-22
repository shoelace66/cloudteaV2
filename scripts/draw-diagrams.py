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
    s=Svg(1390,'总体架构图','已交付的顾客、店员和商家三端通过统一 Spring Boot 服务访问 PostgreSQL 与私有文件目录。外部微信、模型和腾讯 OCR/ASR 适配需要账号联调；未启用的生产增强单独说明。')
    s.text(60,157,'实现视图 · 三端共享业务主账 · 以当前源码与交付验证为准',20,MUTED)
    s.edge([(1120,151),(1170,151)])
    s.text(1180,158,'内部调用',17,MUTED)
    s.edge([(1320,151),(1370,151)],cloud=True)
    s.text(1380,158,'外部适配 / 待联调',17,MUTED)
    s.text(60,213,'01  多端交互',22,INK,700)
    s.card(60,237,340,149,'顾客小程序',['选茶导购 · 下单预约','茶柜冲泡 · 售后与工单'],accent=COLORS['顾客端'])
    s.card(430,237,340,149,'店员小程序',['收银登记 · 交付核销','接手工单 · 回复顾客'],accent=COLORS['店员端'])
    s.card(800,237,340,149,'商家 Web 工作台',['Vue 3 · 8 个业务导航','商品知识 · 订单 · 经营协作'],accent=COLORS['商家端'])
    for x in [230,600,970]: s.edge([(x,386),(x,414)],False)
    s.edge([(230,414),(970,414)],False)
    s.edge([(600,414),(600,452)])
    s.text(622,438,'JSON API · 小程序直连 / Web 同源代理',17,MUTED)
    s.rect(60,452,1080,100,'#245748')
    s.text(86,488,'统一入口  /api/v1',25,'#fff',700)
    s.text(86,524,'业务会话 · 微信授权电脑登录 · 店主 / 店员 / 顾客权限 · 租户与门店边界',21,'#e6eee7')
    s.edge([(600,552),(600,598)])
    s.rect(40,598,1120,350,'#eaf0e9','#cfddd0')
    s.text(60,635,'02  Spring Boot 模块化单体',24,INK,700)
    s.text(645,635,'Java 21 · 同一业务事务边界 · Spring AI',18,MUTED)
    modules=[
        (60,657,'商品与知识',['SKU / 库存 / 来源资料','导入 → 人工审核 → 发布']),
        (430,657,'AI 导购与任务',['授权检索 / 引用有效性','Worker / 幂等 / 取消 / 超时']),
        (800,657,'交易与购后',['报价重检 / 订单 / 退款','履约 → 茶柜 → 冲泡反馈']),
        (60,805,'到店与顾客服务',['预约容量 / 品鉴候补','核销 / 工单 / 偏好']),
        (430,805,'经营与协作',['员工邀请 / 活动 / 实验','事件漏斗 / 只读经营查询']),
        (800,805,'后台任务与控制',['过期订单释放 / 通知队列','配额 / 审计 / 本地内容规则'])]
    for x,y,title,body in modules: s.card(x,y,340,125,title,body)
    s.edge([(600,948),(600,982)],False)
    s.edge([(400,982),(960,982)],False)
    s.edge([(400,982),(400,1032)])
    s.edge([(960,982),(960,1032)])
    s.text(60,1016,'03  持久化与一致性',22,INK,700)
    s.card(60,1032,680,155,'PostgreSQL 17 + pgvector',['商品 / 知识版本 / 订单 / 预约 / 茶柜 / AI 任务 / 审计','Flyway V1～V11 · 应用层权限校验 · 事务与并发控制'],fill='#fff')
    s.card(780,1032,360,155,'私有文件目录',['上传原件 / 导入资料','部署时挂载持久私有卷'])
    s.rect(1220,199,400,752,'#fff8eb','#dccaa2',dashed=True)
    s.text(1246,236,'外部平台 · 按需配置',24,'#806029',700)
    s.text(1246,265,'已有适配，真实账号效果待验收',18,'#806029')
    providers=[(287,'微信身份服务',['code2session 登录','生产身份 / 小程序域名配置']),
               (449,'百炼模型',['可选：生成导购摘要','未配置时走明确标记的本地筛选']),
               (611,'腾讯云 OCR',['高精度包装文字识别','SDK 已接入 · 提取后人工审核']),
               (773,'腾讯云 ASR',['一句话录音转文字','SDK 已接入 · 校对后再发送'])]
    for y,title,body in providers:s.card(1240,y,360,140,title,body,fill='#fffdf7',accent='#a17c37')
    s.edge([(1140,502),(1186,502)],False,True)
    s.edge([(1186,357),(1186,843)],False,True)
    for y in [357,519,681,843]:s.edge([(1186,y),(1240,y)],cloud=True)
    s.card(1220,1032,400,155,'可选 MCP 经营接口',['3 个只读工具 · 默认关闭','复用业务身份与审计','启用前配置可信网络'],fill='#f2f0f7',accent=COLORS['业务服务'])
    s.edge([(1160,882),(1196,882),(1196,1108),(1220,1108)])
    s.rect(60,1215,1560,117,'#ebece5')
    s.text(84,1251,'交付与部署边界',22,INK,700)
    s.text(84,1283,'本地：PostgreSQL 容器 + JAR + 商家静态文件。腾讯云部署、HTTPS、微信主体与真机验收由团队配置。',20,MUTED)
    s.text(84,1312,'未启用：自动微信交易与消息发送、真实向量重排 / 视觉识别、RLS / COS / 病毒扫描；不计入已完成云能力。',19,MUTED)
    s.text(60,1366,'CLOUDTEA V2  ·  程序交付架构',16,MUTED)
    s.text(1620,1366,'配置与人工事项：docs/manual-actions.md',16,MUTED,anchor='end')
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
