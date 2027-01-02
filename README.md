# Nền tảng gia sư

Lumi kết nối phụ huynh, học sinh với gia sư: tìm gia sư, lập kế hoạch học, thanh toán, học, nghiệm thu, chi trả, khảo thí, trợ lý AI và chăm sóc khách hàng. Nghiệp vụ theo các tài liệu trong `Tai lieu/`. Mọi khoản tiền chỉ mô phỏng hoặc đi qua sandbox.

Xem [cây thư mục](docs/repository-layout.md), [kiến trúc](docs/architecture/overview.md), [bản đồ nghiệp vụ và giao diện](docs/architecture/domain-map.md), [luồng nghiệp vụ](docs/architecture/flows.md), [API](docs/api/README.md), [quy ước](docs/conventions.md), [kết quả nghiệm thu giai đoạn 1](docs/acceptance/phase-1.md).

## Phiên bản

| Thành phần | Phiên bản |
|---|---|
| Java | 25 trở lên (LTS 25 trong image) |
| Maven | 3.9 trở lên |
| Spring Boot, Spring Cloud | 4.1, 2025.1 |
| Node.js | 24 (chấp nhận 25) |
| Next.js, React | 16, 19 |
| PostgreSQL | 17 |
| Docker | Docker Desktop, Compose v2 |

Lỗi `release version 25 not supported` nghĩa là `JAVA_HOME` đang trỏ tới JDK cũ.

## Cấu trúc

- `server/api-gateway/`: cổng vào, 8080 trong Docker, 8090 trên máy.
- `server/services/`: identity (8081), tutor (8082), booking (8083), payment (8084), notification (8085), assessment (8086), care (8087), ai (8089).
- `server/libs/common-core/`: code dùng chung gồm bảo mật, sự kiện, thời gian và lỗi API.
- `web/`: Next.js, bốn khu vực Người thuê, Gia sư, CSKH và Admin.
- `mock/payment-provider/`: đối tác thanh toán giả lập, cổng 9000.
- `infra/`: Compose, PostgreSQL, Kafka, Redis, Mailpit, Nginx, script demo.
- `docs/`: kiến trúc, API, database, quy ước, nghiệm thu, thiết kế từng chức năng.
- `Tai lieu/`: DOCX gốc, không tự sửa.

## Chạy Docker

Cần Docker Desktop đang chạy Linux containers, Compose v2. Tại thư mục gốc:

```powershell
Copy-Item .env.example .env
# Chỉ hạ tầng:
docker compose --env-file .env -f infra/compose.yaml up -d
# Hoặc toàn bộ ứng dụng và hạ tầng:
docker compose --env-file .env -f infra/compose.yaml --profile app up -d --build
```

Đưa dữ liệu về mặc định (xóa volume, mất mọi dữ liệu kể cả tài khoản tự tạo; seed demo chạy lại, `.env` giữ `SPRING_PROFILES_ACTIVE=demo`):

```powershell
docker compose --env-file .env -f infra/compose.yaml --profile app down -v
docker compose --env-file .env -f infra/compose.yaml --profile app up -d --build
```

Cập nhật code khi stack đang chạy (ví dụ chỉ đổi web và tutor-service):

```powershell
docker compose --env-file .env -f infra/compose.yaml --profile app up -d --no-deps --build web tutor-service
docker compose --env-file .env -f infra/compose.yaml --profile app restart api-gateway
```

Chỉ xóa dữ liệu mới thêm, giữ mọi tài khoản demo (kể cả tutor3–tutor57) cùng hồ sơ, lịch rảnh và kế hoạch seed (không trả lịch rảnh hay hồ sơ demo đã sửa về mặc định): `cd infra; powershell -File postgres/clean-non-demo.ps1`.

Tài khoản demo đăng nhập bằng email `admin@`, `support@` (nhân viên CSKH), `tutor1@`, `tutor2@`, `learner1@`, `learner2@` + `demo.giasu.vn`, mật khẩu là `DEMO_PASSWORD` (mặc định `Demo@12345`).

Website qua Nginx: http://localhost:8088; web: http://localhost:3000; Mailpit: http://localhost:8025. Health mẫu: http://localhost:8088/api/v1/identity/health.

Volume PostgreSQL tạo trước khi có assessment/care/ai chưa có `assessment_db`, `care_db`, `ai_db` (script khởi tạo chỉ chạy với volume mới). Tạo thêm mà không mất dữ liệu cũ (script chạy lại nhiều lần vẫn an toàn):

