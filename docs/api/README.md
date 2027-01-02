# Đặc tả API

Mọi API đi qua gateway `:8080` (hoặc Nginx `:8088`), prefix `/api/v1/<khu>`. Gateway chuyển nguyên đường dẫn tới service; mỗi service tự kiểm tra JWT, vai trò và quyền với dữ liệu cụ thể. `/api/v1/*/internal/**` bị gateway chặn, chỉ dùng giữa các service (role `SERVICE`).

## Quy ước chung

- Header `Authorization: Bearer <accessToken>` dùng JWT HS256 do identity cấp. Phiên mặc định dài 2 giờ, hoặc 30 ngày khi chọn ghi nhớ lúc đăng nhập bằng mật khẩu. Claim gồm `sub` (accountId), `role` (`LEARNER`/`TUTOR`/`ADMIN`/`SUPPORT`) và `email`. Admin tạo tài khoản `SUPPORT` cho nhân viên CSKH. Mỗi service hỏi identity xem tài khoản `SUPPORT` còn hoạt động không và nhớ câu trả lời 30 giây; tài khoản đã khóa nhận `401` dù token còn hạn.
- Lỗi: `{code,message,details,requestId}`. `401 UNAUTHORIZED`, `403 FORBIDDEN` (hoặc mã cụ thể như `NOT_PLAN_OWNER`), `400 VALIDATION_FAILED` (`details` = danh sách `{field,message}`), `404 *_NOT_FOUND`, `409` xung đột trạng thái/lịch, `503 *_UNAVAILABLE` khi service phụ thuộc không phản hồi.
- Web gửi `X-Page-Account` là tài khoản đang mở trang. Lớp `/bff` so với phiên; tab khác đã đăng nhập tài khoản khác → `409 ACCOUNT_CHANGED`, không chuyển tiếp, trang tự tải lại.
- Thời điểm trả về dạng ISO-8601 có offset; lịch tính theo giờ Việt Nam.

## Health

`GET /api/v1/{identity|tutors|bookings|payments|notifications|assessments|care|ai}/health` → `/actuator/health` của service.

## Identity

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| POST | `/api/v1/identity/auth/register` | công khai | `{username,email,password,role}` với role LEARNER/TUTOR → 201 `{email}`, gửi mã xác minh. Trùng username/email → 409 |
| POST | `/api/v1/identity/auth/verify-email` | công khai | `{email,code}` → 200 và phiên đăng nhập. Mã sai hoặc hết hạn → 400 `INVALID_CODE` |
| POST | `/api/v1/identity/auth/verify-email/resend` | công khai | `{email}` → 202. Gửi lại mã xác minh quá sớm → 429 `CODE_RESEND_TOO_SOON` |
| POST | `/api/v1/identity/auth/login` | công khai | `{login,password,remember?}` với username hoặc email → `{accessToken,tokenType,expiresIn,role,accountId}`. Sai thông tin → 401. Đúng mật khẩu nhưng email chưa xác minh → 403 `EMAIL_NOT_VERIFIED`, email trong `details.email` |
| POST | `/api/v1/identity/auth/password/forgot` | công khai | `{email}` → 202 cho mọi địa chỉ hợp lệ, kể cả khi vừa yêu cầu mã |
| POST | `/api/v1/identity/auth/password/reset` | công khai | `{email,code,newPassword}` → 204, xác minh email và đổi mật khẩu |
| POST | `/api/v1/identity/auth/google` | công khai | `{credential,role?,usePicture?}` → 200 và phiên đăng nhập. `usePicture=true`: khi tài khoản học sinh được tạo, máy chủ chép ảnh từ nhà cung cấp làm ảnh đại diện, một lần, sau khi đăng nhập xong; lỗi thì bỏ qua. Thiếu `role` mà email chưa có tài khoản, hoặc tài khoản LEARNER/TUTOR đó chưa từng xác minh email → 409 `ROLE_REQUIRED`, không tạo gì. Gửi `role` nghĩa là người dùng đã xác nhận tạo tài khoản với vai trò đó. Tài khoản đã xác minh giữ nguyên vai trò, `role` bị bỏ qua. Thiếu cấu hình → 503 `GOOGLE_DISABLED` |
| POST | `/api/v1/identity/auth/facebook` | công khai | `{credential,role?,code?,usePicture?}` (`usePicture` như Google) với access token Facebook. Thiếu `role` → 409 `ROLE_REQUIRED` như Google, kể cả khi gửi kèm `code`. Tài khoản chưa xác minh chỉ nhận `role` sau khi mã đúng. Lần liên kết đầu → 409 `FACEBOOK_CODE_REQUIRED`, gửi mã email (6 số, 10 phút, tối đa 5 lần thử, gửi lại sau 60 giây). Gửi lại request kèm code để xác nhận. Đã liên kết → 200 và phiên đăng nhập theo ID ứng dụng và người dùng. Thiếu email lần đầu → 400 `FACEBOOK_EMAIL_REQUIRED`. Sai token → 401. Tài khoản nội bộ, bị hạn chế hoặc đã liên kết ID khác → 403. Chưa cấu hình → 503 `FACEBOOK_DISABLED` |
| GET | `/api/v1/identity/me` | đã đăng nhập | `{accountId,username,email,phone,fullName,role,status,avatarId,coverId,coverPreset,birthDate,emailVerified,facebookLinked}`; `fullName`, `avatarId`, `coverId`, `coverPreset` chỉ có ở LEARNER, có thể trống. `birthDate` chỉ trả cho chính chủ, không có ở API nào khác |
| PUT | `/api/v1/identity/me/basics` | LEARNER, TUTOR | Lưu đầu trang hồ sơ trong một transaction, trả về như `GET /me`. LEARNER: `{fullName,headline,phone,birthDate,area}`; TUTOR: `{phone,birthDate}`, gửi trường khác → 400. Thay toàn bộ: trường không gửi thành rỗng, riêng `fullName` và `phone` đã có thì không xóa trống được. Lỗi → `400 VALIDATION_FAILED`, `details [{field,message}]` |
| PUT | `/api/v1/identity/me/phone` | đã đăng nhập | `{phone}` 10 số, bắt đầu bằng 0; chưa xác minh OTP |
| PUT | `/api/v1/identity/me/full-name` | LEARNER | `{fullName}` tối đa 100 ký tự: họ tên chủ tài khoản. Tên gia sư sửa ở hồ sơ gia sư |
| GET, PUT | `/api/v1/identity/me/learner-profile` | LEARNER | `{bio,area,learnerKind: SELF\|CHILD,studentName,grade 1-12,goal,interests[],preferredMode: ONLINE\|OFFLINE,coverPreset: cover-1..4,hobbies,school}`; không trường nào bắt buộc. GET có thêm `headline`, chỉ đổi qua `me/basics`. PUT thay toàn bộ. `headline`, `hobbies`, `school` không vào bản chụp gửi gia sư. `studentName` chỉ giữ khi `learnerKind=CHILD` |
| GET, PUT, DELETE | `/api/v1/identity/me/photos/{avatar\|cover}` | LEARNER | Ảnh của chính mình. PUT dạng multipart, trường `file`: JPG hoặc PNG, tối đa 2 MB (`413 PICTURE_TOO_LARGE`) và 4096 pixel mỗi chiều, sai định dạng → `415 PICTURE_TYPE`. Máy chủ vẽ lại thành JPEG nên không còn EXIF, đã xoay đúng chiều theo EXIF Orientation; mỗi lần tải lên có id mới |
| GET, POST | `/api/v1/identity/me/addresses` | LEARNER | Sổ địa chỉ học, chỉ của chính mình; không vai trò hay service nào khác đọc được. POST `{name,place:{line,detail?,ward,province,lat,lng},makeDefault}` → 201. Mọi lệnh trả cả sổ `[{id,name,place,isDefault}]`, địa chỉ mặc định đứng đầu. Địa chỉ đầu tiên luôn là mặc định; tối đa 10 (`409 TOO_MANY_ADDRESSES`). Tọa độ ngoài khu vực hỗ trợ → `400 VALIDATION_FAILED` |
| PUT, DELETE | `/api/v1/identity/me/addresses/{id}` | LEARNER | PUT như POST; `makeDefault=false` không bỏ mặc định đang có; không phải của mình → `404 ADDRESS_NOT_FOUND`. Xóa mặc định thì địa chỉ cũ nhất còn lại thành mặc định. Kỳ học giữ bản chép riêng nên không đổi theo |
| POST | `/api/v1/identity/internal/accounts/shared-phones` | SERVICE | `{ids}` (tối đa 1000) → các nhóm id dùng chung số điện thoại, không trả số. Dùng cho dấu hiệu gian lận EXP (P13) |
| GET | `/api/v1/identity/internal/accounts/{id}/contact` | SERVICE | `{accountId,phone}` cho booking |
| GET | `/api/v1/identity/internal/accounts/{id}/learner-snapshot` | SERVICE | `{fullName,learnerKind,studentName,grade,goal,area,avatarId}` để booking lưu cùng yêu cầu học; không phải LEARNER → 404 |
| GET | `/api/v1/identity/internal/accounts/{id}/avatar?photo=` | SERVICE | ảnh đại diện (JPEG) của học sinh. `photo` là id ảnh booking đã lưu: học sinh đã đổi hoặc gỡ ảnh đó, hoặc chưa có ảnh → `404 PHOTO_NOT_FOUND` |
| GET | `/api/v1/identity/internal/accounts/avatars?ids=` | SERVICE | `{accountId: avatarId}`, bỏ tài khoản chưa có ảnh; tối đa 100 id (`400 TOO_MANY_IDS`) |
| GET | `/api/v1/identity/internal/accounts/{id}/support-view` | SERVICE | cho care-service: họ tên, vai trò, trạng thái, email đã che, ngày tạo; không có số điện thoại. Mọi service đọc `status` ở đây để kiểm tra tài khoản `SUPPORT` |
| GET | `/api/v1/identity/admin/accounts` | ADMIN | danh sách tài khoản |
| POST | `/api/v1/identity/admin/accounts/support` | ADMIN | `{username [A-Za-z0-9._]{3,50},password 8-128}` → `201` tài khoản `SUPPORT`; trùng → `409 USERNAME_TAKEN`. Đăng ký thường không nhận role SUPPORT |
| PUT | `/api/v1/identity/admin/accounts/{id}/status` | ADMIN | `{status: ACTIVE\|RESTRICTED}` → tài khoản. Chỉ tài khoản `SUPPORT` (`409 NOT_STAFF_ACCOUNT`). Khóa thì không đăng nhập được và phiên đang mở dừng trong khoảng 30 giây |

Mã email gồm 6 chữ số, dùng một lần trong 10 phút. Hệ thống hủy mã sau 5 lần sai và chỉ phát mã mới cùng mục đích sau 60 giây. Tài khoản cũ chỉ có username và tài khoản demo vẫn đăng nhập bằng mật khẩu.

Identity gửi thư sau khi giao dịch đã commit qua `POST /api/v1/notifications/internal/email` (JWT role SERVICE, body `{to,subject,body}`). Xem thư local trong Mailpit tại `http://localhost:8025`; khi đặt `MAIL_USERNAME`, thư đi qua máy chủ SMTP thật và bắt buộc TLS.

## Tutor

