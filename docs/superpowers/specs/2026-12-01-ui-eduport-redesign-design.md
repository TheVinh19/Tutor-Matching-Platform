# Làm mới giao diện web theo phong cách Eduport — Thiết kế

**Ngày:** 2026-12-01 · **Phạm vi:** `web/` (Next.js 16, Tailwind v4, shadcn/Base UI) · **Không đụng backend.**

## 1. Ý định và lý do

Giao diện hiện tại là theme shadcn mặc định (trắng, cam, một header ngang chung cho mọi vai trò, nội dung `max-w-6xl`). Người dùng thấy "chán, trông như AI làm". Mục tiêu: nhìn vào thấy **chuyên nghiệp, đúng chất nền tảng giáo dục** để bảo vệ đồ án tốt nghiệp.

Hướng thẩm mỹ người dùng đã chọn (qua mockup trong buổi brainstorm): **Eduport** (template LMS của Webestica) — xanh dương giáo dục, điểm nhấn vàng gạch chân, thẻ số liệu nền pastel, khối navy với huy hiệu nổi quanh hình hero.

## 2. Mục tiêu / Ngoài phạm vi / Phản mục tiêu

**Mục tiêu**
- Bộ token màu, font, bo góc mới áp cho toàn app qua `globals.css` → mọi trang hưởng ngay.
- Trang công khai (trang chủ, danh sách gia sư, hồ sơ gia sư) và đăng nhập/đăng ký có bố cục kiểu Eduport.
- Workspace của 4 vai trò dùng chung **khung sidebar** (kiểu Studio Admin) phủ màu Eduport.
- Trang Tổng quan mỗi vai trò có lời chào + hàng thẻ số liệu pastel.

**Ngoài phạm vi**
- Không thêm API/backend, không đổi nghiệp vụ, không đổi route.
- Không dựng lại từng trang con của workspace; chúng đổi diện mạo nhờ token + component chung.
- Không làm dark mode (giữ khối `.dark` mặc định, không kiểm chứng).

**Phản mục tiêu** (xong mà dính một trong các điều này là thất bại)
- Chép code, hình ảnh hoặc tài nguyên của Eduport (template trả phí). Chỉ học phong cách, tự dựng bằng Tailwind.
- Số liệu giả: thẻ số liệu và con số trên trang chủ chỉ hiện dữ liệu thật lấy từ API sẵn có; không có thì bỏ thẻ đó.
- Làm hỏng chức năng đang chạy (form, lịch, bài kiểm tra, ticket) vì đổi layout.
- Tràn ngang ở 360px.

## 3. Ràng buộc

- Stack: Next.js 16 App Router, Tailwind v4 (`@theme inline`), shadcn với **Base UI** (không phải Radix), Lucide. Không thêm dependency trừ khi thật cần.
- Tên thương hiệu: **Lumi** (đang dùng trong `app/layout.tsx` và `site-header.tsx`). Mockup ghi "GiaSư" chỉ là chữ tạm.
- Font: giữ **Be Vietnam Pro** (đã nạp, hỗ trợ tiếng Việt). Thêm weight 800 cho tiêu đề hero.
- Hình ảnh: không tải ảnh từ nguồn ngoài lúc runtime. Hero dùng **SVG minh hoạ tự vẽ** (khối navy + nhân vật học sinh đơn giản + huy hiệu nổi), `aria-hidden`. Có chỗ để thay bằng ảnh người thật đặt trong `web/public/` nếu người dùng cung cấp sau.
- Sau mỗi thay đổi: `docker compose up -d --build web` (quy ước dự án).

## 4. Các phương án đã cân nhắc

| Phương án | Mô tả | Đánh đổi |
|---|---|---|
| **1. Màu Eduport + khung sidebar (đã chọn)** | Trang công khai theo bố cục Eduport; workspace dùng sidebar có nhóm như Studio Admin, phủ màu Eduport | Nhất quán về màu/chất liệu; sidebar chứa đủ 5–9 mục mỗi vai trò; trang nhiều dữ liệu có đủ chỗ |
| 2. Eduport toàn bộ | Workspace kiểu "trang cá nhân": ảnh bìa navy + tab ngang | Đồng bộ tuyệt đối nhưng tab ngang chỉ ~6 mục (Gia sư có 9), trang lịch/bảng điểm/ticket bị chật |
| Loại sớm | Theo Rikkei Jobs (đỏ trầm) | Người dùng muốn bản sắc khác |
| Loại sớm | Cài nguyên Studio Admin | Template dùng Radix; dự án dùng Base UI → phải viết lại các trang đang chạy |

Người dùng chọn **Phương án 1**.

## 5. Phần đã quyết

### 5.1 Token (thay trong `web/src/app/globals.css`, khối `:root`)

