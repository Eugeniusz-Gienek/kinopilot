# Copyright 2026 Eugeniusz-Gienek
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
# http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
"""Answers like Kodi's web server, as far as Kinopilot's player asks it: files under /vfs/ and a few JSON-RPC calls"""
import json
import os
import re
import sys
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ROOT = sys.argv[1]


class Kodi(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def answer(self, code, body=b"", kind="application/json", **headers):
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        for name, value in headers.items():
            self.send_header(name.replace("_", "-"), value)
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def do_POST(self):
        asked = json.loads(self.rfile.read(int(self.headers.get("Content-Length") or 0)) or b"{}")
        method, result = asked.get("method"), None
        if method == "Files.GetDirectory":
            folder = asked["params"]["directory"]
            there = os.path.join(ROOT, folder.strip("/"))
            names = sorted(os.listdir(there)) if os.path.isdir(there) else []
            result = {"files": [{"file": folder.rstrip("/") + "/" + n, "filetype": "file", "label": n, "type": "unknown"} for n in names]}
        elif method == "JSONRPC.Ping":
            result = "pong"
        reply = {"id": asked.get("id"), "jsonrpc": "2.0"}
        if result is None:
            reply["error"] = {"code": -32601, "message": "Method not found."}
        else:
            reply["result"] = result
        self.answer(200, json.dumps(reply).encode())

    def do_GET(self):
        path = urllib.parse.unquote(self.path)
        file = os.path.join(ROOT, path[len("/vfs/"):].strip("/")) if path.startswith("/vfs/") else ""
        if not os.path.isfile(file):
            return self.answer(404)
        with open(file, "rb") as f:
            data = f.read()
        part = re.match(r"bytes=(\d+)-(\d*)", self.headers.get("Range") or "")
        try:
            if not part:
                return self.answer(200, data, "application/octet-stream", Accept_Ranges="bytes")
            start, end = int(part.group(1)), int(part.group(2) or len(data) - 1)
            self.answer(206, data[start:end + 1], "application/octet-stream", Accept_Ranges="bytes",
                        Content_Range="bytes %d-%d/%d" % (start, end, len(data)))
        except (BrokenPipeError, ConnectionResetError):
            pass  # The player has enough

    do_HEAD = do_GET

    def log_message(self, form, *args):
        pass


ThreadingHTTPServer(("0.0.0.0", 8080), Kodi).serve_forever()