Mỗi quyết định duyệt ghi một sự kiện `REVIEW_DECIDED {tutorId,item: PROFILE|REVISION|SUBJECT|EVIDENCE|VIDEO,status: APPROVED|REJECTED,title?,reason?}` vào topic Kafka `tutor.events`, qua `outbox` trong transaction của quyết định. `reason` chỉ có khi từ chối; ghi chú lúc duyệt không gửi đi. notification-service tạo thông báo trên web cho gia sư, `refType` là `TUTOR_PROFILE` với bản sửa và `TEACHING_PROFILE` với các mục còn lại, không có `refId`. Kafka dừng thì việc duyệt vẫn xong, thông báo tới khi Kafka chạy lại.

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/v1/tutors/catalog` | công khai | môn, cấp học, địa bàn |
| GET, POST | `/api/v1/tutors/search` | công khai | `subjects=TOAN,ANH` (khớp ≥1 môn, mỗi gia sư 1 lần), `level`, `ranks=1,2`, `mode` (ONLINE/OFFLINE/FLEX), `lat`+`lng` (xem [Địa điểm học](#địa-điểm-học-khi-tìm-gia-sư)), `day`(1–7)+`from`+`to` (HH:mm) [+`fromDate`,`toDate`], lặp bộ ba tối đa 7 lần (`day=2&from=08:00&to=10:00&day=3&from=...`) để lọc gia sư rảnh trọn mọi buổi theo đúng `mode`, `sort` (xem dưới), `page`, `size`≤50. Không lọc giá |
| GET, POST | `/api/v1/tutors/recommendations` | công khai | tối đa 5 gia sư phù hợp nhất, kèm lý do (xem [Gợi ý gia sư](#gợi-ý-gia-sư)) |
| GET | `/api/v1/tutors/{accountId}` | công khai | chỉ hồ sơ APPROVED có video đã duyệt. Có `education`, `teachingMethod`, `languages` (VI, EN, ZH, JA, KO, FR, DE), `avatarUrl`, `coverUrl`, `coverPreset` (dùng khi không có `coverUrl`). Có `teachingSince` (năm, gia sư tự khai). Kết quả tìm kiếm và gợi ý cũng có `avatarUrl`, `headline`, và các trường [cho thẻ gia sư](#trường-cho-thẻ-gia-sư) |
| GET | `/api/v1/tutors/{accountId}/tuition` | công khai | Học phí dự kiến: `[{mode: ONLINE\|OFFLINE, perSession}]`, VND cho một buổi 120 phút, chỉ gồm hình thức gia sư dạy. Hạng lấy từ hồ sơ hiện tại, không nhận tham số Hạng; giá lấy từ bảng giá của payment. Chỉ hồ sơ công khai (khác → `404 TUTOR_NOT_FOUND`); payment lỗi hoặc thiếu giá → `503 PAYMENT_SERVICE_UNAVAILABLE`. Đây không phải số tiền phải đóng: học phí chính thức chốt theo Hạng lúc gia sư nhận yêu cầu |
| GET | `/api/v1/tutors/{accountId}/reviews` | công khai | 50 nhận xét mới nhất, không lộ người viết |
| GET/PUT | `/api/v1/tutors/me/profile` | TUTOR | PUT chỉ khi DRAFT/REJECTED (`409 PROFILE_LOCKED`), ghi lại toàn bộ hồ sơ: trường không gửi thành rỗng. Mã danh mục sai → `400 UNKNOWN_CATALOG_CODE`. Kết quả có `publicVisible` (người học mở được trang công khai) và `revision {id,status,rejectReason,createdAt,reviewedAt,content}`: bản sửa đang chờ hoặc vừa bị từ chối, không thì `null`; `contentVersion` để gửi kèm bản sửa; `stats {taughtSessions,distinctLearners,reviewCount}`. Nội dung có `headline` (≤120) và `teachingSince` (1970 đến năm nay) |
| GET | `/api/v1/tutors/me/card` | TUTOR | `{fullName,avatarId}` đang dùng, cho menu tài khoản. Chưa có hồ sơ thì cả hai rỗng, không trả 404 |
| DELETE | `/api/v1/tutors/me/profile/photos/{avatar\|cover}` | TUTOR | Gỡ ảnh khỏi hồ sơ, có hiệu lực ngay, không cần duyệt. Bản sửa đang dùng đúng ảnh đó cũng bỏ ảnh; bản sửa dùng ảnh khác giữ nguyên. Đang chờ duyệt lần đầu → `409 PROFILE_LOCKED` |
| PUT/DELETE | `/api/v1/tutors/me/profile/revision` | TUTOR, hồ sơ APPROVED | Gửi bản sửa chờ duyệt / thu hồi. `{fullName,headline,bio,experience,teachingSince,education,teachingMethod,avatarId,coverId}`, thay toàn bộ; `avatarId` rỗng là bỏ ảnh. Bản công khai, tìm kiếm và Hạng giữ nguyên trong lúc chờ. Mỗi gia sư một bản chờ: gửi lại thì thay bản cũ, id mới. `?version=` là `contentVersion` lúc bắt đầu sửa; bản sửa đã được thay, thu hồi hoặc xử lý từ lúc đó → `409 REVISION_CHANGED`, không ghi gì; không gửi thì không kiểm tra. `409 PROFILE_NOT_APPROVED`, `400 NO_CHANGES`, `400 PHOTO_NOT_FOUND`; thu hồi khi không có bản chờ → `409 INVALID_STATUS` |
| PUT | `/api/v1/tutors/me/teaching-settings` | TUTOR, hồ sơ APPROVED | `{teachingMode,languages,coverPreset}`, có hiệu lực ngay, không đổi kế hoạch đã có. Duyệt bản sửa không ghi đè các trường này |
| PUT | `/api/v1/tutors/me/travel-range` | TUTOR đã có hồ sơ, mọi trạng thái | `{lat,lng,ward,province,radiusKm 2–20}`: nơi xuất phát và bán kính nhận dạy trực tiếp, có hiệu lực ngay. Trả về hồ sơ như `GET /me/profile`, trong đó `travelRange` (chỉ chính gia sư thấy tọa độ) và `reach {ward,province,radiusKm}`. Cũng gửi được trong `PUT /me/profile`; không gửi thì giữ nguyên |
| POST | `/api/v1/tutors/{id}/travel` | công khai, gia sư đang hiện công khai | Form `lat`, `lng`. Trả `{set,within,km}`: gia sư đã khai phạm vi chưa, có nhận dạy tới đó không, cách bao nhiêu km (làm tròn). `within`, `km` là `null` khi chưa khai |
| POST | `/api/v1/tutors/internal/{id}/travel` | SERVICE | JSON `{lat,lng}`; như trên, thêm `radiusKm`. Không trả vị trí gia sư |
| POST/DELETE | `/api/v1/tutors/me/photos?kind=AVATAR\|COVER`, `/me/photos/{id}` | TUTOR | Tải ảnh (multipart `file`, JPG/PNG ≤2 MB, ≤4096 px, mã hóa lại) → `{id}`. Tải lên chưa làm gì công khai và không đụng ảnh đang dùng. Xóa ảnh đang dùng → `409 PHOTO_IN_USE` |
| GET | `/api/v1/tutors/photos/{id}` | công khai nếu hồ sơ APPROVED đang dùng | Ảnh khác chỉ chủ ảnh và ADMIN xem được, người khác nhận 404 |
| POST | `/api/v1/tutors/admin/revisions/{id}/approve` · `/reject` | ADMIN | reject cần `{reason}`. Duyệt đúng bản đã đọc: bản đã bị thay, thu hồi hoặc xử lý → `409 REVISION_CHANGED` |
| POST | `/api/v1/tutors/me/profile/submit` | TUTOR | DRAFT/REJECTED → PENDING; cần ≥1 môn (`400 PROFILE_INCOMPLETE`) và phạm vi dạy nếu không chỉ online (`400 TRAVEL_RANGE_NOT_SET`) |
| GET | `/api/v1/tutors/admin/profiles?view=TODO&name=&page=0&size=20` | ADMIN | `{items,page,size,total}`, mỗi dòng `{accountId,fullName,status,submittedAt,subjects,newItems}`. `view`: `TODO` (chờ duyệt và có mục mới), `NEW_ITEMS` (đã duyệt, còn bản sửa, môn, video hoặc minh chứng chờ duyệt; chi tiết ở `/admin/profiles/{id}/extras`), `DRAFT`, `PENDING`, `APPROVED`, `REJECTED`. `size` tối đa 50 |
| GET | `/api/v1/tutors/admin/profiles/{id}` | ADMIN | `{profile,history,revision}`: hồ sơ đang công khai, lịch sử duyệt, bản sửa đang chờ (nếu có) |
| POST | `/api/v1/tutors/admin/profiles/{id}/approve` | ADMIN | body tùy chọn `{note}`; chỉ PENDING |
| POST | `/api/v1/tutors/admin/profiles/{id}/reject` | ADMIN | `{reason}` bắt buộc |
| POST | `/api/v1/tutors/reviews` | LEARNER | `{planId,content}` 10–2000 ký tự; chỉ chủ đơn, kỳ HOAN_TAT_NGHIA_VU/KET_THUC_CO_HOAN_MOT_PHAN, trong 14 ngày, 1 lần/kỳ. Kỳ có buổi hoàn toàn bộ hoặc kỳ thử không nhận: `409 REVIEW_NOT_ALLOWED` |
| POST | `/api/v1/tutors/reviews/{id}/reply` | TUTOR của nhận xét | `{content}` ≤2000, một lần, công khai (`409 REPLY_EXISTS`) |
| POST | `/api/v1/tutors/reviews/{id}/report` | TUTOR của nhận xét | `{reason}` báo vi phạm cho admin |
| GET | `/api/v1/tutors/me/reviews` | TUTOR | nhận xét về mình, kể cả bị ẩn |
| GET | `/api/v1/tutors/admin/reviews?filter=REPORTED\|HIDDEN\|ALL` | ADMIN | bản gốc, mặc định REPORTED |
| POST | `/api/v1/tutors/admin/reviews/{id}/hide` · `/restore` | ADMIN | `{reason}`; ẩn/khôi phục toàn bộ, lưu lịch sử (`GET .../moderation`) |
| GET | `/api/v1/tutors/me/exp` | TUTOR | `{view:{rank,exp,stats,completionRate,flag},entries,decisions}`; EXP = max(0, tổng sổ) |
| GET | `/api/v1/tutors/admin/ranks?flag=OK\|ELIGIBLE_UP\|MUST_REVIEW` | ADMIN | gia sư đã duyệt kèm cờ xét Hạng (P10); Hạng không tự đổi |
| GET | `/api/v1/tutors/admin/ranks/{id}` | ADMIN | chi tiết, đồng bộ trước khi trả. `view.verifying`: đang có dấu hiệu chờ xác minh |
| GET, POST | `/api/v1/tutors/admin/ranks/{id}/fraud-flags` | ADMIN | Dấu hiệu gian lận EXP (P13): `kind` SHARED_PHONE, SHARED_ACCOUNT, DENSE_RENEWALS (từ 3 lần gia hạn của một học viên trong 90 ngày) hoặc MANUAL; `status` REVIEWING, CONFIRMED, DISMISSED. POST `{reason,planIds}` là admin tự ghi (`400 NOT_THEIR_PLAN`) |
| POST | `/api/v1/tutors/admin/ranks/fraud-flags/{flagId}/decide` | ADMIN | `{outcome:CONFIRMED\|DISMISSED,reason}`: thu hồi EXP của các kỳ liên quan, hoặc cộng đủ phần đang chờ. Đổi kết luận được; trùng kết luận `409 SAME_OUTCOME` |
| POST | `/api/v1/tutors/admin/ranks/sync` | ADMIN | đồng bộ sổ EXP mọi gia sư (job tự chạy mỗi 10 phút) |
| POST | `/api/v1/tutors/admin/ranks/{id}/decide` | ADMIN | `{rank,reason}`; lên đúng 1 bậc khi ELIGIBLE_UP (`409 NOT_ELIGIBLE`), không lên khi còn dấu hiệu chờ xác minh (`409 FRAUD_REVIEW`), hạ luôn được |
| POST | `/api/v1/tutors/admin/ranks/{id}/penalties` | ADMIN | `{points:30\|100\|200,reason,refType:SESSION\|PLAN,refId}`; một phạt/ref (`409 PENALTY_EXISTS`) |
| GET | `/api/v1/tutors/internal/profiles/{id}` | SERVICE | trạng thái duyệt, hình thức, Hạng, môn/cấp |
| GET | `/api/v1/tutors/internal/cards?ids=` | SERVICE | `[{accountId,fullName,rank,avatarUrl}]` để booking hiện tên và ảnh trong danh sách (`avatarUrl` chỉ khi hồ sơ APPROVED), kể cả hồ sơ chưa hoặc không còn được duyệt; bỏ id không có; tối đa 100 id (`400 TOO_MANY_IDS`) |

| GET | `/api/v1/tutors/me/extras` | TUTOR | `{videos,subjects,evidence,pendingRevision}`, mỗi mục có `status` và `rejectReason` (giữ lý do lần trước khi gửi lại) (admin: `/admin/profiles/{id}/extras`) |
| POST | `/api/v1/tutors/me/videos` | TUTOR | `{url,title,subjectCode,levelCode}` link YouTube; môn/cấp phải đã khai (`400 SUBJECT_NOT_DECLARED`); tối đa 3 chưa bị từ chối (`409 VIDEO_LIMIT`). `PUT .../{id}` sửa hoặc thay video, luôn về chờ duyệt (`409 INVALID_STATUS` nếu video đang được admin duyệt) |
| POST | `/api/v1/tutors/me/subjects` | TUTOR (hồ sơ APPROVED) | `{subjectCode,levelCode}` → chờ duyệt riêng; được duyệt ngay nếu đã có cấp cao hơn của môn (`409 SUBJECT_EXISTS`) |
| POST | `/api/v1/tutors/me/evidence` | TUTOR | `{kind: DEGREE\|EXPERIENCE, title, url, note?, subjectCodes[]}`; chỉ `title` được công khai. `PUT .../{id}` gửi lại minh chứng bị yêu cầu sửa |
| POST | `/api/v1/tutors/admin/videos/{id}/approve` · `/reject` | ADMIN | reject cần `{reason}` |
| POST | `/api/v1/tutors/admin/evidence/{id}/approve` · `/reject` | ADMIN | reject cần `{reason}`; không duyệt được khi thiếu tiêu đề hoặc môn (`409 EVIDENCE_INCOMPLETE`) |
| GET | `/api/v1/tutors/admin/profiles/{id}/decisions` | ADMIN | mọi quyết định theo mục, mới nhất trước: `{itemType,itemId,status,reason,actorEmail,createdAt}`, `itemType` là SUBJECT, EVIDENCE, VIDEO hoặc REVISION |
| POST | `/api/v1/tutors/admin/subjects/approve` · `/reject` | ADMIN | `{accountId,subjectCode,levelCodes[],reason?}` (reject cần reason); `levelCodes` là các cấp đang chờ, cấp được duyệt bao các cấp thấp hơn đã khai; hồ sơ phải PENDING hoặc APPROVED; gia sư Hạng 2 đầu vào cần đủ minh chứng cho môn (`409 EVIDENCE_REQUIRED`) |

#### Sắp xếp kết quả tìm kiếm

`sort` áp dụng trên toàn bộ kết quả đã lọc, trước khi phân trang. Bằng nhau thì xếp theo tên, rồi `account_id`. Giá trị lạ → `400 VALIDATION_FAILED`.

| `sort` | Thứ tự | Nguồn |
|---|---|---|
| `NAME` (mặc định của API) | Theo tên | `tutor_profiles.full_name` |
| `POPULAR` | Nhiều người học khác nhau có buổi `CONFIRMED` trong 90 ngày gần nhất | `tutor_stats.recent_learners` |
| `NEWEST` | Lần duyệt hồ sơ đầu tiên gần đây nhất; duyệt lại không tính | `approval_history` |
| `EXPERIENCE` | Nhiều buổi `CONFIRMED` nhất từ trước đến nay | `tutor_stats.taught_sessions` |
| `RANK_DESC`, `RANK_ASC` | Hạng cao đến thấp, thấp đến cao | `tutor_profiles.rank` |

`tutor_stats` được chép từ booking-service qua `exp-sources` khoảng 10 phút một lần cho các gia sư có thay đổi (`internal/tutors/changed`), mỗi ngày một lần cho mọi gia sư, nên `POPULAR` và `EXPERIENCE` có thể trễ chừng đó.

Trang `/tutors` luôn gửi `sort`, mặc định `POPULAR`. URL có giá trị lạ được đưa về `POPULAR`. Không có sắp xếp theo độ phù hợp: việc đó thuộc API gợi ý bên dưới.

#### Địa điểm học khi tìm gia sư

Địa điểm học không được nằm trên URL vì URL đi vào log và lịch sử trình duyệt. Có `lat`, `lng` thì gửi **POST dạng form** (`application/x-www-form-urlencoded`) với đúng các tham số của GET. Đặt trên URL → `400 LOCATION_IN_URL`; thiếu một trong hai hoặc ngoài khu vực hỗ trợ (vĩ độ 8–23,5, kinh độ 102–109,6) → `400 INVALID_LOCATION`.

- Tìm kiếm chỉ xét địa điểm khi `mode=OFFLINE`: chỉ còn gia sư có khoảng cách đường thẳng không vượt bán kính của họ. Gia sư chưa khai phạm vi bị loại. Mỗi mục có `distanceKm` (làm tròn 1 km), ngoài ra là `null`.
- `sort=NEAREST` cần `mode=OFFLINE` và địa điểm, không thì `400 LOCATION_REQUIRED`.
- Khoảng cách tính từ điểm đã làm tròn theo lưới 0,002 độ, nên dò nhiều lần cũng chỉ ra một ô khoảng 220 m. API công khai chỉ có `ward`, `province`.

#### Trường cho thẻ gia sư

Mỗi gia sư trong kết quả tìm kiếm và gợi ý có thêm:

| Trường | Ý nghĩa |
|---|---|
| `fees` | `[{mode: ONLINE\|OFFLINE, perSession}]` theo Hạng hiện tại, chỉ các hình thức gia sư dạy. Là học phí dự kiến như `/tuition`. `null` khi payment không trả lời hoặc thiếu giá |
| `freeDays` | `[{mode, days: [1–7]}]`, mỗi hình thức gia sư dạy một dòng: các thứ còn chỗ cho một buổi 120 phút ở cả 4 tuần kể từ ngày mai. `days` rỗng là kín lịch. `null` khi booking không trả lời |
| `reviewCount` | số nhận xét công khai (không tính nhận xét bị ẩn hoặc bị loại) |
| `taughtSessions` | số buổi đã dạy trên Lumi |
| `newcomer` | được duyệt lần đầu trong vòng 30 ngày |

Hai trường `null` không làm hỏng danh sách. Ngược lại, giá dùng để xếp theo ngân sách và lịch dùng để lọc mà không lấy được thì cả yêu cầu vẫn trả `503` như trước.

#### Gợi ý gia sư

`GET` hoặc `POST /api/v1/tutors/recommendations`. Cách chấm điểm: [thiết kế](../superpowers/specs/2026-12-24-tutor-recommendation-design.md).

| Tham số | Bắt buộc | Ghi chú |
|---|---|---|
| `subjects`, `level` | Có | Môn trùng được gộp |
| `mode` | Không | `ONLINE` hoặc `OFFLINE` |
| `modeFlexible` | Không | `true`: hình thức kia cũng được, cần có `mode` |
| `lat`+`lng`, `ranks` | Không | Địa điểm học, chỉ xét cho hình thức trực tiếp: gia sư linh hoạt ở xa vẫn được gợi ý học online |
| `day`+`from` | Không | Lặp theo cặp, mỗi ngày một buổi 120 phút trong 08:00–22:00, giờ không có giây. Cần rảnh ít nhất một nửa số buổi trong 4 tuần từ ngày mai |
| `budget` | Không | VND cho một buổi, > 0. Chỉ ảnh hưởng điểm, không loại gia sư |

Trả `{items:[{tutor,newcomer,newTutorPick,mode,score,reasons[],notes[]}],candidates}`. `tutor` giống một mục của tìm kiếm; `mode` là hình thức mà giá, lịch và lý do nói tới; `newTutorPick` là gia sư vào bằng chỗ dành cho người mới; `candidates` là số gia sư đạt điều kiện. Gia sư đang bị xét lại Hạng không được gợi ý.

Lỗi: `400 VALIDATION_FAILED`, `UNKNOWN_CATALOG_CODE`, `INVALID_SCHEDULE_FILTER`; `503 BOOKING_UNAVAILABLE` (chỉ khi có lịch), `503 PAYMENT_SERVICE_UNAVAILABLE` (chỉ khi có `budget`; gồm cả khi bảng giá thiếu Hạng của ứng viên).

#### Hiển thị công khai và xét duyệt

Tìm kiếm và hồ sơ công khai chỉ hiện gia sư có ít nhất 1 video đã duyệt (của môn đã duyệt) và chỉ dùng môn đã duyệt; hồ sơ công khai có `videos[{url,title,subjectCode,levelCode}]`, `credentials[{kind,title,subjectCodes}]` (minh chứng đã duyệt), `newcomer` (30 ngày từ lần duyệt đầu). Hồ sơ nội bộ cho booking có `rankUnderReview`.

Duyệt hồ sơ `POST /api/v1/tutors/admin/profiles/{id}/approve` nhận thêm `entryRank2: true` để xếp Hạng 2 đầu vào (+1.200 EXP khởi tạo); mỗi môn (không tính cấp) được duyệt cần đủ hai nhóm minh chứng đã duyệt, nếu không `409 EVIDENCE_REQUIRED`. Phải quyết định mọi môn trước (`409 SUBJECTS_PENDING`) và có ít nhất một môn được duyệt (`409 NO_APPROVED_SUBJECT`). Hồ sơ công khai `GET /api/v1/tutors/{id}` có thêm `taughtSessions`, `completionRate` (null = chưa có dữ liệu), `tutorFaultFailed`; nhận xét công khai có `reply`, `repliedAt`.

## Booking

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/v1/bookings/availability/me` | TUTOR | |
| GET | `/api/v1/bookings/availability/tutors/{tutorId}` | công khai | |
| GET | `/api/v1/bookings/availability/tutors/{tutorId}/free?fromDate&weeks=4&mode=` | công khai | khoảng còn đặt được `[{dayOfWeek,startTime,endTime}]`: lịch rảnh trừ mọi buổi đang giữ/chốt của gia sư (kèm 60 phút trước và sau) và của người gọi, chỉ giữ đoạn ≥120 phút. Buổi ở một ngày chặn giờ đó của thứ đó cả kỳ |
| PUT | `/api/v1/bookings/availability/me` | TUTOR (hồ sơ APPROVED) | `{windows:[{dayOfWeek,startTime,endTime}]}`; thay toàn bộ lịch rảnh (FLEX, hiệu lực từ hôm nay). Mỗi khoảng trong 08:00–22:00, ≥120 phút, không chồng nhau trong ngày |
| POST | `/api/v1/bookings/availability` | TUTOR (hồ sơ APPROVED) | `{dayOfWeek,startTime,endTime,mode,effectiveFrom,effectiveTo?}`; 08:00–22:00, ≥120 phút, không trùng khoảng đã khai |
| DELETE | `/api/v1/bookings/availability/{id}` | TUTOR | không ảnh hưởng buổi đã giữ/chốt |
| POST | `/api/v1/bookings/plans` | LEARNER | `{tutorId,subjectCode,levelCode,mode,note?,sessionsPerWeek,startDate,weeks,preferredSlots:[{dayOfWeek,startTime}],place?}` → REQUESTED; `place` xem mục Địa điểm học; môn/cấp và hình thức phải nằm trong hồ sơ đã duyệt. Bốn trường lưới đi cùng nhau (thiếu → `INCOMPLETE_PREFERENCES`); đúng sessionsPerWeek buổi 2 tiếng (`WRONG_SLOT_COUNT`), mỗi ngày tối đa một buổi (`ONE_SLOT_PER_DAY`), giờ bắt đầu tùy ý, nằm trong lịch rảnh và trong 08:00-22:00 (`INVALID_SLOT`). Mọi buổi của cả kỳ được kiểm tra trùng như lúc propose: buổi khác của gia sư cách ít nhất 60 phút, buổi khác của học sinh không chồng giờ; trùng → `409 SCHEDULE_CONFLICT`, `details: [{startAt,endAt,side: TUTOR\|LEARNER}]` là các buổi của chính yêu cầu bị trùng, không tạo gì. Đây là lịch học sinh muốn; gia sư nhận nguyên hoặc từ chối. Yêu cầu không giữ chỗ: nhiều yêu cầu cùng giờ đều hợp lệ, propose kiểm tra lại. Yêu cầu kiểu cũ không có ca thì không kiểm tra trùng. Backend tự chép họ tên, người học, lớp, mục tiêu, khu vực từ hồ sơ học sinh vào kế hoạch (gia hạn cũng vậy); identity không phản hồi thì yêu cầu vẫn tạo, không kèm phần này; `weeks` từ 4 đến 26 |
| GET | `/api/v1/bookings/plans/me?status=` | LEARNER/TUTOR | Mới nhất trước. Mỗi kế hoạch kèm: `courseId` (id kỳ đầu của chuỗi gia hạn, `null` khi đặt mới chưa chốt); `partner {id,name,avatarUrl,learner}`; `sessionCounts {trạng thái: số buổi}`; `weekly [{dayOfWeek,startTime}]` (ca trong 7 ngày cuối của kỳ, chưa có buổi thì là ca học sinh muốn); `nextSession {id,startAt,endAt,status,mode}`; `place` (chỉ khu vực và km, không bao giờ có địa chỉ). `partner.learner {kind,studentName,grade,goal,area}` chỉ gia sư nhận được, là bản chụp lúc gửi yêu cầu; danh sách để `goal`, `area` rỗng. `partner.avatarUrl` của học sinh chỉ có khi kỳ đã chốt và học sinh vẫn dùng đúng ảnh lúc gửi yêu cầu. `partner.name` rỗng khi không biết tên hoặc service tên không phản hồi, API vẫn trả 200 |
| GET | `/api/v1/bookings/plans/me/waiting-count` | LEARNER/TUTOR | `{waiting}`: gia sư là số yêu cầu chờ trả lời, học sinh là số kế hoạch chờ thanh toán còn hạn giữ |
| GET | `/api/v1/bookings/plans/{id}` | 2 bên hoặc ADMIN | kế hoạch + buổi + `preferredSlots` + `pendingSlotChange` + `moves` + `slotChanges` + `places` + `pendingPlaceChange` (xem mục Địa điểm học). `moves`: các lần dời riêng từng buổi, cũ trước, `{sessionId,fromStart,movedAt}` (`fromStart` là giờ trước lần dời đó). `slotChanges`: các lần đổi giờ hằng tuần đã có hiệu lực, cũ trước. `partner` như ở `plans/me`, kèm `goal`, `area` cho gia sư khi yêu cầu chưa bị từ chối, hủy hay hết hạn; ADMIN nhận `null`. `periods [{planId,renewedFrom,status,startDate,endDate,holdExpiresAt,rejectReason,sessionCounts}]`: cả khóa học, kỳ đầu trước, gồm gia hạn không thành |
| POST | `/api/v1/bookings/plans/{id}/renew` | LEARNER chủ đơn | Gia hạn (P09): kỳ CONFIRMED/HOAN_TAT_NGHIA_VU/KET_THUC_CO_HOAN_MOT_PHAN, hoặc HET_KY_CON_NGHIA_VU khi chỉ còn buổi chờ bù. `{note?,sessionsPerWeek,startDate,weeks,preferredSlots,place?}`; gia sư/môn/cấp/hình thức chép từ kỳ cũ; `startDate` sau `endDate` kỳ cũ; kiểm tra lịch rảnh và trùng lịch như khi tạo yêu cầu. Tạo kế hoạch REQUESTED có `renewedFrom`, đi luồng propose/confirm. Mỗi kỳ một gia hạn → `409 RENEWAL_EXISTS`. `renewalQualifiedAt` đặt một lần khi kỳ mới CONFIRMED và kỳ cũ HOAN_TAT_NGHIA_VU; `weeks` từ 4 đến 26 |
| POST | `/api/v1/bookings/plans/{id}/slot-changes` | 2 bên | Đổi giờ học (DOI05), kỳ CONFIRMED: `{fromDay,fromTime,toDay,toTime,effectiveFrom}`; mọi buổi SCHEDULED của ca cũ từ `effectiveFrom` dời sang thứ mới trong cùng tuần. Ca mới trong lịch rảnh. Một đề nghị chờ/kỳ (`409 SLOT_CHANGE_PENDING`). Hết hạn min(24h, buổi sớm nhất bị ảnh hưởng). Khung trống lấy từ `availability/tutors/{tutorId}/free`. Thêm `toMode?: ONLINE\|OFFLINE` để đổi hình thức học (có thể chỉ đổi hình thức, giữ giờ). Giá theo hình thức mới của Hạng đã trả (G06): chênh lệch → gửi kèm `expectedAmount` bằng tổng chênh (dương phải đóng thêm, âm được hoàn), thiếu hoặc khác → `409 PRICE_CHANGED`, `details.amount` là số đúng. Chuyển sang OFFLINE khi kỳ chưa có địa điểm: học viên gửi kèm `place`, thiếu → `400 PLACE_REQUIRED`; gia sư không gửi thay được → `409 PLACE_REQUIRED`; kỳ đã có địa điểm mà vẫn gửi → `409 PLACE_ALREADY_SET`. Gia sư không dạy hình thức đó → `409 MODE_NOT_OFFERED`. Kết quả có `toMode`, `amount` |
| GET | `/api/v1/bookings/slot-changes/me` | LEARNER/TUTOR | các đề nghị đổi giờ còn hạn (`PENDING`, `AWAITING_PAYMENT`) trong mọi kỳ của người gọi |
| POST | `/api/v1/bookings/slot-changes/{id}/accept` | bên còn lại | dời toàn bộ trong một transaction; trùng → `409 SCHEDULE_CONFLICT`, không dời buổi nào; buổi bị ảnh hưởng đã đổi từ lúc đề nghị → `409 SCHEDULE_CHANGED`. `amount > 0`: giữ giờ mới, chuyển `AWAITING_PAYMENT` tới min(24h, buổi sớm nhất cũ hoặc mới); học viên đóng thêm (payment, mục dưới), trả đủ → dời buổi và giải phóng giờ cũ một lần; hết hạn → `EXPIRED`, bỏ giờ giữ, báo hai bên. `amount < 0`: dời ngay, phát `PriceDropped` để hoàn phần chênh |
| POST | `/api/v1/bookings/slot-changes/{id}/decline` | bên còn lại | `{reason}`, giữ lịch cũ |
| POST | `/api/v1/bookings/slot-changes/{id}/cancel` | người đề nghị; học viên khi `AWAITING_PAYMENT` | khi còn chờ hoặc chưa đóng thêm; bỏ giờ đang giữ |
| GET | `/api/v1/bookings/place-changes/me` | LEARNER/TUTOR | các đề nghị đổi địa điểm còn hạn trong mọi kỳ của người gọi |
| POST | `/api/v1/bookings/plans/{id}/place-changes` | LEARNER chủ đơn | `{place,effectiveFrom}`; đổi nơi học của mọi buổi trực tiếp chưa dạy từ ngày đó, gồm buổi chờ xếp bù. Không đổi tiền. Mỗi kỳ một đề nghị mở, tính chung với đổi giờ (`409 CHANGE_PENDING`, `409 SLOT_CHANGE_PENDING`); không có buổi nào bị ảnh hưởng → `400 NO_SESSIONS`. Hết hạn min(24h, buổi sớm nhất bị ảnh hưởng) thì giữ nơi cũ |
| POST | `/api/v1/bookings/place-changes/{id}/accept` · `/decline` · `/cancel` | TUTOR (accept, decline `{reason}`), LEARNER (cancel) | Nơi mới ngoài phạm vi dạy thì gia sư vẫn được đồng ý |
| POST | `/api/v1/bookings/plans/{id}/propose` | TUTOR của kế hoạch | Kế hoạch có lưới: `slots` phải là đúng các buổi trong `preferredSlots` (giao diện gửi nguyên các buổi học sinh chọn) (`WRONG_SLOT_COUNT`, `NOT_PREFERRED_SLOT`), ngày lấy theo học sinh (gia sư trả lời sau ngày bắt đầu thì kỳ tính từ hôm nay và vẫn đủ 28 ngày), buổi còn dưới 12 giờ bị bỏ. Kế hoạch cũ: `{startDate,endDate?,slots:[{dayOfWeek,startTime}],meetLink?}`; mặc định 4 tuần, ca 120 phút, cách ca ≥60 phút, trong lịch rảnh; buổi đầu >12 giờ. Sinh buổi HELD, giữ tới min(24h, buổi đầu − 12h). Trùng → `409 SCHEDULE_CONFLICT` (`details` = buổi xung đột). Gia hạn: ngày bắt đầu phải sau ngày kết thúc kỳ cũ (`400 INVALID_DATE_RANGE`); kỳ học ít nhất 4 tuần, ngắn hơn → `400 INVALID_DATE_RANGE` |
| GET | `/api/v1/bookings/plans/{id}/contact` | 2 bên hoặc ADMIN | `{learnerPhone,tutorPhone}`, chỉ khi CONFIRMED/HOAN_TAT_NGHIA_VU/KET_THUC_CO_HOAN_MOT_PHAN/HET_KY_CON_NGHIA_VU, nếu không `409 INVALID_STATUS` (KN01: không có chat) |
| GET | `/api/v1/bookings/plans/{id}/learner-avatar` | TUTOR của kế hoạch | Ảnh đại diện học sinh (JPEG), cùng điều kiện trạng thái với `contact`. Chỉ trả ảnh học sinh có lúc gửi yêu cầu, để gia sư của người con này không thấy ảnh người con khác; lúc đó chưa có ảnh, hoặc đã đổi ảnh → `404 PHOTO_NOT_FOUND` |
| POST | `/api/v1/bookings/plans/{id}/reject` | TUTOR | `{reason}`, chỉ REQUESTED |
| POST | `/api/v1/bookings/plans/{id}/cancel` | LEARNER chủ đơn | REQUESTED/PROPOSED, giải phóng lịch giữ |
| GET | `/api/v1/bookings/sessions/me?from=&to=&includeHeld=` | LEARNER/TUTOR | mặc định −7 đến +60 ngày, `to` tính cả ngày đó. `includeHeld=true` thêm buổi `HELD` đang giữ chỗ chờ thanh toán (thời khóa biểu dùng); mặc định không có |
| GET | `/api/v1/bookings/sessions/me/moves` | LEARNER/TUTOR | mọi lần dời riêng từng buổi trong các kỳ của người gọi, cũ trước, `{sessionId,fromStart,movedAt}` như `moves` của một kế hoạch. Trang lịch gọi một lần cho mọi buổi. Không gồm đổi giờ hằng tuần |
| GET | `/api/v1/bookings/sessions/{id}` | 2 bên hoặc ADMIN | |
| PUT | `/api/v1/bookings/sessions/{id}/meet-link` | TUTOR | `{meetLink}` https, chỉ đổi buổi đó, báo Người thuê. Đặt lúc buổi còn `HELD` thì thanh toán không ghi đè |
| POST | `/api/v1/bookings/sessions/{id}/cancel` | 2 bên | `{reason,expectedKind?}`, trước giờ học. Gia sư → CANCEL_REPORTED, chờ dời lịch tới `cancelDeadline` = min(24h, giờ học), quá hạn → CANCELLED và hoàn tiền. Người học: từ 12 giờ và chưa hủy buổi này quá 2 lần → MAKEUP_PENDING; dưới 12 giờ hoặc từ lần thứ 3 → LOCKED (phải đóng phạt). `expectedKind` (`LEARNER_EARLY`/`LEARNER_LATE`/`LEARNER_REPEAT`) là loại giao diện đã hiện; đã đổi thì 409 `CANCEL_KIND_CHANGED` |
| GET | `/api/v1/bookings/sessions/{id}/obligation` | 2 bên hoặc ADMIN | `{incident,penaltyAmount,cancel}`: lần hủy/vắng gần nhất (loại, `penalty` NONE/DUE/PAID/FORFEITED/WAIVED, `penaltyDeadline`, `pickDeadline`, `makeupUntil`, `result`), tiền phạt 50% giá buổi, và hậu quả nếu người học hủy ngay (`kind`, `freeCancelsLeft`, `pickDeadline`, `makeupUntil`) |
| POST | `/api/v1/bookings/sessions/{id}/forfeit` | LEARNER chủ đơn | LOCKED hoặc MAKEUP_PENDING → FORFEITED; không hoàn tiền, gia sư được trả như buổi học viên vắng |
| GET | `/api/v1/bookings/sessions/{id}/reschedule/free?fromDate=` | 2 bên | Ca chọn được trong 7 ngày từ `fromDate`, không quá `makeupUntil` (CANCEL_REPORTED, MAKEUP_PENDING). Học viên: giờ trống của gia sư. Gia sư: trong lịch học viên gửi |
| POST | `/api/v1/bookings/sessions/{id}/reschedule` | 2 bên | `{startAt}` phải nằm trong danh sách trên; buổi CANCEL_REPORTED hoặc MAKEUP_PENDING → SCHEDULED giờ mới; 409 `SLOT_NOT_AVAILABLE`/`SCHEDULE_CONFLICT`/`MAKEUP_DEADLINE_PASSED`/`CASE_OPEN`, 400 `AFTER_MAKEUP_LIMIT` khi sau `makeupUntil` |
| POST | `/api/v1/bookings/sessions/{id}/reschedule/offer` | Học viên | `{fromDate, toDate, windows[]}` (tối đa 56 ngày); thay lịch đã gửi trước đó |
| POST | `/api/v1/bookings/sessions/{id}/reschedule/decline` | Gia sư | `{reason}`; xóa lịch học viên gửi, báo học viên |
| POST | `/api/v1/bookings/sessions/{id}/start` | TUTOR | SCHEDULED, từ giờ học − 15 phút đến giờ kết thúc (409 `SESSION_OVER`) → IN_PROGRESS; `startedAt` = giờ máy chủ, không sửa; muộn > 10 phút ghi `lateMinutes` |
| POST | `/api/v1/bookings/sessions/{id}/complete` | TUTOR | IN_PROGRESS → COMPLETED_PENDING_CONFIRM. `confirmDeadline` để trống tới khi thông báo tới học viên được giao, rồi là 24 giờ từ lúc đó (xem "Hạn tính từ thông báo"). Trước giờ kết thúc phải gửi `{earlyEndBy: LEARNER/TUTOR, earlyEndNote}` (`400 EARLY_END_NOTE_REQUIRED`). Có thể gửi kèm `report` (xem dưới); không gửi thì buổi có `reportDue: true` và không tự nghiệm thu. Gia sư quên bấm bắt đầu: nhận cả buổi SCHEDULED đã hết giờ khi hai bên đều đã báo PRESENT, bắt buộc có `report` và giải thích (`400 LATE_REPORT_REQUIRED`); `startedAt` để trống nên buổi không tự nghiệm thu và không có EXP đúng giờ |
| GET | `/api/v1/bookings/sessions/{id}/report` | 2 bên, SUPPORT, ADMIN | `{reports[] mới trước, promises[], missing, mayAsk}`. `missing`: số phút còn thiếu so với 120 theo bản mới nhất, trừ phần đã xác nhận bù. `mayAsk`: học viên còn yêu cầu kiểm tra được |
| GET | `/api/v1/bookings/sessions/{id}/attendance` | 2 bên, SUPPORT, ADMIN | `{session, marks[{party,kind,at,onBehalfOf}], contacts[{party,channel,note,at}]}`: buổi học hiện tại, điểm danh của giờ học hiện tại và nhật ký liên hệ. Trang buổi học đọc lại mỗi 30 giây. `onBehalfOf`: tên học sinh khi phụ huynh đứng tên |
| POST | `/api/v1/bookings/sessions/{id}/attendance` | 2 bên, mỗi bên tự báo | `{kind: READY\|PRESENT, startAt}`; `startAt` là giờ học người bấm đang thấy, khác giờ hiện tại → `409 SESSION_MOVED`. READY từ 60 phút, PRESENT từ 15 phút trước giờ học (`409 TOO_EARLY`), cả hai tới hết giờ (`409 SESSION_OVER`). Gửi lại không đổi gì, giữ giờ đầu tiên. Không đổi trạng thái buổi, tiền hay EXP. Trả như `GET` |
| POST | `/api/v1/bookings/sessions/{id}/contacts` | 2 bên | `{channel: PHONE\|MESSAGE\|EMAIL\|OTHER, note?}`, từ 60 phút trước giờ học tới 24 giờ sau buổi (`409 CONTACT_TIME_INVALID`), tối đa 10 lần mỗi bên (`409 TOO_MANY_CONTACTS`). Không phải là báo vắng. Trả như `GET attendance` |
| GET | `/api/v1/bookings/sessions/{id}/travel?startAt=` | TUTOR của buổi | xem "Thời gian di chuyển" |
| PUT | `/api/v1/bookings/sessions/{id}/report` | TUTOR của buổi | `{content, actualStart, actualEnd, breakMinutes? 0–240, lengthNote?, timeNote?, editReason?}`, khi buổi chờ xác nhận. Mỗi lần lưu là một phiên bản mới. `400`: `REPORT_TIMES_INVALID`, `LENGTH_NOTE_REQUIRED` (dưới 120 phút), `TIME_NOTE_REQUIRED` (lệch hơn 10 phút so với giờ máy chủ), `EDIT_REASON_REQUIRED` (từ bản thứ hai). `409`: `REPORT_OVERLAP`, `MINUTES_CONFIRMED`. Sửa giờ thì báo lại học viên và tính lại 24 giờ; chỉ sửa nội dung thì không |
| POST | `/api/v1/bookings/sessions/{id}/promises` | TUTOR của buổi | `{toSession, minutes 1–119, note?}`: hẹn dạy bù phút thiếu vào một buổi sau của cùng học viên. Lời hẹn mới thay lời hẹn đang mở. `409 NOT_MISSING`, `400 WRONG_SESSION` |
| POST | `/api/v1/bookings/promises/{id}/answer` | LEARNER chủ đơn | `{accept, note?}` |
| POST | `/api/v1/bookings/promises/{id}/done` | LEARNER chủ đơn | `{minutes}`: xác nhận đã được bù. Buổi nhận bù phải dạy quá 120 phút ít nhất chừng đó, một phút chỉ tính cho một lời hẹn (`409 NOT_TAUGHT`, `PROMISE_CHANGED`). Không tạo học phí, buổi học hay EXP |
| POST | `/api/v1/bookings/sessions/{id}/length-check` | LEARNER chủ đơn | `{reason}`: yêu cầu kiểm tra phút thiếu, mở vụ `SHORT` và khóa tiền của buổi. Hết phút thiếu hoặc đã kết luận → `409 NOTHING_TO_CHECK` |
| POST | `/api/v1/bookings/sessions/{id}/learner-absent` | TUTOR | `{reason,contactChannel: PHONE\|MESSAGE\|EMAIL\|OTHER,contactedAt}`; IN_PROGRESS, đã đợi 15 phút tính từ mốc muộn hơn giữa giờ học và lúc bắt đầu → LEARNER_ABSENT_PENDING, học sinh có 24 giờ phản đối từ lúc thông báo được giao. Thiếu cả kênh và giờ liên hệ vẫn nhận nhưng không bao giờ tự xác nhận vắng; chỉ thiếu một → `400 CONTACT_LOG_INCOMPLETE`; giờ sai → `400 CONTACT_TIME_INVALID` |
| POST | `/api/v1/bookings/sessions/{id}/tutor-absent` | LEARNER chủ đơn | `{reason}`; SCHEDULED (gia sư chưa bắt đầu), sau giờ học + 15 phút → TUTOR_ABSENT_REPORTED, chờ module vụ việc |
| POST | `/api/v1/bookings/sessions/{id}/confirm` | LEARNER chủ đơn | `?reportVersion=`: bản báo cáo người học đã đọc, bỏ trống hoặc 0 khi buổi chưa có báo cáo; không phải bản mới nhất → `409 REPORT_CHANGED`. Đồng ý đã vắng thì không cần. COMPLETED_PENDING_CONFIRM → CONFIRMED; LEARNER_ABSENT_PENDING → LOCKED (đồng ý đã vắng: chọn đóng phạt hoặc bỏ buổi, hạn 7 ngày từ lúc gia sư báo). Sau đó xét đóng kỳ |
| POST | `/api/v1/bookings/sessions/{id}/dispute` | LEARNER chủ đơn | `{reason}` trước `confirmDeadline` hoặc `absentDeadline`, cả khi hạn chưa bắt đầu → DISPUTED |
| POST | `/api/v1/bookings/sessions/{id}/place-problem` | TUTOR | `{problem: NOT_FOUND\|UNSAFE, note}`, chỉ buổi trực tiếp → DISPUTED, mở vụ `PLACE`, dừng tiền của buổi. `UNSAFE` báo được ngay; `NOT_FOUND` phải đã bắt đầu buổi và chờ 15 phút như báo học viên vắng |
| GET | `/api/v1/bookings/admin/plans?status=` | ADMIN | 100 kế hoạch mới nhất |
| GET | `/api/v1/bookings/admin/tutors/{tutorId}/plans` | ADMIN | 200 kỳ đã thanh toán mới nhất của gia sư, có `test` và lịch sử `marks` |
| POST | `/api/v1/bookings/admin/plans/{id}/test` | ADMIN | `{test,reason}`: đánh dấu hoặc bỏ dấu kỳ thử (P13). Kỳ thử không vào EXP, Hạng, số liệu công khai, nhận xét; lịch và tiền không đổi. `409 SAME_MARK` |
| GET | `/api/v1/bookings/cases/me` · `/cases/{id}` · `/sessions/{id}/case` | 2 bên (chi tiết: cả ADMIN) | Vụ việc mở tự động khi buổi DISPUTED/TUTOR_ABSENT_REPORTED. Vụ `PLACE` do gia sư mở, vụ `SHORT` do học viên yêu cầu kiểm tra thời lượng. Chi tiết: `{caseInfo,session,evidence,events,suggestedOutcome,places,tutorNotice}`; `tutorNotice` là kết quả gửi thông báo cho gia sư (`WAITING`, `DELIVERED`, `FAILED`, `RETURNED`, null với vụ cũ); `places` chỉ ADMIN và CSKH nhận, CSKH không thấy địa chỉ; `suggestedOutcome=TUTOR_FAULT` khi quá 72h gia sư chưa nộp bằng chứng. Hai bên không nhận `contacts`, các trường đề xuất của CSKH và sự kiện `PROPOSED`, ở mọi API vụ việc |
| POST | `/api/v1/bookings/cases/{id}/evidence` | 2 bên | `{urls[1..5] https, note?}`; gia sư trong 72 giờ khi OPEN, tính từ lúc thông báo được giao, `evidenceDeadline` trống thì chưa có hạn (`409 EVIDENCE_WINDOW_CLOSED`), không hạn khi APPEALED; không nộp khi DECIDED |
| POST | `/api/v1/bookings/cases/{id}/files` | 2 bên | Multipart `{batchId, clientId, note?, file}`, từng tệp một, cùng điều kiện với `/evidence`. PDF, JPG, PNG theo cả tên và nội dung (`415 FILE_TYPE`), 10 MB (`413`), 5 tệp mỗi `batchId` (`409 TOO_MANY_FILES`), 30 tệp mỗi bên mỗi vụ (`409 TOO_MANY_IN_CASE`), hết chỗ lưu `507 STORAGE_FULL`. Gửi lại cùng `clientId` không tạo tệp mới. Trong `evidence[]`, tệp có `fileId, fileName, mime, size, purgedAt` và `url` trống |
| GET | `/api/v1/bookings/cases/files/{fileId}` | 2 bên, SUPPORT, ADMIN | Nội dung tệp, mỗi lần tải được ghi lại. Người khác `404`. Sau 90 ngày kể từ khi kỳ và mọi vụ của kỳ đã xong: `410 FILE_PURGED` |
| POST | `/api/v1/bookings/cases/{id}/appeal` | 2 bên | `{reason}`; DECIDED → APPEALED, không giới hạn số lần; tiền và các hạn của buổi dừng tới khi có kết luận |
| GET | `/api/v1/bookings/admin/cases?status=OPEN\|DECIDED\|APPEALED` | ADMIN | Vụ `TUTOR_ABSENT` có `contactUntil` (24 giờ từ lúc báo) và `tutorContacts` (số lần CSKH liên hệ gia sư trong khoảng đó, cần ít nhất 2). Chỉ để cảnh báo, không tự kết luận và không liên quan hạn 72 giờ. Vụ chưa kết luận có `reviewOn`: 14 ngày sau ngày kết thúc kỳ học (P07), quá ngày này màn admin nhắc rà soát, kỳ vẫn không tự đóng. Hai bên không nhận ba trường này |
| POST | `/api/v1/bookings/admin/cases/{id}/decide` | ADMIN | `{outcome: TUTOR_FAULT\|TUTOR_SHORT\|LEARNER_WRONG\|NO_FAULT, reason, noticeReviewed?, missingMinutes?}`. `TUTOR_SHORT`: buổi đã dạy nhưng thiếu giờ do gia sư, bắt buộc `missingMinutes` 1–119 (`400 MISSING_MINUTES_REQUIRED`; quá phần chưa được xác nhận bù → `409 MINUTES_MADE_UP`) → PARTIAL_REFUND, hoàn giá buổi × phút thiếu / 120. `TUTOR_FAULT` và `TUTOR_SHORT` khi gia sư chưa nộp bằng chứng và thông báo chưa được giao cần `noticeReviewed: true` (ghi sự kiện `NOTICE_REVIEWED`), nếu không → `409 NOTICE_NOT_DELIVERED`. TUTOR_FAULT → FAILED_TUTOR, NO_FAULT → CANCELLED: hoàn tiền buổi. LEARNER_WRONG: buổi trở lại như trước khiếu nại (đã dạy → CONFIRMED; phản đối báo vắng → LOCKED, còn ít nhất 24 giờ; vụ `MAKEUP`, `PLACE` → FORFEITED), thêm vi phạm FALSE_COMPLAINT nếu người học mở vụ, trừ vụ `MAKEUP` và `SHORT`. Xét lại sau kháng nghị đảo cả vi phạm, tiền, EXP và trạng thái kỳ đã đóng |
| GET | `/api/v1/bookings/admin/checks` | ADMIN | Buổi hệ thống không tự nghiệm thu, cũ trước: thông tin buổi, nhật ký liên hệ khi báo vắng, `reasons[]` gồm `NO_REPORT`, `ODD_TIME`, `NO_CONTACT_LOG`, `NOTICE_FAILED`, `EMAIL_RETURNED`. Tiền của buổi bị khóa khi còn trong danh sách; buổi có `checking: true` |
| POST | `/api/v1/bookings/admin/checks/{sessionId}/close` | ADMIN | `{decision: ACCEPT\|CASE, note}`. `ACCEPT`: nghiệm thu, xác nhận vắng, hoặc giữ kết quả đã có. `CASE`: mở vụ việc. Không còn chờ → `409 NO_OPEN_CHECK` |
| GET, POST | `/api/v1/bookings/admin/tutors/{tutorId}/blocks` · `/blocks/lift` | ADMIN | `{reason}`: tạm chặn hoặc gỡ chặn đơn mới, trả lịch sử. Khi chặn, gửi yêu cầu, gia hạn và gửi kế hoạch → `409 TUTOR_BLOCKED`; kế hoạch đã gửi vẫn thanh toán được, kỳ đang học và tiền không đổi. `409 ALREADY_BLOCKED`, `NOT_BLOCKED` |
| GET | `/api/v1/bookings/admin/tutors/{tutorId}/sessions` | ADMIN | Buổi đã trả tiền và chưa dạy của gia sư, gồm kỳ gia hạn |
| POST | `/api/v1/bookings/admin/tutors/{tutorId}/cancel-sessions` | ADMIN | `{sessionIds[1..200],reason}`; hủy các buổi được liệt kê của gia sư có rủi ro (P06), hoàn 100% cho học viên. Một buổi không hợp lệ thì không hủy buổi nào |
| GET/POST | `/api/v1/bookings/admin/learners/{id}/strikes` | ADMIN | POST `{kind: SELF_CANCEL\|NO_SHOW, reason, sessionId?}`; vi phạm thứ 3 trong 90 ngày khóa tạo kế hoạch mới 30 ngày |
| GET | `/api/v1/bookings/me/restriction` | LEARNER | `{activeStrikes,restrictedUntil,strikes}` |
| GET | `/api/v1/bookings/admin/cases` · `/cases/{id}` · `/sessions/{id}/case` | SUPPORT (đọc), ADMIN | CSKH đọc danh sách và chi tiết; chi tiết có `contacts` và đề xuất `proposedOutcome/proposalReason/proposedBy/proposedAt` |
| POST | `/api/v1/bookings/support/cases/{id}/contacts` | SUPPORT | `{party: LEARNER\|TUTOR,channel: PHONE\|MESSAGE\|EMAIL\|OTHER,reached,note}` |
| POST | `/api/v1/bookings/support/cases/{id}/proposal` | SUPPORT | `{outcome,reason}` như decide nhưng chỉ là đề xuất (sự kiện PROPOSED); vụ đã DECIDED → 409. Admin vẫn kết luận bằng decide |
| GET | `/api/v1/bookings/support/cases/{id}/phone?party=` | SUPPORT | số điện thoại một bên của vụ chưa kết luận; mỗi lần xem ghi `contact_views` |
| GET | `/api/v1/bookings/support/cases/count` | SUPPORT, ADMIN | `{waiting}`: vụ chưa kết luận mà CSKH chưa liên hệ hay đề xuất kể từ lần mở, gắn yêu cầu hoặc kháng nghị gần nhất |
| POST | `/api/v1/bookings/support/strike-proposals` | SUPPORT | `{learnerId,kind: SELF_CANCEL\|NO_SHOW,sessionId?,reason}` → PENDING |
| GET | `/api/v1/bookings/admin/strike-proposals?status=PENDING` | ADMIN, SUPPORT | |
| POST | `/api/v1/bookings/admin/strike-proposals/{id}/approve` · `/reject` | ADMIN | approve ghi vi phạm như POST strikes; reject cần `{note}` |

