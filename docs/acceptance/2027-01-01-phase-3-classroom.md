# Nghiệm thu giai đoạn 3: nâng cấp luồng học tập

Ngày 01/01/2027, nhánh `feature/phase-3-classroom`, tách từ `develop` tại `8f0b630`. Stack `giasu` đã chạy bản này, dữ liệu giữ nguyên, migration V21 và V22 của booking-service đã áp.

Kế hoạch: `docs/superpowers/plans/2027-01-01-phase-3-classroom.md`. Ảnh: `docs/design/phase-3-360.webp` (trước, trong, sau buổi học ở hai vai trò; cảnh báo di chuyển; học thử), `docs/design/phase-3-1440.webp` (gia sư trước giờ, người học sau giờ, buổi trực tiếp). Ảnh chụp trên stack `lumi-e2e` với backend thật.

## Kết quả kiểm tra

| Kiểm tra | Kết quả |
|---|---|
| Typecheck, test, build web | Đạt, 288 test |
| Test booking-service với PostgreSQL thật (Testcontainers), sau các bản sửa | Đạt 187, không bỏ qua test nào |
| Test notification-service, common-core | Đạt 25 và 16, chạy trước các bản sửa. Các bản sửa không đụng hai phần này |
| E2E toàn bộ trên `lumi-e2e` đã dựng lại | 28 trong 29 đạt. `journey` hỏng vì lỗi của test: chuyển trang khi web đang tự chuyển. Sửa test rồi chạy riêng, đạt 3 lần liên tiếp |
| E2E thêm sau đó: trọn một buổi trực tiếp, hai màn hình 360 px, thao tác chính bằng phím Enter, mất mạng, mỗi yêu cầu chậm 2 giây | Đạt 1 trong 1 |
| 17 màn hình ở 360 và 1440 px, hai vai trò | Không tràn ngang |
| Nâng cấp V20 lên V22 trên dữ liệu có sẵn | Đạt trên `lumi-e2e` và `giasu` |

Chưa có lần chạy nào gồm đủ cả 30 test E2E cùng lúc trên bản cuối.

## Luồng đã chạy bằng hai tài khoản

| Luồng | Nơi kiểm |
|---|---|
| Online: thiếu link, thêm link khi người học đang mở trang, vào muộn 12 phút, gián đoạn, báo cáo, xác nhận | `classroom.spec.ts` |
| Cả hai có mặt nhưng quên bấm bắt đầu, nộp báo cáo muộn | `classroom.spec.ts`, `AttendancePostgresTest` |
| Gia sư hủy, người học chọn giờ mới khi cả hai đang mở trang. Tab cũ không điểm danh được cho giờ mới | `classroom.spec.ts` |
| Nhật ký liên hệ, chờ 15 phút, báo vắng, phản đối thành vụ việc | `classroom.spec.ts` |
| Trực tiếp: giữ kín địa chỉ tới khi trả tiền, đổi địa điểm, báo sự cố địa điểm không thành lỗi của ai | `in-person.spec.ts` |
| Cảnh báo không kịp di chuyển, gia sư vẫn nhận được | `classroom.spec.ts`, `TravelPostgresTest` |
| Học thử từ hồ sơ gia sư tới đăng ký chính thức, không tạo kỳ học, không tính tiền | `classroom.spec.ts`, `TrialsPostgresTest` |
| Tiền mô phỏng, chi trả và EXP của kỳ chính thức không đổi | `journey.spec.ts`, `exp.spec.ts`, `ReportsPostgresTest` |

## Codex review

| Lần | Số điểm | Xử lý |
|---|---|---|
| Kế hoạch | 17 | Nhận 13, nhận một phần 2, hai điểm giữ quy tắc đang chọn. Xem bảng cuối kế hoạch |
| Toàn bộ code | 7 | Đã sửa cả 7. Các bản sửa chưa được review lại |

| # | Mức | Lỗi | Cách sửa |
|---|---|---|---|
| 1 | Trung bình | Người học xác nhận được buổi khi chưa đọc báo cáo | Máy chủ đòi đúng phiên bản báo cáo, thiếu hoặc cũ thì `409 REPORT_CHANGED`. Ngoài trang buổi học, nút đổi thành "Đọc báo cáo và xác nhận" |
| 2 | Trung bình | Rút yêu cầu học thử đúng lúc gia sư nhận thì bị mất lượt | Gửi kèm trạng thái đang thấy, đã đổi thì `409 TRIAL_CHANGED` |
| 3 | Trung bình | Nhận học thử không xét lại môn, hình thức, phạm vi, lịch rảnh | Xét lại khi nhận |
| 4 | Trung bình | Đổi địa điểm khi trang đang mở thì chữ "Đang tải" không hết | Tải lại theo địa điểm mới, tách đang tải với không tìm thấy |
| 5 | Trung bình | Gia sư trả lời muộn thì cảnh báo di chuyển bỏ sót tuần được kéo dài | Xem trước và tạo kỳ dùng chung một cách tính buổi |
| 6 | Thấp | Tua đồng hồ demo bỏ qua nhắc học thử | Đồng hồ dừng ở hai mốc nhắc |
| 7 | Trung bình | Một buổi hiện hai câu trái nhau về tự xác nhận | Dùng chung một câu |

## Lỗi khác đã sửa

| Lỗi | Cách sửa |
|---|---|
| Có từ trước: xếp bù giữ giờ bắt đầu của lần học cũ nên buổi bù có thể tự nghiệm thu | Xếp lịch lại thì xóa giờ bắt đầu cũ |
| Trang buổi học mới thiếu hạn 24 giờ và hệ quả, E2E phát hiện | Hiện hạn ngay dưới việc cần làm |

## Quy tắc cần biết

- Người học hủy buổi học thử sau khi gia sư nhận thì vẫn tính một lượt. Rút trước khi nhận, gia sư từ chối, gia sư hủy hoặc hết hạn thì không tính.
- Buổi nộp báo cáo muộn không tự nghiệm thu. Người học im lặng thì admin xem.
- Ước tính di chuyển dựa trên đường thẳng, chỉ để cảnh báo gia sư.

## Chưa kiểm chứng

| Việc | Cách kiểm tra | Mong đợi |
|---|---|---|
| Cảnh báo di chuyển khi gia hạn kỳ học | Gia hạn kỳ trực tiếp sát một lớp khác | Gia sư thấy cảnh báo như khi nhận yêu cầu mới. Chưa có test riêng |
| Thử đủ trước, đúng và sau từng mốc | Dùng đồng hồ demo ở −60, −30, −15, 0, +10, +15 phút, hết giờ, hết giờ +15 phút, hạn 24 giờ | Nút và nhắc đổi đúng mốc. Các mốc đều có test nhưng chưa mốc nào cũng thử đủ ba phía |
| Nhắc buổi học thường khi tua đồng hồ demo qua nhiều mốc | Tua một lần qua cả hai mốc nhắc | Có thể bị bỏ qua. Hành vi có từ trước, chưa sửa |
| Điện thoại thật, Google Meet thật | Mở buổi học trên điện thoại, bấm "Vào lớp học", quay lại Lumi | Mở ứng dụng Meet, quay lại thấy trạng thái mới |
| Trình đọc màn hình | Đi luồng điểm danh và xác nhận bằng NVDA hoặc TalkBack | Đọc được thay đổi trạng thái |
