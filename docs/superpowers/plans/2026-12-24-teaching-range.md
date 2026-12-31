# Kế hoạch: phạm vi nhận dạy và địa điểm học theo vị trí

Ngày 2026-12-24, sửa ngày 2027-01-01. **Đã chốt 14 quyết định ở phần 2. Chưa sửa code hay database.** Đã sửa theo phản biện của Codex, sau khi đối chiếu từng ý với code.

**Thay đổi ngày 2027-01-01:** bỏ Vietmap vì không có trả lời về điều kiện sử dụng (hỏi ngày 2026-12-24, nhắc ngày 2026-12-29). Người dùng tự ghim trên bản đồ và tự gõ địa chỉ. MVP không có gợi ý địa chỉ, không có quãng đường và thời gian đi xe máy.

## 1. Tóm tắt

- Gia sư ghim điểm xuất phát và đặt bán kính. Người học chọn chỗ học **ngay lúc tìm**. Hệ thống chỉ hiện gia sư tới được.
- Điều kiện nhận/không nhận dùng **đường chim bay** (Haversine, tính trong PostgreSQL). Không tính quãng đường xe máy.
- Bộ lọc 6 quận hiện tại được thay bằng vị trí và bán kính.
- Bản đồ nền: OpenFreeMap. Địa chỉ do người dùng tự gõ, vị trí do người dùng tự ghim. Không cần khóa API, PostGIS hay service mới.

### Đã có sẵn nên bỏ khỏi phạm vi

| Yêu cầu trong đề bài | Đang có |
|---|---|
| Kết hợp bộ lọc khác, phân trang, sắp xếp | `SearchController` có môn, cấp, hạng, hình thức, lịch và 6 kiểu sắp xếp. Chỉ thêm vị trí và kiểu "gần nhất" |
| Học online không giới hạn vị trí | Mới có một phần. Gợi ý đã đúng, còn tìm kiếm vẫn loại gia sư linh hoạt ngoài khu vực dù tìm online. Phải sửa, xem bảng ở phần 5 |
| Gia sư xem yêu cầu rồi đồng ý hoặc từ chối | `propose` / `reject` trong `PlanController`, từ chối không bị phạt |
| Thông tin riêng chỉ hiện sau khi chốt | `ContactController` đã làm vậy với số điện thoại. Địa chỉ dùng lại điều kiện này |
| Đổi sau thanh toán phải có bên kia đồng ý, hết hạn thì giữ lịch cũ | `slot_changes` đã có luồng hỏi, đồng ý, từ chối, hết hạn 24 giờ. Đổi địa điểm theo cùng khuôn mẫu |
| Báo vắng, chờ 15 phút, phản đối 24 giờ, admin xử lý | `learner-absent`, `dispute`, `cases` đã có. Chỉ thêm một loại vụ việc về địa điểm |
| Đặt học thử | Không có trong code và không thấy trong file yêu cầu, nên không có gì để sửa |

## 2. Các quyết định đã chốt

Người dùng duyệt toàn bộ ngày 2026-12-24. Cột "Quyết định" là phương án áp dụng. Q4 đổi ngày 2027-01-01.

