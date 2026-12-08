# Xác thực tài khoản: OTP email, quên mật khẩu, ghi nhớ đăng nhập, đăng nhập Google

Ngày: 2026-12-01 · Nhánh: `feature/ui-eduport`

## Mục đích

Hoàn thiện phần tài khoản đã hoãn ngày 25/11: đăng ký phải chứng minh sở hữu email, người dùng tự lấy lại mật khẩu,
và màn đăng nhập có đủ các chức năng như mẫu giao diện (hiện mật khẩu, "Ghi nhớ", "Quên mật khẩu", "Đăng nhập với Google").
`domain-map.md` đã dự kiến các trang `/verify-email`, `/forgot-password`, `/reset-password`.

## Mục tiêu

1. Đăng ký bằng username + **email** + mật khẩu; email được xác minh bằng OTP 6 số gửi qua email (Mailpit khi chạy local).
2. Quên mật khẩu: nhập email, nhận OTP, đặt mật khẩu mới.
3. "Ghi nhớ đăng nhập": token 30 ngày; không tick thì 2 giờ như hiện tại.
4. Đăng nhập Google: lần đầu chọn vai trò Học sinh / Gia sư rồi tạo tài khoản.
5. Giao diện đăng nhập: nút hiện/ẩn mật khẩu, ô "Ghi nhớ", link "Quên mật khẩu", nút Google.

## Ngoài phạm vi

- Đăng nhập bằng số điện thoại, OTP qua SMS (SĐT chưa xác minh, chưa bắt buộc duy nhất).
- Refresh token / thu hồi phiên.
- Đổi email sau khi đăng ký; thêm email cho tài khoản username cũ (chỉ ghi nhận, làm sau).
- Hàng đợi email qua Kafka/outbox.

## Không được xảy ra (anti-goals)

- Lộ tài khoản có tồn tại hay không qua luồng quên mật khẩu.
- Đoán được OTP bằng thử liên tục.
- Người đăng ký giữ chỗ email của người khác rồi chiếm tài khoản khi chủ thật đăng nhập Google.
- Tài khoản demo và tài khoản cũ không đăng nhập được nữa.
- Client secret hay khóa bí mật nằm trong web/repo.

## Cách làm đã chọn (và phương án bị loại)

| Vấn đề | Đã chọn | Bị loại | Lý do |
|---|---|---|---|
| Ai gửi email | identity gọi API nội bộ notification-service; notification gửi SMTP sang Mailpit | identity tự gửi SMTP | Docs ghi email thuộc notification (`domain-map.md:180`); booking đã gọi notification theo cách này |
| Google | Web dùng Google Identity Services lấy ID token; identity kiểm chữ ký bằng JWKS của Google, cấp JWT riêng | Luồng redirect OAuth bằng Spring `oauth2-client` | Không cần client secret, không cấu hình redirect qua gateway/nginx |
| Ghi nhớ | TTL token 30 ngày khi tick | Refresh token lưu DB | Ít việc; chấp nhận token đã cấp không thu hồi được tới khi hết hạn |

## Thiết kế

### Dữ liệu (identity, migration `V5__email_verification.sql`)

- `accounts.email_verified_at timestamptz NULL`. Tài khoản đang có email (demo) được đặt `now()` trong migration;
  `DemoAccountSeeder` tạo tài khoản đã xác minh.
- Bảng `email_codes`: `account_id uuid FK`, `purpose varchar(16) CHECK IN ('VERIFY','RESET')`, `code_hash`, `expires_at`,
  `attempts int DEFAULT 0`, `created_at`. PK `(account_id, purpose)`: mỗi mục đích chỉ một mã còn hiệu lực, mã mới ghi đè mã cũ.
- Mã: 6 chữ số từ `SecureRandom`, lưu hash bằng `PasswordEncoder` sẵn có, hạn 10 phút, sai 5 lần thì mã bị hủy.
  Gửi lại tối thiểu cách 60 giây (dựa vào `created_at`), quá sớm trả 429 `CODE_RESEND_TOO_SOON`.
- Mã dùng đúng thì xóa.

### API identity (đều `permitAll`, qua gateway)

| Method | Path | Body | Kết quả |
|---|---|---|---|
| POST | `/auth/register` | `{username, email, password, role}` | 201 `{email}`; không cấp token. Gửi mã VERIFY. 409 `USERNAME_TAKEN` / `EMAIL_TAKEN` |
| POST | `/auth/verify-email` | `{email, code}` | 200 `LoginResponse` (đăng nhập luôn). 400 `INVALID_CODE` |
| POST | `/auth/verify-email/resend` | `{email}` | 202 luôn (không lộ tồn tại); chỉ gửi nếu tài khoản chưa xác minh |
| POST | `/auth/login` | thêm `remember: boolean` | Như cũ; TTL 30 ngày nếu `remember`. Có email chưa xác minh → 403 `EMAIL_NOT_VERIFIED` (kiểm sau khi khớp mật khẩu) |
| POST | `/auth/password/forgot` | `{email}` | 202 luôn; gửi mã RESET nếu email có tài khoản |
| POST | `/auth/password/reset` | `{email, code, newPassword}` | 204. Đồng thời đánh dấu email đã xác minh (vừa chứng minh sở hữu) |
| POST | `/auth/google` | `{credential, role?}` | 200 `LoginResponse`, hoặc 409 `ROLE_REQUIRED` khi chưa có tài khoản và thiếu `role` |

