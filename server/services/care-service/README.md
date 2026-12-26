# care-service

Chăm sóc khách hàng theo P18, vai trò `SUPPORT` (nhân viên CSKH). Cổng 8087, database `care_db`.

- `tickets/`: yêu cầu hỗ trợ là một hội thoại. `TicketFlow` là bảng chuyển trạng thái, `TicketDesk` giữ mọi bước ghi (khóa dòng yêu cầu trước), `TicketViews` tách kiểu trả về của người gửi và nhân viên. `Files` lưu tệp trong database, trần tổng `CARE_FILES_MAX_TOTAL_BYTES` (mặc định 2 GB).
- `LookupController`: nhân viên phụ trách xem dữ liệu của người gửi theo nhóm vấn đề, mỗi lần gọi ghi `support_access_log`.
- `TicketController.transcript` (nội bộ): phần chữ của một yêu cầu cho AI của nhân viên phụ trách. Thêm trường vào `TicketViews.Transcript` là đưa dữ liệu đó cho AI.
- `CaseSync`: mở vụ việc ở booking sau khi người gửi đồng ý, nhận `CaseDecided`/`CaseAppealed`, hỏi lại booking theo chu kỳ. `TicketJob`: tự giải quyết và tự đóng sau 7 ngày.
- `FileRetention`: mỗi giờ xóa nội dung tệp đã hết hạn lưu 90 ngày (P14), giữ tên, cỡ và ngày xóa. Booking không trả lời thì không xóa tệp nào. Tin nhắn và nhật ký không tự xóa.
- `faq/`: FAQ bắt đầu là bản nháp; nhóm tiền, vi phạm, Hạng, tranh chấp do admin xuất bản. Bản đã xuất bản hiện ở `/help` và là nguồn của trợ lý AI; câu trợ lý chưa trả lời được về thành danh sách cần bổ sung.
- Giờ thật (`real_now()` trong SQL) chỉ dùng cho trạng thái trực tuyến và chờ booking; còn lại theo `app_now()`. Giới hạn tần suất nằm trong bộ nhớ, đủ cho một bản chạy.
- Không chăm sóc chủ động: cơ chế 4 tầng đã bỏ, các bảng `care_*` cũ chỉ còn để đọc.
- Không sửa lịch, tiền, Hạng hay hồ sơ; không kết luận vụ việc.

API: xem [docs/api](../../../docs/api/README.md#care). Bản đồ: [domain-map](../../../docs/architecture/domain-map.md).