| Token | Giá trị | Dùng cho |
|---|---|---|
| `--primary` | `#C2410C` (cam, giữ màu thương hiệu theo yêu cầu 2026-12-01) | CTA, link, mục menu đang chọn |
| `--primary-foreground` | `#FFFFFF` | |
| `--ring` | `#C2410C` | focus |
| `--background` | `#FFFFFF` (trang công khai) | |
| `--page` (mới) | `#F5F7F9` | nền vùng làm việc workspace |
| `--foreground` / `--heading` (mới) | `#24292D` | tiêu đề, chữ quan trọng |
| `--muted-foreground` | `#595D69` | chữ phụ (đạt 4.5:1 trên trắng) |
| `--border`, `--input` | `#E8ECF1` | viền |
| `--accent` | `#FFF1E6`, `--accent-foreground` `#C2410C` | nền mục chọn, chip |
| `--navy` (mới) | `#1D3B53` | khối hero, footer |
| `--highlight` (mới) | `#F7C32E` | gạch chân vàng, ngôi sao |
| `--destructive` | `#D6293E` | |
| Pastel (mới) | `--pastel-1 #FEF5E4`, `--pastel-2 #ECEEF1`, `--pastel-3 #F1EEFB`, `--pastel-4 #E7F5F6` | nền thẻ số liệu |
| Trạng thái | thành công `#0A8F67`/`#E7F8F3`; cảnh báo `#B7791F`/`#FEF5E4`; thông tin `#066AC9`/`#E6F0FA` | badge |
| `--radius` | `0.5rem` (control 8px, card 10–12px) | |

Token mới phải được map trong `@theme inline` (`--color-page`, `--color-heading`, `--color-navy`, `--color-highlight`, `--color-pastel-1..4`) trước khi dùng utility.

### 5.2 Khung layout

- `app/layout.tsx` chỉ còn `<html>/<body>` + font; bỏ `SiteHeader` và `<main max-w-6xl>` khỏi root.
- `app/(public)/layout.tsx` (mới): `PublicHeader` (logo Lumi, chip "Môn học", menu Trang chủ · Tìm gia sư · Trở thành gia sư, ô tìm kiếm, Đăng nhập/Đăng ký hoặc nút "Vào trang của tôi" khi đã đăng nhập) + nội dung + `SiteFooter` nền navy.
- `app/(auth)/layout.tsx` (mới): header tối giản + chia 2 cột từ 1024px (minh hoạ/giới thiệu bên trái, form bên phải); dưới 1024px chỉ form.
- `app/(workspace)/layout.tsx` (mới): `WorkspaceShell` — top bar trắng 56px (logo, ô tìm kiếm, chuông thông báo, avatar + menu tài khoản có đăng xuất) + sidebar trắng ~240px, mục chọn nền `--accent` chữ `--primary`, có tiêu đề nhóm; nội dung trên nền `--page`. Dưới 1024px: ẩn sidebar, nút "Mở menu" mở ngăn kéo.
- Menu lấy từ `NAV` hiện có trong `site-header.tsx`, chuyển thành cấu hình có nhóm + icon Lucide (ví dụ Gia sư: *Giảng dạy* — Tổng quan, Lịch rảnh, Lịch dạy, Khảo thí; *Phát triển* — Hồ sơ, EXP & Hạng, Nhận xét; *Tài khoản* — Thông báo, Hỗ trợ). Giữ nguyên toàn bộ đường dẫn.

### 5.3 Trang công khai

- **Trang chủ** `(public)/page.tsx`: hero 2 cột — tiêu đề 800 có cụm từ gạch vàng, mô tả, 3 dấu tích, ô tìm gia sư (Môn học · Hình thức · nút "Tìm gia sư" → `/tutors?...` dùng đúng tham số lọc mà trang tìm kiếm đang đọc); bên phải SVG minh hoạ trên khối navy + 2 thẻ nổi + icon môn học. Dưới: 4 thẻ pastel (chỉ số thật nếu có API, không thì đổi thành 4 thẻ giá trị: "Gia sư đã duyệt", "Ca 120 phút, giữ chỗ 24 giờ", "Theo dõi điểm số", "Hỗ trợ CSKH" — **không số giả**), mục "Gia sư nổi bật" lấy từ API tìm kiếm sẵn có, 3 khối tính năng hiện có (giữ nội dung `FEATURES`), CTA "Trở thành gia sư".
- **Danh sách gia sư** `/tutors`: banner nhỏ navy/pastel + bộ lọc ở trên, lưới thẻ gia sư kiểu Eduport (dải màu theo môn, tên, sao, số buổi, giá, môn/cấp). Logic lọc giữ nguyên trong `features/tutors`.
- **Hồ sơ gia sư** `/tutors/[id]`: đầu trang có avatar + tên + hạng + đánh giá, nội dung chính + aside đặt lịch (sticky từ 1024px).

### 5.4 Workspace

