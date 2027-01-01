# Kế hoạch hoàn thành giai đoạn 1 (15 nhóm, 123 mục)

Ngày 2027-01-01. Nguồn yêu cầu: `task.md`, mục "Giai đoạn 1". **Chưa sửa code.** Kế hoạch dựa trên việc đọc code, migration, tên các test và P01–P18. Chưa chạy lại test hay stack, nên chỗ ghi "đã có test" nghĩa là có test trong code, chưa phải kết quả chạy mới.

## 1. Tóm tắt

- **Phải viết tính năng:** 02, 03, 04, 05, 06, 07, 08 và phần thiết lập của 13.
- **Chủ yếu nghiệm thu:** 01, 09, 10, 11, 12. Nhiều tình huống đã có test tự động. Việc còn lại là chạy lại, lấp chỗ thiếu và thử trên trình duyệt.
- **Làm cuối:** 14, 15.
- **Thứ tự:** nền kiểm thử → 02 → 03 → 04 → 05 → 06 → 07 → 08 → 01, 09, 10 → 11, 12 → 13 → 14 → 15.
- **Quyết định:** D1–D9 và C1–C4 đã duyệt.

### Những điều phát hiện khi đọc code

| # | Phát hiện | Ảnh hưởng |
|---|---|---|
| F1 | `.env` đang trỏ `MAIL_HOST` tới Gmail, không phải Mailpit | Khi nhóm 03 bật email nghiệp vụ, tài khoản demo `@demo.giasu.vn` sẽ nhận thư thật. Phải chặn trước khi làm nhóm 03 |
| F2 | `Notifier` của booking, payment và care gọi REST sau commit. Lỗi thì chỉ ghi log, trừ nhắc lịch bù và đóng phạt trong `Incidents.remind` có gửi lại | Mất thông báo khi notification-service tắt. Riêng tutor và assessment đã đi qua Outbox và Kafka |
| F3 | `notification-service` có API gửi email nhưng ba `Notifier` trên không dùng. Thông báo nghiệp vụ hiện chỉ có trên web | P04 và P14 yêu cầu cả web lẫn email được chấp nhận |
| F4 | Hạn 24 giờ và 72 giờ tính ngay lúc bấm nút hoặc mở vụ, dù thông báo có tới hay không | Sai P04, P11, P14 |
| F5 | Lệnh tua đồng hồ chạy job từng service rồi đi tiếp, không chờ sự kiện Kafka | Nếu hạn chỉ được đặt sau khi gửi thư, đồng hồ có thể nhảy qua hạn đó. Phải xử lý trong nhóm 04 |
| F6 | `ExpLedger.adjust` đảo điểm khi booking không còn trả một sự kiện | `is_test` tận dụng được. Nhưng nếu dùng cách này để "tạm dừng xét", điểm sẽ bị trừ, nên cần trạng thái tạm dừng riêng |
| F7 | Dữ liệu mẫu có 64 câu, tất cả là Toán lớp 9. 27 nhóm môn và cấp đã có chủ đề, 26 nhóm chưa có câu nào | Đủ 60 câu mỗi nhóm nghĩa là soạn hơn 1.500 câu |
| F8 | Chưa có cơ chế admin tạm chặn đơn mới của một gia sư. Hiện chỉ có chặn khi Hạng phải xét lại và hủy buổi theo danh sách | Thiếu so với P11, P18 |
| F9 | `web/tests/e2e` chỉ có README | Phải dựng từ đầu |
| F10 | `.env` không có biến khóa AI nào | Chỉ thử được chế độ mô phỏng cho tới khi bạn thêm khóa |
| F11 | Hủy và hoàn toàn bộ kỳ gia hạn không thấy xóa `renewal_qualified_at` (hủy một buổi thì đúng là không đảo) | Có thể sai K27 (phải đảo +50). Viết test trước để xác nhận |
| F12 | `JAVA_HOME` trỏ JDK 21, dự án cần từ 25 | Đặt `JAVA_HOME` về JDK 27 trong từng lệnh Maven, không đổi cài đặt của máy |

## 2. Quyết định đã duyệt

Người dùng duyệt toàn bộ cột "Đề xuất" và C1–C4 ngày 2027-01-01. Codex đã phản biện kế hoạch; các điểm được nhận nằm ở phần 9 và **có hiệu lực cao hơn** phần 5 khi khác nhau.

