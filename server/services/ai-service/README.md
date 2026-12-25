# ai-service

AI theo P17: cửa duy nhất gọi mô hình của cả hệ thống. Cổng 8089, database `ai_db`.

Mặc định chạy provider **Mock**: không gọi mạng, không cần API key, vẫn đi qua đủ bước kiểm tra, hạn mức và nhật ký. Để dùng Gemini, OpenAI hoặc Claude: đặt khóa tương ứng trong `.env`, khởi động lại ai-service rồi chọn provider ở `/admin/ai-config`. Cách gọi từng provider và phần chưa thử với khóa thật: [2026-12-25-ai-provider-check.md](../../../docs/superpowers/specs/2026-12-25-ai-provider-check.md).

- Hỏi đáp: so khớp câu hỏi (bỏ dấu tiếng Việt, từ và cặp từ, trọng số theo độ hiếm) với bộ quy định có sẵn `src/main/resources/ai/policies.txt` và FAQ đã đăng của care-service (làm mới 5 phút/lần). Tìm thấy thì gửi câu hỏi đã che cùng mục đó cho mô hình diễn đạt lại, mô hình lỗi thì trả nguyên văn mục đó; kèm nguồn. Dưới ngưỡng thì nói chưa biết, báo khoảng trống FAQ cho CSKH và cho bấm "Chuyển CSKH" để tạo phiếu.
- Trợ lý học tập: tóm tắt trình độ học sinh cho gia sư từ bảng điểm. Đáp án và lời giải của bài kiểm tra chỉ lấy từ assessment-service, nơi biết gia sư đã mở đáp án hay chưa.
- Không tra dữ liệu riêng của người hỏi, không thao tác thay người dùng. Số điện thoại, email và CCCD bị che trước khi gửi mô hình và trước khi lưu.
- Lưu từng lượt hỏi, phản hồi hữu ích/không, thống kê cho admin và CSKH.
- Sinh câu hỏi (`questions/QuestionWriter`, API nội bộ cho assessment-service): chia lô tối đa 10 câu, 3 lô cùng lúc, cả việc tối đa 150 giây. Câu thiếu, sai định dạng hoặc bị cắt được hỏi lại một lần theo lô 5 câu; vẫn thiếu thì báo trong `missing`. `QuestionCheck` bỏ câu không dùng được.
- Kiểm soát AI (`vn.giasu.ai.control`): mọi lời gọi mô hình đi qua `AiService` (bật/tắt, hạn mức, che dữ liệu, nhật ký `ai_logs`). Cấu hình ở `ai_config` và `ai_features`, đọc mỗi lần gọi nên đổi là có hiệu lực ngay. API key chỉ ở biến môi trường.
- Lượt dùng (`AiLimits`): một thao tác của người dùng là một lượt, dù gọi mô hình nhiều lần. Bắt đầu thì giữ lượt (`ai_operations`), có kết quả thì tính, không thì hoàn đúng ngày đã giữ; giữ quá 10 phút thì job hoàn.
- Câu trả lời bị cắt, bị provider chặn hoặc sai cấu trúc được tính là lỗi, không hiện cho người dùng.
- Mock có thể giả lập lỗi khi demo: ghi `#mock-thieu-cau`, `#mock-sai-dinh-dang`, `#mock-qua-gio` hoặc `#mock-ngoai-pham-vi` trong yêu cầu.
- Độ chính xác đo bằng bộ câu hỏi mẫu trong `RetrieverEvalTest` (yêu cầu ≥ 80%).

Chưa làm: màn chat cho học sinh và gia sư.

API: xem [docs/api](../../../docs/api/README.md#ai). Bản đồ: [domain-map](../../../docs/architecture/domain-map.md).
