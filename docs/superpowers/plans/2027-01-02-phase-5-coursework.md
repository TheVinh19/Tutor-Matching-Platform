# Kế hoạch giai đoạn 5: tài liệu và bài tập

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Gia sư soạn học liệu một lần, dùng cho nhiều lớp, giao và chấm bài; học sinh xem tài liệu, làm, nộp và sửa bài ngay trong Lumi Classroom.

**Architecture:** Module mới trong `assessment-service` với package, bảng và đường dẫn `/api/v1/coursework/**` riêng. Booking vẫn sở hữu lớp, kỳ, buổi; nó báo "lớp này vừa đổi" qua Kafka, assessment đọc lại trạng thái qua API nội bộ và giữ một bản chiếu. File lưu trong PostgreSQL, không bao giờ sửa sau khi lưu, nên mọi bản đã giao và đã nộp giữ nguyên.

**Tech Stack:** Spring Boot, JdbcClient, Flyway, Kafka outbox, PostgreSQL 17; Next.js 16, React 19, Base UI. Thư viện mới duy nhất: `pdfjs-dist`.

**Spec:** `task.md`, mục "Giai đoạn 5" (5.1–5.8 và "Kiểm tra chung cho từng đợt"). Nhánh `feature/phase-5-coursework`, tách từ `develop` (9e14985).

## Quyết định người dùng đã chốt (02/01/2027)

1. Đặt trong `assessment-service`, không tạo service mới.
2. File nằm trong PostgreSQL, 10 MB mỗi file, có trần tổng.
3. Chưa làm bút vẽ trên ảnh/PDF. Chấm bằng điểm, nhận xét từng câu và file chữa.
4. Quy tắc còn lại theo đề xuất trong `task.md`: thùng rác 30 ngày; hết kỳ bình thường vẫn nộp bài còn hạn và chấm nốt; điểm chính thức là kết quả công bố cuối, giữ các lần trước; AI chỉ soạn nháp cho gia sư, không đọc bài học sinh.

## Mặc định đã chốt (02/01/2027, sau khi Codex soi)

| Việc | Mặc định | Lý do |
|---|---|---|
| Hạn mức | gia sư 500 MB, người học 200 MB, cả hệ thống 3 GB; admin chỉnh riêng từng tài khoản | bản sao lưu chứa cả file; phải đo lại ổ đĩa và RAM server trước khi triển khai (T16) |
| Loại file | PDF, JPG, PNG xem trực tiếp; DOCX, PPTX chỉ tải về. Chưa nhận XLSX, âm thanh, video: dùng liên kết `https` | task.md, quyết định 3 |
| Giữ bài sau khi kết thúc lớp | 12 tháng lịch sau ngày đóng kỳ cuối của lớp, rồi chỉ xóa nội dung file. Chữ trong bài, điểm, nhận xét và tên file còn lại. Chưa xóa khi còn bài chờ chấm hoặc vụ việc đang mở | task.md chưa nêu số |
| Kết thúc sớm | xử lý như hết kỳ bình thường, chỉ dừng các công bố chưa chạy | booking không có trạng thái phân biệt "chấm dứt sớm" với kỳ có một buổi bị hủy (`Plans.closeIfDone`) |
| Nhắc hạn | trước 24 giờ, trước 2 giờ, và một lần khi quá hạn | task.md, "Kiểm tra chung" |
| Chỉ xem | ẩn nút tải và chặn API tải; không hứa chống sao chép, giao diện nói rõ điều này | trình duyệt phải nhận nội dung mới hiển thị được |
| Kỳ nhận bài mới | chỉ kỳ `CONFIRMED`. Bài đã giao vẫn nộp, chấm, gia hạn và yêu cầu sửa được sau khi kỳ đóng. Bài không hạn nhận tới khi gia sư đóng bài | kỳ `HET_KY_CON_NGHIA_VU` có thể chỉ còn tranh chấp |
| Nộp lại | còn lượt thì nộp tiếp được cho tới khi gia sư nhận chấm. Yêu cầu sửa cộng thêm đúng một lượt. Đã mở đáp án thì phải giao bài mới | người học không được dùng đáp án để nộp lại |
| Đúng hạn | tính theo lần nộp đầu | làm lại không làm xấu tỷ lệ |
| Dán văn bản cho AI | cho phép, kèm lời nhắc không dán bài hoặc thông tin học sinh. Hệ thống không thể tự nhận ra việc này | gia sư cần dùng đoạn trích từ sách |
| Xem PDF | thêm `pdfjs-dist` | Chrome trên Android không mở PDF trong trang |

## Global Constraints

- Không sửa migration đã có. Mỗi task một file: booking `V23` (T1); ai `V8` (T13); assessment `V14` lớp (T2), `V15` file (T3), `V16` kho (T4), `V17` chia sẻ (T6), `V18` giáo án (T8), `V19` bài giao (T9), `V20` bài nộp và kết quả (T10), `V21` chấm (T12), `V22` AI (T13).
- Giờ nghiệp vụ: `AppTime` và `app_now()`, gồm cả hạn dọn file. Giờ thật chỉ cho hết hạn việc AI như `AiTasks` đang làm. `ClockUsageTest` phải xanh.
- Mọi việc có hạn chạy trong `DemoJob` có `nextDue()`, để đồng hồ demo dừng đúng từng mốc. Việc đồng bộ định kỳ không khai báo `nextDue()`.
- Đổi trạng thái có thông báo thì ghi `Outbox.notice(...)` trong cùng transaction. Consumer dùng `ProcessedEvents`.
- Không đọc database service khác. Không thêm quyền đọc nội dung cho `SUPPORT`, `ADMIN`.
- Không tìm thấy và không có quyền đều trả 404 như nhau cho file, tài liệu, bài tập.
- Người dùng chỉ gắn được file do chính mình tải lên (`Blobs.use`). Quyền đọc một file không cho quyền dùng lại file đó ở nơi khác.
- **Thứ tự khóa:** khóa lớp (`pg_advisory_xact_lock` theo `planId`) → dòng `homework` → `submissions` → `files`. Mọi thao tác đổi một bài (lưu nháp, nộp, sửa đề, đóng, mở, hủy, gia hạn, nhận chấm, trả, yêu cầu sửa) lấy `Homeworks.lock` trước rồi kiểm tra lại trạng thái. Không gọi booking khi đang giữ dòng `homework`.
- Không đụng tiền, nghiệm thu, EXP, Hạng, bảng điểm khảo thí. Điểm bài tập không vào `Gradebook`.
- Thông báo không chứa tên file, đề, bài làm hay nhận xét. Email chỉ nói việc gì vừa xảy ra và dẫn link (`EmailText.INSTEAD`).
- Giao diện theo `DESIGN.md`, dùng lại `UrlTabs`, `Modal`, `EditDialog`, `Attachment`, `MathText`, `BankPicker`, `useMyPlans`, `lib/keep.ts`. Nhãn và màu trạng thái ở `web/src/config/labels.ts`.
- Mỗi endpoint mới có dòng trong `docs/api/README.md` và qua `permissions.spec.ts`.

**Nhịp làm của mọi task:** viết test đã nêu → chạy, thấy đỏ → viết code → chạy lại, thấy xanh → commit theo thông điệp đã nêu. Lệnh mặc định:

```powershell
mvn -B -f server/pom.xml -pl services/assessment-service -am test
npm --prefix web run typecheck
npm --prefix web test
```

Docker phải bật, nếu không `*PostgresTest` tự bỏ qua và kết quả không có giá trị.

## Review Focus

Những tình huống dễ gặp mà yêu cầu không nói rõ; mỗi dòng đã có test ở task ghi kèm.

1. Người học nộp đúng lúc gia sư sửa đề: phải báo đề đã đổi, giữ nháp, không nộp vào đề mới khi chưa đọc (T10).
2. Một file dùng ở hai nơi, xóa ở kho: bài đã giao, bài đã nộp và lớp còn lại vẫn mở được (T6, T9).
3. Sự kiện lịch tới trễ hoặc sai thứ tự sau khi dời buổi: không công bố, nhắc hay từ chối bài theo giờ cũ (T2, T6, T9, T10).
4. Ảnh chụp bằng điện thoại xoay ngang, 12 megapixel, kèm vị trí GPS: phải đứng thẳng, dưới 10 MB và không còn GPS (T11).
5. Bài không có hạn, hoặc hạn "buổi sau" mà lớp không còn buổi nào: không báo quá hạn, không nhắc, không làm sai tỷ lệ (T9, T15).

## Mô hình chung

### Lớp, kỳ, buổi

"Lớp" là chuỗi kỳ gia hạn, mã lớp là mã kỳ đầu (`PlanCards.courseOf`). Gia sư và người học không đổi trong một lớp, nên gia sư mới không bao giờ thấy dữ liệu của gia sư cũ. Học thử (`TRIAL`, `plan_id` trống) không thuộc lớp nào, nằm ngoài giai đoạn này.

Tình trạng buổi mà module dùng, tính bằng hàm thuần `SessionPhase.of(status, taught)`:

| Phase | Trạng thái booking | Với lịch công bố chưa chạy |
|---|---|---|
| `AHEAD` | `SCHEDULED` | tính theo `start_at` hiện tại |
| `RUNNING` | `IN_PROGRESS` | chạy mốc "khi bắt đầu" |
| `TAUGHT` | `COMPLETED_PENDING_CONFIRM`, `CONFIRMED`, `PARTIAL_REFUND`, `DISPUTED` khi `taught` | chạy mốc "khi bắt đầu" và "sau buổi" |
| `PAUSED` | `CANCEL_REPORTED`, `MAKEUP_PENDING`, `LOCKED`, `LEARNER_ABSENT_PENDING`, `TUTOR_ABSENT_REPORTED`, `DISPUTED` khi không `taught` | chờ. Buổi bù giữ nguyên mã buổi (`RescheduleController.pick`), nên khi xếp bù xong tự tính lại |
| `STOPPED` | `CANCELLED`, `FORFEITED`, `LEARNER_ABSENT`, `FAILED_TUTOR`, `RELEASED` | dừng, gia sư được mời chuyển sang buổi khác |

"Khi bắt đầu" và "sau khi kết thúc" chạy theo việc thật (gia sư bấm bắt đầu, nộp báo cáo), không theo giờ dự kiến.

`taught` do booking tính: `completed_at` có giá trị và không sớm hơn `start_at` hiện tại trừ 15 phút (`Schedule.START_EARLY`). Không dùng `started_at`: gia sư có thể đã bấm bắt đầu rồi báo không tìm được địa chỉ (`place-problem`), và buổi báo cáo muộn không có `started_at`. So với `start_at` vì `completed_at` không bị xóa khi buổi được xếp bù.

### Việc nào chạy ở kỳ nào

| Việc | `CONFIRMED` | `HET_KY_CON_NGHIA_VU` | Đã đóng |
|---|---|---|---|
| Xem nội dung đã công bố, lịch sử | có | có | có, tới khi hết hạn lưu |
| Giao bài mới, mở bài hẹn giờ | có | không | không |
| Chia sẻ mới cho lớp (`COURSE`) | khi lớp có ít nhất một kỳ `CONFIRMED` | như bên trái | như bên trái |
| Chia sẻ mới cho kỳ (`PLAN`) | có | không | không |
| Chia sẻ mới cho buổi (`SESSION`) | có | có, nếu buổi không `STOPPED` | không |
| Công bố theo buổi đã hẹn | theo phase của buổi | theo phase của buổi | chỉ buổi `TAUGHT` |
| Nộp, chấm, gia hạn, yêu cầu sửa bài đã giao | có | có | có |