| # | Vấn đề | Đề xuất | Lý do |
|---|---|---|---|
| D1 | Email nghiệp vụ gửi cho ai | Địa chỉ `@demo.giasu.vn` luôn đi vào Mailpit. Tài khoản khác dùng SMTP trong `.env` | Không gửi thư thật tới địa chỉ demo (F1), vẫn demo được email thật |
| D2 | Loại thông báo nào kèm email | Có hạn hoặc liên quan tiền, lịch: chờ nghiệm thu, báo vắng, vụ việc, chốt lịch, đổi hoặc hủy buổi, nhắc 60 và 30 phút, gia hạn, hoàn tiền, chi trả. Còn lại chỉ web | Tránh gửi quá nhiều thư |
| D3 | Điểm bắt đầu hạn 24 và 72 giờ | Lúc cả thông báo web đã ghi và SMTP đã nhận thư, lấy thời điểm muộn hơn. Gửi hỏng thì chưa tính hạn | Đúng nguyên văn P04, P11, P14 |
| D4 | Phát hiện thư bị trả lại sau khi gửi | Admin bấm "Email bị trả lại" trên thông báo. Chưa tự đọc hộp thư | SMTP không báo trả lại tức thì. Tự đọc hộp thư cần thêm quyền truy cập Gmail |
| D5 | Nhóm 05: làm lại phần bạn từng chọn bỏ (báo cáo, bù giờ, lịch sử sửa) | Làm đủ | `task.md` nay yêu cầu, khớp P04 và P08 |
| D6 | Hoàn tiền theo số phút thiếu sau khi admin kết luận (P08, K12) | Làm, là bước cuối của nhóm 05 | Hiện "lỗi gia sư" hoàn cả buổi, cao hơn mức P08 cho phép. Đụng tới tiền nên cần bạn đồng ý |
| D7 | Tệp bằng chứng | Tải trực tiếp PDF, JPG, PNG, 10 MB mỗi tệp, 5 tệp mỗi lần. Video vẫn nộp bằng liên kết | Đúng P14. Video trong database sẽ làm đầy ổ của EC2 |
| D8 | Ngân hàng câu hỏi | Soạn đủ 60 câu cho từng nhóm, nạp ở trạng thái `PENDING` để bạn duyệt. Làm Toán, Văn, Anh trước | P16, P17 cấm dùng câu AI chưa có người duyệt |
| D9 | Thư viện kiểm thử trình duyệt | Thêm `@playwright/test` vào `devDependencies` | Chưa có công cụ E2E nào trong dự án |

14 quyết định của nhóm 02 đã chốt trong [kế hoạch địa điểm học](2026-12-24-teaching-range.md), không hỏi lại. Nhóm đó thêm dependency `maplibre-gl`.

## 3. Nguyên tắc chung

- Nhánh `feature/phase-1-completion`, tách từ `feature/profile-redesign`. Commit cục bộ theo từng bước. Không push, không deploy.
- Không sửa migration cũ. Số migration dưới đây là dự kiến, xem lại số tiếp theo trước khi tạo.
- Mỗi bước gồm: test thất bại trước, sửa code, test đạt, cập nhật tài liệu liên quan, commit.
- Sửa logic lịch hoặc tiền thì chạy `*PostgresTest` với Docker bật và kiểm tra không có test bị bỏ qua.
- Sao lưu database của stack `giasu` trước lần nâng cấp đầu tiên. Không chạy `down -v`.
- Chỉ tick một mục trong `task.md` khi có bằng chứng. Mục chưa thử được ghi rõ lý do.
- Tiến độ ghi ở `.superpowers/phase1-progress.md`.

### Migration dự kiến

| Service | File | Nội dung |
|---|---|---|
| tutor | V13, V14 | phạm vi nhận dạy; cờ gian lận |
| identity | V10 | sổ địa chỉ |
| booking | V14 → V19 | địa điểm học; thời điểm thông báo hợp lệ; báo cáo buổi; cam kết bù; tệp bằng chứng và tạm chặn gia sư; `is_test` |
| notification | V4 | trạng thái gửi theo kênh, bảng `outbox` |
| care | V13 | bảng `outbox` (care-service chưa có) |
| payment | V15 | hoàn theo số phút thiếu (nếu duyệt D6) |

