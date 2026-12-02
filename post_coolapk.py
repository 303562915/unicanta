"""发一条酷安动态（真机 UI 自动化，等同本人点几下）。

前置：
    pip install uiautomator2
    python -m uiautomator2 init          # 手机上装 agent
    adb devices                          # 必须能看到你的手机

用法：
    python post_coolapk.py --dump        # 只导出当前界面 XML，用来核对按钮文案
    python post_coolapk.py --dry         # 走到填好文案为止，不点发送
    python post_coolapk.py               # 真发

文案从 coolapk_post.txt 读，改文案不用改脚本。
"""

import argparse
import pathlib
import sys
import time

TEXT_FILE = pathlib.Path(__file__).with_name("coolapk_post.txt")
PKG = "com.coolapk.market"


def log(msg):
    print(f"[coolapk] {msg}", flush=True)


def paste(d, text):
    """酷安编辑器是自定义 View：set_text 有时不生效，走剪贴板 + 粘贴最稳。"""
    d.set_clipboard(text)
    time.sleep(0.3)
    ok = d.long_click(d.info["displayWidth"] // 2, d.info["displayHeight"] // 3, 1.0)
    time.sleep(0.8)
    if d.xpath('//*[@text="粘贴"]').click_exists(timeout=3):
        return True
    if d.xpath('//*[@text="Paste"]').click_exists(timeout=2):
        return True
    return False


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dump", action="store_true", help="只导出界面 XML")
    ap.add_argument("--dry", action="store_true", help="填完不发送")
    ap.add_argument("--serial", default=None, help="多设备时指定 adb serial")
    ap.add_argument("--wait", type=int, default=6, help="冷启动等待秒数")
    args = ap.parse_args()

    import uiautomator2 as u2

    d = u2.connect(args.serial) if args.serial else u2.connect()
    log(f"device: {d.info.get('serial')} {d.info.get('displayWidth')}x{d.info.get('displayHeight')}")

    if args.dump:
        out = pathlib.Path(__file__).with_name("ui_dump.xml")
        out.write_text(d.dump_hierarchy(), encoding="utf-8")
        log(f"已导出 {out}（在上面搜 text= / content-desc= 核对按钮）")
        d.screenshot(str(pathlib.Path(__file__).with_name("ui_dump.png")))
        return

    text = TEXT_FILE.read_text(encoding="utf-8").strip()
    if not text:
        sys.exit("文案为空，先写 coolapk_post.txt")

    d.app_start(PKG, wait=True)
    time.sleep(args.wait)

    # 1) 底部导航进「社区 / 消息」，两个都试一遍
    for label in ("社区", "消息", "发现"):
        if d.xpath(f'//*[@text="{label}"]').click_exists(timeout=4):
            log(f"进入 {label}")
            break
    time.sleep(2)

    # 2) 发动态入口：先找 content-desc，再兜底点右下角 FAB
    entered = False
    for desc in ("发布", "发动态", "写动态"):
        if d.xpath(f'//*[@content-desc="{desc}"]').click_exists(timeout=3):
            entered = True
            log(f"点发布入口（{desc}）")
            break
    if not entered and d.xpath('//*[@text="发布"]').click_exists(timeout=3):
        entered = True
    if not entered:
        w, h = d.info["displayWidth"], d.info["displayHeight"]
        d.click(int(w * 0.88), int(h * 0.90))
        log("走 FAB 兜底坐标")
    time.sleep(2)

    # 3) 填正文
    if d.xpath('//*[@class="android.widget.EditText"]').click_exists(timeout=5):
        log("点中编辑框")
    if not paste(d, text):
        d.send_keys(text)
        log("粘贴失败，改用 send_keys")

    time.sleep(2)
    if args.dry:
        d.screenshot(str(pathlib.Path(__file__).with_name("coolapk_dry.png")))
        log("--dry：已填好，未发送")
        return

    # 4) 发送（右上角纸飞机 / 发布）
    for sel in ('//*[@text="发布"]', '//*[@content-desc="发送"]', '//*[@content-desc="发布"]'):
        if d.xpath(sel).click_exists(timeout=4):
            log(f"已点发送（{sel}）")
            break
    else:
        w, h = d.info["displayWidth"], d.info["displayHeight"]
        d.click(int(w * 0.92), int(h * 0.06))
        log("走右上角兜底坐标")

    time.sleep(6)
    d.screenshot(str(pathlib.Path(__file__).with_name("coolapk_after.png")))
    log("完成，截图 coolapk_after.png，去 App 里确认是否已发 / 进审核")


if __name__ == "__main__":
    main()