#### Thời gian di chuyển

Chỉ cảnh báo gia sư, không chặn thao tác nào. Ước tính nội bộ: đường thẳng × 1,3, 20 km/giờ, cộng 10 phút, làm tròn lên 5 phút; không gọi dịch vụ bản đồ. Mỗi lịch được so với buổi liền trước và liền sau trong ngày.

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| POST | `/api/v1/bookings/plans/{id}/travel` | TUTOR của kế hoạch | `{slots?[{dayOfWeek,startTime}], startDate?, change?{fromDay,fromTime,toDay,toTime,effectiveFrom,toMode?}}`. `{}`: xét yêu cầu, đề nghị đổi ca hoặc đổi địa điểm đang chờ |
| GET | `/api/v1/bookings/sessions/{id}/travel?startAt=` | TUTOR của buổi | xét giờ mới của một buổi |
| GET | `/api/v1/bookings/travel/me?from=&to=` | TUTOR | mọi buổi trong khoảng ngày, tối đa 62 ngày |

Trả `[{sessionId, startAt, otherStart, verdict, gapMinutes, needMinutes}]`, chỉ gồm chỗ cần cảnh báo. `TIGHT`: thời gian trống ít hơn thời gian đi. `UNKNOWN`: một buổi học online hoặc thiếu tọa độ nên không ước tính, `needMinutes` là `null`. Hai buổi online không cảnh báo. Không trả tên, địa chỉ hay khoảng cách của học sinh khác.

#### Học thử

