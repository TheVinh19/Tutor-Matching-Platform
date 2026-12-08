# Kiểm soát trợ lý AI (P17)

Ngày: 2026-12-07. Người dùng yêu cầu: làm y nguyên AI-05 của Rikkei-Jobs, chỉ khác nội dung. Thay cho bản thu gọn (một trang, đọc `chat_turns`) đã duyệt cùng ngày.

## Mục đích

Admin kiểm soát mọi lời gọi AI: đổi provider/model/nhiệt độ/hạn mức hoặc tắt AI không cần triển khai lại, thử prompt, xem nhật ký và lượt dùng. Dữ liệu cá nhân bị che trước khi gửi mô hình.

## Giữ như Rikkei-Jobs

- Bảng `ai_config` (một dòng), `ai_logs`, `ai_usage`; đếm lượt bằng câu SQL nguyên tử.
- Một cửa gọi mô hình (`AiService`): tắt thì chặn, hết lượt thì chặn, che dữ liệu, gọi, ghi `OK`/`ERROR`/`BLOCKED`.
- Hai trang Cấu hình AI và Nhật ký AI, cùng bố cục và chức năng.
- API key chỉ ở biến môi trường; provider Mock chạy không cần key.

## Khác, vì nội dung là gia sư

| Điểm | Rikkei-Jobs | Gia sư |
|---|---|---|
| Tính năng ghi nhật ký | Gợi ý việc làm, CV, phỏng vấn, trò chuyện, thử | Hỏi đáp, giải thích câu sai, tóm tắt trình độ, soạn nháp câu hỏi, thử (mới có hỏi đáp và thử gọi mô hình) |
| Tính năng đang gọi mô hình | Gợi ý việc làm | Hỏi đáp: mô hình chỉ diễn đạt lại mục quy định/FAQ tìm được |
| 1 lượt | 1 lần gọi mô hình | 1 câu hỏi hoặc 1 lần thử, kể cả câu không tìm thấy nguồn (P17 giới hạn lượt hỏi) |
| Mô hình lỗi | Câu mặc định | Trả nguyên văn quy định/FAQ |
| Hạn mức, nhiệt độ, token mặc định | 50, 0.7, 300 | 30, 0.3, 1024 |
| Mã lỗi hết lượt | `RATE_LIMITED` | `DAILY_LIMIT` (đã có trong API) |
| Giao diện | Theme đỏ | Theme cam Eduport, component sẵn có |

## Không làm

Màn chat cho học sinh và gia sư; dùng mô hình cho trợ lý học tập; sinh nháp câu hỏi.

## Lưu ý

P17 chốt nhà cung cấp là Google Gemini. Danh sách provider giữ đủ bốn như Rikkei-Jobs; chọn OpenAI hoặc Claude là ra ngoài P17.
