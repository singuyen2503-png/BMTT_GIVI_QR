import argparse
import json
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")

from vexe.verifier import OfflineVerifier, decode_qr_image

ROOT = Path(__file__).resolve().parent


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("image", nargs="?")
    ap.add_argument("--text")
    ap.add_argument("--public", default=str(ROOT / "data" / "public"))
    ap.add_argument("--db", default=str(ROOT / "data" / "verifier" / "gate.db"))
    ap.add_argument("--gate", choices=["vao", "ra"], default="ra", help="máy đặt ở cổng vào hay cổng ra")
    ap.add_argument("--device", default="cong-01")
    ap.add_argument("--log", action="store_true", help="in nhật ký ra/vào")
    a = ap.parse_args()

    Path(a.db).parent.mkdir(parents=True, exist_ok=True)
    pub = Path(a.public)
    v = OfflineVerifier.from_files(pub, pub / "crl.json", db_path=a.db, device=a.device, gate=a.gate)
    print(f"[cổng {a.gate}] {len(v.trust)} khoá tin cậy: {', '.join(v.trust)} | CRL phiên bản {v.crl_version}, "
          f"{len(v.revoked)} vé thu hồi")

    if a.log:
        for r in v.logs():
            print(r)
        return
    text = a.text or (decode_qr_image(a.image) if a.image else None)
    if not text:
        print("Không đọc được QR")
        sys.exit(2)
    r = v.verify(text)
    print(json.dumps(r.to_dict(), ensure_ascii=False, indent=2))
    sys.exit(0 if r.ok else 1)


if __name__ == "__main__":
    main()
