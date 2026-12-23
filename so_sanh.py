import base64
import html
import json
import statistics
import sys
import tempfile
import time
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")

from experiments import simulate_photo, tamper_payload
from vexe import core
from vexe.issuer import Issuer, qr_png, wallet_dynamic_qr
from vexe.verifier import GATE_IN, GATE_OUT, OfflineVerifier, decode_qr_image

OUT = Path(__file__).resolve().parent / "results"
FIELDS = ("tid", "k", "vt", "bs", "iat", "nbf", "exp")


def plain_qr(payload: dict) -> str:
    return core.canonical_json({k: payload[k] for k in FIELDS}).decode("utf-8")


def plain_edit(text: str, **changes) -> str:
    data = json.loads(text)
    data.update(changes)
    return core.canonical_json(data).decode("utf-8")


def plain_verify(text: str, now: float) -> str:
    try:
        data = json.loads(text)
        nbf, exp = int(data["nbf"]), int(data["exp"])
        core.parking_fee(data["vt"], data["iat"], now)
    except Exception:
        return "BAD_FORMAT"
    if now + core.CLOCK_SKEW < nbf:
        return "NOT_YET_VALID"
    if now - core.CLOCK_SKEW > exp:
        return "EXPIRED"
    return "OK"


def run(tmp: Path) -> list[dict]:
    iss = Issuer(core.ALG_ES256, data_dir=tmp)
    pub = tmp / "public"
    gate_in = OfflineVerifier.from_files(pub, pub / "crl.json", db_path=tmp / "bai.db", gate=GATE_IN)
    gate_out = OfflineVerifier.from_files(pub, pub / "crl.json", db_path=tmp / "bai.db", gate=GATE_OUT)
    now = time.time()
    rows = []

    def attack(name, plain, signed, at=now, gate=gate_out, photo=False, expect_ok=False):
        images = [qr_png(plain), qr_png(signed)]
        if photo:
            images = [simulate_photo(i) for i in images]
        texts = [decode_qr_image(i) for i in images]
        if texts != [plain, signed]:
            raise RuntimeError(f"không giải mã được ảnh: {name}")
        before = plain_verify(texts[0], at)
        after = gate.verify(texts[1], now=at).code
        rows.append({"no": len(rows) + 1, "case": name, "before": before, "after": after, "valid_ticket": expect_ok,
                     "images": images})

    t = iss.issue("XM", "29B1-123.45")
    attack("Vé thật, lấy xe lần đầu", plain_qr(t["payload"]), t["token"], expect_ok=True)
    attack("Ảnh chụp lại vé, dùng lần hai", plain_qr(t["payload"]), t["token"], at=now + 600, photo=True)

    t = iss.issue("XM", "30F1-678.90")
    p = plain_qr(t["payload"])
    attack("Sửa biển số để lấy xe khác", plain_edit(p, bs="29X9-999.99"),
           tamper_payload(t["token"], bs="29X9-999.99"))
    late = now + 40 * 3600
    attack("Sửa giờ vào để giảm phí", plain_edit(p, iat=int(late - 3600)),
           tamper_payload(t["token"], iat=int(late - 3600)), at=late)

    t = iss.issue("XM", "59T1-111.22", valid_from=int(now - 5 * 86400), valid_until=int(now - 2 * 86400))
    p = plain_qr(t["payload"])
    attack("Vé hết hạn, để nguyên", p, t["token"])
    attack("Vé hết hạn, sửa lại hạn dùng", plain_edit(p, exp=int(now + 86400)),
           tamper_payload(t["token"], exp=int(now + 86400)))

    fake = core.generate_key(core.ALG_ES256)
    payload = core.make_payload(kind="L", vehicle="XM", plate="51H9-888.88", lot="Bãi A", kid=fake.kid)
    attack("Tự tạo vé, ký bằng khoá giả", plain_qr(payload), core.sign_ticket(payload, fake))
    body = core.PREFIX + "." + core.b64e(core.canonical_json({**payload, "kid": iss.key.kid}))
    attack("Tự tạo vé, mạo danh mã khoá của bãi", plain_qr(payload),
           body + "." + core.b64e(fake.sign(body.encode("ascii"))))

    t = iss.issue("XM", "29C1-246.80", owner="Khách A", monthly=True)
    shot = wallet_dynamic_qr(t["tid"], tmp / "wallet", now=now)
    attack("Vé tháng: ảnh chụp màn hình, dùng sau 60 giây", plain_qr(t["payload"]), shot, at=now + 60,
           gate=gate_in, photo=True)

    t = iss.issue("XM", "63B2-468.10")
    iss.revoke(t["tid"], "báo mất")
    gate_out.load_crl(iss.crl())
    attack("Vé đã báo mất, người nhặt được đem dùng", plain_qr(t["payload"]), t["token"])
    return rows


