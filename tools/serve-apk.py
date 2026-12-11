#!/usr/bin/env python3
"""Serves the newest APK of this project to the local network, to install it from a phone's browser.

    python tools/serve-apk.py [--port 8765] [--bind 0.0.0.0]

Then open http://<address of this PC>:8765/ on the phone. Only the APK is served, nothing else of the
project. The link always delivers the newest build (debug or release, whichever is newer).
"""
import argparse
import glob
import html
import os
import shutil
import socket
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
APK_GLOBS = [os.path.join(ROOT, "app", "build", "outputs", "apk", kind, "*.apk") for kind in ("debug", "release")]
APK_MIME = "application/vnd.android.package-archive"

PAGE = """<!DOCTYPE html>
<html lang="de"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>ioBroker Satellite - APK</title>
<style>
 body {{ font-family: system-ui, sans-serif; margin: 0; padding: 24px; background: #101418; color: #e8eaed; }}
 h1 {{ font-size: 1.4rem; margin: 0 0 4px; }}
 p {{ line-height: 1.45; color: #b6bcc4; }}
 .card {{ background: #1b2128; border-radius: 16px; padding: 20px; margin: 20px 0; }}
 .file {{ color: #e8eaed; font-weight: 600; word-break: break-all; }}
 a.button {{ display: block; text-align: center; background: #3b82f6; color: #fff; text-decoration: none;
            font-size: 1.15rem; font-weight: 600; padding: 16px; border-radius: 12px; margin-top: 16px; }}
 ol {{ padding-left: 20px; color: #b6bcc4; line-height: 1.5; }}
</style></head><body>
<h1>ioBroker Satellite</h1>
<p>Android-Satellit f&uuml;r ioBroker.assistant und ioBroker.satellite-display</p>
{body}
<ol>
 <li>Auf &bdquo;APK herunterladen&ldquo; tippen und die Warnung des Browsers best&auml;tigen.</li>
 <li>Die heruntergeladene Datei &ouml;ffnen.</li>
 <li>Beim ersten Mal dem Browser erlauben, unbekannte Apps zu installieren, dann installieren.</li>
</ol>
</body></html>"""


def newest_apk():
    # An unsigned release APK cannot be installed: never offer it.
    files = [f for pattern in APK_GLOBS for f in glob.glob(pattern) if not f.endswith("-unsigned.apk")]
    return max(files, key=os.path.getmtime) if files else None


class Handler(BaseHTTPRequestHandler):
    server_version = "ApkShare/1.0"

    def do_GET(self):  # noqa: N802 (name given by http.server)
        self.respond(with_body=True)

    def do_HEAD(self):  # noqa: N802 (some browsers ask for the size before downloading)
        self.respond(with_body=False)

    def respond(self, with_body):
        path = self.path.split("?", 1)[0]
        if path in ("/", "/index.html"):
            self.send_page(with_body)
        elif path.endswith(".apk"):
            self.send_apk(with_body)
        else:
            self.send_error(404, "Not found")

    def send_page(self, with_body=True):
        apk = newest_apk()
        if apk:
            size = os.path.getsize(apk) / (1024 * 1024)
            built = time.strftime("%d.%m.%Y %H:%M", time.localtime(os.path.getmtime(apk)))
            body = (
                '<div class="card"><div class="file">{name}</div>'
                "<p>{size:.1f} MB &middot; gebaut am {built}</p>"
                '<a class="button" href="/{name}">APK herunterladen</a></div>'
            ).format(name=html.escape(os.path.basename(apk)), size=size, built=built)
        else:
            body = '<div class="card"><p>Noch keine APK gebaut. Bitte sp&auml;ter neu laden.</p></div>'
        data = PAGE.format(body=body).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        if with_body:
            self.wfile.write(data)

    def send_apk(self, with_body=True):
        # Whatever name is asked for, the newest build is delivered: an old link keeps working.
        apk = newest_apk()
        if not apk:
            self.send_error(404, "No APK built yet")
            return
        with open(apk, "rb") as source:
            size = os.fstat(source.fileno()).st_size
            self.send_response(200)
            self.send_header("Content-Type", APK_MIME)
            self.send_header("Content-Length", str(size))
            self.send_header("Content-Disposition", 'attachment; filename="%s"' % os.path.basename(apk))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            if with_body:
                shutil.copyfileobj(source, self.wfile)


def local_addresses():
    found = []
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            address = info[4][0]
            if address not in found and not address.startswith("127."):
                found.append(address)
    except OSError:
        pass
    return found


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--bind", default="0.0.0.0", help="address to listen on (default: all interfaces)")
    args = parser.parse_args()

    server = ThreadingHTTPServer((args.bind, args.port), Handler)
    addresses = [args.bind] if args.bind != "0.0.0.0" else local_addresses()
    for address in addresses:
        print("APK download page: http://%s:%d/" % (address, args.port), flush=True)
    apk = newest_apk()
    print("Newest APK: %s" % (apk or "none yet"), flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
