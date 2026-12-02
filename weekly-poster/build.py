#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Rebuild the 小满 AI · GitHub AI 开源周榜 poster (1080x2400) as HTML + PNG.

Strategy
 1. every text block is rendered alone on a black canvas ("slot probe") so its
    ink box can be measured without neighbours interfering;
 2. font-size is fitted to the target ink height, letter-spacing to the target
    ink width;
 3. the final poster places each block so that its ink box lands exactly on the
    box measured in the original screenshot.
"""
import json
import os
import subprocess
import sys
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
HTML = os.path.join(HERE, "poster.html")
PNG = os.path.join(HERE, "github-ai-weekly-rank47-1080x2400.png")
PROBE_HTML = os.path.join(HERE, ".probe.html")
PROBE_PNG = os.path.join(HERE, ".probe.png")
STATE = os.path.join(HERE, "state.json")
CHROME = r"C:\Program Files\Google\Chrome\Application\chrome.exe"

CN = "'Microsoft YaHei','PingFang SC','Noto Sans SC',sans-serif"
LAT = "'Segoe UI','Microsoft YaHei',Arial,sans-serif"
YELLOW = "#ffd60a"
POSTER_H = 1886
POSTER_TOP = 200

ROWS = [
    (1, "rea", "· 总 47.4 万", "逆向", "+11,684",
     "用 Agent 逆向分析一个 App 到底怎么跑的", "上周 +11,678 · 持平",
     dict(name=(159, 621, 51, 20), total=(228, 621, 105, 21), chip=(714, 629, 42, 22),
          big=(881, 610, 142, 36), desc=(156, 666, 455, 26), stat=(840, 678, 182, 19))),
    (2, "superpowers", "· 总 32.4 万", "技能框架", "+5,854",
     "把软件工程流程封装成 AI 能用的技能包", "上周 +2,284 · 加速 +156%",
     dict(name=(157, 757, 231, 29), total=(405, 757, 105, 20), chip=(714, 764, 87, 23),
          big=(896, 746, 127, 34), desc=(156, 801, 421, 25), stat=(778, 814, 244, 20))),
    (3, "ui-ux-pro-max-skill", "· 总 15.3 万", "设计", "+2,774",
     "给 AI 装上设计师脑子，出的页面不再土", "上周 +2,123 · 加速 +31%",
     dict(name=(157, 881, 263, 29), total=(438, 892, 105, 21), chip=(713, 900, 44, 23),
          big=(896, 882, 128, 34), desc=(156, 938, 421, 24), stat=(790, 950, 233, 20))),
    (4, "hermes-agent", "· 总 26.5 万", "Agent", "+1,702",
     "会越用越懂你的 AI 助手，可以自己部署", "上周 +1,152 · 加速 +48%",
     dict(name=(158, 1020, 249, 38), total=(424, 1028, 105, 21), chip=(713, 1038, 67, 22),
          big=(896, 1018, 125, 34), desc=(156, 1074, 421, 24), stat=(789, 1086, 233, 20))),
    (5, "n8n", "· 总 21.2 万", "自动化", "+1,187",
     "拖拽拼流程做自动化，自带 AI 节点", "上周 +571 · 加速 +108%",
     dict(name=(158, 1157, 63, 28), total=(239, 1164, 105, 21), chip=(715, 1172, 64, 22),
          big=(896, 1154, 126, 34), desc=(156, 1210, 373, 25), stat=(795, 1222, 228, 20))),
    (6, "spec-kit", "· 总 15.1 万", "开发流程", "+1,062",
     "把需求写成 AI 能照着执行的规格书", "上周 +722 · 加速 +47%",
     dict(name=(157, 1292, 142, 38), total=(316, 1301, 105, 20), chip=(713, 1308, 88, 23),
          big=(896, 1290, 125, 34), desc=(156, 1346, 372, 23), stat=(806, 1358, 216, 20))),
    (7, "openclaw", "· 总 39.5 万", "Agent", "+502",
     "AI 直接接管你的电脑，跨系统执行任务", "上周 +225 · 加速 +123%",
     dict(name=(157, 1428, 173, 38), total=(345, 1436, 105, 21), chip=(713, 1446, 67, 22),
          big=(930, 1426, 91, 29), desc=(156, 1482, 414, 24), stat=(795, 1494, 228, 20))),
    (8, "open-webui", "· 总 15.9 万", "界面", "+498",
     "给自己搭一个网页版 ChatGPT，数据留本地", "上周 +430 · 加速 +16%",
     dict(name=(157, 1564, 215, 38), total=(389, 1572, 105, 21), chip=(714, 1581, 43, 22),
          big=(930, 1562, 92, 29), desc=(156, 1618, 466, 24), stat=(806, 1630, 216, 20))),
    (9, "langchain", "· 总 10 万", "框架", "+397",
     "搭 Agent 的基础框架，开发者天天用", "上周 +249 · 加速 +59%",
     dict(name=(158, 1700, 171, 39), total=(347, 1709, 105, 20), chip=(713, 1716, 43, 22),
          big=(930, 1698, 92, 29), desc=(156, 1754, 394, 27), stat=(806, 1766, 216, 20))),
    (10, "langflow", "· 总 15.7 万", "流程编排", "+159",
     "拖拽连线就能搭 AI 流程，不写代码", "上周 +172 · 放缓 −8%",
     dict(name=(158, 1836, 157, 39), total=(331, 1844, 105, 21), chip=(714, 1852, 87, 23),
          big=(930, 1834, 91, 30), desc=(156, 1889, 373, 24), stat=(824, 1901, 198, 21))),
]

CHIP_COLOR = ["#ff897b", "#84c9ff", "#ffa1c8", "#ffd400", "#95e6ab",
              "#f8cb92", "#ffd400", "#c6a9f9", "#8bdddb", "#fbb56d"]


def elements():
    els = [
        dict(id="eyebrow", text="小满 ｜ AI 提效 · 每周一张", fam=CN, w=400, color="#b3b8b8",
             ink=(56, 244, 304, 29), fs=30, ls=0.5),
        dict(id="t1", text="GitHub AI", fam=LAT, w=800, color="#ffffff",
             ink=(56, 317, 466, 80), fs=104, ls=-2),
        dict(id="t2", text="开源周榜", fam=CN, w=800, color=YELLOW,
             ink=(53, 421, 381, 93), fs=104, ls=0),
        dict(id="week", text="第 47 周 ｜ 2026 · 11 · 16 — 11 · 22", fam=CN, w=400,
             color="#a8adb1", ink=(56, 520, 472, 34), fs=32, ls=0.2),

        dict(id="sort", text="按本周净增排", fam=CN, w=600, color="#7d8184",
             ink=(856, 296, 167, 28), fs=27, ls=0.4),
        dict(id="fetch", text="11—22 抓取 · 整 7 天", fam=CN, w=400, color="#6f7371",
             ink=(790, 336, 233, 26), fs=25, ls=0.2),
        dict(id="insight", text="中段在发力", fam=CN, w=600, color="#8d8f89",
             ink=(895, 392, 125, 25), fs=25, ls=0.5),
        dict(id="big", text="8/10", fam=LAT, w=800, color=YELLOW,
             ink=(760, 433, 130, 52), fs=64, ls=-1),
        dict(id="biglabel", text="个在加速", fam=CN, w=400, color="#68686a",
             ink=(920, 450, 103, 25), fs=25, ls=0.4),
        dict(id="share", text="第一名占 45%", fam=CN, w=600, color="#e2e3dd",
             ink=(858, 496, 164, 25), fs=25, ls=0.4),
        dict(id="prev", text="（上期 60%）", fam=CN, w=400, color="#8a8c87",
             ink=(891, 530, 123, 21), fs=22, ls=0),

        dict(id="brand", text="小满 ｜ AI 提效", fam=CN, w=700, color="#ecdd75",
             ink=(56, 1974, 182, 30), fs=30, ls=0.5),
        dict(id="f1", text="口径：同批 10 个仓库在 11—16 与 11—22 两次快照的 star 差值，整 7 天（上期 5 天）",
             fam=CN, w=400, color="#4d545c", ink=(57, 2017, 719, 20), fs=23, ls=0),
        dict(id="f2", text="两期榜单面板相同，可逐行对比；不混新仓库，避免用没测过的仓充数",
             fam=CN, w=400, color="#4d545c", ink=(56, 2049, 588, 19), fs=23, ls=0),
    ]
    for rank, name, total, chip, delta, desc, stat, m in ROWS:
        rid = "r%d" % rank
        els += [
            dict(id=rid + "rank", text=str(rank), fam=LAT, w=800,
                 color=("#ffd60a" if rank <= 3 else "#5f6a73"),
                 ink=(83 if rank > 1 else 84, 612 + 136 * (rank - 1) + 16, 24 if rank < 10 else 30, 35),
                 fs=46, ls=0),
            dict(id=rid + "name", text=name, fam=LAT, w=700, color="#ffffff",
                 ink=m["name"], fs=34, ls=0),
            dict(id=rid + "total", text=total, fam=CN, w=400, color="#90959a",
                 ink=m["total"], fs=23, ls=0),
            dict(id=rid + "chip", text=chip, fam=CN, w=600, color=CHIP_COLOR[rank - 1],
                 ink=m["chip"], fs=22, ls=0.3),
            dict(id=rid + "big", text=delta, fam=LAT, w=800, color="#f3d64b",
                 ink=m["big"], fs=40, ls=0),
            dict(id=rid + "desc", text=desc, fam=CN, w=400, color="#e0e5eb",
                 ink=m["desc"], fs=26, ls=0),
            dict(id=rid + "stat", text=stat, fam=CN, w=400, color="#b7bcc1",
                 ink=m["stat"], fs=21, ls=0),
        ]
    return els


def load_state(els):
    if os.path.exists(STATE):
        with open(STATE, encoding="utf-8") as fh:
            st = json.load(fh)
        for e in els:
            st.setdefault(e["id"], dict(dx=0.0, dy=0.0, fs=e["fs"], ls=e["ls"], scale=1.0))
            st[e["id"]].setdefault("fs", e["fs"])
            st[e["id"]].setdefault("scale", 1.0)
            st[e["id"]].setdefault("ls", e["ls"])
            st[e["id"]].setdefault("weight", e["w"])
            st[e["id"]].setdefault("color", e["color"])
        return st
    return {e["id"]: dict(dx=0.0, dy=0.0, fs=e["fs"], ls=e["ls"], scale=1.0,
                          weight=e["w"], color=e["color"]) for e in els}


def css_text(e, s, left, top, visible=True):
    tf = ""
    if abs(s.get("scale", 1.0) - 1.0) > 0.002:
        tf = "transform:scaleX(%.4f);transform-origin:0 50%%;" % s["scale"]
    return ("position:absolute;left:%.2fpx;top:%.2fpx;font-family:%s;font-weight:%d;"
            "font-size:%.2fpx;letter-spacing:%.3fpx;color:%s;line-height:1;white-space:nowrap;"
            "opacity:%d;%s" % (left, top, e["fam"], s.get("weight", e["w"]), s["fs"], s["ls"],
                               s.get("color", e["color"]), 1 if visible else 0, tf))


def probe(els, st, batch=30):
    """Render every element alone and measure its ink size + offset from its box."""
    boxes = {}
    bands = 200
    groups = [els[i:i + batch] for i in range(0, len(els), batch)]
    for grp in groups:
        height = bands * len(grp) + 80
        body = []
        for i, e in enumerate(grp):
            body.append('<div style="%s">%s</div>'
                        % (css_text(e, st[e["id"]], 60, i * bands + 50), e["text"]))
        html = ("<!doctype html><html><head><meta charset='utf-8'><style>"
                "html,body{margin:0;padding:0;width:1080px;height:%dpx;background:#000}"
                "body{-webkit-font-smoothing:antialiased;text-rendering:geometricPrecision}"
                "</style></head><body>%s</body></html>" % (height, "".join(body)))
        with open(PROBE_HTML, "w", encoding="utf-8") as fh:
            fh.write(html)
        if os.path.exists(PROBE_PNG):
            os.remove(PROBE_PNG)
        subprocess.run([CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars",
                        "--force-device-scale-factor=1", "--window-size=1080,%d" % height,
                        "--no-first-run", "--disable-extensions", "--virtual-time-budget=2000",
                        "--screenshot=" + PROBE_PNG, "file:///" + PROBE_HTML.replace("\\", "/")],
                       check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        img = Image.open(PROBE_PNG).convert("RGB")
        px = img.load()
        for i, e in enumerate(grp):
            y0 = max(0, i * bands + 50 - 15)
            y1 = min(img.height - 1, i * bands + 50 + 185)
            xs = []; ys = []
            for y in range(max(0, y0), y1):
                for x in range(0, img.width):
                    r, g, b = px[x, y]
                    if max(r, g, b) > 40:
                        xs.append(x); ys.append(y)
            if xs:
                boxes[e["id"]] = (min(xs), min(ys) - (i * bands + 50),
                                   max(xs) - min(xs) + 1, max(ys) - min(ys) + 1)
            else:
                boxes[e["id"]] = None
    return boxes


def fit(els, rounds=3, freeze_fs=2):
    st = load_state(els)
    for rnd in range(rounds):
        bx = probe(els, st)
        for e in els:
            got = bx.get(e["id"])
            if not got:
                print("  %-12s NO INK" % e["id"]); continue
            s = st[e["id"]]
            gx, gy, gw, gh = got
            # offset between the box we control and where the ink actually lands
            s["dx"] = gx - 60.0
            s["dy"] = gy
            tx, ty, tw, th = e["ink"]
            if gh and rnd < freeze_fs:
                s["fs"] *= 1 + (th / gh - 1) * 0.9
            if gw:
                r = 1 + (tw / gw - 1) * 0.9
                s["scale"] = min(1.25, max(0.68, s.get("scale", 1.0) * r))
        with open(STATE, "w", encoding="utf-8") as fh:
            json.dump(st, fh, ensure_ascii=False, indent=1)
        errs = []
        for e in els:
            got = bx.get(e["id"])
            if got:
                errs.append((abs(got[2] - e["ink"][2]), abs(got[3] - e["ink"][3]), e["id"]))
        errs.sort(reverse=True)
        print("round %d worst width errs: %s" % (rnd + 1, errs[:4]))
    return st


def hex2rgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def stats_for(img, box, thr=70, q=0.97):
    """(p97 colour, ink pixel count) inside box."""
    x, y, w, h = box
    px = img.load()
    cols = []
    for yy in range(max(0, y), min(img.height, y + h)):
        for xx in range(max(0, x), min(img.width, x + w)):
            c = px[xx, yy]
            if max(c) > thr:
                cols.append(c)
    if not cols:
        return (0, 0, 0), 0
    cols.sort(key=lambda c: c[0] + c[1] + c[2])
    return cols[int(len(cols) * q) if len(cols) > 3 else -1], len(cols)


def appearance_fit(els, st, rounds=3, reference=None, allow_weight=True, q=0.97):
    """Match text colour (p97 of the glyph pixels) and weight (ink density)."""
    ref = Image.open(reference or os.path.join(HERE, "original.jpg")).convert("RGB")
    weights = [300, 400, 500, 600, 700, 800]
    for rnd in range(rounds):
        build_final(els, st)
        render_final()
        img = Image.open(PNG).convert("RGB")
        moved = 0
        for e in els:
            if e["id"].endswith("rank"):
                continue
            rc, rn = stats_for(ref, e["ink"], q=q)
            mc, mn = stats_for(img, e["ink"], q=q)
            if not rn or not mn:
                continue
            s = st[e["id"]]
            cur = hex2rgb(s.get("color", e["color"]))
            shift = tuple(max(-26, min(26, rc[i] - mc[i])) for i in range(3))
            if max(abs(v) for v in shift) >= 3:
                new = tuple(max(0, min(255, cur[i] + shift[i])) for i in range(3))
                s["color"] = "#%02x%02x%02x" % new
                moved += 1
            ratio = rn / mn
            if allow_weight and (ratio < 0.88 or ratio > 1.14):
                cur_w = s.get("weight", e["w"])
                idx = weights.index(cur_w) if cur_w in weights else 4
                idx += -1 if ratio < 0.88 else 1
                idx = max(0, min(len(weights) - 1, idx))
                if weights[idx] != cur_w:
                    s["weight"] = weights[idx]
                    moved += 1
        with open(STATE, "w", encoding="utf-8") as fh:
            json.dump(st, fh, ensure_ascii=False, indent=1)
        print("appearance round %d: %d adjustments" % (rnd + 1, moved))
    build_final(els, st)
    render_final()


STATUSBAR = """
<div style="position:absolute;left:56px;top:16px;font-family:%(lat)s;font-weight:600;
     font-size:33px;letter-spacing:1px;color:#f2f2f2;line-height:1">8:28</div>
