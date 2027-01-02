# Nghiệm thu giai đoạn 6: thi và kiểm tra

Ngày 02/01/2027, nhánh `feature/phase-6-exams`, tách từ `develop`. Chưa đẩy lên GitHub, chưa triển khai lên server.

Kế hoạch: [2027-01-02-phase-6-exams.md](../superpowers/plans/2027-01-02-phase-6-exams.md). Yêu cầu: `task.md` trên máy người dùng, mục 6.1 đến 6.9. Bản thử thư viện trước khi viết phần nhập đề: [2027-01-phase-6-import-trial.md](2027-01-phase-6-import-trial.md).

Trạng thái: **Đạt** là đã chạy và thấy kết quả. **Chưa chạy** là có code nhưng chưa kiểm theo cách đó. **Chờ người dùng** cần thiết bị, tài khoản hoặc server. **Đổi phạm vi** là bỏ hoặc làm khác theo quyết định ghi trong kế hoạch.

## Kết quả kiểm tra

| Kiểm tra | Kết quả |
|---|---|
| Typecheck, test, build web | Đạt, 426 test |
| `mvn -B -f server/pom.xml verify`, PostgreSQL thật qua Testcontainers | Đạt 1278 test, không bỏ qua test nào. Sau đó thêm một test và sửa thống kê; assessment-service chạy lại theo thứ tự lớp đảo ngược, đạt 557 |
| E2E toàn bộ trên `lumi-e2e` | Đạt 61 trong 62 ở lượt chạy một mạch trên code cuối. `classroom.spec.ts:156` hỏng vì test đo trang đúng lúc thanh đồng hồ demo tải lại trang, cũng là lỗi chưa rõ nguyên nhân ghi ở giai đoạn 5. Đã sửa test, chạy lại cả tệp đạt 4 trong 4, rồi riêng test đó đạt 5 trong 5 lần |
| Phân quyền mọi endpoint (`permissions.spec.ts`) | Đạt, 558 endpoint; 359 endpoint được so với bảng API |
| Nâng cấp bản sao database `assessment_db` trên máy từ V22 lên V35 | Đạt: 13 migration chạy hết, 1641 câu hỏi không đổi nội dung, chủ đề, độ khó. Bản sao không có bài kiểm tra nào, nên bài đã giao, đang làm, đã chấm và báo cáo chỉ được kiểm bằng dữ liệu dựng ở V9 (`LegacyDataPostgresTest`) và V22 (`UpgradePostgresTest`) |
| Codex review code, đợt A (T1–T8) | 23 lỗi, đã xử lý |
| Codex review code, đợt B (T9–T17) | 20 lỗi, đã sửa, mỗi lỗi có test |
| Codex review code, đợt C (T18–T24) | **Chưa chạy**: tài khoản Codex hết hạn mức tới 08/01/2027 08:17. Claude tự soát thay, yếu hơn vì cùng người viết. Tìm được một lỗi: thống kê của đề giao trước giai đoạn 6 trả lỗi 500, đã sửa kèm test |

## Độ chính xác khi nhập đề

Bộ đề tự soạn ở `server/services/assessment-service/src/test/resources/imports`, kết quả chuẩn ở `expected/`. Chạy lại bằng `ImportAccuracyTest` và `exam-import.spec.ts`. Chi phí 0 đồng vì không gọi AI.

"Đúng nguyên văn" là nội dung và mọi phương án khớp từng chữ. **Đáp án sai mà không được đánh dấu: 0 ở mọi tệp.**

| Tệp | Tìm thấy câu | Đúng nguyên văn | Đáp án | Khác | Thời gian |
|---|---|---|---|---|---|
| Word, 40 câu | 40/40 | 40/40 | 40/40 | | dưới 0,03 giây |
| Word, ba phần | 5/5 | 5/5 | 5/5 | | dưới 0,03 giây |
| Word, bảng và ảnh | 2/2 | 2/2 | 2/2 | bảng 1/1, ảnh 1/1 | dưới 0,03 giây |
| Word, công thức | 10/10 | 10/10 | | công thức 20/20 | dưới 0,03 giây |
| PDF chữ, 40 câu | 40/40 | 40/40 | 40/40 | | 1,6 giây |
| PDF chữ, ba phần | 5/5 | 5/5 | 5/5 | | 0,4 giây |
| PDF chữ, bảng và ảnh | 2/2 | 1/2 | 2/2 | bảng 0/1, ảnh 1/1 | 0,4 giây |
| Bản quét nghiêng | 6/6 | 3/6 | 6/6 | bỏ qua dấu: 6/6 | 2,2 giây |
| Bản quét đen trắng | 6/6 | 3/6 | 6/6 | bỏ qua dấu: 6/6 | 1,5 giây |
| Ảnh rõ | 6/6 | 3/6 | 6/6 | bỏ qua dấu: 6/6 | 1,7 giây |
| Ảnh nghiêng, lệch phối cảnh | 6/6 | 1/6 | 0/6 | báo thiếu đáp án | 1,4 giây |
| Ảnh tối và mờ | 6/6 | 3/6 | 0/6 | báo thiếu đáp án | 1,5 giây |