Kiểm tra đúng kỳ của mục đó, không kiểm tra thay bằng kỳ khác của lớp. Kiểm tra cả lúc thao tác và lúc job chạy.

### Quyền

| Dữ liệu | Gia sư sở hữu | Người học của lớp | Gia sư khác, người học khác, CSKH, Admin |
|---|---|---|---|
| Kho, giáo án mẫu, bài mẫu | đọc, sửa | không | không |
| Tài liệu chia sẻ | đọc, sửa | chỉ phần đã công bố và chưa thu hồi | không |
| Giáo án buổi | đọc, sửa | mục tiêu, hoạt động, tài liệu đã công bố | không |
| Đề bài đã giao | đọc, sửa | từ lúc giao | không |
| Đáp án | đọc, sửa | theo mốc mở đáp án | không |
| Nháp bài làm | không; chỉ biết "đang làm" | đọc, sửa | không |
| Bài đã nộp | đọc | đọc | không |
| Điểm, nhận xét nháp | đọc, sửa | không | không |
| Điểm, nhận xét đã trả | đọc, sửa kèm lý do | đọc | không |
| Dung lượng đã dùng | của mình | của mình | Admin xem số và chỉnh hạn mức |

### Vòng đời bài đã giao

`DRAFT → SCHEDULED → OPEN → CLOSED → ARCHIVED`; `DRAFT`, `SCHEDULED`, `OPEN`, `CLOSED → CANCELLED`; `CLOSED → OPEN` khi mở lại và đáp án chưa mở. `CLOSED` vẫn chấm và yêu cầu sửa được. `CANCELLED` giữ nguyên bài nộp và điểm, dừng mọi nhắc.

Trạng thái với người học, tính bằng hàm thuần `Progress.of(...)`, không lưu cột: `NOT_STARTED`, `IN_PROGRESS`, `SUBMITTED`, `GRADING`, `REDO`, `GRADED` (đã trả điểm, còn được nộp lại), `DONE` (đã trả và `SubmitRight` là `NONE`; dạng chỉ xác nhận thì xong ngay khi nộp), `CANCELLED`. Nhãn thời gian tính riêng: `DUE_SOON` (còn dưới 24 giờ), `OVERDUE`, `LATE`.

**Quyền nộp**, hàm thuần `SubmitRight.of(...) → NONE | NORMAL | REDO`, theo thứ tự:

1. Bài `CANCELLED`, `ARCHIVED`, `DRAFT`, `SCHEDULED`, hoặc đáp án đã mở: `NONE`.
2. Có yêu cầu sửa chưa dùng, chưa bị rút: `REDO`, kể cả khi bài `CLOSED`, hết lượt hoặc quá hạn gốc. Hạn là hạn của yêu cầu sửa; quá hạn đó thì `REFUSE` cho `NONE`, `ACCEPT` nhận muộn tới khi gia sư rút yêu cầu.
3. Lần nộp mới nhất đang `GRADING`: `NONE`.
4. Bài `OPEN`, còn lượt (không tính lần nộp dùng yêu cầu sửa), chưa quá hạn hoặc còn được nộp muộn: `NORMAL`.
5. Còn lại: `NONE`.

**Mở đáp án**, hàm thuần `Solutions.open(...)`: đã tới mốc của `solution_policy` **và** `SubmitRight` là `NONE`, không tính lúc đang `GRADING`. Một hàm dùng cho mọi đường đọc: lời giải, file `SOLUTION`, `correct`, `explanation`, kết quả tự chấm và lịch sử. Khi mở thì ghi `solution_released_at`; từ đó không nộp, gia hạn, mở lại hay yêu cầu sửa được (409 `SOLUTION_OPEN`), chỉ giao bài mới. Còn quyền nộp thì người học thấy điểm tổng và nhận xét, không thấy câu nào đúng hay sai. Màn hình giao bài và nút trả bài nói trước điều này, vì sau khi mở đáp án gia sư không yêu cầu sửa được nữa.

### Thông báo

Mỗi dòng ghi trong cùng transaction với thay đổi. Đường dẫn cũ luôn kiểm tra lại quyền khi mở.

| Loại | Khi nào | Người nhận | Email |
|---|---|---|---|
| `MATERIAL_RELEASED` | tài liệu vừa xem được; gộp mọi tài liệu cùng lượt của một kỳ | người học | không |
| `MATERIAL_UPDATED` | lớp nhận phiên bản mới của tài liệu đã công bố | người học | không |
| `MATERIAL_STOPPED` | hẹn công bố bị dừng | gia sư | không |
| `HOMEWORK_ASSIGNED` | bài vừa mở | người học | có |
| `HOMEWORK_CHANGED` | đề, đính chính hoặc hạn đổi | người học | không |
| `HOMEWORK_DUE_SOON` | còn 24 giờ, còn 2 giờ | người học | có |
| `HOMEWORK_OVERDUE` | vừa quá hạn mà chưa nộp | người học | không |
| `HOMEWORK_CANCELLED` | hủy hoặc thay bằng bài khác | người học | có |
| `HOMEWORK_SUBMITTED` | nộp, nộp lại, nộp muộn (câu chữ khác nhau) | gia sư | không |
| `HOMEWORK_RETURNED` | trả bài, sửa điểm đã trả | người học | có |
| `HOMEWORK_REDO` | yêu cầu sửa, đổi hạn sửa | người học | có |
| `HOMEWORK_COMMENT` | tin trao đổi mới, chỉ khi bên kia đã đọc tin trước | bên còn lại | không |
| `HOMEWORK_NEEDS_TUTOR` | buổi làm mốc hạn đã hủy, hoặc bài hẹn giờ không mở được | gia sư | không |

Nhắc hạn có khóa `(bài, loại, hạn)`, nên đổi hạn nhiều lần vẫn nhắc đúng một lần cho hạn mới và không nhắc hạn cũ. Hạn của yêu cầu sửa được nhắc như hạn thường dù người học đã từng nộp. Bài tắt nhắc (`remind = false`) bỏ `HOMEWORK_DUE_SOON`, vẫn báo `HOMEWORK_OVERDUE`.

---

## Đợt 0: nền

### Task 1: booking báo khi lớp đổi

**Files:**
- Create: `server/services/booking-service/src/main/resources/db/migration/V23__class_changes.sql`
- Modify: `server/services/booking-service/src/main/java/vn/giasu/booking/plans/InternalServicesController.java`
- Test: `server/services/booking-service/src/test/java/vn/giasu/booking/ClassChangesPostgresTest.java`

**Interfaces:**
- Produces: topic `booking.classes`, type `ClassChanged`, payload `{planId}`, `event_key = 'class:' || plan_id`.
- Produces: `GET /api/v1/bookings/internal/plans/{id}/class` → `ClassView(UUID planId, UUID courseId, UUID learnerId, UUID tutorId, String subjectCode, String levelCode, String status, LocalDate startDate, LocalDate endDate, OffsetDateTime closedAt, boolean caseOpen, List<ClassSession> sessions)`, `ClassSession(UUID id, OffsetDateTime startAt, OffsetDateTime endAt, String status, boolean taught)`. Bỏ buổi `HELD`, `RELEASED`, `CHANGE_HELD`.

Booking có khoảng 30 câu `UPDATE sessions`/`UPDATE plans` ở hơn mười file. Trigger bắt tất cả tại một chỗ và nằm trong cùng transaction. Sự kiện không mang dữ liệu; bên nhận luôn đọc lại trạng thái mới nhất, nên thứ tự sự kiện không quan trọng.

Trigger theo dòng, `AFTER INSERT OR UPDATE`, chỉ khi `status`, `start_at`, `end_at` của `sessions` (có `plan_id`) hoặc `status`, `end_date`, `closed_at` của `plans` đổi. Một transaction chỉ thêm một dòng cho mỗi kỳ:

```sql
INSERT INTO outbox (id, topic, event_key, body)
SELECT e.id, 'booking.classes', 'class:' || plan, jsonb_build_object('eventId', e.id, 'type', 'ClassChanged',
       'occurredAt', app_now(), 'payload', jsonb_build_object('planId', plan))::text
FROM (SELECT gen_random_uuid() AS id) e
WHERE NOT EXISTS (SELECT 1 FROM outbox o WHERE o.event_key = 'class:' || plan AND o.sent_at IS NULL AND o.xmin = pg_current_xact_id()::xid);
```

Cuối migration thêm một sự kiện cho mỗi kỳ có `status` trong `AGREED`, để các lớp đang học có bản chiếu sau khi triển khai. Khóa có tiền tố `class:` vì `AtomicityPostgresTest` đếm outbox theo mã kỳ.

`caseOpen` không có sự kiện riêng: chỉ T14 dùng, và T14 luôn đọc booking ngay trước khi xóa. Vì vậy trigger không cần theo dõi bảng `cases`.

- [ ] Test `moving_a_lesson_reports_the_class_once`: đổi lịch tuần 8 buổi trong một transaction → đúng 1 dòng `ClassChanged`.
- [ ] Test `a_rolled_back_change_reports_nothing`; `a_reminder_reports_nothing` (chỉ đổi `reminded_60_at`); `a_trial_reports_nothing`.
- [ ] Test `class_view_names_the_first_period`: kỳ gia hạn thứ ba trả `courseId` của kỳ đầu; service khác không có vai `SERVICE` nhận 403.
- [ ] Test `taught_means_a_report_was_sent`: báo cáo đúng hạn, báo cáo muộn khi chưa bấm bắt đầu, tranh chấp sau báo cáo → `true`; `place-problem` sau khi bắt đầu, báo vắng, buổi đã báo cáo rồi được xếp bù → `false`.
- [ ] Chạy toàn bộ test booking: `mvn -B -f server/pom.xml -pl services/booking-service -am test`. Mọi test cũ vẫn xanh.
- [ ] Commit `feat(booking): report every change of a class to other services`

### Task 2: bản chiếu lớp trong assessment và đường dẫn mới

**Files:**
- Create: `server/services/assessment-service/src/main/resources/db/migration/V14__classes.sql`
- Create: `server/services/assessment-service/src/main/java/vn/giasu/assessment/classes/{Classes,ClassEvents,SessionPhase}.java`
- Modify: `assessment/BookingClient.java`, `assessment/SecurityConfig.java`, `assessment/src/main/resources/{application.yaml,demo/reset.sql}`, `server/api-gateway/src/main/resources/application.yaml`, `server/api-gateway/src/main/java/vn/giasu/gateway/SecurityConfig.java`
- Test: `assessment/src/test/java/vn/giasu/assessment/ClassesPostgresTest.java`, `classes/SessionPhaseTest.java`

