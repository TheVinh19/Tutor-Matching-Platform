# payment-provider

Đối tác thanh toán giả lập: thu tiền vào tài khoản Lumi, hoàn về giao dịch gốc và chi cho gia sư khi Lumi yêu cầu, không giữ tiền hộ. Trang trả tiền có khu demo cho các ca lỗi, webhook ký HMAC. Ứng dụng Spring Boot riêng, cổng 9000, database `partner_db`; chạy trong compose (`profiles: [app]`).

Hợp đồng API và webhook: [docs/mock-contract.md](../../docs/mock-contract.md). Build và test riêng: `mvn verify` trong thư mục này (cần Docker cho test).
