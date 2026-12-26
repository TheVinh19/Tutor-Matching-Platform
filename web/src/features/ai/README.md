# ai

- `ai-config.tsx`: trang `/admin/ai-config`. Tab Chung: provider, model, phạm vi áp dụng, hạn mức, trần chi phí, thử prompt với cấu hình đang điền, tài khoản thử. Các tab còn lại: `ai-features.tsx` (công tắc và hạn mức từng chức năng), `ai-prompts.tsx` (hướng dẫn nội dung có phiên bản, thử trước khi lưu), `ai-provider-rules.tsx` (điều kiện provider), `ai-prices.tsx` (giá).
- `ai-logs.tsx`: trang `/admin/ai-logs` (nhật ký, lượt dùng và chi phí theo ngày). `ai-watch.tsx`: lỗi hay gặp, tỷ lệ gia sư chấp nhận đề xuất, tài khoản bị từ chối nhiều và khóa AI. `cost.ts` định dạng chi phí: thiếu giá thì ghi "Chưa có giá", không ghi 0.
- `ai-consent.tsx`: hộp thoại điều khoản AI, thẻ đồng ý và rút lại trong trang Hồ sơ, `useAiStatus()`. Chỉ hiện khi admin mở provider thật cho mọi người.

- `assistant-chat.tsx`: nút nổi "Hỏi Lumi" và khung chat của học sinh, gia sư, đặt trong `WorkspaceShell`. `hidesAssistant` ở `uses.ts` liệt kê các trang không hiện nút (đang làm bài, tự luyện, trình soạn đề, hội thoại với nhân viên). "Gặp nhân viên" hiện trước những gì sẽ gửi; `turnsToSend` ở `handover.ts` chọn các lượt đề nghị gửi kèm.

Xem [bản đồ toàn dự án](../../../../docs/architecture/domain-map.md).
