# Kế hoạch giai đoạn 3: nâng cấp luồng học tập

Nguồn yêu cầu: `task.md`, mục "Giai đoạn 3" (01–08). Nhánh `feature/phase-3-classroom`, tách từ `develop` (8f0b630).

## Nguyên tắc

- Cuộc gọi vẫn là Google Meet. Phòng video tích hợp thuộc giai đoạn 8.
- Không đổi quy tắc tiền, phạt, EXP, hạn 24 giờ. Điểm danh chỉ là thông tin: thiếu điểm danh không bao giờ gây phạt, hoàn tiền hay mất EXP.
- Mọi mốc giờ do máy chủ ghi bằng `app_now()`/`AppTime`. Web không gửi giờ của máy người dùng.
- Dùng lại `SessionActions`, `ReportBox`, `SessionPlace`, `ContactCard`, `Gradebook`. Không thêm thư viện.
- Migration mới của booking là `V21`. Không sửa `V1`–`V20`.

## Quyết định người dùng đã chốt

1. **Học thử:** miễn phí, 60 phút. Gia sư tự bật. Mỗi cặp người học–gia sư một lần, mỗi người học tối đa 3 buổi trong 30 ngày. Không tiền, không EXP, không nhận xét công khai, không phạt; chỉ giữ chỗ trong lịch. Không động vào payment-service.
2. **Di chuyển:** chỉ cảnh báo gia sư. Ước tính nội bộ từ khoảng cách đường thẳng giữa hai nơi học, không gọi dịch vụ bản đồ, không chặn ai. Thiếu vị trí thì nói không ước tính được. Khoảng nghỉ 60 phút giữ nguyên.
3. **Quên bắt đầu:** khi cả hai đã báo có mặt và đã hết giờ học, gia sư được nộp báo cáo muộn kèm giải trình. Người học phải tự xác nhận; im lặng thì chuyển admin xem. Không tính EXP đúng giờ.

## Hiện trạng đã đọc

| Mục | Đã có | Còn thiếu |
|---|---|---|
| 01 | `/learner/sessions/[id]` và `/tutor/sessions/[id]` có sẵn nhưng chỉ chuyển về `plans/{planId}?session=` | trang riêng cho buổi học; lối vào thống nhất |
| 02 | nhắc 60 và 30 phút, nút bắt đầu mở trước 15 phút theo đồng hồ nghiệp vụ, `useOnReturn` | một chỗ nói rõ đang ở tình huống nào và làm gì tiếp |
| 03 | link Meet, địa điểm đã chốt, số điện thoại sau khi chốt, báo sự cố địa điểm | báo sẵn sàng, báo đã có mặt; đổi link khi đang học bị chặn |
| 04 | muộn trên 10 phút, chờ 15 phút mới báo vắng, phản đối | điểm danh từng bên, nhật ký liên hệ, nhắc quên bắt đầu hoặc quên kết thúc |
| 05 | báo cáo, sửa có lịch sử, phút thiếu, lời hẹn bù, hạn 24 giờ sau khi thông báo đã giao | thời gian gián đoạn; tách bốn loại thời gian trên màn hình |
| 06 | nghỉ cố định 60 phút, bán kính nhận dạy, tọa độ nơi học | ước tính giữa hai buổi |
| 07 | chưa có gì | toàn bộ |

## Đợt 1: điểm danh và trang buổi học (mục 01–05)

