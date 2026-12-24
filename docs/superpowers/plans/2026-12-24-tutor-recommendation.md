# Gợi ý gia sư: kế hoạch triển khai

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Trang `/tutors` hiện tối đa 5 gia sư phù hợp nhất với nhu cầu, kèm lý do và lưu ý.

**Architecture:** `Recommender` là hàm Java thuần trong tutor-service: lọc phương án, chấm điểm, xếp hạng. Controller nạp ứng viên bằng SQL, hỏi booking-service về buổi rảnh và payment-service về giá theo Hạng, rồi gọi hàm này. Web hiện một khối riêng phía trên danh sách tìm kiếm.

**Tech Stack:** Java 25 / Spring Boot, PostgreSQL, Testcontainers, Next.js 16, `node --test`.

**Spec:** `docs/superpowers/specs/2026-12-24-tutor-recommendation-design.md`

## Ngoài kế hoạch này

Bộ dữ liệu có nhãn, hiệu chỉnh trọng số và Precision@5 có kế hoạch riêng, vì cần người gắn nhãn. `Recommender` nhận trọng số qua tham số để phần đó gọi đúng hàm chạy thật.

## Global Constraints

- Không thêm migration, không thêm thư viện.
- Giờ nghiệp vụ dùng `AppTime` và `app_now()`.
- API nội bộ chỉ nhận vai trò `SERVICE`.
- Trọng số ban đầu: môn 0,20; cấp 0,10; học phí 0,20; lịch 0,25; hình thức 0,05; uy tín 0,20.
- Không hiện S hoặc R trên giao diện. Ngân sách không lọc gia sư.
- Kết quả của `/api/v1/tutors/search` không đổi.

## Review Focus

1. Không có gia sư nào qua bước lọc SQL: trả danh sách rỗng, không gọi booking với danh sách trống (Task 4).
2. Có ngân sách nhưng không nhập lịch, và ngược lại: chỉ gọi service cần dùng; service kia hỏng không làm hỏng gợi ý (Task 4).
3. Ngân sách rất nhỏ (1đ): điểm học phí bằng 0, không âm, gia sư vẫn xuất hiện (Task 1).
4. URL có `modeFlexible=true` nhưng thiếu `mode`: web bỏ giá trị này thay vì để API trả 400 (Task 5).
5. Sửa ngân sách không được làm danh sách tìm kiếm tải lại (Task 5).

---

### Task 1: `Recommender` và `Reasons`

**Files:**
- Create: `server/services/tutor-service/src/main/java/vn/giasu/tutor/recommend/Recommender.java`
- Create: `server/services/tutor-service/src/main/java/vn/giasu/tutor/recommend/Reasons.java`
- Test: `server/services/tutor-service/src/test/java/vn/giasu/tutor/recommend/RecommenderTest.java`

**Interfaces (Produces):**

```java
enum Criterion { SUBJECT, LEVEL, FEE, SCHEDULE, MODE, REPUTATION }
static final double[] WEIGHTS = {0.20, 0.10, 0.20, 0.25, 0.05, 0.20}; // thứ tự của Criterion
record Slot(int day, LocalTime from)
record Need(List<String> subjects, String level, Mode mode, boolean modeFlexible, String area, List<Slot> slots, Long budget)
record Tutor(UUID id, Mode teachingMode, int rank, Set<String> subjects, Set<String> videoSubjects, Set<String> areas,
             int taught, int failed, int learners, int renewals, Integer daysSinceApproval)
record Option(UUID tutorId, Mode mode)
record Price(int rank, Mode mode)
record Match(Tutor tutor, Mode mode, Long price, List<Slot> free, double[] parts, double score, double fit, boolean newTutorPick)
static List<Match> rank(Need need, Collection<Tutor> tutors, Map<Price, Long> prices, Map<Option, Set<Slot>> free, double[] weights)
static List<Match> top(List<Match> ranked, LocalDate day)
static double reputation(Tutor t)
static boolean isNew(Tutor t)
// Reasons
record Names(Map<String, String> subjects, String level)
static List<String> reasons(Match m, Need need, double[] weights, Names names)
static List<String> notes(Match m, Need need, Names names)
```

