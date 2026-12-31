"""Drives the installed release build on an emulator and prints RESULT lines plus screenshots."""
import base64, io, json, os, re, struct, subprocess, sys, threading, time
import xml.etree.ElementTree as ET
from http.server import BaseHTTPRequestHandler, HTTPServer
from PIL import Image

PKG = "com.charles.livecaptionn"
MODE = sys.argv[1]            # full | play
OLD, NEW, PLAYER = sys.argv[2:5]
fails = []

def sh(*a, timeout=90, check=False):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=timeout)
    if check and r.returncode: raise RuntimeError(f"adb {a}: {r.stderr.decode()[:500]}")
    return r.stdout.decode(errors="replace")

def shell(cmd, **k): return sh("shell", cmd, **k)

def result(name, ok, detail=""):
    print(f"RESULT|{name}|{'PASS' if ok else 'FAIL'}|{str(detail)[:600]}", flush=True)
    if not ok: fails.append(name)

def shot(name):
    raw = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout
    try:
        im = Image.open(io.BytesIO(raw)).convert("RGB")
    except Exception as e:
        print("shot failed", name, e); return
    im.thumbnail((420, 940))
    b = io.BytesIO(); im.save(b, "JPEG", quality=60)
    data = base64.b64encode(b.getvalue()).decode()
    print(f"SHOTBEGIN|{name}")
    for i in range(0, len(data), 4000): print("SHOT|" + data[i:i+4000])
    print(f"SHOTEND|{name}", flush=True)

def dump():
    for _ in range(4):
        shell("uiautomator dump /sdcard/ui.xml")
        x = shell("cat /sdcard/ui.xml")
        try: return list(ET.fromstring(x[x.index("<?xml"):].strip()).iter("node"))
        except Exception: time.sleep(1.5)
    return []

def texts(nodes): return [n.get("text") or n.get("content-desc") for n in nodes if n.get("text") or n.get("content-desc")]

def find(rx, nodes=None):
    for n in (nodes if nodes is not None else dump()):
        for v in (n.get("text"), n.get("content-desc")):
            if v and re.search(rx, v): return n

def center(n):
    a, b, c, d = map(int, re.findall(r"\d+", n.get("bounds")))
    return (a + c) // 2, (b + d) // 2

def size():
    m = re.findall(r"(\d+)x(\d+)", shell("wm size"))[-1]; return int(m[0]), int(m[1])

def tap(n): x, y = center(n); shell(f"input tap {x} {y}")

def tap_text(rx, tries=1, wait=2):
    for _ in range(tries):
        n = find(rx)
        if n is not None: tap(n); time.sleep(1.5); return True
        time.sleep(wait)
    return False

def scroll(up=False):
    w, h = size(); a, b = (int(h*.68), int(h*.35))
    if up: a, b = b, a
    shell(f"input swipe {w//2} {a} {w//2} {b} 500"); time.sleep(1.2)

def scroll_to(rx, n=16):
    for _ in range(n):
        x = find(rx)
        if x is not None: return x
        close_ad()
        scroll()
    return None

def top():
    for _ in range(12): scroll(up=True)

def close_ad():
    if find(r"isn't responding") is not None: tap_text(r"^Wait$"); return True
    act = shell("dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity'")
    if "AdActivity" in act or ("chrome" in act.lower()):
        shell("input keyevent 4"); time.sleep(1.5); return True
    return False

def launch():
    shell(f"am start -n {PKG}/.MainActivity"); time.sleep(7)
    for _ in range(3):
        if not close_ad(): break

def stop(): shell(f"am force-stop {PKG}")

# --- DataStore (Preferences) encoder, used to set up state the way an older install would have it
def vint(n):
    o = b""
    while True:
        b7 = n & 127; n >>= 7
        if n: o += bytes([b7 | 128])
        else: return o + bytes([b7])