<div style="position:absolute;left:186px;top:-26px;width:700px;height:126px;
     border:2px solid rgba(255,255,255,0.09);border-radius:63px"></div>
<div style="position:absolute;left:392px;top:33px;width:430px;white-space:nowrap;overflow:hidden;
     font-family:%(cn)s;font-weight:400;font-size:21px;letter-spacing:0.4px;color:#8d8d8d;
     line-height:1">解包澎湃音量解锁A</div>
<div style="position:absolute;right:82px;top:24px;width:92px;height:46px;border-radius:10px;
     border:2.5px solid #d0d0d0"></div>
<div style="position:absolute;right:78px;top:32px;width:82px;height:30px;border-radius:6px;
     background:#ececec"></div>
<div style="position:absolute;right:72px;top:38px;width:6px;height:18px;border-radius:3px;
     background:#d0d0d0"></div>
<div style="position:absolute;right:184px;top:34px;width:34px;height:26px;
     border-top:4px solid #dedede;border-radius:50%%/60%% 60%% 0 0"></div>
""" % dict(lat=LAT, cn=CN)


def build_final(els, st):
    zebra = []
    for i in range(10):
        if i % 2 == 1:
            y0 = 612 + 136 * i - POSTER_TOP - 20
            zebra.append('<div style="left:40px;top:%dpx;width:1000px;height:118px;'
                         'border-radius:14px;background:rgba(255,255,255,0.022)"></div>' % y0)
    body = []
    for e in els:
        s = st[e["id"]]
        left = e["ink"][0] - s["dx"]
        top = e["ink"][1] - POSTER_TOP - s["dy"]
        body.append('<div style="%s">%s</div>' % (css_text(e, s, left, top), e["text"]))
    badge = ('<div style="position:absolute;left:55px;top:410px;width:78px;height:70px;'
             'border-radius:20px;background:#ffd60a"></div>'
             '<div style="position:absolute;left:55px;top:410px;width:78px;height:70px;'
             'display:flex;align-items:center;justify-content:center;font-family:%s;'
             'font-weight:800;font-size:40px;line-height:1;color:#0d1316">1</div>' % LAT)
    html = """<!doctype html>
