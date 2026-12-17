# Hợp đồng với bên thu, hoàn và chi tiền

Tài liệu này mô tả hai bên mà payment-service nói chuyện: đối tác giả lập (`mock/payment-provider`) và SePay Sandbox. Mô hình tiền và các bảng trạng thái nằm trong đặc tả `docs/superpowers/specs/2026-12-10-payment-escrow-demo-clock-design.md`. Không dùng tiền thật.

## Ranh giới

- Lumi giữ tiền và ghi sổ trong payment-service. Đối tác giả lập **không giữ tiền**: nó có trang trả tiền dự phòng và thực hiện lệnh hoàn (đợt 1), lệnh chi (đợt 2).
- Đối tác giả lập là ứng dụng riêng, cổng 9000, database `partner_db`; không dùng chung code hay database với nền tảng.
- Không tin số tiền do phía khách nhập: payment so số bên thu báo đã nhận với số tiền đã chốt theo buổi.
- Bên thu không quyết định chốt lịch, EXP hay vụ việc. Booking chỉ nhận sự kiện `PaymentSucceeded` mà payment phát sau khi kiểm tra.

## Đối tác giả lập: API cho nền tảng

Mọi lệnh gửi header `X-Api-Key` (`PARTNER_API_KEY` trong `.env`). Sai key → 401.

| Lệnh | Payload | Trả về |
|---|---|---|
| `POST /api/charges` | `chargeId`, `amount`, `expiresAt`, `returnUrl`, `webhookUrl` | `payUrl`. Cùng `chargeId` gửi lại không tạo giao dịch mới |
| `GET /api/charges/{id}` | | `status` (`PENDING`, `PAID`, `FAILED`), `providerRef`, `paidAmount`, `paidAt`. Dùng cho nút "Kiểm tra trạng thái" |
| `POST /api/commands` | Xem bảng lệnh bên dưới | `ACCEPTED`; kết quả về bằng webhook. Cùng `commandId` chỉ thực hiện một lần, lần sau trả kết quả lần trước |
| `GET /api/commands/{id}` | | `OK`, `REJECTED` hoặc `NOT_FOUND` (chưa nhận lệnh) |
| `PUT /api/demo/clock`, `POST /api/demo/reset` | `shiftMillis` | Đồng hồ demo và đặt lại dữ liệu, do payment-service gọi |

### Lệnh

| `kind` | Payload | Ghi chú |
|---|---|---|
| `REFUND` | `commandId`, `provider`, `providerTxn`, `amount`, `webhookUrl` | Hoàn theo giao dịch gốc, nên không cần tài khoản người nhận. Giao dịch gốc có thể của SePay: đối tác không bắt buộc có giao dịch đó trong dữ liệu của mình. `amount` > 0 |
| `PAYOUT` **[Đợt 2]** | `commandId`, `tutorId`, `account` (`bankCode`, `accountNo`, `holder`), `amount`, `lines` (`sessionId`, `amount`), `webhookUrl` | Chi cho gia sư từ tài khoản Lumi. Một lệnh gộp nhiều buổi của một gia sư; `amount` = tổng `lines`, lệch thì 400 |

Không còn lệnh `HOLD`. Lệnh `REFUND_CHARGE` cũ được thay bằng `REFUND`; lệnh cũ đã có kết quả thì tra cứu hoặc gửi lại cùng `commandId` vẫn nhận đúng kết quả đó.

Mất phản hồi thì tra cứu, hoặc gửi lại **cùng** `commandId`. Chỉ khi nhận `REJECTED` mới được tạo lệnh mới với `commandId` khác.

## Đối tác giả lập: webhook

`POST` tới `webhookUrl`, header `X-Partner-Signature` = HMAC-SHA256 (hex) của nguyên body với `PARTNER_WEBHOOK_SECRET`. Payment từ chối chữ ký sai (401).

- Kết quả thanh toán: `{"type":"PAYMENT","chargeId","providerRef","status","paidAmount","paidAt"}`. `paidAt` là lúc người học trả, nằm trong phần được ký; payment xét hạn theo mốc này. Cùng `providerRef` gửi lại thì payment bỏ qua.
- Kết quả lệnh: `{"type":"COMMAND","commandId","kind","result"}`, `result` là `OK` hoặc `REJECTED`. Cùng `commandId` gửi lại thì payment bỏ qua.

## Trang trả tiền và các ca lỗi

`/pay/{chargeId}` hiện số tiền, hạn, giờ đối tác (theo đồng hồ demo) và nút trả đúng số tiền. Các nút dưới đây nằm trong khu vực demo riêng:

| Nút | Kết quả phía nền tảng |
|---|---|
| Trả thiếu 50.000đ | Hoàn đúng số đã nhận, lý do `MISMATCH`; hóa đơn còn hạn vẫn trả lại được |
| Thiếu số dư | Giao dịch không thành công, không báo gì cho nền tảng; trả lại được ngay |
| Trả, gửi xác nhận muộn | Chưa báo ngay; bấm "Gửi xác nhận" sau khi tua đồng hồ quá hạn: trả trong hạn vẫn được chốt, trả sau hạn thì hoàn `LATE` |
| Thanh toán thất bại | `FAILED`, người học tạo yêu cầu mới nếu kế hoạch còn giữ lịch |
| Gửi lại webhook | Cùng `providerRef`, không ghi tiền hai lần |
| Khi hoàn tiền: từ chối | Giao dịch vào danh sách chờ admin xử lý |
| Khi hoàn tiền: xong nhưng báo muộn | Không gửi webhook; payment tra `GET /api/commands/{id}` sau 1 phút |

## SePay Sandbox

Nguồn: tài liệu webhook tại `developer.sepay.vn`, xem ngày 2026-12-17.

SePay gọi `POST /api/v1/payments/webhooks/sepay` mỗi khi tài khoản thử nghiệm có giao dịch.

- Header `X-SePay-Signature: sha256=<hex>` = HMAC-SHA256 của `{timestamp}.{raw body}`; `X-SePay-Timestamp` là giây Unix. Payment từ chối chữ ký sai hoặc timestamp lệch quá 5 phút so với giờ thật (401).
- Trả HTTP 200 với `{"success": true}` trong 30 giây. Kết quả khác thì SePay gửi lại.

| Trường | Payment dùng để |
|---|---|
| `id` | Khóa chống trùng, không đổi giữa các lần gửi lại |
| `transferType` | Chỉ xử lý `in`; `out` trả thành công và bỏ qua |
| `accountNumber` | Phải đúng tài khoản nhận đã cấu hình; khác thì bỏ qua và ghi cảnh báo |
| `transferAmount` | Số thực thu |
| `code`, `content` | Tìm mã hóa đơn `LUMI…`; `code` có thể trống thì tìm trong `content` |
| `transactionDate` | Lúc người học trả, giờ Việt Nam |
| `referenceCode` | Chỉ lưu để đối chiếu, có thể trống |

Giao dịch không tìm được hóa đơn vẫn được ghi nhận và chuyển cho admin.

Mailpit nhận SMTP ở môi trường dev nên không cần email mock riêng. Meet là link gia sư nhập/cập nhật, không cần mock Meet.

Xem [API](api/README.md), [domain map](architecture/domain-map.md) và [tổng quan kiến trúc](architecture/overview.md).