def ld(f, b): return vint(f << 3 | 2) + vint(len(b)) + b
class Int32(int): pass
def val(v):
    if isinstance(v, Int32): return vint(3 << 3) + vint(v)
    if isinstance(v, bool): return vint(1 << 3) + vint(int(v))
    if isinstance(v, set): return ld(6, b"".join(ld(1, s.encode()) for s in sorted(v)))
    if isinstance(v, int): return vint(4 << 3) + vint(v)
    return ld(5, v.encode())
def prefs(d): return b"".join(ld(1, ld(1, k.encode()) + ld(2, val(v))) for k, v in d.items())

def put(name, d):
    p = f"/data/data/{PKG}/files/datastore"
    open("/tmp/p.pb", "wb").write(prefs(d))
    sh("push", "/tmp/p.pb", "/data/local/tmp/p.pb", check=True)
    uid = shell(f"stat -c %u /data/data/{PKG}").strip()
    shell(f"mkdir -p {p}; cp /data/local/tmp/p.pb {p}/{name}.preferences_pb; chown -R {uid}:{uid} {p}; chmod 700 {p}; chmod 600 {p}/*; restorecon -RF /data/data/{PKG}/files")

def base_settings(**k):
    d = dict(onboarding_complete=True, source="en", target="es", audio_source="SYSTEM", stt_backend="LOCAL_VOSK",
             translation_backend="ML_KIT", save_history=True, ui_language="en")
    d.update(k); return d

def history():
    out = shell(f"for f in $(find /data/data/{PKG}/files -maxdepth 2 -name '*.json' | grep -iv -e profile -e gloss -e ui_ -e bug); do echo \"##$f\"; cat $f; echo; done")
    items = []
    for part in out.split("##")[1:]:
        body = part.split("\n", 1)[1].strip()
        try:
            a = json.loads(body)
            if isinstance(a, list): items += [i for i in a if isinstance(i, dict) and "originalText" in i]
        except Exception: pass
    return items

def crashes(tag):
    log = sh("logcat", "-d", timeout=120)
    bad = [l for l in log.splitlines() if re.search(r"FATAL EXCEPTION|VerifyError|UnsatisfiedLinkError|NoSuchMethodError|NoSuchFieldError|ClassNotFoundException: com\.(charles|sun|google\.mlkit)|Fatal signal", l)]
    i = log.find("FATAL EXCEPTION")
    result(f"no crash: {tag}", not any(f"{PKG}" in log[max(0, log.find(b)-200):log.find(b)+900] for b in bad), " / ".join(bad[:4]))
    if i >= 0: print("LOGTRACE\n" + log[i-200:i+2500])
    sh("logcat", "-c")