**Interfaces:**
- Consumes: `booking.classes`, `ClassView` (T1).
- Produces:
  - `Classes.refresh(UUID planId)`: đọc booking rồi ghi đè bản chiếu, dưới `pg_advisory_xact_lock` theo `planId`; booking không trả lời thì ném `BOOKING_UNAVAILABLE`.
  - `Classes.ofTutor(UUID planId, UUID tutor)`, `Classes.ofCourse(UUID courseId, UUID tutor)`, `Classes.session(UUID sessionId, UUID tutor)`: 404 khi không phải của gia sư.
  - `Classes.refreshCourse(UUID courseId)`: đọc cả chuỗi bằng `BookingClient.chain` rồi `refresh` từng kỳ, nên thấy cả kỳ gia hạn mà sự kiện chưa tới.
  - `Classes.takesNewWork(UUID planId)`, `Classes.takesCourseWork(UUID courseId)`, `Classes.takesSessionWork(UUID sessionId)`: theo bảng "Việc nào chạy ở kỳ nào".
  - `interface ClassListener { void classChanged(UUID planId); }`: T6, T8, T9 cài đặt; gọi trong transaction ghi bản chiếu.

Bảng: `class_plans(plan_id PK, course_id, learner_id, tutor_id, subject_code, level_code, status, start_date, end_date, closed_at, seen_at, files_expired_at)`, `class_sessions(session_id PK, plan_id, start_at, end_at, status, taught)`, `processed_events` (assessment chưa có bảng này). Bỏ qua kỳ không thuộc `AGREED`. Không lưu tên người: web đã có tên từ `GET /v1/bookings/plans/me`.

Lượt đọc booking nằm trong khóa, nên hai lần chạy song song không ghi ngược thứ tự; giới hạn chờ booking 5 giây để không giữ kết nối lâu. Assessment chưa nghe topic nào: thêm `spring.kafka.consumer` (`group-id`, `auto-offset-reset: earliest`) như `care-service`. Gateway thêm route `coursework-api` (`Path=/api/v1/coursework/**` → `ASSESSMENT_SERVICE_URL`) và cho phép trong `SecurityConfig`; `/api/v1/*/internal/**` vẫn bị chặn sẵn.

Phục hồi bản chiếu:
- `ClassSync` chạy mỗi giờ và ở `afterJump()`: `refreshCourse` cho mọi lớp còn kỳ chưa đóng. `earliest` chỉ giúp consumer mới đọc từ đầu topic, không cứu được sự kiện đã hết hạn lưu hay đã bỏ qua.
- Tạo chia sẻ, giao bài, mở giáo án buổi đều `refresh` trước, nên lớp mà sự kiện bị mất vẫn dùng được ngay.
- Booking trả 404 (sau khi đặt lại demo): đánh dấu kỳ `GONE`, dừng mọi hẹn của kỳ đó, không thử lại mãi.
- `demo/reset.sql` xóa dữ liệu của module, giữ dòng `class_plans` của các kỳ mẫu `10000000-…`; `ClassSync.reset()` đọc lại chúng từ booking sau khi đặt lại. Booking chưa sẵn sàng thì lượt hằng giờ làm tiếp.

- [ ] Test `SessionPhaseTest`: đủ mọi trạng thái trong bảng trên, `DISPUTED` có và không `taught`; trạng thái lạ thì `PAUSED`.
- [ ] Test `repeated_and_reordered_events_end_with_the_newest_state`; `a_plan_that_was_never_paid_is_not_a_class`; `another_tutor_gets_404`.
- [ ] Test `two_refreshes_at_once_keep_the_later_state`: booking giả trả lời lần một chậm hơn lần hai.
- [ ] Test `a_lost_event_is_repaired` (xóa bản chiếu, chạy `ClassSync`; kỳ gia hạn không có sự kiện); `a_class_booking_forgot_is_stopped`; `resetting_twice_keeps_the_sample_classes`; từng dòng của bảng "Việc nào chạy ở kỳ nào".
- [ ] Commit `feat(assessment): keep a view of the classes booking owns`

---

## Đợt 1: kho học liệu (5.1)

### Task 3: lưu file

**Files:**
- Create: `assessment/src/main/resources/db/migration/V15__files.sql`, `assessment/src/main/java/vn/giasu/assessment/files/{Blobs,FileAccess,FileController,FileJobs,Quotas}.java`
- Modify: `server/libs/common-core/src/main/java/vn/giasu/common/web/{FileKind,PrivateFile}.java`, `assessment/src/main/resources/application.yaml` (multipart 10 MB / 11 MB như booking)
- Test: `common-core/.../PrivateFileTest.java`, `assessment/.../FilesPostgresTest.java`

**Interfaces:**
- Produces:
  - `PrivateFile.document(MultipartFile)`: nhận thêm DOCX, PPTX. `PrivateFile.of` giữ nguyên ba loại cũ vì booking và care đang dùng.
  - `Blobs.store(UUID owner, UUID clientId, PrivateFile f) → StoredFile(UUID id, String name, String mime, long size)`: gửi lại cùng `clientId` trả file cũ.
  - `Blobs.use(UUID owner, Use kind, UUID ref, List<FileRef> files)`: thay toàn bộ file của một nơi dùng. Ném `PrivateFile.notFound()` khi file không thuộc `owner` hoặc đã xóa nội dung. Đây là đường duy nhất để gắn file.
  - `Blobs.release(Use kind, UUID ref)`; `Blobs.purgeUnused(Collection<UUID> ids)`: khóa `files … FOR UPDATE`, kiểm tra lại là không còn dòng `file_uses` nào có `expired_at` trống, rồi mới đặt `data = NULL`.
  - `Use` là `VERSION`, `TEMPLATE`, `LESSON`, `HOMEWORK_QUESTION`, `HOMEWORK_REFERENCE`, `HOMEWORK_SOLUTION`, `DRAFT`, `SUBMISSION`, `GRADE_DRAFT`, `GRADE`; `FileRef(UUID fileId, String note)`.
  - `FileAccess.check(UUID fileId, UUID caller, String role, boolean download)`: ném `PrivateFile.notFound()`; mỗi task sau thêm một câu `EXISTS` vào đây, không thêm endpoint tải riêng.
  - `POST /coursework/files` (TUTOR, LEARNER), `GET /coursework/files/{id}` (xem), `GET /coursework/files/{id}/download`, `GET /coursework/storage`, `GET|PUT /coursework/admin/quotas/{accountId}` (ADMIN).

Bảng `files(id, owner_id, client_id, name, mime, size, sha256, data bytea, created_at, purged_at)`, duy nhất `(owner_id, client_id)`; `file_uses(file_id → files, kind, ref_id, position, note, expired_at)`, khóa chính `(kind, ref_id, file_id)`; `file_quotas(account_id, max_bytes, updated_by, updated_at)`.

`file_uses` là nơi duy nhất ghi file đang được dùng ở đâu. Không lưu mã file trong JSON để tính quyền hay để dọn. `Blobs.use` khóa dòng file bằng `FOR SHARE`, nên không chạy chen được vào giữa lúc dọn. `expired_at` do T14 ghi khi hết hạn lưu: nội dung xóa được nhưng tên file vẫn hiện trong lịch sử.

- Hạn mức kiểm dưới một `pg_advisory_xact_lock` chung cho mọi lượt ghi file, nên tải song song không vượt hạn mức tài khoản lẫn trần hệ thống. File dùng nhiều nơi chỉ tính một lần. Trần hệ thống `coursework.files.max-total-bytes`, mặc định 3221225472; vượt trả `STORAGE_FULL`.
- DOCX, PPTX: chữ ký ZIP, có `[Content_Types].xml` và `word/document.xml` hoặc `ppt/presentation.xml`, không có `vbaProject.bin`. Đọc bằng `ZipInputStream`, dừng ở 2.000 mục hoặc 100 MB đã giải nén và từ chối.
- Tải lên là một request, lỗi giữa chừng thì không có dòng nào. File không có dòng `file_uses` nào 24 giờ sau khi tải theo `app_now()` thì `FileJobs` (`DemoJob`) gọi `purgeUnused`. Gửi lại `clientId` của file đã xóa nội dung trả 410 `FILE_PURGED`; web tải lại với mã mới.
- Tối đa 6 lượt đọc hoặc ghi nội dung file cùng lúc (`Semaphore`), hết chỗ sau 10 giây trả 503 `FILES_BUSY`; web tự thử lại.
- Xem: chỉ PDF, JPG, PNG. Xem DOCX trả 415 `NO_PREVIEW`.

- [ ] Test `PrivateFileTest`: nhận DOCX thật; từ chối ZIP đổi đuôi, DOCX có macro, ZIP nén 200 MB số 0; `PrivateFile.of` vẫn từ chối DOCX.
- [ ] Test `FilesPostgresTest`: `same_client_id_is_one_file`; `parallel_uploads_never_pass_the_quota` (10 luồng, hạn mức đủ 3 file → đúng 3); `two_accounts_cannot_both_take_the_last_space`; `strangers_staff_and_admins_get_404`; `a_file_nobody_used_is_gone_after_a_day`; `a_file_taken_into_use_while_purging_survives`; `only_the_owner_can_attach_a_file`.
- [ ] Commit `feat(assessment): store private coursework files with a quota`

### Task 4: kho, thư mục, phiên bản, thùng rác

**Files:**
- Create: `V16__library.sql`, `assessment/.../library/{Library,LibraryController,FolderController,LibraryJobs,ItemContent}.java`
- Modify: `FileAccess.java`
- Test: `assessment/.../LibraryPostgresTest.java`

**Interfaces:**
- Produces:
  - `Library.item(UUID id, UUID tutor) → Item`, `Library.currentVersion(UUID itemId) → Version(UUID id, int no, UUID fileId, String url)`.
  - `GET /coursework/library?folder&kind&q&subject&level&tag&starred&trash&sort&page`, `POST|PATCH|DELETE /coursework/library/items[/{id}]`, `POST …/{id}/versions|copy|restore|purge`, `GET …/{id}/uses`, `POST|PATCH|DELETE /coursework/library/folders[/{id}]`. Tất cả `TUTOR`.

Bảng: `library_folders(id, tutor_id, parent_id, name, starred, deleted_at)`; `library_items(id, tutor_id, folder_id, kind, title, description, source, subject_code, level_code, topic_id, tags text[], starred, in_library, content jsonb, revision, size, created_at, updated_at, deleted_at, purged_at)`, `kind` là `DOC`, `LINK`, `LESSON`, `HOMEWORK`; `item_versions(id, item_id, no, url, created_at)` chỉ cho `DOC`, `LINK`. File của phiên bản nằm ở `file_uses` (`VERSION`).

- Giáo án mẫu và bài mẫu sửa tại chỗ với `revision`; PATCH gửi `revision` cũ nhận 409 `ITEM_CHANGED`. Khi dùng vào lớp thì nội dung được sao chép (T8, T9), nên sửa mẫu không đổi bản đã dùng.
- Liên kết chỉ nhận `https://`, tối đa 2.000 ký tự. Máy chủ không tải nội dung liên kết.
- Thư mục sâu tối đa 5 cấp, tối đa 500 thư mục; di chuyển vào chính nhánh con của nó trả 400 `FOLDER_LOOP`. Xóa thư mục đưa cả nhánh vào thùng rác, khôi phục trả lại cả nhánh; thư mục cha đã mất thì về gốc.
- PATCH đổi được tên, mô tả, nguồn, môn, cấp, chủ đề, thẻ, thư mục, yêu thích; thư mục đổi tên, di chuyển, yêu thích. `copy` tạo mục mới cùng phiên bản hiện tại, không tốn thêm dung lượng. Môn, cấp, chủ đề kiểm tra theo danh mục và `Topics` sẵn có. Sắp xếp theo tên, thời gian, dung lượng.
- `DELETE` là vào thùng rác. `uses` trả số lớp, bài đã giao, giáo án đang dùng để màn hình cảnh báo. Sau 30 ngày theo `app_now()` hoặc khi gia sư bấm "Xóa hẳn": xóa phiên bản không còn ai tham chiếu; phiên bản còn dùng ở lớp hoặc bài đã giao giữ nguyên, mục chỉ biến khỏi kho (`purged_at`).

