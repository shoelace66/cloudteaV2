"""Generate the current module architecture set from modules.json."""
from __future__ import annotations

import hashlib
import json
import re
import shutil
from pathlib import Path
import xml.etree.ElementTree as ET

from draw_role_architecture import Canvas

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "docs/diagrams/module-architecture"
APP_PAGES = json.loads((ROOT / "wechat-miniprogram/app.json").read_text(encoding="utf-8"))["pages"]
MIGRATIONS = sorted(int(re.match(r"V(\d+)__", p.name).group(1)) for p in (ROOT / "backend/src/main/resources/db/migration").glob("V*__*.sql"))
MIGRATION_RANGE = f"V{MIGRATIONS[0]}–V{MIGRATIONS[-1]}"
DATA = json.loads((OUT / "modules.json").read_text(encoding="utf-8").replace("{migration_range}", MIGRATION_RANGE))
INK, MUTED, LINE = "#233631", "#65736D", "#A8B8B0"
GROUPS = [
    ("business", "业务与上新推广", 68, "#EDF5F0", "#226453", [
        ("catalog/", "商品、SKU、库存与导入"), ("knowledge/", "知识版本、审核、发布、检索"),
        ("commerce/", "报价、订单、履约、退款"), ("customer/", "茶柜、冲泡、偏好、分享"),
        ("booking/、operations/", "预约、运营"), ("marketing/、merchantworkflow/", "上新推广")]),
    ("ai", "AI 与知识扩展", 674, "#EDF4FA", "#285F91", [
        ("customeragent/", "顾客智能体、操作卡与转人工"),
        ("knowledgegraph/", "图谱、授权记忆、语义向量"), ("assistant/", "原有场景助手")]),
    ("platform", "平台与共享能力", 1280, "#F4EDF9", "#775493", [
        ("identity/", "三端身份、会话与权限"), ("admin/", "平台管理 API"),
        ("integration/", "OCR、ASR、微信网关、MCP"), ("shared/", "异常映射与内容安全")]),
]


def header(c, title, subtitle):
    c.text("kicker", "CLOUDTEA V2  /  当前源码", 48, 28, c.w-96, 36, 20, MUTED, True)
    c.text("heading", title, 48, 72, c.w-96, 65, 40, INK, True)
    c.text("subtitle", subtitle, 48, 147, c.w-96, 40, 21, MUTED)


def overall():
    c=Canvas("01-云茶社模块架构总图",DATA["title"],1920,1570,out=OUT)
    header(c,DATA["title"],"三端 → 同一 Spring Boot 后端 → PostgreSQL；连接线表示调用和数据依赖。")
    c.node("system","CloudTea V2 云茶社",710,206,500,67,fill=INK,stroke=INK,color="#FFFFFF",size=30,bold=True,align="center")
    surfaces=[
        ("customer","顾客端\n微信小程序",45,"wechat-miniprogram/","#285F91"),
        ("merchant","商家端\n店主与店员共用 Web",665,"merchant-web/","#226453"),
        ("admin","平台管理端\n独立 Web",1285,"admin-web/","#775493")]
    for key,label,x,path,color in surfaces:
        c.node(key,label,x,329,590,104,fill=color,stroke=color,color="#FFFFFF",size=27,bold=True,align="center")
        c.text(key+"-path",path,x,437,590,34,18,MUTED,align="center")
        c.edge("system",key,[(960,273),(960,301),(x+295,301),(x+295,329)])
    c.node("api","统一 HTTP API  /  Spring MVC + Spring Security",210,520,1500,74,
           fill="#EAF3ED",stroke="#A9C5B1",color=INK,size=27,bold=True,align="center")
    for key,_,x,_,color in surfaces:
        c.edge(key,"api",[(x+295,433),(x+295,490),(960,490),(960,520)],color)
    c.node("backend-panel","",43,642,1834,624,fill="none",stroke="#B8CABC",size=1)
    c.text("backend-title","统一后端 · 一个 Spring Boot 模块化单体",69,655,780,45,25,INK,True)
    c.text("backend-path","backend/src/main/java/com/cloudtea/",1260,655,585,45,19,MUTED)
    for key,label,x,light,color,items in GROUPS:
        c.node(key+"-panel","",x,716,572,514,fill=light,stroke="#D7E2DB",size=1)
        c.node(key,label,x+17,731,538,57,fill=color,stroke=color,color="#FFFFFF",size=26,bold=True,align="center")
        c.edge("api",key,[(960,594),(960,700),(x+286,700),(x+286,731)],color)
        for i,(path,meaning) in enumerate(items):
            c.node(f"{key}-{i}",f"{path}  {meaning}",x+18,807+i*67,536,53,
                   fill="#FFFFFF",stroke="#D8E2D8",size=21)
    c.text("dependency-1","智能体 → catalog + knowledgegraph",695,1050,530,33,19,MUTED)
    c.text("dependency-2","场景助手 → catalog + knowledge",695,1089,530,33,19,MUTED)
    c.node("database",f"PostgreSQL + pgvector  /  Flyway {MIGRATION_RANGE}",460,1370,1000,76,
           fill="#EAF1EA",stroke="#AAC0AC",color=INK,size=28,bold=True,align="center")
    c.edge("backend-panel","database",[(960,1266),(960,1370)],LINE)
    c.text("db-note","生产 Compose 不创建数据库；由 DB_URL 指向数据库实例。",245,1458,1430,35,20,MUTED,align="center")
    c.text("boundary","文本/视觉/ASR/向量与微信原生登录已有证据；真机待验收；支付为演示；OCR/自动通知未接通。",
           48,1511,1815,37,19,MUTED)
    return c