| # | Vấn đề | Phương án đã xét | Quyết định |
|---|---|---|---|
| Q1 | Cơ chế địa bàn hiện tại | (a) thay bằng bán kính; (b) giữ địa bàn; (c) bắt buộc thỏa cả hai | **(a)**. Hai điều kiện cùng lúc dễ mâu thuẫn. Tên phường vẫn lưu để hiển thị |
| Q2 | "5 km" tính theo gì | (a) đường chim bay; (b) quãng đường xe máy | **(a)**. Khớp vòng tròn trên bản đồ và vẫn chạy khi dịch vụ bản đồ hỏng. Giao diện ghi rõ "đường thẳng" |
| Q3 | Bán kính cho phép | Mặc định, nhỏ nhất và lớn nhất | Mặc định **5 km**, chọn từ **2 đến 20 km**, bước 1 km. Không cho 1 km vì tâm tính lệch tối đa khoảng 0,16 km để giấu nhà gia sư |
| Q4 | Nhà cung cấp | Vietmap, Goong, Google, tự chạy OSM | **OpenFreeMap làm nền, người dùng tự ghim và tự gõ địa chỉ.** Ban đầu chọn thêm Vietmap để tìm địa chỉ và tính tuyến, bỏ vì chưa được xác nhận cho lưu tọa độ, hiện trên nền khác và dùng Trial cho web công khai |
| Q5 | Gia sư trực tiếp chưa khai vị trí | (a) ẩn khi tìm học trực tiếp; (b) vẫn hiện kèm nhãn | **(a)**, có nhắc trong trang hồ sơ. Gia sư linh hoạt vẫn hiện khi tìm online |
| Q6 | Gửi duyệt hồ sơ trực tiếp có bắt buộc vị trí không | Có / không | **Có**. Đúng hướng GS09 (đang là Đề xuất) và `docs/api/README.md`; code hiện chưa kiểm tra |
| Q7 | Đổi địa điểm sau thanh toán vượt phạm vi | (a) chặn; (b) cảnh báo, gia sư tự quyết | **(b)**. Gia sư đồng ý là đủ, từ chối không bị phạt |
| Q8 | Gia sư không tìm được địa chỉ, hoặc nơi học không an toàn | (a) báo như người học vắng; (b) mở vụ việc riêng | **(b)**. Báo vắng sẽ tự khóa buổi và phát sinh phạt 50% sau 24 giờ, trái AT01. Vụ việc thì chưa phạt ai cho tới khi admin kết luận |
| Q9 | Gia sư xem địa chỉ sau khi kỳ học đóng | (a) vẫn xem như số điện thoại; (b) chỉ còn phường | **(b)** |
| Q10 | Thông báo nhắc lịch (NH01 yêu cầu kèm địa chỉ) | (a) ghi địa chỉ; (b) ghi phường và mở buổi học để xem | **(b)**. Tránh chép địa chỉ nhà sang notification-service và email. Cần sửa câu NH01 |
| Q11 | Khóa phạm vi vào lúc nào | (a) gửi yêu cầu; (b) gia sư nhận; (c) thanh toán | **(b)**. Kiểm tra khi gửi và khi gia sư nhận. Nếu phạm vi vừa bị thu hẹp thì cảnh báo, gia sư tự quyết. Thanh toán không kiểm tra lại, tránh thu tiền rồi mới từ chối |
| Q12 | Mã phường chuẩn trong địa chỉ người học | (a) nhập đủ danh mục toàn quốc; (b) lưu tên phường, tỉnh kèm mã Vietmap trả về; (c) chỉ lưu tên | **(c)**. Ban đầu chọn (b), đổi lại cùng ngày sau khi bước 0 cho thấy mã của Vietmap không phải mã nhà nước và không chức năng nào dùng tới |
| Q13 | Chọn học trực tiếp mà chưa nhập địa điểm | (a) yêu cầu chọn địa điểm trước khi hiện kết quả; (b) hiện tất cả kèm nhãn "chưa kiểm tra phạm vi" | **(a)**. Đúng mục tiêu biết ngay ai tới được. Không chọn hình thức thì vẫn xem được mọi gia sư |
| Q14 | Đổi địa điểm áp dụng cho | (a) mọi buổi trực tiếp chưa học của kỳ; (b) từng nhóm giờ; (c) từng buổi | **(a)** cho MVP |

## 3. Quy tắc nghiệp vụ bị ảnh hưởng

Các file DOCX chưa được sửa. Cần cập nhật:

| Quy tắc | Hiện ghi | Ảnh hưởng |
|---|---|---|
| KV01, KV02 | Gia sư chọn các mã xã/phường | Mâu thuẫn với Q1. Đổi thành vị trí và bán kính; giữ câu "không ảnh hưởng kỳ đã chốt" |
| MAP01 | Chọn tỉnh, địa bàn trước, rồi nhập số nhà và ghim | Bỏ bước chọn địa bàn: ghim trên bản đồ, rồi tự gõ số nhà, phường, tỉnh. Không lưu mã phường (Q12), nên bỏ yêu cầu về mã địa bàn |
| MAP02 | Chỉ thanh toán khi mã địa bàn thuộc phạm vi | Đổi điều kiện thành khoảng cách không vượt bán kính, và đổi thời điểm kiểm tra theo Q11 |
| MAP03 | Không coi ghim là địa chỉ đã xác minh | Giữ nguyên |
| MAP04, MAP05, CL03 | Đổi sau thanh toán cần hai bên đồng ý, kiểm tra lại phạm vi, lưu lịch sử | Khớp. Địa điểm cố định từ lúc gửi yêu cầu nên thuộc luôn phiên bản kế hoạch đã trả tiền. Mỗi lần đổi lưu nơi cũ, nơi mới và các buổi bị đổi. Q7 làm rõ trường hợp vượt phạm vi |
| AT01 | Không tự phạt chỉ từ một báo cáo | Khớp với Q8 (b) |
| P01, GS01, KN01, GH05 | Dùng chữ "địa bàn" | Đổi cách gọi thành "vị trí học" hoặc "phạm vi nhận dạy" |
| GS09, NH01 | Xem Q6, Q10 | Sửa theo Q6, Q10 |
| Tài liệu kiến trúc | Leaflet; địa bàn nằm trong DB | Đổi thành MapLibre GL, xem phần 4 |

KV01 yêu cầu xã/phường theo danh mục mới, còn code đang dùng 6 quận cũ. Kế hoạch này xử lý luôn điểm lệch đó.

## 4. Chọn công nghệ

### Dịch vụ bản đồ

