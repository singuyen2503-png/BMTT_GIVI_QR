import argparse
import json
import platform
import shutil
import statistics
import sys
import tempfile
import time
from pathlib import Path

import cv2
import numpy as np
from cryptography.hazmat.primitives.asymmetric import ec

sys.stdout.reconfigure(encoding="utf-8")

from vexe import core
from vexe.issuer import Issuer, qr_png, wallet_dynamic_qr
from vexe.verifier import OfflineVerifier, decode_qr_image, GATE_IN, GATE_OUT
from vexe import verifier as V

ROOT = Path(__file__).resolve().parent
OUT = ROOT / "results"
SAMPLES = OUT / "samples"


def png_to_img(png: bytes):
    return cv2.imdecode(np.frombuffer(png, np.uint8), cv2.IMREAD_COLOR)


def simulate_photo(png: bytes, seed=1) -> bytes:
    rng = np.random.default_rng(seed)
    img = png_to_img(png)
    img = cv2.copyMakeBorder(img, 60, 60, 60, 60, cv2.BORDER_CONSTANT, value=(235, 235, 235))
    h, w = img.shape[:2]
    src = np.float32([[0, 0], [w, 0], [w, h], [0, h]])
    j = 0.05 * w
    dst = np.float32([[rng.uniform(0, j), rng.uniform(0, j)], [w - rng.uniform(0, j), rng.uniform(0, j)],
                      [w - rng.uniform(0, j), h - rng.uniform(0, j)], [rng.uniform(0, j), h - rng.uniform(0, j)]])
    img = cv2.warpPerspective(img, cv2.getPerspectiveTransform(src, dst), (w, h), borderValue=(200, 200, 200))
    img = cv2.GaussianBlur(img, (3, 3), 0.8)
    img = np.clip(img.astype(np.int16) + rng.normal(0, 8, img.shape), 0, 255).astype(np.uint8)
    img = (img * 0.85 + 20).astype(np.uint8)
    ok, jpg = cv2.imencode(".jpg", img, [cv2.IMWRITE_JPEG_QUALITY, 60])
    return jpg.tobytes()


def tamper_payload(token: str, **changes) -> str:
    parts = token.split(".")
    p = json.loads(core.b64d(parts[1]))
    p.update(changes)
    parts[1] = core.b64e(core.canonical_json(p))
    return ".".join(parts)


def flip_sig_bit(token: str) -> str:
    parts = token.split(".")
    s = bytearray(core.b64d(parts[2]))
    s[5] ^= 0x01
    parts[2] = core.b64e(bytes(s))
    return ".".join(parts)


def stats(xs):
    xs = sorted(xs)
    return {"n": len(xs), "mean_ms": statistics.fmean(xs), "median_ms": statistics.median(xs),
            "p95_ms": xs[int(0.95 * (len(xs) - 1))], "p99_ms": xs[int(0.99 * (len(xs) - 1))],
            "min_ms": xs[0], "max_ms": xs[-1]}