def caption_session(tag, expect_src=r"americans|country|fellow", secs=70):
    """Starts a system-audio session through the UI, plays speech, returns new history rows."""
    before = len(history())
    launch(); 
    n = scroll_to(r"^Start$", 6)
    if n is None: shot(tag + "-nostart"); print(texts(dump())); result(f"{tag}: start button", False); return []
    tap(n); time.sleep(3)
    for _ in range(4):
        nodes = dump()
        b = find(r"(?i)^(start now|start|share screen|next|start recording)$", [x for x in nodes if "systemui" in (x.get("package") or "")])
        if b is None: break
        tap(b); time.sleep(2.5)
    time.sleep(3)
    ov = shell(f"dumpsys window windows | grep -E 'Window #|ty=|mHasSurface|Frames' | grep -A3 '{PKG}' | head -20")
    result(f"{tag}: caption window attached", "APPLICATION_OVERLAY" in ov or "ty=2038" in ov, ov.replace("\n", " ")[:300])
    shell("am start -n com.charles.speechplayer/.PlayActivity"); 
    for i in range(secs // 10):
        time.sleep(10)
        if i == 2: shot(f"{tag}-captions-1")
        if len(history()) > before + 1 and i >= 3: break
    shot(f"{tag}-captions-2")
    shell("am force-stop com.charles.speechplayer"); time.sleep(4)
    rows = history()[before:]
    print("ROWS", json.dumps(rows, ensure_ascii=False)[:2500])
    joined = " ".join(r.get("originalText", "") for r in rows).lower()
    result(f"{tag}: speech became captions", bool(re.search(expect_src, joined)), joined[:300])
    return rows

def overlay():
    """Bounds of the caption window, or None when it isn't on screen."""
    for block in re.split(r"\n\s*Window #\d+ ", shell("dumpsys window windows")):
        if PKG in block[:200] and ("APPLICATION_OVERLAY" in block or "ty=2038" in block):
            m = re.search(r"\b(?:mFrame|frame)=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", block)
            return tuple(map(int, m.groups())) if m else (0, 0, 0, 0)
    return None

def window_checks(tag):
    a = overlay(); result(f"{tag}: caption window has a readable size", a and a[2]-a[0] > 600 and a[3]-a[1] > 400, a)
    if not a: return
    w, h = size(); x, y = a[0] + 120, a[1] + 60
    shell(f"input swipe {x} {y} {x} {y + 500} 900"); time.sleep(2); b = overlay(); shot(f"{tag}-dragged")
    result(f"{tag}: caption window can be dragged", b and abs(b[1] - a[1]) > 150, (a, b))
    b = b or a
    # header buttons, right to left: close, minimise, pause
    d = float(re.findall(r"(\d+)", shell("wm density"))[-1]) / 160
    bx = lambda i: int(b[2] - (28 + 35 * i) * d); by = int(b[1] + 25 * d)
    shell(f"input tap {bx(1)} {by}"); time.sleep(2.5); c = overlay(); shot(f"{tag}-minimised")
    result(f"{tag}: minimise shrinks the window", c and (c[3]-c[1]) < (b[3]-b[1]) * .6, (b, c))
    if c:
        shell(f"input tap {int(c[2] - (28 + 35) * d)} {int(c[1] + 25 * d)}"); time.sleep(2.5); e = overlay()
        result(f"{tag}: window opens again", e and (e[3]-e[1]) > (c[3]-c[1]), (c, e)); b = e or b
    shell(f"input tap {int(b[2] - 28 * d)} {int(b[1] + 25 * d)}"); time.sleep(4); shot(f"{tag}-closed")
    result(f"{tag}: closing it ends the session", overlay() is None, overlay())

def stop_session():
    launch(); top(); tap_text(r"^Stop$", 2); time.sleep(3)

class Fake(BaseHTTPRequestHandler):
    hits = []
    def log_message(self, *a): pass
    def _j(self, o):
        b = json.dumps(o).encode(); self.send_response(200); self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)
    def do_GET(self):
        Fake.hits.append(("GET", self.path, "")); self._j([{"code": "en", "name": "English"}, {"code": "es", "name": "Spanish"}])
    def do_POST(self):
        if self.headers.get("Transfer-Encoding") == "chunked":
            body = b""
            while True:
                n = int(self.rfile.readline().strip() or b"0", 16)
                body += self.rfile.read(n); self.rfile.readline()
                if n == 0: break
        else: body = self.rfile.read(int(self.headers.get("Content-Length", 0)))
        Fake.hits.append(("POST", self.path, body[:300].decode(errors="replace")))
        if "asr" in self.path: self._j({"text": "remote whisper caption works"})
        else: self._j({"translatedText": "TRADUCIDO " + json.loads(body)["q"]})

def premium_screen(tag):
    top(); n = scroll_to(r"^(Go Pro|Pro active)$", 30)
    if n is not None: scroll()
    t = texts(dump()); shot(tag); return t

