# Kết quả thực nghiệm - Hệ thống QR ký số chống giả mạo (vé giữ xe đạp, xe máy)

- Thời điểm: 2026-12-12 08:57:37  
- Môi trường: Python 3.15.1, Windows-10-10.0.18362-SP0  
- CPU: Intel64 Family 6 Model 142 Stepping 12, GenuineIntel  
- Độ dài chuỗi QR: vé lượt 303 ký tự, vé tháng (QR động) 568 ký tự

## 1. Kịch bản an ninh: 37/37 đạt

| Nhóm | Kịch bản | Kỳ vọng | Kết quả | Đạt |
|---|---|---|---|---|
| 0. Đối chứng | Vé lượt xe máy hợp lệ, lấy xe sau 3 giờ (quét ảnh QR) | `OK` | `OK` (phí 5.000đ) | Đạt |
| 1. QR bị sửa | Đổi biển số để lấy xe khác (giữ chữ ký cũ), quét từ ảnh | `BAD_SIGNATURE` | `BAD_SIGNATURE` | Đạt |
| 1. QR bị sửa | Đổi loại xe máy thành xe đạp để trả phí rẻ hơn | `BAD_SIGNATURE` | `BAD_SIGNATURE` | Đạt |
| 1. QR bị sửa | Sửa giờ vào (iat) muộn hơn để giảm phí gửi qua đêm | `BAD_SIGNATURE` | `BAD_SIGNATURE` | Đạt |
| 1. QR bị sửa | Kéo dài hạn exp thêm 30 ngày | `BAD_SIGNATURE` | `BAD_SIGNATURE` | Đạt |
| 1. QR bị sửa | Đổi mã vé tid (né danh sách đã dùng / thu hồi) | `BAD_SIGNATURE` | `BAD_SIGNATURE` | Đạt |
| 1. QR bị sửa | Đổi vé lượt thành vé tháng (k: L -> T) | `BAD_SIGNATURE` | `BAD_SIGNATURE` | Đạt |
| 1. QR bị sửa | Lật 1 bit trong chữ ký | `BAD_SIGNATURE` | `BAD_SIGNATURE` | Đạt |
| 1. QR bị sửa | Cắt cụt chuỗi QR | `BAD_SIGNATURE` | `BAD_SIGNATURE` | Đạt |
| 1. QR bị sửa | Chuỗi rác / sai tiền tố | `BAD_FORMAT` | `BAD_FORMAT` | Đạt |
| 2. Chụp lại dùng lại | Lần 1: chủ xe đạp lấy xe bằng vé giấy | `OK` | `OK` (phí 2.000đ) | Đạt |
| 2. Chụp lại dùng lại | Ảnh chụp lại vé vẫn giải mã được (đúng nội dung) | `decoded` | `decoded` | Đạt |
| 2. Chụp lại dùng lại | Lần 2: kẻ gian dùng ảnh chụp vé để lấy xe lần nữa | `REPLAY` | `REPLAY` | Đạt |
| 2. Chụp lại dùng lại | Vé lượt đưa vào máy ở cổng vào | `WRONG_GATE` | `WRONG_GATE` | Đạt |
| 2. Chụp lại dùng lại | Vé tháng: xuất trình phần tĩnh (không có chữ ký thiết bị) | `DYNAMIC_REQUIRED` | `DYNAMIC_REQUIRED` | Đạt |
| 2. Chụp lại dùng lại | Vé tháng: vào bãi bằng QR động | `OK` | `OK` | Đạt |
| 2. Chụp lại dùng lại | Vé tháng: quét lại cùng khung QR ngay lập tức | `REPLAY` | `REPLAY` | Đạt |
| 2. Chụp lại dùng lại | Vé tháng: QR mới nhưng xe đang trong bãi (cho xe thứ 2 vào) | `REPLAY` | `REPLAY` | Đạt |
| 2. Chụp lại dùng lại | Vé tháng: ảnh chụp màn hình dùng ở cổng ra sau 60 s | `STALE_QR` | `STALE_QR` | Đạt |
| 2. Chụp lại dùng lại | Vé tháng: kẻ gian tự ký khung mới bằng khoá điện thoại khác | `BAD_HOLDER_SIG` | `BAD_HOLDER_SIG` | Đạt |
| 2. Chụp lại dùng lại | Vé tháng: chủ xe lấy xe bằng QR mới (cổng ra) | `OK` | `OK` | Đạt |
| 2. Chụp lại dùng lại | Vé tháng: ra lần 2 khi xe đã ra (QR hợp lệ, mới) | `REPLAY` | `REPLAY` | Đạt |
| 2. Chụp lại dùng lại | Vé tháng: hôm sau vào bãi lại bình thường | `OK` | `OK` | Đạt |
| 3. Hết hạn | Vé lượt đã hết hạn từ hôm qua | `EXPIRED` | `EXPIRED` | Đạt |
| 3. Hết hạn | Vé lượt bỏ quên quá 72 giờ | `EXPIRED` | `EXPIRED` | Đạt |
| 3. Hết hạn | Vé tháng đã qua 30 ngày | `EXPIRED` | `EXPIRED` | Đạt |
| 3. Hết hạn | Vé tháng chưa tới ngày bắt đầu (nbf) | `NOT_YET_VALID` | `NOT_YET_VALID` | Đạt |
| 4. Khoá giả | Ed25519 khoá giả, kid của kẻ giả | `UNKNOWN_KEY` | `UNKNOWN_KEY` | Đạt |
| 4. Khoá giả | Ed25519 khoá giả, mạo danh kid của bãi xe | `BAD_SIGNATURE` | `BAD_SIGNATURE` | Đạt |
| 4. Khoá giả | ECDSA P-256 khoá giả, mạo danh kid (nhầm lẫn thuật toán) | `BAD_SIGNATURE` | `BAD_SIGNATURE` | Đạt |
| 4. Khoá giả | Chữ ký toàn số 0 | `BAD_SIGNATURE` | `BAD_SIGNATURE` | Đạt |
| 4. Khoá giả | Tự tạo vé tháng giả (ký khoá giả, mạo danh kid) | `BAD_SIGNATURE` | `BAD_SIGNATURE` | Đạt |
| 4. Khoá giả | CRL giả (xoá danh sách thu hồi) ký bằng khoá giả | `rejected` | `rejected` | Đạt |
| 5. Thu hồi | Vé lượt đã báo mất: người nhặt được vé đem ra lấy xe | `REVOKED` | `REVOKED` | Đạt |
| 5. Thu hồi | Tua lại CRL cũ (phiên bản thấp hơn) | `rejected` | `rejected` | Đạt |
| 5. Thu hồi | Vé vẫn bị từ chối sau khi thử tua CRL | `REVOKED` | `REVOKED` | Đạt |
| 5. Thu hồi | Vé tháng đã huỷ | `REVOKED` | `REVOKED` | Đạt |

