import base64
import json
import os
import re
import sys
import time
from datetime import datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlparse

sys.stdout.reconfigure(encoding="utf-8")

from vexe import core
from vexe.issuer import DATA, Issuer, qr_png, wallet_dynamic_qr
from vexe.verifier import OfflineVerifier, decode_qr_image

ADMIN_USER = "admin"
ADMIN_PASS = os.environ.get("VEXE_ADMIN_PASS", "admin123")
ALG = os.environ.get("VEXE_ALG", core.ALG_ES256)

issuer = Issuer(ALG)
(DATA / "verifier").mkdir(parents=True, exist_ok=True)


def make_gate(gate="ra"):
    pub = DATA / "public"
    return OfflineVerifier.from_files(pub, pub / "crl.json", db_path=DATA / "verifier" / "gate.db",
                                      device=f"cong-{gate}", gate=gate)


gate = make_gate()

CRL_QR_MAX = 2331

ROOT = Path(__file__).resolve().parent
PAGES = {
    "/": ROOT / "web" / "admin.html",
    "/verify": ROOT / "web" / "verify.html",
}


class H(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        sys.stderr.write("[%s] %s\n" % (time.strftime("%H:%M:%S"), fmt % args))

    def send(self, code, body, ctype="application/json; charset=utf-8"):
        if isinstance(body, (dict, list)):
            body = json.dumps(body, ensure_ascii=False).encode("utf-8")
        elif isinstance(body, str):
            body = body.encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def authed(self) -> bool:
        h = self.headers.get("Authorization", "")
        if h.startswith("Basic "):
            try:
                u, p = base64.b64decode(h[6:]).decode().split(":", 1)
                if u == ADMIN_USER and p == ADMIN_PASS:
                    return True
            except Exception:
                pass
        self.send_response(401)
        self.send_header("WWW-Authenticate", 'Basic realm="Bai xe Admin"')
        self.send_header("Content-Length", "0")
        self.end_headers()
        return False

    def body_json(self) -> dict:
        n = int(self.headers.get("Content-Length", 0))
        if n > 10_000_000:
            raise ValueError("quá lớn")
        return json.loads(self.rfile.read(n) or b"{}")

    def do_GET(self):
        path = urlparse(self.path).path
        if path == "/":
            if not self.authed():
                return
            return self.send(200, PAGES["/"].read_bytes(), "text/html; charset=utf-8")
        if path == "/verify":
            return self.send(200, PAGES["/verify"].read_bytes(), "text/html; charset=utf-8")
        if path.startswith("/wallet/"):
            return self.send(200, (ROOT / "web" / "wallet.html").read_bytes(), "text/html; charset=utf-8")
        if path == "/api/tickets":
            if not self.authed():
                return
            crl = issuer.crl()["body"]
            return self.send(200, {"tickets": issuer.list_tickets(), "kid": issuer.key.kid, "alg": issuer.key.alg,
                                   "crl": {"ver": crl["ver"], "n": len(crl["revoked"]), "iat": crl["iat"]}})
        if path == "/crl.json":
            return self.send(200, issuer.crl())
        if path == "/pubkey.pem":
            return self.send(200, (DATA / "public" / f"issuer_{issuer.key.alg}.pub.pem").read_bytes(), "text/plain")
        if path == "/qr/pubkey.png":
            return self.send(200, qr_png(core.public_key_qr(issuer.key.public), 6), "image/png")
        if path == "/qr/crl.png":
            text = core.crl_qr(issuer.crl())
            if len(text) > CRL_QR_MAX:
                return self.send(413, {"error": "CRL quá dài cho một mã QR"})
            return self.send(200, qr_png(text, 4), "image/png")
        m = re.fullmatch(r"/qr/([A-Za-z0-9_-]+)\.png", path)
        if m:
            t = issuer.get(m.group(1))
            if not t:
                return self.send(404, {"error": "không có vé"})
            return self.send(200, qr_png(t["token"]), "image/png")
        m = re.fullmatch(r"/api/wallet/([A-Za-z0-9_-]+)", path)
        if m:
            text = wallet_dynamic_qr(m.group(1))
            if not text:
                return self.send(404, {"error": "không có vé tháng"})
            slot = core.current_slot()
            p = json.loads(core.b64d(text.split(".")[1]))
            return self.send(200, {
                "text": text, "slot": slot, "plate": p.get("bs", ""), "owner": p.get("nm", ""),
                "png": base64.b64encode(qr_png(text, 5)).decode(),
                "next_in": round((slot + 1) * core.SLOT_SECONDS - time.time(), 2),
            })
        if path == "/api/logs":
            return self.send(200, {"gate": gate.gate, "crl_ver": gate.crl_version, "rows": gate.logs()})
        return self.send(404, {"error": "not found"})

    def do_POST(self):
        global gate
        path = urlparse(self.path).path
        try:
            data = self.body_json()
        except Exception:
            return self.send(400, {"error": "JSON không hợp lệ"})

        if path == "/api/issue":
            if not self.authed():
                return
            try:
                monthly = data.get("kind") == "thang"
                plate = str(data.get("plate", "")).strip().upper()[:20]
                if not plate:
                    raise ValueError("thiếu biển số / mô tả xe")
                until = None
                if monthly:
                    days = max(1, min(366, int(data.get("days") or 30)))
                    until = int(time.time() + days * 86400)
                t = issuer.issue(vehicle=str(data.get("vehicle", "XM")), plate=plate,
                                 lot=str(data.get("lot") or "Bãi A").strip()[:30],
                                 owner=str(data.get("owner", "")).strip()[:60] if monthly else "",
                                 monthly=monthly, valid_until=until)
            except (KeyError, ValueError) as e:
                return self.send(400, {"error": f"dữ liệu sai: {e}"})
            return self.send(200, {"tid": t["tid"], "token": t["token"], "len": len(t["token"]), "monthly": monthly})

        if path == "/api/revoke":
            if not self.authed():
                return
            ok = issuer.revoke(str(data.get("tid", "")), str(data.get("reason", ""))[:200])
            gate.load_crl(issuer.crl())
            return self.send(200 if ok else 404, {"ok": ok, "crl_ver": issuer.crl()["body"]["ver"]})

        if path == "/api/verify":
            text = data.get("text")
            if not text and data.get("image"):
                raw = base64.b64decode(data["image"].split(",", 1)[-1])
                text = decode_qr_image(raw)
                if not text:
                    return self.send(200, {"ok": False, "code": "NO_QR", "message": "Không đọc được QR trong ảnh"})
            if not text:
                return self.send(400, {"error": "thiếu dữ liệu"})
            r = gate.verify(text).to_dict()
            r["text_len"] = len(text)
            return self.send(200, r)

        if path == "/api/gate/sync":
            changed = gate.load_crl(issuer.crl())
            return self.send(200, {"updated": changed, "crl_ver": gate.crl_version})

        if path == "/api/gate/mode":
            g = "vao" if data.get("gate") == "vao" else "ra"
            gate = make_gate(g)
            return self.send(200, {"gate": gate.gate})

        return self.send(404, {"error": "not found"})


if __name__ == "__main__":
    port = int(os.environ.get("PORT", 8000))
    print(f"Nhà phát hành: {issuer.key.alg}, kid={issuer.key.kid}")
    print(f"Quản trị : http://127.0.0.1:{port}/   (admin / {ADMIN_PASS})")
    print(f"Cổng quét: http://127.0.0.1:{port}/verify")
    ThreadingHTTPServer(("127.0.0.1", port), H).serve_forever()
