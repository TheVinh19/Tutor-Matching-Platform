# Web khảo thí và chăm sóc khách hàng (P16, P18)

> Phần chăm sóc khách hàng (P18) đã được thiết kế lại ngày 2026-12-26: bỏ chăm sóc 4 tầng, phiếu thành hội thoại. Xem mục Care trong [API](../../api/README.md) và mục 10, 11 của [luồng](../../architecture/flows.md). Nội dung dưới đây giữ làm lịch sử.

Ngày: 2026-11-29. Nhánh `feature/assessment-care-web`, tách từ `feature/exp-rank-reviews` (đã có backend P16/P18).
Người dùng: "Làm web hai service", chọn bố trí **trang riêng** cho khảo thí.

## Mục đích

Backend khảo thí (`assessment-service`) và chăm sóc khách hàng (`care-service`, phần CSKH ở booking/identity) đã xong nhưng chưa có màn hình. Đợt này làm web để học sinh, gia sư, CSKH và admin dùng được các luồng P16/P18 trên giao diện, phục vụ demo đồ án.

## Mục tiêu

- Đủ màn hình cho mọi endpoint người dùng của P16 và P18 (không tính `/internal/**`).
- Thêm vai trò `SUPPORT` vào web: đăng nhập, vùng `/support`, thanh điều hướng.
- Giữ phong cách sẵn có: `useLoad`, `useAction`, `api()`, `components/common`, `config/labels`, `types/api`.

## Không làm

- Trợ lý AI (P17): khung chat, giải thích câu sai, tóm tắt trình độ. Làm đợt sau.
- Thêm thư viện (biểu đồ, form, state). Biểu đồ tiến bộ vẽ bằng thanh CSS.
- Sửa hành vi backend. Không thêm endpoint mới.

## Không được xảy ra

- Học sinh mất bài đang làm khi lỡ tải lại trang.
- CSKH thấy nút kết luận vụ việc hoặc ghi vi phạm (chỉ admin, phương án B).
- Luồng cũ (vụ việc, kỳ học, buổi học) đổi hành vi.

## Cách đã cân nhắc

1. Gắn bài kiểm tra vào trang kỳ học. Gọn, đúng cấu trúc dữ liệu, nhưng không có chỗ xem mọi bài.
2. **Trang riêng `/learner/exams`, `/tutor/exams` (người dùng chọn).** Một chỗ xem mọi bài của mọi kỳ; bảng điểm vẫn hiện theo từng kỳ trong trang này.

## Vai trò SUPPORT trên web

- `lib/session.ts`: thêm `SUPPORT` vào `Role`, danh sách hợp lệ khi giải mã JWT, `HOME_BY_ROLE.SUPPORT = "/support"`.
- `proxy.ts`: `AREA_ROLE["/support"] = "SUPPORT"`, thêm `/support/:path*` vào `matcher`.
- `site-header.tsx`: `ROLE_LABEL.SUPPORT = "CSKH"`, menu CSKH; thêm mục mới cho các vai trò khác (bên dưới).

## Màn hình

### Học sinh

- **`/learner/exams` "Bài kiểm tra"** (menu mới). Gom bài theo kỳ: lấy `GET /bookings/plans/me`, rồi `GET /assessments/exams?planId=` cho từng kỳ đã chốt trở đi. Mỗi bài hiện loại (đầu kỳ/định kỳ/cuối kỳ), số câu, thời gian, trạng thái (chưa làm / đang làm, còn hạn đến / đã nộp, điểm, cờ nộp muộn). Mỗi kỳ có khối **Bảng điểm**: danh sách bài đã nộp và thanh tiến bộ theo chủ đề (đầu kỳ so với mới nhất, `GET /assessments/plans/{id}/gradebook`).
- **`/learner/exams/[id]`**. Chưa nộp: màn giới thiệu, bấm "Bắt đầu" gọi `start` (gọi lại thì tiếp tục đúng lượt cũ). Làm bài: đồng hồ đếm ngược theo `deadlineAt`, chọn A–D từng câu, đánh dấu câu chưa làm, nút nộp có hỏi lại. Hết giờ thì tự nộp. Đã nộp: màn kết quả (`GET result`): điểm, điểm theo chủ đề, từng câu với đáp án đã chọn, đáp án đúng, lời giải thích.
- **`/learner/support` "Hỗ trợ"** (menu mới). Danh sách phiếu của tôi bên trái, chi tiết bên phải (kiểu `/admin/cases`). Tạo phiếu: nhóm vấn đề, tiêu đề, nội dung, gắn kỳ học (tùy chọn). Chi tiết: trạng thái, luồng tin nhắn, gửi tin; phiếu đã chuyển vụ việc thì ghi rõ.
- **Thẻ buổi học**: thêm link "Liên hệ hỗ trợ" mở `/learner/support?plan=&session=` với form điền sẵn (AD03).

### Gia sư