- Số câu phải sửa tay là số câu không đúng nguyên văn: 0 với Word, 1 với PDF chữ, 3 đến 5 trong 6 câu với bản quét và ảnh.
- Bảng trong PDF ra thành các dòng chữ và được đánh dấu cần xem.
- Bản quét và ảnh do test vẽ ra rồi làm nghiêng, tối, mờ. Chưa có ảnh chụp thật.

## Luồng nghiệm thu

| Luồng | Trạng thái | Nơi kiểm |
|---|---|---|
| Xuyên suốt: nhập Word, rà soát, lưu kho, giao hai lớp, thi trên khung điện thoại, mất mạng, tự nộp, chấm tự luận, trả bài, mở đáp án, xem xét điểm, sổ tay, luyện câu tương tự; sau mỗi bước so bảng điểm, thống kê và quyền | **Đạt** | `exam-phase6.spec.ts` |
| Năm dạng câu hỏi, điểm từng phần và làm tròn so với bảng tính tay | **Đạt** | test chấm điểm của assessment-service, `exams.spec.ts` |
| Soạn đề có ngữ liệu chung, công thức, ảnh; đổi dạng, hoàn tác, tải lại | **Đạt** | `composer.spec.ts` |
| Nhập Word, PDF, ảnh; đối chiếu bản gốc; nhập lại giữ phần đã sửa | **Đạt** | `imports.spec.ts`, `exam-import.spec.ts` |
| Giữ nguyên trang đề kèm phiếu trả lời; che đáp án trước khi giao | **Đạt** | `paper.spec.ts` |
| Kho đề và câu hỏi: thư mục, thùng rác, phiên bản, trùng câu, giao khi chưa có lớp | **Đạt** | `library.spec.ts` |
| Xuất Word có đáp án rồi nhập lại ra cùng đề; bản in A4 | **Đạt** | `export.spec.ts`; đã mở bằng Word 16: đủ công thức và bảng |
| Mã đề, thi lại, điểm chính thức, hai tab, tab cũ không ghi vào lượt mới | **Đạt** | `retakes.spec.ts`, `keeping.spec.ts`, `RetakePostgresTest` |
| Chấm theo tiêu chí, trả bài, yêu cầu xem lại điểm | **Đạt** | `grading.spec.ts` |
| Ghi lúc rời trang khi gia sư bật, học sinh được báo trước | **Đạt** | `watch.spec.ts` |
| Sổ tay lỗi sai: gom câu, luyện lại, nắm vững, đóng đáp án thì câu biến mất | **Đạt** | `mistakes.spec.ts`, `MistakePostgresTest` |
| Nhắc ôn 18:00, mỗi ngày nhiều nhất một lần, chỉ nói số câu | **Đạt** | `review.spec.ts`, test nhắc ôn của assessment-service và notification-service |
| AI giả lập: phân tích lỗi có và không có bài làm, 5 câu tương tự, lấy từ ngân hàng khi không có AI | **Đạt** | `mistake-ai.spec.ts`, `MistakeAiPostgresTest`, test ai-service |
| Thống kê theo đề, phần, chủ đề, câu so với bảng tính tay | **Đạt** | `ExamStatsPostgresTest`, `stats.spec.ts` |
| Tốc độ sổ tay, 50 học sinh, mỗi người 2.000 câu trả lời | **Đạt** | Trung vị 85 ms, 90% dưới 114 ms trên máy phát triển |

## Chưa kiểm chứng

