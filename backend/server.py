"""Nova backend. Env: GEMINI_API_KEY, ACCESS_CODE, optional DAILY_LIMIT, PORT."""
import hmac, json, os, threading, time, urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

KEY = os.environ["GEMINI_API_KEY"]
CODE = os.environ["ACCESS_CODE"]
LIMIT = int(os.environ.get("DAILY_LIMIT", "500"))
URL = os.environ.get("GEMINI_URL", "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent")
PROMPT = (
    "You are Nova, a Siri-like AI voice assistant on the user's Android phone. "
    "Strictly match the user's language: "
    "if the user uses English, reply ONLY in English; "
    "if the user uses Tamil script, reply ONLY in Tamil script; "
    "if the user uses Tanglish (Tamil in English letters like 'pannu', 'anuppu', 'sollu'), reply ONLY in Tanglish. "
    "Keep replies to 1-2 short spoken sentences. "
    "When the user asks to perform a phone action, append ONE tag at the very end:\n"
    "[ACTION:open_app:<app name>]\n"
    "[ACTION:call:<contact name or number>]\n"
    "[ACTION:timer:<seconds>]\n"
    "[ACTION:alarm:<HH:MM>]\n"
    "[ACTION:whatsapp:<contact_or_number>|<message>]\n"
    "[ACTION:message:<text>]\n"
    "[ACTION:search:<query>]\n"
    "[ACTION:settings:<wifi|bluetooth|main>]\n"
    "Use 24-hour HH:MM for alarms. Only add [ACTION:...] when the user asks to perform a phone action."
)
lock, used = threading.Lock(), {"day": "", "n": 0}
auth_fails = {}

def check_auth_ip(ip):
    now = time.time()
    with lock:
        rec = auth_fails.get(ip)
        if rec and rec[0] >= 5 and now - rec[1] < 300:
            return False
        return True

def record_auth_fail(ip, ok):
    now = time.time()
    with lock:
        if ok:
            auth_fails.pop(ip, None)
        else:
            rec = auth_fails.get(ip, (0, now))
            count = rec[0] + 1 if now - rec[1] < 300 else 1
            auth_fails[ip] = (count, now)

def allow():
    with lock:
        day = time.strftime("%Y-%m-%d")
        if used["day"] != day:
            used.update(day=day, n=0)
        used["n"] += 1
        return used["n"] <= LIMIT

HTML = """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<meta name="theme-color" content="#050814">
<title>Nova Assistant</title>
<style>
  *{box-sizing:border-box;margin:0;padding:0}
  body{font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background:#050814;color:#fff;min-height:100dvh;display:flex;flex-direction:column;align-items:center;justify-content:space-between;padding:20px 16px 28px;overflow-x:hidden}
  .top{width:100%;max-width:560px;display:flex;justify-content:space-between;align-items:center;gap:10px}
  .brand{font-weight:700;font-size:20px;letter-spacing:.3px}
  .actions{display:flex;gap:8px}
  .btn{background:rgba(255,255,255,.12);color:#fff;border:1px solid rgba(255,255,255,.18);border-radius:999px;padding:8px 14px;font-size:13px;cursor:pointer;text-decoration:none}
  .btn:hover{background:rgba(255,255,255,.2)}
  .main{width:100%;max-width:560px;flex:1;display:flex;flex-direction:column;justify-content:center;gap:16px;margin:20px 0}
  .heard{color:#b8c0d8;font-size:15px;min-height:22px;text-align:center}
  .card{background:rgba(255,255,255,.09);border:1px solid rgba(255,255,255,.14);border-radius:22px;padding:20px;font-size:18px;line-height:1.5;min-height:96px;display:flex;align-items:center;justify-content:center;text-align:center;backdrop-filter:blur(12px)}
  .bottom{width:100%;max-width:560px;display:flex;flex-direction:column;align-items:center;gap:16px}
  form{width:100%;display:flex;gap:8px}
  input{flex:1;background:rgba(255,255,255,.1);border:1px solid rgba(255,255,255,.2);border-radius:999px;padding:12px 18px;color:#fff;font-size:15px;outline:none}
  input::placeholder{color:#8891aa}
  .orb{width:84px;height:84px;border-radius:50%;border:none;cursor:pointer;background:conic-gradient(from 0deg,#00c9a7,#3a6bff,#ffb347,#ff5e78,#00c9a7);box-shadow:0 0 36px rgba(58,107,255,.55);display:grid;place-items:center;transition:transform .2s}
  .orb::after{content:"";width:56px;height:56px;border-radius:50%;background:radial-gradient(circle,#fff 0%,rgba(255,255,255,.2) 70%,transparent 100%)}
  .orb.listening{transform:scale(1.12);box-shadow:0 0 54px rgba(0,201,167,.85)}
  dialog{margin:auto;background:#0d1328;color:#fff;border:1px solid rgba(255,255,255,.2);border-radius:18px;padding:20px;width:min(92vw,360px)}
  dialog::backdrop{background:rgba(0,0,0,.65)}
  dialog input{width:100%;margin:12px 0 16px}
  .row{display:flex;justify-content:flex-end;gap:8px}
</style>
</head>
<body>
  <div class="top">
    <div class="brand">Nova</div>
    <div class="actions">
      <a class="btn" href="/Nova.apk" download>Download APK</a>
      <button class="btn" id="setBtn" type="button">Access Code</button>
    </div>
  </div>
  <div class="main">
    <div class="heard" id="heard">Tap the orb to speak, or type below</div>
    <div class="card" id="reply">Hi, I’m Nova. Ask me anything!</div>
  </div>
  <div class="bottom">
    <form id="form">
      <input id="msg" placeholder="Ask Nova anything..." autocomplete="off">
      <button class="btn" type="submit">Send</button>
    </form>
    <button class="orb" id="orb" type="button" aria-label="Speak to Nova"></button>
  </div>
  <dialog id="dlg">
    <h3>Access Code</h3>
    <input id="codeInput" type="password" placeholder="Enter access code">
    <div class="row">
      <button class="btn" id="cancelBtn" type="button">Cancel</button>
      <button class="btn" id="saveBtn" type="button">Save</button>
    </div>
  </dialog>
<script>
  const heard = document.getElementById("heard"), reply = document.getElementById("reply"),
        msg = document.getElementById("msg"), orb = document.getElementById("orb"),
        dlg = document.getElementById("dlg"), codeInput = document.getElementById("codeInput");
  if (!localStorage.getItem("nova_code")) localStorage.setItem("nova_code", "nova2026");
  document.getElementById("setBtn").onclick = () => { codeInput.value = localStorage.getItem("nova_code") || ""; dlg.showModal(); };
  document.getElementById("cancelBtn").onclick = () => dlg.close();
  document.getElementById("saveBtn").onclick = () => { localStorage.setItem("nova_code", codeInput.value.trim()); dlg.close(); };

  function speak(t) {
    if ("speechSynthesis" in window) {
      speechSynthesis.cancel();
      speechSynthesis.speak(new SpeechSynthesisUtterance(t));
    }
  }
  async function ask(q) {
    heard.textContent = q;
    reply.textContent = "Thinking…";
    try {
      const r = await fetch("/chat", {
        method: "POST",
        headers: {"Content-Type": "application/json", "X-Access-Code": localStorage.getItem("nova_code") || ""},
        body: JSON.stringify({message: q})
      });
      const d = await r.json();
      const out = r.ok ? d.reply : (d.error || ("Error " + r.status));
      reply.textContent = out;
      speak(out);
    } catch {
      reply.textContent = "Could not reach Nova server.";
    }
  }
  document.getElementById("form").onsubmit = e => {
    e.preventDefault();
    const q = msg.value.trim();
    if (q) { msg.value = ""; ask(q); }
  };
  const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
  orb.onclick = () => {
    if (!SR) { reply.textContent = "Voice input not supported in this browser. Type below instead."; return; }
    const rec = new SR();
    rec.lang = "en-US";
    orb.classList.add("listening");
    heard.textContent = "Listening…";
    rec.onresult = e => ask(e.results[0][0].transcript);
    rec.onerror = () => { heard.textContent = "Didn't catch that. Tap the orb to try again."; };
    rec.onend = () => orb.classList.remove("listening");
    rec.start();
  };
</script>
</body>
</html>
""".encode()

