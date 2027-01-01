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
import hashlib
import json
import os
import re
import socket
import struct
import sys
import threading
import time
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ROOT = sys.argv[1]
library = {"/clips/Singer - Known.mkv": {"id": 7, "tag": ["Live"]}}
asked_for = []
# The add-on that has Kodi go by file names: "unknown" (nor its repository), "repository", or there; and where it's used
by_names = {"addon": "unknown", "folders": [], "answer": ""}
# What YouTube Cast Receiver saved, newest first
saved = []


# What the library knows about their pictures: width, height, codec, HDR
PICTURES = {"Violet - Big.mkv": (3840, 2160, "hevc", "hdr10"), "Violet - Odd.mkv": (3840, 1600, "av1", ""), "Violet - Small.mkv": (1280, 720, "h264", ""),
            "Violet - Unusual.mkv": (1920, 1080, "av1", ""), "Violet - Disc.mkv": (720, 576, "mpeg2video", "")}


# The touchpad: where its pointer has been, what it did, and the settings it needs. With "real", there's a mouse as Live view has it
pad = {"places": [], "did": [], "mouse": [], "real": False, "blind": False,
       "settings": {"input.enablemouse": True, "services.esenabled": True, "services.esallinterfaces": True}}
PAD_LABELS = {"System.CurrentControlID": "55", "Container(55).NumItems": "60"}


def event_server():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.bind(("", 9777))
    while True:
        data = s.recv(2048)
        if data[:4] != b"XBMC" or not pad["settings"]["services.esallinterfaces"]:
            continue
        kind, what = struct.unpack(">H", data[6:8])[0], data[32:]
        if kind == 4:
            pad["places"].append(struct.unpack(">HH", what[1:5]))
        elif kind == 10:
            pad["did"].append(what[1:].rstrip(b"\0").decode())


def screen_server():
    """Just enough of a VNC server to have a mouse"""
    door = socket.create_server(("", 5977))
    while True:
        c, _ = door.accept()
        try:
            f = c.makefile("rb")
            c.sendall(b"RFB 003.008\n")
            f.read(12)
            c.sendall(b"\x01\x01")
            f.read(1)
            c.sendall(b"\0\0\0\0")
            f.read(1)
            c.sendall(struct.pack(">HH16xI", 1920, 1080, 7) + b"kmsvnc ")
            while True:
                kind = f.read(1)
                if not kind:
                    break
                if kind == b"\0":
                    f.read(19)
                elif kind == b"\2":
                    f.read(1)
                    f.read(4 * struct.unpack(">H", f.read(2))[0])
                elif kind == b"\3":
                    f.read(9)
                    pad["mouse"].append("asked for a picture")
                elif kind == b"\5":
                    pad["mouse"].append(struct.unpack(">BHH", f.read(5)))
        except OSError:
            pass


def try_pad(p):
    for name in ("places", "did", "mouse"):
        if p.get("new"):
            pad[name].clear()
    pad["real"] = p.get("real", pad["real"])
    pad["blind"] = p.get("blind", pad["blind"])
    pad["settings"].update(p.get("settings", {}))
    return pad


def pad_settings(p):
    return {"settings": [{"id": i, "label": "The one called " + i, "value": v, "enabled": True, "type": "boolean"} for i, v in pad["settings"].items()
                         if i.startswith("input") == (p["filter"]["category"] == "input")]}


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
    w, h, codec, hdr = PICTURES.get(name, (0, 0, "", ""))
    picture = [{"width": w, "height": h, "codec": codec, "hdrtype": hdr, "aspect": w / h, "duration": 215}] if w else []
    return {"file": path, "filetype": "file", "label": title, "title": title, "artist": [artist], "type": "musicvideo",
            "streamdetails": {"video": picture, "audio": [], "subtitle": []}, "id": known["id"], "musicvideoid": known["id"], "tag": known["tag"], "size": os.path.getsize(there), "runtime": 215,
            "thumbnail": "image://video@%s/" % urllib.parse.quote(path, safe="")}


def tags():
    return sorted({t for known in library.values() for t in known["tag"]})


web = {"marks": {}, "videos": [], "links": {}, "library": [], "down": False, "asked": []}


def music_videos(p):
    if web["library"]:
        return {"limits": {"start": 0, "end": len(web["library"]), "total": len(web["library"])},
                "musicvideos": [dict(v, streamdetails={"video": []}, uniqueid={"youtube": v["link"]} if "link" in v else {}) for v in web["library"]]}
    by = p.get("filter") or {}
    if "or" in by:
        found = [f for f in library if any(r["field"] == "filename" and os.path.basename(f).startswith(r["value"]) for r in by["or"])]
    elif by.get("field") == "tag":
        found = [f for f in library if by["value"] in library[f]["tag"]]
    else:
        found = [f for f in library if f.startswith(by.get("value", ""))]
    return {"limits": {"start": 0, "end": len(found), "total": len(found)}, "musicvideos": [item(f) for f in found]}