**C1. Dữ liệu (`V21__session_attendance.sql`).**
- `session_attendance(session_id, party, kind, slot_start, at, actor_id, on_behalf_of)`. `party` là `LEARNER`/`TUTOR`, `kind` là `READY`/`PRESENT`. Khóa chính `(session_id, party, kind, slot_start)`, ghi bằng `ON CONFLICT DO NOTHING`: bấm lại, nhiều tab, gửi lại khi mất mạng đều ra một dòng và giữ giờ đầu tiên. `slot_start` là giờ của buổi lúc bấm, nên buổi dời lịch thì điểm danh cũ không còn tính.
- `session_contacts(id, session_id, party, channel, note, at)`: nhật ký liên hệ.
- `sessions` thêm `start_nudged_for` và `end_nudged_for` (giờ bắt đầu đã nhắc), dời lịch thì tự nhắc lại, không phải xóa cột.
- `session_reports` thêm `break_minutes` (mặc định 0, 0–240). Cột sinh `minutes` = kết thúc − bắt đầu − gián đoạn, đổi bằng `ALTER COLUMN … SET EXPRESSION` của PostgreSQL 17 (không xóa cột, báo cáo cũ giữ nguyên số phút). Thời lượng còn lại phải từ 1 phút.

**C2. Ý nghĩa từng thao tác** (ghi vào `docs/architecture/flows.md`):

| Thao tác | Ai | Khi nào | Nghĩa |
|---|---|---|---|
| Sẵn sàng | mỗi bên tự bấm | từ 60 phút trước giờ học tới hết giờ | "tôi sẽ vào học", không hơn |
| Đã có mặt | mỗi bên tự bấm | từ 15 phút trước giờ học tới hết giờ | đã vào Meet hoặc đã tới nơi, theo lời người bấm |
| Bắt đầu dạy | gia sư | như hiện tại | buổi chuyển `IN_PROGRESS`; hệ thống ghi luôn gia sư có mặt |
| Xác nhận đã học | người học | sau báo cáo | nghiệm thu, như hiện tại |

Mở Meet không ghi gì cả. Chưa điểm danh không phải là vắng; vắng chỉ có khi một bên báo sau 15 phút và qua đúng quy trình cũ.

**C3. API.**
- `POST /sessions/{id}/attendance {kind, startAt}`: đúng bên của buổi, buổi `SCHEDULED` hoặc `IN_PROGRESS`, đúng khung giờ. `startAt` là giờ buổi học người bấm đang nhìn thấy; khóa dòng buổi học, nếu giờ đã khác thì trả 409 `SESSION_MOVED`. Giờ điểm danh vẫn do máy chủ ghi.
- `GET /sessions/{id}/attendance`: hai bên, CSKH, admin. Trả `{session, marks, contacts}`.
- `POST /sessions/{id}/contacts {channel, note}`: từ 60 phút trước giờ tới 24 giờ sau khi hết giờ, tối đa 10 lần mỗi bên mỗi buổi.
- Người đứng tên là phụ huynh (`learner_kind` trên kế hoạch): lưu tên học sinh vào `on_behalf_of`, hiện "Phụ huynh … báo cho …". Chỉ tài khoản đứng tên thao tác được, đúng P01.
- `PUT meet-link` cho phép cả `IN_PROGRESS`.
- `complete` nhận thêm buổi `SCHEDULED` khi đã hết giờ và cả hai đã báo có mặt cho đúng giờ này. Báo cáo và lời giải trình bắt buộc, `started_at` để trống. Nhờ vậy job tự xác nhận hiện có mở kiểm tra `ODD_TIME` thay vì tự nghiệm thu, và `ExpSources` không cộng EXP đúng giờ. `complete` muộn tự đặt `started_at = NULL`.
- Dời hoặc xếp bù (`RescheduleController`) xóa `started_at`, `late_minutes` của lần học trước. Lỗi có sẵn: gia sư đã bắt đầu, báo vắng, rồi xếp bù thì giờ bắt đầu cũ còn lại và buổi bù có thể tự nghiệm thu.
- `breakMinutes` đi qua toàn bộ báo cáo: `Draft`, `Report`, kiểm tra 120 phút, `sameTimes`, bù phút, màn hình, `report-rules.ts`.
- `confirm` nhận `reportVersion` tùy chọn. Khác bản mới nhất thì trả 409 `REPORT_CHANGED`, để người học không xác nhận bản báo cáo chưa đọc.

