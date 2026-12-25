"""Nova backend. Env: GEMINI_API_KEY, ACCESS_CODE, optional DAILY_LIMIT, PORT."""
import hmac, json, os, threading, time, urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

KEY = os.environ["GEMINI_API_KEY"]
CODE = os.environ["ACCESS_CODE"]
LIMIT = int(os.environ.get("DAILY_LIMIT", "500"))
URL = os.environ.get("GEMINI_URL", "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent")
PROMPT = "You are Nova, a voice assistant. Answer in 1-3 short plain sentences. You cannot control the phone from this chat."
lock, used = threading.Lock(), {"day": "", "n": 0}

def allow():
    with lock:
        day = time.strftime("%Y-%m-%d")
        if used["day"] != day:
            used.update(day=day, n=0)
        used["n"] += 1
        return used["n"] <= LIMIT

class Handler(BaseHTTPRequestHandler):
    timeout = 30

    def send(self, status_code, **data):
        body = json.dumps(data).encode()
        self.send_response(status_code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        self.send(200, status="ok")

    def do_POST(self):
        if self.path != "/chat":
            return self.send(404, error="Not found")
        if not hmac.compare_digest(self.headers.get("X-Access-Code", "").encode(), CODE.encode()):
            return self.send(401, error="Wrong access code")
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