def timing(tmp: Path, n: int = 2000) -> dict:
    iss = Issuer(core.ALG_ES256, data_dir=tmp)
    gate = OfflineVerifier.from_files(tmp / "public", db_path=":memory:")
    tickets = [iss.issue("XM", f"29B1-{i:05d}") for i in range(n)]
    plains = [plain_qr(t["payload"]) for t in tickets]
    now = time.time()
    result = {}
    for name, fn, data in (("before", plain_verify, plains),
                           ("after", lambda q, at: gate.verify(q, now=at).code, [t["token"] for t in tickets])):
        ms = []
        for q in data:
            t0 = time.perf_counter()
            code = fn(q, now)
            ms.append((time.perf_counter() - t0) * 1000)
            if code != "OK":
                raise RuntimeError(code)
        ms.sort()
        result[name] = {"n": n, "mean_ms": statistics.fmean(ms), "median_ms": statistics.median(ms),
                        "p95_ms": ms[int(0.95 * (n - 1))]}
    result["qr_chars"] = {"before": len(plains[0]), "after": len(tickets[0]["token"])}
    return result


def verdict(code: str, valid_ticket: bool) -> tuple[str, str]:
    if code == "OK":
        return ("CHO QUA", "good" if valid_ticket else "bad")
    return ("TỪ CHỐI", "bad" if valid_ticket else "good")


def page(rows: list[dict]) -> str:
    def cell(row, i, key):
        text, css = verdict(row[key], row["valid_ticket"])
        src = base64.b64encode(row["images"][i]).decode()
        return (f'<td class="{css}"><img src="data:image/png;base64,{src}"><b>{text}</b>'
                f'<code>{row[key]}</code></td>')

    body = "".join(f'<tr><th>{r["no"]}. {html.escape(r["case"])}</th>{cell(r, 0, "before")}{cell(r, 1, "after")}</tr>'
                   for r in rows)
    return f"""<!doctype html><html lang="vi"><meta charset="utf-8"><title>So sánh trước và sau khi bảo vệ</title>
<style>body{{font:17px Arial;margin:16px;width:960px}}table{{border-collapse:collapse;width:100%}}
th,td{{border:1px solid #999;padding:6px 10px;text-align:left}}thead th{{background:#eee}}tbody th{{font-weight:400;width:330px}}
td{{white-space:nowrap}}td img{{height:72px;vertical-align:middle;margin-right:14px}}td b{{margin-right:10px}}
.good{{background:#e3f4e5}}.good b{{color:#1b5e20}}.bad{{background:#fbe3e3}}.bad b{{color:#b71c1c}}</style>
<table><thead><tr><th>Kịch bản</th><th>Chưa bảo vệ (QR chứa dữ liệu thường)</th><th>Đã bảo vệ (QR ký số)</th></tr></thead>
<tbody>{body}</tbody></table></html>"""


def main():
    OUT.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as a, \
            tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as b:
        rows = run(Path(a))
        times = timing(Path(b))
    attacks = [r for r in rows if not r["valid_ticket"]]
    summary = {k: sum(r[k] != "OK" for r in attacks) for k in ("before", "after")}
    for r in rows:
        print(f'{r["no"]:>2}. {r["case"]:<48} chưa bảo vệ: {r["before"]:<14} đã bảo vệ: {r["after"]}')
    print(f'\nSố tấn công bị chặn: chưa bảo vệ {summary["before"]}/{len(attacks)}, '
          f'đã bảo vệ {summary["after"]}/{len(attacks)}')
    for k, v in (("Chưa bảo vệ", times["before"]), ("Đã bảo vệ", times["after"])):
        print(f'{k}: trung bình {v["mean_ms"]:.4f} ms, trung vị {v["median_ms"]:.4f} ms, p95 {v["p95_ms"]:.4f} ms')
    print("Độ dài QR:", times["qr_chars"])
    data = {"rows": [{k: v for k, v in r.items() if k != "images"} for r in rows],
            "attacks": len(attacks), "blocked": summary, "timing": times}
    (OUT / "so_sanh.json").write_text(json.dumps(data, ensure_ascii=False, indent=2), "utf-8")
    (OUT / "so_sanh.html").write_text(page(rows), "utf-8")


if __name__ == "__main__":
    main()
