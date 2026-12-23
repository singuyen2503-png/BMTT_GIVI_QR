from __future__ import annotations

import base64
import hashlib
import json
import os
import secrets
import time
from dataclasses import dataclass, field
from pathlib import Path

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec, ed25519

PREFIX = "VX1"
SLOT_SECONDS = 15
SLOT_TOLERANCE = 1
CLOCK_SKEW = 60

ALG_ED25519 = "Ed25519"
ALG_ES256 = "ES256"


def b64e(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def b64d(text: str) -> bytes:
    pad = "=" * (-len(text) % 4)
    return base64.urlsafe_b64decode(text + pad)


def canonical_json(obj: dict) -> bytes:
    return json.dumps(obj, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode("utf-8")


@dataclass
class SigningKey:
    alg: str
    private: object

    @property
    def public(self):
        return self.private.public_key()

    @property
    def kid(self) -> str:
        return key_id(self.public)

    def sign(self, data: bytes) -> bytes:
        if self.alg == ALG_ED25519:
            return self.private.sign(data)
        if self.alg == ALG_ES256:
            return self.private.sign(data, ec.ECDSA(hashes.SHA256()))
        raise ValueError("thuật toán không hỗ trợ")


def generate_key(alg: str = ALG_ED25519) -> SigningKey:
    if alg == ALG_ED25519:
        return SigningKey(alg, ed25519.Ed25519PrivateKey.generate())
    if alg == ALG_ES256:
        return SigningKey(alg, ec.generate_private_key(ec.SECP256R1()))
    raise ValueError(alg)


def public_bytes(pub) -> bytes:
    return pub.public_bytes(serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)


def key_id(pub) -> str:
    return hashlib.sha256(public_bytes(pub)).hexdigest()[:16]


def alg_of_public(pub) -> str:
    if isinstance(pub, ed25519.Ed25519PublicKey):
        return ALG_ED25519
    if isinstance(pub, ec.EllipticCurvePublicKey) and isinstance(pub.curve, ec.SECP256R1):
        return ALG_ES256
    raise ValueError("khoá công khai không hỗ trợ")


def save_private(key: SigningKey, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    pem = key.private.private_bytes(
        serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()
    )
    path.write_bytes(pem)


def load_private(path: Path) -> SigningKey:
    priv = serialization.load_pem_private_key(path.read_bytes(), password=None)
    alg = alg_of_public(priv.public_key())
    return SigningKey(alg, priv)


def save_public(pub, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(pub.public_bytes(serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo))


def load_public(path: Path):
    return serialization.load_pem_public_key(path.read_bytes())


def verify_sig(pub, sig: bytes, data: bytes) -> bool:
    try:
        if isinstance(pub, ed25519.Ed25519PublicKey):
            pub.verify(sig, data)
        elif isinstance(pub, ec.EllipticCurvePublicKey):
            pub.verify(sig, data, ec.ECDSA(hashes.SHA256()))
        else:
            return False
        return True
    except InvalidSignature:
        return False


def new_ticket_id() -> str:
    return b64e(secrets.token_bytes(12))


KIND_LUOT = "L"
KIND_THANG = "T"
VEHICLES = {"XD": "Xe đạp", "XE": "Xe điện", "XM": "Xe máy"}
PRICE = {"XD": 2000, "XE": 2000, "XM": 5000}
KEY_QR_PREFIX = "VXK1."
CRL_QR_PREFIX = "VXC1."
BLOCK_HOURS = 12
LUOT_MAX_HOURS = 72


def make_payload(*, kind: str, vehicle: str, plate: str, lot: str, kid: str, owner: str = "",
                 valid_from: int | None = None, valid_until: int | None = None,
                 holder_pub=None, tid: str | None = None) -> dict:
    if kind not in (KIND_LUOT, KIND_THANG):
        raise ValueError("loại vé không hợp lệ")
    if vehicle not in VEHICLES:
        raise ValueError("loại xe không hợp lệ")
    now = int(time.time())
    p = {
        "v": 1,
        "tid": tid or new_ticket_id(),
        "kid": kid,
        "k": kind,
        "vt": vehicle,
        "bs": plate,
        "bx": lot,
        "iat": now,
        "nbf": int(valid_from if valid_from is not None else now),
        "exp": int(valid_until if valid_until is not None else now + LUOT_MAX_HOURS * 3600),
    }
    if owner:
        p["nm"] = owner
    if holder_pub is not None:
        p["hpk"] = b64e(holder_point(holder_pub))
    return p


def holder_point(pub) -> bytes:
    if isinstance(pub, ec.EllipticCurvePublicKey):
        return pub.public_bytes(serialization.Encoding.X962, serialization.PublicFormat.UncompressedPoint)
    return pub.public_bytes(serialization.Encoding.Raw, serialization.PublicFormat.Raw)


def holder_public_from_point(raw: bytes):
    if len(raw) == 65:
        return ec.EllipticCurvePublicKey.from_encoded_point(ec.SECP256R1(), raw)
    if len(raw) == 32:
        return ed25519.Ed25519PublicKey.from_public_bytes(raw)
    raise ValueError("khoá thiết bị không hợp lệ")


def holder_sign(priv, data: bytes) -> bytes:
    if isinstance(priv, ec.EllipticCurvePrivateKey):
        return priv.sign(data, ec.ECDSA(hashes.SHA256()))
    return priv.sign(data)


def public_key_qr(pub) -> str:
    return KEY_QR_PREFIX + b64e(public_bytes(pub))


def public_from_key_qr(text: str):
    if not text.startswith(KEY_QR_PREFIX):
        raise ValueError("không phải QR khoá công khai")
    return serialization.load_der_public_key(b64d(text[len(KEY_QR_PREFIX):]))


def crl_qr(crl: dict) -> str:
    return CRL_QR_PREFIX + b64e(canonical_json(crl))


def parking_fee(vehicle: str, t_in: float, t_out: float) -> int:
    import math
    blocks = max(1, math.ceil((t_out - t_in) / (BLOCK_HOURS * 3600)))
    return blocks * PRICE[vehicle]


def sign_ticket(payload: dict, key: SigningKey) -> str:
    if payload.get("kid") != key.kid:
        raise ValueError("kid trong payload không khớp khoá ký")
    body = PREFIX + "." + b64e(canonical_json(payload))
    sig = key.sign(body.encode("ascii"))
    return body + "." + b64e(sig)


def dynamic_message(tid: str, slot: int) -> bytes:
    return f"VX1-DYN|{tid}|{slot}".encode("ascii")


def current_slot(now: float | None = None) -> int:
    return int((now if now is not None else time.time()) // SLOT_SECONDS)


def make_dynamic_qr(static_token: str, holder_priv,
                    now: float | None = None) -> str:
    parts = static_token.split(".")
    payload = json.loads(b64d(parts[1]))
    slot = current_slot(now)
    hsig = holder_sign(holder_priv, dynamic_message(payload["tid"], slot))
    return f"{static_token}.{slot}.{b64e(hsig)}"


def make_crl(revoked: list[str], version: int, key: SigningKey) -> dict:
    body = {"v": 1, "kid": key.kid, "ver": version, "iat": int(time.time()), "revoked": sorted(set(revoked))}
    data = canonical_json(body)
    return {"body": body, "sig": b64e(key.sign(data))}


def verify_crl(crl: dict, trust: dict) -> dict | None:
    body = crl.get("body", {})
    pub = trust.get(body.get("kid"))
    if pub is None:
        return None
    if not verify_sig(pub, b64d(crl.get("sig", "")), canonical_json(body)):
        return None
    return body