Một buổi 60 phút, miễn phí, không có tiền, EXP, nhận xét hay phạt. Gia sư bật mới nhận được. Mỗi cặp một lần, mỗi người học 3 lần trong 30 ngày tính theo lúc gửi; gia sư từ chối hoặc hủy, hết hạn và người học rút trước khi được nhận thì không tính.

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/v1/bookings/trials/tutors/{tutorId}` | công khai | `{open, minutes, barredBy}`. `barredBy` chỉ có khi LEARNER đăng nhập: `ALREADY_LEARNING`, `TRIAL_USED`, `TRIAL_LIMIT` hoặc `null` |
| GET, PUT | `/api/v1/bookings/trials/settings` | TUTOR | `{open}`; bật cần hồ sơ APPROVED. Tắt thì yêu cầu đã gửi vẫn trả lời được |
| GET | `/api/v1/bookings/trials/tutors/{tutorId}/free?mode=&fromDate=` | LEARNER | giờ bắt đầu còn chọn được trong 7 ngày từ `fromDate`, cách nhau 30 phút, từ ngày mai tới 30 ngày sau |
| POST | `/api/v1/bookings/trials` | LEARNER | `{tutorId,subjectCode,levelCode,mode,startAt,note?,place?}` → REQUESTED, chưa giữ chỗ, hết hạn sau 24 giờ hoặc tới giờ học. `409`: `TRIAL_CLOSED`, `SLOT_NOT_AVAILABLE`, `LEARNER_RESTRICTED`, `TUTOR_BLOCKED` và các mã `barredBy` |
| GET | `/api/v1/bookings/trials/me` · `/trials/{id}` | 2 bên | Gia sư chỉ thấy phường và khoảng cách tới khi nhận; địa chỉ và link có khi ACCEPTED |
| GET | `/api/v1/bookings/trials/{id}/contact` | 2 bên | `{learnerPhone,tutorPhone}`, chỉ khi ACCEPTED |
| POST | `/api/v1/bookings/trials/{id}/accept` | TUTOR | `{meetLink?}` → ACCEPTED, giữ 60 phút và khoảng nghỉ 60 phút. Kiểm tra lại môn, hình thức, phạm vi dạy và lịch rảnh hiện tại (`400 SUBJECT_NOT_OFFERED`, `400 MODE_NOT_OFFERED`, `409 OUT_OF_TRAVEL_RANGE`, `409 OUTSIDE_AVAILABILITY`). Trùng lịch → `409 SCHEDULE_CONFLICT` |
| POST | `/api/v1/bookings/trials/{id}/decline` | TUTOR | `{reason}` → DECLINED |
| POST | `/api/v1/bookings/trials/{id}/cancel` | 2 bên | `{reason, expectedStatus: REQUESTED\|ACCEPTED}`, trước giờ học → CANCELLED, trả chỗ ngay. `expectedStatus` là trạng thái người bấm đang thấy, đã đổi thì `409 TRIAL_CHANGED`. Người học hủy sau khi được nhận vẫn tính một lần |
| PUT | `/api/v1/bookings/trials/{id}/meet-link` | TUTOR | `{meetLink}`, buổi online đã nhận |
| POST | `/api/v1/bookings/trials/{id}/feedback` | 2 bên | `{text}` sau buổi, sửa được; chỉ hai bên đọc |
| POST | `/api/v1/bookings/trials/{id}/choice` | LEARNER | `{choice: CONTINUE\|STOP}` sau buổi, chỉ ghi lại; không tạo kỳ học |

Hết giờ thì ACCEPTED → DONE. Thông báo `TRIAL_*` có `refType = TRIAL`.

#### Địa điểm học

`place` là `{line,detail?,ward,province,lat,lng}`, bắt buộc khi đặt hoặc gia hạn kỳ OFFLINE (`400 PLACE_REQUIRED`), bỏ qua khi ONLINE. Gia sư chưa khai phạm vi dạy → `409 TRAVEL_RANGE_NOT_SET`; nơi học ngoài phạm vi → `409 OUT_OF_TRAVEL_RANGE`, `details.km`; tutor-service không phản hồi → 503, không tạo yêu cầu. Kỳ OFFLINE cũ chưa có địa điểm thì gia sư không propose được (`409 PLACE_REQUIRED`).

`places [{id,ward,province,km,within,createdAt,address}]` là các nơi đã từng ghi cho kỳ; `plan.placeId`, `session.placeId` và `toPlaceId` trỏ vào đó. `km` là khoảng cách đường thẳng đã làm tròn lúc gửi. `address` là `null` khi người gọi chưa được xem: học viên luôn thấy, gia sư thấy khi kỳ đang học (`CONFIRMED`, `HET_KY_CON_NGHIA_VU`), ADMIN thấy khi kỳ có vụ việc.

Tạo kế hoạch (cả gia hạn) trả `409 LEARNER_RESTRICTED` khi người thuê đang bị khóa; tạo kế hoạch và propose trả `409 RANK_UNDER_REVIEW` khi gia sư mất điều kiện giữ Hạng (cờ từ tutor-service).
| GET | `/api/v1/bookings/internal/availability/tutors` | SERVICE | dùng cho lọc lịch khi tìm kiếm |
| POST | `/api/v1/bookings/internal/availability/match` | SERVICE | `{tutorIds[],fromDate,weeks,slots:[{dayOfWeek,startTime}]}` → `[{tutorId,mode,slots[]}]`: các buổi 120 phút gia sư dạy được ở mọi tuần, theo từng hình thức; đã trừ buổi giữ/chốt và khoảng cách 60 phút. Không rảnh buổi nào thì không có dòng. Dùng cho gợi ý |
| POST | `/api/v1/bookings/internal/availability/days` | SERVICE | `{tutorIds[1–50],fromDate,weeks 1–26}` → `[{tutorId,mode,days[]}]`: các thứ (1–7) còn ít nhất một khung 120 phút dùng được ở mọi tuần, tính giống `match`. Không còn thứ nào thì không có dòng. Dùng cho thẻ gia sư |
| GET | `/api/v1/bookings/internal/plans/{id}/review-eligibility` | SERVICE | dùng cho nhận xét. `reviewsOpen` sai khi kỳ có buổi hoàn toàn bộ (tính từ lúc đóng kỳ) hoặc là kỳ thử |
| GET | `/api/v1/bookings/internal/plans/{id}/class` | SERVICE | kỳ học, khóa học chứa nó và mọi buổi, cho assessment giữ bản sao. Mỗi thay đổi của lớp ghi một sự kiện vào topic Kafka `booking.classes` |
| GET | `/api/v1/bookings/internal/plans/{id}/summary` | SERVICE | `{id,learnerId,tutorId,subjectCode,levelCode,status,renewedFrom}` cho assessment và ai |
| GET | `/api/v1/bookings/internal/plans/{id}/chain` | SERVICE | Mọi kỳ trong chuỗi gia hạn, kỳ đầu tiên trước, cùng dạng với `summary`. Dùng cho bảng điểm và `chain_id` của bài kiểm tra |
| POST | `/api/v1/bookings/internal/cases/from-ticket` | SERVICE | `{ticketId,authorId,sessionId,reason}` → `{caseId,status}`; mở vụ DISPUTE hoặc gộp vào vụ đang mở; vụ đã kết luận → `409 CASE_DECIDED`. Mỗi yêu cầu một lần, gọi lại trả đúng vụ cũ; tác giả phải thuộc buổi học (403 `NOT_SESSION_PARTY`) |
| POST | `/api/v1/bookings/internal/support/links/check` | SERVICE | `{accountId,planId?,sessionId?}` → `{planId,sessionId}` khi cả hai thuộc tài khoản, khác → 404 |
| GET | `/api/v1/bookings/internal/support/plans?accountId&planId?` | SERVICE | kế hoạch của tài khoản cho CSKH; có `planId` thì kèm buổi học, sự cố và vụ việc |
| POST | `/api/v1/bookings/internal/cases/statuses` | SERVICE | `{caseIds ≤100}` → `[{id,status}]` |
| POST | `/api/v1/bookings/internal/support/plans/settled` | SERVICE | `{planIds ≤100}` → `[{planId,settledAt}]`: mốc muộn hơn giữa đóng kỳ và kết luận vụ việc gần nhất. Kỳ còn chạy hoặc còn vụ việc chưa kết luận thì không có trong kết quả |
| POST | `/api/v1/bookings/internal/money-outcomes` | SERVICE | `{subjects:[{id,version}]}` → các kết quả tiền mới hơn version đã biết của buổi hoặc khoản phạt. payment đọc trước khi chốt kỳ và trước khi chi |
| GET | `/api/v1/bookings/internal/tutors/changed?since=` | SERVICE | id các gia sư có kỳ, buổi hoặc vụ việc được ghi từ lúc đó |
| POST | `/api/v1/bookings/internal/tutors/{tutorId}/exp-sources` | SERVICE | `{excluded,reviewing}` là id các kỳ đã xác nhận gian lận và đang xác minh. Trả sự kiện EXP (+10 buổi CONFIRMED bắt đầu đúng phút, +30 kỳ HOAN_TAT_NGHIA_VU, +50 gia hạn hợp lệ, mỗi sự kiện một `key`), số liệu xét Hạng và `stats.recentLearners` (người học khác nhau có buổi CONFIRMED trong 90 ngày, dùng cho `sort=POPULAR`). Kỳ thử và kỳ `excluded` không có trong đó. `frozen`: khóa sự kiện của các kỳ `reviewing`, sổ EXP không cộng cũng không trừ |

Job mỗi 60 giây: kế hoạch PROPOSED quá hạn giữ → EXPIRED (buổi HELD → RELEASED); buổi chờ xác nhận quá 24h và có `startedAt` → CONFIRMED (`autoConfirmed`); LEARNER_ABSENT_PENDING quá hạn → LEARNER_ABSENT; CANCEL_REPORTED quá `cancelDeadline` → CANCELLED; đề nghị đổi giờ quá hạn → EXPIRED; nhắc buổi học trước 60 và 30 phút; nhắc gia hạn khi kỳ CONFIRMED còn ≤ 14 ngày.

Đóng kỳ (sau mỗi thay đổi trạng thái buổi): mọi buổi CONFIRMED/LEARNER_ABSENT/CANCELLED → HOAN_TAT_NGHIA_VU, hoặc KET_THUC_CO_HOAN_MOT_PHAN nếu có buổi CANCELLED do gia sư báo; còn buổi DISPUTED/TUTOR_ABSENT_REPORTED khi các buổi khác đã xong → HET_KY_CON_NGHIA_VU (chưa mở nhận xét). Nhận xét mở cho hai trạng thái đóng đầu, 14 ngày từ `closedAt`. Chống trùng lịch cuối cùng bằng 2 EXCLUDE constraint PostgreSQL (gia sư: gồm 60 phút đệm; Người thuê: không chồng giờ).

## Payment

Lumi giữ tiền học; đối tác chỉ thu và hoàn tiền (spec `docs/superpowers/specs/2026-12-10-payment-escrow-demo-clock-design.md`, hợp đồng với đối tác ở `docs/mock-contract.md`). Không có API xác nhận kế hoạch: booking chốt lịch khi nhận sự kiện `PaymentSucceeded` (`paidAt` là lúc học viên trả). Booking xét hạn giữ lịch theo `paidAt`, không theo lúc nhận sự kiện, và giữ lịch đã hết hạn thêm 2 phút trước khi nhả để sự kiện đến muộn vẫn chốt được.

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/v1/payments/plans/{planId}/quote` | LEARNER chủ đơn | Số tiền theo Hạng × hình thức, chi tiết từng buổi, hạn giữ lịch. `sepay`: `READY` chọn được, `CLOCK_AHEAD` đồng hồ demo đang đi trước, `OFF` chưa cấu hình. Kế hoạch không ở PROPOSED → `409 PLAN_NOT_PROPOSED`; hết hạn giữ → `409 HOLD_EXPIRED` |
| POST | `/api/v1/payments/plans/{planId}/charges` | LEARNER chủ đơn | `{provider?: PARTNER_MOCK\|SEPAY_SANDBOX\|VNPAY_SANDBOX}` (mặc định `PARTNER_MOCK`; web chỉ gửi `VNPAY_SANDBOX`, hai kênh kia chỉ còn ở API) → hóa đơn hạn 10 phút, kèm `payUrl` (đối tác, VNPAY) hoặc `transfer: {bank,accountNumber,accountName,content,qrUrl}` (SePay). Gọi lại cùng kênh khi còn hạn → trả đúng hóa đơn đó; đổi kênh → hóa đơn cũ hết hạn ngay. SePay không dùng được → `409 SEPAY_UNAVAILABLE`; VNPAY chưa cấu hình hoặc đồng hồ demo đi trước → `409 VNPAY_UNAVAILABLE`. Đã trả tiền, đang chốt lịch → `409 ALREADY_PAID`. Hóa đơn gần nhất đang được VNPAY xác minh (`FAILED`, `failReason` `07`) → `409 PAYMENT_UNVERIFIED`, không tạo hóa đơn mới ở kênh nào |
| GET | `/api/v1/payments/plans/{planId}/charge` | LEARNER chủ đơn/ADMIN | Hóa đơn cần quan tâm nhất của kế hoạch: `code`, `status` (`PENDING\|EXPIRED\|FAILED\|PAID\|VOID`), `amount`, `paidAmount`, `heldAmount`, `planConfirmedAt`, `items[]`, `refunds[]` (mọi khoản hoàn của kế hoạch; `account` là tài khoản nhận đã che, `null` khi hoàn theo giao dịch gốc), `failReason` (khi `FAILED` từ trang checkout hoặc VNPAY: `CARD_DECLINED_BALANCE\|CARD_LOCKED\|OTP_FAILED\|CANCELLED\|EXPIRED` hoặc mã lỗi gốc của VNPAY, ngoài ra `null`). Chưa có → `404 NO_CHARGE`; của người khác → `403 NOT_CHARGE_OWNER` |
| GET | `/api/v1/payments/plans/{planId}/funds` | LEARNER chủ đơn/ADMIN | Tiền từng buổi của kế hoạch: `sessionId`, `kind` (`SESSION\|TOP_UP\|PENALTY`), `amount`, `status` (`HELD\|LOCKED\|ELIGIBLE\|PAYING\|PAID_OUT\|REFUNDING\|REFUNDED\|REVIEW`), `serviceDate`, `eligibleAt`, `returnedAt` (đã hoàn sau khi chi) |
| GET | `/api/v1/payments/penalties/{id}` | LEARNER chủ buổi | Khoản phạt của một lần hủy hoặc vắng (`id` = mã `incident`): `penalty: {amount, outcome, deadline, payable}`, `sepay`, `charge` (hóa đơn phạt mới nhất, trống nếu chưa có). Luôn hỏi lại booking trước khi trả lời. Không có → `404 PENALTY_NOT_FOUND`; của người khác → `403 NOT_PENALTY_OWNER` |
| POST | `/api/v1/payments/penalties/{id}/charges` | LEARNER chủ buổi | `{provider?}` → hóa đơn phạt 50% giá buổi, hạn 10 phút và không vượt hạn đóng phạt. Dùng lại hóa đơn còn hạn như kế hoạch. Không còn phải đóng → `409 PENALTY_NOT_DUE`, kể cả khi đã đóng rồi. Hóa đơn phạt gần nhất đang được VNPAY xác minh → `409 PAYMENT_UNVERIFIED` |
| GET | `/api/v1/payments/slot-changes/{id}` | LEARNER của kế hoạch | Khoản đóng thêm của một lần đổi lịch sang hình thức đắt hơn: `change: {amount, mode, deadline, payable, sessions[]}`, `sepay`, `charge` (hóa đơn mới nhất). Luôn hỏi lại booking. Của người khác → `403 NOT_PLAN_OWNER` |
| POST | `/api/v1/payments/slot-changes/{id}/charges` | LEARNER của kế hoạch | `{provider?}` → hóa đơn `TOP_UP`, hạn 10 phút và không vượt hạn đổi lịch, phí Lumi theo hóa đơn gốc của kỳ. Không còn phải đóng → `409 TOP_UP_NOT_DUE`. Hóa đơn gần nhất đang được VNPAY xác minh → `409 PAYMENT_UNVERIFIED` |
| POST | `/api/v1/payments/charges/{id}/check` | LEARNER chủ đơn | "Kiểm tra trạng thái": hỏi đối tác, VNPAY hoặc SePay (khi có `SEPAY_API_TOKEN`) về hóa đơn, không hỏi được → `503 PARTNER_UNAVAILABLE`; với SePay hỏi cả khi hóa đơn đã trả, khoản chuyển thêm vào cùng QR được ghi nhận rồi tự hoàn `DUPLICATE`; hỏi đối tác về các lệnh hoàn đang chờ, trả hóa đơn mới nhất |
| POST | `/api/v1/payments/webhooks/partner` | chữ ký HMAC `X-Partner-Signature` | Kết quả thanh toán và hoàn tiền từ đối tác giả lập. Sai chữ ký → `401 INVALID_SIGNATURE`. Webhook lặp → 200, không ghi thêm |
| POST | `/api/v1/payments/webhooks/sepay` | chữ ký HMAC `X-SePay-Signature`, `X-SePay-Timestamp` | Giao dịch vào tài khoản thử nghiệm → `{"success":true}`. Sai chữ ký hoặc lệch giờ quá 5 phút → `401 INVALID_SIGNATURE`; thiếu trường → `400 INVALID_WEBHOOK` |
| GET | `/api/v1/payments/webhooks/vnpay` | chữ ký HMAC-SHA512 `vnp_SecureHash` | IPN của VNPAY; web cũng gửi tới đây kết quả có chữ ký khi người học từ VNPAY quay về. Luôn HTTP 200 với `{RspCode, Message}`: `00` xong, `01` không có hóa đơn, `02` đã ghi nhận, `04` sai số tiền, `97` sai chữ ký, `99` lỗi khác |
| GET | `/api/v1/payments/admin/receipts/waiting` | ADMIN | Giao dịch chờ xử lý: `reviewReason` = `NO_INVOICE` (không khớp hóa đơn) hoặc `REFUND_FAILED` (đối tác từ chối hoàn). Có `sessionId` khi chỉ phần tiền của một buổi đang chờ |
| POST | `/api/v1/payments/admin/receipts/{id}/refund` | ADMIN | `{note, sessionId?}` → ra lệnh hoàn toàn bộ giao dịch, hoặc phần của buổi `sessionId`. Không tồn tại → `404 RECEIPT_NOT_FOUND`; đã có người xử lý → `409 RECEIPT_NOT_WAITING` |
| GET | `/api/v1/payments/admin/fee` | ADMIN | Phí Lumi cho hóa đơn mới: `percent` và `history[]` (`percent`, `oldPercent`, `changedBy`, `changedAt`) |
| PUT | `/api/v1/payments/admin/fee` | ADMIN | `{percent}` số nguyên 0–100, khác → 400. Chỉ áp dụng cho hóa đơn tạo sau đó |
| GET | `/api/v1/payments/admin/payout-batches` | ADMIN | Các đợt chốt theo tháng: `cutoff` (23:59 ngày 8), `payAt` (00:00 ngày 10), `paidAt`, số dòng, `tutorAmount`, `feeAmount`, `paid` (đối tác đã xác nhận), `failed` (số lệnh lỗi chưa chi lại) |
| GET | `/api/v1/payments/admin/payout-batches/{id}` | ADMIN | `batch`, `payouts[]` (lệnh chi theo gia sư, số tài khoản che, `usd` khi chi qua PayPal), `lines[]` (từng buổi: cách chia tiền, `result` = `PAYOUT\|FEE_ONLY\|LOCKED\|CHANGED\|NO_ACCOUNT`, trống trước ngày chi). Không có → `404 BATCH_NOT_FOUND` |
| POST | `/api/v1/payments/admin/payouts/{id}/retry` | ADMIN | Chi lại một lệnh bị đối tác từ chối: lệnh mới, mã mới, chỉ gồm các buổi còn đủ điều kiện. Lệnh chưa thất bại → `409 PAYOUT_NOT_FAILED`; đã chi lại → `409 NOTHING_TO_PAY` |
| GET | `/api/v1/payments/admin/at-risk` | ADMIN | Khoản đã chi cho gia sư mà buổi đang có vụ việc hoặc chờ xác minh: `{receiptId,sessionId,planId,tutorId,kind,amount,at,caseId}`. Chỉ để theo dõi, chưa có dòng tiền nào |
| GET | `/api/v1/payments/admin/recoveries` | ADMIN | Khoản xử lý riêng với gia sư: `direction` = `FROM_TUTOR` (đã chi rồi phải hoàn) hoặc `TO_TUTOR` (gia sư thắng kháng nghị sau khi học viên đã được hoàn). Số tiền tính lại sau mỗi kết luận; `recovered` là phần đã thu hoặc đã trả. `TO_TUTOR` có `recovered` lớn hơn `amount` nghĩa là Lumi đã trả tay nhiều hơn kết luận mới, gia sư phải hoàn phần chênh. Kèm `entries[]` là các bước admin đã ghi |
| POST | `/api/v1/payments/admin/recoveries/{id}/entries` | ADMIN | `{kind, amount?, note}`. `FROM_TUTOR`: `RECOVERED` (thu được, có thể từng phần) hoặc `HARD_TO_RECOVER` (Lumi chịu phần còn lại). `TO_TUTOR`: `SETTLED` (Lumi đã trả gia sư); khi đã trả quá thì dùng `RECOVERED` hoặc `HARD_TO_RECOVER` cho phần chênh. Sai loại → `400 WRONG_KIND`; vượt số còn lại → `400 TOO_MUCH`; đã xong → `409 RECOVERY_CLOSED`; gia sư đã thắng kháng nghị thì không ghi `RECOVERED` nữa → `409 APPEAL_WON` |
| GET | `/api/v1/payments/admin/summary` | ADMIN | `?from&to` (ngày, gồm cả hai đầu; mặc định từ đầu tháng đến hôm nay) → `period: {received, refunded, paidOut, fee, recovered}` trong khoảng đó, `now: {held, locked, eligible, paying, refunding, review, receivable, loss, waitingReceipts, failedPayouts, openIssues}` tại lúc hỏi. `from` sau `to` → `400 INVALID_RANGE` |
| GET | `/api/v1/payments/admin/transactions` | ADMIN | `?type=PAYMENT\|REFUND\|PAYOUT&from&to&q&learner&tutor&provider&status&page&size` → `{items, page, size, count, amount}`; `count` và `amount` tính trên toàn bộ kết quả lọc. `q` là đúng mã hóa đơn, mã giao dịch hoặc mã kế hoạch; `learner`, `tutor` nhận mã đầy đủ hoặc các ký tự cuối. `size` tối đa 100 |
| GET | `/api/v1/payments/admin/transactions/export` | ADMIN | Cùng tham số lọc như trên, không có `page`, `size` → tệp `.xlsx` (`giao-dich-<type>-<from>-<to>.xlsx`) chứa mọi giao dịch khớp, dòng cuối là `count` và `amount` giống trang. Quá 50.000 dòng → `400 TOO_MANY_ROWS` |
| GET | `/api/v1/payments/admin/charges/{id}` | ADMIN | Một hóa đơn: `charge`, `receipts[]`, `refunds[]` (kèm `account` đã che khi hoàn vào tài khoản học sinh đã khai, `usd` khi hoàn qua PayPal), `sessions[]` (cách chia tiền, trạng thái, vụ việc, đợt chi), `timeline[]` (từng dòng sổ). Không có → `404 CHARGE_NOT_FOUND` |
| GET | `/api/v1/payments/internal/support/charges/{id}` · `/internal/support/charges` · `/internal/support/payouts` | SERVICE | cho care-service: một hóa đơn của tài khoản; hóa đơn theo tài khoản, kế hoạch hoặc mã (không có phần gia sư, phí, lệnh chi); các đợt chi của một gia sư. Mã của người khác không trả gì |
| GET | `/api/v1/payments/admin/reconciliation` | ADMIN | `days[]` 31 ngày gần nhất theo nguồn `PARTNER\|SEPAY\|VNPAY\|LEDGER` (`OK\|MISMATCH\|FAILED\|SKIPPED`), `issues[]` các sai lệch (`MISSING_HERE\|MISSING_THERE\|AMOUNT\|STATUS\|BALANCE`), đang mở xếp trước |
| POST | `/api/v1/payments/admin/reconciliation/run` | ADMIN | `{day}` → đối soát lại một ngày đã kết thúc. Ngày chưa hết → `400 DAY_NOT_OVER` |
| POST | `/api/v1/payments/admin/reconciliation/issues/{id}/resolve` | ADMIN | `{note}` → đóng một sai lệch đã xử lý ngoài hệ thống, lưu người đóng. Đã đóng → `409 ISSUE_CLOSED` |
| GET | `/api/v1/payments/learner/refund-account` | LEARNER | Nơi nhận tiền hoàn của chính mình: `{paypal, account}`. `paypal`: có lưu được tài khoản PayPal không; `account` là `{bankCode, accountNo, holder, updatedAt}` với `accountNo` đã che, `null` thì hoàn theo giao dịch gốc |
| PUT | `/api/v1/payments/learner/refund-account` | LEARNER | `{bankCode, accountNo, holder}`, kiểm tra như tài khoản nhận tiền của gia sư: `409 ACCOUNT_REJECTED`, `409 PAYPAL_UNAVAILABLE`. Áp dụng cho lệnh hoàn tạo sau đó, có thông báo mỗi lần đổi |
| DELETE | `/api/v1/payments/learner/refund-account` | LEARNER | Gỡ tài khoản, hoàn lại theo giao dịch gốc |
| GET | `/api/v1/payments/tutor/income` | TUTOR | Thu nhập của chính gia sư: `account` (số tài khoản che), `paypal` (có nhận qua PayPal được không), `totals` theo trạng thái, `nextCutoff`, `nextPayday`, `funds[]` (từng buổi: `plannedAt` giờ học lúc trả tiền, giá, % phí, phần gia sư, trạng thái, vụ việc), `payouts[]` (`usd` khi chi qua PayPal) |
| PUT | `/api/v1/payments/tutor/payout-account` | TUTOR | `{bankCode, accountNo, holder}` → đối tác xác minh rồi mới lưu. Không xác minh được → `409 ACCOUNT_REJECTED`, tài khoản cũ giữ nguyên. `bankCode = PAYPAL` thì `accountNo` là email PayPal, lưu không cần xác minh; chưa cấu hình PayPal → `409 PAYPAL_UNAVAILABLE`; lẫn email với số tài khoản → `400 INVALID_ACCOUNT` |
| POST | `/api/v1/payments/internal/shared-accounts` | SERVICE | `{ids}` → các nhóm id nhận tiền về cùng một tài khoản, không trả số tài khoản (P13) |
| GET | `/api/v1/payments/internal/rank-prices` | SERVICE | `[{rank,mode,perSession}]`: học phí một buổi 120 phút theo Hạng × hình thức (P15). Dùng cho gợi ý gia sư |

Tiền đến muộn, sai số tiền, trả trùng hoặc kế hoạch không chốt được đều tự hoàn. Cho service khác: `GET /api/v1/bookings/internal/plans/{id}/payment-quote` (role SERVICE) trả kế hoạch, phiên bản và các buổi đang giữ cho payment; `GET /api/v1/bookings/internal/slot-changes/{id}/payment-quote` trả lần đổi lịch chờ đóng thêm và phần chênh từng buổi; `GET /api/v1/payments/internal/plans/{planId}/mode-prices?mode=` trả cho booking `[{sessionId, paid, price}]`: số đã trả và giá theo hình thức mới của từng buổi còn giữ tiền. Sự kiện đổi hình thức: payment phát `TopUpPaid {chargeId, changeId, planId, kind, amount}`, booking trả lời `PlanConfirmed`/`PlanConfirmFailed` như hóa đơn kế hoạch; booking phát `PriceDropped {planId, changeId, items[{sessionId, amount}]}`, payment hoàn phần chênh, lấy từ khoản đóng thêm trước (lý do hoàn `PRICE_DROP`). `POST /api/v1/payments/internal/demo/clock/prepare` (role SERVICE, profile `demo`): identity gọi trước khi tua; còn hóa đơn SePay hoặc VNPAY đang chờ → `409 SEPAY_PENDING`.

## Assessment

Khảo thí mức 2 (P16). Kỳ học, hai bên và chuỗi gia hạn đọc từ booking (`/internal/plans/{id}/summary`, `/chain`). Đề nháp của người khác trả `404`, không trả `403`. CSKH (`SUPPORT`) không đọc được bài làm, điểm và bảng điểm.

Sự kiện topic Kafka `assessment.events`, ghi qua `outbox` trong transaction của thay đổi: `EXAM_ASSIGNED {examId,planId,learnerId,tutorId,kind,title,openAt?,dueAt?}`, `EXAM_CANCELLED {examId,planId,learnerId,tutorId,kind,title}`, `EXAM_SUBMITTED` thêm `{submitKind: LEARNER\|AUTO,needsGrading}`, `EXAM_GRADED {examId,planId,learnerId,tutorId,kind,title}` khi gia sư trả bài, `EXAM_SCORE_CHANGED`, `EXAM_REVIEW_KEPT` (báo học sinh) và `EXAM_REVIEW_ASKED` (báo gia sư) cùng dạng đó, `REPORT_PUBLISHED {reportId,planId,learnerId,tutorId,title}`. notification-service đọc và tạo thông báo cho học sinh hoặc gia sư. Sự kiện và thông báo không chứa điểm, số câu đúng, đáp án hay nhận xét: có thể tới nơi trước khi người nhận được xem.

**Dạng câu.** Mỗi câu có `type` và `body`:

- `type`: `MULTIPLE_CHOICE` (một đáp án), `MULTI_SELECT` (nhiều đáp án), `TRUE_FALSE` (mỗi phương án là một ý đúng hoặc sai), `SHORT_ANSWER` (trả lời ngắn), `ESSAY` (tự luận, gia sư chấm). Mọi môn dùng được mọi dạng.
- `body`: `{format,options:[{id,text}],correct,rule,accepted,fixedOrder,rubric,paper}`. `id` của phương án là chữ cái cố định `A`–`Z`, tối đa 10 phương án. `rule`: `ALL_OR_NOTHING` (mặc định) hoặc `PARTIAL` cho nhiều đáp án; `STEPS` (mặc định, đúng 1, 2, 3, 4 ý được 10%, 25%, 50%, 100%) hoặc `EQUAL` cho đúng/sai. `accepted:[{kind: NUMBER\|TEXT,value,tolerance,matchCase,spaces: COLLAPSE\|IGNORE\|KEEP}]` là các câu trả lời ngắn được tính đúng. `rubric:[{id,name,points}]` là các ý chấm của bài tự luận. Sai → `400 INVALID_BODY`.
- Câu trả lời là một chuỗi, tối đa 200 ký tự: `B`, `AC`, `A1B0C1D0` (ý chưa trả lời thì vắng mặt), hoặc chữ học sinh gõ. Học sinh gửi và nhận chữ cái theo thứ tự đang thấy. Sai dạng → `400 INVALID_ANSWER`.
- Câu "cổ điển" là một đáp án với bốn phương án `A`–`D` bằng chữ thường. Bài tập về nhà và AI chỉ nhận câu này: bài tập dùng câu khác → `400 QUESTION_NOT_USABLE`, AI → `TYPE_NOT_FOR_AI`.

