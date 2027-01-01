# Nghiệm thu giai đoạn 5: tài liệu và bài tập

Ngày 02/01/2027, nhánh `feature/phase-5-coursework`, tách từ `develop`. Chưa đẩy lên GitHub, chưa triển khai lên server.

Kế hoạch: [2027-01-02-phase-5-coursework.md](../superpowers/plans/2027-01-02-phase-5-coursework.md). Yêu cầu: [task.md](../../task.md), mục 5.1 đến 5.8.

Trạng thái: **Đạt** là đã chạy và thấy kết quả. **Chưa chạy** là có code nhưng chưa kiểm theo cách đó. **Chờ người dùng** cần thiết bị, tài khoản hoặc server. **Đổi phạm vi** là bỏ hoặc làm khác theo quyết định ghi trong kế hoạch.

## Kết quả kiểm tra

| Kiểm tra | Kết quả |
|---|---|
| Typecheck, test, build web | Đạt, 326 test |
| `mvn -B -f server/pom.xml verify`, PostgreSQL thật qua Testcontainers | Đạt 999 test, không bỏ qua test nào |
| E2E toàn bộ trên `lumi-e2e` | 33 trong 34 đạt. `classroom.spec.ts:16` hỏng một lần vì trang chuyển đúng lúc test gọi `page.evaluate`; chạy lại riêng thì đạt 3 lần liên tiếp. Chưa tìm ra vì sao trang chuyển, test chưa sửa |
| Phân quyền mọi endpoint (`permissions.spec.ts`) | Đạt 2 trong 2, 494 endpoint |
| Phục hồi tệp từ bản sao lưu | Đạt: `pg_dump` của `assessment_db` trên máy, phục hồi vào database tạm, 7 trong 7 tệp đúng `sha256` |

## Luồng nghiệm thu

| Luồng | Trạng thái | Nơi kiểm |
|---|---|---|
| Một giáo án cho hai lớp, sửa một buổi không đổi mẫu và buổi kia | **Đạt** | `coursework.spec.ts`, `LessonsPostgresTest` |
| Công bố trước buổi học, dời buổi thì giờ mở dời theo; hủy buổi thì dừng | **Đạt** | `coursework.spec.ts`, test chia sẻ của assessment-service |
| Giao một bài cho hai lớp với hạn khác nhau, mỗi lớp nhận đúng bản | **Đạt** | `coursework.spec.ts`, `HomeworkPostgresTest` |
| Nộp ảnh, yêu cầu sửa hai câu, nộp lại, trả 7,5/10 | **Đạt** | `coursework.spec.ts` |
| Gia hạn giữ bài tập và tài liệu chung | **Đạt** | `coursework.spec.ts` |
| Ngắt mạng khi gõ, khi tải, khi xác nhận nộp; bấm hai lần chỉ có một bài nộp | **Đạt** | `coursework.spec.ts` |
| Hai tab, hết phiên, đổi tài khoản, tài liệu đã thu hồi | **Đạt** | `coursework.spec.ts` |
| Gia sư và người học khác nhận 404, CSKH và admin nhận 403 | **Đạt** | `coursework.spec.ts`, `permissions.spec.ts` |
| Học sinh không nhận lời giải, ghi chú riêng, điểm nháp | **Đạt** | `HomeworkPostgresTest`, `LessonsPostgresTest` |
| Nhắc 24 giờ và 2 giờ, hạn nộp, thùng rác 30 ngày, xóa tệp sau 12 tháng, nhảy một lần qua nhiều mốc | **Đạt** | `coursework.spec.ts`, `RetentionPostgresTest` |
| Dịch vụ bài tập trả 503, báo cáo buổi học vẫn gửi được | **Đạt** | `coursework.spec.ts` |
| Tiền đang giữ và bảng điểm khảo thí không đổi sau cả luồng | **Đạt** | `coursework.spec.ts` |
| AI giả lập: soạn giáo án, bài tập, tóm tắt PDF, kết quả hỏng | **Đạt** | Test ai-service và assessment-service, xem trên trình duyệt |

## Chưa kiểm chứng

| Việc | Trạng thái | Cách kiểm tra |
|---|---|---|
| EXP và Hạng không đổi sau luồng bài tập | **Chưa chạy** | Chạy luồng rồi so EXP trước và sau. Code bài tập không gọi tutor-service |
| Sửa điểm đã trả, xem trang chấm từ 1536 px trên trình duyệt | **Chưa chạy** | Sửa điểm có lý do, xem bằng hai tài khoản. Phần máy chủ đã có test |
| AI viết lại một phần, hủy giữa chừng trên trình duyệt | **Chưa chạy** | Bấm trong mẫu giáo án. Phần máy chủ đã có test |
| Toàn luồng bài tập chỉ bằng bàn phím, và trên mạng chậm | **Chưa chạy** | Mới thử mất mạng |
| Camera và ảnh chữ viết tay trên điện thoại thật | **Chờ người dùng** | Nộp ba trang chụp, xoay một trang, gia sư đọc được chữ |
| Nhà cung cấp AI thật | **Chờ người dùng** | Mọi kết quả AI ở trên là giả lập |
| RAM, ổ đĩa, kích thước sao lưu, sáu tệp 10 MB cùng lúc trên server | **Chờ người dùng** | Đo trước khi triển khai. Ổ trống phải đủ cho 3 GB tệp, WAL và một bản sao lưu |
| Chữa trực tiếp trên ảnh và PDF | **Đổi phạm vi** | Gia sư nhận xét và đính kèm tệp chữa |

## Cần biết khi triển khai

- Sao lưu trước, rồi cập nhật booking, ai, notification, assessment, gateway, web.
- Việc xóa tệp sau 12 tháng đang tắt. Đọc [README](../../README.md#sao-lưu-và-phục-hồi) trước khi bật `COURSEWORK_RETENTION_ENABLED`.
- Số liệu ở trang tổng quan tính trên 500 bài mới nhất của một người.