Số liệu đọc từ trang chính thức ngày 2026-12-24. Chỉ dùng OpenFreeMap, các dịch vụ còn lại giữ để tham khảo.

| | Miễn phí | Phù hợp | Vướng mắc |
|---|---|---|---|
| Vietmap | 60.000 giao dịch, không cần thẻ | Có xe máy cho Route và Matrix. Trả cả địa chỉ cũ và mới. | **Bản đồ nền bị tắt ở gói miễn phí**, muốn bật phải liên hệ hỗ trợ hoặc nâng cấp. Giới hạn ngày ghi không thống nhất: tài liệu 500, trang chủ 1.500 mỗi API. Không tìm thấy quy định lưu kết quả, hiện kết quả trên nền khác và thời hạn gói miễn phí |
| Goong | 100 USD, cấp một lần; 1.000 lượt/ngày | Dữ liệu Việt Nam | `docs.goong.io` lỗi chứng chỉ nên chưa xác nhận được API xe máy. Lấy chi tiết địa điểm khá đắt (7 USD/1.000) |
| Google | Theo từng loại: Autocomplete 10.000/tháng, tuyến xe máy 1.000/tháng | Xe máy hỗ trợ Việt Nam | Cần bật thanh toán. Tọa độ chỉ được lưu 30 ngày, không hợp với việc lưu địa điểm theo hợp đồng. Không dùng chung với bản đồ khác |
| OSM công cộng | Có | Bản đồ nền | Nominatim cấm gợi ý khi gõ và giới hạn 1 lượt/giây. Không cam kết hoạt động |
| **OpenFreeMap** | Không giới hạn, không cần khóa | Bản đồ nền cho MapLibre | Không có tìm địa chỉ hay chỉ đường; không cam kết hoạt động, có thể ngừng bất kỳ lúc nào |

Dùng **MapLibre GL** thay Leaflet vì OpenFreeMap cung cấp bản đồ vector. Đây là dependency mới duy nhất: `maplibre-gl`.

### Tính khoảng cách

| | Đánh giá |
|---|---|
| **Haversine bằng hàm SQL** | Chọn. Lọc, đếm, phân trang và sắp xếp trong cùng một câu truy vấn. Dữ liệu demo có 57 tài khoản gia sư |
| Lọc khung tọa độ trước | Chưa cần. Thêm khi có hàng chục nghìn gia sư |
| PostGIS | Không chọn. Phải đổi image `postgres:17-alpine` đang chạy trên EC2 mà chưa có lợi ích rõ |

### Hiện khoảng cách

Thẻ gia sư, trang gia sư và yêu cầu học đều ghi "Cách khoảng 3 km (đường thẳng)". Không gọi dịch vụ tính tuyến. Gia sư mở chỉ đường bằng ứng dụng bản đồ của họ sau khi kỳ học chốt.

## 5. Thiết kế

### Trách nhiệm từng service

| Service | Việc |
|---|---|
| tutor-service | Giữ điểm xuất phát và bán kính. Tính khoảng cách |
| identity-service | Sổ địa chỉ của người học |
| booking-service | Lưu bản chụp địa điểm, kiểm soát ai được xem, xử lý đổi địa điểm. Hỏi tutor-service về khoảng cách |
| payment, assessment, care, ai | Không đổi. AI không được nhận địa chỉ (P17) |

### Database

Số phiên bản migration dưới đây đúng với nhánh `feature/profile-redesign` ngày 2027-01-01. Xem lại số tiếp theo trước khi tạo file.

**tutor-service, `V13__travel_range.sql`**
- `tutor_profiles`: thêm `origin_lat`, `origin_lng`, `origin_label`, `origin_ward`, `origin_province`, `travel_radius_km` (2–20). Tọa độ và bán kính cùng có hoặc cùng trống.
- `match_lat`, `match_lng`: cột tự sinh, làm tròn theo lưới 0,002 độ, lệch tối đa khoảng 0,16 km. Vòng tròn trên bản đồ, tìm kiếm và đặt học đều dùng tâm này.
- Hàm `distance_km(lat1, lng1, lat2, lng2)`.
- Giữ `areas`, `tutor_areas` để không mất dữ liệu. `ProfileStore.upsert` hiện xóa rồi ghi lại `tutor_areas`, nên phải bỏ đoạn này trước khi bỏ `areaCodes` khỏi API.

**identity-service, `V10__saved_addresses.sql`**
- `saved_addresses`: `id`, `account_id`, `name` ("Nhà", "Nhà bà"), `line`, `detail` (tầng, căn hộ, chỉ đường), `ward`, `province`, `lat`, `lng`, `is_default`, thời gian.
- Mỗi tài khoản có tối đa một địa chỉ mặc định (unique index có điều kiện) và tối đa 10 địa chỉ.

