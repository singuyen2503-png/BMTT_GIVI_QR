# Hệ thống mã QR ký số chống giả mạo cho vé giữ xe

## Cài đặt và chạy

```powershell
pip install -r requirements.txt
python experiments.py
python server.py
```

`experiments.py` chạy toàn bộ kịch bản tấn công và đo thời gian, kết quả ghi vào thư mục `results/`.
`server.py` mở trang web tại http://127.0.0.1:8000, tài khoản quản trị mặc định là admin / admin123
(đổi bằng biến môi trường `VEXE_ADMIN_PASS`).

Mặc định hệ thống ký bằng ECDSA P-256. Muốn dùng Ed25519 thì chạy:

```powershell
$env:VEXE_ALG='Ed25519'; python server.py
```

## Các trang web

| Trang | Đường dẫn | Chức năng |
|---|---|---|
| Quản trị | `/` | Cấp vé lượt, cấp vé tháng, tìm theo biển số, báo mất và huỷ vé |
| Ví vé tháng | `/wallet/<mã vé>` | Hiện QR động, ký lại sau mỗi 15 giây |
| Máy quét | `/verify` | Chọn cổng vào hoặc ra, quét ảnh QR, xem biển số, phí và nhật ký |
| Khoá công khai, CRL | `/pubkey.pem`, `/crl.json` | Cho máy quét tải về khi có mạng |

## Máy quét dòng lệnh (ngoại tuyến)

Chương trình chỉ đọc khoá công khai và CRL trong `data/public`, không kết nối máy chủ.

```powershell
python verify_offline.py ve.png
python verify_offline.py --gate vao --text "VX1...."
python verify_offline.py --log
```

## Cấu trúc thư mục

| Tệp | Nội dung |
|---|---|
| `vexe/core.py` | Ký và xác minh Ed25519, ECDSA P-256; định dạng vé; QR động; CRL; tính phí |
| `vexe/issuer.py` | Phía máy chủ: quản lý khoá bí mật, cấp vé, thu hồi, xuất CRL |
| `vexe/verifier.py` | Phía máy quét: xác minh ngoại tuyến, chống dùng lại, nhật ký vào ra |
| `server.py` | Máy chủ web cho trang quản trị, ví vé tháng và máy quét |
| `verify_offline.py` | Máy quét chạy bằng dòng lệnh |
| `experiments.py` | Thực nghiệm tấn công và đo thời gian |
| `so_sanh.py` | So sánh bản chưa bảo vệ và bản đã bảo vệ |
| `test_crl.py` | Kiểm tra CRL tách theo từng nơi phát hành và chống tua lại sau khi khởi động lại (`python -m unittest test_crl`) |
| `import_key.py`, `interop.py` | Trao đổi khoá và kiểm tra tương thích với app Android GIVI |

Thư mục `data/` được tạo khi chạy lần đầu. `data/issuer` chứa khoá bí mật nên chỉ để trên máy chủ;
`data/public` chứa khoá công khai và CRL, chép sang máy quét.
