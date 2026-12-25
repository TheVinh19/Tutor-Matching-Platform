# ai-service

Trợ lý AI mức 2 theo P17. Cổng 8089, database `ai_db`.

Mô hình đã chốt là **Google Gemini** (29/11/2026), nhưng mặc định chạy provider **Mock**: không gọi mạng, không cần API key. Để dùng Gemini: đặt `AI_GEMINI_API_KEY` trong `.env`, khởi động lại ai-service rồi chọn Google Gemini ở `/admin/ai-config`.

- Hỏi đáp: so khớp câu hỏi (bỏ dấu tiếng Việt, từ và cặp từ, trọng số theo độ hiếm) với bộ quy định có sẵn `src/main/resources/ai/policies.txt` và FAQ đã đăng của care-service (làm mới 5 phút/lần). Tìm thấy thì gửi câu hỏi đã che cùng mục đó cho mô hình diễn đạt lại, mô hình lỗi thì trả nguyên văn mục đó; kèm nguồn. Dưới ngưỡng thì nói chưa biết, báo khoảng trống FAQ cho CSKH và cho bấm "Chuyển CSKH" để tạo phiếu.
- Trợ lý học tập: tóm tắt trình độ học sinh cho gia sư từ bảng điểm. Đáp án và lời giải của bài kiểm tra chỉ lấy từ assessment-service, nơi biết gia sư đã mở đáp án hay chưa.
- Không tra dữ liệu riêng của người hỏi, không thao tác thay người dùng. Số điện thoại, email và CCCD bị che trước khi gửi mô hình và trước khi lưu.
- Lưu từng lượt hỏi, giới hạn lượt/người/ngày (mặc định 30), phản hồi hữu ích/không, thống kê cho admin và CSKH.
- Kiểm soát AI (`vn.giasu.ai.control`): mọi lời gọi mô hình đi qua `AiService` (bật/tắt, hạn mức, che dữ liệu, nhật ký `ai_logs`). Cấu hình ở bảng `ai_config`, đọc mỗi lần gọi nên đổi là có hiệu lực ngay. API key chỉ ở biến môi trường.
- Độ chính xác đo bằng bộ câu hỏi mẫu trong `RetrieverEvalTest` (yêu cầu ≥ 80%).

Chưa làm: màn chat cho học sinh và gia sư; dùng mô hình cho giải thích câu sai, tóm tắt trình độ; sinh nháp câu hỏi cho ngân hàng (bắt buộc người duyệt).

API: xem [docs/api](../../../docs/api/README.md#ai). Bản đồ: [domain-map](../../../docs/architecture/domain-map.md).