- [ ] Test `a_folder_cannot_move_into_itself`; `restore_brings_the_whole_branch_back`; `trash_is_emptied_after_30_days` (dời đồng hồ demo 29 ngày 23 giờ và 30 ngày); `an_old_revision_gets_a_conflict`; `another_tutor_gets_404` trên từng endpoint.
- [ ] Test `a_copy_survives_the_original`; `a_topic_of_another_subject_is_refused`; lọc, sắp xếp và phân trang.
- [ ] Commit `feat(assessment): give tutors a library with folders, versions and a bin`

### Task 5: màn hình kho và trình xem

**Files:**
- Create: `web/src/app/(workspace)/tutor/library/page.tsx`, `web/src/features/coursework/files/{upload-queue.ts,upload-queue.test.ts,uploader.tsx,viewer.tsx,pdf-pages.tsx}`, `web/src/features/coursework/library/{library-view,item-dialog,folder-tree,trash-view}.tsx`
- Modify: `web/package.json` (`pdfjs-dist`), `web/src/components/layout/nav-config.ts` ("Kho học liệu"), `web/src/lib/api.ts`, `web/src/types/api.ts`, `web/src/config/labels.ts`
- Test: `upload-queue.test.ts`

**Interfaces:**
- Produces: `uploadQueue({ send, show })` với `add(files)`, `retry(id)`, `remove(id)`; mỗi mục `{ id, name, state: "waiting"|"sending"|"done"|"failed", percent, error, fileId }`; `<Uploader onChange(files: StoredFile[]) />`; `<Viewer files index onClose />`.

- Ba file cùng lúc; `id` của mục là `clientId` gửi máy chủ, nên thử lại không tạo bản trùng. Tiến độ cần `XMLHttpRequest`: thêm `uploadWithProgress` cạnh `upload` trong `lib/api.ts`, cùng cách xử lý lỗi và `X-Page-Account`. 100% nghĩa là đã gửi xong, còn "Đang kiểm tra" cho tới khi máy chủ trả lời.
- `pdfjs-dist` vì Chrome trên Android không mở PDF trong trang, và `PrivateFile.response` cố ý bắt PDF tải về. Nạp động khi mở trình xem, tắt `isEvalSupported`, worker phục vụ từ chính web. PDF vẽ ra canvas, từng trang khi cuộn tới; có chuyển trang, phóng to, phím mũi tên và Esc.
- Liên kết mở tab mới với `rel="noopener noreferrer"`, hiện tên miền.
- Kho hiện dung lượng đã dùng trên hạn mức, báo khi còn dưới 10%. Từ một tài liệu, gia sư bấm "Tạo giáo án" để có giáo án mẫu đã đính kèm tài liệu đó (trang soạn có ở T8).

- [ ] Test hàng đợi: 5 file, file thứ 3 lỗi → 4 file `done`, thử lại chỉ gửi lại file 3 với cùng `id`; bỏ file đang gửi thì hủy request.
- [ ] Chạy `npm --prefix web run build`, kiểm tra `pdfjs-dist` không nằm trong gói tải ban đầu.
- [ ] Xem ở 360 px và 1440 px: kéo thả, bàn phím, thùng rác, file không xem trước được.
- [ ] Commit `feat(web): add the tutor's library and a file viewer`

---

## Đợt 2: chia sẻ tài liệu (5.2)

### Task 6: chia sẻ và công bố

**Files:**
- Create: `V17__materials.sql`, `assessment/.../materials/{Shares,ShareController,MaterialController,Release,ReleaseJob}.java`
- Modify: `FileAccess.java`, `Library.java` (`uses`)
- Test: `materials/ReleaseTest.java`, `assessment/.../MaterialsPostgresTest.java`

**Interfaces:**
- Consumes: `Classes`, `ClassListener`, `SessionPhase` (T2), `Library.currentVersion` (T4).
- Produces: `Shares.create(UUID tutor, NewShare s) → Share`; `Release.dueAt(Mode mode, OffsetDateTime at, int offsetMinutes, SessionPhase phase, OffsetDateTime startAt) → Decision(NOW | AT(time) | WAIT | STOP)`; `GET /coursework/materials` (LEARNER), `GET|POST /coursework/shares`, `PATCH /coursework/shares/{id}`, `POST …/{id}/release|revoke|version|move`, `POST /coursework/materials/{shareId}/opened|read|star`, `POST /coursework/shares/{id}/keep` (lưu file tải từ lớp vào kho). `GET /coursework/files/{id}` và `/download` nhận thêm `shareId`, và `FileAccess.check` thêm tham số đó.

Bảng `material_shares(id, batch_id, tutor_id, item_id, version_id, scope, course_id, plan_id, session_id, mode, release_at, offset_minutes, can_download, released_at, stopped_reason, revoked_at, created_at)`, duy nhất `(batch_id, course_id, plan_id, session_id)` với `NULLS NOT DISTINCT`; `material_views(share_id, learner_id, opens, downloads, first_opened_at, last_opened_at, read_at, starred)`.

- `scope` là `COURSE`, `PLAN`, `SESSION`, ràng buộc `CHECK` cho đúng cột được điền. File kèm bài tập không dùng bảng này (T9). `mode`: `PRIVATE`, `NOW`, `AT`, `BEFORE_SESSION`, `ON_START`, `AFTER_SESSION`; ba mode sau bắt buộc `scope = SESSION`.
- Tạo chia sẻ gọi `Classes.refresh` trước, rồi kiểm tra theo bảng "Việc nào chạy ở kỳ nào" đúng với `scope`. Chia sẻ nhiều lớp: mỗi lớp một transaction, trả kết quả từng lớp; gửi lại cùng `batchId` không tạo thêm.
- File tải thẳng ở lớp tạo một mục kho ẩn (`library_items.in_library = false`); "Lưu vào kho" bật cờ này. Một mô hình cho cả hai, không có nhánh riêng.
- `ReleaseJob` là `DemoJob`, có `nextDue`. Trước khi công bố theo buổi thì `refresh` kỳ đó; booking không trả lời thì để lượt sau. Dòng được khóa và kiểm tra lại `released_at`, `revoked_at` rồi mới ghi và gửi thông báo trong cùng transaction.
- Hẹn `COURSE`, `PLAN` mà lớp hoặc kỳ đó không còn nhận nội dung mới: `stopped_reason = CLASS_ENDED`, kể cả khi lớp đã có kỳ khác đang học. Hẹn theo buổi chỉ xét phase của buổi, nên tài liệu "sau buổi" của buổi cuối vẫn công bố dù kỳ vừa đóng. Buổi `STOPPED`: `SESSION_CANCELLED`. `move` chuyển sang buổi khác cùng lớp và xóa lý do dừng.
- Cập nhật phiên bản: gia sư chọn lớp nào nhận bản mới; lớp không chọn giữ `version_id` cũ. Thu hồi khác với gỡ bản chưa công bố: thu hồi giữ lịch sử mở.
- `can_download = false` chỉ nhận với file xem trước được, nếu không trả 400 `DOWNLOAD_ONLY`.
- Mỗi lượt mở và tải gắn với một nơi chia sẻ. Người học tải file chỉ có qua chia sẻ thì phải gửi `shareId`; máy chủ kiểm tra `can_download` và cộng lượt tải đúng nơi đó, thiếu hoặc sai thì 404. Người học vẫn đọc được khi còn ít nhất một nơi hợp lệ. Gia sư thấy lần mở đầu, lần gần nhất, số lượt tải và "đã xác nhận đọc xong"; không có chỉ số mức độ hiểu bài.
- Gộp thông báo: nhiều tài liệu công bố cùng lượt cho một kỳ là một thông báo `MATERIAL_RELEASED`. Cập nhật phiên bản đã công bố gửi `MATERIAL_UPDATED`.

- [ ] Test `ReleaseTest`: bảng đủ 6 mode × 5 phase.
- [ ] Test `one_file_in_two_classes`: cập nhật bản mới cho lớp A, lớp B vẫn bản cũ; thu hồi ở A → đường dẫn cũ của A trả 404, B vẫn mở; người học có hai nơi chia sẻ, thu hồi một nơi vẫn đọc được, thu hồi cả hai thì 404.
- [ ] Test `moving_the_lesson_moves_the_release`; `a_late_event_does_not_release_at_the_old_time` (bản chiếu cũ, booking đã dời); `a_makeup_keeps_the_material`; `a_cancelled_lesson_stops_it_and_it_can_move`.
- [ ] Test `the_notice_comes_with_the_right_to_read`: trong mọi trạng thái, có thông báo thì `GET` file trả 200.
- [ ] Test `a_renewal_keeps_course_materials`; `another_tutor_of_the_same_learner_sees_nothing`; `view_only_cannot_be_downloaded`.
- [ ] Test `deleting_in_the_library_keeps_what_classes_use`: xóa hẳn trong kho, hai lớp đang dùng vẫn mở được file.
- [ ] Test `the_same_file_in_two_places_counts_apart`: nơi A cho tải, nơi B chỉ xem; lượt tải chỉ vào A, tải với `shareId` của B bị từ chối.
- [ ] Test `an_ended_period_does_not_release_though_the_next_one_runs`; `the_last_lesson_still_releases_afterwards`; `one_jump_over_many_releases` (đồng hồ demo).
- [ ] Commit `feat(assessment): share materials with a class, a period or a lesson`

### Task 7: màn hình tài liệu và thông báo

**Files:**
- Create: `web/src/app/(workspace)/learner/materials/page.tsx`, `web/src/features/coursework/materials/{share-dialog,class-materials,my-materials,share-stats}.tsx`, `release-text.ts`, `release-text.test.ts`
- Modify: `web/src/features/booking/plan-view.tsx` (tab `tai-lieu`), `web/src/features/booking/plan/lesson-page.tsx`, `web/src/features/notifications/{todos.ts,notices.ts}`, `server/services/notification-service/.../EmailText.java`, `nav-config.ts`
- Test: `release-text.test.ts`, `notices.test.ts`, `EmailTextTest`

**Interfaces:**
- Produces: `releaseText(share, session, now) → string`; `refType = MATERIAL`, `refId` là mã kỳ → `/learner/plans/{id}?tab=tai-lieu`.

- "Tài liệu của tôi" lọc theo gia sư, môn, lớp, kỳ, buổi; tên lấy từ `useMyPlans`. Lớp cũ sau gia hạn mở lại được qua tab "Các kỳ".
- `MATERIAL_RELEASED` chỉ báo trong web, không gửi email.

- [ ] Test câu chữ cho từng mode và lý do dừng; test liên kết thông báo cho hai vai trò.
- [ ] Commit `feat(web): show class materials to both sides`

---

## Đợt 3: giáo án (5.3)

### Task 8: giáo án mẫu và giáo án buổi

