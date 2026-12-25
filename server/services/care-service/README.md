# care-service

Chăm sóc khách hàng theo P18, vai trò `SUPPORT` (nhân viên CSKH). Cổng 8087, database `care_db`.

- Phiếu hỗ trợ của học sinh và gia sư, trả lời trong phiếu, đo thời gian phản hồi đầu tiên và giải quyết theo nhóm. Phiếu khiếu nại một buổi học chuyển thành vụ việc ở booking; admin kết luận (phương án B).
- FAQ do CSKH soạn, là nguồn trả lời của trợ lý AI; câu trợ lý chưa trả lời được về thành danh sách cần bổ sung FAQ.
- Không chăm sóc chủ động: cơ chế 4 tầng đã bỏ, các bảng `care_*` cũ chỉ còn để đọc.
- Không sửa lịch, tiền, Hạng hay hồ sơ; không kết luận vụ việc.

API: xem [docs/api](../../../docs/api/README.md#care). Bản đồ: [domain-map](../../../docs/architecture/domain-map.md).
