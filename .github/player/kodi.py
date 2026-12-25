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
"""Answers like Kodi's web server, as far as Kinopilot's tests on a phone ask it: files under /vfs/ and a few JSON-RPC
calls. Its library has the one music video in /clips/, until it's told to update the library from another folder. What
it was asked is under /asked"""
import json
import os
import re
import sys
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ROOT = sys.argv[1]
library = {"/clips/Singer - Known.mkv": {"id": 7, "tag": ["Live"]}}
asked_for = []


class NotThere(Exception):
    pass


def names_in(folder):
    there = os.path.join(ROOT, folder.strip("/"))
    return sorted(os.listdir(there)) if os.path.isdir(there) else []


def item(path):
    there = os.path.join(ROOT, path.strip("/"))
    if not os.path.exists(there):
        raise NotThere()
    name = os.path.basename(path)
    if os.path.isdir(there):
        return {"file": path + "/", "filetype": "directory", "label": name, "type": "unknown"}
    known = library.get(path)
    if not known:
        return {"file": path, "filetype": "file", "label": name, "type": "unknown", "size": os.path.getsize(there)}
    artist, title = (["Nobody"] + name.rsplit(".", 1)[0].split(" - ", 1))[-2:]
    return {"file": path, "filetype": "file", "label": title, "title": title, "artist": [artist], "type": "musicvideo",
            "id": known["id"], "musicvideoid": known["id"], "tag": known["tag"], "size": os.path.getsize(there), "runtime": 215,
            "thumbnail": "image://video@%s/" % urllib.parse.quote(path, safe="")}


def tags():
    return sorted({t for known in library.values() for t in known["tag"]})


def music_videos(p):
    by = p.get("filter") or {}
    if by.get("field") == "tag":
        found = [f for f in library if by["value"] in library[f]["tag"]]
    else:
        found = [f for f in library if f.startswith(by.get("value", ""))]
    return {"limits": {"start": 0, "end": len(found), "total": len(found)}, "musicvideos": [item(f) for f in found]}


def by_id(number):
    return next(f for f in library if library[f]["id"] == number)


def directory(p):
    folder = p["directory"]
    if folder.startswith("videodb://musicvideos/tags/"):
        number = int(folder.rstrip("/").rsplit("/", 1)[1])
        if number > len(tags()):
            raise NotThere()
        return {"files": [item(f) for f in library if tags()[number - 1] in library[f]["tag"]]}
    if folder == "videodb://musicvideos/titles/":
        return {"files": [item(f) for f in library]}
    return {"files": [item(folder.rstrip("/") + "/" + n) for n in names_in(folder)]}


def set_details(p):
    library[by_id(p["musicvideoid"])]["tag"] = p["tag"]
    return "OK"


def scan(p):
    for n in names_in(p.get("directory", "")):
        if os.path.isdir(os.path.join(ROOT, p["directory"].strip("/"), n)):
            continue
        library.setdefault(p["directory"].rstrip("/") + "/" + n, {"id": 100 + len(library), "tag": []})
    return "OK"


ANSWERS = {
    "JSONRPC.Ping": lambda p: "pong",
    "Files.GetSources": lambda p: {"sources": [{"label": "Own songs", "file": "/songs/"}, {"label": "Clips", "file": "/clips/"},
                                               {"label": "Duets", "file": "/duets/"}]
                                   if p["media"] == "video" else []},
    "Files.GetDirectory": directory,
    "Files.GetFileDetails": lambda p: {"filedetails": item(p["file"])},
    "VideoLibrary.GetTags": lambda p: {"tags": [{"label": t, "tagid": i + 1} for i, t in enumerate(tags())]
                                       if p["type"] == "musicvideo" else []},
    "VideoLibrary.GetMusicVideos": music_videos,
    "VideoLibrary.GetMovies": lambda p: {"limits": {"start": 0, "end": 0, "total": 0}},
    "VideoLibrary.GetMusicVideoDetails": lambda p: {"musicvideodetails": item(by_id(p["musicvideoid"]))},
    "VideoLibrary.SetMusicVideoDetails": set_details,
    "VideoLibrary.Scan": scan,
    "Playlist.Add": lambda p: "OK",
    "Player.Open": lambda p: "OK",
    "Player.GetActivePlayers": lambda p: [],
}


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
        method, params = asked.get("method"), asked.get("params") or {}
        asked_for.append({"method": method, "params": params})
        reply = {"id": asked.get("id"), "jsonrpc": "2.0"}
        if method not in ANSWERS:
            reply["error"] = {"code": -32601, "message": "Method not found."}
        else:
            try:
                reply["result"] = ANSWERS[method](params)
            except (NotThere, StopIteration):
                reply["error"] = {"code": -32602, "message": "Invalid params."}
        self.answer(200, json.dumps(reply).encode())

    def do_GET(self):
        path = urllib.parse.unquote(self.path)
        if path == "/asked":
            return self.answer(200, json.dumps(asked_for).encode())
        file = os.path.join(ROOT, path[len("/vfs/"):].strip("/")) if path.startswith("/vfs/") else ""
        if path.startswith("/image/"):
            # Any picture, but always the same one for the same video
            file = os.path.join(ROOT, "pictures", "%d.jpg" % (sum(path.encode()) % 6))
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
