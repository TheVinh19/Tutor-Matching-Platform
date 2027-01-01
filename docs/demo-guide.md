# Hướng dẫn demo và dựng tình huống

Cần stack chạy với `SPRING_PROFILES_ACTIVE=demo` ([README](../README.md)). Tài khoản có sẵn và dữ liệu của từng tài khoản ở [README](../README.md#đăng-nhập-demo-mock). Mở mỗi vai trò ở một cửa sổ ẩn danh hoặc một trình duyệt riêng.

Không chạy demo trên dữ liệu cần giữ: đồng hồ tác động cả hệ thống và không tua lùi được. Khi cần thử tự do, dùng stack `lumi-e2e` ([cách bật](../web/tests/e2e/README.md)).

## Đồng hồ demo

Admin mở `/admin/demo`.

- Tua bằng các nút cộng giờ, nhập mốc cụ thể, hoặc nhảy tới 23:59 ngày 8 (chốt đối soát) và 00:00 ngày 10 (chi trả). Hệ thống dừng ở từng mốc ở giữa để chạy job theo đúng thứ tự.
- "Chạy job ngay" chạy các job đến hạn mà không tua.
- "Đặt lại demo" đưa giờ về giờ thật và **xóa vĩnh viễn** mọi dữ liệu ngoài dữ liệu mẫu, kể cả tài khoản tự tạo.
- Hạn đăng nhập, mã email và giới hạn số lần thử luôn dùng giờ thật.
- VNPAY và SePay Sandbox chạy giờ thật: không dùng hai kênh này khi đồng hồ đã đi trước. Khách chưa đăng nhập cũng xem trang công khai theo giờ thật.

## Mô phỏng thanh toán

Không có tiền thật ở bất kỳ kênh nào.

| Kênh | Dùng khi | Cách chạy |
|---|---|---|
| VNPAY Sandbox | Bấm "Thanh toán" trên web | Thẻ thử của VNPAY, xem README |
| Đối tác giả lập | Script demo, kiểm thử tự động, ca lỗi | Tạo hóa đơn qua API với `provider: PARTNER_MOCK`, mở `/pay/{chargeId}` ở cổng 9000 |
| SePay Sandbox | Thử chuyển khoản | Chỉ qua API, xem README |
| PayPal Sandbox | Chi cho gia sư, hoàn cho học sinh | Khai tài khoản PayPal thử trong hồ sơ |

Trang `/pay/{chargeId}` có khu "Tình huống kiểm thử": trả đúng, thiếu tiền, không đủ số dư, trả muộn, thất bại, gửi lại kết quả. Thẻ thử và các ca lỗi ở [hợp đồng mock](mock-contract.md). Để lệnh chi bị từ chối, khai tài khoản nhận tiền có đuôi `999`.

## Dựng từng tình huống

Cột "Đã có sẵn" là dữ liệu mẫu dùng được ngay. Tình huống còn lại tạo bằng vài thao tác, vì hạn 10 phút, 24 giờ và 72 giờ của chúng sẽ trôi qua nếu nạp sẵn.

| Tình huống | Vai trò | Đã có sẵn | Cách dựng |
|---|---|---|---|
| Duyệt hồ sơ gia sư | Admin | `tutor2` chờ duyệt, `tutor4` có bản sửa chờ duyệt | Mở `/admin` |
| Tìm gia sư theo môn, lịch, khoảng cách | Người thuê | `tutor3`–`tutor52` | Mở `/tutors` |
| Gửi yêu cầu, chốt kế hoạch, trả tiền | Người thuê, gia sư | `learner2` chưa có kế hoạch | `learner2` gửi yêu cầu cho `tutor1`, `tutor1` gửi kế hoạch, `learner2` trả trong 10 phút từ lúc tạo hóa đơn |
| Khóa học nhiều kỳ, gia hạn bị từ chối | Người thuê, gia sư | `learner1` với `tutor3` | Mở `/learner/courses` |
| Dạy, báo cáo, nghiệm thu | Gia sư, người thuê | Kế hoạch của `learner1` với `tutor1` | Tua tới giờ học, `tutor1` bắt đầu, tua 2 giờ, kết thúc và gửi báo cáo, `learner1` xác nhận hoặc tua 24 giờ |
| Khiếu nại, bằng chứng, kết luận, kháng nghị | Cả bốn vai trò | | Sau bước gửi báo cáo, `learner1` bấm phản đối; `tutor1` nộp tệp; `support` liên hệ và đề xuất; `admin` kết luận; `tutor1` kháng nghị |
| Đổi lịch, đổi hình thức có chênh giá | Người thuê, gia sư | | Mở một buổi sắp tới, chọn đổi lịch hoặc đổi hình thức |
| Gia sư hủy, học bù, bồi hoàn | Gia sư, người thuê | | `tutor1` hủy một buổi, `learner1` chọn lịch bù |
| Yêu cầu hỗ trợ ở mọi trạng thái | CSKH, admin | Bảy yêu cầu mẫu | Mở `/support/tickets` |
| Giao đề, làm bài, báo cáo tiến bộ | Gia sư, người thuê | Câu Toán lớp 9 đã duyệt | [Kịch bản khảo thí và AI](demo-khao-thi-ai.md) |
| Đối soát, chi trả, phí | Admin, gia sư | | Chạy [demo một tháng học](../README.md#demo-một-tháng-học) |
| EXP, Hạng, dấu hiệu gian lận | Admin, gia sư | Gia sư mẫu có Hạng 1–3 | Chạy demo một tháng, rồi bấm "Đồng bộ số liệu" ở `/admin/ranks` |

Mỗi tình huống NT và K cùng bằng chứng kiểm thử nằm trong [bảng nghiệm thu](acceptance/phase-1.md).