**Files:**
- Create: `V18__lessons.sql`, `assessment/.../lessons/{LessonPlan,SessionLessons,LessonController,LearnerLesson}.java`, `web/src/features/coursework/lessons/{lesson-editor,session-lesson,learner-lesson}.tsx`, `lesson-rules.ts`, `lesson-rules.test.ts`, `web/src/app/(workspace)/tutor/library/lessons/[id]/page.tsx`
- Modify: `lesson-page.tsx`, `FileAccess.java`, `Library.java`
- Test: `assessment/.../LessonsPostgresTest.java`

**Interfaces:**
- Consumes: `Library.item`, `Shares.create`, `Classes.session`.
- Produces: `LessonPlan(List<String> goals, String preparation, List<Activity> activities, String examples, String practice, UUID homeworkItemId, String answers, String privateNotes, List<UUID> attachments)`, `Activity(UUID id, String name, int minutes, String content, String method, List<UUID> itemIds)`; `LearnerLesson(List<String> goals, List<Shown> activities)`, `Shown(String name, String content)`; `GET|PUT /coursework/sessions/{id}/lesson`, `POST …/lesson/apply|publish|unpublish|taught|carry`, `GET /coursework/sessions/{id}/lesson/preview` (TUTOR), `GET /coursework/sessions/{id}/lesson/shown` (LEARNER).

Bảng `session_lessons(session_id PK, plan_id, tutor_id, source_item_id, content jsonb, revision, published jsonb, published_at, taught uuid[], updated_at)`.

- Áp dụng mẫu là sao chép nội dung. Buổi đã có giáo án thì trả 409 `LESSON_EXISTS` cho tới khi gia sư chọn ghi đè.
- Giáo án có sẵn: `attachments` là các tài liệu kho (PDF, DOCX…) đính kèm vào giáo án, chỉ gia sư thấy. Giáo án chỉ có file đính kèm, không có hoạt động nào, vẫn hợp lệ. Lưu giáo án buổi thì gọi `Blobs.use` loại `LESSON` cho file của tài liệu và phần đính kèm, nên xóa hẳn trong kho không làm hỏng giáo án.
- Dữ liệu cho người học là `LearnerLesson`, một kiểu riêng chỉ có trường được phép; không lọc từ `LessonPlan`. `publish` chụp `LearnerLesson` vào cột `published` và người học chỉ đọc cột này. Sửa, ghi đè hay chuyển giáo án không đổi `published`; màn hình báo "Học sinh đang xem bản cũ" cho tới khi gia sư công bố lại hoặc thu hồi. `preview` trả đúng bản sẽ được chụp.
- `practice`, `examples` chỉ tới người học khi gia sư đặt chúng thành một hoạt động. `method`, `answers`, `privateNotes`, `homeworkItemId` không bao giờ.
- Công bố tài liệu của hoạt động gọi `Shares.create` với `scope = SESSION`, `mode = NOW`.
- Tổng phút vượt thời lượng buổi thì cảnh báo, không chặn. Mẫu không gắn buổi so với ô "thời lượng dự kiến", mặc định 120.
- `carry {toSessionId, activityIds}`: chép sang cuối giáo án buổi sau cùng lớp, tạo giáo án nếu chưa có; chuyển lại lần hai không tạo bản trùng (giữ mã hoạt động).
- "Lưu thành mẫu" từ giáo án buổi: bỏ `taught`, `published_*`, `privateNotes`; màn hình nhắc gia sư rà tên học sinh trong nội dung.

- [ ] Test `one_template_for_two_learners`: sửa phút và tài liệu của buổi A; mẫu và buổi B không đổi.
- [ ] Test `the_learner_never_gets_private_parts`: đặt chuỗi đánh dấu riêng vào `method`, `answers`, `privateNotes`, hoạt động chưa công bố; JSON trả cho người học không chứa chuỗi nào.
- [ ] Test `editing_a_published_activity_changes_nothing_until_published_again`; ghi đè bằng mẫu khác và thu hồi cũng kiểm bằng tài khoản người học.
- [ ] Test `carrying_twice_adds_once`; `another_class_is_refused`.
- [ ] Commit `feat: plan lessons from templates and publish parts of them`

---

## Đợt 4: soạn và giao bài (5.4)

### Task 9: bài tập đã giao

**Files:**
- Create: `V19__homework.sql`, `assessment/.../homework/{HomeworkContent,HomeworkRules,Homeworks,HomeworkController,DueDates,SubmitRight,Solutions,HomeworkJobs,Progress,Notices}.java`
- Modify: `FileAccess.java`, `Library.java`, `EmailText.java`, `demo/reset.sql`
- Test: `homework/{HomeworkRulesTest,DueDatesTest,ProgressTest,SubmitRightTest,SolutionsTest}.java`, `assessment/.../HomeworkPostgresTest.java`

**Interfaces:**
- Consumes: `Classes`, `ClassListener`, `Library.item`, `QuestionBank`.
- Produces:
  - `HomeworkContent(String instructions, AnswerMode mode, Grading grading, BigDecimal maxPoints, List<Question> questions, List<FileRef> files, List<Reference> references, String solution, List<FileRef> solutionFiles)`, `Reference(String title, UUID fileId, String url)`; `AnswerMode` là `TEXT`, `FILE`, `BOTH`, `CONFIRM`; `Grading` là `OVERALL`, `PER_QUESTION`, `COMMENT`; `Question(UUID id, String type, String content, List<String> options, String correct, String explanation, BigDecimal points)`, `type` là `OPEN`, `MULTIPLE_CHOICE`.
  - `Homeworks.lock(UUID id)`, `Homeworks.forLearner(...) → LearnerHomework` (kiểu riêng, không có `correct`, `explanation`, `solution` khi `Solutions.open` là sai).
  - `SubmitRight.of(...)`, `Solutions.open(...)` theo "Vòng đời"; `Solutions.settle(UUID homeworkId)` gọi sau mọi thay đổi và trong `HomeworkJobs`, ghi `solution_released_at` khi vừa đủ điều kiện. Yêu cầu sửa và kết quả chưa có ở task này nên truyền danh sách rỗng.
  - `DueDates.next(OffsetDateTime current, OffsetDateTime lessonStart, SessionPhase phase, OffsetDateTime now) → Due(OffsetDateTime at, boolean waiting, boolean fixed)`.
  - `Progress.of(...) → Status` theo "Vòng đời".
  - `POST /coursework/homework/batches`, `GET /coursework/homework`, `GET|PATCH /coursework/homework/{id}`, `POST …/{id}/open|close|reopen|cancel|archive|extend|correct|replace|solution|save-template`.

Bảng `homework(id, batch_id, plan_id, course_id, session_id, tutor_id, learner_id, source_item_id, title, version, grading, max_points, answer_mode, max_submissions, due_mode, due_session_id, due_waiting, due_at, remind, late_policy, late_until, solution_policy, solution_released_at, status, open_at, opened_at, closed_at, cancelled_at, replaces_id, created_at)`, duy nhất `(batch_id, plan_id)`; `homework_versions(id, homework_id, no, content jsonb, note, created_at)`, duy nhất `(homework_id, no)`; `homework_events(id, homework_id, actor_id, kind, detail jsonb, created_at)`; `homework_reminders(homework_id, kind, due_at)` khóa chính cả ba cột. File của đề, tài liệu tham khảo và lời giải nằm ở `file_uses` theo mã phiên bản; của bài mẫu là `TEMPLATE` theo mã mục kho.

- Giao nhiều lớp: web gửi `batchId` và một mục cho mỗi kỳ (`planId`, `sessionId`, `dueMode`, `dueAt`, `maxPoints`, nội dung chỉnh riêng). Mỗi mục một transaction; trả `[{planId, homeworkId | error}]`. Gửi lại chỉ tạo mục còn thiếu. Người học chỉ nhận bài của mình, không có `batchId` hay số lớp trong dữ liệu trả về.
- Giao lúc nào cũng `Classes.refresh` trước; bài hẹn giờ kiểm tra lại lúc mở, kỳ không còn `CONFIRMED` thì về `DRAFT` và gửi `HOMEWORK_NEEDS_TUTOR`.
- Cách chấm:
  - `PER_QUESTION`: có ít nhất một câu, tổng điểm các câu bằng `maxPoints` (1–100, tối đa 2 chữ số thập phân).
  - `OVERALL`: chỉ có `maxPoints`, câu hỏi không có điểm riêng. Dùng cho đề PDF, đề ảnh. Trắc nghiệm chỉ hiện đúng hay sai để gia sư tham khảo.
  - `COMMENT`: không có điểm ở đâu cả.
  - Dạng trả lời `CONFIRM` không có câu hỏi, không chấm.
- Câu lấy từ ngân hàng được chép ở máy chủ. Mỗi câu phải qua `QuestionBank.usable(question, subject, level, tutor)` với môn, cấp của kỳ; câu riêng của gia sư khác cũng mang trạng thái `APPROVED`, nên không được chỉ xét trạng thái.
- Trước khi có bài nộp: sửa đề tạo `version` mới, giữ nháp người học, báo `HOMEWORK_CHANGED`. Đã có bài nộp: chỉ `correct` (ghi chú đính chính, không đổi đề), `extend` hoặc `replace` (giao bài mới, hủy bài cũ trong cùng transaction).
- `due_mode`: `NONE`, `FIXED`, `NEXT_SESSION`. Lúc giao, `NEXT_SESSION` chọn buổi `AHEAD` sớm nhất của lớp sau buổi gắn bài (hoặc sau lúc giao) và lưu `due_session_id`. Không có buổi nào thì bắt gia sư chọn hạn khác. Từ đó hạn chỉ theo **đúng buổi này**:
  - Buổi dời giờ: hạn theo giờ mới. Giờ mới sớm hơn thì hạn là mốc muộn hơn giữa giờ mới và 24 giờ kể từ lúc dời, không bao giờ muộn hơn hạn cũ.
  - Buổi đang học hoặc đã dạy: hạn vẫn là `start_at` của buổi, nên gia sư bấm bắt đầu sớm hay muộn không làm đổi hạn.
  - Buổi `PAUSED`: `due_waiting = true`, không quá hạn, không nhắc, không tính muộn. Xếp bù xong thì hạn là giờ bù.
  - Buổi `STOPPED`: hạn là mốc muộn hơn giữa hạn cũ và 24 giờ kể từ lúc hủy, chuyển thành `FIXED`, báo gia sư `HOMEWORK_NEEDS_TUTOR`.
  - Lịch có thêm buổi mới, đổi thứ tự hoặc có kỳ gia hạn: không ảnh hưởng. Gia sư đổi buổi làm mốc bằng `extend`.
  - Đổi hạn thì gửi `HOMEWORK_CHANGED`.
- Quá hạn không tự đổi trạng thái bài: bài vẫn `OPEN` tới khi gia sư đóng, `SubmitRight` quyết định còn nộp được không. Trước khi gửi nhắc hoặc mở đáp án theo hạn `NEXT_SESSION`, job `refresh` kỳ của buổi; booking không trả lời thì để lượt sau.
- Hủy buổi: bài đã giao giữ nguyên, gia sư thấy "Buổi của bài này đã hủy" cùng ba lựa chọn giữ, gia hạn, hủy bài.
- `late_policy`: `REFUSE`, hoặc `ACCEPT` tới `late_until` (trống là tới khi đóng). Nộp đúng bằng hạn là đúng hạn.
- `solution_policy`: `WITH_RESULT` (mốc là lúc lần nộp mới nhất được trả), `AFTER_DUE` (hạn, hoặc `late_until` nếu nhận muộn), `MANUAL` (gia sư bấm). Tới mốc mà người học còn quyền nộp thì chưa mở, theo `Solutions.open`.
- Nhắc: theo bảng "Thông báo"; bỏ qua bài đã nộp mà không có yêu cầu sửa, đã hủy, đã đóng. Bài giao khi còn dưới 2 giờ chỉ nhận nhắc quá hạn. Bật tắt từng bài bằng `remind`. Email dùng `EmailText.INSTEAD`; `refType = HOMEWORK` → `/{role}/homework/{id}`.
- `HomeworkJobs` là `DemoJob`; `nextDue()` là mốc sớm nhất trong: giờ mở, hạn, `late_until`, các mốc nhắc.