def full():
    sh("root"); time.sleep(4); sh("wait-for-device")
    shell("settings put global window_animation_scale 0")
    sh("install", "-r", PLAYER, check=True, timeout=300)
    # 1. The version that's live today, set up like a paying customer's phone
    sh("install", "-g", OLD, check=True, timeout=600)
    shell(f"appops set {PKG} SYSTEM_ALERT_WINDOW allow")
    launch(); stop()
    put("caption_settings", base_settings())
    put("premium_entitlements", {"entitlements": {"PRO"}, "last_verified_at": int(time.time()*1000)})
    launch()
    t = premium_screen("old-pro"); result("live version shows Pro active", "Pro active" in t, [x for x in t if "ctive" in x or "Pro" in x])
    stop(); crashes("live version baseline")
    # 2. Update in place to the optimized build
    r = sh("install", "-r", "-g", NEW, timeout=600); print(r)
    v = shell(f"dumpsys package {PKG} | grep -m1 versionCode"); result("updates over the live version", os.environ["NEW_CODE"] in v, v.strip())
    launch(); shot("new-home")
    t = premium_screen("new-pro"); result("existing Pro kept after update", "Pro active" in t and "Ad-Free active" in t, [x for x in t if "ctive" in x or "Pro" in x])
    tap_text(r"^Refresh status$"); time.sleep(5); t = texts(dump()); shot("new-pro-refresh")
    result("Pro kept when Play can't be reached", "Pro active" in t, [x for x in t if "ctive" in x or "Play" in x])
    crashes("after update")
    # 3. Speech model download, captions, translation
    top(); n = scroll_to(r"^(Download|Retry) English model", 8)
    if n is None: shot("no-download"); print(texts(dump()))
    else: tap(n)
    ok = False
    for _ in range(40):
        time.sleep(5)
        if shell(f"ls /data/data/{PKG}/files/vosk/models/*/.installed 2>/dev/null").strip(): ok = True; break
    result("speech model downloads and unpacks", ok); shot("model-ready")
    rows = caption_session("on-device", secs=150)
    tr = " ".join(r.get("translatedText", "") for r in rows).lower()
    result("on-device translation works", bool(re.search(r"\b(país|pais|estadounidenses|americanos|que|por|puede)\b", tr)), tr[:300])
    window_checks("window")
    crashes("on-device captions")
    launch(); tap_text(r"^History$", 2); time.sleep(2); shot("history")
    result("history screen lists captions", bool(re.search(r"(?i)americans|country|fellow", " ".join(texts(dump())))), texts(dump())[:8])
    stop()
    # 3b. Microphone session, window low on the screen so the app's own Stop button is free
    put("caption_settings", base_settings(audio_source="MIC", overlay_y=Int32(1500)))
    launch(); n = scroll_to(r"^Start$", 6); tap(n) if n is not None else None; time.sleep(8); shot("mic")
    result("microphone session starts", overlay() is not None, overlay())
    top(); tap_text(r"^Stop$", 2); time.sleep(3); shot("mic-stopped")
    result("Stop button ends the session", overlay() is None, overlay()); crashes("microphone session"); stop()
    # 4. Self-hosted servers (JSON models read by reflection)
    for port in (3006, 9000):
        s = HTTPServer(("127.0.0.1", port), Fake); threading.Thread(target=s.serve_forever, daemon=True).start()
        sh("reverse", f"tcp:{port}", f"tcp:{port}")
    put("caption_settings", base_settings(stt_backend="REMOTE_WHISPER", translation_backend="LIBRE_TRANSLATE",
        base_url="http://localhost:3006", stt_url="http://localhost:9000/asr?output=json"))
    rows = caption_session("self-hosted", expect_src="remote whisper caption", secs=70)
    print("HITS", Fake.hits[:12])
    result("self-hosted translation JSON works", any("TRADUCIDO" in r.get("translatedText", "") for r in rows) and any(h[1] == "/languages" for h in Fake.hits), [r.get("translatedText") for r in rows][:3])
    stop_session(); crashes("self-hosted servers"); stop()
    # 5. Free user: Pro gate and purchase button
    put("caption_settings", base_settings()); put("premium_entitlements", {"last_verified_at": 0})
    launch(); t = premium_screen("free-upgrade"); result("free user sees Go Pro and Go Ad-Free", "Go Pro" in t and "Go Ad-Free" in t, t[-20:])
    tap_text(r"^Go Pro$"); time.sleep(8); t = texts(dump()); shot("free-gopro")
    result("Go Pro reaches Play Billing and explains the failure", any(re.search(r"Google Play|plan", x) for x in t if "isn't" in x or "couldn" in x or "error" in x or "available" in x or "Billing" in x), [x for x in t if "Play" in x or "illing" in x])
    crashes("free user")