## 4. Bước nền (làm trước)

1. Sao lưu database, chạy `verify` cho backend và đối tác giả lập, chạy test, typecheck và build web. Ghi lại số test đạt, lỗi, bị bỏ qua làm mốc so sánh.
2. Tạo `infra/compose.e2e.yaml`: project `lumi-e2e`, volume và cổng riêng, Mailpit, `AI_PROVIDER=mock`, không có khóa VNPAY, SePay, PayPal.
3. Cài Playwright và viết một luồng đăng nhập cho bốn vai trò.

Docker trên máy có khoảng 7,7 GB RAM. Khi chạy stack E2E thì dừng stack `giasu` bằng `stop`, dữ liệu giữ nguyên.

**Xong khi:** có số liệu mốc, stack E2E dựng lại được từ đầu và thư chỉ vào Mailpit.

## 5. Từng nhóm

### 02. Bản đồ và phạm vi nhận dạy — 12 mục, viết mới

Làm đúng các bước 1–7 của [kế hoạch địa điểm học](2026-12-24-teaching-range.md), mỗi bước một commit:

1. `PlacePicker` → 2. phạm vi của gia sư → 3. tìm kiếm và gợi ý → 4. sổ địa chỉ → 5. đặt học, gia hạn, đổi sang trực tiếp → 6. đổi địa điểm và vụ việc `PLACE` → 7. thử toàn luồng.

Bổ sung: bắt buộc khai phạm vi khi gửi duyệt hồ sơ dạy trực tiếp (Q6) làm ở bước 2.

**Xong khi:** đạt mọi dòng "Xong khi" và danh sách test của kế hoạch đó, kể cả khi từ chối GPS và chặn tải bản đồ.

### 03. Thông báo và email — 6 mục, viết mới

**Hiện trạng:** F1, F2, F3. `Outbox`, `OutboxRelay`, `EventRetry`, `ProcessedEvents` có sẵn trong `common-core`.

1. `Notifier` của booking, payment và care ghi `Outbox` topic `notification.requests` trong cùng transaction, giữ nguyên chữ ký `send(...)` để không phải sửa từng nơi gọi. Bỏ tham số `undelivered` cùng nơi dùng nó nếu không còn cần.
2. `notification-service` nhận sự kiện, chống lặp bằng `ProcessedEvents`, ghi thông báo và bảng `deliveries`: người nhận, kênh `WEB` hoặc `EMAIL`, trạng thái, số lần thử, lần thử tiếp theo, thời điểm thành công, lỗi.
3. Job gửi email, thử lại với khoảng chờ tăng dần. Khoảng chờ dùng giờ thật; thời điểm thành công dùng `AppTime`. Địa chỉ lấy từ API nội bộ mới của identity-service, không lưu vào sự kiện hoặc log.
4. Định tuyến email theo D1.
5. Trang admin: thông báo còn tồn và lỗi, nút gửi lại.
6. Nội dung nhắc lịch: giờ học, nút vào phòng online hoặc phường, nút mở buổi học, liên hệ hỗ trợ. Địa chỉ đầy đủ chỉ hiện trong trang buổi học (Q10).
7. Dời một buổi và đổi giờ học trong kỳ đều đã đặt lại `reminded_60_at`, `reminded_30_at`. Chỉ thêm test nhắc lại theo giờ mới cho cả hai bên.

**Test:** tắt notification-service rồi bật lại, sự kiện lặp, SMTP lỗi rồi thành công, nghiệp vụ rollback thì không có thông báo, nhắc lại sau khi dời lịch, người khác không đọc được.

### 04. Hạn nghiệm thu và khiếu nại — 8 mục, viết mới, cần nhóm 03

**Hiện trạng:** F4, F5. `autoConfirm` đã kiểm tra `started_at` và vụ việc đang mở.

