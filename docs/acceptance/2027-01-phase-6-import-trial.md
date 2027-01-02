# Giai đoạn 6: bản thử chuyển đổi đề

Chạy ngày 2027-01-02 trên máy phát triển (Windows 11, Word thật, Chrome, thư viện đúng phiên bản trong kế hoạch). Mã thử không nằm trong sản phẩm. Các tệp đề mẫu do `make.ps1` tạo bằng Word, nằm ở `server/services/assessment-service/src/test/resources/imports/`.

| Phần thử | Kết quả | Chốt |
|---|---|---|
| `docx-preview` 0.4.1 giữ thứ tự đoạn | Cả 7 tệp có đúng số đoạn `w:p` và đúng thứ tự, kể cả đoạn trong bảng. Chỗ khác duy nhất: ký tự tab hiện thành khoảng trắng. Dựng xong trong 8–56 ms | Làm như kế hoạch: nối đoạn trên màn hình với khối đã đọc theo số thứ tự |
| OMML trong tệp do Word lưu | 10 công thức dùng `f`, `rad`, `sSup`, `sSub`, `sSubSup`, `nary`, `d`, `eqArr`, `m`, `func`, `limLow`, `acc` | Làm như kế hoạch. Bộ đọc thật và test của nó nằm ở T10 |
| MathML của KaTeX sang OMML | 10/10 công thức: Word mở được, nhận là công thức, hình đúng. Chưa thử LibreOffice | Làm như kế hoạch. Tên hàm (`sin`, `lim`) phải đặt kiểu chữ đứng |
| Tesseract 7 với tiếng Việt | Xem bảng dưới | Làm như kế hoạch: OCR chỉ đưa ra chữ để gia sư sửa, ảnh gốc luôn ở bên cạnh |

## Nhận dạng chữ

Một trang A4 của đề 40 câu, 1700 × 2200 điểm ảnh, chạy trong Chrome trên máy bàn.

| | Trang rõ | Trang giả ảnh chụp (nghiêng 1,2°, nhòe, nền xám) |
|---|---|---|
| Thời gian | 1,3 giây | 1,0 giây |
| Từ đọc đúng | 70% | 70% |

- Khởi động 0,2 giây khi tệp có sẵn trên máy.
- Tải lần đầu khoảng 5,4 MB: lõi 3,9 MB, dữ liệu tiếng Việt bản `4.0.0_best_int` 1,4 MB, trình chạy 0,1 MB.
- Câu hỏi đọc gần đúng hết. Lỗi tập trung ở dòng phương án: `A. 1` thành `A.l` hoặc `Al`, `B. 6` thành `Bố`, dấu chấm sau chữ cái hay mất. Vì vậy câu từ ảnh luôn phải được gia sư xem từng câu, và hệ thống không được tự điền đáp án chỉ từ chữ OCR.

## Chưa kiểm

- Ảnh chụp thật bằng điện thoại: ảnh ở trên được làm giả từ PDF. Cần người dùng thử.
- Tốc độ và bộ nhớ trên điện thoại. Chrome không cho đọc bộ nhớ của luồng nhận dạng, nên chưa có số.