def security_tests(tmp: Path):
    SAMPLES.mkdir(parents=True, exist_ok=True)
    for f in SAMPLES.glob("*"):
        f.unlink()
    iss = Issuer(core.ALG_ED25519, data_dir=tmp)
    pub = tmp / "public"
    g_in = OfflineVerifier.from_files(pub, pub / "crl.json", db_path=tmp / "bai_a.db", device="cong-vao", gate=GATE_IN)
    g_out = OfflineVerifier.from_files(pub, pub / "crl.json", db_path=tmp / "bai_a.db", device="cong-ra", gate=GATE_OUT)
    now = time.time()
    cases = []

    def record(group, name, expect, got, ms=0.0, note=""):
        passed = expect == got
        cases.append({"group": group, "case": name, "expected": expect, "got": got, "pass": passed,
                      "ms": round(ms, 4), "note": note})
        print(f"  [{'ĐẠT' if passed else 'LỖI'}] {group:<22} {name:<62} -> {got} {note}")

    def check(group, name, qr_text, expect, verifier=g_out, at=None):
        r = verifier.verify(qr_text, now=at)
        note = f"(phí {r.extra['fee']:,}đ)".replace(",", ".") if r.ok and r.extra.get("fee") else ""
        record(group, name, expect, r.code, r.elapsed_ms, note)
        return r

    def crl_case(group, name, crl):
        ok = g_out.load_crl(crl)
        record(group, name, "rejected", "accepted" if ok else "rejected")

    print("\n=== Kịch bản an ninh ===")
    t1 = iss.issue("XM", "29B1-123.45")
    png = qr_png(t1["token"])
    (SAMPLES / "1_ve_luot_hop_le.png").write_bytes(png)
    check("0. Đối chứng", "Vé lượt xe máy hợp lệ, lấy xe sau 3 giờ (quét ảnh QR)", decode_qr_image(png), V.OK,
          at=now + 3 * 3600)

    t2 = iss.issue("XM", "30F1-678.90")
    forged_plate = tamper_payload(t2["token"], bs="29X9-999.99")
    (SAMPLES / "2_qr_bi_sua_bien_so.png").write_bytes(qr_png(forged_plate))
    check("1. QR bị sửa", "Đổi biển số để lấy xe khác (giữ chữ ký cũ), quét từ ảnh",
          decode_qr_image(SAMPLES / "2_qr_bi_sua_bien_so.png"), V.BAD_SIGNATURE)
    check("1. QR bị sửa", "Đổi loại xe máy -> xe đạp để trả phí rẻ hơn", tamper_payload(t2["token"], vt="XD"),
          V.BAD_SIGNATURE)
    check("1. QR bị sửa", "Sửa giờ vào (iat) muộn hơn để giảm phí gửi qua đêm",
          tamper_payload(t2["token"], iat=int(now + 10 * 3600)), V.BAD_SIGNATURE)
    check("1. QR bị sửa", "Kéo dài hạn exp thêm 30 ngày", tamper_payload(t2["token"], exp=int(now + 30 * 86400)),
          V.BAD_SIGNATURE)
    check("1. QR bị sửa", "Đổi mã vé tid (né danh sách đã dùng / thu hồi)",
          tamper_payload(t2["token"], tid=core.new_ticket_id()), V.BAD_SIGNATURE)
    check("1. QR bị sửa", "Đổi vé lượt thành vé tháng (k: L -> T)", tamper_payload(t2["token"], k="T"),
          V.BAD_SIGNATURE)
    check("1. QR bị sửa", "Lật 1 bit trong chữ ký", flip_sig_bit(t2["token"]), V.BAD_SIGNATURE)
    check("1. QR bị sửa", "Cắt cụt chuỗi QR", t2["token"][:-10], V.BAD_SIGNATURE)
    check("1. QR bị sửa", "Chuỗi rác / sai tiền tố", "XYZ." + t2["token"][4:], V.BAD_FORMAT)

    t3 = iss.issue("XD", "MARTIN XANH")
    png3 = qr_png(t3["token"])
    photo = simulate_photo(png3)
    (SAMPLES / "3_anh_chup_lai_ve_luot.jpg").write_bytes(photo)
    check("2. Chụp lại dùng lại", "Lần 1: chủ xe đạp lấy xe bằng vé giấy", t3["token"], V.OK, at=now + 600)
    photo_text = decode_qr_image(photo)
    record("2. Chụp lại dùng lại", "Ảnh chụp lại vé vẫn giải mã được (đúng nội dung)", "decoded",
           "decoded" if photo_text == t3["token"] else "fail")
    check("2. Chụp lại dùng lại", "Lần 2: kẻ gian dùng ảnh chụp vé để lấy xe lần nữa", photo_text or "", V.REPLAY,
          at=now + 900)
    t3b = iss.issue("XM", "29B1-555.55")
    check("2. Chụp lại dùng lại", "Vé lượt đưa vào máy ở cổng vào", t3b["token"], V.WRONG_GATE, g_in)

    tm = iss.issue("XM", "29C1-246.80", owner="Phạm Thị D", monthly=True)
    check("2. Chụp lại dùng lại", "Vé tháng: xuất trình phần tĩnh (không có chữ ký thiết bị)", tm["token"],
          V.DYNAMIC_REQUIRED, g_in)
    q_in = wallet_dynamic_qr(tm["tid"], tmp / "wallet", now=now)
    (SAMPLES / "4_ve_thang_qr_dong.png").write_bytes(qr_png(q_in))
    check("2. Chụp lại dùng lại", "Vé tháng: vào bãi bằng QR động", q_in, V.OK, g_in, at=now)
    check("2. Chụp lại dùng lại", "Vé tháng: quét lại cùng khung QR ngay lập tức", q_in, V.REPLAY, g_in, at=now + 1)
    q_in2 = wallet_dynamic_qr(tm["tid"], tmp / "wallet", now=now + 40)
    check("2. Chụp lại dùng lại", "Vé tháng: QR mới nhưng xe đang trong bãi (cho xe thứ 2 vào)", q_in2, V.REPLAY,
          g_in, at=now + 40)
    check("2. Chụp lại dùng lại", "Vé tháng: ảnh chụp màn hình dùng ở cổng ra sau 60 s", q_in, V.STALE_QR, g_out,
          at=now + 60)
    thief = ec.generate_private_key(ec.SECP256R1())
    check("2. Chụp lại dùng lại", "Vé tháng: kẻ gian tự ký khung mới bằng khoá điện thoại khác",
          core.make_dynamic_qr(tm["token"], thief, now=now + 120), V.BAD_HOLDER_SIG, g_out, at=now + 120)
    q_out = wallet_dynamic_qr(tm["tid"], tmp / "wallet", now=now + 3600)
    check("2. Chụp lại dùng lại", "Vé tháng: chủ xe lấy xe bằng QR mới (cổng ra)", q_out, V.OK, g_out, at=now + 3600)
    q_out2 = wallet_dynamic_qr(tm["tid"], tmp / "wallet", now=now + 3700)
    check("2. Chụp lại dùng lại", "Vé tháng: ra lần 2 khi xe đã ra (QR hợp lệ, mới)", q_out2, V.REPLAY, g_out,
          at=now + 3700)
    q_in3 = wallet_dynamic_qr(tm["tid"], tmp / "wallet", now=now + 7200)
    check("2. Chụp lại dùng lại", "Vé tháng: hôm sau vào bãi lại bình thường", q_in3, V.OK, g_in, at=now + 7200)

    t4 = iss.issue("XM", "29D1-111.11", valid_from=int(now - 4 * 86400), valid_until=int(now - 86400))
    (SAMPLES / "5_ve_het_han.png").write_bytes(qr_png(t4["token"]))
    check("3. Hết hạn", "Vé lượt đã hết hạn từ hôm qua", t4["token"], V.EXPIRED)
    t5 = iss.issue("XD", "ASAMA DO")
    check("3. Hết hạn", f"Vé lượt bỏ quên quá {core.LUOT_MAX_HOURS} giờ", t5["token"], V.EXPIRED,
          at=t5["payload"]["exp"] + 120)
    tm2 = iss.issue("XM", "29E1-222.22", owner="Lê Văn E", monthly=True, valid_until=int(now + 30 * 86400))
    check("3. Hết hạn", "Vé tháng đã qua 30 ngày", wallet_dynamic_qr(tm2["tid"], tmp / "wallet", now=now + 31 * 86400),
          V.EXPIRED, g_in, at=now + 31 * 86400)
    tm3 = iss.issue("XM", "29E1-333.33", owner="Lê Văn F", monthly=True, valid_from=int(now + 5 * 86400))
    check("3. Hết hạn", "Vé tháng chưa tới ngày bắt đầu (nbf)", wallet_dynamic_qr(tm3["tid"], tmp / "wallet"),
          V.NOT_YET_VALID, g_in)

    t7 = iss.issue("XM", "29G1-777.77")
    fake = core.generate_key(core.ALG_ED25519)
    p_fake = dict(t7["payload"], tid=core.new_ticket_id(), kid=fake.kid, bs="29G1-888.88")
    forged1 = core.sign_ticket(p_fake, fake)
    (SAMPLES / "6_ky_khoa_gia.png").write_bytes(qr_png(forged1))
    check("4. Khoá giả", "Ed25519 khoá giả, kid của kẻ giả", forged1, V.UNKNOWN_KEY)
    p_fake2 = dict(p_fake, kid=iss.key.kid)
    body = core.PREFIX + "." + core.b64e(core.canonical_json(p_fake2))
    check("4. Khoá giả", "Ed25519 khoá giả, mạo danh kid của bãi xe",
          body + "." + core.b64e(fake.sign(body.encode())), V.BAD_SIGNATURE)
    fake_ec = core.generate_key(core.ALG_ES256)
    check("4. Khoá giả", "ECDSA P-256 khoá giả, mạo danh kid (nhầm lẫn thuật toán)",
          body + "." + core.b64e(fake_ec.sign(body.encode())), V.BAD_SIGNATURE)
    check("4. Khoá giả", "Chữ ký toàn số 0", body + "." + core.b64e(bytes(64)), V.BAD_SIGNATURE)
    p_fake3 = core.make_payload(kind="T", vehicle="XM", plate="29Z9-000.00", lot="Bãi A", owner="Kẻ Gian",
                                kid=fake.kid, holder_pub=thief.public_key())
    p_fake3["kid"] = iss.key.kid
    b3 = core.PREFIX + "." + core.b64e(core.canonical_json(p_fake3))
    check("4. Khoá giả", "Tự tạo vé tháng giả (ký khoá giả, mạo danh kid)",
          core.make_dynamic_qr(b3 + "." + core.b64e(fake.sign(b3.encode())), thief), V.BAD_SIGNATURE, g_in)
    fake_crl = core.make_crl([], 999, fake)
    fake_crl["body"]["kid"] = iss.key.kid
    crl_case("4. Khoá giả", "CRL giả (xoá danh sách thu hồi) ký bằng khoá giả", fake_crl)

    t8 = iss.issue("XM", "29H1-808.08")
    old_crl = iss.crl()
    iss.revoke(t8["tid"], "Khách báo mất vé")
    g_out.load_crl(iss.crl()); g_in.load_crl(iss.crl())
    check("5. Thu hồi", "Vé lượt đã báo mất: người nhặt được vé đem ra lấy xe", t8["token"], V.REVOKED)
    crl_case("5. Thu hồi", "Tua lại CRL cũ (phiên bản thấp hơn)", old_crl)
    check("5. Thu hồi", "Vé vẫn bị từ chối sau khi thử tua CRL", t8["token"], V.REVOKED)
    tmr = iss.issue("XM", "29K1-909.09", owner="Đỗ Văn K", monthly=True)
    iss.revoke(tmr["tid"], "Huỷ vé tháng / mất điện thoại")
    g_out.load_crl(iss.crl()); g_in.load_crl(iss.crl())
    check("5. Thu hồi", "Vé tháng đã huỷ", wallet_dynamic_qr(tmr["tid"], tmp / "wallet"), V.REVOKED, g_in)

    info = {"token_len_static": len(t1["token"]), "token_len_dynamic": len(q_in)}
    return cases, info


