#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""爬取酷安机型图片 → 上传自有图床 → 生成 model→图片URL 的 JSON。

三阶段，用 --stage 控制：
  fetch   从 Cloudflare 公开方案 API 分页拉取去重机型 → models.json
  search  逐机型搜索酷安 + 匹配 → mapping.json
  upload  下载 logo → 上图床 → device_images.json（并镜像到图床 unicanta/db/）

图床协议见 ImageBed.kt：POST /api/upload，字段 file/uid/fileName/folder/overwrite。
"""

import argparse
import json
import os
import re
import sys
import time
import urllib.parse

import requests

BED_BASE = "https://cloudflare-imgbed-erh.pages.dev"
BED_TOKEN = "imgbed_a9ca1aaf9b3ada8ef67725bc04122824f1db3123dc4a5b46434f1fad2c24cb20"
BED_FOLDER = "unicanta/机型"          # 每台机器一张图放这里
BED_DB_FOLDER = "unicanta/db"          # JSON 清单镜像到这里
BED_JSON_NAME = "device_images.json"

RENDER_BASE = "https://coolapk-desktop-latest.onrender.com"

COMMUNITY_API_BASE = os.environ.get("UNICANTA_API_BASE_URL", "https://unicanta-edge.pages.dev").rstrip("/")
OUT_DIR = os.path.dirname(os.path.abspath(__file__))
MODELS_JSON = os.path.join(OUT_DIR, "models.json")
MAPPING_JSON = os.path.join(OUT_DIR, "mapping.json")
FINAL_JSON = os.path.join(OUT_DIR, "device_images.json")

PROXY = {"http": "http://127.0.0.1:3067", "https": "http://127.0.0.1:3067"}

BRAND_TOKENS = [
    "samsung", "三星", "honor", "荣耀", "xiaomi", "小米", "redmi", "红米",
    "oneplus", "一加", "realme", "真我", "huawei", "华为", "meizu", "魅族",
    "nubia", "努比亚", "redmagic", "红魔", "motorola", "摩托罗拉", "moto",
    "oppo", "vivo", "iqoo", "poco", "google", "pixel", "galaxy",
]

UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/152.0.0.0 Safari/537.36"

# 搜索匹配不到或匹配错的手动修正：model -> (coolapk_id, alias, logo)
OVERRIDES = {
    "PDCM00": ("1688", "OPPOReno3", "https://image.coolapk.com/product_logo/2019/1226/16/0_7258_498@634x640.png"),
    "2407FRK8EC": ("3859", "RedmiK70至尊版", "https://image.coolapk.com/product_logo/2024/0719/21/0_6486_5498_749@1080x1080.png"),
    "M2007J1SC": ("2116", "小米10至尊纪念版", "https://image.coolapk.com/product_logo/2020/0811/21/0_3601_5761@800x800.jpg"),
    "Mi 10": ("1654", "小米10", "https://image.coolapk.com/product_logo/2020/0213/19/0_2794_4742@800x800.jpg"),
    "21051182C": ("2075", "小米平板5", "https://image.coolapk.com/product_logo/2021/0810/21/0_3648_6791@800x800.png"),
    "M2105K81AC": ("2447", "小米平板5Pro", "https://image.coolapk.com/product_logo/2021/0810/22/0_4166_248@800x800.png"),
    "24091RPADC": ("4208", "小米平板7Pro", "https://image.coolapk.com/product_logo/2024/1029/21/0_7575_0786_991@512x512.png"),
    "25032RP42C": ("4675", "小米平板7Ultra", "https://image.coolapk.com/product_logo/2025/0522/22/0_3271_2854_832@800x800.png"),
    "25053RP5CC": ("4779", "小米平板7SPro", "https://image.coolapk.com/product_logo/2025/0626/20/0_0773_4051_112@800x800.png"),
    "SM-S9180": ("3003", "三星GalaxyS23Ultra", "https://image.coolapk.com/product_logo/2023/1009/15/0_6344_0638_137@900x900.png"),
    "SM-S9280": ("3629", "三星GalaxyS24Ultra", "https://image.coolapk.com/product_logo/2024/0119/12/0_7048_4883_453@900x900.png"),
    "SM-S9380": ("4349", "三星GalaxyS25Ultra", "https://image.coolapk.com/product_logo/2025/0123/02/0_0199_983_886@512x512.png"),
    "SM-F9560": ("3704", "三星GalaxyZFold6", "https://image.coolapk.com/product_logo/2024/0710/22/0_0701_3943_151@512x512.png"),
    "M2012K10C": ("2339", "RedmiK40游戏增强版", "https://image.coolapk.com/product_logo/2021/0428/09/0_3587_779@350x350.jpg"),
    "25102RK69C": ("5065", "REDMIK90ProMax", "https://image.coolapk.com/product_logo/2025/1023/21/0_5605_4395_149@512x512.png"),
    "NX809J": ("5072", "红魔11PRO+", "https://image.coolapk.com/product_logo/2025/1017/16/0_9221_0251_632@512x512.png"),
    "NX741J": ("4186", "努比亚Z70Ultra", "https://image.coolapk.com/product_logo/2024/1121/15/0_3511_7086_414@1634x1634.png"),
}

# 酷安没有对应产品，或「通用」这类虚拟机型，从匹配结果里摘掉。
DROP = {"universal", "2512BPNDAC"}


def log(msg):
    print(msg, flush=True)


def norm(s):
    """去掉品牌词 + 非字母数字后的小写核心名。"""
    s = (s or "").lower()
    for t in BRAND_TOKENS:
        s = s.replace(t, "")
    return re.sub(r"[^0-9a-z\u4e00-\u9fff]", "", s)


def match_score(query, alias):
    q, a = norm(query), norm(alias)
    if not q or not a:
        return 0
    if q == a:
        return 100
    if len(q) >= 3 and len(a) >= 3 and (q in a or a in q):
        return 80
    return 0


# ---------------- fetch ----------------

def fetch_models():
    rows, seen_cursors = [], set()
    before = None
    while True:
        params = {"limit": 100}
        if before is not None:
            params["before"] = before
        response = requests.get(f"{COMMUNITY_API_BASE}/api/v1/plans", params=params,
                                proxies=PROXY, timeout=60)
        response.raise_for_status()
        page = response.json()
        if not isinstance(page, dict) or not isinstance(page.get("items"), list):
            raise ValueError("Cloudflare plans API returned an invalid page")
        items = page["items"]
        if any(not isinstance(row, dict) for row in items):
            raise ValueError("Cloudflare plans API returned an invalid plan")
        rows.extend(items)
        before = page.get("nextBefore")
        if before is None:
            break
        if not isinstance(before, str) or not before or before in seen_cursors or not items:
            raise ValueError("Cloudflare plans API returned an invalid pagination cursor")
        seen_cursors.add(before)
    rows.sort(key=lambda row: (row.get("brand") or "", row.get("model") or ""))
    # 归一：按 model 去重，非空 market_name / brand 优先
    by_model, order = {}, []
    for row in rows:
        brand = (row.get("brand") or "").strip()
        model = (row.get("model") or "").strip()
        mn = (row.get("market_name") or "").strip()
        if not model:
            continue
        key = model.lower()
        if key not in by_model:
            by_model[key] = {"brand": brand, "model": model, "market_name": mn}
            order.append(key)
        else:
            cur = by_model[key]
            if mn and not cur["market_name"]:
                cur["market_name"] = mn
            if brand and not cur["brand"]:
                cur["brand"] = brand
    return [by_model[k] for k in order]


# ---------------- render 会话 ----------------

def init_render():
    s = requests.Session()
    s.headers.update({
        "Origin": RENDER_BASE,
        "sec-fetch-site": "same-origin",
        "sec-fetch-mode": "cors",
        "User-Agent": UA,
        "Content-Type": "application/json",
    })
    for _ in range(3):
        try:
            s.post(f"{RENDER_BASE}/api/session", timeout=30)
            return s
        except Exception as e:
            log(f"  session init retry: {e}")
            time.sleep(3)
    raise RuntimeError("无法初始化 render 会话")


def search_all(sess, query):
    for attempt in range(3):
        try:
            r = sess.post(f"{RENDER_BASE}/api/command/search_all",
                          json={"query": query, "page": 1}, timeout=60)
            if r.status_code in (429, 503):
                log(f"  rate-limit {r.status_code}, wait {5*(attempt+1)}s")
                time.sleep(5 * (attempt + 1))
                continue
            return r.json()
        except Exception as e:
            log(f"  search error {query}: {e}")
            time.sleep(3)
    return {"code": -1}


def product_entities(data):
    out = []
    for group in data or []:
        for e in group.get("entities", []):
            if e.get("entityType") == "product" or e.get("entityTemplate") == "product":
                out.append(e)
    return out


# ---------------- search ----------------

def fallback_queries(name):
    """一个名字搜不到时的候选短词。"""
    variants = [name]
    m = re.sub(r"\s+(?:by|with|leica|哈苏|徕卡)\s+.*$", "", name, flags=re.I).strip()
    if m and m != name:
        variants.append(m)
    # 去掉「Pro Max / Ultra」等后缀的降级候选
    for suffix in [" Pro Max", " Ultra", " Pro", " Plus", " Max", " 至尊版", " 超能版", " 青春版", " 竞速版", " 5G", " Pro+", "s Pro", " Pro mini"]:
        if name.endswith(suffix) and name[: -len(suffix)].strip():
            variants.append(name[: -len(suffix)].strip())
    # 去重保序
    seen, out = set(), []
    for v in variants:
        if v and v not in seen:
            seen.add(v)
            out.append(v)
    return out


def find_product(sess, query):
    variants = fallback_queries(query)
    for v in variants:
        data = search_all(sess, v)
        if data.get("code") != 200:
            continue
        ents = product_entities(data.get("data"))
        # 精确优先，再退而求其次
        for e in ents:
            if match_score(v, e.get("alias_title") or "") == 100:
                return e, v, 100
        for e in ents:
            sc = match_score(v, e.get("alias_title") or "")
            if sc >= 80:
                return e, v, sc
        # 第一候选也可能是对的（酷安排序），但只在不明显冲突时采用
        if ents:
            return ents[0], v, 50
    return None, query, 0


def run_search():
    models = json.load(open(MODELS_JSON, encoding="utf-8"))
    sess = init_render()
    mapping, skipped = [], []
    for i, m in enumerate(models):
        query = m["market_name"] or m["model"]
        e, used, score = find_product(sess, query)
        alias = (e.get("alias_title") or e.get("title") or "") if e else ""
        logo = e.get("logo") or "" if e else ""
        cid = e.get("entityId") or e.get("id") or "" if e else ""
        rec = {
            "model": m["model"], "brand": m["brand"], "market_name": m["market_name"],
            "query": query, "used_query": used, "score": score,
            "coolapk_id": cid, "alias": alias, "logo": logo,
        }
        if e and score >= 50 and logo:
            mapping.append(rec)
        else:
            skipped.append(rec)
        if (i + 1) % 20 == 0:
            log(f"  {i+1}/{len(models)}")
        time.sleep(0.25)
    json.dump({"mapping": mapping, "skipped": skipped},
              open(MAPPING_JSON, "w", encoding="utf-8"), ensure_ascii=False, indent=2)
    log(f"搜索完成：匹配 {len(mapping)}，跳过 {len(skipped)} → {MAPPING_JSON}")
    for s in skipped:
        log(f"  SKIP: {s['model']} | {s['market_name'] or ''} | q={s['query']}")


# ---------------- fix ----------------

def run_fix():
    d = json.load(open(MAPPING_JSON, encoding="utf-8"))
    mapping, skipped = d["mapping"], d["skipped"]

    # 1. 修正匹配错的条目
    for rec in mapping:
        if rec["model"] in OVERRIDES:
            cid, alias, logo = OVERRIDES[rec["model"]]
            rec.update(coolapk_id=cid, alias=alias, logo=logo, score=100, used_query=rec["query"])

    # 2. 从 mapping 摘掉 DROP（酷安无此机型）
    kept = [r for r in mapping if r["model"] not in DROP]

    # 3. 从 skipped 救回 OVERRIDES 里的
    for r in skipped:
        if r["model"] in OVERRIDES:
            cid, alias, logo = OVERRIDES[r["model"]]
            r.update(coolapk_id=cid, alias=alias, logo=logo, score=100, used_query=r["query"])
            kept.append(r)

    # 4. 把 DROP 的条目并进 skipped（标 not_in_coolapk）
    for m in DROP:
        orig = next((r for r in mapping if r["model"] == m), None)
        if orig and not any(s["model"] == m for s in skipped):
            orig["reason"] = "not_in_coolapk"
            skipped.append(orig)

    new_skipped = [r for r in skipped if r["model"] not in OVERRIDES]
    json.dump({"mapping": kept, "skipped": new_skipped},
              open(MAPPING_JSON, "w", encoding="utf-8"), ensure_ascii=False, indent=2)
    log(f"fix 完成：匹配 {len(kept)}，跳过 {len(new_skipped)}")
    for s in new_skipped:
        log(f"  SKIP: {s['model']} | {s['market_name'] or ''} | q={s['query']}")


# ---------------- upload ----------------

def safe_name(model):
    return re.sub(r"[^A-Za-z0-9._-]", "_", model).strip("_") or "unknown"


def upload_bytes(bytes_, folder, name):
    for attempt in range(3):
        try:
            r = requests.post(
                f"{BED_BASE}/api/upload",
                files={"file": (name, bytes_)},
                data={"uid": BED_TOKEN, "fileName": name, "folder": folder, "overwrite": "1"},
                timeout=300,
            )
            j = r.json()
            if j.get("code") == 0 and j.get("url"):
                return j["url"]
            err = j.get("msg") or f"HTTP {r.status_code}"
            if "1102" in str(err) and attempt < 2:
                time.sleep(20 * (attempt + 1))
                continue
            log(f"  upload fail {name}: {err}")
            return None
        except Exception as e:
            log(f"  upload error {name}: {e}")
            time.sleep(5)
    return None


def run_upload():
    mapping = json.load(open(MAPPING_JSON, encoding="utf-8"))
    images, skipped = [], []
    # 酷安没有产品的机型（fix 阶段筛掉的），原样记进最终 skipped
    not_in_coolapk = [
        {**s, "reason": s.get("reason", "not_in_coolapk")}
        for s in mapping.get("skipped", [])
    ]
    for i, rec in enumerate(mapping["mapping"]):
        logo = rec["logo"]
        if not logo:
            skipped.append({**rec, "reason": "no_logo"})
            continue
        # image.coolapk.com 的 https 被腾讯 EdgeOne 拦截（返回 567 错误页），http 才是真图；
        # 所以下载走 http，但 JSON 里存 https（客户端优先显示时 https 不可用会退回图床）。
        https_logo = logo if logo.startswith("https://") else ("https://" + logo[len("http://"):] if logo.startswith("http://") else logo)
        download_url = logo if logo.startswith("http://") else (("http://" + logo[len("https://"):]) if logo.startswith("https://") else logo)
        ext = os.path.splitext(urllib.parse.urlparse(download_url).path)[1].lower()
        if ext not in (".jpg", ".jpeg", ".png", ".webp", ".gif"):
            ext = ".jpg"
        try:
            r = requests.get(download_url, timeout=120, headers={"User-Agent": UA})
            if r.status_code != 200 or not r.content:
                skipped.append({**rec, "reason": f"download HTTP {r.status_code}"})
                continue
            name = safe_name(rec["model"]) + ext
            url = upload_bytes(r.content, BED_FOLDER, name)
            if not url:
                skipped.append({**rec, "reason": "upload_failed"})
                continue
            images.append({
                "model": rec["model"], "brand": rec["brand"],
                "market_name": rec["market_name"],
                "coolapk_id": rec["coolapk_id"],
                "coolapk_logo": https_logo,   # 酷安原始链接（https），客户端优先显示
                "image": url,                 # 图床直链，酷安不可用时的保底
                "matched_alias": rec["alias"],
            })
            log(f"  [{i+1}/{len(mapping['mapping'])}] {rec['model']} → {url}")
        except Exception as e:
            skipped.append({**rec, "reason": f"error: {e}"})
        time.sleep(1)
    payload = {
        "_about": "机型图片清单：key 是 model（零售编号）。coolapk_logo 是酷安原始链接（优先显示），"
                  "image 是图床直链 unicanta/机型/<model>.jpg（酷安不可用时保底）。"
                  "由 tools/device_images/crawl.py 生成。",
        "updated_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "images": images,
        "skipped": skipped + not_in_coolapk,
    }
    json.dump(payload, open(FINAL_JSON, "w", encoding="utf-8"), ensure_ascii=False, indent=2)
    # 镜像 JSON 到图床
    url = upload_bytes(json.dumps(payload, ensure_ascii=False).encode("utf-8"),
                       BED_DB_FOLDER, BED_JSON_NAME)
    log(f"清单镜像：{url}")
    log(f"完成：图片 {len(images)}，跳过 {len(skipped)} → {FINAL_JSON}")


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--stage", choices=["fetch", "search", "fix", "upload"], required=True)
    ap.add_argument("--limit", type=int, default=0, help="只处理前 N 台（调试）")
    args = ap.parse_args()

    if args.stage == "fetch":
        models = fetch_models()
        if args.limit:
            models = models[: args.limit]
        json.dump(models, open(MODELS_JSON, "w", encoding="utf-8"), ensure_ascii=False, indent=2)
        log(f"机型 {len(models)} 台 → {MODELS_JSON}")
    elif args.stage == "search":
        run_search()
    elif args.stage == "fix":
        run_fix()
    elif args.stage == "upload":
        run_upload()