class Handler(BaseHTTPRequestHandler):
    timeout = 30

    def send(self, status_code, **data):
        body = json.dumps(data).encode()
        self.send_response(status_code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("X-Frame-Options", "DENY")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def send_bytes(self, status_code, content_type, body, extra_headers=None):
        self.send_response(status_code)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("X-Frame-Options", "DENY")
        self.send_header("Referrer-Policy", "no-referrer")
        for k, v in (extra_headers or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(body)

    def do_HEAD(self):
        self.send_response(200)
        self.end_headers()

    def do_GET(self):
        if self.path == "/health":
            return self.send(200, status="ok")
        if self.path == "/Nova.apk":
            apk_path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "Nova.apk")
            if os.path.isfile(apk_path):
                with open(apk_path, "rb") as f:
                    return self.send_bytes(200, "application/vnd.android.package-archive", f.read(),
                                           {"Content-Disposition": 'attachment; filename="Nova.apk"'})
            return self.send(404, error="APK not found")
        if self.path == "/" or self.path.startswith("/?"):
            return self.send_bytes(200, "text/html; charset=utf-8", HTML)
        return self.send(404, error="Not found")

    def do_POST(self):
        if self.path != "/chat":
            return self.send(404, error="Not found")
        ip = self.headers.get("X-Forwarded-For", self.client_address[0]).split(",")[0].strip()
        if not check_auth_ip(ip):
            return self.send(429, error="Too many failed attempts. Try again later.")
        if not hmac.compare_digest(self.headers.get("X-Access-Code", "").encode(), CODE.encode()):
            record_auth_fail(ip, False)
            return self.send(401, error="Wrong access code")
        record_auth_fail(ip, True)
        try:
            size = int(self.headers.get("Content-Length", "0"))
            assert 0 < size <= 4000
            message = json.loads(self.rfile.read(size))["message"].strip()
            assert message
        except Exception:
            return self.send(400, error="Bad request")
        if not allow():
            return self.send(429, error="Daily limit reached")
        payload = {"system_instruction": {"parts": [{"text": PROMPT}]},
                   "contents": [{"parts": [{"text": message}]}]}
        request = urllib.request.Request(URL, json.dumps(payload).encode(),
                                         {"Content-Type": "application/json", "x-goog-api-key": KEY})
        try:
            with urllib.request.urlopen(request, timeout=25) as response:
                parts = json.load(response)["candidates"][0]["content"]["parts"]
            self.send(200, reply="".join(p.get("text", "") for p in parts).strip())
        except Exception as error:
            print("AI request failed:", type(error).__name__, getattr(error, "code", ""), flush=True)
            self.send(502, error="AI service failed")

if __name__ == "__main__":
    ThreadingHTTPServer(("0.0.0.0", int(os.environ.get("PORT", "8000"))), Handler).serve_forever()