**Chữ có định dạng.** `format: PLAIN` là chữ và công thức giữa hai dấu `$`. `format: RICH` có thêm `**đậm**`, `*nghiêng*`, `__gạch chân__`, danh sách `- ` và `1. `, bảng `| a | b |` với dòng `| --- | --- |`, biểu đồ trong khối ` ```chart bar\|line\|pie `, và ảnh `![mô tả](file:<id>)`. Ảnh là tệp đã tải lên kho của gia sư. Ai đọc được câu thì đọc được ảnh của câu; không bao giờ thành HTML.

**Phần thi và ngữ liệu.** Đề có `layout {sections:[{id,title,instructions,points,shuffle}],stimuli:[{id,sectionId,format,content}]}`. `points` của phần chia đều cho các câu không có điểm riêng; để trống thì câu nào cũng phải có điểm riêng. Tổng điểm của đề tối đa 100, kết quả luôn quy về thang 10. Ngữ liệu là đoạn dùng chung cho các câu đứng liền nhau.

**Khi nào học sinh thấy gì.** Điểm, đáp án và lời giải có mốc riêng: `attempt.scoreOpen`, `exam.answersOpen`, `exam.explanationsOpen`. Mọi đường đọc (kết quả, bảng điểm, so sánh, báo cáo, tự luyện, AI giải thích) dùng chung các mốc này. Gia sư của bài và ADMIN thấy hết sau khi nộp.

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/v1/assessments/topics?subject&level&grade` | đã đăng nhập | chủ đề đang dùng, kèm `questionCount` (số câu đã duyệt trong ngân hàng chung); chủ đề không ghi lớp hợp với mọi lớp |
| GET, POST | `/api/v1/assessments/admin/topics` | ADMIN | GET `?subject&level` gồm cả chủ đề đã ẩn. POST `{subjectCode,levelCode,grade?,name}`; trùng tên (không phân biệt hoa thường, khoảng trắng) → `409 TOPIC_EXISTS` |
| PATCH | `/api/v1/assessments/admin/topics/{id}` | ADMIN | `{name?,status?: ACTIVE\|HIDDEN}`; đổi tên thì tên hiển thị của câu hỏi đổi theo; chủ đề đã gộp → `409 TOPIC_MERGED` |
| POST | `/api/v1/assessments/admin/topics/{id}/merge` | ADMIN | `{intoId}`: chuyển câu hỏi sang chủ đề đích cùng môn và cấp, câu hỏi lấy lớp của chủ đề đích, không hoàn tác được; bài đã làm giữ tên cũ |
| POST | `/api/v1/assessments/admin/questions` | ADMIN | `{subjectCode,levelCode,topicId,difficulty 1-3,content,options[4],correct A-D,explanation?,source?}` → câu APPROVED; chủ đề sai môn hoặc cấp → `400 INVALID_TOPIC` |
| POST | `/api/v1/assessments/admin/questions/import` | ADMIN | `{csv}` cột `subject,level,topic,difficulty,content,a,b,c,d,correct,explanation,source`, tối đa 1000 dòng; `topic` là tên trong danh mục (tên đã gộp tính vào chủ đề đích), tên lạ hoặc tên có ở nhiều lớp là lỗi dòng; lỗi bất kỳ dòng nào → `400 INVALID_CSV` (`details` = `[{line,message}]`), không nhập dòng nào |
| GET | `/api/v1/assessments/admin/questions?status&subject&level` | ADMIN | |
| POST | `/api/v1/assessments/admin/questions/{id}/approve` · `/reject` | ADMIN | reject cần `{note}` |
| POST | `/api/v1/assessments/questions` | TUTOR | câu riêng của gia sư, cùng nội dung như trên (luôn là câu cổ điển); dùng được ngay nhưng chỉ trong bài của gia sư đó |
| GET | `/api/v1/assessments/questions/mine` | TUTOR | `{items,page,size,total}`. Lọc: `folderId` (mã thư mục hoặc `top`), `tag`, `subject`, `level`, `grade`, `topicId`, `difficulty`, `starred`, `trash`, `q`, `page`, `size` (≤50). Mỗi câu kèm `version`, `exams` (số bài đã giao), `attempts`, `right` |
| GET | `/api/v1/assessments/questions/bank?subject&level&topicId&difficulty&q&classic&page&size` | TUTOR | câu đã duyệt của ngân hàng chung và câu riêng của mình, mọi dạng; `classic=true` chỉ trả câu dùng được cho bài tập về nhà; `{items,page,size,total}` |
| GET, POST | `/api/v1/assessments/drafts` | TUTOR | GET `?status=ACTIVE\|ARCHIVED&page&size` và các bộ lọc như `questions/mine`, chỉ đề của mình, mỗi dòng có `revision` để lưu trữ ngay từ danh sách. POST tạo đề trống `{planId}` hoặc `{subjectCode,levelCode}` (thêm `title?,kind?,grade?`), hoặc bản sao `{fromDraftId}`, `{fromExamId}` → `{draft,questions}` |
| GET, PATCH | `/api/v1/assessments/drafts/{id}` | TUTOR của đề | PATCH `{revision,title?,kind?,grade?,instructions?,durationMinutes?,planId?,config?,status?}`; môn và cấp không đổi được. Lệch `revision` → `409 DRAFT_CHANGED` (`details.revision`); đề đã lưu trữ chỉ nhận `status: ACTIVE`, còn lại `409 DRAFT_ARCHIVED` |
| POST | `/api/v1/assessments/drafts/{id}/questions` | TUTOR của đề | `{question,position?,sectionId?,stimulusId?,sourceQuestionId?}` thêm một câu (được để trống; `sourceQuestionId` giữ liên kết với câu ngân hàng khi hoàn tác một lần xóa), hoặc `{fromQuestionIds}` chép câu từ ngân hàng, đề và bài của mình cùng môn, cấp. Quá 50 câu → `409 DRAFT_FULL`. `question` nhận `type` và `body`, hoặc dạng ngắn `options[4],correct` cho câu cổ điển; `maxPoints` (0,01–100, tối đa 2 chữ số thập phân) là điểm riêng, bỏ trống thì chia đều. Phần hoặc ngữ liệu không có trong đề → `400 INVALID_LAYOUT` |
| PATCH | `/api/v1/assessments/drafts/{id}/questions/{qid}` | TUTOR của đề | `{version, ...}` chỉ các trường thay đổi: `topicId,difficulty,content,body,options[4],correct,explanation,maxPoints,reviewed,pinned,resolved` → `{question,revision}`. `null` nghĩa là không gửi; muốn bỏ trống chủ đề hoặc đáp án thì gửi `clear: [TOPIC, CORRECT]`. Lệch `version` → `409 QUESTION_CHANGED`, `details` là câu hiện tại; gửi lại đúng nội dung đã lưu thì thành công. `clear: [POINTS]` bỏ điểm riêng. Đổi `type` phải gửi kèm `body`. `pinned`: câu không bị đảo chỗ. `resolved`: các `problems` của câu nhập từ tệp mà gia sư đã xem; chọn đáp án thì các vấn đề về đáp án tự hết. Còn vấn đề mà gửi `reviewed: true` → `409 HAS_PROBLEMS` |
| POST | `/api/v1/assessments/drafts/{id}/questions/{qid}/suggest-to-bank` | TUTOR của đề | `201 {questionId}`: gửi bản sao vào ngân hàng chung, trạng thái `PENDING`, admin duyệt ở `/admin/questions`. Câu còn lỗi, chưa đọc hoặc là câu mẫu → `422 QUESTION_NOT_READY`; đã có hoặc đang chờ → `409 ALREADY_IN_BANK`. Bài tự luận → `422 QUESTION_NOT_READY`. Ảnh và ngữ liệu đi theo bản sao |
| POST | `/api/v1/assessments/drafts/{id}/questions/bulk` | TUTOR của đề | `{revision,action: DELETE\|DUPLICATE\|LOCK\|UNLOCK\|SET_DIFFICULTY\|SET_TOPIC\|SET_POINTS\|MARK_READ,ids,value?}`. `SET_POINTS` không có `value` là bỏ điểm riêng; `MARK_READ` ghi nhận gia sư đã đọc các câu được chọn; có câu còn `problems` → `409 HAS_PROBLEMS`, không câu nào đổi. Khóa chỉ chặn AI, gia sư vẫn sửa được. `value` sai → `400 INVALID_VALUE` |
| POST | `/api/v1/assessments/drafts/{id}/questions/{qid}/split` | TUTOR của đề | `{revision,blockId}`: câu nhập từ tệp tách làm hai, câu sau bắt đầu ở khối nguồn `blockId`. Cả hai được đọc lại từ tệp nên phần sửa tay trong câu cũ mất; bản trước nằm trong phiên bản `BEFORE_IMPORT`. Trả về lượt nhập. Câu không từ tệp → `409 NO_SOURCE` |
| POST | `/api/v1/assessments/drafts/{id}/questions/{qid}/merge` | TUTOR của đề | `{revision}`: gộp với câu đứng ngay sau trong cùng phần, cũng đọc lại từ tệp |
| POST | `/api/v1/assessments/imports` | TUTOR | `{clientRequestId,fileIds,kind: DOCX\|PAGES,subject,level,topicId?,blocks?}` → lượt nhập và một đề nháp mới. Tệp phải là của người gọi. `DOCX`: đúng một tệp, máy chủ đọc. `PAGES`: PDF hoặc ảnh, trình duyệt đọc rồi gửi `blocks`. Gửi lại cùng `clientRequestId` nhận lượt cũ. Tệp gốc bị khóa: không gắn được vào câu hỏi (`409 SOURCE_FILE`) |
| GET | `/api/v1/assessments/imports?draftId` | TUTOR | `[{id}]`: lượt nhập đã tạo ra đề này, hoặc rỗng |
| GET | `/api/v1/assessments/imports/{id}` | TUTOR của lượt nhập | `{draftId,kind,files,shared,read:{no,status: READING\|READY\|FAILED,waiting,errorCode,message},appliedNo,pending,blocks,questions,leftovers,keyTable,missing}`. `missing`: số câu bị bỏ trống giữa hai câu của một phần, như đọc được câu 4 rồi câu 6; rỗng khi gia sư đã tách hoặc thêm đủ câu. Mỗi lúc máy chủ đọc hai tệp; quá 5 phút → `FAILED`. `pending`: lần đọc mới chờ gia sư chọn thay đổi. `shared`: học sinh đang mở được chính tệp đó |
| POST | `/api/v1/assessments/imports/{id}/retry` | TUTOR của lượt nhập | `{blocks?}` đọc lại tệp thành lần đọc mới. Đề chưa ai sửa thì nhận luôn, không thì `pending` |
| GET | `/api/v1/assessments/imports/{id}/changes` | TUTOR của lượt nhập | `{readNo,revision,items:[{key,change: ADDED\|CHANGED\|REMOVED\|DELETED,edited,chosen,position,before,after}]}`; `chosen` là lựa chọn mặc định: câu đã sửa hoặc đã xóa giữ như gia sư để |
| POST | `/api/v1/assessments/imports/{id}/apply` | TUTOR của lượt nhập | `{revision,readNo,accept: [key]}`; có lần đọc mới hơn → `409 READ_OUTDATED`. Lưu phiên bản `BEFORE_IMPORT` trước |
| POST | `/api/v1/assessments/imports/{id}/confirm-emphasis` | TUTOR của lượt nhập | `{revision,questionIds}`: nhận đáp án gợi ý từ chữ đậm, gạch chân, tô màu. Câu còn vấn đề khác → `409 HAS_PROBLEMS`, không câu nào đổi |
| POST | `/api/v1/assessments/imports/{id}/keys` | TUTOR của lượt nhập | `{revision,offset?,map?}`: ghép lại bảng đáp án. `offset`: số trong bảng lớn hơn số câu bao nhiêu; `map`: thứ tự trong bảng (từ 0) → `refs` của câu. Chỗ trong bảng hoặc câu không có → `400 INVALID_KEY_MAPPING`. Đáp án gia sư đã chọn không đổi |
| PUT | `/api/v1/assessments/drafts/{id}/order` | TUTOR của đề | `{revision,items:[{id,sectionId,stimulusId}]}`, hoặc `{revision,questionIds}` khi câu nào cũng ở nguyên phần của nó; phải đủ và đúng tập câu. Các câu chung một ngữ liệu phải đứng liền nhau → `400 STIMULUS_SPLIT` |
| PUT | `/api/v1/assessments/drafts/{id}/layout` | TUTOR của đề | `{revision,sections: 1–20,stimuli: ≤50}`: mọi phần và ngữ liệu, `id` là UUID do trình duyệt tạo. Câu của phần bị bỏ chuyển sang phần đầu, câu của ngữ liệu bị bỏ thành câu riêng |
| POST | `/api/v1/assessments/drafts/{id}/copy` | TUTOR của đề | `201`, bản sao trong cùng thư mục |
| DELETE | `/api/v1/assessments/drafts/{id}` | TUTOR của đề | `204`, vào thùng rác 30 ngày; sửa hoặc giao đề trong thùng rác → `409 DRAFT_IN_TRASH` |
| POST | `/api/v1/assessments/drafts/{id}/restore` | TUTOR của đề | lấy lại từ thùng rác |
| POST | `/api/v1/assessments/drafts/{id}/purge` | TUTOR của đề | `204`, xóa hẳn; chưa ở thùng rác → `409 NOT_IN_TRASH`. Bài đã giao giữ nguyên |
| GET | `/api/v1/assessments/drafts/{id}/uses` | TUTOR của đề | `[{examId,title,planId,learnerId,versionNo,assignedAt}]`: các bài đã giao từ đề |
| POST | `/api/v1/assessments/drafts/{id}/fill` | TUTOR của đề | `{revision,folderId?,tag?,cells:[{topicId,difficulty,count}]}`: lấy câu ngẫu nhiên từ bộ câu; không có `folderId`, `tag` thì lấy từ ngân hàng chung và mọi câu riêng. Thiếu câu → `409 NOT_ENOUGH_QUESTIONS`, `details` là từng ô `{topicId,difficulty,wanted,available}`, không thêm câu nào |
| PATCH | `/api/v1/assessments/questions/{id}` | TUTOR sở hữu câu | Chỉ gửi trường đổi. `folderId`, `tags`, `starred` không cần `version`; đổi nội dung phải có `version`, lệch → `409 QUESTION_CHANGED`. Câu chưa xong → `422 QUESTION_NOT_READY`. Bản trước được giữ lại |
| DELETE | `/api/v1/assessments/questions/{id}` | TUTOR sở hữu câu | `204`, vào thùng rác 30 ngày |
| POST | `/api/v1/assessments/questions/{id}/copy` | TUTOR sở hữu câu | `201`, bản sao |
| POST | `/api/v1/assessments/questions/{id}/restore` | TUTOR sở hữu câu | lấy lại từ thùng rác |
| POST | `/api/v1/assessments/questions/{id}/purge` | TUTOR sở hữu câu | `204`, xóa hẳn |
| GET | `/api/v1/assessments/questions/{id}/versions` | TUTOR sở hữu câu | `[{no,createdAt,question}]`, tối đa 30 bản |
| POST | `/api/v1/assessments/questions/{id}/versions/{no}/restore` | TUTOR sở hữu câu | `{version}` |
| GET | `/api/v1/assessments/questions/{id}/uses` | TUTOR sở hữu câu | `[{examId,title,planId,learnerId,assignedAt}]` |
| POST | `/api/v1/assessments/questions/from-draft` | TUTOR của đề | `{draftId,questionIds,decisions?: {questionId: KEEP_OLD\|KEEP_BOTH\|REPLACE},folderId?,tags?}` → `{saved,similar}`. Còn câu trùng chưa chọn → `409 DUPLICATES`, không lưu câu nào. Câu trên trang đề chưa khoanh vùng → `409 REGION_MISSING` |
| PUT | `/api/v1/assessments/drafts/{id}/paper` | TUTOR của đề | `{revision,pages: ≤30 [{fileId,replaces?}]}`: các trang của đề làm trên trang đề, theo thứ tự; danh sách trống đưa đề về dạng thường. Trang là ảnh JPG, PNG của chính gia sư; `replaces` là tệp cũ khi trang được vẽ lại. Câu đi theo trang của nó; trang vẽ lại thì ảnh riêng của các câu trên trang bị bỏ. Đề đã có câu soạn hoặc nhập từ tệp → `409 PAPER_NEEDS_EMPTY`; bỏ trang còn câu → `409 PAGE_IN_USE`; tệp gốc của một lần nhập đề → `409 SOURCE_FILE`; cùng tệp hai lần → `400 FILE_TWICE`. Đổi trang thì phải xác nhận lại |
| POST | `/api/v1/assessments/drafts/{id}/paper/check` | TUTOR của đề | `{revision}`: gia sư đã xem bản học sinh nhận. Chưa có thì `validation` báo lỗi `PAPER_NOT_CHECKED` và không giao được |
| POST | `/api/v1/assessments/drafts/{id}/answer-sheet` | TUTOR của đề | `{revision,rows: 1–10 [{title?,type,count: 1–50,options?: 1–10,points,page,first?,topicId?}]}`: mỗi dòng thêm một phần của phiếu trả lời. `points` là điểm mỗi câu, `page` đếm từ 1, `first` là số câu in trên trang. Đề không có trang → `409 NO_PAPER`; trang hoặc số câu sai → `400 INVALID_PLACE` |
| PUT | `/api/v1/assessments/drafts/{id}/questions/{qid}/region` | TUTOR của đề | `{revision,fileId,box}` → `{question,revision}`: ảnh riêng của câu cắt từ trang, `box` là `[x,y,rộng,cao]` theo phần của trang (0–1); `fileId: null` bỏ ảnh. Câu chưa có ảnh vẫn làm và chấm được nhưng không chép sang đề khác được (`409 REGION_MISSING`) |
| POST | `/api/v1/assessments/drafts/{id}/pick-from-bank` | TUTOR của đề | `{count,topicIds?}`: bốc ngẫu nhiên dễ/vừa/khó 30/50/20, bỏ câu đã có trong đề; thiếu → `409 NOT_ENOUGH_QUESTIONS` |
| GET | `/api/v1/assessments/drafts/{id}/validation?shuffle` | TUTOR của đề | `{ready,issues:[{questionId,position,level: ERROR\|WARNING,code,message}],parts}`; `shuffle=true` thì câu nhắc chữ cái phương án là lỗi. `parts` là số câu và điểm theo phần và dạng. Mã mới: `SECTION_POINTS`, `SECTION_EMPTY`, `POINTS_MISSING`, `ACCEPTED_MISSING`, `STEPS_NEEDS_FOUR`, `PARTIAL_NEEDS_WRONG`, `RUBRIC_SUM`, `STIMULUS_EMPTY`, `IMAGE_BROKEN`, `ALT_MISSING`, `UNRESOLVED`, `CONTENT_TOO_LONG`. Đề làm trên trang đề: lỗi `PAPER_NOT_CHECKED`, cảnh báo `REGION_MISSING` và `SOURCE_SHARED` (tệp gốc cũng đang chia sẻ qua học liệu) |
| GET | `/api/v1/assessments/drafts/{id}/export?kind=STUDENT\|KEY` | TUTOR của đề | `{title,durationMinutes,instructions,sections,stimuli,questions:[{position,sectionId,stimulusId,type,format,maxPoints,content,options,numeric,paper?,key?}],pages,code?,codes}`. `key: {correct,accepted,rubric,explanation}` chỉ có khi `kind=KEY`; bản `STUDENT` không có trường nào của nó. Trình duyệt dựng tệp Word và bản in |
| GET, POST | `/api/v1/assessments/drafts/{id}/versions` | TUTOR của đề | POST `{note?}`; giữ 30 bản gần nhất, bản đã giao không bị xóa |
| POST | `/api/v1/assessments/drafts/{id}/versions/{no}/restore` | TUTOR của đề | `{revision}`; tự lưu bản hiện tại trước, giữ nguyên ID câu |
| POST | `/api/v1/assessments/drafts/{id}/ai-plan` | TUTOR của đề | `{message? ≤1000,fromResults?}` câu tự do → `{operationId,durationMinutes,config,simulated,basis:[{topicId,topic,percent,trend,weak}]}`. `fromResults: true` (đề đã gắn kỳ): gợi ý đề tiếp theo từ tối đa 6 bài đã nộp gần nhất của chuỗi kỳ, lúc này `message` được để trống; `basis` là số liệu đã dùng, `weak` khi đúng dưới 60%. Chưa có chủ đề nào đủ 4 câu trong một bài → `409 NOT_ENOUGH_DATA`; trường `null` hoặc `topics` rỗng là câu không nói tới. Không đổi đề. Gửi kèm `operationId` khi tạo câu hỏi thì cả hai bước chỉ tính một lượt AI. Lỗi của AI trả thẳng: `403 AI_CONSENT_REQUIRED`, `409 NO_TOPICS`, `422 OUT_OF_SCOPE`, `429 DAILY_LIMIT` (`details.resetAt`), `503 AI_DISABLED\|FEATURE_DISABLED\|AI_UNAVAILABLE\|AI_BAD_FORMAT` |
| POST | `/api/v1/assessments/drafts/{id}/ai-intent` | TUTOR của đề | `{message ≤1000,questionIds?}` → `{operationId\|null,action,questionIds,simulated}`: câu tự do muốn làm gì, với câu nào. Không đổi đề, gia sư xác nhận rồi web mới tạo tác vụ. Có `questionIds` thì giữ nguyên danh sách đó. Lỗi như `ai-plan`; đề trống → `400 EMPTY_DRAFT` |
| POST | `/api/v1/assessments/drafts/{id}/ai-tasks` | TUTOR của đề | `{clientRequestId,action,operationId?,missingOf?,questionIds?,instruction?}` → `202 {taskId}`, chạy nền. Gửi lại cùng `clientRequestId` nhận cùng tác vụ; đề đang có tác vụ khác → `409 TASK_RUNNING`. `action: GENERATE` tạo câu theo `config` đã lưu trong đề, `missingOf` là tác vụ trước còn thiếu câu; thiếu số câu hoặc chủ đề → `400 CONFIG_INCOMPLETE`. Các `action` khác sửa câu đang có, xem bảng cuối mục này |
| GET | `/api/v1/assessments/drafts/{id}/ai-tasks` | TUTOR của đề | `{task\|null,review\|null,proposals}`: tác vụ gần nhất, lần rà soát gần nhất có kết quả và mọi đề xuất đang chờ; web hỏi lại mỗi 2 giây khi tác vụ còn chạy |
| GET | `/api/v1/assessments/ai-tasks/{id}` | TUTOR tạo tác vụ | `{task,proposals}`. `task.status`: `RUNNING`, `SUCCEEDED`, `PARTIAL` (thiếu câu, xem `result.missing`; câu AI để nguyên hoặc chưa đọc được, xem `result.untouched`), `FAILED` (`errorCode`,`message`; quá 5 phút là `AI_TIMEOUT`, kể cả khi AI trả lời ngay sau mốc đó: câu trả lời bị bỏ, không có câu hay đề xuất nào), `CANCELLED`. Lỗi của AI nằm ở đây vì lời gọi đã nhận `202`. Đề trống nhận câu hỏi ngay, chưa đánh dấu đã xem; đề đã có câu thì các câu mới là đề xuất chờ duyệt |
| POST | `/api/v1/assessments/ai-tasks/{id}/cancel` | TUTOR tạo tác vụ | bỏ kết quả sắp về, yêu cầu đã gửi cho AI vẫn tính một lượt; tác vụ đã xong thì giữ nguyên |
| POST | `/api/v1/assessments/ai-tasks/{id}/proposals/decide` | TUTOR tạo tác vụ | `{accept?:[id],reject?:[id],overwrite?}` → `{draft,questions,results:[{id,status}]}`. Chấp nhận đúng một câu thì câu đó tính là đã xem; từ hai câu thì phải xem từng câu. Mục đã quyết định giữ nguyên kết quả. Câu đang khóa thì đề xuất vẫn `PENDING`. Câu đã đổi từ lúc nhờ AI thì đề xuất là `STALE` và không được áp dụng, trừ khi `overwrite: {questionId: version}` có đúng `version` hiện tại của câu, tức là gia sư đã thấy bản sắp mất: lúc đó cả câu thành bản của AI. Câu không còn là câu cổ điển thì vẫn `STALE`, không ghi đè được. Chấp nhận từ hai câu hoặc ghi đè thì lưu phiên bản `BEFORE_AI` trước. `404 PROPOSAL_NOT_FOUND`, `409 DRAFT_FULL` (không mục nào được áp dụng) |
| POST | `/api/v1/assessments/drafts/{id}/assign` | TUTOR của đề | `{clientRequestId,planId,revision,shuffleOptions,openAt?,dueAt?,answerPolicy?,scorePolicy?,explanationPolicy?: AFTER_SUBMIT\|AFTER_DUE\|WHEN_RELEASED,maxAttempts? 1–10,retakeBelow?,retakeWaitMinutes?,officialRule?: BEST\|LATEST\|FIRST,variants? 0–4,watch?,acceptMock?}` → `{examId}`. Bỏ trống thì một lượt, không mã đề, mở ngay khi làm xong; `explanationPolicy` trống thì theo `answerPolicy`. `AFTER_DUE` cần `dueAt` (`400 DUE_MISSING`); `retakeBelow` cần điểm mở ngay (`400 SCORE_HIDDEN`), vì được thi lại hay không đã nói lên điểm. Số lượt, điều kiện thi lại và cách lấy điểm không sửa được sau khi giao. `clientRequestId` là UUID do trình duyệt tạo cho mỗi lần giao; gửi lại cùng mã và cùng nội dung thì nhận lại đúng bài đã giao, không tạo bài thứ hai; việc này được xét trước mọi điều kiện khác, nên vẫn đúng khi đã qua hạn nộp, kỳ đã đóng hoặc đề đã sửa. Cùng mã nhưng khác đề, kỳ, `revision` hoặc thiết lập → `409 REQUEST_ID_REUSED`. Đề còn câu có chữ `[Mock]` (cảnh báo `MOCK`) thì phải gửi `acceptMock: true`, không thì `409 MOCK_QUESTIONS`. Không có `openAt` thì mở ngay; `dueAt` phải sau `openAt` và sau hiện tại (`400 INVALID_WINDOW`). Đề phải hết lỗi (`400 DRAFT_INVALID`, `details` = các `issues` mức ERROR), đúng môn và cấp của kỳ (`400 PLAN_MISMATCH`), kỳ CONFIRMED, riêng bài FINAL cho cả kỳ đã đóng (`409 PLAN_NOT_ACTIVE`), đúng `revision` (`409 DRAFT_CHANGED`). Bài nhận bản chụp câu hỏi và các ngữ liệu có câu dùng tới, sửa đề sau đó không đổi bài; báo học sinh. Đề làm trên trang đề không đảo được: `shuffleOptions: true` → `400 PAPER_FIXED` |
| GET | `/api/v1/assessments/exams?planId=` | 2 bên, ADMIN | `[{exam,attempt,state,official,used,grading,right}]`. `attempt` là lượt đang làm, không có thì lượt mới nhất; `state` nói về lượt đó. `official` là lượt tính điểm chính thức, trống khi chưa có hoặc điểm chưa mở cho người đọc; `used` số lượt đã dùng; `grading` có lượt chờ chấm; `right: {kind: NOT_OPEN\|FIRST\|CONTINUE\|AGAIN\|WAIT\|WAIT_GRADING\|NONE, at, left}` là quyền làm tiếp của học sinh. `attempt.waiting` phân biệt "chờ chấm" với "điểm chưa mở". `state`: `SCHEDULED` (chưa tới giờ mở), `OPEN`, `IN_PROGRESS`, `SUBMITTED`, `MISSED` (quá hạn, chưa làm), `CANCELLED`. `GRADING`: đã nộp, còn bài viết chờ gia sư chấm, chưa có `attempt.score` |
| GET | `/api/v1/assessments/exams/me` | LEARNER | mọi bài được giao cho mình, mọi kỳ, mới nhất trước |
| GET | `/api/v1/assessments/exams/{id}` | 2 bên, ADMIN | như một dòng ở trên, thêm `parts`; `parts` là số câu và điểm theo phần và dạng. Người khác → `404 EXAM_NOT_FOUND` |
| PATCH | `/api/v1/assessments/exams/{id}` | TUTOR của bài | `{dueAt?,answersReleased?,tutorComment? ≤2000}`, bỏ trống trường nào thì giữ nguyên. Dời `dueAt` của bài `MISSED` là mở lại bài; học sinh đã bắt đầu → `409 ALREADY_STARTED`; bài nhiều lượt thì chỉ dời muộn hơn được, và không được sau khi bài kết thúc hoặc đáp án từng mở (`409 EXAM_ENDED`). `answersReleased` (đường cũ, nay dùng `/release`) mở hoặc đóng đáp án và lời giải của mọi bài; đóng lại thì câu đó cũng biến khỏi tự luyện của học sinh. Mở khi học sinh đang làm → `409 ATTEMPT_OPEN` |
| POST | `/api/v1/assessments/exams/{id}/cancel` | TUTOR của bài | thu hồi bài chưa ai làm, báo học sinh; đã bắt đầu → `409 ALREADY_STARTED` |
| POST | `/api/v1/assessments/exams/{id}/start` | LEARNER của bài | `{no?}`: lượt muốn bắt đầu. Tạo hoặc tiếp tục lượt làm trên mọi thiết bị. Từ lượt 2 phải gửi đúng `no`, không thì `409 ALREADY_SUBMITTED`, để trang chỉ muốn làm tiếp không dùng mất lượt sau; chưa được thi lại → `409 RETAKE_WAIT` → `{attemptId,no,variantCode,examId,deadlineAt,now,pages,sections,stimuli,items:[{position,sectionId,stimulusId,topic,type,format,maxPoints,rule,numeric,content,options,chosen,text,version,answerId,files,filesVersion}]}`; `now` là giờ máy chủ, `deadlineAt` = sớm hơn giữa lúc bắt đầu + thời lượng và `dueAt`. Đáp án đã đảo thứ tự, không lộ đáp án đúng; câu hỏi lấy từ bản chụp của bài. Chưa mở → `409 EXAM_NOT_OPEN`; quá hạn hoặc đã thu hồi → `409 EXAM_CLOSED`; đã nộp → `409 ALREADY_SUBMITTED`; hết giờ → `409 TIME_OVER`. `numeric`: câu trả lời ngắn cần một con số. Bài tự luận có `text`, `options` rỗng. Đề làm trên trang đề: `pages` là mã các ảnh trang, mỗi câu có `paper: {page,no,box}` (trang, số in trên trang, vùng của câu); bài thường thì `pages` rỗng, `paper` là `null` |
| PUT | `/api/v1/assessments/exams/{id}/attempts/{attemptId}/answers` | LEARNER của bài | (đường cũ `/exams/{id}/answers` còn nhận từ trang mở trước nâng cấp) `{answers:[{position,choice\|null,version,answerId?}]}`, chỉ gửi câu vừa đổi → `{saved:[{position,version}],conflicts:[{position,choice,version,answerId}]}`. `answerId` (tối đa 40 ký tự) do trình duyệt tạo mới cho mỗi lần chọn; `answerId` trong `conflicts` là của đáp án máy chủ đang giữ, trùng mã mình đã gửi thì đó là đáp án trước của chính mình. Hai máy trả lời hai câu khác nhau đều được giữ; cùng một câu thì máy có `version` cũ nhận `conflicts`. Gửi đúng `version` hiện tại thì luôn tăng `version`, kể cả khi chọn lại đúng chữ đang lưu, nên yêu cầu cũ đến muộn không ghi đè được. Nhận tới 60 giây sau `deadlineAt`, sau đó `409 TIME_OVER`. Bài của người khác → `404 EXAM_NOT_FOUND`. Bài viết gửi `text` (tối đa 20.000 ký tự) thay cho `choice`, `conflicts` cũng có `text`; gửi sai loại → `400 INVALID_ANSWER`. `times?: {tabId ≤40,seconds: {vị trí câu: giây}}` là số giây **tích lũy** mỗi câu nằm giữa màn hình ở tab đó; máy chủ giữ số lớn nhất nên gửi lại không cộng đôi. `answers` được rỗng khi có `times`, và lần gửi đó không đổi giờ lưu cuối. `submit` cũng nhận `times` |
| POST | `/api/v1/assessments/exams/{id}/attempts/{attemptId}/events` | LEARNER của bài | `{events:[{clientId,kind: HIDDEN\|SHOWN\|FULLSCREEN_LEFT\|OFFLINE\|ONLINE,at}]}` (tối đa 50) → `204`. Chỉ với bài giao có `watch: true`, không thì `409 WATCH_OFF`. Trùng `clientId` thì bỏ qua; mỗi lượt giữ 500 sự kiện đầu. Không đổi điểm, không tạo thông báo |
| GET | `/api/v1/assessments/exams/{id}/attempts/{attemptId}/events` | TUTOR của bài | `[{kind,receivedAt,deviceAt}]` theo thứ tự nhận. `receivedAt` là giờ máy chủ; `deviceAt` là giờ thiết bị để tham khảo, rỗng khi lệch quá một năm |
| PUT | `/api/v1/assessments/exams/{id}/attempts/{attemptId}/questions/{position}/files` | LEARNER của bài | `{files:[{fileId,note}] ≤10,version}` → `{files,version}`: toàn bộ ảnh bài giải của một câu tự luận, theo thứ tự. Nhận JPG, PNG, PDF (`400 INVALID_FILE`), câu khác → `400 INVALID_POSITION`. Lệch `version` → `409 FILES_CHANGED`, `details` là danh sách hiện tại. Tệp đề gốc của gia sư → `409 SOURCE_FILE` |
| POST | `/api/v1/assessments/exams/{id}/attempts/{attemptId}/submit` | LEARNER của bài | (đường cũ `/exams/{id}/submit` như trên) `{answers:[{position,choice?,version?,answerId?,sent?}]}`: phần chưa lưu, được để trống → kết quả như `/result`. `sent`: `answerId` của các lần chọn mà trình duyệt này đã gửi lưu nhưng chưa nhận phản hồi; máy chủ đang giữ đúng một trong số đó thì đáp án cuối vẫn được nhận, còn đáp án do máy khác lưu thì giữ nguyên, dù trùng chữ. Chỉ có tác dụng khi nộp. Gọi lại thì nhận kết quả cũ. Bài không nộp thì hệ thống tự nộp phần đã lưu trong vòng một phút sau khi hết giờ (`submitKind: AUTO`); câu gửi sau 60 giây kể từ `deadlineAt` bị bỏ qua. Báo gia sư |
| GET | `/api/v1/assessments/exams/{id}/attempts` | học sinh, gia sư, ADMIN | `{attempts:[...],officialId,right}`, lượt đầu trước; điểm theo mốc mở. Người khác → `404 EXAM_NOT_FOUND` |
| POST | `/api/v1/assessments/exams/{id}/release` | TUTOR của bài | `{score?,answers?,explanations?: OPEN\|CLOSED}`, mỗi thứ độc lập → như một dòng của danh sách bài. Điểm không đóng lại được (`400 SCORE_STAYS_OPEN`). Mở đáp án khi có lượt đang làm → `409 ATTEMPT_OPEN`; đã có lượt nộp thì bài kết thúc, học sinh không thi lại được nữa. Đóng đáp án thì đóng luôn lời giải |
| POST | `/api/v1/assessments/exams/{id}/end` | TUTOR của bài | kết thúc lượt thi, không đảo lại được; đang có lượt chưa nộp → `409 ATTEMPT_OPEN`, chưa có lượt nào → `409 NOT_STARTED` |
| POST | `/api/v1/assessments/exams/{id}/no-retake` | LEARNER của bài | học sinh không thi lại nữa; điều kiện như `/end` |
| GET | `/api/v1/assessments/exams/{id}/attempts/{attemptId}/result` | học sinh, gia sư, ADMIN | kết quả của một lượt, dạng như dòng dưới. Lượt của bài khác → `404 EXAM_NOT_FOUND` |
| GET | `/api/v1/assessments/exams/{id}/result` | học sinh, gia sư, ADMIN | chỉ cho bài một lượt; bài nhiều lượt → `409 RELOAD_NEEDED`, như mọi đường cũ không ghi lượt. `attempt.score` thang 10 (điểm các câu cộng lại rồi quy về 10, chỉ làm tròn tổng), `percent`, điểm theo chủ đề, `answersVisible`, `explanationsVisible`, từng câu kèm `outcome: RIGHT\|PARTIAL\|WRONG\|BLANK\|WAITING`, điểm, đáp án đúng (`accepted` với câu trả lời ngắn) và lời giải; chưa nộp → `409 NOT_SUBMITTED`. Bài `WHEN_RELEASED` mà gia sư chưa mở đáp án thì học sinh nhận `answersVisible: false`, `items: []` và `pages: []`. `attempt.correctCount/total` chỉ đếm câu máy chấm, `byTopic[].points/maxPoints` tính theo điểm. Còn bài chưa chấm thì `score`, `percent` trống và học sinh chưa thấy điểm, nhận xét từng bài viết |
| GET | `/api/v1/assessments/exams/{id}/export?kind=STUDENT\|KEY&code?` | TUTOR của bài | như trên. `code`: thứ tự câu và phương án của mã đề đó, `correct` theo chữ cái đang hiện; bỏ trống là thứ tự gia sư soạn. Mã không có → `404 CODE_NOT_FOUND` |
| GET | `/api/v1/assessments/exams/to-grade` | TUTOR | như danh sách bài, mỗi lượt còn bài viết chưa chấm là một dòng, nộp trước xếp trước |
| PUT | `/api/v1/assessments/exams/{id}/attempts/{attemptId}/questions/{position}/grade` | TUTOR của bài | `{version,points,criteria?: {id: điểm},comment? ≤2000,fileIds? ≤10,reason?}` → `{version}`: chấm một câu bất kỳ, cả câu máy chấm. Trước khi trả bài đây là bản nháp, học sinh không thấy gì. Sau khi trả, đổi điểm cần `reason` (`400 REASON_MISSING`), được ghi lại và tính ngay. `version` cũ → `409 GRADE_CHANGED`; gửi lại đúng nội dung đang lưu thì không tính là đổi. Điểm từng tiêu chí phải cộng lại bằng `points` (`400 INVALID_CRITERIA`); điểm từ 0 tới điểm tối đa, bài viết để trống chỉ được 0 (`400 INVALID_POINTS`); chưa nộp → `409 NOT_SUBMITTED`; không có câu đó → `404 QUESTION_NOT_FOUND`. `fileIds` là bài đã chữa (JPG, PNG, PDF), bỏ trống thì giữ nguyên. Đường cũ `/exams/{id}/questions/{position}/grade` trả `409 RELOAD_NEEDED` |
| POST | `/api/v1/assessments/exams/{id}/attempts/{attemptId}/return` | TUTOR của bài | trả bài → kết quả như `/result`. Còn câu chưa chấm → `409 NOT_GRADED`, `details.positions` là các câu đó. Trả lại lần nữa không đổi gì. Lượt không có gì để chấm thì được trả ngay khi nộp |
| POST | `/api/v1/assessments/exams/{id}/attempts/{attemptId}/questions/{position}/review` | LEARNER của bài | `{reason ≤1000}`: xin xem lại điểm một câu, mỗi câu một lần (`409 ALREADY_ASKED`), trong 7 ngày kể từ khi điểm của lượt đó mở (`409 REVIEW_OVER`); điểm chưa mở → `409 SCORE_CLOSED` |
| GET | `/api/v1/assessments/score-reviews?status=` | TUTOR | yêu cầu xem lại điểm ở bài của mình, tối đa 100; yêu cầu đang chờ xếp trước |
| PUT | `/api/v1/assessments/score-reviews/{id}` | TUTOR của bài | `{version,decision: KEEP\|CHANGE,points?,criteria?,answer ≤1000}`. `version` là `gradeVersion` của câu đang hiện; điểm đã đổi ở nơi khác → `409 GRADE_CHANGED`, yêu cầu vẫn chờ. `answer` bắt buộc, với `CHANGE` cũng là lý do đổi điểm. Đã trả lời → `409 ALREADY_DECIDED`; `CHANGE` mà điểm như cũ → `400 SAME_POINTS`; của người khác → `404 REVIEW_NOT_FOUND` |
| GET | `/api/v1/assessments/plans/{planId}/gradebook` | 2 bên, ADMIN | `{planChain,exams:[{exam,attempt,percent,used,grading}]}`, `percent` chỉ có khi lượt tính điểm chính thức đã có điểm: mọi kỳ trong chuỗi gia hạn, mở từ kỳ nào cũng như nhau. So sánh theo chủ đề nằm ở `/compare` |
| GET | `/api/v1/assessments/plans/{planId}/compare?examIds=a,b` | 2 bên, ADMIN | 2–6 bài đã nộp trong cùng chuỗi kỳ, xếp theo giờ nộp → `{exams:[{exam,attempt,percent,averageDifficulty}],overall:{change,trend},topics:[{topic,grade,cells:[{correct,total,percent}\|null],change,trend}],warnings:[{code,exam}]}`. `change` = bài cuối − bài đầu. `trend`: `IMPROVED`/`DECLINED` khi lệch từ 20 điểm phần trăm, `UNCLEAR` khi nhỏ hơn (xét trên số chưa làm tròn; `change` khi đó tối đa là ±19,9, không làm tròn thành 20), `NOT_ENOUGH_DATA` khi có bài dưới 4 câu của chủ đề, `NOT_COMPARABLE` (chỉ cho cả bài) khi chủ đề chung dưới 60% số câu. `warnings`: `DIFFERENT_TOPICS`, `HARDER`/`EASIER` (độ khó trung bình lệch bài đầu quá 0,4; `exam` là số thứ tự bài, từ 0). Chủ đề đã gộp tính vào chủ đề đích. Sai số bài hoặc trùng bài → `400 INVALID_EXAMS`; một bài không thuộc chuỗi hoặc chưa nộp → `404 EXAM_NOT_FOUND` cho cả yêu cầu; người ngoài → `404 PLAN_NOT_FOUND`. Bài chờ chấm coi như chưa nộp. `cells[].correct` trống khi chủ đề có bài viết, lúc đó dùng `percent` (theo điểm) |
| POST | `/api/v1/assessments/exams/{id}/attempts/{attemptId}/questions/{position}/explain` | học sinh của bài, TUTOR của bài | (đường cũ `/exams/{id}/questions/{position}/explain` chỉ cho bài một lượt) `{text,simulated}`: AI giải thích vì sao phương án đã chọn sai. Chỉ khi người gọi đang được xem đáp án của bài, không thì `409 ANSWERS_CLOSED`; điều này được xét lại sau khi AI trả lời. Lời giải bị đóng trong lúc AI viết → `409 EXPLANATIONS_CLOSED`. Cùng câu, cùng phương án thì trả lại lời đã lưu, không tốn lượt; đang có người chờ đúng lời giải thích đó → `409 AI_RUNNING`. Bài viết → `404 QUESTION_NOT_FOUND` |
| POST | `/api/v1/assessments/plans/{planId}/reports` | TUTOR của kỳ | `{examIds: 1–6,useAi}` → báo cáo nháp. Một bài: phân tích bài đó; từ hai bài: so sánh. Cùng tập bài thì nhận lại đúng báo cáo cũ, bản nháp được tính lại số liệu; số liệu theo chủ đề đã đổi thì `aiContent` cũ bị xóa, tác vụ AI đang chạy trên số cũ thành `FAILED` với `NUMBERS_CHANGED`. Chữ của gia sư giữ nguyên. `useAi` tạo tác vụ `task` để AI viết nhận xét; chưa đủ dữ liệu để kết luận (`enoughData: false`) thì không có tác vụ, gia sư tự viết. Một bài không thuộc chuỗi kỳ hoặc chưa nộp → `404 EXAM_NOT_FOUND` |
| GET | `/api/v1/assessments/plans/{planId}/reports` | 2 bên, ADMIN | mọi báo cáo của chuỗi kỳ; học sinh và admin chỉ thấy báo cáo đã công bố |
| GET | `/api/v1/assessments/reports/{id}` | 2 bên, ADMIN | `{id,planId,examIds,status: DRAFT\|PUBLISHED,metrics,content,publishedAt}`; `metrics` như `/compare`, `content` là các phần đã chia sẻ. Riêng gia sư nhận thêm `{sections,aiContent,tutorContent,enoughData,task,updatedAt}`. Bản nháp với người khác → `404 REPORT_NOT_FOUND` |
| PATCH | `/api/v1/assessments/reports/{id}` | TUTOR của báo cáo | `{tutorContent?: {SUMMARY\|STRENGTHS\|WEAKNESSES\|ADVICE\|NOTE: chữ ≤4000},sections?}`; `sections` là các phần học sinh được xem, mặc định trừ `NOTE`. Đã công bố → `409 REPORT_PUBLISHED`, phải rút lại trước |
| POST | `/api/v1/assessments/reports/{id}/ai-rewrite` | TUTOR của báo cáo | `{clientRequestId?,instruction? ≤500}` → `202 {taskId}`; chỉ thay `aiContent`, chữ của gia sư giữ nguyên. `409 NOT_ENOUGH_DATA`, `409 AI_TASK_RUNNING` |
| POST | `/api/v1/assessments/reports/{id}/publish` · `/unpublish` | TUTOR của báo cáo | publish `{acceptMock?}`: học sinh thấy các phần được chia sẻ có chữ, nhận thông báo. Không có phần nào → `400 REPORT_EMPTY`; còn chữ `[Mock]` mà chưa có `acceptMock: true` → `409 MOCK_CONTENT`. unpublish đưa về nháp |
| POST | `/api/v1/assessments/reports/{id}/refresh` | TUTOR của báo cáo | lấy lại số liệu hiện tại, báo cáo giữ nguyên trạng thái và lời của gia sư; lời AI viết theo số cũ bị bỏ. Gia sư thấy `scoresChanged: true` khi điểm hoặc lượt chính thức khác với số trong báo cáo |
| POST | `/api/v1/assessments/practice` | LEARNER | `{mode: PRACTICE\|MOCK_EXAM,subjectCode,levelCode,grade?,topicIds? ≤20,difficulty? 1–3,questionCount 3–20,minutes? 5–180}` → `202 {session,now,questions}`. Lấy câu đã duyệt trong ngân hàng trước, còn thiếu thì AI viết ở nền (`session.status: GENERATING`, web hỏi lại mỗi 2 giây). AI không dùng được thì đề ngắn hơn, lý do ở `session.note`. Môn đang có phiên chưa xong thì trả lại phiên đó. Đang làm bài kiểm tra chính thức → `409 EXAM_IN_PROGRESS`; `409 NO_TOPICS`, `400 INVALID_TOPIC`. Không dùng câu của bài mà học sinh chưa được xem đáp án: cùng câu nguồn, cùng nội dung, hoặc giống từ 85% số từ, kể cả câu do AI viết |
| GET | `/api/v1/assessments/practice?subject&level&grade` | LEARNER | 50 phiên gần nhất của mình |
| GET | `/api/v1/assessments/practice/{id}` | LEARNER của phiên | `session.origin: NORMAL\|MISTAKES\|SIMILAR`; `session.closed` là số câu lấy từ bài mà gia sư đã đóng đáp án, các câu đó chỉ còn `closed: true` và không tính vào số nào khác. `questions[].correctOption` và `explanation` trống cho tới khi được xem: từng câu sau khi trả lời (Luyện tập), cả đề sau khi nộp (Thi thử). Đang làm bài chính thức → `409 EXAM_IN_PROGRESS`; người khác → `404 PRACTICE_NOT_FOUND` |
| POST | `/api/v1/assessments/practice/{id}/questions/{qid}/answer` | LEARNER của phiên | `{choice}` (tối đa 200 ký tự, theo dạng câu), chỉ Luyện tập, mỗi câu một lần → cả phiên. `409 ALREADY_ANSWERED`, `409 MOCK_EXAM`, `409 SOURCE_CLOSED` |
| PUT | `/api/v1/assessments/practice/{id}/answers` | LEARNER của phiên | Thi thử: `{answers:[{questionId,choice\|null}]}` → `204`; sau giờ 60 giây → `409 TIME_OVER`. Quá giờ mà không nộp thì phần đã lưu được chấm ở lần mở sau |
| POST | `/api/v1/assessments/practice/{id}/finish` | LEARNER của phiên | `{answers?}` → cả phiên kèm điểm thang 10; gọi lại thì nhận kết quả cũ |
| POST | `/api/v1/assessments/practice/{id}/questions/{qid}/ask` | LEARNER của phiên | `{message ≤500}` → `{question,answer,simulated}`, chỉ câu đã được xem đáp án (`409 NOT_ANSWERED`) và là câu cổ điển (`409 TYPE_NOT_FOR_AI`); bài nguồn đã đóng đáp án → `409 SOURCE_CLOSED`, lời giải của bài nguồn bị đóng trong lúc AI viết → `409 EXPLANATIONS_CLOSED`. Lỗi của AI trả thẳng |
| POST | `/api/v1/assessments/practice/{id}/questions/{qid}/report` | LEARNER của phiên | `{reason ≤500}` → `204`: câu này sai. Câu đã báo không vào lần làm lại |
| POST | `/api/v1/assessments/practice/{id}/again` | LEARNER của phiên | `{type: WRONG_ONLY\|SAME\|WEAK_TOPICS}` → `202` phiên mới. `409 PRACTICE_NOT_DONE`, `409 NOTHING_TO_PRACTICE`, `409 NO_WEAK_TOPICS` |
| GET | `/api/v1/assessments/practice/progress?subject&level&grade` | LEARNER | `{topics:[{topicId,topic,correct,total,percent,weak}],sessions}` từ 10 phiên gần nhất, lần làm cuối của mỗi câu; `weak`: dưới 60% của ít nhất 4 câu |
| GET | `/api/v1/assessments/mistakes?subject&topicId&source&status&due&from&to&page` | LEARNER | Sổ tay lỗi sai: `{items,total,waiting}`, 20 câu mỗi trang, mỗi câu một dòng dù sai ở nhiều bài (gom theo `text_key`). `source: EXAM\|PRACTICE\|MOCK_EXAM\|HOMEWORK`, `status: UNFIXED\|PRACTISING\|MASTERED\|WAITING`, `from`, `to` là ngày Việt Nam của lần sai. Chỉ câu đang được xem đáp án; đóng đáp án thì câu biến mất, ghi chú vẫn giữ. `waiting`: câu tự luận chờ chấm, không nằm trong `total`. `due=true`: chỉ câu đã tới ngày ôn. Mọi đường `/mistakes`, trừ `/reminders`, trả `409 EXAM_IN_PROGRESS` khi đang làm bài kiểm tra |
| GET | `/api/v1/assessments/mistakes/summary` | LEARNER | `[{subjectCode,topicId\|null,topic\|null,total,mastered,due}]`, nhiều câu chưa nắm vững nhất trước; `topic: null` là câu gõ thẳng vào bài tập |
| GET, PUT | `/api/v1/assessments/mistakes/reminders` | LEARNER | `{enabled,due}`, `due` là số câu cần ôn lúc này của mọi môn. `PUT {enabled}` → `204`; bật sau 18:00 thì nhắc từ hôm sau. Lúc 18:00 giờ Việt Nam, người đã bật và có câu cần ôn nhận một thông báo trên web (sự kiện `MISTAKES_DUE {learnerId,count}`), không kèm nội dung câu |
| GET | `/api/v1/assessments/mistakes/{key}` | LEARNER | `{status,streak,nextReview,selfCheckedAt,note,practicable,answers:[{source,title,at,outcome,link,…}]}`, lần mới nhất trước, `link` mở đúng bài, lượt và câu. `404 MISTAKE_NOT_FOUND` |
| PUT | `/api/v1/assessments/mistakes/{key}/note` | LEARNER | `{note ≤2000}` → `204` |
| POST | `/api/v1/assessments/mistakes/{key}/self-check` | LEARNER | Học sinh tự thấy đã làm lại được câu tự luận → `204`; chỉ dời ngày ôn, không đổi trạng thái. `409 NOT_AN_ESSAY` |
| POST | `/api/v1/assessments/mistakes/practice` | LEARNER | `{keys: 1–20}` cùng một môn → `{sessionId,created,skipped:[{key,reason: ESSAY\|PAPER\|CLOSED}]}`. `created: false`: môn này còn phiên chưa xong, `sessionId` là phiên đó. `409 NOTHING_TO_PRACTICE`, `400 MIXED_SUBJECTS` |
| GET | `/api/v1/assessments/admin/practice-reports?resolved=` | ADMIN | câu bị báo sai, kèm đáp án và lý do; không cho biết ai báo |
| POST | `/api/v1/assessments/admin/practice-reports/{id}/resolve` | ADMIN | `{withdraw?}` → `204`; xong mọi báo cáo đang mở về cùng câu, `withdraw: true` gỡ câu khỏi ngân hàng |
| GET | `/api/v1/assessments/admin/ai-stats?from=&to=` | ADMIN | gia sư giữ lại bao nhiêu đề xuất của AI: `{from,to,total,byKind:[{kind,tasks,failedTasks,accepted,rejected,pending,acceptedPercent}]}`; `acceptedPercent` tính trên số đã quyết định, trống khi chưa có. Mặc định 14 ngày, tối đa 92 ngày |