1. Notification phát sự kiện `NoticeDelivered` khi đủ điều kiện D3. Booking nhận và đặt hạn.
2. `confirm_deadline`, `absent_deadline`, `evidence_deadline` được trống khi đang chờ gửi. Rà mọi nơi đọc ba cột này, gồm `dispute`, `addEvidence`, `HoldSchedule.nextDue`, gợi ý kết luận và giao diện.
3. Khi hạn còn trống, người học vẫn xác nhận hoặc phản đối được, gia sư vẫn nộp bằng chứng được.
4. Không tự nghiệm thu khi thiếu báo cáo, thời gian bất thường chưa giải thích hoặc còn vụ việc. Phần báo cáo nối với nhóm 05.
5. Không tự xác nhận vắng khi thiếu nhật ký liên hệ hoặc chưa gửi được thông báo.
6. Email bị trả lại sau tự nghiệm thu: đánh dấu `CAN_XAC_MINH_LAI`. Khoản chưa chi thì khóa lại, khoản đã chi thì ghi rủi ro. Không xóa giao dịch.
7. Vụ việc có thư bị trả lại: admin phải ghi đã xem xét trước khi kết luận bất lợi vì gia sư không phản hồi.
8. Tua đồng hồ: ở mỗi mốc, chờ các service gửi hết sự kiện tồn rồi mới tính mốc tiếp theo, có giới hạn thời gian chờ và báo lỗi rõ khi quá hạn.
9. Buổi và vụ việc đang mở khi nâng cấp giữ nguyên hạn cũ.

**Test:** trước, đúng và sau hạn; lỗi rồi thành công; gửi trùng; trả lại muộn khi chưa chi và khi đã chi; tua đồng hồ không nhảy qua hạn.

### 05. Báo cáo buổi học và bù thời lượng — 7 mục, viết mới

**Hiện trạng:** chỉ có `started_at`, `completed_at`, `early_end_by`, `early_end_note`.

1. Bảng `session_reports`, chỉ thêm phiên bản, không sửa: nội dung, giờ thực tế khai báo, giờ máy chủ, lý do kết thúc sớm, thỏa thuận thời lượng, người sửa, lý do sửa. EXP vẫn chỉ dựa trên giờ máy chủ.
2. Kết thúc trước bắt đầu bị từ chối. Giờ khai lệch với giờ máy chủ phải có giải thích thì mới được tự nghiệm thu.
3. Bảng `makeup_minutes`: buổi thiếu, số phút, buổi nhận bù, phản hồi của người học, số phút đã xác nhận.
4. Giao diện báo cáo, lịch sử sửa và cam kết bù cho hai bên và admin.
5. Bù không tạo buổi, học phí hay EXP mới.
6. Cam kết chưa thực hiện thì giữ nguyên trạng thái; người học bấm "Yêu cầu kiểm tra" để mở vụ việc.
7. Nếu duyệt D6: kết luận "hoàn một phần" theo số phút thiếu / 120 × giá buổi, làm tròn đồng, không quá giá buổi. Phần còn lại chia theo tỷ lệ phí của đơn. Đã xác nhận bù thì không hoàn, đã hoàn thì không xác nhận bù.

**Test:** K12, K21, K28, K29, K30, K38. Nếu làm bước 7, thêm test đối chiếu sổ cái trước và sau khi chi.

### 06. Bằng chứng và gia sư mất liên lạc — 7 mục, viết mới

**Hiện trạng:** bằng chứng là liên kết `https`. Nhật ký liên hệ `case_contacts` đã có. care-service đã có cách kiểm tra loại tệp và xóa sau 90 ngày để làm mẫu.

1. Đưa phần nhận diện loại tệp của care vào `common-core`, dùng chung cho booking.
2. Bảng `case_files`, API tải lên và tải xuống. Hai bên, CSKH và admin của vụ việc mới xem được. Mọi lần bổ sung đều có dấu vết.
3. Xóa nội dung tệp sau 90 ngày kể từ mốc muộn hơn giữa đóng kỳ và đóng vụ, giữ lại tên, dung lượng, ngày xóa.
4. Vụ việc hiện số lần đã liên hệ gia sư trong 24 giờ đầu, kèm kênh và kết quả. Chưa đủ 2 lần thì cảnh báo CSKH và admin.
5. Mốc 24 giờ chỉ để theo dõi liên lạc, tách khỏi hạn 72 giờ và không tự kết luận.
6. Admin tạm chặn và gỡ chặn đơn mới của gia sư (F8), có lý do và lịch sử. Áp dụng khi gửi yêu cầu, gửi kế hoạch, gia hạn. Đơn đang học và tiền của đơn khác không đổi.
7. Bổ sung test cho hủy theo danh sách, gồm cả kỳ gia hạn đã trả tiền (K17).

### 07. Chống gian lận EXP — 6 mục, viết mới

