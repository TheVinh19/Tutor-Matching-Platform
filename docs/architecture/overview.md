# Tổng quan kiến trúc

Đọc cùng [ranh giới nghiệp vụ](domain-map.md), [cây repo](../repository-layout.md) và [ADR 001](../decisions/001-service-boundaries.md). Cách chia service/module là quyết định của dự án, dựa trên năm tài liệu nguồn.

## Thành phần

| Thành phần | Cổng local | Database / tài khoản DB |
|---|---|---|
| api-gateway | 8080 | Không có database |
| identity-service | 8081 | account_db / account_app |
| tutor-service | 8082 | tutor_db / tutor_app |
| booking-service | 8083 | learning_db / learning_app |
| payment-service | 8084 | payment_db / payment_app |
| notification-service | 8085 | notification_db / notification_app |
| assessment-service | 8086 | assessment_db / assessment_app |
| care-service | 8087 | care_db / care_app |
| ai-service | 8089 | ai_db / ai_app (mặc định provider Mock, không gọi mạng) |
| web | 3000 | Không sở hữu dữ liệu nghiệp vụ |

Cổng 8081–8089 là cổng mặc định của ứng dụng khi chạy local. Trong Compose, các service này chỉ được truy cập qua mạng nội bộ và gateway. Nginx local dùng cổng 8088.

Đổi tên service vẫn giữ database, DB username và biến môi trường legacy. Mỗi service sở hữu database và migration Flyway riêng; local dùng chung một PostgreSQL instance. Không đổi hoặc xóa volume để đồng bộ tên.

```mermaid
flowchart LR
    U[Người dùng] --> N[Nginx]
    N --> W[Next.js]
    N --> G[API Gateway]
    W --> G
    G --> I[Identity]
    G --> T[Tutor]
    G --> B[Booking]
    G --> P[Payment]
    G --> F[Notification]
    G --> A[Assessment]
    G --> C[Care]
    G --> AI[AI]
    B & T & P & A & F -- outbox --> K[[Kafka]]
    K --> B & P & F & C
```

REST phục vụ yêu cầu cần trả lời ngay; sự kiện phục vụ việc làm sau. Bảng sự kiện và sơ đồ gọi nội bộ ở [diagrams.md](diagrams.md). Không có transaction chung giữa các database: service ghi thay đổi và sự kiện vào `outbox` trong cùng transaction, bên nhận chống lặp bằng `processed_events`, và payment đối soát hằng ngày.

Booking sở hữu lịch rảnh, giữ chỗ, kế hoạch, kỳ/buổi học, đổi lịch, gia hạn và vụ việc. Giữ/chốt lịch thuộc cùng chủ dữ liệu để transaction và khóa có hiệu lực. Payment sở hữu bảng giá, giao dịch và sổ tiền; booking lưu snapshot giá/Hạng/phiên bản đã thỏa thuận. Tutor sở hữu hồ sơ, danh mục, tìm kiếm, nhận xét, EXP và Hạng.

## Các phần kỹ thuật chung

- JWT do identity phát; gateway chuyển tiếp nguyên vẹn, từng service tự kiểm tra. Lời gọi giữa các service dùng JWT vai trò `SERVICE`; gateway chặn `/internal/**` từ ngoài.
- Mỗi service có migration Flyway riêng. Dữ liệu mẫu chỉ nạp khi chạy với profile `demo`, cùng với đồng hồ demo và nút đặt lại dữ liệu.
- Web giữ JWT trong cookie httpOnly và gọi API qua `/bff`.
- Redis có trong Compose nhưng chưa service nào dùng làm nguồn dữ liệu.

## Tích hợp và vận hành

Mailpit nhận email local. Meet là liên kết do gia sư nhập/cập nhật; bản đồ chọn địa điểm dùng MapLibre GL với bản đồ nền OpenFreeMap, không cần khóa; bản đồ không tải được thì vẫn dùng được vị trí hiện tại. Mô hình AI (Google Gemini, OpenAI hoặc Claude, admin chọn; mặc định Mock) chỉ gọi từ ai-service ở backend, API key chỉ ở biến môi trường của ai-service, không gửi dữ liệu liên hệ, thanh toán hay bằng chứng. Bằng chứng riêng và video chưa duyệt đi qua API có kiểm tra quyền; không đặt vào `web/public`.

Lệnh chạy, kiểm tra, sao lưu và phục hồi ở [README dự án](../../README.md). Chưa có Prometheus/Grafana và chưa tự deploy; CI chỉ đẩy image lên GHCR khi push vào `develop`.

Nguồn kiến trúc: `Tai lieu/Kien_truc_va_tich_hop_nen_tang_gia_su.docx`. Xem danh sách nguồn đầy đủ trong [domain map](domain-map.md). Khảo thí, trợ lý AI và chăm sóc khách hàng là service con theo P16–P18 (mức 2); không thêm LMS/đăng ký khóa học, SSO hoặc cổng tuyển dụng.