AI sửa câu đang có. `questionIds` ≤50 (mỗi lần tối đa 20 câu sửa, 50 câu rà soát theo `ai_features`), `instruction` ≤1000 là lời của gia sư. Kết quả luôn là đề xuất `UPDATE` có `fields`, `after` là cả câu, `warning` là điều cần xem lại. Trường ngoài bảng và câu ngoài danh sách không bao giờ đổi, dù AI trả về gì.

| `action` | Được đổi | Ghi chú |
|---|---|---|
| `REPLACE` | nội dung, phương án, đáp án, lời giải, chủ đề, độ khó | dùng được cho câu chưa viết xong |
| `ADJUST` | như trên, trừ chủ đề | đổi độ khó, số liệu, cách hỏi |
| `DISTRACTORS` | ba phương án sai | phương án đúng giữ từng ký tự và giữ vị trí |
| `EXPLANATION` | lời giải | |
| `METADATA` | chủ đề, độ khó | |
| `REVIEW` | không gì | nhận xét nằm ở `result.remarks: [{questionId,text}]`, đọc cả câu đang khóa |

Lỗi: `400 QUESTIONS_REQUIRED`, `400 QUESTION_INCOMPLETE` và `409 QUESTION_LOCKED` (kèm `details.questionIds`), `404 QUESTION_NOT_FOUND`, `409 NO_TOPICS`. Nhờ AI làm lại cùng một câu thì đề xuất cũ của câu đó thành `REJECTED`.

## Coursework