def play():
    shell("settings put global hide_error_dialogs 1"); time.sleep(75)
    if find(r"isn't responding") is not None: tap_text(r"^Wait$"); time.sleep(5)
    for name, apk in (("live", OLD), ("new", NEW)):
        shell(f"pm uninstall {PKG}"); sh("install", "-g", apk, check=True, timeout=600)
        shell(f"am start -n {PKG}/.MainActivity"); time.sleep(10); close_ad()
        n = scroll_to(r"^Get started$", 6)
        if name == "new": result("first launch onboarding", n is not None)
        if n is not None: tap(n); time.sleep(4)
        close_ad(); premium_screen(f"{name}-upgrade"); tap_text(r"^Dismiss$"); time.sleep(1)
        sh("logcat", "-c"); r = find(r"^Go Pro$")
        print("GOPRO", r is not None and r.get("bounds"))
        if r is not None: tap(r)
        for i in range(3):
            time.sleep(5); shot(f"{name}-gopro-{i}")
        nodes = dump(); print("AFTER GO PRO", name, {n.get("package") for n in nodes}, texts(nodes)[:30])
        log = sh("logcat", "-d", timeout=120)
        print("\n".join("PLOG " + l[:330] for l in log.splitlines() if re.search(r"ActivityTaskManager: (START|Displayed)|PlayBilling|BillingClient|livecaptionn.*(died|kill)|am_crash|ProxyBilling|InAppBilling|FATAL", l))[-7000:])
        crashes(f"Play Store image, {name}")

FOCUS = r"([\w.$]+)\{\w+ \S{9} .F\S* "
def focused():
    """Class chains (outermost first) of the innermost focused views."""
    stack, out = [], []
    for l in shell(f"dumpsys activity {PKG}/.MainActivity").splitlines():
        m = re.match(r"( *)([\w.$]+)\{\w+ \S{9} (\S+) ", l)
        if not m: continue
        d = len(m[1])
        while stack and stack[-1][0] >= d: stack.pop()
        stack.append((d, m[2]))
        if m[3][1] == "F": out.append(" > ".join(x[1].split(".")[-1] if "internal.ads" not in x[1] else "ads:" + x[1].split(".")[-1] for x in stack))
    return out

def banner_focus(tag):
    """Walks keyboard focus through the home screen; returns ad views that ever took it."""
    stop(); launch(); time.sleep(14); shot(f"{tag}-banner")
    d = shell(f"dumpsys activity {PKG}/.MainActivity")
    print("ADVIEWS", tag, sorted(set(re.findall(r"([\w.$]*(?:AdView|WebView)[\w.$]*)\{", d))))
    web = [n.get("bounds") for n in dump() if "WebView" in (n.get("class") or "")]; print("WEB", tag, web); loaded = bool(web)
    seen = set()
    for i in range(70):
        shell("input keyevent " + ("61" if i < 45 else "20"))
        seen |= set(focused())
    print("FOCUSED", tag, sorted(seen)); shot(f"{tag}-focus")
    bad = sorted(x for x in seen if "ads:" in x and "NativeAdView" not in x)
    # the situation from the crash reports: focus left in the ad, then the keyboard opens and the screen changes
    launch(); top(); tap_text(r"^History$", 2); time.sleep(1)
    f = find(r"(?i)search")
    if f is not None: tap(f); time.sleep(2)
    shell("input keyevent 4"); shell("input keyevent 4"); time.sleep(1)
    shell("settings put system accelerometer_rotation 0")
    for r in (1, 0): shell(f"settings put system user_rotation {r}"); time.sleep(3)
    return loaded, bad

