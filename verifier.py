from __future__ import annotations

import json
import sqlite3
import time
from dataclasses import dataclass, field
from pathlib import Path

from . import core

GATE_IN = "vao"
GATE_OUT = "ra"

OK = "OK"
BAD_FORMAT = "BAD_FORMAT"
UNKNOWN_KEY = "UNKNOWN_KEY"
BAD_SIGNATURE = "BAD_SIGNATURE"
NOT_YET_VALID = "NOT_YET_VALID"
EXPIRED = "EXPIRED"
REVOKED = "REVOKED"
REPLAY = "REPLAY"
WRONG_GATE = "WRONG_GATE"
DYNAMIC_REQUIRED = "DYNAMIC_REQUIRED"
BAD_HOLDER_SIG = "BAD_HOLDER_SIG"
STALE_QR = "STALE_QR"

MESSAGES_VI = {
    OK: "Hợp lệ",
    BAD_FORMAT: "Sai định dạng QR",
    UNKNOWN_KEY: "Khoá ký không được tin cậy",
    BAD_SIGNATURE: "Chữ ký không hợp lệ (dữ liệu bị sửa hoặc khoá giả)",
    NOT_YET_VALID: "Vé chưa đến thời gian hiệu lực",
    EXPIRED: "Vé đã hết hạn",
    REVOKED: "Vé đã bị thu hồi / báo mất",
    REPLAY: "Vé đã được sử dụng (dùng lại)",
    WRONG_GATE: "Vé lượt chỉ dùng ở cổng ra",
    DYNAMIC_REQUIRED: "Vé tháng: phải xuất trình QR động trên ứng dụng",
    BAD_HOLDER_SIG: "Chữ ký thiết bị chủ xe không hợp lệ",
    STALE_QR: "QR động đã cũ (nghi chụp lại)",
}


@dataclass
class Result:
    code: str
    payload: dict | None = None
    elapsed_ms: float = 0.0
    detail: str = ""
    extra: dict = field(default_factory=dict)

    @property
    def ok(self) -> bool:
        return self.code == OK

    @property
    def message(self) -> str:
        return MESSAGES_VI.get(self.code, self.code)

    def to_dict(self) -> dict:
        return {"ok": self.ok, "code": self.code, "message": self.message, "payload": self.payload,
                "elapsed_ms": round(self.elapsed_ms, 4), "detail": self.detail, "extra": self.extra}