Kho học liệu, tài liệu của lớp và giáo án, do assessment-service giữ. Quyền xem một tệp đi theo nơi đang dùng nó (kho, lớp, giáo án), không theo người tải lên. Tài khoản khác nhận `404`. Service giữ bản sao của kỳ học và buổi học, cập nhật bằng topic Kafka `booking.classes` (`ClassChanged {planId}`) rồi đọc `GET /api/v1/bookings/internal/plans/{id}/class`.

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| POST | `/api/v1/coursework/files` | LEARNER, TUTOR | multipart `clientId,file` ≤10 MB: PDF, JPG, PNG, DOCX, PPTX → `{id,name,mime,size}`. Gửi lại cùng `clientId` nhận lại tệp cũ. `409 QUOTA_FULL` (hết chỗ của tài khoản), `507 STORAGE_FULL` (hết chỗ của hệ thống), `503 FILES_BUSY` (thử lại sau) |
| GET | `/api/v1/coursework/files/{id}?share=` | bên được xem | nội dung tệp. Ảnh trong câu hỏi: ai đọc được câu (gia sư của đề, học sinh đang làm hoặc được xem bài, chủ phiên tự luyện, mọi gia sư và ADMIN với câu của ngân hàng chung). PDF luôn trả kèm `Content-Disposition: attachment`; web vẽ bằng pdf.js |
| GET | `/api/v1/coursework/files/{id}/download?share=` | bên được tải | tải về; học sinh cần `share` cho phép tải |
| GET | `/api/v1/coursework/storage` | LEARNER, TUTOR | `{usedBytes,maxBytes}` |
| GET, PUT | `/api/v1/coursework/admin/quotas/{accountId}` | ADMIN | PUT `{maxBytes}` |
| GET | `/api/v1/coursework/library?folder&kind&q&subject&level&tag&starred&trash&sort&page` | TUTOR | `{items,total}`, 40 mục mỗi trang. `folder`: id hoặc `top`; `sort`: `updated\|name\|size` |
| POST | `/api/v1/coursework/library/items` | TUTOR | `{id,kind: DOC\|LINK\|LESSON\|HOMEWORK,folderId?,title,description?,source?,subjectCode?,levelCode?,topicId?,tags?,inLibrary?,fileId?,url?,content?}`; `id` do web tạo, gửi lại không tạo bản thứ hai |
| GET, PATCH, DELETE | `/api/v1/coursework/library/items/{id}` | TUTOR của mục | PATCH cần `revision` (`409 ITEM_CHANGED`); trường không gửi thì giữ nguyên. DELETE đưa vào thùng rác 30 ngày |
| GET | `/api/v1/coursework/library/items/{id}/files` | TUTOR của mục | tên các tệp mà nội dung mẫu nhắc tới |
| GET, POST | `/api/v1/coursework/library/items/{id}/ai` | TUTOR của mục | AI viết nháp cho giáo án, bài tập mẫu. POST `{clientRequestId,kind: THEORY\|LESSON\|EXERCISES\|SUMMARY\|REWRITE,subjectCode,levelCode,topic?,ability?,goals?,minutes?,place?,form?,easy?,medium?,hard?,extra? ≤500,sourceText? ≤20000}` → `202 {taskId}`; đang có việc chạy → `409 TASK_RUNNING`; mục không phải mẫu → `400 NOT_A_TEMPLATE`. GET → `{task\|null}`, việc gần nhất, kết quả ở `task.result.draft`. Mục kho không đổi: gia sư tự chèn rồi lưu. Kết quả xóa sau 90 ngày |
| DELETE | `/api/v1/coursework/library/items/{id}/ai/{taskId}` | TUTOR tạo việc | dừng việc đang chạy, trả lại việc đó; lượt đã gửi cho AI vẫn tính |
| POST | `/api/v1/coursework/library/items/{id}/move` | TUTOR của mục | `{folderId\|null}` |
| POST | `/api/v1/coursework/library/items/{id}/versions` | TUTOR của mục | `{fileId}` hoặc `{url}`: bản mới; lớp đang dùng giữ bản cũ |
| POST | `/api/v1/coursework/library/items/{id}/copy` | TUTOR của mục | `{id}` của bản sao |
| POST | `/api/v1/coursework/library/items/{id}/restore` | TUTOR của mục | lấy khỏi thùng rác |
| POST | `/api/v1/coursework/library/items/{id}/purge` | TUTOR của mục | xóa hẳn; lớp và giáo án đang dùng vẫn giữ tệp |
| GET | `/api/v1/coursework/library/items/{id}/uses` | TUTOR của mục | `{classes,lessons,homework}` |
| GET, POST | `/api/v1/coursework/library/folders` | TUTOR | Dùng chung cho học liệu, đề và câu hỏi riêng: mỗi thư mục có số `items`, `exams`, `questions`. GET `?trash=`; POST `{id,name,parentId?}` |
| PATCH, DELETE | `/api/v1/coursework/library/folders/{id}` | TUTOR của thư mục | `{name?,starred?}`; DELETE đưa cả cây vào thùng rác, gồm học liệu, đề và câu hỏi bên trong |
| POST | `/api/v1/coursework/library/folders/{id}/move` | TUTOR của thư mục | `{folderId\|null}`; không nhận chính nó hoặc thư mục con |
| POST | `/api/v1/coursework/library/folders/{id}/restore` | TUTOR của thư mục | |
| POST | `/api/v1/coursework/library/folders/{id}/purge` | TUTOR của thư mục | |
| GET, POST | `/api/v1/coursework/shares` | TUTOR | GET `?itemId\|courseId\|sessionId`. POST `{batchId,itemIds ≤20,scope: COURSE\|PLAN\|SESSION,targets:[{planId,sessionId?}] ≤30,mode,releaseAt?,offsetMinutes?,canDownload?}` → từng lớp `{planId,sessionId,shareIds,code,message}`: một lớp lỗi không chặn lớp khác. `mode`: `PRIVATE\|NOW\|AT\|BEFORE_SESSION\|ON_START\|AFTER_SESSION` |
| PATCH, DELETE | `/api/v1/coursework/shares/{id}` | TUTOR của lớp | đổi cách mở (`409 ALREADY_RELEASED` khi đã mở), quyền tải; DELETE là thu hồi |
| POST | `/api/v1/coursework/shares/{id}/release` | TUTOR của lớp | mở ngay |
| POST | `/api/v1/coursework/shares/{id}/version` | TUTOR của lớp | dùng bản mới nhất của mục |
| POST | `/api/v1/coursework/shares/{id}/move` | TUTOR của lớp | `{sessionId}` |
| POST | `/api/v1/coursework/shares/{id}/keep` | TUTOR của lớp | `{folderId?}`: đưa tệp chỉ dùng cho lớp vào kho |
| GET | `/api/v1/coursework/materials?courseId\|sessionId` | LEARNER | chỉ tài liệu đã mở và chưa thu hồi |
| POST | `/api/v1/coursework/materials/{id}/opened` | LEARNER của lớp | đếm một lần mở → `204` |
| POST | `/api/v1/coursework/materials/{id}/read` | LEARNER của lớp | đánh dấu đã đọc → `204` |
| PUT | `/api/v1/coursework/materials/{id}/star` | LEARNER của lớp | `{starred}` → `204` |
| GET | `/api/v1/coursework/overview` | TUTOR, LEARNER | `{counts:{assigned,waiting,overdue,toGrade,redo,completion:{done,of},onTime:{done,of},average:{score,of}},todo,returned,materials}`. Ba danh sách cuối tối đa 5 mục và chỉ có ở người học. `of` = 0: chưa có gì để tính. `average.score` theo thang 10 |
| GET, PUT | `/api/v1/coursework/sessions/{id}/lesson` | TUTOR của buổi | GET `?planId`; PUT `{revision,content}` (`409 LESSON_CHANGED`) |
| POST | `/api/v1/coursework/sessions/{id}/lesson/apply` | TUTOR của buổi | `{itemId,overwrite?}`: chép giáo án mẫu. `409 LESSON_EXISTS` khi buổi đã có giáo án |
| GET | `/api/v1/coursework/sessions/{id}/lesson/preview?goals&activityIds` | TUTOR của buổi | đúng bản học sinh sẽ thấy |
| POST | `/api/v1/coursework/sessions/{id}/lesson/publish` | TUTOR của buổi | `{revision,goals?,activityIds,withMaterials?}`: chụp lại phần được chọn. Sửa giáo án sau đó không đổi bản đã chụp |
| POST | `/api/v1/coursework/sessions/{id}/lesson/unpublish` | TUTOR của buổi | |
| POST | `/api/v1/coursework/sessions/{id}/lesson/taught` | TUTOR của buổi | `{activityIds}`: toàn bộ hoạt động đã dạy |
| POST | `/api/v1/coursework/sessions/{id}/lesson/carry` | TUTOR của buổi | `{toSessionId,activityIds}`: chép sang buổi khác cùng lớp, chép lại không trùng |
| POST | `/api/v1/coursework/sessions/{id}/lesson/template` | TUTOR của buổi | `{id,title}`: lưu thành mẫu, bỏ ghi chú riêng |
| GET | `/api/v1/coursework/sessions/{id}/lesson/shown` | LEARNER của buổi | `{publishedAt,lesson:{goals,activities:[{name,content}]}}`; `lesson` rỗng khi chưa công bố |

**Bài tập về nhà.** Đường dẫn dưới đây bỏ tiền tố `/api/v1/coursework`. Mỗi lớp nhận một bài riêng, sửa mẫu gốc không đổi bài đã giao. Học sinh chỉ nhận `correct`, `explanation`, `solution`, `solutionFiles` sau khi đáp án đã mở.

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| POST | `/homework/batches` | TUTOR | `{batchId,sourceItemId?,start: NOW\|DRAFT\|AT,openAt?,targets:[{planId,sessionId?,title,content,settings}]}`, tối đa 30 lớp → mỗi lớp `{planId,homeworkId}` hoặc `{code,message}`. Gửi lại cùng `batchId` không giao lần hai |
| GET | `/homework?courseId&sessionId` | LEARNER, TUTOR | bài của người gọi; học sinh không thấy bài nháp và bài hẹn giờ |
| GET | `/homework/{id}` | hai bên của bài | đề, tiến độ, các lần nộp. Bài của người khác trả `404` |
| PATCH | `/homework/{id}` | TUTOR của bài | `{version,title,content,settings}`; `409 HAS_SUBMISSIONS` khi đã có bài nộp |
| POST | `/homework/{id}/open`, `/close`, `/reopen`, `/cancel`, `/archive` | TUTOR của bài | `open {at?}`, `reopen {due?}`. Hủy bài chưa giao thì xóa hẳn (`204`) |
| POST | `/homework/{id}/extend` | TUTOR của bài | `{mode: NONE\|FIXED\|NEXT_SESSION,at?,sessionId?,late?: REFUSE\|ACCEPT,lateUntil?}` |
| POST | `/homework/{id}/correct` | TUTOR của bài | `{note}`: đính chính kèm phiên bản mới |
| POST | `/homework/{id}/replace` | TUTOR của bài | như `/batches` với đúng một lớp; hủy bài cũ và giao bài mới. Bài đã được thay bằng bài khác → `409 HOMEWORK_STATE` |
| POST | `/homework/{id}/solution` | TUTOR của bài | mở đáp án; `409 STILL_OPEN` khi học sinh còn nộp được |
| POST | `/homework/{id}/template` | TUTOR của bài | `{id,title}`: lưu vào kho |
| GET, PUT | `/homework/{id}/draft` | LEARNER của bài | PUT `{revision,answers:{câu: trả lời},text,files:[{fileId,note}]}`; `409 DRAFT_CHANGED` kèm bản trên máy chủ trong `details` |
| POST | `/homework/{id}/submissions` | LEARNER của bài | `{clientId,draftRevision,homeworkVersion}`, nộp đúng bản nháp trên máy chủ. `409`: `HOMEWORK_CHANGED`, `DRAFT_CHANGED`, `TOO_LATE`, `NO_TRIES_LEFT`, `HOMEWORK_CLOSED`, `BEING_GRADED`, `SOLUTION_OPEN`, `DRAFT_MISFIT` (gia sư đã đổi cách nộp, nháp còn phần bài không nhận nữa). Trắc nghiệm toàn bộ thì có điểm ngay |
| GET | `/homework/{id}/submissions/{no}` | hai bên của bài | bài làm với đề của phiên bản lúc nộp, kết quả và lịch sử sửa điểm |
| GET, POST | `/homework/{id}/comments` | hai bên của bài | POST `{clientId,submissionNo?,body}` |
| POST | `/homework/{id}/comments/read` | hai bên của bài | đánh dấu đã đọc |
| GET | `/grading?courseId&learnerId&subject&homeworkId&submittedFrom&submittedTo&attempt&state&page` | TUTOR | `{items,total}`, 40 mục mỗi trang. `state`: `NEW\|LATE\|RESUBMITTED\|GRADING\|RETURNED`; bỏ trống là mọi bài đang chờ |
| POST, DELETE | `/homework/{id}/submissions/{no}/grading` | TUTOR của bài | bắt đầu chấm (khóa nộp lại) hoặc thôi chấm |
| PUT | `/homework/{id}/submissions/{no}/grade` | TUTOR của bài | `{revision,marks:{total?,points?,notes?,comment?},files}`: lưu nháp phần chấm |
| POST | `/homework/{id}/submissions/{no}/return` | TUTOR của bài | `{revision}`; `400 NOT_GRADED` khi còn câu chưa có điểm |
| POST, PATCH, DELETE | `/homework/{id}/submissions/{no}/redo` | TUTOR của bài | yêu cầu sửa `{dueAt?,questionIds?,notes?,comment?}`, đổi hạn, rút lại. Lần nộp bài sửa không tính vào số lần nộp. Yêu cầu quá hạn mà đáp án mở thì tự kết thúc, bài trở về đang chấm hoặc đã trả |
| POST | `/homework/{id}/submissions/{no}/regrade` | TUTOR của bài | `{resultNo,marks,files,reason}` (lý do 5–500 ký tự); `409 RESULT_CHANGED` |

Thông báo: `MATERIAL_RELEASED`, `MATERIAL_UPDATED`, `MATERIAL_STOPPED` (`refType = MATERIAL`, `refId` là kỳ học), chỉ hiện trong web, không gửi email.

## Care

Chăm sóc khách hàng (P18), nhân viên vai trò `SUPPORT`. CSKH tiếp nhận, trả lời và đề xuất; admin kết luận vụ việc và quyết định các việc được chuyển lên. Một yêu cầu hỗ trợ là một cuộc trao đổi có mã `HT-000123`.

Trạng thái: `NEW`, `IN_PROGRESS`, `WAITING_USER`, `WAITING_ADMIN`, `RESOLVED`, `CLOSED`. Bước không có trong trạng thái hiện tại trả `409 INVALID_STATUS`. Thao tác có `{version}` trả `409 STALE` khi yêu cầu vừa thay đổi. `clientId` là UUID do client sinh cho mỗi lần gửi; gửi lại cùng mã nhận lại đúng kết quả cũ.