**C4. Nhắc.** Job hiện có (`HoldSchedule`) thêm hai việc, mỗi việc một lần cho mỗi giờ học:
- cả hai có mặt, quá giờ 10 phút, chưa bắt đầu: nhắc gia sư;
- hết giờ 15 phút mà vẫn `IN_PROGRESS`: nhắc gia sư kết thúc và nộp báo cáo.

**C5. Trang buổi học.** Thay `SessionLink` bằng trang thật ở đúng đường dẫn cũ, nên thông báo và email cũ vẫn mở được.
- Đầu trang: môn, người kia, giờ, hình thức, trạng thái; "Về kỳ học" (`plans/{planId}?session={id}`) và "Xem trong lịch" (`schedule?xem=ngay&ngay=…&buoi={id}`, mở đúng buổi).
- Một hàm thuần `phaseOf(session, marks, now)` trả giai đoạn (trước, trong, sau) và câu hướng dẫn cho từng tình huống: đang chờ, thiếu link, đã dời lịch, đã hủy, quá giờ chưa bắt đầu, đang giữ chỗ chờ thanh toán. Có test.
- Trước và trong giờ: việc cần chuẩn bị của mỗi bên, nút Sẵn sàng, Đã có mặt, mở Meet (tab mới), trạng thái bên kia kèm giờ ghi nhận. Online có "Mất kết nối? Mở lại Meet bằng nút này". Trực tiếp có địa điểm, số điện thoại, báo sự cố địa điểm tách khỏi báo vắng. Thiếu link: gia sư có ô thêm link, người học có nút liên hệ và hỗ trợ.
- Trang đọc lại mỗi 30 giây từ 60 phút trước giờ tới khi buổi được nghiệm thu, và khi quay lại tab. Link đổi khi đang mở trang thì hiện "Gia sư vừa đổi link học".
- Bốn dòng thời gian riêng: giờ dự kiến, mốc điểm danh, đã trôi qua từ lúc bắt đầu, thời lượng trong báo cáo. Không suy thời lượng từ thời gian mở trang.
- Sau giờ: báo cáo, xác nhận hoặc phản đối, hạn 24 giờ hoặc "đang chờ giao thông báo", phút thiếu và lời hẹn bù, kết quả nghiệm thu, việc còn mở, buổi tiếp theo.
- Câu "quá hạn sẽ tự xác nhận" không hiện khi buổi không có giờ bắt đầu. Nút báo vắng của gia sư chờ 15 phút từ mốc muộn hơn giữa giờ học và giờ bắt đầu, đúng như máy chủ.
- Form báo vắng lấy sẵn kênh và giờ từ nhật ký liên hệ gần nhất; người báo vẫn tự gửi.
- Bài kiểm tra, tiến bộ và lịch sử qua các kỳ gia hạn: dùng lại phần đang có ở trang kế hoạch.
- Lối vào "Mở buổi học": tổng quan, `NextSessionCard`, `WeeklySessions`, `SessionPanel`, thông báo.
- Mẫu cho hai góc nhìn và ba giai đoạn: ảnh chụp trang thật, lưu `docs/design/phase-3-*.webp`.
- `CaseBox` hiện thêm điểm danh và nhật ký liên hệ cho người xử lý vụ việc.

## Đợt 2: thời gian di chuyển (mục 06)

**D1. Ước tính.** Hàm thuần trong booking: đường thẳng × 1,3, 20 km/giờ, cộng 10 phút gửi xe và vào nhà, làm tròn lên 5 phút. Ghi rõ trên màn hình là ước tính. So với khoảng trống tới buổi liền trước và liền sau trong cùng ngày:
- trực tiếp → trực tiếp, đủ tọa độ: `OK` hoặc `TIGHT`;
- online ↔ trực tiếp: `UNKNOWN`, vì không biết gia sư dạy online ở đâu;
- online ↔ online: không cảnh báo;
- thiếu tọa độ: `UNKNOWN`.