## 2. Thời gian (ms, n = 2000 lần mỗi phép đo; giải mã ảnh: 100 lần)

| Phép đo | Trung bình | Trung vị | p95 | p99 | Min | Max |
|---|---|---|---|---|---|---|
| Ed25519 - Ký vé | 0.0607 | 0.0597 | 0.0730 | 0.0916 | 0.0539 | 0.1260 |
| Ed25519 - Xác minh (chữ ký + hạn + CRL 1000 mục) | 0.1316 | 0.1291 | 0.1466 | 0.1850 | 0.1209 | 0.3088 |
| Ed25519 - Xác minh + ghi chống dùng lại (SQLite) | 0.1439 | 0.1420 | 0.1652 | 0.1985 | 0.1154 | 0.2964 |
| Ed25519 - Từ chối vé dùng lại | 0.1349 | 0.1310 | 0.1659 | 0.2404 | 0.1136 | 0.3561 |
| ES256 - Ký vé | 0.0703 | 0.0681 | 0.0881 | 0.1224 | 0.0623 | 0.2043 |
| ES256 - Xác minh (chữ ký + hạn + CRL 1000 mục) | 0.0970 | 0.0958 | 0.1213 | 0.1588 | 0.0829 | 0.2078 |
| ES256 - Xác minh + ghi chống dùng lại (SQLite) | 0.1147 | 0.1096 | 0.1664 | 0.2087 | 0.0954 | 0.3261 |
| ES256 - Từ chối vé dùng lại | 0.1041 | 0.1012 | 0.1272 | 0.1698 | 0.0857 | 0.2639 |
| ve_thang_dong - Xác minh + ghi chống dùng lại (SQLite) | 0.3755 | 0.3503 | 0.5272 | 0.7594 | 0.3049 | 1.2187 |
| Giải mã ảnh QR (anh_png_goc) | 19.6882 | 19.7551 | 20.5358 | 20.7079 | 17.8571 | 20.8219 |
| Đầu-cuối: giải mã ảnh + xác minh (anh_png_goc) | 20.0319 | 20.1176 | 20.8654 | 21.0700 | 18.4388 | 21.1195 |
| Giải mã ảnh QR (anh_chup_lai) | 31.7579 | 31.6461 | 32.9208 | 33.1614 | 30.8697 | 33.5145 |
| Đầu-cuối: giải mã ảnh + xác minh (anh_chup_lai) | 32.0603 | 31.9340 | 33.1725 | 33.4582 | 31.1485 | 33.8755 |

Ảnh mẫu của từng kịch bản nằm trong `anh_mau/`.