**booking-service, `V14__study_places.sql`**
- `study_places`: `id`, `plan_id`, `line`, `detail`, `ward`, `province`, `lat`, `lng`, `straight_km`, `radius_km`, `created_at`. Chỉ thêm, không sửa, nên đây chính là snapshot.
- `plans.place_id`, `sessions.place_id`, `slot_changes.to_place_id`.
- `place_changes`: `id`, `plan_id`, `requested_by`, `to_place_id`, `effective_from`, `status`, `decline_reason`, `expires_at`, `created_at`, `decided_at`. Người trả lời luôn là gia sư của kỳ.
- `place_change_items`: `change_id`, `session_id`, `old_place_id`, ghi khi đề nghị được áp dụng.
- `cases.kind`: thêm `PLACE` vào ràng buộc hiện có.
- **Mỗi kỳ chỉ có một đề nghị đang mở**, tính chung `slot_changes` (`PENDING`, `AWAITING_PAYMENT`) và `place_changes`. Kiểm tra khi đang khóa dòng `plans`.

### API

| Method | Đường dẫn | Quyền | Ghi chú |
|---|---|---|---|
| GET/PUT | `/api/v1/tutors/me/travel-range` | TUTOR | Sửa được cả khi hồ sơ đã duyệt; `PUT /me/profile` hiện khóa hồ sơ đã duyệt |
| GET, **POST** | `/api/v1/tutors/search`, `/recommendations` | công khai | Thêm `lat`, `lng`, `sort=NEAREST`; bỏ `area`. Có vị trí thì web gửi POST dạng form, dùng chung code đọc tham số. GET kèm tọa độ trả 400 |
| POST | `/api/v1/tutors/{id}/travel` | công khai | Khoảng cách đường thẳng tới một chỗ học. Chỉ với gia sư đang hiện công khai |
| POST | `/api/v1/tutors/internal/{id}/travel` | SERVICE | Cho booking: trong phạm vi hay không, số km. Không trả vị trí gia sư |
| GET/POST/PUT/DELETE | `/api/v1/identity/me/addresses` | LEARNER | Chỉ địa chỉ của chính mình |
| POST | `/api/v1/bookings/plans`, `/plans/{id}/renew` | LEARNER | Thêm `place`, bắt buộc khi học trực tiếp |
| POST | `/api/v1/bookings/plans/{id}/slot-changes` | như cũ | Đổi sang trực tiếp: người học gửi kèm `place`. Gia sư chỉ đề nghị được khi kỳ đã có địa điểm, và dùng nơi đó |
| POST | `/api/v1/bookings/plans/{id}/place-changes` | LEARNER | Kỳ đang học |
| POST | `/api/v1/bookings/place-changes/{id}/accept`, `/decline`, `/cancel` | gia sư trả lời, người học hủy | |
| POST | `/api/v1/bookings/sessions/{id}/place-problem` | TUTOR | Lý do: không tìm được địa chỉ (sau khi bấm bắt đầu và chờ 15 phút) hoặc không an toàn (báo được ngay). Mở vụ việc `PLACE` |
| GET | `/api/v1/bookings/internal/availability/tutors` | SERVICE | Thêm `mode`, xem lỗi có sẵn bên dưới |

Lỗi mới: `PLACE_REQUIRED`, `OUT_OF_TRAVEL_RANGE`, `TRAVEL_RANGE_NOT_SET`, `CHANGE_PENDING`.

**Lỗi có sẵn cần sửa cùng:** lọc theo lịch chưa xét hình thức, nên gia sư linh hoạt chỉ rảnh online vẫn hiện khi tìm học trực tiếp, đến lúc đặt mới báo lỗi. Thêm `mode` vào API lịch nội bộ.

### Vị trí ảnh hưởng tới kết quả thế nào

| Người học chọn | Gia sư chỉ online | Gia sư chỉ trực tiếp | Gia sư linh hoạt |
|---|---|---|---|
| Online | Hiện | Ẩn | Hiện, không xét khoảng cách |
| Trực tiếp | Ẩn | Hiện nếu trong phạm vi | Hiện nếu trong phạm vi |
| Không chọn | Hiện | Hiện, không ghi khoảng cách | Hiện, không ghi khoảng cách |
| Gợi ý, chấp nhận cả hai hình thức | Hiện với online | Hiện nếu trong phạm vi | Ngoài phạm vi thì chỉ gợi ý online và ghi rõ |

### Luồng