```powershell
docker compose --env-file .env -f infra/compose.yaml up -d postgres
docker compose --env-file .env -f infra/compose.yaml exec -T postgres psql -U postgres -v ON_ERROR_STOP=1 -f /docker-entrypoint-initdb.d/02-p16-p18.sql
```

Lần đầu cần tải image/dependency và chờ khởi động. Stack nhiều JVM cần đủ RAM; có thể chỉ bật hạ tầng và chạy service liên quan từ IDE. Các cổng local bind loopback, chưa phải cấu hình production.

## Thanh toán qua VNPAY Sandbox

Người học thanh toán trên trang VNPAY Sandbox. Thiếu cấu hình thì nút "Thanh toán" báo lỗi.

1. Đăng ký merchant thử nghiệm tại `https://sandbox.vnpayment.vn/devreg/`. VNPAY gửi `vnp_TmnCode` và `vnp_HashSecret` qua email.
2. Điền `VNPAY_TMN_CODE` và `VNPAY_HASH_SECRET` vào `.env`, rồi chạy lại `up -d payment-service`.
3. Khai báo IPN URL với VNPAY: `https://<domain>/api/v1/payments/webhooks/vnpay`. Máy local không nhận được IPN; kết quả được ghi khi trình duyệt quay lại trang thanh toán của Lumi, nên đừng đóng trang VNPAY trước khi nó tự chuyển về.

Thẻ thử và mã lỗi: mục VNPAY Sandbox trong [docs/mock-contract.md](docs/mock-contract.md). VNPAY chạy giờ thật: không thanh toán được khi đồng hồ demo đi trước, và không tua được khi còn hóa đơn VNPAY đang chờ.

## Trả lương gia sư và hoàn tiền học sinh qua PayPal Sandbox (không bắt buộc)

1. Đăng nhập `https://developer.paypal.com/dashboard`, vào **Apps & Credentials**, chế độ **Sandbox**, tạo app loại Merchant.
2. Điền `PAYPAL_CLIENT_ID` và `PAYPAL_CLIENT_SECRET` vào `.env`, rồi chạy lại `up -d payment-service`. Không dùng khóa Live.
3. Lấy email một tài khoản Personal ở **Testing Tools > Sandbox Accounts**, điền vào `PAYPAL_DEMO_EMAIL` trong `.env`: các tài khoản demo gia sư và học sinh có sẵn PayPal này. Tài khoản khác tự nhập ở Hồ sơ.
4. Đến ngày chi hoặc sau khi hoàn, đăng nhập `https://www.sandbox.paypal.com` bằng tài khoản Personal đó để xem tiền đã nhận.

Chi tiết: mục PayPal Sandbox trong [docs/mock-contract.md](docs/mock-contract.md).

## Thanh toán qua SePay Sandbox (không bắt buộc)

