# App GIVI: vé xe có QR ký số

Các chức năng:

- **Ký từng vé** bằng ECDSA P-256 / SHA-256, khoá nằm trong Android Keystore và không xuất được ra ngoài.
- **In QR ký số** lên vé nhiệt bằng lệnh ESC/POS `GS ( k`.
- **Soát vé ngoại tuyến** (tab **Soát vé**): xác minh chữ ký bằng khoá công khai, kiểm tra hạn, danh sách thu hồi và chống dùng lại, không cần mạng.
- **Vé tháng QR động** do trang quản trị Python (`qr_vexe`) cấp: QR đổi mỗi 15 s; cổng vào/ra ghi nhận lượt và chống quay vòng.
- **Xác nhận xe ra/vào**: quét xong chỉ báo vé hợp lệ; nhân viên đối chiếu biển số rồi bấm **XE ĐÃ RA** / **XE ĐÃ VÀO** thì vé mới tính là đã dùng.
- **Điểm danh**: danh sách vé tháng có lượt vào hợp lệ trong ngày, lấy từ QR động.
- **Ảnh vé PNG**: mỗi vé được lưu vào `Pictures/GIVI`, dùng thay vé giấy.
- **Nhật ký chống sửa**: chuỗi băm SHA-256, mỗi dòng ký bằng khoá Keystore.
- **Thử tấn công**: 11 kịch bản chạy ngay trên máy, trạng thái chỉ nằm trong bộ nhớ.
- **Thu hồi**: nút "Vé lỗi" có sẵn trên app trở thành thao tác thu hồi; ngoài ra app quét QR CRL đã ký từ trang quản trị.

Vì sao dùng ECDSA mà không dùng Ed25519: Sunmi V2 Pro chạy Android 7.1 (API 25). Android Keystore chỉ hỗ trợ Ed25519 từ API 33, còn EC P-256 thì có từ API 23.

## Mã nguồn

| File | Nội dung |
|---|---|
| `security/QrCodec.kt` | base64url, JSON chuẩn hoá, `kid` = 8 byte đầu SHA-256 của khoá công khai (giống bên Python) |
| `security/TicketCrypto.kt` | `KeystoreSigner` (Android Keystore), `SoftwareSigner` (test), các hàm ECDSA |
| `security/TicketQr.kt` | Tạo payload vé lượt, ký, QR động vé tháng, QR khoá công khai |
| `security/TicketVerifier.kt` | Bộ xác minh ngoại tuyến + CRL đã ký |
| `security/GateDbHelper.kt` | CSDL của máy soát (`givixi_gate.db`): khoá tin cậy, CRL, vé đã ra, khung QR đã quét, trạng thái vé tháng, nhật ký |
| `security/ManagerPin.kt` | PIN quản lý (PBKDF2), khoá 5 phút sau 5 lần nhập sai |
| `security/DeviceBenchmark.kt` | Đo thời gian trên chính máy (chỉ bản debug) |
| `security/AuditLog.kt` | Nhật ký chống sửa (`givixi_audit.db`): chuỗi băm có chữ ký và hàm kiểm tra |
| `security/SecurityDemo.kt` | Các kịch bản của nút "Thử tấn công" |
| `printer/TicketImage.kt` | Vẽ và lưu ảnh vé PNG |
| `ui/GateScreen.kt` | Tab Soát vé: chọn cổng, quét camera (zxing), ô cho máy quét cầm tay, 6 bước kiểm tra, xác nhận xe, điểm danh, nhật ký, khoá/CRL, hộp PIN |
| `printer/ThermalPrinterManager.kt` | In QR lên vé |
| `ui/ParkingScreen.kt`, `ui/ParkingViewModel.kt` | Màn hình bán vé, xử lý bán vé và soát vé |
| `test/*.kt` | Kiểm thử bộ xác minh, PIN, nhật ký, CSDL và tương thích với Python |

## Nội dung QR

```
VX1.<payload base64url>.<chữ ký ECDSA DER base64url>                  vé lượt (~340 ký tự)
VX1.<payload>.<chữ ký>.<khung thời gian>.<chữ ký điện thoại>          vé tháng (~575 ký tự)
VXK1.<khoá công khai DER>                                             QR khoá để máy khác tin cậy
VXC1.<{"body":{...},"sig":...}>                                       QR CRL đã ký
```

Payload vé lượt gồm:

- `tid`: mã vé ngẫu nhiên 96 bit; khác mã in trên vé (`XM-281126-001`) vì mã in đoán được
- `kid`: mã khoá ký
- `ma`: mã in trên vé
- `vt`: loại xe, `XM` (xe máy) hoặc `XE` (xe điện)
- `bs`: 3 số cuối biển số
- `gia`: giá đã thu lúc xe vào
- `iat`, `nbf`, `exp`: giờ cấp và thời gian hiệu lực, mặc định 24 giờ

Chữ ký phủ lên nguyên chuỗi `VX1.<payload>`.

## Cách dùng

1. **Cổng vào**: thao tác như cũ (nhập 3 số rồi ENTER, hoặc bấm 2 lần XE ĐIỆN). Vé in ra có thêm QR.
2. **Cổng ra**: mở tab **Soát vé**, chọn **Cổng ra**, rồi bấm **Quét vé** (camera) hoặc dùng máy quét cầm tay. Màn hình hiện màu xanh hoặc đỏ, kèm lý do và biển số. Khớp biển số thì bấm **XE ĐÃ RA**; không khớp thì bấm huỷ, vé giữ nguyên.
3. **Vé tháng**: chọn **Cổng vào** khi xe vào, **Cổng ra** khi xe ra, quét rồi bấm xác nhận. Chủ xe mở trang ví `/wallet/<mã>` trên điện thoại.
4. **Đồng bộ với trang quản trị**: trên trang quản trị, bấm "QR cho app GIVI". Trong app, bấm **Quét khoá / CRL** và quét QR khoá, **đối chiếu mã khoá** trên app với mã hiện ở trang quản trị rồi nhập PIN quản lý (lần đầu app yêu cầu đặt PIN 6 số). Sau đó quét QR CRL. Mỗi lần thu hồi vé trên web thì quét lại QR CRL.
5. **Máy POS khác hoặc máy soát Python tin cậy vé của máy này**: bấm **QR khoá máy này** rồi quét bằng máy kia. Với máy soát Python, chạy `python import_key.py anh.png`.

## Bảo vệ kho khoá tin cậy

- Ai thêm được khoá tin cậy thì tự ký được vé. Vì vậy nút **Quét vé** và ô máy quét cầm tay từ chối QR khoá; khoá chỉ thêm hoặc xoá được trong mục "Khoá tin cậy và danh sách thu hồi", kèm PIN quản lý.
- CRL lưu riêng theo từng nơi phát hành, chỉ thu hồi được vé của chính nơi đó.
- `givixi_gate.db`, `givixi_audit.db` và PIN không nằm trong bản sao lưu Android: khôi phục bản cũ sẽ làm vé đã dùng thành chưa dùng.
- Quản lý nên đặt PIN ngay khi giao máy, vì người đầu tiên nhập khoá là người đặt PIN. Quên PIN thì phải xoá dữ liệu app.

## Chống gian lận nội bộ

- Cần PIN quản lý khi: báo vé lỗi, khôi phục vé, đổi giá, đổi cài đặt email, thêm hoặc xoá khoá tin cậy.
- Nhật ký ghi: bán vé, quét, xe ra/vào, từ chối, huỷ lượt, chưa xác nhận, vé lỗi, đổi cài đặt, sai PIN, danh sách thu hồi, bàn giao ca.
- Mỗi dòng nhật ký: `hash = SHA-256(seq, at, action, detail, prev)`, chữ ký ECDSA trên `GIVI-AUDIT|hash`. Sửa, xoá, chèn, đổi chỗ đều bị phát hiện; tính lại mã băm thì thiếu chữ ký.
- **Giới hạn:** cắt các dòng cuối thì chuỗi vẫn hợp lệ. Vì vậy phiếu bàn giao ca và tệp CSV có in mã nhật ký để đối chiếu.
- **Giới hạn:** hai máy soát ngoại tuyến không biết vé đã dùng ở máy kia. Bãi có nhiều cổng ra thì phải đồng bộ giữa các máy.

## Kết quả trên điện thoại thật (nubia Z2577, Android 16, 23/12/2026)

10/10 test đạt. Thời gian (n = 500), Keystore thật:

| Phép đo | Trung bình | p95 |
|---|---|---|
| Ký vé (Android Keystore ES256) | 22,7 ms | 25,2 ms |
| Xác minh vé + chống dùng lại | 0,77 ms | 0,98 ms |
| Từ chối vé dùng lại | 0,88 ms | 0,92 ms |