| Việc | Trạng thái | Cách kiểm tra |
|---|---|---|
| Codex soát đợt C | **Chờ người dùng** | Chạy `/codex-review-code` sau 08/01/2027, phạm vi `b3d9c6f^..HEAD` |
| Nhà cung cấp AI thật | **Chờ người dùng** | Mọi kết quả AI ở trên là giả lập. Chưa biết chất lượng phân tích và câu tương tự |
| Ảnh chụp bằng điện thoại thật, tốc độ nhận dạng chữ trên điện thoại | **Chờ người dùng** | Nhập một đề chụp ba trang |
| AI tắt, lỗi nhà cung cấp, hết lượt ở màn sổ tay | **Chưa chạy** | Chỉ có test máy chủ. Admin tắt AI rồi mở một câu sai: có lý do, vẫn luyện và lấy câu ngân hàng được |
| Toàn luồng chỉ bằng bàn phím, và trên mạng chậm | **Chưa chạy** | Mới thử chuyển câu bằng bàn phím trong trình soạn và mất mạng lúc thi |
| Mở tệp Word xuất ra bằng LibreOffice hoặc Google Docs | **Chưa chạy** | Mới thử Word 16 |
| RAM, ổ đĩa và thời gian nâng cấp trên server | **Chờ người dùng** | Sao lưu rồi đo khi triển khai |
| Cách viết tương đương và sai số của câu trả lời ngắn trong tệp Word xuất ra | **Đổi phạm vi** | Tệp chỉ ghi đáp án đầu tiên |

`task.md` còn để trống năm mục vì các việc trên: nghiệm thu 6.4, nghiệm thu 6.8, bộ đề mẫu và phần thử AI của 6.9, và kiểm tra bàn phím, mạng chậm.

## Giới hạn đã biết

- PDF trên 30 trang phải tách trước. Chữ đậm và nghiêng của Word không được giữ; đáp án gạch chân hoặc in đậm trong PDF không được nhận ra.
- Ảnh nằm trong đoạn văn dán từ Word không đi theo. Không dán được cả bảng đáp án vào phiếu trả lời.
- Hình vẽ bằng nét trong PDF không tự tách ra; gia sư dùng "Khoanh vùng".
- Câu tương tự chỉ đổi số trong một đề bài dài bị coi là trùng câu gốc và bị bỏ.
- Mốc rời trang của một tab bị đóng lúc mất mạng sẽ mất.
- Thời gian từng câu là ước tính. Thống kê đọc cả sổ tay của từng học sinh, cần bảng tóm tắt khi một đề giao cho hàng trăm lớp.

## Quyết định tự chốt khi làm

Những chỗ kế hoạch chưa nói rõ, đã chọn khi người dùng vắng mặt:

- Điểm "lượt đầu" luôn là lượt 1, kể cả khi bài viết của lượt đó còn chờ chấm.
- Điều kiện "thi lại khi dưới mức điểm" chỉ chọn được khi điểm mở ngay sau khi nộp, vì quyền thi lại sẽ làm lộ điểm đang ẩn.
- Sau khi trả bài, chỉ đổi điểm mới bắt buộc ghi lý do; đổi nhận xét thì không.
- Chỉ câu tự luận nhận ảnh bài làm.
- Đề giữ nguyên trang không trộn được với câu gõ tay hoặc câu từ ngân hàng. Tệp gốc không rời trình duyệt của gia sư.
- Tách hoặc gộp câu sau khi nhập sẽ đọc lại từ tệp, mất phần đã sửa tay ở hai câu đó; bản trước khi sửa nằm trong lịch sử.
- Sổ tay đóng trong lúc học sinh đang thi.
- Câu tự luận không có "câu tương tự" vì không có gì để kiểm đáp án.
- Một phiên câu tương tự tính là một lần làm đúng khi đúng từ 80%, cần ít nhất 3 câu.
- Bật nhắc ôn sau 18:00 thì bắt đầu từ hôm sau.
- Thống kê tính theo lượt nộp đầu tiên của mỗi lớp. Số "đã khắc phục" chỉ hiện từ 3 học sinh.

## Cần biết khi triển khai

- Sao lưu trước, rồi cập nhật ai, notification, assessment, gateway, web. Migration mới: `V23` đến `V35` của assessment-service.
- Nâng cấp rồi thì không quay lại bản assessment-service cũ được, vì câu hỏi chuyển sang cấu trúc mới. Muốn quay lại thì phục hồi bản sao lưu.
