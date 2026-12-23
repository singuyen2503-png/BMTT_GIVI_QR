import argparse
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")

from vexe import core
from vexe.verifier import decode_qr_image

ROOT = Path(__file__).resolve().parent


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("image", nargs="?")
    ap.add_argument("--text")
    ap.add_argument("--public", default=str(ROOT / "data" / "public"))
    a = ap.parse_args()
    text = a.text or (decode_qr_image(a.image) if a.image else None)
    if not text:
        sys.exit("Không đọc được QR")
    pub = core.public_from_key_qr(text.strip())
    kid = core.key_id(pub)
    out = Path(a.public) / f"givi_{kid}.pub.pem"
    core.save_public(pub, out)
    print(f"Đã tin cậy khoá {core.alg_of_public(pub)} kid={kid} -> {out}")


if __name__ == "__main__":
    main()