- Tài khoản username cũ (không email) đăng nhập như trước, không bị chặn.
- Tài khoản bị hạn chế: `verify-email`, `reset`, `google` vẫn trả 403 `ACCOUNT_RESTRICTED` thay vì cấp token.

### Gửi email

- notification-service: `POST /api/v1/notifications/internal/email` `{to, subject, body}` (role SERVICE), gửi bằng
  `spring-boot-starter-mail` tới `MAIL_HOST:MAIL_PORT` (compose: `mailpit:1025`). Nội dung văn bản thuần tiếng Việt.
- identity: một `Mailer` theo mẫu `Notifier` của booking, gửi sau commit, lỗi thì log (best effort).
  Người dùng bấm "Gửi lại mã" nếu không nhận được.

### Đăng nhập Google

- `GOOGLE_CLIENT_ID` đặt ở identity và web (Client ID là công khai). Không có giá trị → web ẩn nút, identity trả 503 `GOOGLE_DISABLED`.
- identity kiểm ID token bằng `NimbusJwtDecoder` với JWKS `https://www.googleapis.com/oauth2/v3/certs`, issuer
  `accounts.google.com` hoặc `https://accounts.google.com`, `aud` = Client ID, `email_verified = true`.
- Tìm tài khoản theo email:
  - Đã có, đã xác minh → đăng nhập.
  - Đã có, **chưa xác minh** → đánh dấu xác minh và **thay mật khẩu bằng hash ngẫu nhiên** (người giữ chỗ email mất quyền);
    chủ email đặt mật khẩu qua "Quên mật khẩu" nếu cần.
  - Chưa có → cần `role` (LEARNER/TUTOR); tạo tài khoản email đã xác minh, không username, mật khẩu là hash ngẫu nhiên.
- Không cần lưu `google_sub`: email đã xác minh là khóa liên kết.

### Web (Next.js)

- `/login`: thêm nút hiện mật khẩu, ô "Ghi nhớ" (gửi `remember`), link `/forgot-password`, nút Google (script
  `https://accounts.google.com/gsi/client`). Lỗi `EMAIL_NOT_VERIFIED` → chuyển `/verify-email?email=…`.
  Google trả `ROLE_REQUIRED` → hiện chọn vai trò ngay trên trang, gửi lại cùng `credential`.
- `/register`: thêm ô email; thành công → `/verify-email?email=…`.
- `/verify-email`: nhập mã, nút "Gửi lại mã" (đếm ngược 60 giây); đúng mã → đặt cookie như đăng nhập rồi về trang chủ theo vai trò
  (gia sư mới → `/tutor/profile` như hiện nay).
- `/forgot-password` → nhập email → `/reset-password?email=…` nhập mã + mật khẩu mới → về `/login` kèm thông báo.
- Các route đổi token lấy cookie (`/auth/verify-email`, `/auth/google`) dùng lại `exchangeForSession`; cookie `maxAge` đã theo `expiresIn`.
- Các trang mới dùng bố cục hai cột của login/register hiện có.

### Kiểm thử

- `AuthApiTest`: đăng ký → mã → xác minh → đăng nhập; mã sai 5 lần; mã hết hạn; gửi lại quá sớm; forgot với email không tồn tại vẫn 202;
  reset đổi mật khẩu; login chưa xác minh 403; `remember` cho `expiresIn` 30 ngày; Google với decoder giả (cả ba nhánh tìm tài khoản).
- notification: test endpoint email với `JavaMailSender` giả.
- Thử tay trên trình duyệt: đăng ký, đọc mã trong Mailpit (`localhost:8025`), xác minh, quên mật khẩu.

### Tài liệu cần cập nhật

`docs/api/README.md`, `domain-map.md` (bỏ "chưa tích hợp email" trong `overview.md`), và thông báo cho user:
đăng nhập Google chưa có trong `Tai lieu/` (cần bổ sung P01 khi sửa tài liệu). Bộ nhớ `scope-decisions-2026-11` cập nhật: OTP đã làm.

## Để người làm tự quyết

Câu chữ tiếng Việt của email và trang, bố cục chi tiết, tên class/hàm, cách tổ chức test.

## Quyết định do Claude tự đặt (user kiểm lại)

- Email bắt buộc khi đăng ký, vẫn giữ username.
- OTP 6 số, 10 phút, 5 lần sai, gửi lại cách 60 giây.
- Chưa xác minh thì chưa đăng nhập được (tài khoản cũ không email thì vẫn được).
- Google đăng nhập vào email chưa xác minh thì thay mật khẩu cũ.
- Gửi email kiểu best effort, không hàng đợi.