1. **Tìm:** chọn "Trực tiếp" thì hiện ô "Địa điểm học". Chọn từ sổ địa chỉ, ghim trên bản đồ hoặc dùng GPS. Khách chưa đăng nhập vẫn dùng được, chỉ không lưu.
2. **Lọc:** theo bảng trên. Chọn "Trực tiếp" mà chưa có địa điểm thì hiện lời mời chọn địa điểm, chưa hiện kết quả (Q13).
3. **Gửi yêu cầu:** địa điểm điền sẵn từ lúc tìm, người học gõ thêm số nhà, đường, phường, tỉnh. Booking hỏi tutor-service để kiểm tra lại; vượt phạm vi thì trả lỗi. Lưu `study_places`.
4. **Gia sư xem:** phường, tỉnh, khoảng cách. Chưa thấy số nhà, ghi chú hay tọa độ. Khi bấm nhận, hệ thống kiểm tra lại phạm vi và cảnh báo nếu đã vượt (Q11).
5. **Thanh toán:** trang xác nhận hiện địa chỉ đầy đủ cho người học. Địa điểm không sửa được sau khi gửi yêu cầu; muốn đổi thì hủy và gửi lại.
6. **Chốt:** buổi học nhận `place_id` của kỳ. Gia sư thấy địa chỉ đầy đủ và nút mở chỉ đường.
7. **Đổi địa điểm sau thanh toán:** người học đề nghị, hệ thống tính lại khoảng cách. Gia sư đồng ý thì áp dụng cho mọi buổi trực tiếp chưa học: `SCHEDULED` từ ngày áp dụng, và `CANCEL_REPORTED`, `MAKEUP_PENDING`, `LOCKED` bất kể ngày, vì giờ cũ của chúng có thể đã qua. Hết 24 giờ hoặc tới buổi đầu bị ảnh hưởng thì giữ nơi cũ.
8. **Gia hạn trực tiếp:** điền sẵn địa điểm hiện tại của kỳ cũ (`plans.place_id`), kiểm tra lại với bán kính hiện tại.
9. **Có vấn đề về địa điểm:** gia sư báo, buổi chuyển `DISPUTED`, tiền giữ nguyên và không phạt ai. Admin xem địa chỉ đã chụp, lịch sử đổi và bằng chứng rồi kết luận. Vì gia sư là người báo, vụ việc này không áp dụng gợi ý "gia sư không nộp bằng chứng thì xử cho người học".

Hủy buổi và hoàn tiền không đổi.

### Giao diện

- Bản đồ dùng nhãn `name:vi`, chỉ mở trong vùng đất liền và đảo gần bờ, không cho thu nhỏ quá mức tỉnh (phần 10). Giữ dòng ghi nguồn mà MapLibre tự thêm.
- Component chung `PlacePicker`: bản đồ có ghim cố định ở giữa (kéo bản đồ để chọn), nút tới nhanh Hà Nội, Đà Nẵng, TP.HCM, nút "Vị trí hiện tại", các ô gõ địa chỉ, phường, tỉnh. Lúc tìm kiếm chỉ cần ghim; phường và tỉnh bắt buộc khi lưu địa chỉ, đặt học và khai phạm vi. Điện thoại mở toàn màn hình, máy tính mở popup.
- Gia sư: thêm vòng tròn phạm vi, thanh trượt kèm ô nhập số km. Dùng ở các bước tạo hồ sơ và trang hồ sơ đã duyệt.
- Người học: mục "Địa chỉ học" ở `/learner/profile`; ô địa điểm trong `SearchForm` và `RequestWizard`.
- Bỏ địa bàn ở mọi nơi đang dùng: trang chủ (số khu vực, thẻ gia sư), tìm kiếm, gợi ý, chi tiết gia sư, form hồ sơ, admin duyệt hồ sơ, `catalog.ts`, `types/api.ts`.
- `api.ts` nhận thêm dữ liệu dạng form. `useLoad` tải lại khi địa điểm đổi, về trang đầu và bỏ phản hồi cũ.
- Bản đồ chỉ tải khi mở. Ghim được bằng bàn phím: phím mũi tên di chuyển, `+`/`-` phóng to thu nhỏ.
- Cập nhật `DESIGN.md` cùng commit.

### Bảo vệ vị trí

- **Vị trí gia sư:** người ngoài có thể thử nhiều điểm tìm kiếm để dò ra nhà. Vì vậy mọi phép tính dùng tọa độ đã làm tròn; dò kỹ nhất cũng chỉ ra một ô khoảng 220 m. API công khai chỉ trả khoảng cách làm tròn 1 km và tên phường.
- **Vị trí người học:** không nằm trong URL, vì URL đi vào log và lịch sử trình duyệt. Web giữ trong `sessionStorage` và xóa khi đăng xuất hoặc đổi tài khoản; link chia sẻ kết quả tìm kiếm không kèm vị trí. Đây là ngoại lệ của quy tắc "bộ lọc nằm trong URL" trong `DESIGN.md`.
- **Ai xem được gì:** tách hai kiểu dữ liệu, *khu vực* (phường, khoảng cách) và *địa chỉ đầy đủ*. Danh sách kỳ học và API nội bộ không bao giờ có địa chỉ đầy đủ. Gia sư xem khi kỳ đã chốt và chưa đóng (Q9). Admin chỉ xem khi kỳ có vụ việc.
- Địa chỉ và tọa độ không ghi vào log, sự kiện Kafka hay thông báo. OpenFreeMap chỉ nhận yêu cầu tải ô bản đồ từ trình duyệt: họ biết IP và vùng đang xem, không nhận tên, địa chỉ hay điểm đã ghim.