def detail(page):
    heights=[max(105,len(m["items"])*62) for m in page["modules"]]
    h=265+sum(heights)+37*(len(heights)-1)+130
    c=Canvas(f'{page["prefix"]}-{page["name"]}',page["name"],1600,h,out=OUT)
    header(c,page["name"],page["rootPath"]+"  ·  当前可访问模块和实际代码归属")
    root_y=245+(sum(heights)+37*(len(heights)-1))/2
    c.node("root",page["root"],40,root_y-62,270,124,
           fill=page["color"],stroke=page["color"],color="#FFFFFF",size=28,bold=True,align="center")
    y=245
    for j,(module,gh) in enumerate(zip(page["modules"],heights),1):
        cy=y+gh/2; mid=f"m{j}"
        c.node(mid,f"{j}  {module['name']}",385,cy-46,340,92,
               fill=page["light"],stroke="#D5E2D8",color=page["color"],size=25,bold=True,align="center")
        c.edge("root",mid,[(310,root_y),(349,root_y),(349,cy),(385,cy)],page["color"])
        for i,item in enumerate(module["items"],1):
            iy=y+i*gh/(len(module["items"])+1); key=f"{mid}-{i}"
            c.node(key,f"{j}.{i}  {item['label']}",792,iy-24,762,48,
                   fill="#FFFFFF",stroke="#DDE5DF",size=23)
            c.edge(mid,key,[(725,cy),(759,cy),(759,iy),(792,iy)],LINE)
        y+=gh+37
    c.text("foot","连接线表示模块归属，不表示调用顺序；详细源码路径与可选能力边界见同目录说明。",
           48,h-74,1498,38,20,MUTED)
    return c


def source_evidence():
    refs={s for p in DATA["pages"] for m in p["modules"] for i in m["items"] for s in i["sources"]}
    refs.update(["deploy/compose.production.yml","backend/src/main/resources/application.yml",
                 "merchant-web/nginx.conf","admin-web/nginx.conf"])
    rows=[]
    for source in sorted(refs):
        path=ROOT/source
        assert path.exists(),source
        files=sorted(p for p in path.rglob("*") if p.is_file()) if path.is_dir() else [path]
        assert files,source
        digest=hashlib.sha256()
        for file in files:
            digest.update(file.relative_to(ROOT).as_posix().encode("utf-8"))
            digest.update(file.read_bytes())
        rows.append({"path":source,"files":len(files),"sha256":digest.hexdigest()})
    pages=json.loads((ROOT/"wechat-miniprogram/app.json").read_text(encoding="utf-8"))["pages"]
    assert len(pages) == len(set(pages)) and not any("/staff/" in p or "/staff-join/" in p for p in pages)
    page_sources = {source for source in refs if source.startswith("wechat-miniprogram/pages/")}
    expected = {str(Path("wechat-miniprogram") / Path(page).parent).replace("\\", "/") + "/" for page in pages}
    assert page_sources == expected, f"Page inventory mismatch: {page_sources ^ expected}"
    assert f"{len(pages)} 个注册页面" in json.dumps(DATA, ensure_ascii=False), "Update page count in modules.json"
    return rows


def main():
    evidence=source_evidence()
    canvases=[overall()]+[detail(p) for p in DATA["pages"]]
    mx=ET.Element("mxfile",host="app.diagrams.net",agent="CloudTea module architecture generator",
                  version="24.7.17",type="device")
    for canvas in canvases:
        canvas.save(); canvas.drawio(mx)
    # Keep the previously published SVG path usable after moving the set.
    shutil.copyfile(OUT/"01-云茶社模块架构总图.svg",ROOT/"docs/diagrams/module-architecture.svg")
    ET.indent(mx,space="  ")
    drawio=OUT/"云茶社模块架构图.drawio"
    ET.ElementTree(mx).write(drawio,encoding="utf-8",xml_declaration=True)
    ET.parse(drawio)
    audit={"basis":DATA["basis"],"sourceRefs":evidence,"registeredCustomerPages":len(APP_PAGES),"databaseMigrationRange":MIGRATION_RANGE,
           "pages":[{"name":c.name,"width":c.w,"height":c.h,"nodes":len(c.nodes),"edges":len(c.edges)} for c in canvases],
           "checks":["all referenced paths exist",f"{len(APP_PAGES)} registered pages all mapped and exclude legacy staff pages",
                     "all labels fit their nodes","all nodes fit page bounds","SVG and draw.io XML parse"],
           "scope":"Static source and diagram validation only. Runtime and real-provider evidence is linked separately in the release acceptance index."}
    (OUT/"source-audit.json").write_text(json.dumps(audit,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
    print(json.dumps({"pages":audit["pages"],"sourceRefs":len(evidence),"checks":audit["checks"]},ensure_ascii=False,indent=2))


if __name__=="__main__":main()