<html><head><meta charset="utf-8"><title>GitHub AI 开源周榜 · 第 47 周</title>
<style>
 html,body{margin:0;padding:0;width:1080px;height:2400px;background:#000;overflow:hidden}
 body{-webkit-font-smoothing:antialiased;text-rendering:geometricPrecision}
 #poster{position:absolute;left:0;top:%dpx;width:1080px;height:%dpx;overflow:hidden;
   background:
     radial-gradient(660px 470px at 90%% 60px, rgba(150,132,44,0.19), rgba(150,132,44,0) 74%%),
     radial-gradient(760px 420px at 2%% 30px, rgba(20,40,38,0.55), rgba(20,40,38,0) 70%%),
     linear-gradient(180deg,#101313 0px,#101616 240px,#14191b 400px,#151a20 560px,
       #1a1e26 780px,#1a1e26 1500px,#1b222a 1830px)}
 #poster>div{position:absolute}
</style></head><body>
%s
<div id="poster">
%s
%s
%s
</div>
</body></html>
""" % (POSTER_TOP, POSTER_H, STATUSBAR, "\n".join(zebra), badge, "\n".join(body))
    with open(HTML, "w", encoding="utf-8") as fh:
        fh.write(html)


def render_final():
    if os.path.exists(PNG):
        os.remove(PNG)
    subprocess.run([CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars",
                    "--force-device-scale-factor=1", "--window-size=1080,2400",
                    "--no-first-run", "--disable-extensions", "--virtual-time-budget=3000",
                    "--screenshot=" + PNG, "file:///" + HTML.replace("\\", "/")],
                   check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    print("wrote", PNG)


if __name__ == "__main__":
    rounds = int(sys.argv[1]) if len(sys.argv) > 1 else 3
    els = elements()
    if "--appearance" in sys.argv:
        st = load_state(els)
        appearance_fit(els, st, allow_weight=("--color-only" not in sys.argv))
    elif "--full" in sys.argv:
        st = fit(els, 3)
        appearance_fit(els, st, 2, allow_weight=True)
        st = fit(els, 3)
        appearance_fit(els, st, 3, allow_weight=False, q=0.995)
    else:
        st = fit(els, rounds)
        build_final(els, st)
        render_final()