**Hiện trạng:** F6, F11. `is_test` chưa có trong booking.

1. Viết test K27. Nếu đúng là lỗi thì sửa.
2. `plans.is_test`, chỉ admin đặt, có lịch sử. Loại khỏi mọi con số của `ExpSourcesController`, gồm cả `recent_learners` và `open_issues`, và khỏi số liệu công khai.
3. Phát hiện dấu hiệu: trùng số điện thoại, trùng tài khoản nhận tiền giữa người học và gia sư hoặc giữa nhiều người học của một gia sư, chuỗi gia hạn dày bất thường. Service sở hữu dữ liệu tự so sánh, chỉ trả kết quả trùng, không trả số tài khoản.
4. Cờ gian lận có căn cứ, trạng thái đang xét, xác nhận hoặc gỡ. IP không được dùng làm căn cứ.
5. Đang xét: sổ EXP không cộng, không trừ các sự kiện liên quan và Hạng không được nâng. Tiền không bị giữ.
6. Gỡ cờ thì cộng phần còn thiếu, xác nhận thì đảo điểm. Đồng bộ nhiều lần cho cùng kết quả.
7. Màn hình admin trong khu vực Hạng.

**Test:** K19, K27, đồng bộ lặp ở từng trạng thái cờ.

### 08. Ngân hàng câu hỏi — 4 mục, soạn dữ liệu

**Hiện trạng:** F7.

1. Script thống kê theo môn, cấp, chủ đề, độ khó và trạng thái.
2. Script kiểm tra: câu trùng, đáp án trùng nhau, thiếu lời giải, lệch độ khó, LaTeX lỗi.
3. Soạn theo D8, mỗi nhóm một commit. Thứ tự: Toán, Văn, Anh → Lý, Hóa, Sinh → Sử, Địa. Câu tự soạn, không chép từ sách hay trang luyện thi.
4. Câu tính toán được kiểm tra lại bằng phép tính độc lập.
5. Sinh nhiều đề liên tiếp cho một nhóm đủ câu, đo tỷ lệ trùng, kiểm tra xáo đáp án và thông báo khi thiếu câu.

**Xong khi:** mỗi nhóm có ít nhất 60 câu qua được script. Câu chỉ được dùng trong đề sau khi bạn duyệt.

### 01. Hồ sơ và đăng nhập mạng xã hội — 9 mục, nghiệm thu

**Hiện trạng:** nhiều dòng của mục 16.11 đã có test. Còn mở: 58, 59, 60, 62.

1. Dựng lại service, đi qua 27 dòng của mục 16.11 trên trình duyệt ở 360, 768, 1024 và 1280px.
2. Thử nguồn ảnh chậm, lỗi và ngoài danh sách bằng máy chủ giả trên stack E2E.
3. Tua sang 2027, kiểm tra nhãn 3 thành 4 năm.
4. Tạo 100 kế hoạch trên stack E2E, đo thời gian và đếm request.
5. **Bạn làm:** đăng ký, đăng nhập lại, liên kết email trùng bằng tài khoản Google và Facebook thật. Tôi chuẩn bị danh sách bước để bạn đánh dấu.

### 09. Luồng đặt học — 9 mục, nghiệm thu

**Đã có test:** giành một khung giờ, chặn trùng, giữ lịch khi sửa lịch rảnh, hết hạn giữ chỗ, tiền đến muộn, đổi lịch, gia hạn, hủy sớm và muộn, vắng, đóng phạt, quá hạn chọn lịch bù.

**Cần thêm hoặc xác nhận:**
- Một học sinh đặt nhiều gia sư trùng giờ, hai gia sư chốt cùng lúc.
- Đúng mốc 59 và 60 phút; buổi thực tế kết thúc muộn không làm đổi lịch khác.
- Đồng thời: chấp nhận với hết hạn; từ chối với đổi lịch; xác nhận thanh toán với hết hạn giữ chỗ và đổi lịch.
- Gia hạn khi kỳ trước còn vụ việc hoặc buổi chưa bù.
- Sau mỗi tình huống đồng thời, đối chiếu trạng thái buổi với sổ tiền.

### 10. Thanh toán và tài chính — 11 mục, nghiệm thu

