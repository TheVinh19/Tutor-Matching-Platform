# payment-service

Thu tiền kỳ học, giữ tiền theo từng buổi và hoàn tiền. Lumi giữ tiền; kênh thu chỉ báo giao dịch và thực hiện lệnh hoàn. Spec: `docs/superpowers/specs/2026-12-10-payment-escrow-demo-clock-design.md`.

- `charges/Charges`: hóa đơn theo phiên bản kế hoạch, số tiền chốt theo từng buổi theo bảng giá P15, hạn 10 phút.
- `charges/Receipts`: mỗi giao dịch nhận được ghi một lần, rồi giữ tiền, hoàn hoặc chuyển admin xử lý; phát `PaymentSucceeded` qua outbox.
- `charges/BookingEvents`: nhận `PlanConfirmed` / `PlanConfirmFailed` từ booking. `charges/PaymentJobs`: hết hạn hóa đơn, gửi và tra soát lệnh hoàn, gửi lại sự kiện chưa được trả lời; tham gia đồng hồ demo.
- `charges/WebhookController`: webhook ký HMAC của đối tác.
- `refunds/`: lệnh hoàn và danh sách giao dịch chờ admin xử lý. `ledger/Ledger`: sổ cái chỉ thêm.
- `partner/PartnerClient`: gọi đối tác giả lập (`mock/payment-provider`), hợp đồng ở `docs/mock-contract.md`.

Luôn đúng: tiền nhận = đang giữ + đang hoàn + đã hoàn + chờ xử lý.

Các package chỉ có README (payouts, reconciliation, ...) là vị trí cho các bước sau của spec.

Xem [bản đồ toàn dự án](../../../docs/architecture/domain-map.md).
