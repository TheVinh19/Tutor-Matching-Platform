# assessment-service

Khảo thí mức 2 theo P16 trong `Tai lieu/Yeu_cau_du_an_gia_su.docx`. Cổng 8086, database `assessment_db`.

- Danh mục chủ đề theo môn, cấp và lớp (`topics`): admin thêm, đổi tên, ẩn, gộp; câu hỏi và CSV chỉ dùng chủ đề trong danh mục.
- Ngân hàng câu hỏi theo môn, cấp, chủ đề, độ khó (1–3). Admin thêm câu đã duyệt hoặc nhập CSV (tối đa 1000 dòng, lỗi dòng nào báo dòng đó, không nhập nửa chừng); gia sư thêm câu riêng, dùng được ngay trong bài của mình và không vào ngân hàng chung. Không chép đề có bản quyền; cột `source` ghi nguồn.
- Đề nháp (`drafts`): gia sư soạn từng câu, chép câu từ ngân hàng, đề và bài cũ của mình. Mỗi câu có `version`, cả đề có `revision`, nên hai tab chỉ đụng nhau khi sửa cùng một câu. Có lịch sử phiên bản và quay lại bản cũ. `DraftRules` liệt kê lỗi trước khi giao.
- AI soạn đề (`drafts/DraftAiController`): đọc câu tự do thành cấu hình, rồi tạo câu hỏi theo cấu hình đã lưu. Số câu của từng chủ đề và độ khó do `Targets` chia, mô hình không tự quyết. Chủ đề gửi đi bằng mã tạm, không gửi ID hay tên người. Đề trống nhận câu hỏi ngay; đề đã có câu thì câu mới nằm trong `ai_proposals` chờ gia sư chọn.
- AI sửa câu đang có (`drafts/DraftEdits`): gia sư chốt việc cần làm và danh sách câu trước, `AiAction` quyết định trường được đổi. Câu trả lời của AI chỉ được đọc ở đúng câu và đúng trường đó, rồi thành đề xuất trong `ai_proposals`. `Proposals` so câu hiện tại với bản đã gửi cho AI: khác thì đề xuất là `STALE`, chỉ ghi đè bản sửa tay khi gia sư gửi đúng phiên bản câu đang thấy. Câu khóa không gửi đi sửa và không nhận đề xuất.
- Việc nền của AI (`ai/AiTasks`): lưu tác vụ cùng transaction của yêu cầu, gọi ai-service sau khi commit và ngoài transaction, rồi ghi kết quả trong một transaction khi tác vụ còn `RUNNING`. Kết quả đến sau khi hủy hoặc quá 5 phút bị bỏ: mốc 5 phút được xét ngay lúc ghi, không chờ job, và tác vụ chờ quá 5 phút thì không gọi AI nữa. AI lỗi thì đề giữ nguyên, soạn tay và giao bài không bị ảnh hưởng.
- Sau 90 ngày, đề xuất đã duyệt hoặc từ chối bị xóa cùng nội dung yêu cầu của tác vụ; đề xuất đang chờ và số liệu tác vụ được giữ. `ai/AiStatsController` cho admin biết gia sư giữ lại bao nhiêu đề xuất.
- Gia sư đề xuất được một câu của đề vào ngân hàng chung: bản sao ở trạng thái `PENDING`, admin duyệt thì gia sư khác mới dùng được.
- Câu của AI giả lập có chữ `[Mock]`. Còn câu như vậy thì giao bài phải xác nhận thêm, để câu mẫu không lọt vào bài thật.
- Gia sư giao đề nháp thành bài đầu kỳ, định kỳ, giữa kỳ, cuối kỳ hoặc tùy chọn cho kỳ đã chốt của mình, chọn đảo thứ tự đáp án, giờ mở, hạn nộp và lúc học sinh được xem đáp án (ngay sau khi nộp, hoặc khi gia sư mở). Chưa ai làm thì gia sư dời hạn hoặc thu hồi được. Mỗi lần giao có `client_request_id` và nội dung đã gửi (`client_request`): gửi lại đúng lần giao đó thì nhận bài cũ, dùng lại mã cho nội dung khác thì bị từ chối.
- Học sinh làm một lần. Từng câu trả lời được lưu ngay, làm tiếp được trên máy khác. Mỗi lần chọn có mã riêng (`answer_id`) và làm tăng `answer_version`, nên yêu cầu đến muộn hoặc đáp án của máy khác không bị ghi đè nhầm. Hết giờ, `AttemptJob` (chạy mỗi phút) tự nộp phần đã lưu. `Attempts.close` là nơi duy nhất chốt và chấm bài, nên nộp tay trùng lúc với job vẫn chỉ chấm một lần. Chấm tự động theo thang 10, điểm theo chủ đề.
- `Exams.answersVisible` là quy tắc duy nhất quyết định ai được xem đáp án đúng và lời giải. API mới trả đáp án phải đi qua hàm này. CSKH không đọc được bài làm và điểm.
- Mỗi bài giữ một bản chụp câu hỏi (`exam_questions`): sửa đề hoặc ngân hàng sau khi giao không đổi bài và không đổi kết quả.
- Giao bài, thu hồi bài và nộp bài ghi sự kiện qua `outbox` lên topic Kafka `assessment.events`; notification-service đọc để báo cho học sinh hoặc gia sư.
- Bảng điểm nối qua mọi kỳ gia hạn. `Comparison` so 2–6 bài trong chuỗi theo chủ đề và cả bài. Mọi ngưỡng (đủ câu, mức thay đổi, phạm vi chung, độ khó) nằm trong lớp này; web và AI chỉ trình bày lại.
- Báo cáo học tập (`exams/Reports`): số liệu do `Comparison` tính và chốt trong báo cáo; AI chỉ viết nháp vào `ai_content`, chữ gửi học sinh là `tutor_content` do gia sư sửa. Mỗi tập bài có một báo cáo. Công bố thì chép các phần được chia sẻ sang `published_content`, nên học sinh không bao giờ đọc bản nháp.
- Giải thích câu sai (`exams/ExplainController`): chỉ khi `Exams.answersVisible` cho phép; lời giải thích lưu theo câu và phương án để không hỏi AI hai lần.
- Đề tiếp theo: `Exams.standings` lấy kết quả gần nhất của từng chủ đề trong chuỗi kỳ, `ai-plan` đổi thành cấu hình đề để gia sư xem lại.
- Tự luyện (`practice/`): học sinh tự tạo đề Luyện tập hoặc Thi thử, có hay không có gia sư. Câu lấy từ ngân hàng trước, AI viết phần thiếu. Không mở được khi đang làm bài chính thức, và không dùng câu của bài mà học sinh chưa được xem đáp án. Kết quả chỉ học sinh thấy: không vào bảng điểm, báo cáo hay tín hiệu chăm sóc. Phiên quá giờ hoặc tác vụ AI chết được chốt ở lần mở sau, không cần job.
- Câu tự luyện do AI viết không vào ngân hàng. Học sinh báo câu sai, admin xem ở `/admin/questions` và gỡ được câu của ngân hàng.
- Profile `demo` nạp danh mục chủ đề của mọi môn và 64 câu Toán 9 tự soạn (`db/demo`). Đặt lại demo giữ hai phần này.
- Đọc kỳ học từ booking và nhờ ai-service soạn nội dung qua API nội bộ; cung cấp tín hiệu điểm cho care-service.
- Ngoài phạm vi: lộ trình mẫu, đăng ký theo khóa học, LMS.

API: xem [docs/api](../../../docs/api/README.md#assessment). Bản đồ: [domain-map](../../../docs/architecture/domain-map.md).