**D2. API, chỉ cho gia sư của buổi hoặc kế hoạch.** Trả giờ của buổi kề và số phút, không trả tên, địa chỉ hay khoảng cách tới nhà học sinh khác.
- `POST /travel/check {planId, items: [{sessionId, startAt}], mode, newPlace}`: xem trước cho lịch đang soạn (nhận yêu cầu, gia hạn, đổi ca, dời buổi, xếp bù) và đổi địa điểm đang chờ. Buổi có trong `items` không tính là buổi liền kề của chính nó.
- `GET /travel/me?from&to`: thời khóa biểu.

**D3. Màn hình.** Cảnh báo hiện trước nút nhận yêu cầu, gia hạn, đồng ý đổi ca, đồng ý đổi địa điểm, chọn giờ bù và trong `SessionPanel`. Khi người học chọn giờ, gia sư nhận thêm một câu trong thông báo `SESSION_RESCHEDULED`. `propose-form.tsx` đang có sửa đổi chưa commit không thuộc kế hoạch này: giữ nguyên phần đó và báo người dùng khi commit.

## Đợt 3: học thử (mục 07)

**E1. Dữ liệu (`V22__trials.sql`).** `trial_settings(tutor_id, open)`; `trials` (`session_id` duy nhất, cặp, môn, cấp, hình thức, giờ, nơi học, link, trạng thái, phản hồi riêng hai bên, lựa chọn sau buổi). Chỗ trong lịch là một dòng `sessions` trạng thái mới `TRIAL`, `plan_id` trống, để ràng buộc chống trùng lịch của PostgreSQL bảo vệ cả học thử lẫn kỳ chính thức. Cùng cách với `CHANGE_HELD`. Ràng buộc: `(status = 'TRIAL') = (plan_id IS NULL)`.
- Đọc buổi của kỳ chính thức lọc theo `plan_id IS NOT NULL`. Chỉ truy vấn lịch bận nhìn thấy học thử.
- Quay lui: tắt hết `trial_settings.open` thì không tạo mới được; bản cũ của booking-service không chạy song song với bản mới (compose chỉ có một bản).
- Rà mọi truy vấn `sessions`: `TRIAL` không được lọt vào `sessions/me`, `Plans.session`, `publishMissing` (đối soát tiền), `ExpSources`, tra cứu CSKH. Mỗi chỗ có test.

**E2. Quy tắc.**

| Việc | Quy tắc |
|---|---|
| Mở lịch | gia sư bật "Nhận học thử"; giờ chọn trong lịch rảnh đang có |
| Điều kiện | gia sư đã duyệt, không bị hạn chế, dạy đúng môn, cấp, hình thức, trong bán kính; hai bên chưa từng có kỳ đã trả tiền |
| Gửi yêu cầu | chưa giữ chỗ; hết hạn sau 24 giờ hoặc tới giờ học, tùy mốc nào sớm hơn |
| Nhận | giữ 60 phút và khoảng nghỉ 60 phút; trùng lịch thì báo lỗi |
| Hủy | trước giờ học, bên nào cũng được, trả chỗ ngay, không phạt. Người học hủy sau khi đã được nhận vẫn tính một lần |
| Vắng | không có báo vắng, không phạt; ghi trong phản hồi riêng |
| Tiền, hoàn tiền, EXP, nhận xét, đối soát | không có |
| Giới hạn | mỗi cặp một lần (chỉ mục duy nhất từng phần), mỗi người học 3 buổi trong 30 ngày, đếm dưới khóa theo người học |