**Đã có test:** webhook trùng, sai tiền, tiền muộn, hai giao dịch cùng lúc, VNPAY, SePay, PayPal bằng máy chủ giả, chốt ngày 8, chi ngày 10, chi lỗi hoặc mất phản hồi, thu hồi sau kháng nghị, thu bù và hoàn chênh lệch.

1. Chạy lại toàn bộ test, bổ sung mốc ngay trước và sau 72 giờ, buổi cuối tháng.
2. Đối chiếu tự động từng giao dịch với sổ cái, doanh thu, thu nhập gia sư và nội dung file Excel sau khi chạy `infra/demo/one-month.mjs --all` trên stack E2E.
3. Kiểm tra sandbox thật: `.env` có đủ giá trị cho VNPAY, SePay và PayPal, nhưng tôi chưa thử còn hiệu lực hay không. Thử kết nối trước; bước nào cần đăng nhập hoặc chuyển khoản trên trang của họ thì để bạn làm.
4. IPN của VNPAY không tới được máy local nên chỉ kiểm tra bằng tra soát. Webhook SePay Test mode thử được ở local qua SePay CLI (README) khi có tài khoản đã đăng nhập.

### 11. AI và khảo thí — 8 mục, nghiệm thu

**Đã có test:** nguồn trả lời, ngoài phạm vi, chuyển CSKH, che dữ liệu riêng, giới hạn lượt, tắt AI, lưu và nộp bài đồng thời, so sánh đầu và cuối kỳ. Có `RetrieverEvalTest` để đo.

1. Kiểm tra bộ câu hỏi mẫu có khoảng 30 câu theo P17, bổ sung nếu thiếu, ghi lại độ chính xác.
2. Thêm test cho trần chi phí, phản hồi quá hạn, câu AI sinh sai và câu nháp không vào đề, nếu rà thấy thiếu.
3. Thử trên trình duyệt: ngắt mạng, tải lại trang, hết giờ, nộp trên hai tab.
4. Kiểm tra quyền xem kết quả của gia sư khác và lịch sử qua nhiều lần gia hạn.
5. **Cần bạn:** khóa API và mức chi tối đa để thử nhà cung cấp thật (F10).

### 12. Chăm sóc khách hàng — 8 mục, nghiệm thu

**Đã có test:** vòng đời phiếu, phân công, chuyển người, quyền xem, tệp, xóa sau 90 ngày, chuyển thành vụ việc, FAQ, báo cáo.

1. Đối chiếu từng tiêu chí của `CUSTOMER-SUPPORT-PLAN.md` với test, lấp chỗ thiếu.
2. Thử hai trình duyệt cùng lúc: chat trực tuyến, một bên ngoại tuyến, số tin chưa đọc.
3. Kiểm tra liên kết hai chiều phiếu và vụ việc sau kết luận và kháng nghị.
4. Xác nhận CSKH bị từ chối ở mọi API quyết định tiền, vi phạm và Hạng.
5. Tính lại số liệu báo cáo từ dữ liệu gốc để đối chiếu.

K48 (4 tầng chăm sóc) đã bị bỏ theo migration `V6__retire_care_tiers`. Ghi vào danh sách thay đổi phạm vi, không làm lại.

### 13. E2E toàn hệ thống — 8 mục, viết mới

1. Bốn luồng chính theo vai trò, mỗi luồng tự tạo dữ liệu nên chạy lại được.
2. Một luồng xuyên vai trò, đối chiếu trạng thái, quyền, thông báo và số tiền ở từng tài khoản.
3. Bảng NT01–NT26 và K01–K49 tại `docs/acceptance/phase-1.md`: kết quả, bằng chứng, mục đổi phạm vi.
4. Lỗi tìm được có test hồi quy rồi mới sửa.

Luồng E2E viết dần ngay khi xong mỗi nhóm, không dồn tới cuối. CI chưa chạy E2E trong giai đoạn này.

### 14. Hiệu năng và bảo mật — 12 mục

**Hiệu năng**
1. Script tạo dữ liệu nhỏ và lớn trên stack E2E. Đo thời gian, số truy vấn, dung lượng trước khi sửa.
2. Phân trang và lọc ở backend cho danh sách duyệt hồ sơ (`findByStatus` hiện trả toàn bộ).
3. `PlanCards`: chỉ tải buổi học cần cho thẻ, phân trang kỳ đã đóng.
4. `ExpSyncJob`: hỏi booking danh sách gia sư có thay đổi từ lần trước, vẫn đồng bộ đủ định kỳ để bù phần sót.
5. Xem truy vấn chậm, thêm index khi số đo chứng minh cần.
6. Kiểm thử tải trên stack E2E. **VPS:** chỉ đo khi bạn cho phép và chỉ định máy thử nghiệm.