### Khi bản đồ nền lỗi

Vẫn chọn được bằng địa chỉ đã lưu hoặc GPS, chỉ mất phần ghim và vòng tròn. Lọc, tính khoảng cách và đặt lịch không phụ thuộc bên ngoài.

## 6. Dữ liệu cũ và demo

- **Gia sư thật:** không tự suy ra nhà từ quận. Để trống và nhắc khai (Q5).
- **Dữ liệu trực tiếp cũ chưa có địa điểm**, xử lý theo trạng thái:

| Trạng thái | Xử lý |
|---|---|
| `REQUESTED` | Gia sư không nhận được; hướng dẫn người học hủy và gửi lại kèm địa điểm |
| `PROPOSED`, hoặc đổi sang trực tiếp đang chờ đóng tiền | Chạy tiếp như cũ, kể cả khi báo tiền đến muộn. Sau khi chốt, người học bổ sung địa điểm |
| Đổi sang trực tiếp đang `PENDING` | Không đồng ý được; gửi lại đề nghị kèm địa điểm |
| Đang học | Giao diện ghi "Chưa có địa điểm trên hệ thống". Người học bổ sung qua luồng đổi địa điểm |
| Đã đóng | Giữ nguyên, để trống |

- **Demo:** thêm `R__demo_tutors_travel.sql`, gán tọa độ và bán kính theo quận đang có, chỉ khi còn trống. Tên này giúp Flyway chạy sau hai file demo gia sư hiện tại. Thêm vài địa chỉ mẫu cho người học demo.
- **Triển khai:** migration chỉ thêm bảng, cột, hàm và nới một ràng buộc. Backend và web phải lên cùng phiên bản, vì web cũ chưa gửi `place` khi đặt học trực tiếp. Sao lưu database trước khi cập nhật EC2. Bản cũ vẫn chạy được trên schema mới nếu phải quay lại, nhưng sẽ không hiểu vụ việc loại `PLACE`.

## 7. Trường hợp biên và rủi ro

| Trường hợp | Xử lý |
|---|---|
| Khoảng cách đúng bằng bán kính | Chấp nhận |
| Gia sư thu hẹp bán kính sau khi đã nhận yêu cầu | Kỳ đã chốt hoặc đang chờ thanh toán giữ nguyên. Yêu cầu chưa nhận: cảnh báo, gia sư tự nhận hoặc từ chối |
| Người học xóa địa chỉ đã lưu | Kỳ học không đổi vì có bản chụp riêng |
| Đổi địa điểm khi đang có đề nghị đổi giờ hoặc chờ đóng tiền | Từ chối với `CHANGE_PENDING`. Nếu không chặn, tiền đến muộn sẽ áp dụng lại địa điểm cũ |
| Đổi địa điểm cùng lúc với chọn lịch bù hoặc đóng phạt | Khóa từng buổi bị ảnh hưởng và đọc lại trạng thái trước khi cập nhật |
| Phụ huynh ở xa đặt cho con | GPS chỉ là tiện ích, không bắt buộc |
| Từ chối quyền GPS hoặc GPS lệch | Vẫn ghim trên bản đồ được |
| Tọa độ ngoài Việt Nam, sai kiểu | Trả 400 |
| Người dùng gõ tên phường cũ | Vẫn nhận. Hệ thống tính bằng ghim, chữ chỉ để hiển thị |
| Ghim và địa chỉ chữ không khớp | Hiện cả hai để người học kiểm tra trước khi gửi; không tự xác minh (MAP03) |
| Gần theo đường thẳng nhưng phải qua sông | MVP không phát hiện được. Giao diện ghi rõ "đường thẳng", gia sư tự cân nhắc khi nhận |
| Hai buổi liên tiếp ở hai nơi xa nhau | MVP giữ khoảng nghỉ 60 phút, gia sư tự cân nhắc |
| Địa chỉ giả, không tìm được nhà, nơi học không an toàn | Báo qua `place-problem`, mở vụ việc, chưa phạt ai (Q8, AT01) |

**Rủi ro lớn nhất**
1. Người dùng ghim sai chỗ vì không có ô tìm địa chỉ. Hiện cả ghim và địa chỉ chữ để kiểm tra trước khi gửi.
2. OpenFreeMap có thể ngừng mà không báo trước. Đặt địa chỉ style ở một chỗ để đổi nhanh.
3. OpenFreeMap để nguyên thì ghi "South China Sea 南海" và hiện "Tam Sa" ở Hoàng Sa. Phải ép nhãn tiếng Việt và giới hạn vùng xem, xem phần 10.

## 8. Các bước thực hiện