- **`/tutor/exams` "Khảo thí"** (menu mới), hai tab:
  - *Bài đã giao*: chọn kỳ (kỳ của tôi đã chốt), form giao bài (loại, tiêu đề, số câu 5–50, phút 5–180, chủ đề tùy chọn), danh sách bài của kỳ đó với tình trạng làm bài, bảng điểm của kỳ. Lỗi `NOT_ENOUGH_QUESTIONS` hiện số câu còn có.
  - *Câu hỏi của tôi*: danh sách `GET /assessments/questions/mine` và form thêm câu riêng (môn/cấp, chủ đề, độ khó 1–3, nội dung, 4 đáp án, đáp án đúng, giải thích, nguồn).
- **`/tutor/exams/[id]`**: màn kết quả của học sinh, dùng chung thành phần với học sinh.
- **`/tutor/support` "Hỗ trợ"**: giống học sinh.

### CSKH (vùng mới `/support`)

- **`/support` "Tổng quan"**: số người mỗi tầng, việc mở, liên hệ 30 ngày (`care/stats`); thống kê phiếu theo nhóm (`tickets/stats`); danh sách việc cần làm hôm nay.
- **`/support/tickets` "Phiếu hỗ trợ"**: lọc theo trạng thái; chi tiết có trả lời, "Đã giải quyết", "Chuyển thành vụ việc" (chỉ khi phiếu gắn buổi học), "Tạo FAQ từ phiếu" (mở form FAQ điền sẵn câu hỏi và câu trả lời cuối).
- **`/support/care` "Chăm sóc"**: lọc theo tầng; chi tiết học sinh: tầng hiện tại và lý do, lịch sử tầng, việc cần làm (đánh dấu xong kèm ghi chú), nhật ký liên hệ, form ghi liên hệ (kênh, đã liên lạc được, nội dung), nút "Xem số điện thoại" (ghi nhật ký). Nút "Xếp tầng lại" gọi `recompute`.
- **`/support/cases` "Vụ việc"**: danh sách vụ (`GET /bookings/admin/cases`, SUPPORT đọc được). `CaseBox` thêm `viewer="SUPPORT"`: ghi liên hệ từng bên, xem số điện thoại hai bên, đề xuất kết luận; không có nút kết luận. Form "Đề xuất vi phạm người thuê".
- **`/support/faqs` "FAQ"**: danh sách, thêm, sửa, ẩn/hiện; danh sách "Câu trợ lý chưa trả lời được", đánh dấu đã xử lý.

### Admin

- **`/admin/questions` "Ngân hàng câu hỏi"** (menu mới): lọc trạng thái/môn/cấp; soạn câu; nhập CSV (dán nội dung hoặc chọn tệp, đọc bằng `File.text()`; lỗi từng dòng hiện thành danh sách); duyệt/từ chối câu chờ duyệt (câu riêng của gia sư) kèm ghi chú.
- **`/admin/cases`**: thêm khối "Đề xuất vi phạm từ CSKH" (duyệt/từ chối kèm ghi chú).
- **`/admin/support` "CSKH"** (menu mới): tạo tài khoản CSKH; xem thống kê phiếu và số người mỗi tầng.

## Mã nguồn

- Thư mục mới `features/assessment/` và `features/care/`; trang trong `app/(workspace)/...` chỉ gọi component như các trang hiện có.
- Kiểu dữ liệu thêm vào `types/api.ts`; nhãn (loại bài, nhóm phiếu, trạng thái phiếu, tầng, kênh liên hệ) vào `config/labels.ts`.
- Một component `ResultView` dùng chung cho học sinh và gia sư; một `TicketThread` dùng chung cho học sinh, gia sư, CSKH.
- Cập nhật `docs/api/README.md` nếu tài liệu đang liệt kê màn hình theo endpoint.

## Quyết định của tôi (người dùng kiểm tra lại)

- **Không thêm endpoint "bài của tôi".** Trang `/learner/exams` gọi `exams?planId=` cho từng kỳ. Số kỳ mỗi người ít, nên chấp nhận được. Ghi chú `shortcut` trong mã: khi số kỳ lớn thì thêm `GET /assessments/exams/me`.
- **Lưu đáp án đang làm trong `sessionStorage`** theo `attemptId`, để tải lại trang không mất bài. Backend chỉ nhận đáp án khi nộp.
- **Hết giờ tự nộp.** Backend vẫn nhận bài nộp muộn và gắn cờ, nên đây chỉ là tiện cho học sinh.
- **CSKH thấy học sinh theo mã rút gọn** (8 ký tự đầu UUID). Backend care không trả tên; số điện thoại xem qua nút có ghi nhật ký.
- Kỳ đủ điều kiện giao bài lấy theo trạng thái kỳ trả về từ booking; backend vẫn là nơi kiểm tra cuối.

## Kiểm tra

- `npm run typecheck` sạch.
- Chạy web với backend (docker compose), đi qua bằng tài khoản demo: gia sư giao bài → học sinh làm, tải lại giữa chừng, nộp → gia sư xem kết quả và bảng điểm; học sinh gửi phiếu → CSKH trả lời, chuyển vụ việc, tạo FAQ; CSKH ghi liên hệ chăm sóc, đề xuất vi phạm → admin duyệt; admin nhập CSV, duyệt câu, tạo tài khoản CSKH.

## Để lại cho người làm

Bố cục chi tiết từng màn, chữ hiển thị, thứ tự làm (đề xuất: SUPPORT + khảo thí trước, CSKH sau).