- `PageTitle` (trong `components/common.tsx`) đổi kiểu: H1 20–24px màu heading, mô tả, khu vực nút bên phải; giữ API component.
- `StatusBadge`, `Card`, `Button`, `Input`, `Badge` đổi kiểu qua token; giữ API.
- Trang Tổng quan 4 vai trò: lời chào ("Chào {tên}") + hàng thẻ số liệu pastel tính từ dữ liệu mà trang đó **đã tải** (ví dụ số kế hoạch đang học, số buổi tuần này) + nội dung hiện có bên dưới. Không gọi API mới chỉ để có số.
- Danh sách lịch: mỗi buổi có vạch màu trái theo trạng thái + badge (theo mockup).

### 5.5 Responsive và tiếp cận

- <768px một cột, padding 16px; 768–1023px padding 24px; ≥1024px hiện sidebar/2 cột hero.
- Không tràn ngang ở 360px. Control chính cao ≥40px; input trên mobile 16px.
- Focus ring 2px theo `--ring`. SVG trang trí `aria-hidden`. Mỗi trang một H1.

### 5.6 Quyết định sau builder check (do Claude chốt, người dùng có thể sửa)

1. **Thẻ gia sư** chỉ hiện trường có trong `PublicTutor` của API tìm kiếm: tên, hạng, môn/cấp, hình thức, khu vực. **Bỏ giá, sao, số buổi** (API tìm kiếm không có; không gọi N+1). Dải màu đầu thẻ theo môn. Hồ sơ gia sư hiện `taughtSessions` và dữ liệu nhận xét nếu trang đó đã tải.
2. **`/tutors` luôn dùng layout công khai**, kể cả khi đã đăng nhập. Header công khai hiện "Vào trang của tôi" + menu tài khoản khi có session (tái dùng logic đang có ở trang chủ). Mục "Tìm gia sư"/"Xem gia sư" trong sidebar dẫn ra đây.
3. **Ô tìm kiếm ở hero**: cho phép sửa nhỏ `features/tutors/search-page.tsx` để **khởi tạo** state bộ lọc từ `searchParams` (chỉ đọc lúc mở trang; logic lọc/gọi API giữ nguyên). Hero gửi `/tutors?subject=…&mode=…`. Ngoại lệ có chủ đích với "logic lọc giữ nguyên".
4. **Chuông thông báo**: link tới trang thông báo của vai trò, **không có badge số**.
5. **Ô tìm kiếm trên top bar**: **bỏ** ở cả workspace lẫn header công khai (không có tìm kiếm toàn cục). Chip "Môn học" ở header công khai cũng bỏ; giữ ô tìm ở hero.
6. **Lời chào**: Session chỉ có email + vai trò → dùng "Chào bạn 👋" + mô tả theo vai trò; không fetch hồ sơ.
7. **Badge trạng thái**: thêm biến thể `success`, `warning`, `info` vào `components/ui/badge.tsx`; mở rộng kiểu variant của `StatusBadge` cho nhận thêm 3 giá trị này (chữ ký `[label, variant]` giữ nguyên). Mapping nhãn ở `config/labels.ts` cập nhật dần sang biến thể mới.
8. **"Trở thành gia sư"** dẫn tới `/register` (form đã có lựa chọn vai trò Gia sư).

### 5.7 Điều chỉnh khi triển khai (người dùng yêu cầu 2026-12-01)

1. **Giữ màu cam** làm màu thương hiệu: primary `#C2410C`, accent `#FFF1E6`. Navy, vàng nhấn và màu badge trạng thái giữ nguyên.
2. **Đăng nhập dạng popup**: nút "Đăng nhập" trên header mở hộp thoại (Base UI Dialog) chứa form đăng nhập và tài khoản demo. Trang `/login` vẫn giữ cho các lần chuyển hướng từ trang cần đăng nhập.
3. **Trang chủ thêm mục**: "Chọn môn bạn muốn học" (môn lấy từ catalog, bấm vào lọc `/tutors?subjects=…`) và "Học với Lumi trong 3 bước" (thay 3 khối tính năng). Tiêu đề mục căn giữa, có dòng nhỏ màu cam phía trên.

## 6. Để người làm tự quyết

- Chi tiết vẽ SVG minh hoạ hero và icon môn học.
- Chính xác cách nhóm menu Admin và CSKH (theo tinh thần 5.2).
- Chọn số liệu nào trên từng trang Tổng quan, miễn là từ dữ liệu đã tải.
- Có tách `NAV` ra `config/` hay không.
- Thứ tự triển khai (đề xuất: token → khung layout → trang công khai → auth → Tổng quan workspace).

## 7. Tham khảo

- Mockup đã duyệt: `.superpowers/brainstorm/771-1796092650/content/eduport-options.html` (Phương án 1).
- Phong cách: Eduport — https://eduport.webestica.com/ (chỉ tham khảo thị giác).
- Khung sidebar: Studio Admin — https://studio-admin.arhamkhnz.com/dashboard/academy (chỉ tham khảo bố cục).