### Người dùng

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/v1/care/faqs?q=&category=` | công khai | FAQ đã xuất bản: `{id,question,answer,tags,category}` |
| GET | `/api/v1/care/support-status` | đã đăng nhập | `{online,inHours,nextOpenAt,replyBy}`; giờ hỗ trợ 08:00–17:00, thứ 2 đến thứ 7 |
| POST | `/api/v1/care/tickets` | LEARNER/TUTOR | `{clientId,source: WEB\|CHAT,category?,subject?,body,planId?,sessionId?,chargeId?,previousId?,force?}` → `201`. Kế hoạch, buổi, hóa đơn phải của người gửi (`404 LINK_NOT_FOUND`; không kiểm tra được thì `503 LINKS_UNAVAILABLE`). Đang có yêu cầu cùng nhóm và cùng liên kết: `409 SIMILAR_OPEN` kèm `{id,code}`, gửi `force=true` để vẫn tạo. Tối đa 5 yêu cầu đang mở (`429 TOO_MANY_OPEN`) và 5 yêu cầu/giờ (`429 TOO_MANY_REQUESTS`). `previousId`: yêu cầu đã đóng mà yêu cầu này tiếp nối |
| GET | `/api/v1/care/tickets/me?before=` | LEARNER/TUTOR | 20 yêu cầu mới nhất; `before` là số trong mã của dòng cuối |
| GET | `/api/v1/care/tickets/{id}` | người gửi | Yêu cầu của người khác trả `404` |
| GET | `/api/v1/care/tickets/{id}/messages?after=\|before=` | người gửi, SUPPORT, ADMIN | 50 tin, cũ trước; không có tham số thì 50 tin cuối. Web hỏi lại mỗi vài giây theo `after`. Người gửi: `{ticket,messages,staffOnline,waitingAhead,caseDraft,caseConfirming,rating}`, không có tên nhân viên, ghi chú, mức ưu tiên. Nhân viên và admin: `{ticket,messages,events}`; nhân viên chỉ mở được yêu cầu chưa ai nhận, của mình, hoặc đang được phép nhận thay (`403 NOT_ASSIGNEE`) |
| POST | `/api/v1/care/tickets/{id}/messages` | người gửi, SUPPORT phụ trách | `{clientId,body,waitForUser?}`; `waitForUser` (nhân viên) chuyển sang `WAITING_USER`, 7 ngày không phản hồi thì tự `RESOLVED` |
| POST | `/api/v1/care/tickets/{id}/files` | người gửi, SUPPORT phụ trách | multipart `clientId`, `file`: PDF, JPG, PNG tối đa 10 MB, kiểm tra theo nội dung; tối đa 20 tệp mỗi yêu cầu. Lỗi `413 FILE_TOO_LARGE`, `415 FILE_TYPE`, `409 TOO_MANY_IN_TICKET`, `507 STORAGE_FULL` |
| GET | `/api/v1/care/files/{id}` | người đọc được yêu cầu | Ảnh hiện trong trang, PDF tải về; có `nosniff` và `no-store`. Nội dung bị xóa 90 ngày sau mốc muộn nhất trong ba mốc: đóng yêu cầu, đóng kỳ đã gắn, kết luận vụ việc gần nhất của kỳ đó; sau đó trả `410 FILE_PURGED`, tin nhắn giữ tên, cỡ và `file.purgedAt` |
| POST | `/api/v1/care/tickets/{id}/read` | người gửi, SUPPORT phụ trách | `{lastId}` tin đã đọc cuối |
| POST | `/api/v1/care/tickets/{id}/case/confirm` · `/case/decline` | người gửi | `{version}`; đồng ý hoặc từ chối đề nghị mở vụ việc. Vụ việc chỉ mở sau khi người gửi đồng ý với đúng nội dung bên kia sẽ đọc. Booking không trả lời thì `caseConfirming=true` và care tự gọi lại |
| POST | `/api/v1/care/tickets/{id}/close` | người gửi | `RESOLVED` → `CLOSED`; sau 7 ngày thì tự đóng |
| POST | `/api/v1/care/tickets/{id}/reopen` | người gửi | `{reason}` trong 7 ngày sau khi giải quyết. Vụ việc còn chờ kết luận (có kháng nghị): về `WAITING_ADMIN`. Đang có 5 yêu cầu chưa xong: 429 `TOO_MANY_OPEN` |
| PUT | `/api/v1/care/tickets/{id}/rating` | người gửi | `{stars 1-5,comment?,badAttitude?,unresolved?}`, sửa được trong 7 ngày sau khi giải quyết. Không liên quan nhận xét gia sư |

### Nhân viên

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| POST | `/api/v1/care/support/presence` | SUPPORT | `{accepting?}`, web gọi mỗi phút → `{accepting,queue,mine,overdue,resolvedToday}`. Có mặt = bật nhận việc và gọi trong 90 giây qua |
| GET | `/api/v1/care/support/stats/me` · `/support/staff` | SUPPORT · SUPPORT, ADMIN | số việc như trên · danh sách nhân viên, ai đang trực (`online`), tài khoản còn hoạt động không (`active`) |
| GET | `/api/v1/care/support/stats/staff?from&to` | SUPPORT, ADMIN | `[{accountId,name,resolved,avgFirstResponseHours,avgStars,ratings}]` của yêu cầu tạo trong khoảng ngày, mặc định 30 ngày. SUPPORT chỉ nhận dòng của mình. Phản hồi đầu tính cho người trả lời đầu tiên; `resolved` và điểm tính cho người kết thúc lần cuối |
| GET | `/api/v1/care/support/tickets` | SUPPORT, ADMIN | `?view=QUEUE\|MINE\|OVERDUE\|ADMIN\|ALL&status&category&priority&authorId&before`; `ALL` 50 dòng mỗi trang, `before` là `no` của dòng cuối; các view khác 100 dòng đầu theo thứ tự cần làm |
| POST | `/api/v1/care/support/tickets/search` | SUPPORT, ADMIN | Như trên, tham số gửi bằng form và có thêm `q` (mã, tiêu đề, người gửi). Chữ tìm không nằm trong URL nên không vào log; URL có query string → `400 SEARCH_IN_URL` |
| POST | `/api/v1/care/support/tickets/{id}/claim` | SUPPORT | hai người cùng nhận thì một người nhận `409 ALREADY_CLAIMED` |
| POST | `/api/v1/care/support/tickets/{id}/takeover` | SUPPORT | `{version}`; chỉ khi người phụ trách mất kết nối quá 10 phút và còn nợ câu trả lời (`409 CANNOT_TAKE_OVER`) |
| POST | `/api/v1/care/support/tickets/{id}/transfer` | SUPPORT phụ trách, ADMIN | `{version,toStaffId?,note}`; không có `toStaffId` thì trả về hàng chờ. Tài khoản đã khóa: `409 STAFF_DISABLED` |
| PATCH | `/api/v1/care/support/tickets/{id}` | SUPPORT phụ trách; ADMIN chỉ `priority` | `{version,subject?,category?,priority?,planId?,sessionId?}`; kế hoạch và buổi kiểm tra theo người gửi yêu cầu |
| POST | `/api/v1/care/support/tickets/{id}/notes` | SUPPORT phụ trách, ADMIN | `{note}`; người gửi không bao giờ nhận được |
| POST | `/api/v1/care/support/tickets/{id}/escalate` | SUPPORT phụ trách | `{version,summary}` → `WAITING_ADMIN` |
| POST | `/api/v1/care/support/tickets/{id}/case-draft` | SUPPORT phụ trách | `{version,reason}`: đề nghị mở vụ việc, chờ người gửi đồng ý. Chưa gắn buổi `409 NO_SESSION`, đã có vụ việc `409 ALREADY_CASE` |
| POST | `/api/v1/care/support/tickets/{id}/resolve` | SUPPORT phụ trách | `{version,category,lastMessageId}`; người dùng vừa nhắn thêm `409 NEW_MESSAGE`, vụ việc chưa kết luận `409 CASE_OPEN` |
| GET | `/api/v1/care/support/tickets/{id}/context?section=&code=` | SUPPORT phụ trách, ADMIN | `ACCOUNT\|TUTOR\|PLANS\|PAYMENTS\|PAYOUTS` của người gửi yêu cầu. Mục được xem phụ thuộc nhóm vấn đề (`403 SECTION_NOT_ALLOWED`); yêu cầu đã giải quyết thì khóa (`403 LOOKUP_CLOSED`); service liên quan không trả lời `503 LOOKUP_UNAVAILABLE`. Mọi lần gọi, kể cả bị từ chối, ghi vào nhật ký tra cứu |
| GET · POST · PUT | `/api/v1/care/support/faqs` · `/support/faqs/{id}` | SUPPORT, ADMIN | `{question,answer,tags?,category,status?: DRAFT\|PUBLISHED\|HIDDEN,sourceTicketId?,replacesId?,privacyChecked?}`, mặc định `DRAFT`. Nhóm tiền, vi phạm, Hạng, tranh chấp chỉ ADMIN xuất bản, sửa hoặc ẩn (`403 FAQ_NEEDS_ADMIN`). FAQ lấy từ yêu cầu cần `privacyChecked` (`409 PRIVACY_CHECK`). Xuất bản bản thay thế thì bản cũ tự ẩn |
| GET · POST | `/api/v1/care/support/faq-gaps?resolved=false` · `/support/faq-gaps/{id}/resolve` | SUPPORT, ADMIN (đọc) · SUPPORT | câu trợ lý chưa trả lời được hoặc bị chê |

### Admin và service khác

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| POST | `/api/v1/care/admin/tickets/{id}/answer` | ADMIN | `{version,note}`: trả lời nhân viên về yêu cầu được chuyển lên; người gửi không đọc được |
| GET | `/api/v1/care/admin/stats?from&to` | ADMIN | Mặc định 30 ngày: số yêu cầu theo trạng thái và nhóm, `avgFirstResponseHours` (giờ hỗ trợ), `lateRate`, `avgResolveHours`, `reopenRate`, `toAdmin`, `avgStars`, `ratings`, `storageUsedBytes`, `storageMaxBytes` |
| GET | `/api/v1/care/admin/access-log?ticketId&staffId&before` | ADMIN | Ai tra cứu mục nào của yêu cầu nào, có được xem không; 100 dòng |
| GET | `/api/v1/care/admin/ratings` | ADMIN | Đánh giá báo thái độ hoặc chưa được giải quyết |
| GET · POST · POST | `/api/v1/care/internal/faqs` · `/internal/faq-gaps` · `/internal/tickets` | SERVICE | cho ai-service. `/internal/tickets` nhận `{authorId,authorRole,body,sourceRef?,turns?:[{question,answer}] ≤10}`: mỗi lượt thành một tin của người gửi và một tin `BOT`, rồi tới `body`. Trả `{id,created}`. Gọi lại cùng `sourceRef` thì trả đúng yêu cầu cũ với `created=false`, nội dung gửi lần này không được ghi; quá giới hạn trả `429` |
| GET | `/api/v1/care/internal/tickets/{id}/transcript?staffId=` | SERVICE | cho AI của nhân viên: `{category,status,authorRole,authorName,categories,messages:[{role,text}]}`, 200 tin cuối, không có tệp, ghi chú và mã nào. `staffId` không phụ trách yêu cầu thì `403 NOT_ASSIGNEE` |

Care nhận sự kiện `CaseDecided` và `CaseAppealed` của booking qua Kafka, và hỏi lại booking định kỳ để bù sự kiện bị lỡ.

## AI

Trợ lý mức 2 (P17), mô hình do admin chọn; tìm trong bộ quy định có sẵn và FAQ của care rồi nhờ mô hình diễn đạt lại, kèm nguồn; mô hình lỗi thì trả nguyên văn nguồn; không có nguồn thì chỉ phân loại câu hỏi, không sinh câu trả lời; không tra dữ liệu riêng, không thao tác thay người dùng.

**Lượt dùng.** Một lượt là một thao tác của người dùng, dù bên trong gọi mô hình nhiều lần. Có hai giới hạn mỗi ngày: riêng từng chức năng (`ai_features`) và chung cho cả tài khoản (`dailyLimitPerUser`, mặc định 100). Ngày tính theo giờ thật Việt Nam. Thao tác không có kết quả dùng được thì hoàn lượt; riêng thử prompt luôn tính. Câu hỏi bị chatbot từ chối vẫn tính lượt.

| Chức năng (`feature`) | Vai trò | Lượt/ngày | Tối đa mỗi lần |
|---|---|---|---|
| `CHAT` hỏi đáp | LEARNER, TUTOR | 30 | 1000 ký tự |
| `GENERATE` tạo đề | TUTOR | 10 | 40 câu |
| `EDIT` sửa đề | TUTOR | 40 | 20 câu |
| `REVIEW` rà soát đề | TUTOR | 10 | 50 câu |
| `REPORT` báo cáo | TUTOR | 10 | 6 bài |
| `PRACTICE` tự luyện | LEARNER | 3 | 20 câu |
| `EXPLAIN` hỏi thêm, giải thích | LEARNER, TUTOR | 20 | 500 ký tự |
| `MATERIAL` soạn học liệu | TUTOR | 20 | 20 câu, nguồn 20.000 ký tự |
| `SUPPORT_REPLY` soạn trả lời | SUPPORT | 100 | 2000 ký tự |
| `SUPPORT_SUMMARY` tóm tắt | SUPPORT | 50 | 2000 ký tự |
| `SUPPORT_TRIAGE` gợi ý phân loại | SUPPORT | 50 | |
| `SUPPORT_FAQ` nháp FAQ | SUPPORT | 20 | 2000 ký tự |

`MATERIAL` và `PRACTICE` không lưu câu hỏi, câu trả lời trong nhật ký AI; chỉ còn số liệu và trạng thái.

Bốn chức năng `SUPPORT_*` luôn chạy provider Mock, dù admin chọn provider nào.

**Ai dùng provider thật.** Phạm vi `TEST_ACCOUNTS` (mặc định): chỉ các tài khoản admin chọn, tài khoản khác nhận bản mô phỏng (`simulated: true`). Phạm vi `EVERYONE`: mọi tài khoản đã đồng ý điều khoản AI. Provider thật lỗi thì báo lỗi, không tự chuyển sang bản mô phỏng.

Mọi chức năng AI, trừ chat, có thể trả, theo thứ tự kiểm tra: `503 AI_DISABLED` (admin tắt AI) hoặc `503 FEATURE_DISABLED` (tắt riêng chức năng); `403 AI_BLOCKED` (admin khóa AI của tài khoản này); `403 AI_CONSENT_REQUIRED` (chưa đồng ý điều khoản AI); `503 AI_DISABLED` với lời báo hết ngân sách (chạm trần chi phí ngày của provider thật); `429 DAILY_LIMIT` (`details.resetAt` là lúc có lượt mới). Bị chặn thì không mất lượt. Mô hình lỗi hoặc quá hạn: `503 AI_UNAVAILABLE`.

Bốn API `/ai/support/*` đọc hội thoại qua care trước khi tính lượt. Người không phụ trách nhận `403 NOT_ASSIGNEE`, care không trả lời thì `503 CARE_UNAVAILABLE`, AI trả lời sai định dạng hoặc nêu con số không có nguồn thì `503 AI_BAD_FORMAT`. Không API nào trong bốn API này gửi tin, đổi yêu cầu hay lưu FAQ.

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| POST | `/api/v1/ai/chat` | LEARNER/TUTOR | `{question ≤1000,conversationId?}` → `{turnId,conversationId,scope,answer,sources:[{type: FAQ\|POLICY,ref,title}] ≤3,related,note:{code,message}\|null,remainingToday,createdAt}`. `scope`: `ANSWERED` trả lời từ nguồn; `NO_DATA` hỏi về nền tảng nhưng chưa có dữ liệu, ghi khoảng trống FAQ; `OUT_OF_SCOPE` ngoài phạm vi, câu từ chối cố định; `UNSURE` không phân loại được, không ghi khoảng trống. Nguồn được tìm trước: AI tắt, tài khoản bị khóa AI, hết lượt, chưa đồng ý điều khoản hoặc lỗi thì vẫn `200` với nguyên văn nguồn và lý do ở `note`. Số điện thoại/email/CCCD bị che trước khi lưu |
| POST | `/api/v1/ai/chat/turns/{id}/feedback` | người hỏi | `{helpful}`; không hữu ích → báo khoảng trống FAQ |
| POST | `/api/v1/ai/chat/turns/{id}/escalate` | người hỏi | "Gặp nhân viên": `{turnIds ≤10,note ≤4000}` → `{ticketId,created}`. Tạo yêu cầu hỗ trợ ở care (nguồn CHATBOT) với các lượt hỏi đáp người dùng đã chọn và mô tả của họ; chưa gọi thì chưa có gì được tạo. Gọi lại cho cùng lượt thì nhận đúng yêu cầu cũ với `created=false`: phần gửi lần này không tới nhân viên và các lượt khác không bị đánh dấu là đã gửi. Lượt của người khác → `403`; có lượt `OUT_OF_SCOPE` → `422 OUT_OF_SCOPE`; quá giới hạn yêu cầu của care → `429` |
| GET | `/api/v1/ai/chat/history?conversationId=` | LEARNER/TUTOR | 50 lượt gần nhất của chính mình |
| POST | `/api/v1/ai/support/reply` | SUPPORT phụ trách yêu cầu | `{ticketId,instruction ≤500,draft? ≤4000}` → `{text,sources:[{type: FAQ\|POLICY,ref,title,text}] ≤3,simulated}`. Có `draft` thì viết lại. Con số chỉ lấy từ nguồn đã dùng, `draft` hoặc `instruction`. Chỉ dẫn không phải việc soạn trả lời → `422 OUT_OF_SCOPE` |
| POST | `/api/v1/ai/support/summary` | SUPPORT phụ trách | `{ticketId,purpose: READ\|HANDOVER\|ADMIN}` → `{text,simulated}` |
| POST | `/api/v1/ai/support/triage` | SUPPORT phụ trách | `{ticketId}` → `{category,priority,simulated}`; `category` trống khi AI đưa nhóm không có thật. Chỉ là gợi ý, không đổi yêu cầu |
| POST | `/api/v1/ai/support/faq` | SUPPORT phụ trách | `{ticketId}` → `{question,answer,tags,simulated}`, không lưu gì. Yêu cầu chưa giải quyết → `409 INVALID_STATUS` |
| GET | `/api/v1/ai/admin/stats?from&to` | ADMIN, SUPPORT | mặc định 30 ngày: `{turns,answered,noData,outOfScope,unsure,helpful,unhelpful,escalated,askers,answeredPercent,selfResolvedPercent,escalatedPercent}`. `answeredPercent` không tính câu ngoài phạm vi. Hai số cuối tính trên lượt `ANSWERED` và `NO_DATA`: tự giải quyết là có trả lời, không bị chê, không gửi nhân viên (chỉ là ước lượng). Tính theo giờ thật: ai-service không theo đồng hồ demo |
| GET | `/api/v1/ai/status` | đã đăng nhập | `{enabled,message,simulated,consentRequired,dailyLimit,usedToday,remainingToday,resetAt,features:[{feature,enabled,dailyLimit,usedToday,remainingToday,maxItems}],heldOperations:[operationId]}`. `enabled` là `false` cả khi tài khoản này bị khóa AI, `message` nói rõ lý do. Các số ngoài `features` tính chung mọi chức năng; `features` chỉ gồm chức năng của vai trò người gọi, `remainingToday` ở đó đã tính cả giới hạn chung. `simulated`: người gọi nhận bản mô phỏng; `consentRequired`: phải đồng ý điều khoản AI trước; `heldOperations`: các thao tác của chính mình còn đang giữ lượt, làm tiếp được dù `remainingToday` là 0 |
| GET/PUT/DELETE | `/api/v1/ai/consent` | LEARNER/TUTOR | sự đồng ý của chính mình: `{textVersion,text[],kind,agreedAt}`; PUT `{kind: ADULT\|GUARDIAN, textVersion}` (`GUARDIAN`: cha mẹ, người giám hộ đồng ý cho con dùng, chỉ dành cho LEARNER, vai trò khác → `400 CONSENT_KIND_NOT_ALLOWED`; `textVersion` là bản vừa đọc, khác bản hiện hành → `409 CONSENT_TEXT_CHANGED`); DELETE rút lại → `204`. Điều khoản đổi thì phải đồng ý lại |
| GET/PUT | `/api/v1/ai/admin/config` | ADMIN | `{provider: OPENAI\|GEMINI\|CLAUDE\|MOCK, model, temperature? 0–2, maxTokens 1–8192, dailyLimitPerUser 1–10000, enabled, rollout: TEST_ACCOUNTS\|EVERYONE, hasMinors, dailyCostLimitUsd?}`; PUT thay toàn bộ, có hiệu lực ngay, mỗi lần lưu ghi lịch sử. `temperature` trống: mô hình tự chọn; Claude không nhận trường này nên không được gửi. `maxTokens` dùng cho chat và thử prompt, chức năng khác có mức riêng. `hasMinors`: hệ thống có người dưới 18 tuổi. `dailyCostLimitUsd` trống: không giới hạn. Trả thêm `costTodayUsd,updatedBy,updatedAt,providers[].keyConfigured`. Khi bật AI: `409 AI_KEY_MISSING`, `409 PRICE_MISSING` (đặt trần mà model chưa có giá), `409 PROVIDER_NOT_ALLOWED` (`details.missing`: `RULES_NOT_CONFIRMED`, `MINORS_NOT_ALLOWED`); cấu hình cũ giữ nguyên |
| GET | `/api/v1/ai/admin/provider-rules` | ADMIN | điều kiện của từng provider: `{provider,minorsRule: NOT_ALLOWED\|GUARDIAN_CONSENT\|SAFEGUARDS\|NONE,termsUrl,reviewedOn,note,confirmedBy,confirmedAt}` |
| PUT | `/api/v1/ai/admin/provider-rules/{provider}` | ADMIN | `{minorsRule,termsUrl?,reviewedOn?,note?,confirmed}`. Provider đang mở cho mọi người mà điều kiện không còn đạt → `409 PROVIDER_NOT_ALLOWED` |
| GET/POST | `/api/v1/ai/admin/test-accounts` · DELETE `/{accountId}` | ADMIN | tài khoản thử. POST `{accountId,adult: true}`: admin xác nhận người dùng tài khoản từ 18 tuổi và chỉ nhập dữ liệu giả |
| GET/POST | `/api/v1/ai/admin/prices` | ADMIN | giá model: `{provider,model,inputUsdPerMillion,outputUsdPerMillion,effectiveFrom?}`, trống ngày thì từ hôm nay; cùng model và ngày thì sửa giá. Trả cả bảng |
| GET/PUT | `/api/v1/ai/admin/features` | ADMIN | mảng `{feature,role,enabled,dailyLimit 1–10000,maxItems?,maxOutputTokens?}`. PUT nhận một hoặc nhiều dòng, trường tùy chọn để trống thì giữ nguyên, trả đủ mọi dòng; vai trò không có chức năng đó → `400 UNKNOWN_FEATURE` |
| POST | `/api/v1/ai/admin/config/test-prompt` | ADMIN | `{prompt ≤4000,provider?,model?,temperature?,maxTokens?,guidance? ≤4000}` → `{maskedPrompt,response}`; có `guidance` thì gửi kèm quy tắc an toàn, để thử một hướng dẫn trước khi lưu; có `provider` thì thử cấu hình chưa lưu, không thì dùng cấu hình đã lưu. Không xét phạm vi và sự đồng ý; vẫn tính lượt, trần chi phí và ghi nhật ký `TEST`. `409 AI_KEY_MISSING`, `409 PRICE_MISSING` (đang đặt trần chi phí mà model thử chưa có giá), `429 DAILY_LIMIT`, `503 AI_DISABLED`, `503 AI_UNAVAILABLE` (`details.reason` là lời báo của provider) |
| GET | `/api/v1/ai/admin/logs?feature=&userId=&status=&provider=&from=&to=&page=0&size=20` | ADMIN | `{items,page,size,total}`, mới nhất trước; `status`: `OK`, `ERROR`, `INVALID` (trả lời sai định dạng), `BLOCKED`; ngày theo giờ Việt Nam, gồm cả hai đầu. Mỗi dòng là một lần gọi mô hình; các lần của cùng một thao tác dùng chung `operationId`. `tokensOut` đã gồm `tokensThinking`. `costUsd` ước tính theo giá có hiệu lực vào ngày gọi, trống khi model chưa có giá. Câu hỏi không tìm thấy nguồn có bước `CHAT_CLASSIFY`. `promptVersion`: phiên bản hướng dẫn đã dùng, trống với thử prompt; `outOfScope`: mô hình từ chối vì ngoài phạm vi. Sau 90 ngày `promptMasked` là chuỗi rỗng, `response` trống, số liệu giữ nguyên |
| GET | `/api/v1/ai/admin/usage/summary?from=&to=` | ADMIN | `{from,to,total,byDay[],byFeature[]}`; mặc định 14 ngày, tối đa 92 ngày. `error` gồm cả `INVALID`; `costUsd` không gồm `unpriced` lượt chưa có giá |
| GET | `/api/v1/ai/admin/usage/errors?from=&to=` | ADMIN | `[{feature,step,provider,status: ERROR\|INVALID,total,lastReason,lastAt}]`, nhiều nhất trước; ngày như `summary` |
| GET | `/api/v1/ai/admin/usage/accounts?from=&to=` | ADMIN | 20 tài khoản bị từ chối nhiều nhất: `[{accountId,total,blocked,outOfScope,blockedByAdmin}]` |
| GET/POST | `/api/v1/ai/admin/blocked-accounts` · DELETE `/{accountId}` | ADMIN | khóa AI của một tài khoản. POST `{accountId,reason ≤500}`, khóa lại thì chỉ đổi lý do; lý do chỉ admin thấy. Có hiệu lực từ lần gọi mô hình tiếp theo, kể cả thao tác đang chạy. Mọi lệnh trả cả danh sách |
| GET/POST | `/api/v1/ai/admin/prompts` | ADMIN | hướng dẫn nội dung của từng chức năng, có phiên bản: `{id,feature,version,guidance,status: DRAFT\|ACTIVE\|ARCHIVED,note,createdBy,createdAt}`. POST `{feature,guidance ≤4000,note?}` → `201` bản nháp; chức năng không có hướng dẫn riêng → `400 UNKNOWN_FEATURE` |
| POST | `/api/v1/ai/admin/prompts/{id}/activate` | ADMIN | dùng phiên bản này, kể cả bản cũ. Hướng dẫn nằm sau quy tắc an toàn và trước mô tả đầu ra, hai phần đó cố định trong code |

**Nội bộ (role SERVICE, cho assessment-service):**

| Method | Path | Ghi chú |
|---|---|---|
| POST | `/api/v1/ai/internal/questions/plan` | `{operationId,userId,role: TUTOR,subject,level,grade?,topics:[{code,name,grade?}] ≤100,message? ≤1000,results?:[{code,percent,trend}],learnerId?}` → `{questionCount,durationMinutes,easy,medium,hard,topics:[{code,weight}],note,simulated}`, `null` là câu không nói tới. Giá trị được đưa về trong giới hạn, mã chủ đề lạ bị bỏ. Lượt dùng được giữ cho lần sinh câu hỏi cùng `operationId`; không có lần nào thì hoàn sau 10 phút. Có `results` thì `message` được để trống và mô hình ưu tiên chủ đề yếu |
| POST | `/api/v1/ai/internal/questions/generate` | `{operationId,userId,role: TUTOR\|LEARNER,spec:{subject,level,grade,topics:[{code,name}],cells:[{topic,difficulty 1–3,count}],message?},avoid?}` → `{items:[{content,options,correct A–D,explanation,topic,difficulty}],missing:[{topic,difficulty,count}],provider,model,simulated}`. Chạy tối đa 150 giây; thiếu câu thì báo trong `missing`. `LEARNER` là tự luyện, tính lượt `PRACTICE`: không ai duyệt câu trước khi học sinh làm, nên mô hình giải lại từng câu mà không thấy đáp án, lệch thì bỏ câu. `400 TOO_MANY_ITEMS`, `400 UNKNOWN_TOPIC`, `409 OPERATION_REPEATED`, `422 OUT_OF_SCOPE`, `503 AI_BAD_FORMAT` |
| POST | `/api/v1/ai/internal/questions/intent` | `{operationId,userId,role: TUTOR,subject,level,grade?,questions:[{ref,topic?,difficulty?}] ≤50,message}` → `{action,refs,simulated}`. Lượt dùng được giữ cho lần sửa cùng `operationId`; `GENERATE` và `REVIEW` là thao tác riêng nên hoàn ngay |
| POST | `/api/v1/ai/internal/questions/edit` | `{operationId,userId,role: TUTOR,subject,level,grade?,topics,action,allowedFields,instruction?,targets:[{ref,content,options,correct,explanation?,topic?,difficulty?}],avoid?}` → `{changes:[target],untouched:[ref],provider,model,simulated}`. `changes` là cả câu, chỉ khác `targets` ở `allowedFields`; mã lạ và thay đổi không dùng được bị bỏ, hỏi lại một lần rồi báo ở `untouched`. Lỗi như `generate`, thêm `400 QUESTION_INCOMPLETE` |
| POST | `/api/v1/ai/internal/questions/review` | như trên, `questions` thay cho `targets`, không có `allowedFields` → `{remarks:[{ref,text}],untouched:[ref],provider,model,simulated}` |
| POST | `/api/v1/ai/internal/questions/explain` | `{operationId,userId,role: LEARNER\|TUTOR,learnerId?,subject,level,grade?,question,chosen? A–D,history? ≤6,message? ≤500}` → `{text,provider,model,simulated}`. Không có `message`: giải thích phương án đã chọn; có `message`: trả lời câu hỏi thêm về đúng câu đó, lạc đề → `422 OUT_OF_SCOPE` |
| POST | `/api/v1/ai/internal/reports/write` | `{operationId,userId,role: TUTOR,learnerId,subject,level,exams 1–6,topics:[{code,name,results,change?,trend}],questions:[câu làm sai] ≤40,instruction? ≤500}` → `{strengths:[{topic,text,evidence}],weaknesses,advice,summary,provider,model,simulated}`. Nhận xét không có căn cứ trong dữ liệu gửi đi hoặc nói về chủ đề chưa đủ dữ liệu bị bỏ |
| POST | `/api/v1/ai/internal/materials/write` | `{operationId,userId,role: TUTOR,kind,subject,level,topic?,ability?,goals?,minutes?,place?,form?,easy?,medium?,hard?,extra?,source?}` → `{text,goals,preparation,parts:[{name,minutes,content,method}],examples,practice,answers,questions:[{type,content,options,correct,explanation,difficulty}],provider,model,simulated}`. Thiếu phần, sai số câu, công thức hỏng hoặc tổng phút lệch quá 10% → hỏi lại một lần rồi `503 AI_BAD_FORMAT`, hoàn lượt; yêu cầu thiếu dữ liệu → `400 MATERIAL_INVALID` |

Có `learnerId` (gia sư gửi bài làm của học sinh) và provider thật đang mở cho mọi người thì học sinh đó cũng phải đã đồng ý điều khoản AI, không thì `403 LEARNER_CONSENT_REQUIRED`.

`operationId` do bên gọi tạo. Mỗi bước của một thao tác chỉ chạy một lần, gửi lại nhận `409 OPERATION_REPEATED`. ai-service chỉ kiểm tra hình thức của câu hỏi; câu gần trùng, công thức lỗi và lời giải nhắc chữ cái do assessment-service cảnh báo khi hiện đề. Cách gọi từng provider: [2026-12-25-ai-provider-check.md](../superpowers/specs/2026-12-25-ai-provider-check.md).

## Notification

| Method | Path | Quyền | Ghi chú |
|---|---|---|---|
| GET | `/api/v1/notifications/me?unreadOnly=&before=` | đã đăng nhập | mới trước, 50 mỗi trang; `before`: id thông báo cuối đã có, trả trang kế tiếp (id không phải của mình thì trả danh sách rỗng) |
| GET | `/api/v1/notifications/me/unread-count` | đã đăng nhập | |
| PATCH | `/api/v1/notifications/{id}/read` | người nhận | |
| POST | `/api/v1/notifications/me/read` | người nhận | đúng một trong hai: `{ids:[1..200 id]}` hoặc `{upTo:id}` (thông báo đó và mọi cái cũ hơn, nên cái mới đến sau vẫn chưa đọc). Trả số thông báo còn chưa đọc. Sai thân → `400 INVALID_READ_SCOPE` |
| GET | `/api/v1/notifications/admin/deliveries?status=PENDING\|FAILED\|SENT&page=` | ADMIN | email của thông báo, mới trước, 50 mỗi trang: `{pending,retrying,failed,items[{noticeId,recipientId,type,title,status,attempts,nextTryAt,sentAt,error,createdAt,returnedAt,returnReason}]}`. `retrying`: trong số đang chờ, đã lỗi ít nhất một lần. Không trả nội dung thông báo |
| POST | `/api/v1/notifications/admin/deliveries/{noticeId}/retry` | ADMIN | thử gửi lại ngay. Đang được gửi thì không đổi gì. Đã gửi được → `409 ALREADY_SENT` |
| POST | `/api/v1/notifications/admin/deliveries/{noticeId}/returned` | ADMIN | `{reason}`: hộp thư gửi nhận được thư báo lỗi cho email này. Email SENT → FAILED với lỗi `RETURNED`, gửi lại được bằng `retry`. Chưa gửi → `409 NOT_SENT` |

Các service không gọi REST để tạo thông báo. Booking, payment và care ghi yêu cầu vào `outbox` trong cùng transaction với thay đổi (`Outbox.notice`), topic Kafka `notification.requests`, khóa là người nhận: `{eventId,type,payload:{noticeId,recipientId,title,body,refType?,refId?}}`, `type` là loại thông báo. Transaction hủy thì không có thông báo; notification-service tắt thì yêu cầu nằm chờ. `noticeId` là khóa duy nhất của một yêu cầu, gửi lặp vẫn chỉ có một thông báo.

Mỗi thông báo có một dòng `deliveries` cho kênh `WEB` (xong ngay khi ghi) và, với loại có hạn, liên quan lịch hoặc tiền (`EmailText`), một dòng `EMAIL`. Email lỗi được thử lại sau 30 giây, 1, 2, 4… tối đa 30 phút, tổng 12 lần rồi chuyển `FAILED`. Mã lỗi: `NO_ACCOUNT`, `NO_EMAIL`, `ACCOUNT_UNAVAILABLE`, `SMTP_LOGIN`, `SMTP_REFUSED`, `TOO_LATE` (nhắc lịch khi buổi đã bắt đầu). Địa chỉ email lấy từ `GET /api/v1/identity/internal/accounts/{id}/email` (SERVICE, trả `{email,role}`) lúc gửi, không lưu và không ghi log. Email không chứa lý do người dùng gõ, địa chỉ hoặc số điện thoại, chỉ dẫn vào trang có kiểm tra quyền. Tài khoản `@demo.giasu.vn` luôn gửi vào Mailpit (`DEMO_MAIL_HOST`), kể cả khi `MAIL_HOST` là máy chủ thật.

**Hạn tính từ thông báo.** Kết quả của mỗi thông báo có email được phát vào topic `notification.events` qua `outbox`, khóa là `noticeId`: `NoticeDelivered` (web đã ghi và máy chủ thư đã nhận email), `NoticeFailed` (hết lượt thử), `NoticeReturned` (admin ghi email bị trả lại), payload `{noticeId,recipientId,at,reason,actorId}`. Booking giữ `noticeId` của thông báo mở hạn 24 giờ nghiệm thu, 24 giờ phản đối vắng và 72 giờ bằng chứng (`deadline_notices`):

- Giao được: hạn = `at` + 24 hoặc 72 giờ. Lần giao đầu tính, sự kiện lặp không đổi hạn.
- Gửi lỗi: hạn vẫn trống, buổi vào danh sách cần xác minh. Gửi lại được thì hạn bắt đầu từ lúc đó.
- Bị trả lại trước hạn: hạn dừng tới khi gửi lại được. Bị trả lại sau khi hệ thống đã tự nghiệm thu hoặc tự xác nhận vắng: kết quả giữ nguyên, tiền bị khóa, buổi vào danh sách cần xác minh.
- Người học tự trả lời, hoặc thông báo được gửi thay bằng cái mới: kết quả của thông báo cũ bị bỏ qua.

Chưa có Springdoc OpenAPI. Xem [bản đồ nghiệp vụ](../architecture/domain-map.md) và [hợp đồng mock](../mock-contract.md).

## Postman

`docs/api/postman/muc3.postman_collection.json`: duyệt gia sư → tìm kiếm → đặt lịch → thanh toán → kiểm tra lịch và thông báo, gồm các ca 400/401/403/409. Cần stack local chạy profile `demo` và Mailpit. Mỗi lần chạy tự đăng ký một gia sư và một học viên mới.

`docs/api/postman/khao-thi-ai.postman_collection.json`: soạn đề có AI → giao → làm → chấm → so sánh → báo cáo, gồm các ca 400/401/403/404/409/422/429. Cần profile `demo` và AI ở chế độ Mock. Mỗi lần chạy để lại hai bài kiểm tra và một báo cáo "Postman: …" trong kỳ học demo của `learner1`, và dùng một lượt tạo đề trong ngày của `tutor1`. Phần 6 hạ hạn mức AI rồi trả lại: nếu dừng giữa chừng, chạy nốt "Admin trả lại hạn mức cũ".

```powershell
postman collection run docs/api/postman/muc3.postman_collection.json
postman collection run docs/api/postman/khao-thi-ai.postman_collection.json
```