**E3. Luồng.** `REQUESTED` → `ACCEPTED` / `DECLINED` / `CANCELLED` / `EXPIRED`; hết giờ thì `ACCEPTED` chuyển `DONE`. Sau buổi, mỗi bên gửi phản hồi riêng chỉ bên kia đọc. Người học chọn dừng, hoặc "Đăng ký học chính thức": mở đúng form đặt lịch hiện có, xem lại giá và lịch, không tự tạo kỳ.
- Khóa: lấy `pg_advisory_xact_lock` theo người học trước, rồi dòng `trials`, rồi mới ghi `sessions`. Nhận yêu cầu kiểm tra lại trạng thái, hạn, điều kiện và hạn mức dưới khóa đó.
- Khung 60 phút: `FreeTime.remaining` nhận độ dài tối thiểu; kỳ chính thức vẫn 120 phút.
- Lượt tính vào hạn mức:

| Trạng thái | Tính vào một lần của cặp | Tính vào 3 lần trong 30 ngày |
|---|---|---|
| đang chờ, đã nhận, đã học | có | có |
| người học hủy sau khi được nhận | có | có |
| người học rút trước khi được nhận, gia sư từ chối hoặc hủy, hết hạn | không | không |

  30 ngày đếm theo lúc gửi yêu cầu.
- Quyền xem:

| Dữ liệu | Gia sư trước khi nhận | Gia sư sau khi nhận | Sau khi hủy, hết hạn | Người khác, CSKH |
|---|---|---|---|---|
| phường, khoảng cách | có | có | phường | không |
| địa chỉ đầy đủ, số điện thoại, link | không | có | không | không |
| phản hồi | – | của hai bên, sau buổi | – | không |

- Nhắc 60 và 30 phút, hết hạn yêu cầu, chuyển `DONE` đều trong `HoldSchedule`.
- Thông báo dùng `refType = TRIAL`: thêm đường dẫn trong `EmailText.path` và `linkOf`.

**E4. Màn hình.** Công tắc ở lịch rảnh của gia sư; nút "Học thử miễn phí 60 phút" trên hồ sơ khi gia sư bật; danh sách ở trang yêu cầu; buổi đã nhận hiện trong thời khóa biểu và tổng quan; trang `/learner|tutor/trials/[id]`.

## Đợt 4: kiểm thử và nghiệm thu (mục 08)

- PostgreSQL (Testcontainers, Docker bật): điểm danh ghi trùng và đồng thời, sai bên, sai giờ, sau khi dời lịch; báo cáo muộn đủ và thiếu điểm danh, im lặng ra `ODD_TIME`; gián đoạn trừ phút; nhắc một lần; di chuyển đủ bốn cặp hình thức và hai chiều; học thử trùng lịch, giới hạn, hủy, hết hạn, không lọt sang tiền và EXP.
- Web: test cho `phaseOf`, đường dẫn thông báo, nhãn mới.
- E2E trên `lumi-e2e` (không chạy trên `giasu`): hai tài khoản học trọn một buổi online và một buổi trực tiếp; sửa các test đang mở `/sessions/{id}`; `permissions.spec.ts` thêm mọi GET mới.
- PostgreSQL thêm: vắng → đóng phạt → xếp bù → quên bắt đầu → im lặng không được tự nghiệm thu; điểm danh trên lịch cũ bị từ chối; sửa báo cáo cùng lúc với xác nhận; nhận học thử đồng thời với nhận, hủy, đặt kỳ; nâng cấp V20 → V22 trên dữ liệu có sẵn, số phút báo cáo không đổi.
- E2E thêm: đi muộn, vắng, đổi lịch khi trang đang mở, sự cố địa điểm, phản đối.
- Dùng đồng hồ demo thử trước, đúng và sau các mốc −60, −30, −15, 0, +10, +15 phút, hết giờ, hết giờ +15 phút và hạn 24 giờ.
- Đối chiếu trạng thái buổi, số dư mô phỏng, chi trả và EXP sau mỗi luồng.
- Kiểm tra 360 và 1440 px, bàn phím, link cũ trên stack đã dựng lại.
- Cập nhật `docs/api/README.md`, `flows.md`, `domain-map.md`, `DESIGN.md` nếu đổi component chung, `demo/reset.sql`. Biên bản ở `docs/acceptance/2027-01-01-phase-3-classroom.md`. Chỉ đánh dấu `task.md` cho việc đã kiểm.
- Codex soi toàn bộ code một lần, sau khi xong cả bốn đợt.