def benchmark(tmp: Path, n: int):
    print(f"\n=== Đo thời gian xác minh (n = {n}) ===")
    res = {}
    for alg in (core.ALG_ED25519, core.ALG_ES256):
        d = tmp / f"bench_{alg}"
        iss = Issuer(alg, data_dir=d)
        pub = d / "public"
        for i in range(1000):
            iss.db.execute("INSERT INTO tickets (tid, kind, exp, revoked) VALUES (?, 'L', ?, 1)",
                           (core.new_ticket_id(), int(time.time() + 86400)))
        iss.db.commit()
        iss.publish_crl()
        gate = OfflineVerifier.from_files(pub, pub / "crl.json", db_path=":memory:", gate=GATE_OUT)
        tickets = [iss.issue("XM", f"29B1-{i:03d}.00")["token"] for i in range(n)]

        t_sign = []
        for _ in range(min(n, 1000)):
            p = core.make_payload(kind="L", vehicle="XM", plate="29B1-000.00", lot="Bãi A", kid=iss.key.kid)
            t0 = time.perf_counter(); core.sign_ticket(p, iss.key); t_sign.append((time.perf_counter() - t0) * 1000)

        for tok in tickets[:50]:
            gate.verify(tok, commit=False)
        crypto_only = [gate.verify(tok, commit=False).elapsed_ms for tok in tickets]
        full = []
        for tok in tickets:
            r = gate.verify(tok)
            assert r.ok, r.code
            full.append(r.elapsed_ms)
        reject = [gate.verify(tok).elapsed_ms for tok in tickets]
        res[alg] = {"sign": stats(t_sign), "verify_no_db": stats(crypto_only),
                    "verify_with_antireplay": stats(full), "reject_replay": stats(reject),
                    "token_len": len(tickets[0])}

    d = tmp / "bench_dyn"
    iss = Issuer(core.ALG_ED25519, data_dir=d)
    gate = OfflineVerifier.from_files(d / "public", d / "public" / "crl.json", db_path=":memory:", gate=GATE_IN)
    m = min(n, 2000)
    tids = [iss.issue("XM", f"29C1-{i:03d}.00", owner="Bench", monthly=True)["tid"] for i in range(m)]
    t_dyn = []
    for tid in tids:
        q = wallet_dynamic_qr(tid, d / "wallet")
        r = gate.verify(q)
        assert r.ok, r.code
        t_dyn.append(r.elapsed_ms)
    res["ve_thang_dong"] = {"verify_with_antireplay": stats(t_dyn), "token_len": len(q)}

    bi = Issuer(core.ALG_ED25519, data_dir=tmp / "bench_img")
    tok = bi.issue("XM", "29B1-123.45")["token"]
    imgs = {"anh_png_goc": qr_png(tok), "anh_chup_lai": simulate_photo(qr_png(tok))}
    bgate = OfflineVerifier.from_files(tmp / "bench_img" / "public", db_path=":memory:")
    for name, raw in imgs.items():
        ts, te = [], []
        for _ in range(100):
            t0 = time.perf_counter(); txt = decode_qr_image(raw); t1 = time.perf_counter()
            assert txt == tok, name
            bgate.verify(txt, commit=False); t2 = time.perf_counter()
            ts.append((t1 - t0) * 1000); te.append((t2 - t0) * 1000)
        res[f"qr_decode_{name}"] = stats(ts)
        res[f"end_to_end_{name}"] = stats(te)

    for k, v in res.items():
        for kk, s in v.items():
            if isinstance(s, dict):
                print(f"  {k:<22} {kk:<24} mean {s['mean_ms']:.4f} ms | median {s['median_ms']:.4f} | p95 {s['p95_ms']:.4f}")
            elif kk == "token_len":
                print(f"  {k:<22} {'độ dài chuỗi QR':<24} {s} ký tự")
        if "mean_ms" in v:
            print(f"  {k:<22} {'':<24} mean {v['mean_ms']:.3f} ms | median {v['median_ms']:.3f} | p95 {v['p95_ms']:.3f}")
    return res


