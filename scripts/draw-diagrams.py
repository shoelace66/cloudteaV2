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
    def __init__(self, height, title, desc, width=1680, background='#f5f6f0'):
        self.width = width
        self.parts = [f'''<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" viewBox="0 0 {width} {height}" role="img" aria-labelledby="title description">
<title id="title">{escape(title)}</title><desc id="description">{escape(desc)}</desc>
<defs><marker id="arrow" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="8" markerHeight="8" orient="auto-start-reverse"><path d="M 0 0 L 10 5 L 0 10 z" fill="{LINE}"/></marker>
<marker id="cloud-arrow" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="8" markerHeight="8" orient="auto"><path d="M 0 0 L 10 5 L 0 10 z" fill="#b18a43"/></marker></defs>
<style>text {{font-family:'Microsoft YaHei','PingFang SC','Noto Sans CJK SC',sans-serif}} .edge {{fill:none;stroke:{LINE};stroke-width:2.4;stroke-linejoin:round;stroke-linecap:round}} .cloud {{stroke:#b18a43;stroke-dasharray:8 7}}</style>''']
        self.rect(0, 0, width, height, background, radius=0)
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
    roles = [
        ('1','客户端层',COLORS['顾客端'],[
            ('1.1','微信小程序客户端',[
                ('1.1.1','顾客业务页面','货架、导购、订单、茶柜、预约、品鉴、工单与偏好','技术：原生 WXML / WXSS / JavaScript'),
                ('1.1.2','店员工作台页面','收银交付、预约核销、品鉴核销与工单回复','技术：原生 Page API + 共享页面样式'),
                ('1.1.3','小程序运行与请求层','登录会话、HTTP、上传、录音与错误恢复','技术：wx.login / request / uploadFile / RecorderManager')]),
            ('1.2','商家 Web 客户端',[
                ('1.2.1','商家业务工作台','八个业务导航、表单、状态与角色操作','技术：Vue 3 SFC + TypeScript 5.9'),
                ('1.2.2','商家登录门禁','演示模式、登录码确认、Bearer 会话与退出','技术：Vue Composition API + sessionStorage')])]),
        ('2','接入层',COLORS['店员端'],[
            ('2.1','HTTP API 边界',[
                ('2.1.1','REST 控制器','面向三端提供 /api/v1 业务接口','技术：Spring Web MVC + Jackson'),
                ('2.1.2','请求校验与错误响应','字段约束、类型错误和统一错误结构','技术：Jakarta Validation + RestControllerAdvice'),
                ('2.1.3','接口与结果契约','描述平台 API、AI 请求和结构化结果','技术：OpenAPI 3 + JSON Schema')]),
            ('2.2','身份与业务会话',[
                ('2.2.1','微信身份交换','用小程序 code 换 openid 并创建业务会话','技术：Spring RestClient + 微信 jscode2session'),
                ('2.2.2','商家电脑授权登录','五分钟登录码、小程序批准、单次令牌兑换','技术：Spring MVC + PostgreSQL challenge'),
                ('2.2.3','会话过滤与主体上下文','解析 Bearer 或开发身份并生成 ActorPrincipal','技术：Spring Security + OncePerRequestFilter'),
                ('2.2.4','员工邀请与角色绑定','一次性邀请链接、接受后获取门店身份','技术：StaffInvitationController + PostgreSQL')]),
            ('2.3','权限与安全边界',[
                ('2.3.1','租户门店角色授权','所有业务从认证主体读取 tenant、store 与 roles','技术：ActorContext + 服务端范围校验'),
                ('2.3.2','内容与输入安全','公开内容本地审核、上传类型与大小限制','技术：ContentSafetyService + Multipart 校验'),
                ('2.3.3','业务操作审计','关键资料、经营操作写入审计记录','技术：PostgreSQL audit_log'),
                ('2.3.4','开发身份隔离','仅演示环境接收 X-Dev-Actor','技术：DevActorFilter + 配置门禁')])]),
        ('3','领域层',COLORS['商家端'],[
            ('3.1','商品与知识域',[
                ('3.1.1','商品 SKU 与库存','发布状态、价格、门店库存与可售查询','技术：Spring Service + JdbcClient SQL'),
                ('3.1.2','多格式资料导入','文档解析、OCR 候选、文件去重与字段提取','技术：PDFBox + Apache POI + OcrGateway'),
                ('3.1.3','知识审核与版本发布','人工复核资料和冲泡事实，原子发布或撤回','技术：KnowledgeService + JdbcClient 事务'),
                ('3.1.4','知识检索与引用复核','只读取授权已发布版本，撤回后引用失效','技术：PostgreSQL 授权检索 + KnowledgeService')]),
            ('3.2','AI 助手域',[
                ('3.2.1','AI Run 应用服务','创建、查询、取消任务并管理幂等和配额','技术：Spring Transaction + JdbcClient'),
                ('3.2.2','异步任务 Worker','领取、Lease/Fence、Deadline、恢复和并发控制','技术：@Scheduled + ThreadPoolTaskExecutor + SKIP LOCKED'),
                ('3.2.3','导购与冲泡场景','规则约束检索，可选模型摘要与安全转人工','技术：CatalogService + ChatGateway'),
                ('3.2.4','结构化结果与证据','保存引用和工具轨迹，读取时复核来源','技术：JSON Schema + Evidence API')]),
            ('3.3','交易与顾客域',[
                ('3.3.1','报价与订单','服务端报价、价格重检、幂等下单和库存预占','技术：Spring MVC + PostgreSQL 事务锁'),
                ('3.3.2','收款与单次履约','演示/外部收银登记，交付后扣减库存','技术：PaymentController + JdbcClient'),
                ('3.3.3','退款售后状态机','申请、审核、人工渠道退款及失败记录','技术：RefundController + JdbcClient'),
                ('3.3.4','茶柜冲泡与偏好','购买入柜、冲泡计划、反馈和偏好可逆更新','技术：CustomerController + PostgreSQL')]),
            ('3.4','到店与经营域',[
                ('3.4.1','日常预约','时段容量并发、取消和到店核销','技术：BookingController + 行级锁'),
                ('3.4.2','品鉴活动','报名、候补转正、名单和核销','技术：TastingEventController + PostgreSQL'),
                ('3.4.3','顾客服务工单','接手、回复、解决和进度查询','技术：ServiceTicketController + JdbcClient'),
                ('3.4.4','通知授权与投递','记录授权、排队、失败原因；真实发送未启用','技术：NotificationController + Dispatcher'),
                ('3.4.5','活动实验与经营指标','审核活动、稳定分组与事件漏斗','技术：ExperimentController + MetricsService')])]),
        ('4','基础设施',COLORS['业务服务'],[
            ('4.1','数据持久化',[
                ('4.1.1','业务主数据库','统一保存身份、商品、知识、交易和运营数据','技术：PostgreSQL 17 + pgvector 0.8.1'),
                ('4.1.2','数据库迁移','从平台基线到提交一致性约束的版本迁移','技术：Flyway V1～V11'),
                ('4.1.3','数据访问与连接池','显式 SQL、事务、行锁和参数绑定','技术：Spring JdbcClient + HikariCP')]),
            ('4.2','异步与后台任务',[
                ('4.2.1','AI 执行器','限制模型并发并等待任务优雅停止','技术：ThreadPoolTaskExecutor + Semaphore'),
                ('4.2.2','周期任务','AI 领取恢复、订单过期和通知投递','技术：Spring @Scheduled'),
                ('4.2.3','可靠事件状态','通知 Outbox、投递次数、失败原因及审计','技术：PostgreSQL 状态表 + SKIP LOCKED')]),
            ('4.3','外部服务适配',[
                ('4.3.1','模型摘要适配','可选调用百炼 OpenAI 兼容接口；未配置走本地结果','技术：Spring AI OpenAI ChatModel'),
                ('4.3.2','包装文字识别','高精度 OCR，配置关闭时显式降级','技术：腾讯云 OCR SDK 3.2.31'),
                ('4.3.3','一句话语音识别','录音转写，顾客确认文字后发送','技术：腾讯云 ASR SDK 3.2.29'),
                ('4.3.4','微信业务适配','真实登录已接入；支付和订阅消息保留禁用网关','技术：RestClient + Wechat Gateway 接口')]),
            ('4.4','文件与管理接口',[
                ('4.4.1','私有文件存储','保存导入原件，容器部署时挂载持久卷','技术：Java NIO + Multipart + Docker Volume'),
                ('4.4.2','经营 MCP 接口','三个只读经营工具，默认关闭并复用业务身份','技术：Spring AI MCP Streamable HTTP'),
                ('4.4.3','运行状态与日志','提供健康检查、指标和应用日志','技术：Spring Boot Actuator + SLF4J')])]),
        ('5','交付验证',COLORS['业务服务'],[
            ('5.1','运行拓扑',[
                ('5.1.1','后端应用进程','运行模块化单体并监听 8082','技术：Java 21 + Spring Boot 可执行 JAR'),
                ('5.1.2','商家静态站点','提供 Vue 构建产物并反向代理 API','技术：Nginx 容器 / Node 本地预览器'),
                ('5.1.3','数据与文件卷','启动 pgvector 数据库并持久化上传文件','技术：Docker Compose + Named Volumes')]),
            ('5.2','自动化验证',[
                ('5.2.1','后端与数据库测试','验证权限、并发、幂等、状态机和云网关映射','技术：JUnit 5 + Testcontainers PostgreSQL'),
                ('5.2.2','三端流程与响应式检查','真实浏览器和小程序页面逻辑联调后端','技术：Playwright 1.58 + Node.js 22'),
                ('5.2.3','契约与评测检查','校验 Schema、OpenAPI、页面路由和 120 条用例','技术：Python 3 + jsonschema + 自定义检查器')]),
            ('5.3','构建与发布',[
                ('5.3.1','容器构建定义','分别构建 Java 后端和商家静态站点','技术：Dockerfile + Docker Compose'),
                ('5.3.2','持续集成','每次推送执行构建、测试、评测和跨端回归','技术：GitHub Actions'),
                ('5.3.3','提交归档','打包源码、JAR、静态文件并生成逐文件校验','技术：Python zipfile + SHA-256 Manifest')])])]

    leaf_gap=65
    group_gap=34
    role_gap=74
    start_y=245
    role_layout=[]
    cursor=start_y
    for number,title,accent,groups in roles:
        group_layout=[]
        for sub,sub_title,items in groups:
            if not items:
                raise ValueError(f'{sub} has no implementation units')
            for position,item in enumerate(items,1):
                if item[0] != f'{sub}.{position}' or not item[3].startswith('技术：'):
                    raise ValueError(f'{sub} leaf numbering or technology is invalid: {item[0]}')
            leaf_centers=[cursor+30+i*leaf_gap for i in range(len(items))]
            group_center=(leaf_centers[0]+leaf_centers[-1])/2
            group_layout.append((sub,sub_title,items,group_center,leaf_centers))
            cursor=leaf_centers[-1]+30+group_gap
        role_center=(group_layout[0][3]+group_layout[-1][3])/2
        role_layout.append((role_center,number,title,accent,group_layout))
        cursor+=role_gap-group_gap

    chart_height=cursor+130
    s=Svg(chart_height,'CloudTea V2 实际系统架构树','CloudTea V2 按代码中的客户端、接入与身份、领域应用、基础设施与外部集成、部署与验证五层结构展开。每个末级叶节点同时描述实际职责和对应技术选型。',1900,'#f7f7f3')
    s.text(60,157,'依据源码包、依赖与部署文件绘制 · 每个分支按实际单元数展开',20,MUTED)
    s.text(1840,157,'层级：1 架构层 → 1.1 模块 → 1.1.1 实现单元',18,MUTED,anchor='end')

    def vertical_box(x,center,w,h,tokens,accent,fill='#fff'):
        y=center-h/2
        s.rect(x,y,w,h,fill,accent,16)
        total=(len(tokens)-1)*34
        for i,token in enumerate(tokens):
            s.text(x+w/2,center-total/2+i*34+7,token,20 if i else 17,accent,700,'middle')

    def leaf(y,number,title,detail,technology,accent):
        x=930
        s.rect(x,y-30,890,60,'#fff','#d9dfda',8)
        s.text(x+18,y+4,number,15,accent,700)
        s.text(x+112,y-5,title,18,INK,700)
        s.text(x+112,y+19,detail,14,MUTED)
        s.text(x+870,y+4,technology,14,accent,700,'end')

    root_center=(role_layout[0][0]+role_layout[-1][0])/2
    role_x=250
    root_x=62
    root_w=116
    vertical_box(root_x,root_center,root_w,350,['CloudTea','V2','云','茶','社'],INK,'#fff')
    s.edge([(root_x+root_w,root_center),(205,root_center)],False)
    s.edge([(205,role_layout[0][0]),(205,role_layout[-1][0])],False)

    for role_center,number,title,accent,groups in role_layout:
        s.edge([(205,role_center),(role_x,role_center)],False)
        vertical_box(role_x,role_center,120,250,[number,*list(title)],accent,'#fff')
        first=groups[0][3]
        last=groups[-1][3]
        s.edge([(370,role_center),(425,role_center)],False)
        s.edge([(425,first),(425,last)],False)
        for sub,title2,items,center,leaf_centers in groups:
            s.edge([(425,center),(470,center)],False)
            s.rect(470,center-32,350,64,'#fff',accent,10,sub=='4.3')
            s.text(490,center+7,sub,16,accent,700)
            s.text(575,center+7,title2,20,INK,700)
            s.edge([(820,center),(865,center)],False)
            s.edge([(865,leaf_centers[0]),(865,leaf_centers[-1])],False)
            for leaf_center,item in zip(leaf_centers,items):
                s.edge([(865,leaf_center),(930,leaf_center)],False)
                leaf(leaf_center,*item,accent)

    foot_y=chart_height-110
    s.rect(60,foot_y,1760,65,'#fff6e6','#e2ceaa',14)
    s.text(84,foot_y+35,'架构边界',18,'#806029',700)
    s.text(184,foot_y+35,'虚线模块含需外部账号联调的适配器；自动微信交易 / 消息、RLS / COS / 病毒扫描尚未实现。',16,'#806029')
    s.text(60,chart_height-18,'图 1  CloudTea V2 实际系统架构树',16,MUTED)
    s.text(1840,chart_height-18,'依据：源码目录、依赖清单与部署文件',16,MUTED,anchor='end')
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
