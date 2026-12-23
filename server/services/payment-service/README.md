# payment-service

Thu tiền kỳ học, giữ tiền theo từng buổi và hoàn tiền. Lumi giữ tiền; kênh thu chỉ báo giao dịch và thực hiện lệnh hoàn. Spec: `docs/superpowers/specs/2026-12-10-payment-escrow-demo-clock-design.md`.

- `charges/Charges`: hóa đơn theo phiên bản kế hoạch, số tiền chốt theo từng buổi theo bảng giá P15, hạn 10 phút.
- `charges/Receipts`: mỗi giao dịch nhận được ghi một lần, rồi giữ tiền, hoàn hoặc chuyển admin xử lý; phát `PaymentSucceeded` qua outbox.
- `charges/Penalties`: hóa đơn phạt riêng cho từng lần hủy sát giờ hoặc vắng; phát `PenaltyPaid`.
- `settlement/Settlement`: chuyển tiền từng buổi theo kết quả mới nhất của booking (`SessionOutcome`, `PenaltyOutcome`), bỏ qua phiên bản cũ; hỏi lại booking khi cần.
- `payouts/Payouts`: chốt 23:59 ngày 8, chi 00:00 ngày 10, mỗi gia sư một lệnh; chốt bù dựng lại từ sổ. `payouts/PayoutJobs` chạy theo lịch và theo đồng hồ demo. `payouts/IncomeController`: trang thu nhập và tài khoản nhận tiền của gia sư.
- `recoveries/`: khoản thu lại sau khi đã chi, và khoản Lumi nợ gia sư.
- `fees/`: phần trăm phí Lumi do ADMIN đặt, chỉ áp dụng cho hóa đơn mới.
- `charges/BookingEvents`: nhận sự kiện `booking.events`. `charges/PaymentJobs`: hết hạn hóa đơn, gửi và tra soát lệnh hoàn, gửi lại sự kiện chưa được trả lời; tham gia đồng hồ demo.
- `charges/WebhookController`: webhook ký HMAC của đối tác và của SePay. `charges/SepayPayments`: tìm mã hóa đơn trong nội dung chuyển khoản, hỏi lại SePay khi mất webhook. `charges/VnpayPayments`: IPN và tra cứu của VNPAY.
- `charges/SepayClockController`: không cho tua đồng hồ demo khi còn hóa đơn SePay hoặc VNPAY đang chờ.
- `refunds/`: lệnh hoàn cả giao dịch hoặc từng buổi và danh sách giao dịch chờ admin xử lý. `ledger/Ledger`: sổ cái chỉ thêm.
- `partner/PartnerClient`, `partner/SepayClient`, `partner/VnpayClient`: gọi đối tác giả lập (`mock/payment-provider`), SePay Sandbox và VNPAY Sandbox, hợp đồng ở `docs/mock-contract.md`.

Luôn đúng: tiền nhận + đã thu hồi − đã hoàn − đã chi = đang giữ (`HELD`, `LOCKED`, `ELIGIBLE`, `PAYING`, đang hoàn) + phí Lumi + chờ xử lý − còn phải thu − đã mất. Test nào cũng kiểm tra (`Books`).

Các package chỉ có README (reconciliation, ...) là vị trí cho các bước sau của spec.

Xem [bản đồ toàn dự án](../../../docs/architecture/domain-map.md).