`Tutor.subjects` là các môn yêu cầu đã duyệt đúng cấp; `parts` dùng `NaN` cho tiêu chí không áp dụng. S và F làm tròn 4 chữ số. `daysSinceApproval` là số ngày trọn; `null` nghĩa là không có lịch sử duyệt, không tính là gia sư mới.

- [x] Viết test: bảng R; ví dụ A = 0,8211 và B = 0,6472; đủ ma trận hình thức/`modeFlexible`/địa bàn; FLEX rảnh hai ngày ở hai hình thức; ngưỡng 50%; học phí với ngân sách 1đ; thứ tự khi bằng điểm.
- [x] Viết test chỗ gia sư mới: chỉ nhập môn và cấp (S 0,9530 và 0,76); trọng số uy tín 0,75; F chênh 0,15 và 0,1501; đã có người mới; đúng 5 ứng viên; ngày 90/91; 4/5 buổi; một buổi lỗi; luân phiên khi đổi ngày.
- [x] Viết test thêm môn không làm giảm S trên lưới trọng số; test lý do và lưu ý theo đúng chuỗi trong spec.
- [x] Chạy `mvn -B -f server/pom.xml -pl services/tutor-service -am test "-Dtest=RecommenderTest" "-Dsurefire.failIfNoSpecifiedTests=false"`. Mong đợi: lỗi biên dịch vì chưa có class.
- [x] Viết hai class. Chạy lại lệnh trên. Mong đợi: PASS.

### Task 2: buổi rảnh theo hình thức ở booking-service

**Files:**
- Modify: `server/services/booking-service/src/main/java/vn/giasu/booking/availability/{AvailabilityController,FreeTime}.java`
- Test: `server/services/booking-service/src/test/java/vn/giasu/booking/BookingApiPostgresTest.java`

**Interfaces (Produces):** `POST /api/v1/bookings/internal/availability/match`

```json
{"tutorIds":["…"],"fromDate":"2026-12-25","weeks":4,"slots":[{"dayOfWeek":1,"startTime":"18:00"}]}
```

trả `[{"tutorId":"…","mode":"ONLINE","slots":[{"dayOfWeek":1,"startTime":"18:00"}]}]`; cặp không rảnh buổi nào thì không có dòng.

- [x] Viết test: buổi chốt, tạm giữ, đã hủy; cách đúng 60 phút và 59 phút; khung hết hiệu lực giữa kỳ; bận một trong bốn tuần; buổi trước ngày đầu và sau ngày cuối kỳ không tính, buổi đúng ngày đầu và ngày cuối có tính; khung `ONLINE` không cho phương án `OFFLINE`; người gọi không phải `SERVICE` nhận 403; `tutorIds` rỗng nhận 400.
- [x] Viết API: một truy vấn khung và một truy vấn buổi bận cho mọi gia sư, dùng lại `FreeTime.byWeekday` và `remaining`.
- [x] Chạy `mvn -B -f server/pom.xml -pl services/booking-service -am test "-Dtest=BookingApiPostgresTest" "-Dsurefire.failIfNoSpecifiedTests=false"`. Mong đợi: PASS, không bị bỏ qua.

### Task 3: bảng giá ở payment-service

**Files:**
- Create: `server/services/payment-service/src/main/java/vn/giasu/payment/pricing/RankPriceController.java`
- Delete: `server/services/payment-service/src/main/java/vn/giasu/payment/pricing/README.md` (chỉ là chỗ giữ chỗ)
- Test: `server/services/payment-service/src/test/java/vn/giasu/payment/PaymentPostgresTest.java`

**Interfaces (Produces):** `GET /api/v1/payments/internal/rank-prices` trả `[{"rank":1,"mode":"ONLINE","perSession":200000}]`, đủ 6 dòng.

- [x] Viết test 6 dòng, giá Hạng 2 online 300.000, và 403 với `LEARNER`. Viết API. Chạy test của lớp này. Mong đợi: PASS.

