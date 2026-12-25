# assessment-service

Khảo thí mức 2 theo P16 trong `Tai lieu/Yeu_cau_du_an_gia_su.docx`. Cổng 8086, database `assessment_db`.

- Danh mục chủ đề theo môn, cấp và lớp (`topics`): admin thêm, đổi tên, ẩn, gộp; câu hỏi và CSV chỉ dùng chủ đề trong danh mục.
- Ngân hàng câu hỏi theo môn, cấp, chủ đề, độ khó (1–3). Admin thêm câu đã duyệt hoặc nhập CSV (tối đa 1000 dòng, lỗi dòng nào báo dòng đó, không nhập nửa chừng); gia sư thêm câu riêng, dùng được ngay trong bài của mình và không vào ngân hàng chung. Không chép đề có bản quyền; cột `source` ghi nguồn.
- Đề nháp (`drafts`): gia sư soạn từng câu, chép câu từ ngân hàng, đề và bài cũ của mình. Mỗi câu có `version`, cả đề có `revision`, nên hai tab chỉ đụng nhau khi sửa cùng một câu. Có lịch sử phiên bản và quay lại bản cũ. `DraftRules` liệt kê lỗi trước khi giao.
- Gia sư giao đề nháp thành bài đầu kỳ, định kỳ, giữa kỳ, cuối kỳ hoặc tùy chọn cho kỳ đã chốt của mình, chọn có đảo thứ tự đáp án hay không. Học sinh làm một lần, có giờ nộp; chấm tự động theo thang 10, điểm theo chủ đề, lời giải thích.
- Mỗi bài giữ một bản chụp câu hỏi (`exam_questions`): sửa đề hoặc ngân hàng sau khi giao không đổi bài và không đổi kết quả.
- Giao bài và nộp bài ghi sự kiện qua `outbox` lên topic Kafka `assessment.events`; notification-service đọc để báo cho học sinh hoặc gia sư.
- Bảng điểm nối qua mọi kỳ gia hạn, so sánh đầu vào với bài gần nhất theo chủ đề.
- Profile `demo` nạp danh mục chủ đề của mọi môn và 64 câu Toán 9 tự soạn (`db/demo`). Đặt lại demo giữ hai phần này.
- Đọc kỳ học từ booking qua API nội bộ; cung cấp kết quả, bảng điểm cho ai-service và tín hiệu điểm cho care-service.
- Ngoài phạm vi: lộ trình mẫu, đăng ký theo khóa học, LMS; sinh nháp câu hỏi bằng Gemini làm khi ai-service tích hợp Gemini.

API: xem [docs/api](../../../docs/api/README.md#assessment). Bản đồ: [domain-map](../../../docs/architecture/domain-map.md).