def write_report(cases, info, bench, n):
    OUT.mkdir(exist_ok=True)
    passed = sum(c["pass"] for c in cases)
    env = {"python": platform.python_version(), "os": platform.platform(), "cpu": platform.processor(),
           "time": time.strftime("%Y-%m-%d %H:%M:%S")}
    (OUT / "ket_qua.json").write_text(json.dumps({"env": env, "cases": cases, "info": info, "bench": bench},
                                                 ensure_ascii=False, indent=1), "utf-8")
    L = ["# Kết quả thực nghiệm - Hệ thống QR ký số chống giả mạo (vé giữ xe đạp, xe máy)", "",
         f"- Thời điểm: {env['time']}  ", f"- Môi trường: Python {env['python']}, {env['os']}  ",
         f"- CPU: {env['cpu']}  ",
         f"- Độ dài chuỗi QR: vé lượt {info['token_len_static']} ký tự, vé tháng (QR động) {info['token_len_dynamic']} ký tự",
         "", f"## 1. Kịch bản an ninh: {passed}/{len(cases)} đạt", "",
         "| Nhóm | Kịch bản | Kỳ vọng | Kết quả | Đạt |", "|---|---|---|---|---|"]
    for c in cases:
        got = f"`{c['got']}`" + (f" {c['note']}" if c.get("note") else "")
        L.append(f"| {c['group']} | {c['case']} | `{c['expected']}` | {got} | {'Đạt' if c['pass'] else 'Không đạt'} |")
    L += ["", f"## 2. Thời gian (ms, n = {n} lần mỗi phép đo; giải mã ảnh: 100 lần)", "",
          "| Phép đo | Trung bình | Trung vị | p95 | p99 | Min | Max |", "|---|---|---|---|---|---|---|"]
    labels = {"sign": "Ký vé", "verify_no_db": "Xác minh (chữ ký + hạn + CRL 1000 mục)",
              "verify_with_antireplay": "Xác minh + ghi chống dùng lại (SQLite)", "reject_replay": "Từ chối vé dùng lại"}
    for k, v in bench.items():
        rows = v.items() if "mean_ms" not in v else [("", v)]
        for kk, s in rows:
            if not isinstance(s, dict):
                continue
            if kk:
                name = f"{k} - {labels.get(kk, kk)}"
            elif k.startswith("qr_decode_"):
                name = f"Giải mã ảnh QR ({k[10:]})"
            else:
                name = f"Đầu-cuối: giải mã ảnh + xác minh ({k[11:]})"
            L.append(f"| {name} | {s['mean_ms']:.4f} | {s['median_ms']:.4f} | {s['p95_ms']:.4f} | "
                     f"{s['p99_ms']:.4f} | {s['min_ms']:.4f} | {s['max_ms']:.4f} |")
    L += ["", "Ảnh mẫu của từng kịch bản nằm trong `results/samples/`."]
    (OUT / "ket_qua_thuc_nghiem.md").write_text("\n".join(L) + "\n", "utf-8")
    print(f"\nTổng kết: {passed}/{len(cases)} kịch bản đạt. Báo cáo: {OUT / 'ket_qua_thuc_nghiem.md'}")
    return passed == len(cases)


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("-n", type=int, default=2000)
    a = ap.parse_args()
    tmp = Path(tempfile.mkdtemp(prefix="baixe_exp_"))
    try:
        cases, info = security_tests(tmp)
        bench = benchmark(tmp, a.n)
        ok = write_report(cases, info, bench, a.n)
    finally:
        import gc; gc.collect()
        shutil.rmtree(tmp, ignore_errors=True)
    sys.exit(0 if ok else 1)