class OfflineVerifier:
    def __init__(self, trust: dict, db_path: str | Path = ":memory:", device: str = "cong-01",
                 gate: str = GATE_OUT):
        self.trust = dict(trust)
        self.device = device
        self.gate = gate
        self.crls: dict[str, tuple[int, set[str]]] = {}
        self.db = sqlite3.connect(str(db_path), check_same_thread=False)
        self.db.executescript(
            """
            CREATE TABLE IF NOT EXISTS used (tid TEXT PRIMARY KEY, at INTEGER, device TEXT);
            CREATE TABLE IF NOT EXISTS used_slot (tid TEXT, slot INTEGER, PRIMARY KEY (tid, slot));
            CREATE TABLE IF NOT EXISTS state (tid TEXT PRIMARY KEY, inside INTEGER, at INTEGER);
            CREATE TABLE IF NOT EXISTS log (at INTEGER, gate TEXT, tid TEXT, kind TEXT, vehicle TEXT,
                                            plate TEXT, owner TEXT, fee INTEGER, device TEXT);
            CREATE TABLE IF NOT EXISTS crl (kid TEXT PRIMARY KEY, ver INTEGER, revoked TEXT);
            """
        )
        for kid, ver, revoked in self.db.execute("SELECT kid, ver, revoked FROM crl"):
            self.crls[kid] = (ver, set(json.loads(revoked)))

    @property
    def crl_version(self) -> int:
        return max((ver for ver, _ in self.crls.values()), default=-1)

    @property
    def revoked(self) -> set[str]:
        return set().union(*(r for _, r in self.crls.values()))

    @classmethod
    def from_files(cls, pub_dir: Path, crl_path: Path | None = None, **kw) -> "OfflineVerifier":
        trust = {}
        for p in sorted(Path(pub_dir).glob("*.pub.pem")):
            pub = core.load_public(p)
            trust[core.key_id(pub)] = pub
        v = cls(trust, **kw)
        if crl_path and Path(crl_path).exists():
            v.load_crl(json.loads(Path(crl_path).read_text("utf-8")))
        return v

    def load_crl(self, crl: dict) -> bool:
        body = core.verify_crl(crl, self.trust)
        if body is None:
            return False
        kid, ver = body["kid"], body["ver"]
        if ver <= self.crls.get(kid, (-1, None))[0]:
            return False
        self.crls[kid] = (ver, set(body["revoked"]))
        with self.db:
            self.db.execute("INSERT INTO crl VALUES (?,?,?) ON CONFLICT(kid) DO UPDATE SET ver=excluded.ver, "
                            "revoked=excluded.revoked WHERE excluded.ver > crl.ver",
                            (kid, ver, json.dumps(body["revoked"])))
        return True

    def verify(self, qr_text: str, now: float | None = None, commit: bool = True) -> Result:
        t0 = time.perf_counter()
        r = self._verify((qr_text or "").strip(), now if now is not None else time.time(), commit)
        r.elapsed_ms = (time.perf_counter() - t0) * 1000
        return r

    def _verify(self, text: str, now: float, commit: bool) -> Result:
        parts = text.split(".")
        if len(parts) not in (3, 5) or parts[0] != core.PREFIX:
            return Result(BAD_FORMAT)
        try:
            payload = json.loads(core.b64d(parts[1]))
            sig = core.b64d(parts[2])
            if not isinstance(payload, dict):
                raise ValueError
            tid, kid = payload["tid"], payload["kid"]
            nbf, exp = int(payload["nbf"]), int(payload["exp"])
        except Exception:
            return Result(BAD_FORMAT)

        pub = self.trust.get(kid)
        if pub is None:
            return Result(UNKNOWN_KEY)
        signed = (parts[0] + "." + parts[1]).encode("ascii")
        if not core.verify_sig(pub, sig, signed):
            return Result(BAD_SIGNATURE)

        if now + core.CLOCK_SKEW < nbf:
            return Result(NOT_YET_VALID, payload)
        if now - core.CLOCK_SKEW > exp:
            return Result(EXPIRED, payload)

        if kid in self.crls and tid in self.crls[kid][1]:
            return Result(REVOKED, payload)

        if "hpk" in payload:
            if len(parts) != 5:
                return Result(DYNAMIC_REQUIRED, payload)
            try:
                slot = int(parts[3])
                hpk = core.holder_public_from_point(core.b64d(payload["hpk"]))
                hsig = core.b64d(parts[4])
            except Exception:
                return Result(BAD_FORMAT, payload)
            if not core.verify_sig(hpk, hsig, core.dynamic_message(tid, slot)):
                return Result(BAD_HOLDER_SIG, payload)
            if abs(core.current_slot(now) - slot) > core.SLOT_TOLERANCE:
                return Result(STALE_QR, payload, detail=f"slot={slot} now={core.current_slot(now)}")
            return self._monthly_pass(payload, slot, now, commit)

        if len(parts) != 3:
            return Result(BAD_FORMAT, payload)
        if self.gate != GATE_OUT:
            return Result(WRONG_GATE, payload)
        return self._exit_once(payload, now, commit)

    def _log(self, now, payload, fee=0):
        self.db.execute("INSERT INTO log VALUES (?,?,?,?,?,?,?,?,?)",
                        (int(now), self.gate, payload["tid"], payload.get("k", ""), payload.get("vt", ""),
                         payload.get("bs", ""), payload.get("nm", ""), fee, self.device))

    def _exit_once(self, payload: dict, now: float, commit: bool) -> Result:
        tid = payload["tid"]
        row = self.db.execute("SELECT at, device FROM used WHERE tid=?", (tid,)).fetchone()
        if row:
            return Result(REPLAY, payload,
                          detail=f"xe đã được lấy lúc {time.strftime('%H:%M:%S %d/%m', time.localtime(row[0]))} tại {row[1]}")
        fee = 0 if "gia" in payload else core.parking_fee(payload["vt"], payload["iat"], now)
        if commit:
            with self.db:
                self.db.execute("INSERT INTO used VALUES (?,?,?)", (tid, int(now), self.device))
                self._log(now, payload, fee)
        return Result(OK, payload, extra={"fee": fee, "hours": round((now - payload["iat"]) / 3600, 2)})

    def _monthly_pass(self, payload: dict, slot: int, now: float, commit: bool) -> Result:
        tid = payload["tid"]
        if self.db.execute("SELECT 1 FROM used_slot WHERE tid=? AND slot=?", (tid, slot)).fetchone():
            return Result(REPLAY, payload, detail="khung QR này đã được quét")
        row = self.db.execute("SELECT inside FROM state WHERE tid=?", (tid,)).fetchone()
        inside = bool(row and row[0])
        if self.gate == GATE_IN and inside:
            return Result(REPLAY, payload, detail="xe của vé này đang ở trong bãi")
        if self.gate == GATE_OUT and not inside:
            return Result(REPLAY, payload, detail="vé này chưa có lượt vào (hoặc xe đã ra)")
        if commit:
            with self.db:
                self.db.execute("INSERT INTO used_slot VALUES (?,?)", (tid, slot))
                self.db.execute("INSERT OR REPLACE INTO state VALUES (?,?,?)",
                                (tid, 1 if self.gate == GATE_IN else 0, int(now)))
                self._log(now, payload)
        return Result(OK, payload, extra={"fee": 0})

    def logs(self, limit: int = 50) -> list[dict]:
        cols = ("at", "gate", "tid", "kind", "vehicle", "plate", "owner", "fee", "device")
        rows = self.db.execute(f"SELECT {', '.join(cols)} FROM log ORDER BY rowid DESC LIMIT ?", (limit,)).fetchall()
        return [dict(zip(cols, r)) for r in rows]


def decode_qr_image(path_or_bytes) -> str | None:
    import cv2
    import numpy as np
    if isinstance(path_or_bytes, (bytes, bytearray)):
        img = cv2.imdecode(np.frombuffer(path_or_bytes, np.uint8), cv2.IMREAD_COLOR)
    else:
        img = cv2.imdecode(np.fromfile(str(path_or_bytes), np.uint8), cv2.IMREAD_COLOR)
    if img is None:
        return None
    gray = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
    for det in (cv2.QRCodeDetector(), cv2.QRCodeDetectorAruco()):
        for im in (img, cv2.resize(gray, None, fx=2, fy=2, interpolation=cv2.INTER_CUBIC)):
            try:
                text, _, _ = det.detectAndDecode(im)
            except cv2.error:
                text = ""
            if text:
                return text
    return None