def by_id(number):
    return next(f for f in library if library[f]["id"] == number)


def directory(p):
    folder = p["directory"]
    if folder == "/many/":
        # A real Kodi needs its time for that many
        time.sleep(3)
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


def addon(p):
    there = {"unknown": [], "repository": ["repository.eugeniusz-gienek"]}.get(by_names["addon"])
    if there is not None and p["addonid"] not in there:
        raise NotThere()
    return {"addon": {"addonid": p["addonid"], "enabled": True}}


# The add-on that can write next to the videos: "old" is one that can't yet
receiver = {"is": "", "knows": {}, "answer": ""}


def edl(path):
    return os.path.join(ROOT, path.strip("/")).rsplit(".", 1)[0] + ".edl"


def skips(p):
    """Keeps what's newer, and writes it next to the videos that are there"""
    answer = {"ask": p["ask"], "written": 0, "removed": 0, "same": 0, "here": [], "theirs": [], "failed": []}
    for c in p["clips"]:
        mine = receiver["knows"].get(c["file"])
        if mine and (mine["hand"], mine["at"]) > (c["hand"], c["at"]):
            answer["here"].append(dict(mine, file=c["file"]))
            c = mine
        cuts = c.get("own", c["found"])
        if not os.path.exists(edl(c.get("file", "")).replace(".edl", ".mkv")) and not os.path.exists(edl(c.get("file", "")).replace(".edl", ".mp4")):
            continue
        receiver["knows"][c["file"]] = c
        if cuts:
            with open(edl(c["file"]), "w") as f:
                f.write("## Kinopilot {}\n" + "".join("%.3f\t%.3f\t0\n" % tuple(int(x) / 1000 for x in one.split("-")) for one in cuts.split()))
            answer["written"] += 1
        elif os.path.exists(edl(c["file"])):
            os.remove(edl(c["file"]))
            answer["removed"] += 1
    receiver["answer"] = json.dumps(answer)


def skips_clear(p):
    there = [f for f in receiver["knows"] if os.path.exists(edl(f))]
    for f in there:
        os.remove(edl(f))
    receiver.update(knows={}, answer=json.dumps({"ask": p["ask"], "removed": len(there), "failed": []}))


def try_receiver(p):
    receiver["is"] = p["is"]
    receiver["knows"].update({c["file"]: c for c in p.get("knows", [])})
    return {"lists": {f: open(edl(f)).read() for f in receiver["knows"] if os.path.exists(edl(f))}}


def notified(p):
    if receiver["is"] == "there" and p["message"] in ("ytcast.skips", "ytcast.skips_clear"):
        (skips if p["message"] == "ytcast.skips" else skips_clear)(p["data"])
    if p["message"].startswith("filenames.") and by_names["addon"] == "there":
        folder = p["data"]["folder"]
        if p["message"].endswith("use"):
            by_names["folders"].append(folder)
        by_names["answer"] = json.dumps({"id": p["data"]["id"], "folder": folder, "state": "ours" if folder in by_names["folders"] else "none"})
    return "OK"


def labels(p):
    there = by_names["addon"] == "there"
    say = {"Window(Home).Property(filenames.answer)": by_names["answer"], "Window(Home).Property(filenames.version)": "0.2.0" if there else "",
           "Window(Home).Property(ytcast.save.queue)": json.dumps({"jobs": [], "done": saved}) if saved else ""}
    say.update(PAD_LABELS)
    say["Window(Home).Property(ytcast.version)"] = {"": "", "old": "0.14.0"}.get(receiver["is"], "0.15.0")
    if receiver["is"] == "there":
        say["Window(Home).Property(ytcast.skips)"] = json.dumps({"files": sum(os.path.exists(edl(f)) for f in receiver["knows"])})
        say["Window(Home).Property(ytcast.skips.answer)"] = receiver["answer"]
    if pad["real"]:
        say.update({"Window(Home).Property(kmsvnc.port)": "5977", "Window(Home).Property(kmsvnc.running)": "true"})
    return {name: say.get(name, "") for name in p["labels"]}


def scan(p):
    if p.get("directory") == "/own/" and "/own/" not in by_names["folders"]:
        # Not without an .nfo
        return "OK"
    for n in names_in(p.get("directory", "")):
        if os.path.isdir(os.path.join(ROOT, p["directory"].strip("/"), n)):
            continue
        library.setdefault(p["directory"].rstrip("/") + "/" + n, {"id": 100 + len(library), "tag": []})
    return "OK"