**Bảo mật**
1. Test ma trận quyền: mọi endpoint × bốn vai trò × chủ sở hữu và người ngoài.
2. Phiên hết hạn, đăng xuất, tài khoản bị khóa.
3. Quyền xem ảnh, địa chỉ, liên hệ, bằng chứng, thông tin nhận tiền.
4. Chạy các luồng rồi quét log tìm mật khẩu, token, email, số điện thoại, địa chỉ.
5. Kiểm tra API đồng hồ demo và đặt lại dữ liệu không tồn tại khi tắt profile `demo`.
6. Sao lưu, phục hồi vào project Docker riêng, so số dòng và tổng tiền.

### 15. Tài liệu và nghiệm thu cuối — 8 mục

1. README, `docs/api/README.md`, Postman, `domain-map.md`, `flows.md`, `erd.md` và sơ đồ.
2. Danh sách câu cần sửa trong DOCX tại `docs/acceptance/docx-changes.md`. Không sửa file DOCX.
3. Dữ liệu demo cho các tình huống mới, chỉ thêm, không xóa.
4. Chạy lại toàn bộ kiểm tra của bước nền, so với số liệu mốc.
5. Báo cáo cuối: đạt, lỗi còn mở, chưa xác minh, chuyển giai đoạn sau.

## 6. Phụ thuộc

```text
Bước nền ──► 02 ──► 03 ──► 04 ──► 05 ──► 06 ──► 07 ──► 01, 09, 10 ──► 11, 12 ──► 13 ──► 14 ──► 15
                                                  08: độc lập, làm khi nhóm khác đang chờ
```

- 04 cần trạng thái gửi của 03. Điều kiện "có báo cáo" của 04 hoàn tất ở 05.
- Phần địa chỉ trong nhắc lịch của 03 cần địa điểm học của 02.
- 09 và 10 chạy sau 04–07 vì các nhóm đó đổi hạn, trạng thái và tiền.

## 7. Rủi ro

| Rủi ro | Cách giảm |
|---|---|
| Gửi thư thật tới địa chỉ demo | Làm D1 và test định tuyến trước khi bật email nghiệp vụ. Stack E2E chỉ có Mailpit |
| Hạn trống làm lỗi nơi khác đang coi là luôn có | Tìm mọi nơi đọc ba cột hạn, test nâng cấp với dữ liệu cũ |
| Thư không gửi được thì buổi chờ mãi, gia sư chậm nhận tiền | Trang thông báo tồn, cảnh báo admin, người học vẫn tự xác nhận được |
| Đổi luồng thông báo làm mất hoặc lặp thông báo cũ | Giữ API cũ tới khi cả ba service chuyển xong |
| Sai tiền khi thêm hoàn một phần | Làm riêng một bước, đối chiếu sổ cái |
| Hạn mức Pro hết giữa chừng | Commit nhỏ, ghi tiến độ. Phiên làm tiếp từ file tiến độ |

## 8. Việc cần bạn

| Nhóm | Việc |
|---|---|
| 01 | Thử bằng tài khoản Google và Facebook thật |
| 08 | Duyệt câu hỏi |
| 10 | Các bước cần đăng nhập hoặc chuyển khoản trên sandbox; cho phép thử webhook trên EC2 |
| 11 | Khóa AI và mức chi tối đa |
| 14 | Chỉ định và cho phép đo trên VPS thử nghiệm |

Các nhóm khác không phải chờ những việc này.

## 9. Bổ sung sau phản biện của Codex

### Quyết định thêm

| # | Nội dung |
|---|---|
| C1 | Video bằng chứng nộp bằng liên kết. Tải trực tiếp chỉ PDF, JPG, PNG theo P14 |
| C2 | Sửa giờ học hoặc thỏa thuận bù trong lúc chờ nghiệm thu thì thông báo lại và tính lại 24 giờ. Thư bị trả lại khi hạn chưa hết thì dừng hạn tới khi gửi được |
| C3 | Kỳ có buổi hủy toàn phần không mở nhận xét, đúng P07 và P12. Chỉ áp dụng cho kỳ đóng từ nay về sau |
| C4 | Dấu hiệu gian lận: trùng số điện thoại, trùng tài khoản nhận tiền, từ 3 lần gia hạn trong 90 ngày. Chỉ tạo yêu cầu xem xét. Tạm dừng EXP của đơn liên quan và việc nâng Hạng của gia sư |

