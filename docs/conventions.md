# Quy ước dự án

## Nguồn yêu cầu

Năm file trong `Tai lieu/` là nguồn nghiệp vụ và kiến trúc. P01–P18 tại mục 15 của `Yeu_cau_du_an_gia_su.docx` là nguồn chính sách; tài liệu luồng, quyền và chỉ số tham chiếu các quy tắc này. Cách chia thư mục/service là lựa chọn thiết kế, không bổ sung quy tắc nghiệp vụ mới. Xem [domain map](architecture/domain-map.md).

## Backend

- Java 25, Spring Boot, Spring Cloud và Maven; parent POM tại `server/pom.xml`.
- Tám service: identity, tutor, booking, payment, notification, assessment, care và ai. API Gateway là ứng dụng riêng.
- Package theo tính năng: `vn.giasu.<service>.<feature>`.
- Mỗi service tự kiểm tra JWT, vai trò và quyền sở hữu dữ liệu. Không dựa vào gateway hay `web/src/proxy.ts`.
- Không dùng chung entity, không truy cập database của service khác. Gọi REST `/internal/**` hoặc dùng sự kiện Kafka. Code dùng chung ở `server/libs/common-core`.
- API có dạng `/api/v1/<khu>`. Lỗi nghiệp vụ ném `ApiException`, trả về `{code,message,details,requestId}`, không kèm dữ liệu nhạy cảm hoặc stack trace.
- Tiền là số nguyên VND. Giờ nghiệp vụ dùng `AppTime` (Java) và `app_now()` (SQL); giờ thật chỉ dùng cho bảo mật như hạn JWT, mã email, giới hạn tần suất.
- Không sửa migration đã có, thêm `V<n+1>__<ten>.sql`. Dữ liệu demo ở `db/demo/R__*.sql`.
- Đổi trạng thái có phát sự kiện thì ghi qua `Outbox` trong cùng transaction. Consumer chống lặp bằng `ProcessedEvents`.
- Booking giữ và chốt lịch, payment giữ giá và tiền.

## Frontend

- Next.js App Router, React, TypeScript, Tailwind, shadcn/ui trên Base UI và npm có lockfile. Bản đồ dùng MapLibre GL.
- `(public)`, `(auth)`, `(workspace)` là route group, không xuất hiện trong URL.
- Bốn khu vực theo vai trò: `/learner` (người thuê đứng tên đơn, có thể là phụ huynh), `/tutor`, `/support` (CSKH), `/admin`.
- Component dùng chung ở `src/components`, code theo tính năng ở `src/features`. Gọi API qua `src/lib/api.ts`. Nhãn và màu trạng thái lấy từ `src/config/labels.ts`.
- Giao diện theo [DESIGN.md](../DESIGN.md); đổi token hoặc component chung thì cập nhật file này trong cùng commit.
- Chỉ để tài nguyên công khai trong `public`. Bằng chứng và ảnh chưa duyệt phải qua backend có kiểm tra quyền.

## Git và kiểm tra

- Nhánh tính năng `feature/<ten>`, tách từ `develop`; PR vào `develop`. Commit tiếng Anh theo Conventional Commits.
- Thêm hoặc đổi API thì cập nhật [docs/api/README.md](api/README.md). Sửa logic lịch hoặc tiền thì chạy `*PostgresTest` với Docker bật.
- Không commit `.env`, cache, `target`, `node_modules`, bằng chứng riêng hoặc bản sao lưu. Không ghi mật khẩu, token vào log.
- CI chạy Maven verify, build, typecheck và test web; push vào `develop` thì đẩy image lên GHCR. Chưa tự deploy.

## Biến môi trường

| Phạm vi | Biến |
|---|---|
| Compose | `POSTGRES_PASSWORD`, `ACCOUNT_DB_PASSWORD`, `TUTOR_DB_PASSWORD`, `LEARNING_DB_PASSWORD`, `PAYMENT_DB_PASSWORD`, `NOTIFICATION_DB_PASSWORD`, `ASSESSMENT_DB_PASSWORD`, `CARE_DB_PASSWORD`, `AI_DB_PASSWORD` |
| Service local | `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `SERVER_PORT` |
| Mọi service trừ identity | `IDENTITY_SERVICE_URL`: thiếu thì tài khoản nhân viên đã khóa vẫn dùng được ở service đó cho tới khi token hết hạn |
| Gateway | `IDENTITY_SERVICE_URL`, `TUTOR_SERVICE_URL`, `BOOKING_SERVICE_URL`, `PAYMENT_SERVICE_URL`, `NOTIFICATION_SERVICE_URL`, `ASSESSMENT_SERVICE_URL`, `CARE_SERVICE_URL`, `AI_SERVICE_URL` |
| Web | `API_GATEWAY_URL`; không dùng `NEXT_PUBLIC` cho bí mật |

Identity giữ `account_db`/`account_app`; booking giữ `learning_db`/`learning_app` và các biến mật khẩu legacy. Không đổi database, role hoặc volume chỉ vì đổi tên service.

Kafka từ host là `localhost:9092`, từ Compose là `kafka:19092`. Redis dùng `localhost:6379` hoặc `redis:6379`. SMTP dùng `localhost:1025` hoặc `mailpit:1025`; giao diện Mailpit ở cổng 8025.