def save(p):
    """The receiver saves a video, asked by something else than the app"""
    there = os.path.join(ROOT, p["file"].strip("/"))
    with open(there, "w") as f:
        f.write("new")
    library[p["file"]] = {"id": 100 + len(library), "tag": []}
    name = os.path.basename(p["file"]).rsplit(".", 1)[0]
    # Later than the one before, also within the same second
    at = max(int(time.time()), saved[0]["at"] + 1 if saved else 0)
    saved.insert(0, {"id": len(saved) + 1, "video_id": "x", "title": name, "state": "done", "where": "box", "file": name, "sure": True,
                     "in_library": True, "at": at})
    return "OK"


playing = []
# As when Kodi can't open something
refuses = []


def open_it(p):
    if refuses:
        raise NotThere()
    return "OK"


# A player with a clock: what it plays, one after the other, and what was done to it. And what SponsorBlock and YouTube know
tv = {"files": [], "lengths": [], "now": 0, "from": 0.0, "since": 0.0, "speed": 1, "did": [], "left": {}}


def tv_at():
    """Where it is, and on to the next one when that's over"""
    while tv["files"]:
        at = tv["from"] + (time.time() - tv["since"]) * tv["speed"]
        if at < tv["lengths"][tv["now"]]:
            return at
        tv_next("end")
    return 0


def tv_next(why):
    tv.update({"from": 0.0, "since": time.time(), "now": tv["now"] + 1})
    tv["did"].append(why)
    if tv["now"] >= len(tv["files"]):
        tv["files"] = []


def try_tv(p):
    if "files" in p:
        tv.update({"files": p["files"], "lengths": p["lengths"], "now": 0, "from": 0.0, "since": time.time(), "speed": 1, "did": [], "left": {}})
    if "at" in p:
        tv.update({"from": p["at"], "since": time.time()})
    at = tv_at()
    return dict(tv, at=at, web=web["asked"])


def try_web(p):
    web.update({"marks": p.get("marks", {}), "videos": p.get("videos", []), "links": p.get("links", {}), "library": p.get("library", []), "down": p.get("down", False), "asked": []})
    return "OK"


def seek(p):
    t = p["value"]["time"]
    to = t["hours"] * 3600 + t["minutes"] * 60 + t["seconds"] + t["milliseconds"] / 1000
    tv_at()
    tv["did"].append("seek %.1f" % to)
    tv.update({"from": to, "since": time.time()})
    return {}


def go_to(p):
    at = tv_at()
    if len(tv["files"]) > 1:
        tv["left"][tv["files"][tv["now"]]] = at
        tv_next(p["to"])
    return "OK"


def stop(p):
    if tv["files"]:
        tv["left"][tv["files"][tv["now"]]] = tv_at()
    tv["did"].append("stop")
    tv["files"] = []
    return "OK"


def play_pause(p):
    tv.update({"from": tv_at(), "since": time.time(), "speed": 1 if p.get("play", True) and not tv["speed"] else 0})
    return {"speed": tv["speed"]}


def file_details(p):
    """Where it was left, as Kodi writes it down"""
    return {"filedetails": dict(item(p["file"]), uniqueid={"youtube": web["links"][p["file"]]} if p["file"] in web["links"] else {}, playcount=2, resume={"position": tv["left"].get(p["file"], 0), "total": 60})}


def put_right(p):
    tv["left"][p["file"]] = p["resume"]["position"]
    tv["did"].append("played %d" % p["playcount"])
    return "OK"


def what_plays(p):
    if tv_at() or tv["files"]:
        name = os.path.basename(tv["files"][tv["now"]])
        return {"item": {"file": tv["files"][tv["now"]], "label": name, "title": name.rsplit(" - ", 1)[-1].rsplit(".", 1)[0], "type": "unknown", "artist": ["Band"],
                         "displayartist": "Band", "album": "", "art": {}, "description": ""}}
    return {"item": dict(item("/clips/Singer - Known.mkv"), displayartist="Singer", album="", art={}, description="")}


def marked(path):
    """SponsorBlock: all videos whose hash begins like that"""
    web["asked"].append(path)
    begins = path.split("?")[0].rsplit("/", 1)[-1]
    return [{"videoID": v, "segments": [{"segment": s, "category": "music_offtopic", "actionType": "skip", "videoDuration": 0} for s in all_of_it]}
            for v, all_of_it in web["marks"].items() if hashlib.sha256(v.encode()).hexdigest().startswith(begins)]


def looked_up(question):
    web["asked"].append("YouTube: " + question["query"])
    return {"contents": [{"videoRenderer": {"videoId": v["id"], "title": {"runs": [{"text": v["title"]}]}, "lengthText": {"simpleText": v["length"]},
                                            "ownerText": {"runs": [{"text": v["by"], "navigationEndpoint": {"browseEndpoint": {"browseId": "UC of " + v["by"]}}}]}}} for v in web["videos"]]}


