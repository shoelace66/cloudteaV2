"""Render role-based functional trees as PNG, SVG and editable draw.io pages.

Only diagrams are generated. Existing source architecture and application code
are left intact. Source paths and text bounds are validated during generation.
"""
from __future__ import annotations

import hashlib
import json
from functools import lru_cache
from html import escape
from pathlib import Path
import xml.etree.ElementTree as ET

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "docs/diagrams/role-functions"
DATA = json.loads((OUT / "functions.json").read_text(encoding="utf-8"))
FONT = Path("C:/Windows/Fonts/msyh.ttc")
BOLD = Path("C:/Windows/Fonts/msyhbd.ttc")
INK, MUTED, LINE = "#233631", "#65736D", "#A8B8B0"
SCALE = 2


@lru_cache(None)
def font(size: int, bold: bool = False, scale: int = 1):
    return ImageFont.truetype(str(BOLD if bold else FONT), round(size * scale))


class Canvas:
    def __init__(self, name, title, w, h, out=OUT):
        self.name, self.title, self.w, self.h = name, title, w, h
        self.out = out
        self.nodes, self.edges = [], []

    def node(self, key, label, x, y, w, h, fill="#FFFFFF", stroke="#D9E3DC", color=INK, size=24, bold=False, align="left", radius=6, pad=15):
        lines = label.split("\n")
        for line in lines:
            assert font(size, bold).getlength(line) <= w - 2 * pad, (key, line, w, size)
        assert len(lines) * size * 1.32 <= h + 2, (key, label, h, size)
        assert x >= 0 and y >= 0 and x + w <= self.w and y + h <= self.h, key
        self.nodes.append(dict(id=key, label=label, x=x, y=y, w=w, h=h, fill=fill, stroke=stroke, color=color, size=size, bold=bold, align=align, radius=radius, pad=pad))
        return key

    def edge(self, source, target, points, color=LINE):
        assert len(points) >= 2
        self.edges.append(dict(source=source, target=target, points=points, color=color))

    def text(self, key, value, x, y, w, h, size=24, color=INK, bold=False, align="left"):
        return self.node(key, value, x, y, w, h, fill="none", stroke="none", color=color, size=size, bold=bold, align=align, radius=0, pad=0)

    def save(self):
        svg = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{self.w}" height="{self.h}" viewBox="0 0 {self.w} {self.h}" role="img" aria-labelledby="title desc">', f'<title id="title">{escape(self.title)}</title>', '<desc id="desc">角色、业务模块与具体功能构成的树状结构。连接线表示功能归属，不表示业务执行顺序。</desc>', '<rect width="100%" height="100%" fill="white"/>']
        img = Image.new("RGB", (self.w * SCALE, self.h * SCALE), "white")
        draw = ImageDraw.Draw(img)
        for e in self.edges:
            path = "M " + " L ".join(f"{x} {y}" for x, y in e["points"])
            svg.append(f'<path d="{path}" fill="none" stroke="{e["color"]}" stroke-width="2" stroke-linejoin="round"/>')
            draw.line([(round(x*SCALE), round(y*SCALE)) for x, y in e["points"]], fill=e["color"], width=2*SCALE, joint="curve")
        for n in self.nodes:
            x, y, w, h = [n[k] for k in ["x", "y", "w", "h"]]
            if n["fill"] != "none" or n["stroke"] != "none":
                svg.append(f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{n["radius"]}" fill="{n["fill"]}" stroke="{n["stroke"]}" stroke-width="1.5"/>')
                draw.rounded_rectangle((round(x*SCALE), round(y*SCALE), round((x+w)*SCALE), round((y+h)*SCALE)), radius=n["radius"]*SCALE, fill=None if n["fill"]=="none" else n["fill"], outline=None if n["stroke"]=="none" else n["stroke"], width=3)
            lines = n["label"].split("\n")
            gap = n["size"] * 1.32
            first = y + h/2 - (len(lines)-1)*gap/2
            tx = x+w/2 if n["align"]=="center" else x+n["pad"]
            anchor = "middle" if n["align"]=="center" else "start"
            for i, line in enumerate(lines):
                ty = first + i*gap
                svg.append(f'<text x="{tx}" y="{ty}" font-family="Microsoft YaHei,PingFang SC,Noto Sans CJK SC,sans-serif" font-size="{n["size"]}" font-weight="{700 if n["bold"] else 400}" fill="{n["color"]}" text-anchor="{anchor}" dominant-baseline="central">{escape(line)}</text>')
                draw.text((round(tx*SCALE),round(ty*SCALE)), line, font=font(n["size"],n["bold"],SCALE), fill=n["color"], anchor="mm" if n["align"]=="center" else "lm")
        svg.append("</svg>\n")
        svg_path = self.out / (self.name+".svg")
        svg_path.write_text("\n".join(svg), encoding="utf-8")
        ET.parse(svg_path)
        img.save(self.out / (self.name+".png"), dpi=(300,300), optimize=True)
        preview = img.copy()
        preview.thumbnail((1500,1900), Image.Resampling.LANCZOS)
        preview.save(self.out / (self.name+"-preview.png"), optimize=True)
        return img

    def drawio(self, mxfile):
        diagram = ET.SubElement(mxfile, "diagram", id=self.name, name=self.title)
        model = ET.SubElement(diagram, "mxGraphModel", dx="0", dy="0", grid="1", gridSize="10", guides="1", tooltips="1", connect="1", arrows="0", fold="1", page="1", pageScale="1", pageWidth=str(self.w), pageHeight=str(self.h), math="0", shadow="0")
        root = ET.SubElement(model,"root")
        ET.SubElement(root,"mxCell",id="0")
        ET.SubElement(root,"mxCell",id="1",parent="0")
        index = {n["id"]:n for n in self.nodes}
        for i,e in enumerate(self.edges):
            s, t = index[e["source"]], index[e["target"]]
            p0, p1 = e["points"][0], e["points"][-1]
            style = f'edgeStyle=none;rounded=0;html=0;endArrow=none;startArrow=none;strokeColor={e["color"]};strokeWidth=2;exitX={(p0[0]-s["x"])/s["w"]};exitY={(p0[1]-s["y"])/s["h"]};entryX={(p1[0]-t["x"])/t["w"]};entryY={(p1[1]-t["y"])/t["h"]};exitPerimeter=0;entryPerimeter=0;'
            cell=ET.SubElement(root,"mxCell",id=f'e{i}',style=style,edge="1",parent="1",source=e["source"],target=e["target"])
            geom=ET.SubElement(cell,"mxGeometry",relative="1",attrib={"as":"geometry"})
            if len(e["points"])>2:
                arr=ET.SubElement(geom,"Array",attrib={"as":"points"})
                for x,y in e["points"][1:-1]:ET.SubElement(arr,"mxPoint",x=str(x),y=str(y))
        for n in self.nodes:
            style = f'rounded={1 if n["radius"] else 0};arcSize=8;whiteSpace=wrap;html=0;fillColor={n["fill"]};strokeColor={n["stroke"]};strokeWidth=1.5;fontFamily=Microsoft YaHei;fontSize={n["size"]};fontColor={n["color"]};fontStyle={1 if n["bold"] else 0};align={n["align"]};verticalAlign=middle;spacingLeft={n["pad"]};spacingRight={n["pad"]};spacingTop=0;spacingBottom=0;'
            cell=ET.SubElement(root,"mxCell",id=n["id"],value=n["label"],style=style,vertex="1",parent="1")
            ET.SubElement(cell,"mxGeometry",x=str(n["x"]),y=str(n["y"]),width=str(n["w"]),height=str(n["h"]),attrib={"as":"geometry"})


def header(c, title, subtitle):
    c.text("kicker", "CLOUDTEA V2  /  云茶社", 46, 24, c.w-92, 36, 20, MUTED, True)
    c.text("heading", title, 46, 67, c.w-92, 65, 40, INK, True)
    c.text("subtitle", subtitle, 46, 139, c.w-92, 36, 22, MUTED)


def overall():
    heights = [sum(65 + len(m["items"])*36 + 18 for m in r["modules"]) for r in DATA["roles"]]
    h = 432 + max(heights) + 177
    c = Canvas("01-云茶社功能架构总图", DATA["title"], 1920, h)
    header(c, DATA["title"], "按角色展开业务模块与具体功能；连接线表示功能归属，不表示操作先后。")
    c.node("system", "CloudTea V2 云茶社", 716, 198, 488, 66, fill=INK, stroke=INK, color="#FFFFFF", size=29, bold=True, align="center")
    for col, r in enumerate(DATA["roles"]):
        x = 40 + col*630
        rid = "role-"+r["id"]
        c.node(rid, r["id"]+"  "+r["name"], x+42, 305, 548, 67, fill=r["color"], stroke=r["color"], color="#FFFFFF", size=30, bold=True, align="center")
        c.edge("system",rid,[(960,264),(960,284),(x+316,284),(x+316,305)])
        c.text(rid+"-surface",r["surface"],x+42,379,548,38,19,MUTED,align="center")
        y=432
        for j,m in enumerate(r["modules"],1):
            mid=f'{r["id"]}.{j}'
            mh=65+len(m["items"])*36
            c.node(mid+"-panel","",x+42,y,548,mh,fill="none",stroke="#D7E2DB",size=1)
            c.node(mid,mid+"  "+m["name"],x+42,y,548,49,fill=r["light"],stroke=r["light"],color=r["color"],size=27,bold=True)
            c.edge(rid,mid,[(x+42,338.5),(x+17,338.5),(x+17,y+24.5),(x+42,y+24.5)],r["color"])
            for k,label in enumerate(m["items"],1):
                fid=f'{mid}.{k}'
                fy=y+57+(k-1)*36
                c.text(fid,fid+"  "+label,x+102,fy,474,32,22,INK)
                c.edge(mid,fid,[(x+67,y+49),(x+67,fy+16),(x+102,fy+16)],LINE)
            y += mh+18
        if col==1:
            y+=40
            c.text("staff-note-title","角色与权限说明",x+52,y,525,45,27,r["color"],True)
            note_lines=["店主也可执行店员业务。","员工可经授权登录电脑工作台，","访问部分商品、知识、订单、","预约接待和经营统计功能。","本图按主要界面与职责归类，","不表示三种角色的权限互斥。"]
            c.text("staff-note","\n".join(note_lines),x+52,y+58,525,230,24,MUTED)
    footer_y=h-137
    c.text("legend","★ 后端要求店主权限　　† 外部服务须完成配置与联调",46,footer_y,1815,34,21,MUTED)
    c.text("boundary","智能选茶支持本地受控降级；冲泡方案按资料或通用参数生成。收款与退款采用人工渠道登记。",46,footer_y+41,1815,34,21,MUTED)
    c.text("basis","依据当前源码核对 · 未将未接通的自动微信支付、自动消息发送或无界面入口的后台接口列为现有页面功能",46,footer_y+82,1815,34,19,MUTED)
    return c


def detail(r):
    groups=[]
    y=232
    for j,m in enumerate(r["modules"],1):
        gh=len(m["items"])*48
        groups.append((j,m,y,gh))
        y+=gh+28
    h=y+180
    c=Canvas(f'{int(r["id"])+1:02d}-{r["name"]}功能细化图',r["name"]+"功能细化图",1460,h)
    header(c,r["name"]+"功能细化图",r["surface"]+"  ·  角色 → 功能模块 → 具体功能")
    centers=[gy+gh/2 for _,_,gy,gh in groups]
    root_y=(centers[0]+centers[-1])/2
    rid="role-"+r["id"]
    c.node(rid,r["id"]+"\n"+r["name"],46,root_y-61,240,122,fill=r["color"],stroke=r["color"],color="white",size=29,bold=True,align="center")
    for j,m,gy,gh in groups:
        mid=f'{r["id"]}.{j}'
        cy=gy+gh/2
        c.node(mid,mid+"\n"+m["name"],357,cy-45,320,90,fill=r["light"],stroke="#D2DFD7",color=r["color"],size=26,bold=True,align="center")
        c.edge(rid,mid,[(286,root_y),(320,root_y),(320,cy),(357,cy)],r["color"])
        for k,label in enumerate(m["items"],1):
            fid=f'{mid}.{k}'
            fy=gy+(k-1)*48
            c.node(fid,fid+"  "+label,748,fy,667,39,fill="#FFFFFF",stroke="#DDE5DF",size=25)
            c.edge(mid,fid,[(677,cy),(713,cy),(713,fy+19.5),(748,fy+19.5)],LINE)
    for i,line in enumerate(r["notes"]):c.text("note-"+str(i),line,46,y+16+i*35,1368,31,20,MUTED)
    c.text("legend","★ 店主权限　† 外部服务需配置联调　|　按当前页面入口归类，角色权限可重叠",46,h-43,1368,32,19,MUTED)
    return c


def evidence():
    paths=sorted({p for r in DATA["roles"] for m in r["modules"] for p in m["sources"]})
    refs=[]
    for path in paths:
        p=ROOT/path
        assert p.is_file(),path
        refs.append({"path":path,"sha256":hashlib.sha256(p.read_bytes()).hexdigest()})
    return refs


def main():
    refs=evidence()
    pages=[overall()]+[detail(r) for r in DATA["roles"]]
    mx=ET.Element("mxfile",host="app.diagrams.net",agent="CloudTea role architecture generator",version="24.7.17",type="device")
    images=[]
    for page in pages:
        images.append(page.save())
        page.drawio(mx)
    tree=ET.ElementTree(mx)
    ET.indent(tree,space="  ")
    drawio=OUT/"云茶社功能架构图.drawio"
    tree.write(drawio,encoding="utf-8",xml_declaration=True)
    ET.parse(drawio)
    # Lossless PNGs are the print masters. PDF is intentionally not generated.
    audit={"source":"local extracted source","sourceFiles":refs,"roles":len(DATA["roles"]),"modules":sum(len(r["modules"]) for r in DATA["roles"]),"functions":sum(len(m["items"]) for r in DATA["roles"] for m in r["modules"]),"pages":[{"name":p.name,"width":p.w,"height":p.h,"nodes":len(p.nodes),"edges":len(p.edges)} for p in pages],"checks":["all referenced source files exist","all text fits its declared width","all nodes fit page bounds","SVG and draw.io XML parse successfully"],"verificationScope":"Static source review and diagram artifact validation; no application execution or real cloud service verification."}
    (OUT/"source-audit.json").write_text(json.dumps(audit,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
    print(json.dumps({k:audit[k] for k in ("roles","modules","functions","pages","checks")},ensure_ascii=False,indent=2))


if __name__=="__main__":main()
