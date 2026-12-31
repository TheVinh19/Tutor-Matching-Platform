# Câu cần sửa trong các file DOCX của `Tai lieu/`

Code giai đoạn 1 đã khác những câu dưới đây. DOCX chưa được sửa; danh sách này để chủ dự án duyệt và sửa một lượt.

## Địa điểm và phạm vi dạy (nhóm 02)

| File | Mục | Đang ghi | Đề nghị |
|---|---|---|---|
| Yêu cầu | P01, chức năng tìm kiếm | Lọc theo nhiều môn, cấp học, Hạng, hình thức, **địa bàn** và lịch | Thay "địa bàn" bằng "khoảng cách tới nơi học" |
| Yêu cầu | GS01 | Khai "địa bàn theo mã danh mục" | "điểm xuất phát và bán kính nhận dạy trực tiếp (2–20 km)" |
| Yêu cầu | GS09 | Bắt buộc có "địa bàn nếu dạy trực tiếp" | "phạm vi dạy nếu dạy trực tiếp" |
| Yêu cầu | CA05, KN01, GH05 | "địa bàn" | "địa điểm học" |
| Yêu cầu | KV01 | Lưu bằng mã địa bàn trong danh mục chuẩn | Lưu điểm xuất phát, tên phường, tên tỉnh và bán kính. Không dùng mã, vì chưa có nguồn mã phường được phép lưu |
| Yêu cầu | KV02 | Chọn một hoặc nhiều địa bàn | Một điểm xuất phát và một bán kính. Phần còn lại của câu giữ nguyên |
| Yêu cầu | MAP01 | Chọn tỉnh và địa bàn từ danh sách, ghim không thay thế mã | Ghim trên bản đồ là bắt buộc; người thuê gõ thêm số nhà, đường, phường, tỉnh |
| Yêu cầu | MAP02 | Chỉ thanh toán được khi mã địa bàn thuộc phạm vi | Chỉ gửi được yêu cầu khi khoảng cách đường thẳng nằm trong bán kính của gia sư |
| Yêu cầu | MAP03 | "Chặn theo mã khai báo", "Địa chỉ, địa bàn và ghim cần nhất quán" | "Chặn theo khoảng cách khai báo", "Địa chỉ và ghim cần nhất quán". Bổ sung: gia sư báo không tìm được địa chỉ hoặc nơi học không an toàn, admin kết luận |
| Yêu cầu | Đoạn "Việt Nam vận hành chính quyền địa phương hai cấp…" | Danh mục mã phải có phiên bản | Bỏ, vì không còn danh mục mã |
| Yêu cầu | NH01 | Thông báo nhắc kèm **địa chỉ** | Kèm phường; địa chỉ đầy đủ xem trong trang buổi học, vì thông báo và email không được chứa địa chỉ |
| Luồng nghiệp vụ | Bước tìm gia sư | "địa bàn" | "khoảng cách tới nơi học" |
| Vai trò và quyền | Hồ sơ gia sư; Tìm kiếm | "địa bàn" | "phạm vi dạy"; "khoảng cách tới nơi học" |
| Kiến trúc | Bản đồ | "Leaflet"; "ghim không thay thế mã địa bàn" | "MapLibre GL, bản đồ nền OpenFreeMap"; bỏ câu về mã địa bàn |
| Quy tắc | P07 | Hủy toàn phần và hoàn một phần là hai nhánh đóng kỳ khác nhau | Kỳ có buổi được hoàn, kể cả khi hoàn hết, đóng ở `KET_THUC_CO_HOAN_MOT_PHAN` và vẫn mở nhận xét. Hoặc giữ câu cũ và yêu cầu sửa code |
