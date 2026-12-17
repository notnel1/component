# webhook_echo.py
import hashlib, hmac, json, os, sys
from http.server import BaseHTTPRequestHandler, HTTPServer

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8080
SECRET = os.environ.get("GITHUB_WEBHOOK_SECRET", "")

class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        body = self.rfile.read(int(self.headers.get("Content-Length", 0)))
        print(f"\n=== {self.command} {self.path}")
        for k in ("X-GitHub-Event", "X-GitHub-Delivery", "X-Hub-Signature-256", "Content-Type"):
            print(f"{k}: {self.headers.get(k)}")

        if SECRET:
            expected = "sha256=" + hmac.new(SECRET.encode(), body, hashlib.sha256).hexdigest()
            ok = hmac.compare_digest(expected, self.headers.get("X-Hub-Signature-256", ""))
            print("Signature:", "OK" if ok else "MISMATCH")

        try:
            payload = json.loads(body)
            print("ref:", payload.get("ref"), "| repo:", payload.get("repository", {}).get("full_name"))
        except Exception:
            print(body[:500])

        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.end_headers()
        self.wfile.write(b'{"status":"received"}')

    def do_GET(self):  # handy for checking the tunnel in a browser
        self.send_response(200)
        self.end_headers()
        self.wfile.write(b"webhook echo server is up\n")

print(f"Listening on http://localhost:{PORT}")
HTTPServer(("", PORT), Handler).serve_forever()
