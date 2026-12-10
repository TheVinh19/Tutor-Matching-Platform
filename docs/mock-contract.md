# Hợp đồng đối tác giữ tiền giả lập

`mock/payment-provider` đóng vai đối tác được cấp phép giữ tiền (spec `docs/superpowers/specs/2026-12-10-payment-escrow-demo-clock-design.md`). Ứng dụng riêng, cổng 9000, database `partner_db`; không dùng chung code hay database với nền tảng. Không dùng tiền thật.

## Ranh giới

Payment-service tạo yêu cầu thu, ra lệnh giữ và hoàn; đối tác báo kết quả bằng webhook có chữ ký. Booking chỉ nhận kết quả tiền đã được payment kiểm tra (sự kiện `PaymentSucceeded` trên Kafka); đối tác không quyết định chốt lịch, EXP hay vụ việc. Không tin số tiền do phía khách nhập: payment so số đối tác báo đã nhận với số tiền đã chốt theo buổi.

## API cho nền tảng

Mọi lệnh gửi header `X-Api-Key` (`PARTNER_API_KEY` trong `.env`). Sai key → 401.

| Lệnh | Payload | Trả về |
|---|---|---|
| `POST /api/charges` | `chargeId`, `amount`, `expiresAt`, `returnUrl`, `webhookUrl` | `payUrl`. Cùng `chargeId` gửi lại không tạo giao dịch mới |
| `GET /api/charges/{id}` | | `status` (`PENDING`, `PAID`, `FAILED`), `providerRef`, `paidAmount`, `paidAt`. Dùng cho nút "Kiểm tra trạng thái" |
| `POST /api/commands` | `commandId`, `kind` (`HOLD`, `REFUND_CHARGE`), `chargeId`, `amount`, `webhookUrl` | `ACCEPTED`; kết quả về bằng webhook. Cùng `commandId` chỉ thực hiện một lần |
| `GET /api/commands/{id}` | | `OK`, `REJECTED` hoặc `NOT_FOUND` (chưa nhận lệnh) |
| `PUT /api/demo/clock`, `POST /api/demo/reset` | `shiftMillis` | Đồng hồ demo và đặt lại dữ liệu, do payment-service gọi |

## Webhook

`POST` tới `webhookUrl`, header `X-Partner-Signature` = HMAC-SHA256 (hex) của nguyên body với `PARTNER_WEBHOOK_SECRET`. Payment từ chối chữ ký sai (401).

- Kết quả thanh toán: `{"type":"PAYMENT","chargeId","providerRef","status","paidAmount","paidAt"}`. `paidAt` là lúc học sinh trả, nằm trong phần được ký; payment xét hạn theo mốc này. Cùng `providerRef` gửi lại thì payment bỏ qua.
- Kết quả lệnh: `{"type":"COMMAND","commandId","kind","result"}`, `result` là `OK` hoặc `REJECTED`. Cùng `commandId` gửi lại thì payment bỏ qua.

## Trang trả tiền và các ca lỗi

`/pay/{chargeId}` hiện số tiền, hạn, giờ đối tác (theo đồng hồ demo) và các nút:

| Nút | Kết quả phía nền tảng |
|---|---|
| Trả đúng số tiền | Giữ tiền, booking chốt lịch nếu kế hoạch còn giữ lịch |
| Trả thiếu 50.000đ | Hoàn đúng số đã nhận, lý do `MISMATCH` |
| Trả, gửi xác nhận muộn | Chưa báo ngay; bấm "Gửi xác nhận" sau khi tua đồng hồ quá hạn: trả trong hạn vẫn được chốt, trả sau hạn thì hoàn `LATE` |
| Thanh toán thất bại | `FAILED`, học sinh tạo yêu cầu mới nếu kế hoạch còn giữ lịch |
| Gửi lại webhook | Cùng `providerRef`, không ghi tiền hai lần |
| Khi giữ tiền: từ chối | Hoàn `HOLD_FAILED` |
| Khi giữ tiền: xác nhận muộn | Sau 10 phút charge `HOLD_UNKNOWN` ("Đang tra soát"), payment tra `GET /api/commands/{id}` mỗi phút |

Chưa làm: tài khoản giữ tiền theo từng buổi, giải ngân, chi cho gia sư, CSV đối soát (bước 4–5 của spec).

Mailpit nhận SMTP ở môi trường dev nên không cần email mock riêng. Meet là link gia sư nhập/cập nhật, không cần mock Meet.

Xem [API](api/README.md), [domain map](architecture/domain-map.md) và [tổng quan kiến trúc](architecture/overview.md).