### Yêu cầu bắt buộc theo nhóm

- **Bước nền:** bảng truy vết 123 mục, trạng thái Đạt, Không đạt, Chưa chạy, Chờ người dùng, Đổi phạm vi. Mỗi thay đổi schema phải cập nhật `demo/reset.sql`, dữ liệu mẫu và `one-month.mjs` trong cùng nhóm. Chạy kịch bản một tháng hai lần từ dữ liệu sạch phải ra cùng số tiền.
- **03:** mỗi yêu cầu thông báo có khóa duy nhất gồm đối tượng, mục đích, người nhận, lần phát sinh. Mỗi khóa và kênh có một dòng gửi. Worker nhận việc độc quyền và lấy lại được việc bỏ dở. SMTP có thể gửi lặp, nhưng một khóa chỉ phát sinh một lần tính hạn. Email không chứa lý do do người dùng nhập, địa chỉ, số điện thoại; chỉ dẫn vào trang có kiểm tra quyền. Mailpit hỏng thì không chuyển sang SMTP thật.
- **04:** `NoticeDelivered` mang khóa trên. Booking chỉ đặt hạn khi khóa còn hiệu lực, đúng người phải nhận và trạng thái còn phù hợp. Có hàng chờ xác minh cho buổi thiếu báo cáo, thiếu nhật ký liên hệ hoặc không gửi được thông báo, admin kết luận từ đó. Đánh dấu thư bị trả lại lưu người, lúc, lý do. Khoản chưa chi: khóa. Đang chi: chờ kết quả rồi áp dụng lại. Đã chi: ghi rủi ro. Admin kết thúc xác minh thì mở khóa hoặc chuyển vụ việc.
- **04, dữ liệu cũ:** buổi đã có kết quả giữ nguyên. Buổi đang chờ có hạn chưa hết thì gửi lại thông báo và tính lại hạn. Vụ việc đang mở cũng vậy. Buổi kết thúc trước nâng cấp không đòi báo cáo.
- **04, tua đồng hồ:** mỗi mốc phải chờ cả Outbox và consumer xử lý xong. Thư chờ thử lại được báo ra, không chặn tua. Có giới hạn thời gian và số vòng.
- **05:** trước D6 phải có bảng kết quả buổi → đóng kỳ → nhận xét → EXP → Hạng → tiền. Thêm kết quả buổi "hoàn một phần do lỗi gia sư": không +10, nằm trong mẫu số lỗi; kỳ có buổi này không +30 và không giúp +50 nhưng vẫn mở nhận xét. Tổng phút bù phân bổ trên một buổi nhận bù không vượt số phút dạy thêm. Xác nhận bù và kết luận hoàn khóa cùng dữ liệu nên chỉ một bên thành công.
- **05, D6:** hoàn một lần trên tổng tiền của buổi, làm tròn một lần, trừ từ khoản thu mới nhất. Xử lý trường hợp nhiều khoản thu, đã giảm giá, đang chi, đã chi, kháng nghị đổi kết luận.
- **06:** tải từng tệp một, server đếm tối đa 5 tệp mỗi lần nộp. Xóa sau 90 ngày phải kiểm tra lại vụ chưa được mở lại. Ghi nhật ký tải tệp. Tạm chặn gia sư: chặn yêu cầu mới và việc gửi kế hoạch; kế hoạch đã gửi vẫn thanh toán được trong hạn giữ chỗ.
- **07:** loại `is_test` khỏi cả nhận xét công khai và cả hai đầu quan hệ gia hạn. Kiểm tra cờ ngay trong transaction duyệt Hạng.
- **08:** báo cáo tách số câu đã soạn, đã kiểm tra tự động, đã duyệt, đủ để sinh đề. Chỉ câu đã duyệt mới tính là dùng được.
- **11, 14:** ghi cách đo và tiêu chí đạt trước khi tối ưu; không có yêu cầu tuyệt đối thì dùng mốc ban đầu và "không kém đi".
