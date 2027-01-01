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
| Quy tắc | P07 | "Kết thúc có hủy toàn phần buổi hoặc hủy cả kỳ ghi riêng" | "vẫn đóng ở `KET_THUC_CO_HOAN_MOT_PHAN`, không mở nhận xét". Code không có trạng thái đóng kỳ riêng cho trường hợp này |

## Bằng chứng và chống gian lận EXP (nhóm 06, 07)

| File | Mục | Đang ghi | Đề nghị |
|---|---|---|---|
| Yêu cầu | Mục nộp bằng chứng có video | Tải ảnh, video, tài liệu | Tải trực tiếp PDF, JPG, PNG theo P14; video nộp bằng liên kết |
| Quy tắc | P13 | "chuỗi gia hạn bất thường" | Ghi rõ mốc: từ 3 lần gia hạn của một người thuê với một gia sư trong 90 ngày. Kỳ 4 tuần gia hạn đều cũng chạm mốc này, nên đây chỉ là lý do để xem lại |

## Lịch, phí, trợ lý AI và chăm sóc khách hàng (nhóm 05, 11, 12)

| File | Mục | Đang ghi | Đề nghị |
|---|---|---|---|
| Yêu cầu | K20 | Dời buổi cuối hợp lệ từ 28/01 sang 18/02 | Buổi bù nằm trong kỳ. Buổi rơi vào những ngày cuối kỳ có thêm 7 ngày chọn lịch và 7 ngày học. Ngày kết thúc và mốc rà soát 14 ngày tính theo ngày mới |
| Yêu cầu | P05, P15 | Chia cố định 85% và 15% | Mặc định 85% và 15%. Admin đổi được tỷ lệ phí, chỉ áp dụng cho hóa đơn tạo sau khi đổi |
| Bằng chứng và chỉ số | Tổng khoản được hưởng | "từng loại đều 85%" | "theo tỷ lệ phí của hóa đơn, mặc định 85%" |
| Yêu cầu | P17, nhà cung cấp mô hình | Google Gemini | Admin chọn Google Gemini, OpenAI hoặc Claude; mặc định là chế độ mô phỏng, không gọi mạng |
| Kiến trúc | Service trợ lý AI, luồng câu hỏi | "Google Gemini API" | "API của nhà cung cấp do admin chọn" |
| Yêu cầu | P18, CS03, bảng vai trò, K48 | Chăm sóc theo 4 tầng, xếp lại hằng ngày | Bỏ. Nhắc lịch và nhắc gia hạn tự động; CSKH làm việc theo yêu cầu hỗ trợ và vụ việc |
| Yêu cầu | P16, câu cuối | Điểm kiểm tra "làm tín hiệu chăm sóc theo P18" | Bỏ vế này |
| Vai trò và quyền | Dòng "Chăm sóc theo 4 tầng" | CSKH liên hệ tầng 3–4 | Bỏ dòng |
| Luồng nghiệp vụ | Mục "Chăm sóc theo 4 tầng" | Xếp tầng hằng ngày | Bỏ mục |
| Bằng chứng và chỉ số | Phiếu hỗ trợ; "Phân bố tầng chăm sóc" | Lịch sử tầng, phiếu quá 48 giờ là tín hiệu tầng 3 | Bỏ phần về tầng; giữ thời gian phản hồi và số yêu cầu chưa giải quyết |
| Kiến trúc | Service chăm sóc khách hàng | "tầng chăm sóc", job đọc tín hiệu hằng ngày | "yêu cầu hỗ trợ, tệp đính kèm, FAQ, nhật ký tra cứu" |
