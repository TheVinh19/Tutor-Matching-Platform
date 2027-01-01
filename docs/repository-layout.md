# Cây thư mục

```text
server/                       Spring Boot, Java 25, Maven
  api-gateway/                Cổng vào /api/v1/<khu>/**
  services/<service>/         identity, tutor, booking, payment, notification, assessment, care, ai
    src/main/java/vn/giasu/<service>/<feature>/
    src/main/resources/db/migration/   Migration Flyway, chỉ thêm
    src/main/resources/db/demo/        Dữ liệu mẫu, chỉ nạp với profile demo
  libs/common-core/           security, events, time, web dùng chung
  Dockerfile                  Dùng chung cho mọi service, biến MODULE chọn service
web/                          Next.js, React, TypeScript
  src/app/                    Route: (public), (auth), (workspace)/{learner,tutor,support,admin}
  src/features/               Code theo tính năng
  src/components/             Component dùng chung
  src/lib/                    Gọi API, thời gian, tiền và hàm dùng chung
  src/config/                 Nhãn, vai trò, menu
  src/proxy.ts                Chuyển hướng theo vai trò, không thay cho kiểm tra quyền ở backend
  tests/e2e/                  Kiểm thử Playwright
mock/payment-provider/        Đối tác thanh toán giả lập, cổng 9000
infra/
  compose.yaml                Stack local, profile app
  compose.e2e.yaml, e2e.env   Stack kiểm thử lumi-e2e, cổng và dữ liệu riêng
  postgres/                   Tạo role và database trên volume mới
  nginx/                      HTTP local cho web và API
  demo/                       Một tháng học, kiểm tra câu hỏi mẫu, dữ liệu đo hiệu năng
docs/
  architecture/, decisions/   Kiến trúc, luồng nghiệp vụ, quyết định
  api/                        API và bộ request Postman
  database/                   Quy ước migration và ERD
  acceptance/                 Kết quả nghiệm thu, hiệu năng, câu DOCX cần sửa
  superpowers/                Thiết kế và kế hoạch từng chức năng
Tai lieu/                     DOCX gốc, không tự sửa
.github/workflows/ci.yml      Build, test, đẩy image lên GHCR
```

Cách chia trách nhiệm giữa các service và danh sách trang ở [bản đồ nghiệp vụ](architecture/domain-map.md). Lệnh chạy và kiểm tra ở [README](../README.md).