def properties(p):
    if tv["files"]:
        at, total = tv_at(), tv["lengths"][min(tv["now"], len(tv["lengths"]) - 1)]
        clock = lambda t: {"hours": int(t // 3600), "minutes": int(t // 60 % 60), "seconds": int(t % 60), "milliseconds": int(t % 1 * 1000)}
        return dict(properties_of_old(p), speed=tv["speed"], percentage=100 * at / total, position=tv["now"], time=clock(at), totaltime=clock(total))
    return properties_of_old(p)


def properties_of_old(p):
    now = int(time.time() - (playing[0] if playing else time.time())) + 5
    at = lambda t: {"hours": t // 3600, "minutes": t // 60 % 60, "seconds": t % 60, "milliseconds": 0}
    return {"speed": 1, "percentage": now / 36, "position": 0, "time": at(now), "totaltime": at(3600), "repeat": "off", "shuffled": False,
            "currentaudiostream": {}, "currentsubtitle": {}, "audiostreams": [], "subtitles": [], "playlistid": 1, "subtitleenabled": False,
            "partymode": False}


ANSWERS = {
    "JSONRPC.Ping": lambda p: "pong",
    "Application.GetProperties": lambda p: {"volume": 80, "muted": False},
    "Files.GetSources": lambda p: {"sources": [{"label": "Own songs", "file": "/songs/"}, {"label": "Clips", "file": "/clips/"},
                                               {"label": "Duets", "file": "/duets/"},
                                               {"label": "My own", "file": "/own/"},
                                               {"label": "Sizes", "file": "/sizes/"},
                                               {"label": "Saved ones", "file": "/saved/"},
                                               {"label": "Many", "file": "/many/"}]
                                   if p["media"] == "video" else []},
    "Files.GetDirectory": directory,
    "Files.GetFileDetails": file_details,
    "Files.SetFileDetails": put_right,
    "VideoLibrary.GetTags": lambda p: {"tags": [{"label": t, "tagid": i + 1} for i, t in enumerate(tags())]
                                       if p["type"] == "musicvideo" else []},
    "VideoLibrary.GetMusicVideos": music_videos,
    "VideoLibrary.GetMovies": lambda p: {"limits": {"start": 0, "end": 0, "total": 0}},
    "VideoLibrary.GetMusicVideoDetails": lambda p: {"musicvideodetails": item(by_id(p["musicvideoid"]))},
    "VideoLibrary.SetMusicVideoDetails": set_details,
    "VideoLibrary.Scan": scan,
    "Addons.GetAddonDetails": addon,
    "JSONRPC.NotifyAll": notified,
    "XBMC.GetInfoLabels": labels,
    "XBMC.GetInfoBooleans": lambda p: {name: name == "Window.IsVisible(Pointer.xml)" and pad["settings"]["input.enablemouse"]
                                       and bool(pad["places"] or pad["mouse"] and not pad["blind"]) for name in p["booleans"]},
    "Settings.GetSettings": pad_settings,
    "Settings.SetSettingValue": lambda p: pad["settings"].update({p["setting"]: p["value"]}) or True,
    "Test.Pad": try_pad,
    "Input.Back": lambda p: pad["did"].append("Input.Back") or "OK",
    "Input.Home": lambda p: pad["did"].append("Input.Home") or "OK",
    "GUI.ActivateWindow": lambda p: "OK",
    # For the tests: how far the add-on is
    "Test.Addon": lambda p: by_names.update(addon=p["is"]) or "OK",
    "Test.Save": save,
    "Playlist.Add": lambda p: "OK",
    "Player.Open": open_it,
    "Test.Refuse": lambda p: (refuses.append(1) if p["on"] else refuses.clear()) or "OK",
    "Player.GetActivePlayers": lambda p: [{"playerid": 1, "playertype": "internal", "type": "video"}] if playing or tv["files"] else [],
    "Player.GetProperties": properties,
    "Player.GetItem": what_plays,
    "Player.Seek": seek,
    "Player.GoTo": go_to,
    "Player.Stop": stop,
    "Playlist.GetProperties": lambda p: {"size": len(tv["files"])},
    "Player.PlayPause": play_pause,
    "Test.Tv": try_tv,
    "Test.Web": try_web,
    "Test.Receiver": try_receiver,
    "Test.Play": lambda p: (playing.append(time.time()) if p["on"] else playing.clear()) or "OK",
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
        if self.path.startswith("/youtubei/"):
            return self.answer(200, json.dumps(looked_up(asked)).encode())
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
        if path.startswith("/api/skipSegments/"):
            known = marked(path)
            if web["down"]:
                return self.answer(503, b"Later")
            return self.answer(200 if known else 404, json.dumps(known).encode())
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


for server in (event_server, screen_server):
    threading.Thread(target=server, daemon=True).start()
ThreadingHTTPServer(("0.0.0.0", 8080), Kodi).serve_forever()