## Truy vết yêu cầu

| Mục trong task | Nằm ở |
|---|---|
| 01 trang riêng, lối vào, link cũ | C5 |
| 02 trước giờ, nhắc, các tình huống | C4, C5 |
| 03 online, trực tiếp, phụ huynh đứng tên | C2, C3, C5 |
| 04 điểm danh, muộn, vắng, liên hệ | C1–C4 |
| 05 thời gian, gián đoạn, báo cáo, bù phút | C1, C3, C5 |
| 06 di chuyển | D1–D3 |
| 07 học thử | E1–E4 |
| 08 kiểm thử | Đợt 4 |

## Khác với kế hoạch

- D2: thay `POST /travel/check` bằng `POST /plans/{id}/travel` và `GET /sessions/{id}/travel?startAt=`. Máy chủ tự tính các buổi từ lịch đang soạn hoặc đề nghị đang chờ, web không phải gửi danh sách buổi.
- E3: `GET /trials/tutors/{id}/free` trả 7 ngày từ `fromDate`, tới 30 ngày sau. Thêm `GET /trials/{id}/contact` để số điện thoại không nằm trong danh sách.
- C5: lịch sử các kỳ gia hạn không lặp lại trên trang buổi học, có liên kết "Về khóa học".

## Không làm

- Phòng video trong Lumi, chat, theo dõi vị trí, tự phát hiện có mặt.
- Gọi dịch vụ tính đường đi.
- Học thử có phí, tự chuyển học thử thành kỳ học.
- Sửa các file DOCX trong `Tai lieu/`.

## Kết quả Codex soi kế hoạch

| Nhận xét | Kết luận | Xử lý |
|---|---|---|
| R1 giờ bắt đầu cũ còn lại khi xếp bù | Tiếp thu, lỗi có sẵn (`RescheduleController.pick`) | C3 |
| R2 gián đoạn phải đi qua mọi chỗ tính phút | Tiếp thu | C3 |
| R3 điểm danh từ tab mở trước khi dời lịch | Tiếp thu | C3 |
| R4 học thử lọt sang đối soát | Tiếp thu phần lọc và đường lui; bác phần triển khai hai bước vì chỉ chạy một bản booking-service | E1 |
| R5 xác nhận báo cáo chưa đọc | Tiếp thu | C3, C5 |
| R6 khóa khi nhận học thử | Tiếp thu | E3 |
| R7 khung 60 phút | Tiếp thu | E3 |
| R8 ma trận quyền học thử | Tiếp thu | E3 |
| R9 chữ trên màn hình sai quy tắc | Tiếp thu | C5 |
| R10 migration trên dữ liệu có sẵn | Tiếp thu | C1, Đợt 4 |
| R11 di chuyển cho lịch đang soạn | Tiếp thu | D2 |
| R12 mở đúng buổi trong lịch, lịch sử xuyên kỳ | Tiếp thu một phần: phần xuyên kỳ đã có ở trang kế hoạch, trang buổi học dùng lại | C5 |
| R13 ma trận nghiệm thu | Tiếp thu | Đợt 4 |
| T1 lượt tính khi hủy, hết hạn | Chọn mặc định theo bảng ở E3, người dùng đổi được | E3 |
| T2 quyền admin khi người học im lặng | Giữ quyền đang có: admin xác minh rồi mới kết luận. Không có nghiệm thu tự động | C3 |
| T3 nhật ký liên hệ và báo vắng | Tiếp thu | C5 |
| T4 kế hoạch cũ không có tên học sinh | Tiếp thu: chỉ hiện tài khoản đứng tên | C3 |