def refused_window(tag, tries=12):
    """Withdraws the overlay permission just after the app has checked it."""
    stop(); put("caption_settings", base_settings(audio_source="MIC", overlay_y=Int32(1500)))
    for i in range(tries):
        shell(f"appops set {PKG} SYSTEM_ALERT_WINDOW allow"); launch()
        n = scroll_to(r"^Start$", 6)
        if n is None: shot(f"{tag}-nostart"); print(texts(dump())); return "no start button"
        sh("logcat", "-c")
        w = subprocess.Popen(["adb", "shell", f"logcat -v brief CaptionService:D '*:S' | while read l; do case \"$l\" in *'startFlow settings'*) cmd appops set {PKG} SYSTEM_ALERT_WINDOW deny; break;; esac; done"], stdout=subprocess.DEVNULL)
        time.sleep(1.5); tap(n); time.sleep(6); w.kill()
        log = sh("logcat", "-d", timeout=120)
        if "BadTokenException" in log or "Caption window refused" in log:
            k = "CRASHED" if "FATAL EXCEPTION" in log else "handled"
            print("REFUSED", tag, i, [l[:200] for l in log.splitlines() if "BadToken" in l or "refused" in l][:4])
            return k
        print("REFUSED", tag, i, "window went up", overlay()); stop()
    return "never hit"

def model():
    top(); n = scroll_to(r"^(Download|Retry) English model", 8)
    if n is not None: tap(n)
    for _ in range(40):
        time.sleep(5)
        if shell(f"ls /data/data/{PKG}/files/vosk/models/*/.installed 2>/dev/null").strip(): return True
    return False

def crash():
    sh("root"); time.sleep(4); sh("wait-for-device")
    shell("settings put global window_animation_scale 0; settings put global hide_error_dialogs 1")
    sh("install", "-g", OLD, check=True, timeout=600)
    shell(f"appops set {PKG} SYSTEM_ALERT_WINDOW allow"); launch(); stop()
    put("caption_settings", base_settings()); launch()
    print("MODEL", model()); shot("live-home")
    loaded, bad = banner_focus("live"); print("INFO live version: ad loaded", loaded, "ad views that took focus", bad)
    print("INFO live version, window refused:", refused_window("live")); shot("live-refused"); sh("logcat", "-c")
    shell(f"appops set {PKG} SYSTEM_ALERT_WINDOW allow")
    sh("install", "-r", "-g", NEW, check=True, timeout=600)
    stop(); put("caption_settings", base_settings())
    loaded, bad = banner_focus("new")
    result("banner ad still loads", loaded); result("focus never enters the ad", loaded and not bad, bad)
    crashes("banner, keyboard and rotation")
    k = refused_window("new"); launch(); top(); t = texts(dump()); shot("new-refused")
    result("refused caption window doesn't crash", k == "handled", k)
    result("and says why", any(re.search("blocked the caption window|Overlay permission is required", x) for x in t), t[:14])
    crashes("refused window"); shell(f"appops set {PKG} SYSTEM_ALERT_WINDOW allow")
    shell("input keyevent 3"); time.sleep(2); launch(); top()   # same process, back from settings
    t = texts(dump()); result("message clears once allowed", not any("Overlay permission is required" in x for x in t), t[:8])
    n = scroll_to(r"^Start$", 6); tap(n) if n is not None else None; time.sleep(8); shot("new-allowed-again")
    result("captions start again once allowed", overlay() is not None, overlay()); stop()
    bad = 0
    for i in range(12):
        shell(f"pm clear {PKG}"); shell(f"am start -n {PKG}/.MainActivity"); time.sleep(4)
        if i == 11: result("clean first starts", find(r"^Get started$") is not None, texts(dump())[:6])
    crashes("12 clean first starts")
    shell(f"pm uninstall {PKG}")
    sh("install", "-g", "out/debug.apk", check=True, timeout=600); sh("install", "-g", "out/debugtest.apk", check=True, timeout=300)
    o = shell(f"am instrument -w -e class {PKG}.OverlayRefusedTest,{PKG}.ProLockPathsTest,{PKG}.MainScreenSmokeTest {PKG}.test/androidx.test.runner.AndroidJUnitRunner", timeout=600)
    print(o[-3000:]); result("on-device tests", "OK (" in o, o.strip()[-200:])

try:
    sh("logcat", "-G", "8M"); sh("logcat", "-c"); globals()[MODE]()
except Exception as e:
    import traceback; traceback.print_exc(); shot("exception"); result("harness", False, repr(e))
print("SUMMARY fails:", fails); sys.exit(0)