- [ ] Test `DueDatesTest`: dời sớm, dời muộn, tạm dừng rồi xếp bù, hủy, bấm bắt đầu sớm 5 phút, đã dạy. `ProgressTest`: đủ 8 trạng thái. `SubmitRightTest`, `SolutionsTest`: từng dòng ở "Vòng đời". `HomeworkRulesTest`: ba cách chấm, tổng điểm, câu thiếu đáp án, `CONFIRM` có câu hỏi.
- [ ] Test `one_template_two_classes`: hai hạn khác nhau, gửi lại batch sau khi lớp B lỗi chỉ tạo B; JSON của người học A không có mã của lớp B.
- [ ] Test `the_learner_never_gets_the_solution_early`: chuỗi đánh dấu trong `correct`, `explanation`, `solution` và file `SOLUTION` (404) cho tới đúng mốc của từng chính sách.
- [ ] Test `a_moved_lesson_moves_the_due_date_and_the_reminder`; `a_cancelled_lesson_keeps_the_homework`; `a_scheduled_homework_of_an_ended_period_is_not_opened`; `an_exercise_without_due_date_is_never_overdue`; `closing_and_reopening`.
- [ ] Test `starting_the_lesson_does_not_move_the_due_date`; `a_late_event_sends_no_wrong_reminder` (booking đã dời, sự kiện chưa tới, job chạy); `one_jump_over_many_deadlines`; `reminders_can_be_turned_off`.
- [ ] Test `another_tutors_private_question_is_refused` (câu `APPROVED` của gia sư B); `a_learners_file_cannot_go_into_a_homework` (gia sư gắn file bài nộp của lớp A vào đề lớp B → 404).
- [ ] Test `purging_a_template_keeps_the_homework_and_its_files`.
- [ ] Commit `feat(assessment): assign homework to one or more classes`

### Task 10: nháp, nộp bài và kết quả tự chấm

**Files:**
- Create: `V20__submissions.sql`, `assessment/.../homework/{HomeworkDrafts,Submissions,SubmissionController,AutoMarks,Results}.java`
- Modify: `FileAccess.java`
- Test: `homework/AutoMarksTest.java`, `assessment/.../SubmissionsPostgresTest.java`

**Interfaces:**
- Consumes: `Homeworks.lock`, `Blobs`.
- Produces: `GET|PUT /coursework/homework/{id}/draft` (LEARNER), `POST /coursework/homework/{id}/submissions`, `GET …/submissions`, `GET …/submissions/{no}`; `Draft(int revision, Map<UUID, String> answers, String text, List<FileRef> files, OffsetDateTime savedAt)`; `SubmitRequest(UUID clientId, int draftRevision, int homeworkVersion)`. `Results.publish(UUID submissionId, UUID actor, BigDecimal score, Marks marks, String reason)`: thêm một bản kết quả và trả bài; `Results.official(UUID homeworkId)`. `Marks(BigDecimal total, Map<UUID, BigDecimal> points, Map<UUID, String> notes, String comment)`.

Bảng `homework_drafts(homework_id PK, revision, answers jsonb, text, saved_at)`; `submissions(id, homework_id, no, client_id, version_no, answers jsonb, text, actor_id, submitted_at, late, state, auto_marks jsonb, returned_at)`, duy nhất `(homework_id, no)` và `(homework_id, client_id)`, `state` là `SUBMITTED`, `REPLACED`, `GRADING`, `REDO`, `RETURNED`; `grade_versions(id, submission_id, no, score, marks jsonb, actor_id, reason, created_at)`, duy nhất `(submission_id, no)`, chỉ thêm, không bao giờ sửa. File nằm ở `file_uses`: `DRAFT`, `SUBMISSION`, `GRADE`; ghi chú từng ảnh ở cột `note`.

- Lưu nháp gửi `revision` đang có. Cũ hơn thì 409 `DRAFT_CHANGED` kèm bản trên máy chủ; cùng nội dung thì coi như đã lưu. Văn bản tối đa 20.000 ký tự, 20 file mỗi bài. Lưu nháp cũng lấy `Homeworks.lock`, nên không đổi được file giữa lúc đang chụp bài nộp.
- Nộp là chụp bản nháp **trên máy chủ**, không nhận nội dung trong request. Trong một transaction, sau `Homeworks.lock`, theo thứ tự: `client_id` đã có → trả đúng bài đó; `homeworkVersion` là bản hiện tại (`HOMEWORK_CHANGED`); `draftRevision` là bản hiện tại (`DRAFT_CHANGED`); `SubmitRight` không phải `NONE`; có nội dung. Hạn so với `AppTime.now()` đọc **sau** khi có khóa. Bị từ chối thì nháp còn nguyên.
- Bài có hạn `NEXT_SESSION` mà bản chiếu nói đã muộn: `Classes.refresh` trước khi khóa rồi mới xét. Booking không trả lời thì 503, giữ nháp, người học thử lại; không từ chối vĩnh viễn theo lịch có thể đã cũ.
- Lần nộp trước còn `SUBMITTED` thì chuyển `REPLACED`: vẫn nằm trong lịch sử, không còn trong hàng chờ chấm.
- Sau khi nộp, nháp giữ nội dung để nộp lại, `revision` tăng. Hết hạn không tự nộp.
- Lượt làm lại thuộc T12; ở task này `SubmitRight` chỉ cho `NORMAL` hoặc `NONE`.
- Trắc nghiệm chấm lúc nộp vào `auto_marks`, lưu từng câu, tách khỏi phần chấm tay, chưa trả cho người học. Bài `PER_QUESTION` chỉ có trắc nghiệm thì gọi `Results.publish` ngay trong transaction nộp; `CONFIRM` thì `RETURNED` ngay, không có điểm.
- Kết quả chính thức: lần nộp có `no` lớn nhất trong các lần đã trả có điểm, lấy bản `grade_versions` mới nhất của lần đó. Sửa điểm một lần nộp cũ không đổi kết quả chính thức.
- Gia sư chỉ nhận cờ "đang làm", không có đường đọc nháp.

- [ ] Test `submitting_twice_at_once_is_one_submission` (hai luồng cùng `clientId`; hai luồng khác `clientId` khi còn một lượt → một thành công).
- [ ] Test hai luồng, mỗi cặp chạy cả hai thứ tự: lưu nháp và nộp, sửa đề và nộp, đóng bài và nộp, hủy và nộp. Bài nộp luôn khớp đúng một bản nháp và một phiên bản đề.
- [ ] Test `a_multiple_choice_homework_with_attempts_left_shows_only_the_score`: JSON không có `correct`, `explanation` hay câu nào đúng; hết lượt thì có và không nộp được nữa.
- [ ] Test `before_at_and_after_the_deadline`: một giây trước, đúng hạn, một giây sau, với `REFUSE`, `ACCEPT` và `late_until`; request chờ khóa qua hạn bị tính muộn; buổi làm mốc vừa dời muộn mà sự kiện chưa tới → không bị tính muộn; booking tắt → 503 và còn nháp.
- [ ] Test `an_edit_between_reading_and_submitting_is_told`; `a_refused_submission_keeps_the_draft`; `the_tutor_cannot_read_a_draft_or_its_files`; `another_learner_cannot_attach_my_file`.
- [ ] Test `after_the_period_ends_open_homework_can_still_be_handed_in`.
- [ ] Commit `feat(assessment): save drafts and take submissions once`

### Task 11: màn hình soạn, giao, làm và nộp

**Files:**
- Create: `web/src/app/(workspace)/{tutor,learner}/homework/page.tsx`, `…/homework/[id]/page.tsx`, `web/src/features/coursework/homework/{homework-editor,assign-dialog,my-homework,do-homework,page-photos}.tsx`, `{homework-state,draft-sync,photo}.ts` cùng `*.test.ts`
- Modify: `plan-view.tsx` (tab `bai-tap`), `lesson-page.tsx`, `nav-config.ts`, `labels.ts`, `todos.ts`

**Interfaces:**
- Consumes: `uploadQueue`, `<Uploader>`, `<Viewer>` (T5), API T9–T10, `BankPicker`, `inTime` (`attempt-sync.ts`), `keep.ts`.
- Produces: `draftSync({ save, draft, keep, show })` với `edit(patch)`, `choose("mine" | "server")`, `flush()`; `toUpload(file: File, turns: 0|1|2|3) → Promise<File>`.

- Nháp gửi sau khi dừng gõ 1 giây, dài nhất 10 giây; chưa gửi được thì giữ ở máy theo tài khoản và bài. Xung đột thì hiện hai bản và để người học chọn, không tự gộp. Hiện "Đã lưu lúc…", "Đang lưu", "Mất kết nối, bài đang giữ trên máy này".
- Ảnh luôn vẽ lại qua canvas: xoay theo lựa chọn, cạnh dài tối đa 2.200 px, JPEG 0,85, không còn EXIF; xem trước là chính ảnh sẽ nộp. `accept="image/jpeg,image/png,application/pdf"` để iPhone tự đổi HEIC.
- Trang ảnh: thêm nhiều ảnh, sắp xếp bằng nút lên/xuống và kéo thả, xoay, thay một ảnh tại chỗ, ghi chú từng ảnh, xem cỡ thật để kiểm tra chữ trước khi nộp. Ô trả lời chữ có đếm từ.
- Giao bài: lối vào từ kho, lớp, buổi học, giáo án và trang Bài tập. Chọn nhiều lớp rồi xem trước từng người nhận với đề, hạn, thang điểm của chính họ; bật tắt nhắc hạn; báo kết quả từng lớp.
- Nút nộp chờ mọi file xong và nháp đã lưu, rồi hỏi xác nhận (số câu đã trả lời, số file, lượt còn lại, muộn hay không). Phụ huynh đứng tên thì hiện "Nộp thay cho <tên học sinh>". Mất phản hồi: gửi lại cùng `clientId`, không tạo mã mới.
- "Bài tập của tôi" xếp: cần làm lại, quá hạn còn nộp được, sắp hết hạn, còn lại.

- [ ] Test `draft-sync`: mất mạng rồi có lại; 409 hiện lựa chọn; gõ tiếp trong lúc đang gửi không mất chữ. Test `homework-state`: thứ tự, nhãn hạn, bài không hạn.
- [ ] Kiểm tra bằng trình duyệt ảnh 4000×3000 có EXIF xoay và GPS: ảnh nộp đứng thẳng, dưới 10 MB, không còn thẻ GPS; chữ viết tay cỡ 5 mm trên trang A4 vẫn đọc được ở cỡ thật.
- [ ] Commit `feat(web): write, assign, do and hand in homework`

---