Mỗi bước là một commit chạy được, kèm test và tài liệu của chính bước đó (`DESIGN.md`, `docs/api/README.md`). Chỉ đưa lên EC2 sau khi xong bước 6.

- [x] **0. Kiểm tra điều kiện.** OpenFreeMap đạt, Vietmap bỏ ngày 2027-01-01. Kết quả ở phần 10.
- [x] **1. `PlacePicker`.** Component bản đồ với `maplibre-gl`, ép nhãn tiếng Việt. *Xong khi: chọn được vị trí bằng ghim, bàn phím và GPS; chặn tải bản đồ vẫn dùng được GPS.*
- [x] **2. Phạm vi của gia sư.** Migration, API `travel-range`, màn hình hồ sơ, seed demo. *Xong khi: gia sư đã duyệt sửa được phạm vi; API công khai không có tọa độ.*
- [x] **3. Tìm kiếm và gợi ý.** `SearchController`, `Recommender`, `SecurityConfig` (cho phép POST), lọc lịch theo hình thức, `api.ts`, `useLoad`, form, thẻ, sắp xếp gần nhất; bỏ địa bàn ở mọi nơi. *Xong khi: đúng bảng hành vi ở phần 5; phân trang và tổng số khớp.*
- [ ] **4. Sổ địa chỉ.** Migration, API và mục trong hồ sơ người học. *Xong khi: người khác không đọc hoặc sửa được; đăng xuất xóa vị trí đang nhớ.*
- [ ] **5. Đặt học, gia hạn và đổi sang trực tiếp.** Migration, kiểm tra khi gửi và khi nhận, bản chụp, phân quyền xem, dữ liệu cũ theo trạng thái. *Xong khi: không còn đường nào tạo buổi trực tiếp mới mà thiếu địa điểm; gia sư không thấy số nhà trước khi chốt.*
- [ ] **6. Đổi địa điểm và vụ việc `PLACE`.** `place_changes`, hết hạn trong `HoldJobs`, thêm mốc vào `HoldSchedule.nextDue` cho đồng hồ demo, giao diện hai bên và admin. *Xong khi: chỉ buổi chưa học bị đổi; báo sai địa chỉ không gây phạt.*
- [ ] **7. Kiểm tra cuối.** `domain-map.md`, `flows.md`, `erd.md`; danh sách câu cần sửa trong DOCX; thử toàn luồng trên điện thoại và máy tính.

Bước 4 độc lập với 2 và 3. Bước 5 cần bước 1 và 2.

### Test cần có

- **Khoảng cách:** hai điểm biết trước, trùng điểm, đúng biên, ngoài biên, hai phía ranh giới ô lưới, tìm kiếm và đặt lịch cho cùng kết quả.
- **Tìm kiếm:** đủ các ô của bảng hành vi, kết hợp từng bộ lọc cũ, gia sư trong phạm vi nhưng chỉ rảnh online, gia sư chưa khai vị trí, sắp xếp gần nhất ổn định giữa các trang, GET kèm tọa độ bị từ chối. Cập nhật `TutorApiPostgresTest`, `search-params.test.ts`, `filter-labels.test.ts`.
- **Gợi ý:** `RecommenderTest` đổi từ địa bàn sang trong/ngoài phạm vi, trọng số giữ nguyên.
- **Riêng tư:** gia sư, người học, người ngoài và admin nhận đúng trường ở từng trạng thái kỳ; phản hồi công khai không có `origin_*`; dò nhiều điểm liên tiếp không ra vị trí chính xác hơn ô lưới; danh sách, sự kiện và thông báo không có địa chỉ.
- **Đặt học:** thiếu địa điểm, frontend gửi khoảng cách giả, tutor-service lỗi, sửa sổ địa chỉ sau khi đặt.
- **Đổi địa điểm:** đồng ý, từ chối, hết hạn, đồng ý hai lần cùng lúc, bị chặn khi có đề nghị khác, tiền chênh đến muộn hoặc báo lặp, đồng thời với chọn lịch bù và đóng phạt, đồng hồ demo dừng đúng mốc.
- **Vụ việc địa điểm:** không sinh khoản phạt hay đề xuất vi phạm; tiền được giữ tới khi kết luận.
- **Đổi hình thức:** cập nhật `MakeupPostgresTest`; gia sư không đề nghị được khi kỳ chưa có địa điểm.
- **Nâng cấp:** chạy migration trên database có đủ các trạng thái cũ ở phần 6.
- **Thanh toán:** chạy lại test hiện có, số tiền không đổi.
- Test PostgreSQL phải chạy với Docker bật.

## 9. Để sau MVP

- Gợi ý địa chỉ, tự điền phường, quãng đường và thời gian đi xe máy, khi có nhà cung cấp cho phép lưu và hiện kết quả trên OpenFreeMap. Khi đó cần thêm giới hạn tần suất theo IP người dùng.
- Nhiều điểm xuất phát, giới hạn theo thời gian di chuyển.
- GPS check-in làm bằng chứng.
- Cảnh báo hai buổi liên tiếp quá xa nhau.
- Đối chiếu ghim với ranh giới phường, nhập danh mục phường toàn quốc.
- Nhật ký truy cập địa chỉ của admin.
- Xóa hẳn bảng `areas`, `tutor_areas`.

