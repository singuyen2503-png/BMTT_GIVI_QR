from __future__ import annotations

import io
import json
import sqlite3
import time
from pathlib import Path

import qrcode
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec

from . import core

ROOT = Path(__file__).resolve().parent.parent
DATA = ROOT / "data"
ISSUER_DIR = DATA / "issuer"
PUBLIC_DIR = DATA / "public"
WALLET_DIR = DATA / "wallet"
VERIFIER_DIR = DATA / "verifier"


class Issuer:
    def __init__(self, alg: str = core.ALG_ES256, data_dir: Path = DATA):
        self.issuer_dir = data_dir / "issuer"
        self.public_dir = data_dir / "public"
        self.wallet_dir = data_dir / "wallet"
        for d in (self.issuer_dir, self.public_dir, self.wallet_dir):
            d.mkdir(parents=True, exist_ok=True)
        key_path = self.issuer_dir / f"issuer_{alg}.key.pem"
        if key_path.exists():
            self.key = core.load_private(key_path)
        else:
            self.key = core.generate_key(alg)
            core.save_private(self.key, key_path)
        core.save_public(self.key.public, self.public_dir / f"issuer_{alg}.pub.pem")

        self.db = sqlite3.connect(str(self.issuer_dir / "issuer.db"), check_same_thread=False)
        self.db.executescript(
            """
            CREATE TABLE IF NOT EXISTS tickets (
                tid TEXT PRIMARY KEY, kind TEXT, vehicle TEXT, plate TEXT, owner TEXT, lot TEXT,
                nbf INTEGER, exp INTEGER, iat INTEGER, token TEXT,
                revoked INTEGER DEFAULT 0, revoked_at INTEGER, reason TEXT);
            CREATE TABLE IF NOT EXISTS meta (k TEXT PRIMARY KEY, v TEXT);
            """
        )
        if not (self.public_dir / "crl.json").exists():
            self.publish_crl()

    def issue(self, vehicle: str, plate: str, lot: str = "Bãi A", owner: str = "",
              monthly: bool = False, valid_from: int | None = None, valid_until: int | None = None) -> dict:
        holder_priv = ec.generate_private_key(ec.SECP256R1()) if monthly else None
        if monthly and valid_until is None:
            valid_until = int((valid_from or time.time()) + 30 * 86400)
        payload = core.make_payload(
            kind=core.KIND_THANG if monthly else core.KIND_LUOT, vehicle=vehicle, plate=plate, lot=lot,
            owner=owner, valid_from=valid_from, valid_until=valid_until,
            holder_pub=holder_priv.public_key() if holder_priv else None, kid=self.key.kid,
        )
        token = core.sign_ticket(payload, self.key)
        with self.db:
            self.db.execute(
                "INSERT INTO tickets (tid, kind, vehicle, plate, owner, lot, nbf, exp, iat, token) VALUES (?,?,?,?,?,?,?,?,?,?)",
                (payload["tid"], payload["k"], vehicle, plate, owner, lot,
                 payload["nbf"], payload["exp"], payload["iat"], token))
        if holder_priv:
            (self.wallet_dir / f"{payload['tid']}.json").write_text(json.dumps({
                "token": token,
                "holder_key": holder_priv.private_bytes(
                    serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                    serialization.NoEncryption()).decode(),
            }), "utf-8")
        return {"tid": payload["tid"], "token": token, "payload": payload}

    def revoke(self, tid: str, reason: str = "") -> bool:
        with self.db:
            cur = self.db.execute("UPDATE tickets SET revoked=1, revoked_at=?, reason=? WHERE tid=? AND revoked=0",
                                  (int(time.time()), reason, tid))
        if cur.rowcount:
            self.publish_crl()
        return bool(cur.rowcount)

    def publish_crl(self) -> dict:
        row = self.db.execute("SELECT v FROM meta WHERE k='crl_ver'").fetchone()
        ver = int(row[0]) + 1 if row else 1
        now = int(time.time())
        revoked = [r[0] for r in self.db.execute(
            "SELECT tid FROM tickets WHERE revoked=1 AND exp >= ?", (now - core.CLOCK_SKEW,))]
        crl = core.make_crl(revoked, ver, self.key)
        with self.db:
            self.db.execute("INSERT OR REPLACE INTO meta VALUES ('crl_ver', ?)", (str(ver),))
        (self.public_dir / "crl.json").write_text(json.dumps(crl, ensure_ascii=False, indent=1), "utf-8")
        return crl

    def crl(self) -> dict:
        return json.loads((self.public_dir / "crl.json").read_text("utf-8"))

    def list_tickets(self) -> list[dict]:
        cols = ("tid", "kind", "vehicle", "plate", "owner", "lot", "nbf", "exp", "iat", "revoked", "revoked_at", "reason")
        rows = self.db.execute(f"SELECT {', '.join(cols)} FROM tickets ORDER BY iat DESC").fetchall()
        return [dict(zip(cols, r)) for r in rows]

    def get(self, tid: str) -> dict | None:
        r = self.db.execute("SELECT token, kind FROM tickets WHERE tid=?", (tid,)).fetchone()
        return {"token": r[0], "kind": r[1]} if r else None


def wallet_dynamic_qr(tid: str, wallet_dir: Path = WALLET_DIR, now: float | None = None) -> str | None:
    p = wallet_dir / f"{tid}.json"
    if not p.exists():
        return None
    w = json.loads(p.read_text("utf-8"))
    priv = serialization.load_pem_private_key(w["holder_key"].encode(), password=None)
    return core.make_dynamic_qr(w["token"], priv, now)


def qr_png(text: str, box: int = 6) -> bytes:
    qr = qrcode.QRCode(error_correction=qrcode.constants.ERROR_CORRECT_M, box_size=box, border=3)
    qr.add_data(text)
    qr.make(fit=True)
    buf = io.BytesIO()
    qr.make_image(fill_color="black", back_color="white").save(buf, format="PNG")
    return buf.getvalue()
