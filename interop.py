import json
import sys
import tempfile
import time
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")

from vexe import core
from vexe.issuer import Issuer, wallet_dynamic_qr
from vexe.verifier import OfflineVerifier, GATE_OUT


def make(out: Path):
    tmp = Path(tempfile.mkdtemp(prefix="interop_"))
    iss = Issuer(core.ALG_ES256, data_dir=tmp)
    now = int(time.time())
    luot = iss.issue("XM", "29B1-123.45")
    thang = iss.issue("XM", "29C1-246.80", owner="Nguyễn Văn A", monthly=True)
    revoked = iss.issue("XD", "MARTIN XANH")
    iss.revoke(revoked["tid"], "test")
    data = {
        "now": now,
        "key_qr": core.public_key_qr(iss.key.public),
        "luot": luot["token"],
        "thang_dynamic": wallet_dynamic_qr(thang["tid"], tmp / "wallet", now=now),
        "revoked_token": revoked["token"],
        "crl_qr": core.crl_qr(iss.crl()),
    }
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(data, ensure_ascii=False, indent=1), "utf-8")
    print(f"Đã ghi {out}")


def check(path: Path):
    d = json.loads(path.read_text("utf-8"))
    pub = core.public_from_key_qr(d["key_qr"])
    v = OfflineVerifier({core.key_id(pub): pub}, gate=GATE_OUT)
    ok = True
    for name, expect in (("token", "OK"), ("token", "REPLAY"), ("tampered", "BAD_SIGNATURE")):
        r = v.verify(d[name], now=d["now"])
        good = r.code == expect
        ok &= good
        print(f"  [{'ĐẠT' if good else 'LỖI'}] vé do app ký - {name:<9} -> {r.code} (kỳ vọng {expect}) "
              f"{r.payload.get('ma', '') if r.payload else ''}")
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    {"make": make, "check": check}[sys.argv[1]](Path(sys.argv[2]))