## 10. Bước 0: kiểm tra điều kiện

### Đã kiểm tra ngày 2026-12-24

| Việc | Kết quả |
|---|---|
| EC2 và máy local gọi Vietmap khi chưa có khóa | Tới được máy chủ, trả 401. Từ EC2 mất khoảng 0,5–0,9 giây, nằm trong timeout 2 giây |
| EC2 và máy local tải style OpenFreeMap | Trả 200 |
| Điều khoản OpenFreeMap | Miễn phí, không giới hạn lượt, cho dùng thương mại. Bắt buộc ghi nguồn. Có thể ngừng mà không báo trước |
| Bản đồ mức phố ở TP.HCM | Tên đường tiếng Việt đầy đủ, đủ để ghim |
| Tên biển đảo, để nguyên style | **Không đạt.** Biển Đông ghi "South China Sea 南海", các nước ghi tiếng Anh |
| Tên biển đảo, ép nhãn `name:vi` | Ghi "Biển Đông", "Việt Nam", "Trường Sa". Riêng Hoàng Sa vẫn hiện "Tam Sa" và hai tên chữ Hán |
| Điều khoản lưu kết quả và hiện trên nền khác của Vietmap | Không tìm thấy. Trang chính sách riêng tư không nói tới API. Form đăng ký có nhắc "Điều khoản dịch vụ" nhưng không tìm ra văn bản |
| Điều kiện dùng thử | Form đăng ký cấm dùng tài khoản dùng thử trong "môi trường vận hành chính thức", vi phạm có thể bị khóa. Chưa rõ web demo trên EC2 có bị tính không |
| Hạn mức | Console ghi 1.500 lượt/ngày cho mỗi API, số dư 60.000 lượt |
| Bốn API bằng khóa thật, từ máy local | Đều chạy. Gợi ý 0,2–0,7 giây; chi tiết địa điểm, tra ngược, tuyến xe máy khoảng 0,13 giây |
| 10 địa chỉ thử, chỉ xét gợi ý đầu tiên | 9 địa chỉ ra đúng nơi hoặc đúng khu cần tìm, gồm hẻm, chung cư và địa chỉ có quận cũ. "Phường Thảo Điền Thủ Đức" ra Phường An Khánh, nhưng ghim nằm ở Thủ Thiêm, cách Thảo Điền vài km |
| Mã phường, tỉnh của Vietmap | **Không phải mã nhà nước.** TP.HCM là 12, Hà Nội là 11, trong khi mã nhà nước là 79 và 01. Vì vậy Q12 đổi sang chỉ lưu tên |

**Cách xử lý biển đảo:** ép nhãn tiếng Việt, đặt `maxBounds` khoảng kinh độ 102–109,6, vĩ độ 8–23,5 và `minZoom` 9. Vùng này có đất liền, Phú Quốc, Côn Đảo, Phú Quý; không chạm khu vực có nhãn sai. Kiểm tra lại khi làm `PlacePicker`.

### Vietmap: đã bỏ ngày 2027-01-01

Đã đăng ký, có khóa và gọi thử được bốn API. Đã hỏi `maps.info@vietmap.vn` ngày 2026-12-24 và nhắc ngày 2026-12-29 về việc lưu tọa độ, hiện trên nền khác và dùng Trial cho web công khai, chưa có trả lời. Nếu sau này họ đồng ý bằng văn bản thì xét lại ở phần 9. `VIETMAP_API_KEY` trong `.env` không còn dùng.

## Nguồn

- Vietmap: [tổng quan và chi phí](https://maps.vietmap.vn/docs/map-api/overview/), [giới hạn](https://maps.vietmap.vn/docs/map-api/console/usage-limitation/), [Route v4](https://maps.vietmap.vn/docs/map-api/route-version/route-v4/), [bản đồ nền](https://maps.vietmap.vn/docs/map-api/tilemap/), [bảng giá](https://maps.vietmap.vn/web)
- Goong: [bảng giá](https://goong.io/pricing-plans/), [hỏi đáp](https://goong.io/faq-en/)
- Google: [bảng giá](https://developers.google.com/maps/billing-and-pricing/pricing), [điều khoản](https://cloud.google.com/maps-platform/terms/maps-service-terms), [vùng hỗ trợ xe máy](https://developers.google.com/maps/documentation/routes/coverage-two-wheeled)
- OSM: [Nominatim](https://operations.osmfoundation.org/policies/nominatim/), [bản đồ nền](https://operations.osmfoundation.org/policies/tiles/); [OpenFreeMap](https://openfreemap.org/)