### Task 4: API gợi ý ở tutor-service

**Files:**
- Create: `.../tutor/search/TutorFilter.java`, `.../tutor/search/SearchItem.java`, `.../tutor/PaymentClient.java`, `.../tutor/recommend/RecommendController.java`
- Modify: `.../tutor/search/SearchController.java`, `.../tutor/ranks/RankFlags.java`, `.../tutor/BookingClient.java`, `.../tutor/profiles/ProfileStore.java`, `infra/compose.yaml`
- Test: `server/services/tutor-service/src/test/java/vn/giasu/tutor/TutorApiPostgresTest.java`

**Interfaces:**
- Consumes: Task 1, 2, 3.
- Produces: `GET /api/v1/tutors/recommendations`, JSON như spec.
- `TutorFilter.of(List<String> subjects, String level, List<Integer> ranks)` trả `record TutorFilter(String where, Map<String, Object> params)`.
- `RankFlags.flags(Collection<UUID> ids)` trả `Map<UUID, Flag>` bằng một truy vấn; trang xét Hạng và `underReview(UUID)` dùng lại hàm này để chỉ có một cách tính.

- [x] Viết test: gia sư đang xét lại Hạng bị loại; gia sư không có `tutor_stats` vẫn xuất hiện; `newcomer` ở 29 và 31 ngày; từng lỗi 400 trong spec; 503 `BOOKING_UNAVAILABLE` chỉ khi có lịch, 503 `PAYMENT_SERVICE_UNAVAILABLE` chỉ khi có ngân sách; không ứng viên thì rỗng và không gọi booking; gọi được khi chưa đăng nhập.
- [x] Viết API và tách phần lọc. Thêm `PAYMENT_SERVICE_URL: http://payment-service:8084` cho tutor-service.
- [x] Chạy toàn bộ test tutor-service. Mong đợi: test tìm kiếm cũ vẫn PASS mà không sửa.

### Task 5: khối gợi ý trên `/tutors`

**Files:**
- Create: `web/src/features/tutors/recommendations.tsx`
- Modify: `web/src/features/tutors/{filter-labels,search-params,search-form,search-page,tutor-card}.ts(x)`, `web/src/types/api.ts`
- Test: `web/src/features/tutors/{search-params,filter-labels}.test.ts`

**Interfaces (Produces):** `Filters` thêm `budget: string` và `modeFlexible: boolean`. `recommendQuery(state: SearchState): string | null` trả `null` khi thiếu môn, thiếu cấp hoặc không ở trang đầu. `listQuery(state)` bỏ hai trường mới để danh sách không tải lại.

- [x] Viết test: đi về qua URL; ngân sách sai định dạng bị bỏ; `modeFlexible` thiếu `mode` bị bỏ; `recommendQuery` null và đủ tham số; `listQuery` không đổi khi đổi ngân sách.
- [x] Viết giao diện: nhãn ngân sách "Ngân sách mỗi buổi (chỉ dùng để gợi ý, không lọc)"; ô "Gợi ý cả gia sư dạy trực tiếp" (hoặc "online") chỉ hiện khi đã chọn hình thức; khối có trạng thái tải, rỗng, lỗi.
- [x] Chạy `npm --prefix web run typecheck` và `npm --prefix web test`. Mong đợi: PASS.

### Task 6: tài liệu và kiểm tra tổng

**Files:** `docs/api/README.md`, `docs/architecture/domain-map.md`, `README.md`, `DESIGN.md`

- [x] Thêm ba API; bỏ hướng dẫn `RELEVANCE`; sửa các câu "không có thuật toán xếp hạng"; cập nhật dòng `TutorCard`, `SearchForm`.
- [ ] Chạy `mvn -B -f server/pom.xml verify` với Docker bật, và `npm --prefix web run build`.
- [x] Build lại `booking-service`, `payment-service`, `tutor-service`, `web`, khởi động lại `api-gateway`. Mở `/tutors`, thử có và không có lịch, ngân sách.