## Đợt 5: chấm bài (5.6)

### Task 12: chấm, trả, yêu cầu làm lại

**Files:**
- Modify: `FileAccess.java`, `SubmitRight.java`, `Submissions.java`, `HomeworkJobs.java`
- Create: `V21__grading.sql`, `assessment/.../homework/{Grades,GradeController,Discussion}.java`, `web/src/features/coursework/grading/{queue,grade-page,result,discussion}.tsx`, `marks.ts`, `marks.test.ts`, `web/src/app/(workspace)/tutor/homework/[id]/submissions/[no]/page.tsx`
- Test: `assessment/.../GradingPostgresTest.java`

**Interfaces:**
- Consumes: `Submissions`, `AutoMarks`, `Results`, `Marks`, `SubmitRight`, `Progress`.
- Produces: `GET /coursework/grading?courseId&learnerId&subject&homeworkId&submittedFrom&submittedTo&attempt&state&page`, `POST …/submissions/{no}/grading` (nhận chấm), `DELETE …/grading` (bỏ nhận), `PUT …/grade` (nháp), `POST …/return`, `POST …/redo {dueAt, questionIds, notes, comment}`, `PATCH|DELETE …/redo` (đổi hạn, rút), `POST …/regrade {reason}`, `GET|POST /coursework/homework/{id}/comments`, `POST …/comments/read`. `state` lọc được `NEW`, `LATE`, `RESUBMITTED`, `GRADING`, `RETURNED`.

Bảng `grade_drafts(submission_id PK, revision, marks jsonb, saved_at)`; `redo_requests(id, homework_id, submission_id UNIQUE, question_ids uuid[], notes jsonb, comment, due_at, created_at, withdrawn_at)`; `submissions` thêm `redo_id UNIQUE → redo_requests`; `homework_comments(id, homework_id, submission_no, author_id, client_id, body, created_at)`; `homework_comment_reads(homework_id, account_id, read_at)`. File chữa đang soạn là `GRADE_DRAFT`; khi trả bài được chép sang `GRADE` theo mã `grade_versions`.

- Người học chỉ đọc `grade_versions` và yêu cầu sửa; không API nào của người học đọc `grade_drafts`. Có điểm nháp không làm lộ trạng thái ngoài "đang chấm".
- Nhận chấm khóa nộp lại của bài đó. Gia sư bỏ nhận, trả bài hoặc yêu cầu làm lại thì hết khóa.
- Trả bài kiểm tra theo cách chấm:
  - `PER_QUESTION`: mọi câu tự luận có điểm từ 0 tới điểm tối đa; tổng là phần tự chấm cộng phần chấm tay, làm tròn 2 chữ số một lần ở cuối (`Scoring.score`).
  - `OVERALL`: có `total` từ 0 tới `maxPoints`.
  - `COMMENT`: có nhận xét hoặc file chữa, không đòi điểm.
  - Thiếu thì 400 `NOT_GRADED`, nêu phần còn thiếu.
- Yêu cầu sửa gắn với đúng một lần nộp, nêu câu cần sửa, nhận xét và hạn mới. Lần nộp kế tiếp ghi `redo_id`, nên yêu cầu dùng đúng một lần và không tính vào `max_submissions`. Được tạo cả khi bài đã đóng hoặc kỳ đã hết; không được khi đáp án đã mở hoặc bài đã hủy. Rút yêu cầu thì lần nộp đó về `GRADING`.
- Hạn yêu cầu sửa vào `nextDue()` và được nhắc như hạn thường.
- Kết quả chính thức theo T10. Mọi bản kết quả và phản hồi cũ xem lại được theo từng lần nộp, kể cả nhận xét và file chữa trước khi sửa.
- Sửa sau khi trả: bắt buộc lý do 5–500 ký tự, thêm một bản `grade_versions` (người sửa, lúc sửa, lý do; điểm cũ là bản trước), `returned_at` giữ nguyên, báo người học. Hai tab cùng sửa: gửi số bản đang xem, cũ thì 409 `RESULT_CHANGED`.
- Trao đổi: hai bên, tối đa 2.000 ký tự, `client_id` chống trùng, không có file. Mở phần trao đổi thì ghi `read_at`; chỉ gửi `HOMEWORK_COMMENT` khi bên kia đã đọc hết các tin trước đó.
- Không tự cho 0 điểm bài chưa nộp.

- [ ] Test `the_whole_round`: nộp 1 → chấm nháp (người học không thấy điểm) → yêu cầu sửa hai câu → nộp 2 → trả → sửa điểm có lý do; sau mỗi bước đọc bằng cả hai tài khoản.
- [ ] Test `cannot_return_with_an_ungraded_part`; `no_new_submission_while_grading`; `closing_keeps_grading_open`; `cancelling_keeps_the_history`; `two_tabs_grading_get_a_conflict` (`draft_revision`).
- [ ] Test `a_pdf_homework_gets_one_overall_score`; `a_comment_homework_needs_no_score`.
- [ ] Test `two_rounds_of_corrections`: hai yêu cầu sửa liên tiếp, hết lượt thường, bài đã đóng, kỳ đã hết; mỗi yêu cầu chỉ nhận một bài dù hai tab cùng nộp; quá hạn sửa với `REFUSE` và `ACCEPT`; có nhắc hạn sửa.
- [ ] Test `correcting_the_first_attempt_keeps_the_official_result`: trả lần hai rồi sửa điểm lần một; nhận xét và file chữa cũ vẫn mở được.
- [ ] Test `no_corrections_after_the_solution_is_open`; hai luồng: nhận chấm và nộp, hủy và trả bài.
- [ ] Test hàng chờ: từng bộ lọc, lần nộp bị thay không xuất hiện.
- [ ] Test `marks.ts`: dấu phẩy thập phân, tổng, vượt điểm tối đa.
- [ ] Máy tính: đề, bài làm, ô chấm cạnh nhau. Điện thoại: `UrlTabs`, đổi tab không mất chữ đang gõ.
- [ ] Commit `feat: grade homework, return it or ask for corrections`

---

## Đợt 6: AI soạn học liệu (5.7)

### Task 13: AI viết nháp

**Files:**
- Create: `ai-service/src/main/resources/db/migration/V8__material_ai.sql`, `ai-service/src/main/java/vn/giasu/ai/materials/{MaterialController,MaterialWriter}.java`, `ai-service/.../control/MockMaterial.java`, `assessment/.../library/LibraryAiController.java`, `web/src/features/coursework/ai/{ai-panel.tsx,pdf-text.ts}`
- Modify: `AiFeature.java`, `AiStep.java`, `AiService.java`, `MockAi.java`, `assessment/.../ai/{AiTasks,AiClient}.java`, `web/src/features/ai/uses.ts`, nhãn ở `ai-features.tsx`
- Create: `assessment/src/main/resources/db/migration/V22__library_ai.sql`
- Test: `ai/.../MaterialWriterTest.java`, `assessment/.../LibraryAiPostgresTest.java`

**Interfaces:**
- Consumes: `AiService.begin/answer/finish`, `AiSchema`, `QuestionCheck`, `AiTasks.start`.
- Produces: `AiFeature.MATERIAL` (TUTOR, 20 lượt/ngày, 8.192 token); `POST /api/v1/ai/internal/materials/write`; `AiTasks.On.LIBRARY("library_item_id")`; `POST /coursework/library/items/{id}/ai`, `GET|DELETE …/ai/{taskId}`.

Yêu cầu: `kind` là `THEORY`, `LESSON`, `EXERCISES`, `SUMMARY`, `REWRITE`; môn, cấp, chủ đề, trình độ, mục tiêu, số phút, hình thức, số câu, dạng câu, phân bố độ khó, yêu cầu thêm (500 ký tự), `sourceText` (20.000 ký tự).

- Kết quả nằm ở `ai_tasks.result`, **không ghi vào mục kho**. Gia sư xem và bấm "Chèn" từng phần; chèn là sửa tay bình thường. Nhờ vậy AI không bao giờ ghi đè phần đã sửa. Tạo lại một phần là một lượt mới cho phần đó.
- Nhật ký: `AiService.save` coi `MATERIAL` như `PRACTICE` (`numbersOnly`): không lưu prompt, câu trả lời, và bỏ nội dung lỗi khi câu trả lời hỏng. Admin chỉ thấy tài khoản, model, token, thời gian, trạng thái. `PiiMasker` không thay được việc này vì không nhận ra mọi tên người.
- Nguồn là văn bản gia sư thấy và sửa được trước khi gửi: dán vào, lấy từ mục kho, hoặc rút chữ từ PDF ngay trong trình duyệt (`pdf.js`). PDF chụp ảnh không có chữ thì nói không đọc được. DOCX, PPTX, ảnh: chưa hỗ trợ, màn hình ghi rõ.
- Chỗ dán văn bản có lời nhắc "Không dán bài làm hoặc thông tin của học sinh". Hệ thống không tự nhận ra được, nên biên bản và giao diện không hứa chặn hoàn toàn.
- Assessment dựng yêu cầu từ danh sách trường cho phép, không gửi `privateNotes`, tên lớp, mã người học. `PiiMasker` chạy sẵn trong `AiService`. Không có đường nào nhận mã bài nộp hay bài làm.
- Kiểm tra kết quả: đủ trường, tổng phút bằng số phút yêu cầu ±10%, trắc nghiệm qua `QuestionCheck`, công thức qua kiểm tra LaTeX đang dùng cho câu hỏi. Thiếu thì `AiFailure.BAD_FORMAT`, hoàn lượt.

- [ ] Test ai-service: Mock đủ 5 `kind`; đầu ra thiếu trường; LaTeX hỏng; tổng phút lệch.
- [ ] Test ai-service: đặt chuỗi đánh dấu vào nguồn, kết quả và câu trả lời hỏng; `GET /api/v1/ai/admin/logs` và bảng `ai_logs` không chứa chuỗi nào.
- [ ] Test assessment: AI tắt, hết lượt, lỗi giữa chừng → mục kho không đổi, soạn tay vẫn lưu được; yêu cầu gửi đi không chứa chuỗi đánh dấu trong `privateNotes`; gia sư khác không đọc được kết quả.
- [ ] Biên bản ghi rõ: đã thử với Mock; provider thật chỉ ghi khi đã thử.
- [ ] Commit `feat(ai): draft lessons and exercises for tutors`

---

## Đợt 7: tổng quan, lưu trữ, nghiệm thu (5.8)

### Task 14: lưu trữ và dọn dẹp

**Files:**
- Create: `assessment/.../files/Retention.java`
- Modify: `assessment/src/main/resources/application.yaml` (`coursework.retention.enabled`, mặc định `false`)
- Test: `assessment/.../RetentionPostgresTest.java`

- `Retention` là `DemoJob`. Lớp đủ điều kiện khi kỳ cuối đóng trước `AppTime.now().minusMonths(12)` theo bản chiếu. Với từng lớp:
  1. `Classes.refreshCourse`, rồi kiểm tra lại: không có kỳ gia hạn mới, mọi kỳ đã đóng đủ 12 tháng, không kỳ nào `caseOpen`. Booking không trả lời thì bỏ qua lượt này.
  2. Bỏ qua lớp còn bài nộp `SUBMITTED` hoặc `GRADING`.
  3. Đóng các bài còn `OPEN`.
  4. Đặt `expired_at` cho các dòng `file_uses` của lớp: nháp, bài nộp, bài chữa, đề, tài liệu tham khảo, lời giải, giáo án buổi; và phiên bản tài liệu không còn trong kho mà mọi nơi chia sẻ đều thuộc lớp đã hết hạn. Ghi `class_plans.files_expired_at` để không xét lại lớp này.
  5. `Blobs.purgeUnused` cho các file đó. File còn ở kho, bài mẫu hoặc lớp khác vẫn còn một dòng chưa hết hạn nên không bị đụng.
