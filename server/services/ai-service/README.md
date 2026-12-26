# ai-service

AI theo P17: cửa duy nhất gọi mô hình của cả hệ thống. Cổng 8089, database `ai_db`.

Mặc định chạy provider **Mock**: không gọi mạng, không cần API key, vẫn đi qua đủ bước kiểm tra, hạn mức và nhật ký. Để dùng Gemini, OpenAI hoặc Claude: đặt khóa tương ứng trong `.env`, khởi động lại ai-service, chọn provider ở `/admin/ai-config` rồi thêm tài khoản thử. Tài khoản khác vẫn nhận bản mô phỏng cho tới khi admin mở provider cho mọi người. Cách gọi từng provider và phần chưa thử với khóa thật: [2026-12-25-ai-provider-check.md](../../../docs/superpowers/specs/2026-12-25-ai-provider-check.md).

- Hỏi đáp (`assistant/Assistant`): so khớp câu hỏi (bỏ dấu tiếng Việt, từ và cặp từ, trọng số theo độ hiếm) với bộ quy định có sẵn `src/main/resources/ai/policies.txt` và FAQ đã đăng của care-service (làm mới 5 phút/lần). Có nguồn (tối đa 3) thì mô hình diễn đạt lại và nêu nguồn đã dùng; AI tắt, hết lượt hoặc lỗi thì trả nguyên văn nguồn. Không có nguồn thì mô hình chỉ phân loại: về nền tảng thì nói chưa có dữ liệu và báo khoảng trống FAQ; ngoài phạm vi thì từ chối bằng câu cố định, không tạo yêu cầu, không báo khoảng trống; không phân loại được thì không báo khoảng trống. Trừ câu ngoài phạm vi, câu nào cũng có nút "Gặp nhân viên": người hỏi chọn các lượt gửi kèm, sửa mô tả, bấm gửi thì yêu cầu mới được tạo ở care.
- Đổi quy tắc nghiệp vụ (giữ lịch, hủy, phạt, hoàn, chi trả) thì sửa `policies.txt` trong cùng commit: trợ lý trả lời theo file này.
- Không tra dữ liệu riêng của người hỏi, không thao tác thay người dùng. Số điện thoại, email và CCCD bị che trước khi gửi mô hình và trước khi lưu.
- Lưu từng lượt hỏi, phản hồi hữu ích/không, thống kê cho admin và CSKH.
- Viết nhận xét năng lực (`reports/ReportWriter`): nhận số liệu đã tính sẵn, trả điểm vững, điểm yếu, lời khuyên. Nhận xét phải dẫn mã chủ đề hoặc mã câu có thật; không có căn cứ, hoặc nói về chủ đề chưa đủ dữ liệu thì bị bỏ.
- Giải thích một câu hỏi (`questions/QuestionExplainer`): câu, đáp án và phương án đã chọn do bên gọi gửi sang. Bên gọi quyết định người hỏi đã được xem đáp án hay chưa.
- Dữ liệu của học sinh do gia sư gửi: `AiRollout.about` đòi cả sự đồng ý của học sinh khi provider thật mở cho mọi người.
- Đọc yêu cầu soạn đề (`questions/ExamPlanner`): câu tự do của gia sư, hoặc kết quả các bài trước, thành số câu, thời lượng, tỷ lệ độ khó, chủ đề. Mô hình chỉ hiểu câu chữ; mọi con số được đưa về giới hạn ở đây.
- Sinh câu hỏi (`questions/QuestionWriter`, API nội bộ cho assessment-service): chia lô tối đa 10 câu, 3 lô cùng lúc, cả việc tối đa 150 giây. Câu thiếu, sai định dạng hoặc bị cắt được hỏi lại một lần theo lô 5 câu; vẫn thiếu thì báo trong `missing`. `QuestionCheck` bỏ câu không dùng được.
- Câu tự luyện không có người duyệt trước khi học sinh làm: `QuestionWriter` cho mô hình giải lại từng câu mà không thấy đáp án (bước `QUESTION_SOLVE`), kết quả lệch thì bỏ câu. Nhật ký của tự luyện chỉ giữ số liệu, không giữ nội dung.
- Sửa và rà soát câu hỏi: `questions/EditIntent` đọc câu tự do thành thao tác và danh sách câu; `QuestionEditor` chỉ cho mô hình thấy luật và schema của trường được đổi, rồi ghép phần đó vào câu gốc; `QuestionReviewer` chỉ trả nhận xét. Cùng cách chia lô và hỏi lại (`Batches`) với phần sinh câu hỏi.
- Kiểm soát AI (`vn.giasu.ai.control`): mọi lời gọi mô hình đi qua `AiService` (bật/tắt, hạn mức, che dữ liệu, nhật ký `ai_logs`). Cấu hình ở `ai_config` và `ai_features`, đọc mỗi lần gọi nên đổi là có hiệu lực ngay. API key chỉ ở biến môi trường.
- Lượt dùng (`AiLimits`): một thao tác của người dùng là một lượt, dù gọi mô hình nhiều lần. Bắt đầu thì giữ lượt (`ai_operations`), có kết quả thì tính, không thì hoàn đúng ngày đã giữ; quá 10 phút kể từ bước cuối mà chưa có kết quả thì job hoàn.
- Chọn provider cho một yêu cầu (`AiRollout.pick`): cấu hình là Mock thì dùng Mock; tài khoản thử dùng provider thật; phạm vi `TEST_ACCOUNTS` thì người khác nhận Mock; phạm vi `EVERYONE` thì phải có sự đồng ý (`ai_consents`); gia sư chỉ đồng ý cho chính mình, không nhận với tư cách người giám hộ. Điều kiện mở cho mọi người là dữ liệu trong `ai_provider_rules`, không viết cứng trong code. Một thao tác nhiều lần gọi giữ nguyên provider từ đầu tới cuối.
- Hướng dẫn nội dung (`AiPrompts`): admin thêm vào từng chức năng, có phiên bản, một bản đang dùng. Prompt luôn theo thứ tự nhiệm vụ, `AiService.RULES`, hướng dẫn, mô tả đầu ra; chỉ phần hướng dẫn sửa được. Phiên bản đã lưu không sửa lại, nên `ai_logs.prompt_version` luôn chỉ đúng chữ đã gửi. Phiên bản 1 để trống.
- Khóa AI một tài khoản (`ai_blocked_accounts`): mọi lời gọi mô hình bị từ chối `AI_BLOCKED`, trợ lý vẫn trả lời từ nguồn có sẵn.
- Xóa nội dung cũ (`AiRetention`, mỗi giờ): prompt và phản hồi trong nhật ký sau 90 ngày, số liệu giữ nguyên; lượt hỏi trợ lý sau 180 ngày, trừ lượt đã gửi cho nhân viên.
- Chi phí (`AiCosts`): token nhân giá trong `ai_model_prices`. Tổng mỗi ngày cộng ngay sau từng lần gọi vào `ai_daily_cost`; chạm trần thì provider thật dừng, Mock vẫn chạy. Các lần gọi đang chạy lúc chạm trần vẫn xong, nên có thể vượt trần một chút.
- Câu trả lời bị cắt, bị provider chặn, sai cấu trúc hoặc chép lại luật nền được tính là lỗi, không hiện cho người dùng.
- Mock có thể giả lập lỗi khi demo: ghi `#mock-thieu-cau`, `#mock-sai-dinh-dang`, `#mock-qua-gio` hoặc `#mock-ngoai-pham-vi` trong yêu cầu.
- Độ chính xác đo bằng bộ câu hỏi mẫu trong `RetrieverEvalTest`: ba nhóm (có nguồn, chưa có dữ liệu, ngoài phạm vi), mỗi nhóm đúng ít nhất 80%.

API: xem [docs/api](../../../docs/api/README.md#ai). Bản đồ: [domain-map](../../../docs/architecture/domain-map.md).
