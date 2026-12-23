# Hệ thống mã QR ký số chống giả mạo (vé giữ xe)

Vé xe là mã QR có chữ ký ECDSA P-256 hoặc Ed25519. Máy quét xác minh ngoại tuyến bằng khoá công khai, từ chối vé bị sửa, vé chụp lại, vé hết hạn và vé ký bằng khoá giả.

| Thư mục | Nội dung |
|---|---|
| `2_MaNguon/qr_vexe` | Mã Python: trang quản trị, ví vé tháng, máy quét, thực nghiệm |
| `3_KetQuaThucNghiem` | Kết quả tấn công, so sánh trước và sau khi bảo vệ, số liệu đo thời gian, ảnh mẫu |
| `4_AppAndroid_GIVI` | Các tệp mã Kotlin chính của app |

## Cài đặt

Cần Python 3.10 trở lên.

```powershell
cd 2_MaNguon\qr_vexe
pip install -r requirements.txt
```

## Chạy

| Lệnh | Tác dụng |
|---|---|
| `python server.py` | Mở trang quản trị tại http://127.0.0.1:8000 |
| `python experiments.py` | Chạy 37 kịch bản tấn công và đo thời gian |
| `python so_sanh.py` | So sánh bản chưa bảo vệ và bản đã bảo vệ, xuất `results/so_sanh.html` |
| `python -m unittest test_crl` | Kiểm tra danh sách thu hồi |

Tài khoản demo: `admin` / `admin123`. Đổi mật khẩu bằng biến môi trường `VEXE_ADMIN_PASS`.

## App Android

File `givi-app.apk`, báo cáo và slide nằm trong bộ nộp, không đưa lên repo. Chép file APK vào điện thoại Android 7.1 trở lên rồi mở để cài. Vào tab **Soát vé**, bấm **Chạy thử** ở mục Thử tấn công để xem các vé giả bị từ chối. Cách dùng chi tiết nằm trong `4_AppAndroid_GIVI/QR_KY_SO.md`.

## Khoá bí mật

Khoá được sinh ở lần chạy đầu tiên và lưu trong `2_MaNguon/qr_vexe/data/`. Thư mục này đã nằm trong `.gitignore`, không đưa lên repo.