- `coursework.retention.enabled = false` thì chỉ ghi log số lớp, số file, số byte sẽ xóa, không ghi tên. Chỉ bật trên server sau khi xem số này và đã có bản sao lưu: **xóa nội dung file không hoàn tác được**.
- Vòng đời file khác: file ở mục thùng rác giữ tới khi xóa hẳn; file ẩn của lớp, file của bài đã hủy và nháp bỏ dở giữ tới khi lớp hết hạn lưu.
- Người học mở file đã xóa nhận 410 `FILE_PURGED`, giao diện hiện ngày xóa (`Attachment` có sẵn).

- [ ] Test: một giây trước và sau mốc 12 tháng lịch, kỳ đóng ngày 29/02; vụ việc đang mở; kỳ gia hạn mà sự kiện chưa tới; bài chưa chấm; file dùng chung với lớp khác hoặc còn trong kho; gắn file đúng lúc đang dọn; tắt công tắc thì không xóa gì.
- [ ] Thử phục hồi: `pg_dump` database assessment, khôi phục sang database khác, so `sha256` của mọi file. Ghi kết quả vào biên bản.
- [ ] Commit `feat(assessment): remove coursework files a year after a class ends`

### Task 15: tổng quan và Classroom

**Files:**
- Create: `assessment/.../homework/{Overview,OverviewController}.java`, `web/src/features/coursework/overview-cards.tsx`, `web/src/features/coursework/lesson-coursework.tsx`
- Modify: `web/src/features/workspace/{tutor,learner}-overview.tsx`, `lesson-page.tsx`
- Test: `homework/OverviewTest.java`

**Interfaces:**
- Produces: `GET /coursework/overview` (TUTOR, LEARNER) → `{assigned, waiting, overdue, toGrade, redo, completion: {done, of}, onTime: {done, of}, average: {score, of}}`; người học có thêm `todo` (5 bài gần hạn nhất, cần sửa lên đầu), `returned` (5 bài chữa mới nhất), `materials` (5 tài liệu mới nhất), mỗi mục đủ mã và hạn để mở thẳng.

| Chỉ số | Tử số | Mẫu số |
|---|---|---|
| Hoàn thành | bài `DONE` hoặc `GRADED` | bài đã mở, trừ `CANCELLED`, `DRAFT`, `SCHEDULED` |
| Đúng hạn | bài có lần nộp đầu không muộn | bài có hạn, và đã nộp hoặc đã quá hạn |
| Điểm trung bình | tổng kết quả chính thức quy về thang 10 | bài có điểm đã trả (`OVERALL`, `PER_QUESTION`) |

Mỗi bài giao tính một lần dù nộp nhiều lần. Bài thay thế tính, bài bị thay (đã hủy) không tính. Mẫu số 0 thì hiện "Chưa có", không hiện 0%.

- Trang buổi học: trước giờ hiện tài liệu chuẩn bị và bài cũ; trong giờ gia sư mở giáo án, công bố từng hoạt động; sau giờ gửi tài liệu, giao bài. Các phần này tải riêng: lỗi ở đây không chặn báo cáo, xác nhận buổi hay thanh toán. Dùng cho cả online và trực tiếp.

- [ ] Test `OverviewTest`: bài không hạn, bài hủy, bài cần sửa, nộp muộn rồi hoàn thành, thang 100 và thang 10, mẫu số 0.
- [ ] Test web: assessment trả 503 thì trang buổi học vẫn nộp được báo cáo.
- [ ] Commit `feat: bring coursework into the lesson page and the overviews`

### Task 16: nghiệm thu

**Files:**
- Create: `web/tests/e2e/coursework.spec.ts`, `docs/acceptance/2027-01-phase-5-coursework.md`
- Modify: `web/tests/e2e/permissions.spec.ts`, `docs/api/README.md`, `docs/architecture/{domain-map,flows,diagrams}.md`, `DESIGN.md`, `README.md`, `task.md`

- [ ] E2E trên `lumi-e2e` (không chạy trên `giasu`): một giáo án cho hai lớp → hẹn gửi tài liệu → đổi giờ một lớp → giao hai hạn khác nhau → nộp ảnh → yêu cầu sửa hai câu → nộp lại → trả điểm → gia hạn rồi mở lịch sử.
- [ ] E2E lỗi: ngắt mạng khi tải và khi xác nhận nộp, bấm hai lần, hai tab, hết phiên, đổi tài khoản ở tab khác, đường dẫn đã thu hồi.
- [ ] `permissions.spec.ts`: mọi endpoint mới; GET theo chủ sở hữu thêm vào `BY_OWNER`. Thử gia sư khác, người học khác, CSKH, Admin.
- [ ] Đồng hồ demo: trước, đúng, sau mốc công bố, hạn nộp, nhắc 24 giờ và 2 giờ, thùng rác 30 ngày, lưu trữ 12 tháng; nhảy một lần qua nhiều mốc.
- [ ] Đối chiếu trước và sau luồng: bảng điểm khảo thí, lịch, nghiệm thu, số dư mô phỏng, EXP, Hạng không đổi.
- [ ] 360 px và 1440 px, bàn phím, mạng chậm.
- [ ] Đo trên server trước khi triển khai: RAM và ổ đĩa còn trống, kích thước database và bản sao lưu, 6 lượt tải file 10 MB cùng lúc. Ổ trống phải đủ cho 3 GB file cộng WAL và một bản sao lưu; không đủ thì hạ trần. Không phục hồi thử trên chính server.
- [ ] `mvn -B -f server/pom.xml verify`, `npm --prefix web run typecheck`, `npm --prefix web test`, `npm --prefix web run build`.
- [ ] Dựng lại `booking-service assessment-service ai-service notification-service api-gateway web`, rồi khởi động lại `api-gateway`.
- [ ] Chỉ đánh dấu `task.md` cho việc đã kiểm. Codex soi toàn bộ code một lần sau khi xong đợt 7.
- [ ] Commit `docs: record the acceptance of phase 5`

## Thứ tự và phát hành

T1 → T2 → T3 → T4 → T5; T6 cần T2 và T4; T8 cần T6; T9 cần T2 và T4; T9 → T10 → T11 → T12; T13 cần T4 và T8; T14 cần T6, T8 và T12; T15 cần T12. Mỗi đợt là một PR vào `develop` chạy được độc lập; mục điều hướng chỉ thêm khi trang của nó đã có. Sau đợt 4, bài trắc nghiệm đã có kết quả; bài tự luận nằm ở "đã nộp" cho tới đợt 5, nên không triển khai đợt 4 lên server khi chưa có đợt 5.

Mỗi task có migration riêng, nên không đợt nào phải sửa file đã phát hành.

Triển khai: sao lưu, rồi booking, ai, notification, assessment, gateway, web. Assessment đọc sự kiện từ đầu topic (`auto-offset-reset: earliest`), `ClassSync` bù phần thiếu.

Quay lui theo thứ tự ngược lại, chỉ đổi code, không lùi migration:
- Web, gateway: an toàn, chức năng biến khỏi giao diện.
- Assessment: các bảng mới nằm yên. Trước khi quay lui qua đợt 6, kết thúc hoặc xóa việc AI của kho trong `ai_tasks`, vì bản cũ không biết loại này.
- AI: bản cũ không biết `MATERIAL`; kiểm tra màn hình cấu hình và nhật ký AI của bản cũ đọc được khi database có dòng này, nếu không thì giữ bản mới.
- Booking: trigger vẫn ghi sự kiện mà không ai đọc; vô hại. Muốn dừng thì thêm migration mới gỡ trigger.
- File đã bị `Retention` xóa chỉ lấy lại được từ bản sao lưu.

## Truy vết yêu cầu

| Mục | Task |
|---|---|
| 5.1 kho, file, hạn mức, phiên bản | T3, T4, T5 |
| 5.2 chia sẻ, công bố, lượt xem | T6, T7 |
| 5.3 giáo án | T8 |
| 5.4 soạn và giao | T9, T11 |
| 5.5 nháp và nộp | T10, T11 |
| 5.6 chấm | T12 |
| 5.7 AI | T13 |
| 5.8 tổng quan, Classroom, nghiệm thu | T14, T15, T16 |

## Kết quả Codex soi kế hoạch (02/01/2027)

Codex kết luận cần sửa, 25 rủi ro và 6 điểm thiếu. Người dùng chọn sửa hết và dùng các mặc định đề xuất. Cột "Phần không nhận" ghi chỗ Codex nói chưa đúng hoặc không cần.

| Điểm | Sửa ở | Phần không nhận |
|---|---|---|
| R1 câu hỏi riêng | T9 | |
| R2 nhật ký AI | T13 | |
| R3 quyền gắn file | Global Constraints, T3, T9 | |
| R4, R16 dọn file | T3, T14 | |
| R5 buổi đã dạy | Mô hình chung, T1 | |
| R6 vụ việc, đặt lại demo | T2, T14 | không theo dõi `cases`: chỉ T14 cần và T14 luôn đọc lại booking |
| R7 kỳ nhận bài mới | Mô hình chung, T2, T6, T9 | |
| R8 lịch cũ | T9, T10 | không cần khóa cả lớp, vì hạn gắn với đúng một buổi |
| R9 hạn theo buổi | T9 | |
| R10 khóa chung | Global Constraints, T10, T12 | |
| R11 làm lại | Vòng đời, T12 | |
| R12 mở đáp án | Vòng đời, T9, T10 | |
| R13 cách chấm | T9, T12 | |
| R14 lịch sử điểm | T10, T12 | |
| R15 trần hệ thống | T3 | |
| R17 giờ dọn file | T3 | |
| R18 phục hồi, đồng hồ demo | T2, T9, T12, T14 | `earliest` vẫn đúng cho lần đọc đầu |
| R19, R20 migration, thứ tự | Global Constraints, T10, Thứ tự | |
| R21 lượt tải | T6 | quyền đọc khi còn một nơi hợp lệ vốn đã đúng |
| R22 thông báo | Thông báo, T6, T12 | |
| R23 giáo án đã công bố | T8 | |
| R24 yêu cầu nhỏ | T4, T5, T8, T11, T12, T15 | |
| R25 quay lui | T14, Thứ tự | trigger còn lại sau quay lui là vô hại |
| T1–T6 điểm thiếu | Mặc định đã chốt | T4: số đo server làm ở T16 |

## Không làm

- Bút vẽ trên ảnh/PDF (đã chốt), chuyển DOCX/PPTX để xem trước, XLSX, âm thanh, video tải lên.
- Giao bài từ chat (chờ giai đoạn 4), nhập đề từ Word (giai đoạn 6), báo cáo dài hạn và tài khoản phụ huynh (giai đoạn 7).
- AI đọc hoặc chấm bài học sinh, AI tự giao bài.
- Chống sao chép tài liệu chỉ xem, quét virus.
- Sửa các file DOCX trong `Tai lieu/`.
