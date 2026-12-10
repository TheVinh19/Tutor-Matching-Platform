# payment-service

Thu tiền kỳ học qua đối tác giữ tiền (spec `docs/superpowers/specs/2026-12-10-payment-escrow-demo-clock-design.md`, mục 4.1):

- `charges/Charges`: số tiền chốt theo từng buổi theo bảng giá P15, mỗi phiên bản kế hoạch một yêu cầu đang chờ (hạn 10 phút), xử lý báo cáo thanh toán và kết quả lệnh giữ/hoàn, sự kiện `payment.events` qua outbox.
- `charges/PaymentJobs`: hết hạn yêu cầu, gửi lệnh sau commit, `HOLD_UNKNOWN` sau 10 phút và tra soát mỗi phút; tham gia đồng hồ demo.
- `charges/WebhookController`: webhook ký HMAC của đối tác. `charges/BookingEvents`: nhận `PlanConfirmed` / `PlanConfirmFailed` từ booking.
- `partner/PartnerClient`: gọi đối tác giả lập (`mock/payment-provider`), hợp đồng ở `docs/mock-contract.md`.

Các package chỉ có README (payouts, reconciliation, ...) là vị trí cho các bước sau của spec.

Xem [bản đồ toàn dự án](../../../docs/architecture/domain-map.md).