Kênh này chỉ còn ở API (`provider: SEPAY_SANDBOX`), web không cho chọn. Để dùng, cần một tài khoản [my.sepay.vn](https://my.sepay.vn) đã bật Test mode và [SePay CLI](https://developer.sepay.vn/vi/agents/cli/cai-dat). CLI chuyển webhook về máy nên không cần URL công khai. Chỉ dùng Test mode, không nối tài khoản ngân hàng thật.

1. Tạo tài khoản ngân hàng thử và webhook ký HMAC. Chọn một chuỗi bí mật dài, đặt vào biến môi trường `SECRET`:

   ```bash
   sepay login
   sepay sandbox init --bank ACB --yes
   printf '%s' "$SECRET" | sepay webhook create --listen-only --bank-mode all --event-type in --auth-type hmac --secret -
   ```

2. Điền `.env`: `SEPAY_WEBHOOK_SECRET` (chuỗi trên), `SEPAY_BANK=ACB`, `SEPAY_ACCOUNT_NUMBER` và `SEPAY_ACCOUNT_NAME` (xem bằng `sepay bank-account list`). `SEPAY_API_TOKEN` là token tạo ở API Access trong Test mode, cần cho nút "Kiểm tra trạng thái" và đối soát hằng ngày với SePay. Rồi chạy lại `up -d payment-service`.
3. Mở một terminal nhận webhook, để chạy suốt lúc demo:

   ```bash
   sepay webhook listen --forward http://localhost:8088/api/v1/payments/webhooks/sepay
   ```

4. Tạo hóa đơn qua API với `provider: SEPAY_SANDBOX`. Mô phỏng chuyển khoản với đúng số tiền và mã hóa đơn trên trang, hoặc sửa một trong hai để xem ca lỗi:

   ```bash
   sepay sandbox simulate payment_in --bank-account <xid tài khoản> --amount 400000 --override content=LUMI0123456789
   ```

SePay chạy giờ thật: không chọn được kênh này khi đồng hồ demo đi trước, và không tua được khi còn hóa đơn SePay đang chờ.

## Hướng dẫn demo

Đồng hồ demo, mô phỏng thanh toán và cách dựng từng tình huống nghiệm thu: [docs/demo-guide.md](docs/demo-guide.md).

## Demo một tháng học

Script chạy qua API thật: `learner2` trả 1.600.000đ cho 8 buổi với `tutor1`, rồi đồng hồ demo đi hết 7 buổi đã nghiệm thu. Cần stack chạy với `SPRING_PROFILES_ACTIVE=demo` và Node.js trên máy. Script tua đồng hồ của cả hệ thống, nên bấm "Đặt lại demo" ở `/admin/demo` trước khi chạy; nút này xóa mọi dữ liệu ngoài dữ liệu mẫu.

```powershell
node --env-file=.env infra/demo/one-month.mjs
```

1. Ở `/admin/demo`, tua tới giờ buổi 8 (script in ra). `tutor1` bấm bắt đầu, tua thêm 2 giờ, `tutor1` kết thúc, `learner2` xác nhận.
2. Bấm "Tới 23:59 ngày 8": `/admin/payouts` có đợt chi 8 buổi, gia sư 1.360.000đ, phí Lumi 240.000đ.
3. Bấm "Tới 00:00 ngày 10": `tutor1` thấy "Đã nhận" ở `/tutor/income`; `/admin/finance` có tổng thu, đã chi và phí.

Thêm `--all` để script tự làm cả ba bước và kiểm tra số tiền. Muốn xem lệnh chi bị từ chối, đổi tài khoản nhận tiền của `tutor1` thành số có đuôi `999` trước bước 3, rồi bấm "Chi lại" ở `/admin/payouts`.

## Ngân hàng câu hỏi mẫu

`node infra/demo/check-questions.mjs` đếm và kiểm tra câu mẫu ngay trên file SQL: câu trùng, phương án trùng, thiếu lời giải, lệch độ khó, công thức lỗi. Thêm `--topics` để xem theo chủ đề. Chỉ Toán lớp 9 đã duyệt; các nhóm còn lại nạp ở trạng thái chờ, admin duyệt ở `/admin/questions` thì mới dùng để tạo đề được.

## Chạy từ IDE hoặc terminal

Bật hạ tầng trước, mỗi app một PowerShell riêng:

```powershell
$env:DB_PASSWORD = 'local_account_change_me' # Khớp ACCOUNT_DB_PASSWORD trong .env
$env:JWT_SECRET = 'local_jwt_secret_change_me_min_32_bytes' # Giống nhau ở mọi service, >= 32 byte
$env:DEMO_PASSWORD = 'Demo@12345' # Chỉ identity: tạo 6 tài khoản demo
mvn -f server/services/identity-service/pom.xml spring-boot:run
```

Service khác dùng đường dẫn và mật khẩu tương ứng, cùng `JWT_SECRET`. Tutor và booking thêm `$env:SPRING_PROFILES_ACTIVE = 'demo'` để nạp dữ liệu demo (Flyway `db/demo`). DB_URL, DB_USERNAME, DB_PASSWORD, SERVER_PORT có thể ghi đè qua env. Identity giữ account_db/account_app; booking giữ learning_db/learning_app để không tác động dữ liệu cũ.

```powershell
mvn -f server/api-gateway/pom.xml spring-boot:run
```

Web trong terminal khác:

```powershell
Set-Location web
Copy-Item .env.example .env.local
npm ci
npm run dev
```

Web (Next.js + Tailwind + shadcn/ui, theme cam kiểu Eduport, sidebar theo vai trò) giữ JWT trong cookie httpOnly: `/auth/login` đăng nhập và đặt cookie, `/bff/v1/...` gắn Bearer token rồi chuyển tới gateway `/api/v1/...`. `src/proxy.ts` chặn vào `/learner`, `/tutor`, `/admin`, `/support` sai vai trò (chỉ phục vụ trải nghiệm; backend vẫn kiểm tra quyền). Đặt `DEMO_PASSWORD` cho web để trang `/login` có nút đăng nhập nhanh. Gateway mở health và API nghiệp vụ identity/tutors/bookings/notifications/assessments/care/ai (xem [docs/api](docs/api/README.md)), chặn `/api/v1/*/internal/**` và API payment.

## Đăng nhập demo (mock)

Người dùng mới đăng ký bằng username, email và mật khẩu rồi nhập mã từ Mailpit. Trang quên mật khẩu cũng gửi mã qua email. Email mã và email thông báo về lịch, tiền dùng chung máy chủ thư; tài khoản `@demo.giasu.vn` luôn vào Mailpit. Để gửi về hộp thư thật, đặt `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` trong `.env` rồi chạy lại `notification-service`; Gmail dùng `smtp.gmail.com`, `587` và Mật khẩu ứng dụng. Để bật đăng nhập Google, đặt `GOOGLE_CLIENT_ID` trong `.env` và khai báo origin của web (ví dụ `http://localhost:8088`) trong Authorized JavaScript origins của OAuth Web client. Khi đặt `DEMO_PASSWORD`, các tài khoản demo dùng chung mật khẩu đó và đăng nhập trực tiếp.

**Đăng nhập mạng xã hội** trên popup, `/login` và `/register`

- Google dùng OAuth Web client và nút Google Identity Services. Thêm từng origin được dùng, gồm cả cổng nếu có.
- Trong Meta for Developers, cấu hình Facebook Login cho web, bật JavaScript SDK, khai báo miền HTTPS của web và cho phép quyền email. Khi ứng dụng còn ở chế độ phát triển, dùng tài khoản có quyền thử nghiệm. Đặt `FACEBOOK_APP_ID` và `FACEBOOK_APP_SECRET` trong `.env`. Chỉ identity-service nhận secret. Web dùng SDK và Graph API v24.0.
- Khi liên kết Facebook lần đầu, chọn vai trò nếu email mới và nhập mã từ email (local xem Mailpit ở http://localhost:8025). Sau đó Lumi nhận diện theo ID Facebook trong ứng dụng. Tài khoản ADMIN/SUPPORT không liên kết Facebook.
- Sau khi thay đổi `.env`, chạy `docker compose --env-file .env -f infra/compose.yaml --profile app up -d --no-deps identity-service web` rồi `docker compose --env-file .env -f infra/compose.yaml --profile app restart api-gateway`. Nút chưa cấu hình sẽ bị vô hiệu hóa.


| Email | Vai trò | Dữ liệu demo (profile `demo`) |
|---|---|---|
| `admin@demo.giasu.vn` | ADMIN | Duyệt hồ sơ |
| `tutor1@demo.giasu.vn` | TUTOR | Hồ sơ đã duyệt (Toán/Anh, linh hoạt), lịch rảnh T2/T4/T6/T7 08–12, T3/T5 18–22 |
| `tutor2@demo.giasu.vn` | TUTOR | Hồ sơ chờ duyệt (Văn, online) |
| `tutor3@` … `tutor17@demo.giasu.vn` | TUTOR | 15 hồ sơ đã duyệt, có video, phủ đủ mọi môn × cấp, hạng 1–3, lịch rảnh sáng/chiều/tối/cuối tuần. tutor4 có một bản sửa hồ sơ đang chờ duyệt |
| `tutor18@` … `tutor52@demo.giasu.vn` | TUTOR | 35 hồ sơ để thử tìm kiếm: trùng tên, một hoặc nhiều môn, đủ hình thức, khu vực, hạng, EXP. Lịch: kín tuần, một khung, đã hết hạn (`tutor46`), chưa bắt đầu (`tutor51`), không có (`tutor52`) |
| `tutor53@` … `tutor57@demo.giasu.vn` | TUTOR | 5 hồ sơ không được hiện khi tìm: chờ duyệt, bị từ chối, nháp, chưa có video, video chờ duyệt |
| `learner1@demo.giasu.vn` | LEARNER | Kế hoạch đã chốt với tutor1, T3/T5 18:00–20:00. Khóa học ba kỳ với tutor3, T2/T4 19:00–21:00, và một lần gia hạn bị từ chối. Các kỳ mẫu này không có hóa đơn |
| `learner2@demo.giasu.vn` | LEARNER | Trống, để demo đặt lịch |
| `support@demo.giasu.vn` | SUPPORT | Bảy yêu cầu hỗ trợ mẫu, đủ mọi trạng thái |

## Kiểm tra

```powershell
mvn -B -f server/pom.xml verify
mvn -B -f mock/payment-provider/pom.xml verify
npm --prefix web run typecheck
npm --prefix web test
npm --prefix web run build
```

- `*PostgresTest` chạy trên PostgreSQL thật qua Testcontainers và tự bỏ qua khi Docker không chạy. Sửa logic lịch hoặc tiền thì phải chạy với Docker bật và xem số test bị bỏ qua bằng 0.
- Chỉ test một service: `mvn -B -f server/pom.xml -pl services/booking-service -am test`.
- Kiểm thử E2E chạy bằng Playwright trên stack riêng `lumi-e2e`, không đụng dữ liệu của stack `giasu`. Cách chạy ở [web/tests/e2e/README.md](web/tests/e2e/README.md).
- Hiệu năng: số đo và cách đo lại ở [docs/acceptance/performance.md](docs/acceptance/performance.md).

CI chạy test backend, đối tác giả lập và web. Khi push vào `develop` và test xanh, CI đẩy 11 image `ghcr.io/thevinh19/lumi-<service>` lên GHCR với tag `develop` và mã commit; chưa tự deploy. Server đặt `IMAGE_TAG` trong `.env` bằng mã commit đầy đủ, vì tag `develop` có thể lẫn phiên bản, rồi chạy `pull` và `up -d --no-build`.

## Sao lưu và phục hồi

Sao lưu mọi database cùng role vào một file, không dừng ứng dụng:

```powershell
docker compose --env-file .env -f infra/compose.yaml exec -T postgres sh -c "pg_dumpall -U postgres > /tmp/giasu.sql"
docker compose --env-file .env -f infra/compose.yaml cp postgres:/tmp/giasu.sql giasu.sql
docker compose --env-file .env -f infra/compose.yaml exec -T postgres rm /tmp/giasu.sql
```

File này chứa dữ liệu cá nhân và mật khẩu đã băm: không commit, không gửi cho người khác.

Tệp học liệu và bài nộp nằm trong `assessment_db`, nên file sao lưu lớn dần theo chúng. Trước khi đặt `COURSEWORK_RETENTION_ENABLED=true`, đọc dòng log `Retention is off` của `assessment-service` để biết số lớp, số tệp sẽ xóa, và tạo một bản sao lưu. Nội dung tệp đã xóa chỉ lấy lại được từ bản sao lưu đó.

Luôn thử phục hồi vào một PostgreSQL riêng trước, không phục hồi đè lên dữ liệu đang dùng:

```powershell
docker run -d --name lumi-restore -e POSTGRES_PASSWORD=restore postgres:17-alpine
docker cp giasu.sql lumi-restore:/giasu.sql
docker exec lumi-restore psql -U postgres -q -f /giasu.sql
docker exec lumi-restore psql -U postgres -d learning_db -c "SELECT count(*) FROM plans"
docker rm -f lumi-restore
```

Lệnh phục hồi báo `role "postgres" already exists`; đây là thông báo bình thường. Chờ vài giây sau lệnh `run` cho PostgreSQL khởi động xong.

## Phạm vi và dữ liệu

Thanh toán, hoàn và chi chỉ mô phỏng hoặc đi qua sandbox, không dùng tiền thật. Ngoài phạm vi: LMS, đăng ký khóa học, cổng tuyển dụng, lọc giá, xác minh điện thoại bằng OTP. Chưa có Swagger UI và hệ thống giám sát.

Kịch bản demo khảo thí và AI ở [docs/demo-khao-thi-ai.md](docs/demo-khao-thi-ai.md). Đặt `SUPPORT_EMAIL` trong `.env` để hiện địa chỉ email ở trang `/help`.

Không commit `.env`, khóa bí mật hoặc bằng chứng riêng. Chỉ tài nguyên công khai nằm ở `web/public`.

Dừng mà giữ dữ liệu:

```powershell
docker compose --env-file .env -f infra/compose.yaml --profile app down
```

Không thêm `-v` trừ khi chủ động muốn xóa dữ liệu. Script khởi tạo PostgreSQL chỉ chạy trên volume mới, nên đổi mật khẩu trong `.env` không đổi mật khẩu của role đã có.
