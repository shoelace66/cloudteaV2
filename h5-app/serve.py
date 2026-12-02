"""本地预览：静态托管 dist/，并把 /api/ 请求转发到 CloudBase 后端（后端没开跨域，本地要靠这个同源转发）。

    python serve.py [端口]      默认 8100，然后打开 http://127.0.0.1:8100/

正式部署时把 dist/ 里的文件放到 CloudBase 静态托管的 /h5/ 下，与 API 同源，不需要这个脚本。
"""
import http.server
import os
import socketserver
import sys
import urllib.error
import urllib.request

API_BASE = "https://envofcloudtea-d5gzdwmw52e1d5aeb-1413943685.ap-shanghai.app.tcloudbase.com"
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "dist")
FORWARD_HEADERS = ("Content-Type", "Authorization", "Idempotency-Key", "X-Dev-Actor", "Accept")


class Handler(http.server.SimpleHTTPRequestHandler):
    extensions_map = dict(http.server.SimpleHTTPRequestHandler.extensions_map,
                          **{".js": "text/javascript; charset=utf-8", ".css": "text/css; charset=utf-8",
                             ".html": "text/html; charset=utf-8", ".mp3": "audio/mpeg"})

    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=ROOT, **kwargs)

    def end_headers(self):
        if not self.path.startswith("/api/"):
            self.send_header("Cache-Control", "no-store")
        super().end_headers()

    def _send(self, status, content_type, payload):
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def _proxy(self, method):
        length = int(self.headers.get("Content-Length") or 0)
        body = self.rfile.read(length) if length else None
        req = urllib.request.Request(API_BASE + self.path, data=body, method=method)
        for name in FORWARD_HEADERS:
            value = self.headers.get(name)
            if value:
                req.add_header(name, value)
        try:
            with urllib.request.urlopen(req, timeout=120) as up:
                self._send(up.status, up.headers.get("Content-Type", "application/json"), up.read())
        except urllib.error.HTTPError as error:
            self._send(error.code, error.headers.get("Content-Type", "application/json"), error.read())
        except Exception as error:
            message = str(error).replace('"', "'")
            self._send(502, "application/json", ('{"error":{"code":"PROXY_FAILED","message":"' + message + '"}}').encode("utf-8"))

    def do_GET(self):
        if self.path.startswith("/api/"):
            return self._proxy("GET")
        return super().do_GET()

    def do_POST(self):
        return self._proxy("POST") if self.path.startswith("/api/") else self.send_error(405)

    def do_PUT(self):
        return self._proxy("PUT") if self.path.startswith("/api/") else self.send_error(405)

    def do_DELETE(self):
        return self._proxy("DELETE") if self.path.startswith("/api/") else self.send_error(405)

    def log_message(self, fmt, *args):
        sys.stderr.write("%s - %s\n" % (self.address_string(), fmt % args))


class Server(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8100
    with Server(("127.0.0.1", port), Handler) as server:
        print("网页版预览： http://127.0.0.1:%d/" % port)
        server.serve_forever()
