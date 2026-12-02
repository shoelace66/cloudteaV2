"""把小程序用户端打包成网页版：dist/ 下的文件原样上传到 CloudBase 静态托管的 /h5/ 即可。

    python build.py

产出：
  dist/index.html      外壳页面（电脑上带手机外框，手机上全屏）
  dist/runtime.css     内置组件默认样式和外框样式
  dist/runtime.js      在浏览器里运行小程序页面代码的外壳（runtime/*.js 按顺序拼接）
  dist/mp-bundle.js    小程序源码：js 模块、wxml、wxss、页面配置，以及内联的小图标
  dist/assets/...      较大的图片（照小程序里的路径存放）和示例录音
小程序源码一行不改；以后小程序改了，重新运行本脚本即可同步。
"""
import base64
import json
import os
import shutil
import time

HERE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.normpath(os.path.join(HERE, "..", "wechat-miniprogram"))
DIST = os.path.join(HERE, "dist")
VOICE_SAMPLE = os.path.join(HERE, "assets", "voice-sample.mp3")
RUNTIME = ["core.js", "css.js", "dom.js", "builtins.js", "instance.js", "ui.js", "router.js", "wx.js", "boot.js"]
DEMO_ENV = {
    "username": "CLOUDTEA_H5_DEMO_USERNAME",
    "password": "CLOUDTEA_H5_DEMO_PASSWORD",
    "storeId": "CLOUDTEA_H5_DEMO_STORE_ID",
}
SKIP_DIRS = ("pages/staff", "node_modules", "scripts", "miniprogram_npm", ".")
SKIP_FILES = {"project.config.json", "project.private.config.json", "sitemap.json"}
INLINE_LIMIT = 24 * 1024
MIME = {".png": "image/png", ".jpg": "image/jpeg", ".jpeg": "image/jpeg", ".gif": "image/gif", ".webp": "image/webp"}


def read(path):
    with open(path, encoding="utf-8") as f:
        return f.read()


def collect():
    modules, wxml, wxss, cfg = {}, {}, {}, {}
    for dp, dn, fns in os.walk(SRC):
        rel_dir = os.path.relpath(dp, SRC).replace("\\", "/")
        rel_dir = "" if rel_dir == "." else rel_dir
        if rel_dir.startswith(SKIP_DIRS) or rel_dir.startswith("assets"):
            dn[:] = []
            continue
        for fn in sorted(fns):
            rel = rel_dir + "/" + fn if rel_dir else fn
            ext = os.path.splitext(fn)[1]
            path = os.path.join(dp, fn)
            if ext == ".js":
                modules[rel] = read(path)
            elif ext == ".wxml":
                wxml[rel[:-5]] = read(path)
            elif ext == ".wxss":
                wxss[rel] = read(path)
            elif ext == ".json" and fn not in SKIP_FILES:
                cfg[rel[:-5]] = json.loads(read(path))
    return modules, wxml, wxss, cfg


def assets():
    inline, files = {}, []
    root = os.path.join(SRC, "assets")
    for dp, dn, fns in os.walk(root):
        for fn in sorted(fns):
            ext = os.path.splitext(fn)[1].lower()
            if ext not in MIME:
                continue
            path = os.path.join(dp, fn)
            rel = "assets/" + os.path.relpath(path, root).replace("\\", "/")
            if os.path.getsize(path) <= INLINE_LIMIT:
                with open(path, "rb") as f:
                    inline[rel] = "data:%s;base64,%s" % (MIME[ext], base64.b64encode(f.read()).decode())
            else:
                files.append((path, rel))
    return inline, files


def main():
    modules, wxml, wxss, cfg = collect()
    if "app.js" not in modules or not cfg.get("app", {}).get("pages"):
        raise SystemExit("找不到小程序源码或页面配置：" + SRC)
    demo = {key: os.environ.get(name) for key, name in DEMO_ENV.items()}
    if any(demo.values()) and not all(demo.values()):
        raise SystemExit("自动登录需要同时设置：" + ", ".join(DEMO_ENV.values()))
    runtime = "\n".join(read(os.path.join(HERE, "runtime", name)) for name in RUNTIME)
    runtime = runtime.replace("/* __DEMO_CONFIG__ */ null", json.dumps(demo if all(demo.values()) else None))
    inline, files = assets()
    if os.path.isdir(DIST):
        shutil.rmtree(DIST)
    os.makedirs(DIST)
    version = time.strftime("%Y%m%d%H%M")

    parts = ["/* 由 build.py 生成：知茶智坊小程序用户端源码（未改动） */\n(function(){var MP=window.MP;\n"]
    for path in sorted(modules):
        parts.append("MP.define(%s,function(module,exports,require,setTimeout,clearTimeout,setInterval,clearInterval){\n%s\n});\n" % (json.dumps(path), modules[path]))
    parts.append("MP.wxml=%s;\n" % json.dumps(wxml, ensure_ascii=False))
    parts.append("MP.wxss=%s;\n" % json.dumps(wxss, ensure_ascii=False))
    parts.append("MP.json=%s;\n" % json.dumps(cfg, ensure_ascii=False))
    parts.append("MP.assets=%s;\n" % json.dumps(inline))
    parts.append("})();\n")
    with open(os.path.join(DIST, "mp-bundle.js"), "w", encoding="utf-8") as f:
        f.write("".join(parts))

    with open(os.path.join(DIST, "runtime.js"), "w", encoding="utf-8") as f:
        f.write(runtime)
    shutil.copy(os.path.join(HERE, "runtime", "runtime.css"), os.path.join(DIST, "runtime.css"))

    html = read(os.path.join(HERE, "index.html")).replace("__VERSION__", version)
    html = html.replace("__LOGO__", inline.get("assets/icons/tea-cream.png", ""))
    with open(os.path.join(DIST, "index.html"), "w", encoding="utf-8") as f:
        f.write(html)

    for path, rel in files:
        out = os.path.join(DIST, rel.replace("/", os.sep))
        os.makedirs(os.path.dirname(out), exist_ok=True)
        shutil.copy(path, out)
    if os.path.isfile(VOICE_SAMPLE):
        os.makedirs(os.path.join(DIST, "assets"), exist_ok=True)
        shutil.copy(VOICE_SAMPLE, os.path.join(DIST, "assets", "voice-sample.mp3"))

    total = 0
    print("模块 %d 个，模板 %d 个，样式 %d 个，配置 %d 个，内联图片 %d 张" % (len(modules), len(wxml), len(wxss), len(cfg), len(inline)))
    for dp, dn, fns in os.walk(DIST):
        for fn in sorted(fns):
            p = os.path.join(dp, fn)
            size = os.path.getsize(p)
            total += size
            print("  %-46s %8.1f KB" % (os.path.relpath(p, DIST).replace("\\", "/"), size / 1024))
    print("合计 %.1f KB，版本 %s" % (total / 1024, version))


if __name__ == "__main__":
    main()
