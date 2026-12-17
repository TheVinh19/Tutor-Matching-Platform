# payment-provider

Đối tác giữ tiền giả lập: trang trả tiền có các nút ca lỗi, lệnh giữ/hoàn, webhook ký HMAC. Ứng dụng Spring Boot riêng, cổng 9000, database `partner_db`; chạy trong compose (`profiles: [app]`).

Hợp đồng API và webhook: [docs/mock-contract.md](../../docs/mock-contract.md). Build và test riêng: `mvn verify` trong thư mục này (cần Docker cho test).
