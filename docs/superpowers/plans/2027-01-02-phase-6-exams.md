# Kế hoạch giai đoạn 6: thi, kiểm tra và sổ tay lỗi sai

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Gia sư đưa đề có sẵn lên Lumi, rà soát, lưu kho riêng, giao cho nhiều lớp; học sinh thi, xem lại lỗi sai sau khi đáp án mở, luyện tới khi nắm vững.

**Architecture:** Mở rộng `assessment-service`. Mỗi câu có phần thân `body jsonb` theo dạng câu; mã phương án là chữ cái ổn định nên dữ liệu bài cũ vẫn đúng. Word, PDF và ảnh cùng đi qua một bộ tách câu để ra đề nháp. Một nơi duy nhất ghi mốc mở điểm, đáp án, lời giải; mọi đường đọc so với mốc đó. Sổ tay tính trực tiếp từ câu trả lời đã lưu, không chép số liệu.

**Tech Stack:** Spring Boot, JdbcClient, Flyway, Kafka outbox, PostgreSQL 17; Next.js 16, React 19, KaTeX, pdf.js. Thư viện mới: `docx-preview` (kèm `jszip`), `tesseract.js`, `@tesseract.js-data/vie`. Không thêm thư viện Java.

**Spec:** `task.md`, mục "Giai đoạn 6" (6.1–6.9 và "Kiểm tra chung cho từng đợt"). Nhánh `feature/phase-6-exams`, tách từ `develop` **sau khi** `feature/phase-5-coursework` đã vào `develop` (ngày 2027-01-02 đang đi trước 36 commit).

**Review:** Codex review ngày 2027-01-02, Claude đối chiếu với code, người dùng chọn sửa mọi điểm đã tiếp thu. Soát lần hai cùng ngày, 30 nhận xét, cũng đã sửa vào bản này.

## Quyết định

Người dùng chốt ngày 2027-01-02: dùng các mặc định sau.

| # | Việc | Quyết định | Lý do |
|---|---|---|---|
| 1 | Đúng/sai 4 ý | đúng 1, 2, 3, 4 ý được 10%, 25%, 50%, 100% điểm câu; chọn được kiểu chia đều | thang của đề tốt nghiệp THPT từ 2025 |
| 2 | Chọn nhiều đáp án | mặc định đúng hết mới có điểm. Kiểu từng phần: `max(0, chọn đúng / số phương án đúng − chọn sai / số phương án sai)` | chọn tất cả luôn được 0 |
| 3 | Làm tròn | giữ số chính xác tới cuối, chỉ làm tròn điểm bài thang 10, hai chữ số, nửa lên | `Scoring.score` đang làm vậy |
| 4 | OCR | chạy trong trình duyệt gia sư bằng Tesseract tiếng Việt | máy chủ 2 vCPU chạy 8 service; đề không rời khỏi Lumi; không tốn tiền |
| 5 | Công thức trong ảnh và PDF scan | giữ thành vùng ảnh, không đoán LaTeX | Tesseract không đọc được công thức |
| 6 | MathType, ảnh WMF/EMF trong Word | đánh dấu "chưa chuyển được", gia sư dán ảnh hoặc gõ lại | không có bộ đọc mở đủ tin cậy |
| 7 | Mức chấp nhận khi nhập đề | **không** có đáp án sai nào thiếu cảnh báo; công thức, hình, bảng không chuyển được phải có dấu. Tỷ lệ nhận đúng chỉ đo và ghi lại | giữ đúng quan trọng hơn chuyển được nhiều |
| 8 | Xuất PDF | trang in riêng, người dùng "Lưu thành PDF" từ trình duyệt | công thức đúng như trên web, không cần máy dựng PDF |
| 9 | Word ở chế độ giữ nguyên đề | không hỗ trợ; xuất PDF từ Word rồi nhập | task.md 6.4 chỉ nêu PDF và ảnh |
| 10 | Điểm chính thức khi thi lại | cao nhất; chọn được mới nhất hoặc lần đầu | |
| 11 | Điều kiện "dưới X điểm" | xét theo điểm chính thức; còn lượt chờ chấm thì phải chờ | |
| 12 | Mở đáp án khi học sinh đang làm | không cho, báo 409 | |
| 13 | Sửa điểm sau khi đáp án đã mở | không cho thi lại; muốn thi lại thì giao đề mới | đáp án đã lộ |
| 14 | Yêu cầu xem xét điểm | trong 7 ngày từ lúc điểm **của lượt đó** mở; mỗi câu của một lượt một lần | |
| 15 | Nắm vững | đúng 3 lần liên tiếp, ở ít nhất 2 ngày khác nhau theo giờ Việt Nam; sai lại thì về "Chưa khắc phục" | làm lại ngay trong ngày chưa chứng tỏ nhớ |
| 16 | Tự đánh giá tự luận | chỉ ghi lịch sử và dời lần nhắc, không tính là một lần đúng | |
| 17 | Nhắc ôn | tắt sẵn; bật thì mỗi ngày tối đa một thông báo web lúc 18:00 | |
| 18 | Chữa bài bằng nét vẽ | không làm; gia sư gắn tệp đã chữa | quyết định 3 của giai đoạn 5 |
| 19 | Hỏi gia sư từ câu sai | chưa có nút, vì giai đoạn 4 chưa làm | task.md ghi "nếu có" |
| 20 | Số câu tối đa một đề | giữ 50 | ràng buộc hiện có |
| 21 | Câu đề giấy chưa khoanh vùng | vẫn giao được, có cảnh báo; sổ tay hiện đủ kết quả nhưng không luyện lại riêng được | bắt khoanh mọi câu tốn công gia sư |
| 22 | Phiên câu tương tự khi bài nguồn đóng đáp án | giữ phiên, ẩn liên kết tới nguồn, không tính kết quả cho tới khi mở lại | câu mới khác dữ kiện, không phải câu gốc |

## Global Constraints

- Không sửa `V*.sql` đã có. Assessment: `V23` T1, `V24` T2, `V25` T3, `V26` T4, `V27` T6, `V28` T12, `V29` T14, `V30` T15, `V31` T16, `V32` T17, `V33` T18, `V34` T20, `V35` T22. ai: `V9` T22.
- Giờ mở, hạn, tự nộp, công bố, nhắc ôn: `AppTime` và `app_now()`. Việc có hạn chạy trong `DemoJob` có `nextDue()`. `ClockUsageTest` phải xanh.
- Đổi trạng thái có thông báo: `Outbox` trong cùng transaction. Thông báo cho bất kỳ ai cũng không chứa điểm, số câu đúng, đáp án, đề, nhận xét.
- Học sinh chỉ thấy điểm, đáp án, lời giải qua các mốc ở mục "Công bố". Không đường đọc nào tự viết lại quy tắc.
- Điểm thi, bài tập về nhà và tự luyện tách nhau. Không đụng nghiệm thu, tiền, EXP, Hạng.
- CSKH không đọc đề, bài làm, điểm, sổ tay. Ghi chú trong sổ tay chỉ học sinh đọc, kể cả gia sư và Admin cũng không.
- Không tìm thấy và không có quyền trả cùng một 404 cho mọi đường dẫn mới.
- Mọi thao tác trên một lượt làm gửi `attemptId`. Máy chủ kiểm lượt thuộc đúng bài và đúng học sinh, không suy ra "lượt hiện tại".
- Nội dung câu không bao giờ thành HTML: bộ hiển thị tạo phần tử React từ cú pháp, chỉ KaTeX được sinh HTML (`trust: false`).
- **Thứ tự khóa:** `exams` → `attempts` → `files`. Giao bài: `exam_drafts` → `exams`. Bắt đầu, nộp, tự nộp, dời hạn, trả bài, sửa điểm, mở và đóng đáp án đều khóa dòng `exams` trước; chỉ tự lưu khóa riêng `attempts`. Không gọi booking hay ai khi đang giữ hai dòng này.
- Bài đã giao, đang làm, đã chấm trước nâng cấp: điểm, đáp án, thứ tự không đổi.
- Giao diện theo `DESIGN.md`; nhãn ở `web/src/config/labels.ts`.

**Nhịp mọi task:** viết test đã nêu → chạy thấy đỏ → viết code → thấy xanh → commit. Docker phải bật, nếu không `*PostgresTest` tự bỏ qua.

```powershell
mvn -B -f server/pom.xml -pl services/assessment-service -am test
npm --prefix web run typecheck
npm --prefix web test
```

**Xong một đợt** (làm trong chính PR của đợt, không dồn về T24):

- [ ] `demo/reset.sql` xóa mọi bảng mới theo đúng thứ tự khóa ngoại; `DemoReset` chạy được khi các bảng mới có dữ liệu; seed `R__*.sql` nạp được trên database mới và database nâng cấp.
- [ ] `docs/api/README.md`, `domain-map.md`, `flows.md`, `DESIGN.md` khớp phần vừa đổi; mỗi endpoint mới có dòng trong `permissions.spec.ts` với gia sư khác, học sinh khác, CSKH, Admin.
- [ ] `LegacyDataPostgresTest` nâng từ V22 lên bản mới nhất, xanh.
- [ ] `mvn -B -f server/pom.xml verify`, `npm --prefix web run typecheck`, `npm --prefix web test`, `npm --prefix web run build`.
- [ ] Dựng lại service đã đổi, khởi động lại `api-gateway`; chạy nghiệm thu của mục trên 360 px, 1440 px và bàn phím; ghi vào `docs/acceptance/2027-01-phase-6-exams.md`.

## Review Focus

1. Gia sư đóng lại đáp án sau khi học sinh đã có câu trong sổ tay: câu phải biến khỏi sổ tay, phiên luyện đang mở và AI ngay (T6, T20, T22).
2. Học sinh nhập `1.000` hoặc `3,50` vào câu trả lời ngắn: màn hình phải nói hệ thống hiểu là số nào trước khi nộp (T5).
3. Đề Word mà mọi phương án A đều in đậm theo kiểu trình bày: không được nhận A là đáp án (T11).
4. Ảnh trong câu lấy từ ngân hàng chung do gia sư khác tải lên: giao và thi vẫn thấy ảnh, kể cả khi người tải đã xóa câu (T7, T15).
5. Tab mất mạng từ lượt 1 nối lại khi lượt 2 đang mở: không được ghi hay nộp lượt 2 (T4, T16).

## Nội dung migration

Tên ràng buộc lấy từ database đã nâng tới `V22`, không đoán. Mỗi bảng dưới đây ghi đủ việc nới `CHECK`; task không tự thêm cột ngoài bảng này.

| Bản | Việc |
|---|---|
| `V23` | Hàm `question_key`. `questions`, `practice_questions`: thêm `type varchar(16) NOT NULL DEFAULT 'MULTIPLE_CHOICE'`. Bốn bảng câu hỏi: thay `CHECK` của `type` bằng năm dạng; thêm `body jsonb`, điền, rồi `NOT NULL`; bỏ `NOT NULL` và `CHECK` của `option_a..d`, `correct`. Ba bảng trừ `draft_questions`: `passage text NOT NULL DEFAULT ''`, `passage_format varchar(8) NOT NULL DEFAULT 'PLAIN'`, `text_key` là cột sinh. `attempt_items` và `practice_questions`: `answer text`, `option_order varchar(26)`. `answer_explanations.chosen text`. `attempt_items`: `credit`, `outcome`, điền từ dữ liệu cũ. Trigger dựng `body` cho seed |
| `V24` | `exam_drafts`, `exams`: `layout jsonb`. `draft_questions`, `exam_questions`: `section_id`, `stimulus_id`, `pinned boolean NOT NULL DEFAULT false`, `max_points numeric(6,2)` với `CHECK` 0–100, áp cho mọi dạng. `attempt_items`: `essay_points numeric(6,2)` với `CHECK` 0–100, `override_points numeric(6,2)` |
| `V25` | `attempts.score_visible_at`; `exams.{answers_visible_at, explanations_visible_at, answers_opened_once_at}`; `answer_explanations.with_solution boolean NOT NULL DEFAULT true` vào khóa chính |
| `V26` | `attempt_items.id uuid UNIQUE DEFAULT gen_random_uuid()`, `files_version int NOT NULL DEFAULT 0`; `file_uses.kind` nhận mọi loại mới; `files.source_at timestamptz` |
| `V27` | `practice_questions`: `source` thêm `EXAM`, `HOMEWORK`; `source_ref`, `source_item`, `credit`, `outcome` điền từ `is_correct`, `answer`; `topic_id` bỏ `NOT NULL`. `practice_sessions.origin` mặc định `NORMAL` |
| `V28` | `exam_imports`, `exam_import_reads`, `import_questions`; `draft_questions.{import_id, problems jsonb NOT NULL DEFAULT '[]'}`; `origin` thêm `IMPORT`; `draft_versions.reason` thêm `BEFORE_IMPORT` |
| `V29` | `exam_drafts.paper`, `exams.paper` |
| `V30` | `exam_drafts`, `questions`: `folder_id`, `tags`, `starred`, `deleted_at`, `deleted_with`; `question_versions` |
| `V31` | bỏ `UNIQUE (exam_id)` của `attempts`; `no`, `variant_code`, hai ràng buộc duy nhất; `answer_policy` thêm `AFTER_DUE`; `score_policy` mặc định `AFTER_SUBMIT`, `explanation_policy` điền bằng `answer_policy`; các cột thi lại, `official_attempt_id`, `ended_at`; `exam_variants` |
| `V32` | `score_reviews`, `score_changes`; `attempts.returned_at`; `attempt_items.{criteria jsonb, grade_version int}` |
| `V33` | `exams.watch`; `attempt_events`; `attempt_times` |
| `V34` | view `learner_answers`; `mistake_notes`; `review_settings`; chỉ mục |
| `V35` | `mistake_analyses`; `practice_sessions.{source_key, source_kind, source_ref, source_item}`; `ai_tasks.analysis_id` và `kind` mới; `learner_answers` thêm dòng `SIMILAR` |

## Mô hình chung

### Dạng câu và `body`

`type`: `MULTIPLE_CHOICE` (một đáp án, tên cũ), `MULTI_SELECT`, `TRUE_FALSE`, `SHORT_ANSWER`, `ESSAY`.

```json
{"format": "RICH", "options": [{"id": "A", "text": "..."}], "correct": "AC", "rule": "ALL_OR_NOTHING",
 "accepted": [{"kind": "NUMBER", "value": "3.5", "tolerance": "0.01"},
              {"kind": "TEXT", "value": "Hà Nội", "matchCase": false, "spaces": "COLLAPSE"}],
 "fixedOrder": false, "rubric": [{"id": "r1", "name": "Lập luận", "points": 1.5}],
 "paper": {"fileId": "uuid", "page": 2, "no": 7}}
```

- `options[].id` là một chữ cái `A`–`Z`, không đổi khi sắp xếp. Phương án mới nhận chữ nhỏ nhất chưa dùng trong câu; chữ của phương án đã xóa được dùng lại, vì bài đã giao giữ bản chép riêng. Câu cũ có id `A`–`D` đúng bằng chữ cũ, nên `attempt_items.answer` và `option_order` cũ vẫn đúng. Số phương án: 2–10; `TRUE_FALSE` 1–10 ý.
- `spaces`: `COLLAPSE` (mặc định: bỏ hai đầu, gộp khoảng trắng), `IGNORE` (bỏ hết), `KEEP` (chỉ bỏ hai đầu).
- Câu trả lời là **một chuỗi** ở mọi dạng, nên cơ chế phiên bản của `attempt-sync.ts` giữ nguyên: `"B"`; `"AC"` (id tăng dần); `"A1B0D1"` (ý chưa chọn thì không có); văn bản với trả lời ngắn; tự luận vẫn ở `answer_text`. `correct` dùng cùng cách viết.
- Học sinh chỉ thấy chữ theo thứ tự hiển thị; máy chủ đổi qua `option_order`. `TRUE_FALSE` và câu `fixedOrder` không đảo phương án.
- `format = PLAIN` (mọi câu cũ, câu do AI viết) hiển thị bằng `MathText` như hiện nay. Chỉ `RICH` mới đọc cú pháp định dạng, nên bài cũ có dấu `*` hay `|` không đổi hình.

### Nội dung đi kèm và `text_key`

- `passage text`, `passage_format` trên `questions`, `exam_questions`, `practice_questions`: bản chép ngữ liệu chung của câu, ghi khi giao, khi lưu vào kho, khi chép sang phiên luyện. Nhờ vậy câu đứng riêng vẫn đủ nghĩa.
- `text_key`: cột sinh trên ba bảng đó, `GENERATED ALWAYS AS (question_key(type, content, body, passage)) STORED`. `question_key` là hàm SQL `IMMUTABLE`, tạo ở `V23`: md5 của dạng câu, nội dung và ngữ liệu (chuẩn NFC, gộp khoảng trắng, **giữ chữ hoa chữ thường** vì `mW` khác `MW`), và các phương án. Phương án được sắp xếp trước khi băm, trừ `TRUE_FALSE` và câu `fixedOrder` giữ nguyên thứ tự. Câu có `body->'paper'` chỉ băm dạng câu và `paper` (`fileId`, trang, số câu): khoanh lại vùng không đổi khóa, hai đề khác nhau không trùng.
- `text_key` chỉ dùng để gom lần sai và gợi ý trùng. **Quyền đọc không bao giờ dựa vào nó**: quyền dựa vào bài nguồn. Chặn lộ đề dùng `source_question_id`, hoặc `text_key`, hoặc độ giống từ 0,85.

### Phần, ngữ liệu và điểm

`layout jsonb` trên `exam_drafts` và `exams`, trống nghĩa là một phần không tên đáng 10 điểm (mọi đề cũ):

```json
{"sections": [{"id": "uuid", "title": "PHẦN I", "instructions": "", "points": 3, "shuffle": true}],
 "stimuli": [{"id": "uuid", "sectionId": "uuid", "format": "RICH", "content": "..."}]}
```

`draft_questions` và `exam_questions` có `section_id`, `stimulus_id`, `max_points`, `pinned`.

**Một quy tắc điểm:** câu có `max_points` giữ điểm đó; các câu còn lại của phần chia đều phần điểm còn lại. `section.points` trống thì bằng tổng điểm các câu và câu nào cũng phải có điểm. Điểm bài = `Scoring.score(10 × tổng được / tổng các phần)`. Đề cũ rơi đúng vào trường hợp một phần 10 điểm.

**Một hàm cho kết quả từng câu:** `ItemResult.of(row, max) → (earned, max, outcome)`. Bảng điểm, so sánh, báo cáo, sổ tay, thống kê đều dùng hàm này, không đọc thẳng cột.

| Cột của `attempt_items` | Ai ghi | Ý nghĩa |
|---|---|---|
| `credit double precision` | máy chấm khi nộp | 0..1, trống với tự luận |
| `essay_points numeric(6,2)` | gia sư | điểm thô của tự luận |
| `override_points numeric(6,2)` | gia sư, có lý do | thắng mọi cột khác |
| `outcome` | hàm trên, trong cùng transaction với ba cột kia | `RIGHT`, `PARTIAL`, `WRONG`, `BLANK`, `WAITING` |
| `correct` (cũ) | `outcome = RIGHT`, trống với tự luận | cho dữ liệu và màn hình cũ |

- Điểm gia sư nhập bằng điểm tối đa **đã làm tròn hai chữ số** là đủ điểm: `earned = max`. Ví dụ câu 1/3 điểm, nhập 0,33 là đủ. Giới hạn nhập cũng là số đã làm tròn đó.
- `earned` = `override_points`, nếu trống thì `essay_points`, nếu trống thì `credit × max`. `outcome`: chưa có điểm → `WAITING`; đủ điểm → `RIGHT`; 0 điểm và không có câu trả lời → `BLANK`; 0 điểm → `WRONG`; còn lại `PARTIAL`.
- Tự luận trống (không chữ, không tệp) được 0 ngay. Có chữ **hoặc** có tệp thì chờ chấm, tối đa bằng điểm câu.
- **Chấm nháp không lộ.** Khi lượt chưa có `score`, học sinh luôn nhận tự luận là `WAITING`, không điểm, tiêu chí, nhận xét, tệp đã chữa. `ItemResult.shown` làm việc này trong Java, view `learner_answers` làm trong SQL. Cột `outcome` vẫn là kết quả gia sư đang chấm.
- Tự luận luôn phải có `max_points` riêng (`POINTS_MISSING` sẵn có); chia đều chỉ dành cho câu tự chấm. Điểm thô của câu từ 0 tới 100, hai chữ số. `attempts.total` và `correct_count` cùng đếm câu **không phải tự luận**, `correct_count` là số `RIGHT`, tính lại mỗi lần đổi điểm.
- Bảng so sánh chỉ đếm câu đúng khi mọi câu trong nhóm là một đáp án và cùng điểm, còn lại tính theo điểm.

### Công bố

Ba thứ, mỗi thứ một chính sách và một mốc đã tính sẵn: `attempts.score_visible_at` theo từng lượt; `exams.answers_visible_at`, `exams.explanations_visible_at` theo bài. Học sinh thấy khi `mốc <= app_now()`. SQL và Java chỉ so sánh mốc này. `Releases.settle(examId)` là nơi duy nhất đặt mốc; nó chỉ đặt mốc còn trống, không xóa. Chỉ thao tác đóng của gia sư mới xóa mốc.

| Chính sách | Điểm của một lượt | Đáp án, lời giải |
|---|---|---|
| `AFTER_SUBMIT` | khi lượt có điểm | khi hết quyền làm tiếp |
| `AFTER_DUE` | khi lượt có điểm và đã qua `due_at` cộng 60 giây | qua `due_at` cộng 60 giây và không còn lượt đang mở |
| `WHEN_RELEASED` | không tự mở | không tự mở |

Gia sư bấm **mở** là đổi chính sách của thứ đó thành `AFTER_SUBMIT` rồi gọi `settle`; bấm **đóng** là đổi thành `WHEN_RELEASED` và xóa mốc. Ba thứ độc lập: đóng riêng lời giải rồi mở lại đáp án thì lời giải vẫn đóng. Mở điểm khi lượt còn chờ chấm: lượt có điểm mở ngay, lượt chờ chấm mở khi trả bài.

Bài chưa có lượt nào đã nộp thì không mở gì. Đề không hạn không chọn được `AFTER_DUE`. Lời giải không mở trước đáp án. Đáp án có thể mở khi tự luận còn chờ chấm, như hiện nay.

**Quyền làm tiếp**, `Retakes.of`, xét theo thứ tự:

1. Có lượt đang mở → `CONTINUE`, kể cả trong 60 giây sau hạn. Đáp án không bao giờ mở ở trạng thái này.
2. Bài bị thu hồi, quá hạn, `ended_at` có giá trị, hoặc `answers_opened_once_at` có giá trị → `NONE`. Chưa tới `open_at` → `NOT_OPEN`. Chưa có lượt → `FIRST`.
3. Đủ `max_attempts` lượt → `NONE`.
4. Điều kiện dưới X điểm: còn lượt chờ chấm → `WAIT_GRADING`; điểm chính thức từ X trở lên → `NONE`.
5. Chưa hết thời gian chờ → `WAIT` kèm giờ. Còn lại → `AGAIN`.

| Việc xảy ra | Kết quả |
|---|---|
| nộp, tự nộp, trả bài, sửa điểm | tính lại `outcome` → điểm lượt → lượt chính thức → `settle` |
| hạn trôi qua | `ExamReleaseJob` gọi `settle` cho bài đã qua hạn, có lượt đã nộp, và còn mốc trống **tự mở được** (`AFTER_SUBMIT`, `AFTER_DUE`). `nextDue()` là `due_at` cộng 60 giây nhỏ nhất **sau `app_now()`** của cùng nhóm bài; bài chỉ chờ gia sư mở tay không bao giờ nằm trong đó |
| học sinh bấm "Không thi lại", gia sư bấm "Kết thúc lượt thi" | cần không có lượt đang mở; ghi `ended_at`, không đảo lại được |
| gia sư mở đáp án, chưa có lượt nào nộp | có lượt đang mở → 409 `ATTEMPT_OPEN`; nếu không thì chỉ đổi chính sách, đáp án mở khi học sinh hết quyền làm tiếp |
| gia sư mở đáp án, đã có lượt nộp | có lượt đang mở → 409 `ATTEMPT_OPEN`; nếu không thì ghi mốc, `ended_at`, `answers_opened_once_at`. Còn lượt thì màn hình báo trước |
| mốc đáp án được đặt tự động | ghi luôn `answers_opened_once_at` |
| gia sư đóng đáp án | xóa mốc đáp án và lời giải, chính sách đáp án thành `WHEN_RELEASED`; `answers_opened_once_at` giữ nguyên |
| gia sư dời hạn | chỉ khi `ended_at` và `answers_opened_once_at` đều trống; đã có lượt thì hạn mới không sớm hơn hạn cũ. Điểm đã mở vẫn mở; lượt nộp sau đó theo hạn mới |
| sửa điểm sau khi đáp án từng mở | điểm đổi, quyền làm tiếp vẫn là `NONE` |

**Trường nào theo mốc nào**, với học sinh và phụ huynh đọc thay:

| Dữ liệu | Mốc |
|---|---|
| điểm lượt, phần trăm, điểm chính thức, điểm trong bảng điểm và so sánh tổng | `score` |
| đúng sai từng câu, số câu đúng, điểm theo phần và chủ đề, đáp án, tiêu chí, nhận xét từng câu | `answers`; riêng tự luận cần thêm lượt đã có `score` |
| lời giải, tệp lời giải | `explanations` |
| tệp đã chữa | `score` **và** `answers`, vì bài chữa có thể chứa lời giải |
| AI giải thích, sổ tay, luyện lại | `answers`; có lời giải đi kèm chỉ khi `explanations` |
| câu được đưa vào tự luyện | không nằm trong bài có `answers` chưa mở |
| báo cáo đã công bố | phần điểm theo `score`; dòng theo chủ đề của bài có `answers` đang đóng bị bỏ khi **đọc** |

Bộ nhớ đệm lời giải AI tách hai bản: viết khi có lời giải và khi không có. Học sinh chỉ nhận bản đầu khi `explanations` đã mở.

### Câu được chép sang phiên luyện

`practice_questions.source`: `BANK`, `AI`, và mới `EXAM`, `HOMEWORK`. Câu `EXAM` có `source_ref` là `exam_questions.id`; câu `HOMEWORK` có `source_ref` là lần nộp và `source_item` là mã câu trong bài tập. Hai điều kiện SQL kiểm bài nguồn: `SOURCE_ANSWERS_OPEN` cho câu, đáp án, kết quả; `SOURCE_EXPLANATIONS_OPEN` cho lời giải, tệp lời giải và lời AI viết từ lời giải. Với bài tập, cả hai là `solution_released_at`. Dùng ở mọi chỗ: đọc phiên, trả lời, nộp, xem kết quả, hỏi AI, tải tệp, làm lại phiên, sổ tay. Câu có nguồn đang đóng trả `{closed: true}` không kèm nội dung, không trả lời được, không tính vào mẫu số. Đáp án mở mà lời giải đóng thì câu vẫn luyện được, chỗ lời giải ghi "Chưa mở". Câu `BANK` và `AI` độc lập với bài thi; khi chọn đã lọc `IN_CLOSED_EXAM`.

### Tệp trong câu hỏi

Ảnh viết trong nội dung là `![mô tả](file:<uuid>)`. Loại dùng mới của `file_uses`:

| Loại | Gắn với | Ai đọc, ngoài người tải lên |
|---|---|---|
| `EXAM_DRAFT` | đề nháp | không ai |
| `IMPORT` | lượt nhập, tệp gốc | không ai |
| `QUESTION` | câu trong ngân hàng | câu chung đã duyệt: mọi gia sư; câu chung chờ duyệt: Admin |
| `EXAM` | bài đã giao: ảnh trong đề, trang đề | gia sư của bài; học sinh từ khi có lượt làm |
| `EXAM_SOLUTION` | bài đã giao | gia sư; học sinh theo `explanations` |
| `EXAM_ANSWER` | câu của lượt làm | gia sư, sau khi nộp |
| `EXAM_MARKED` | câu của lượt làm | học sinh theo `score` và `answers`, khi lượt đã trả |
| `PRACTICE`, `PRACTICE_SOLUTION` | câu luyện | học sinh của phiên khi `SOURCE_ANSWERS_OPEN`; `PRACTICE_SOLUTION` cần `SOURCE_EXPLANATIONS_OPEN` **và** câu đã trả lời hoặc phiên xong |

Một tệp có nhiều loại dùng thì đọc được khi **một** loại cho phép, đúng như `FileAccess` hiện nay. Vì vậy tệp gốc không bao giờ được gắn vào đề:

- Lúc gắn loại `IMPORT`, `Blobs.use` ghi `files.source_at`. Dấu này không bao giờ xóa, còn cả khi lượt nhập bị bỏ hoặc nội dung tệp đã dọn.
- `Blobs.use` **và** `Blobs.copy` từ chối (409 `SOURCE_FILE`) tệp có `source_at`, hoặc trùng `sha256` với tệp có `source_at` của cùng chủ, cho `EXAM_DRAFT`, `QUESTION`, `EXAM`, `EXAM_SOLUTION`. Kiểm ở `Blobs`, không ở từng tính năng, và khóa các dòng `files` liên quan `FOR UPDATE` để hai thao tác ngược chiều không cùng lọt.
- Chiều ngược lại: tệp đã nằm trong đề, câu hỏi, bài tập hay học liệu rồi mới được chọn làm nguồn thì vẫn cho nhập, vì gia sư đã tự đưa nó ra. Màn hình cảnh báo `SOURCE_SHARED` và liệt kê nơi đang dùng, ai đọc được. Cảnh báo hiện lại trước khi giao.

---

## Đợt 1: cấu trúc đề và dạng câu (6.1)

### Task 1: thân câu hỏi, cách chấm và dữ liệu cũ

**Files:**
- Create: `assessment/.../questions/{QuestionBody,AnswerCode,Marking}.java`, `db/migration/V23__question_body.sql`
- Modify: `questions/{QuestionBank,QuestionController}.java`, `drafts/{DraftQuestion,Drafts,DraftEdits,DraftRules,DraftController,DraftAiController,Proposals}.java`, `exams/{Exams,Attempts,ExplainController,Reports}.java`, `practice/{Practice,PracticeReportController}.java`, `homework/HomeworkRules.java`
- Test: `questions/{AnswerCodeTest,MarkingTest}.java`, `LegacyDataPostgresTest.java`, `HomeworkPostgresTest.java`

**Interfaces (Produces):**
```java
enum QuestionType { MULTIPLE_CHOICE, MULTI_SELECT, TRUE_FALSE, SHORT_ANSWER, ESSAY }
record QuestionBody(Format format, List<Option> options, String correct, Rule rule, List<Accepted> accepted, boolean fixedOrder, List<Criterion> rubric, Paper paper)
static QuestionBody QuestionBody.plain(List<String> options, String correct)    // bốn phương án cũ → id A–D
boolean QuestionBody.classic(QuestionType t)                                     // một đáp án, đúng 4 phương án A–D, PLAIN, không có tệp
static String AnswerCode.original(QuestionType t, String shown, String order)   // 400 INVALID_ANSWER khi sai dạng
static String AnswerCode.shown(QuestionType t, String original, String order)
static double Marking.credit(QuestionType t, QuestionBody b, String answer)     // 0..1; trống = 0
static Optional<BigDecimal> Marking.number(String text)
```

**Bảng chuyển đổi.** Code mới không ghi cột `option_a..d`, `correct` của bốn bảng câu hỏi; cột được giữ để đối chiếu.

| Dữ liệu cũ | Xử lý |
|---|---|
| `questions`, `exam_questions`, `draft_questions`, `practice_questions` | `V23` thêm `type` (nơi chưa có), `body`, `passage`, điền từ cột cũ rồi đặt `NOT NULL`; bỏ `NOT NULL` và `CHECK` bốn phương án, kể cả `CHECK` ghép của `exam_questions` ở `V4` |
| `attempt_items` | `answer` thành `text`, `option_order` thành `varchar(26)`; thêm `credit`, `outcome`, điền từ `correct`, `essay_points`, `answer`, `answer_text` |
| `practice_questions`, `answer_explanations` | `answer`, `chosen` thành `text`, bỏ `CHECK` `A`–`D`; `practice_questions.option_order` thành `varchar(26)` |
| `draft_versions.snapshot` | không sửa; `Drafts.restore` đọc câu không có `body` bằng `QuestionBody.plain` |
| `ai_proposals.before`, `.after` | không sửa; `Proposals.Text` đọc cả hai kiểu; đề xuất chỉ áp vào câu `classic` |
| đề cũ chưa có bản chép câu | `Attempts.copyPicked` chép `type`, `body`, `passage` |
| giao bài | câu `INSERT` ở `DraftController.assign` chép `type`, `body`, `passage` |
| seed `R__demo_questions*.sql` | vẫn ghi cột cũ; trigger `BEFORE INSERT OR UPDATE OF option_a, option_b, option_c, option_d, correct ON questions` dựng `body` khi `option_a` có giá trị |

**Chuyển hết trong T1, không để sang task sau:** mọi đường đọc và chấm câu `classic` và tự luận dùng `body`: `Attempts.close` (dùng `Marking.credit`), `Exams.ROWS`, `Exams.GRADED`, `ExplainController`, `Reports`, `Practice.answer`, `Practice.close`, `PracticeReportController`. Tới hết T1 không còn câu SQL nào đọc `option_a..d`, `correct` của bốn bảng ngoài migration và seed; có test quét mã nguồn. API tới đây vẫn chỉ nhận một đáp án bốn phương án và tự luận.

`Marking.number`: bỏ khoảng trắng, đổi `−` thành `-`, một dấu `.` hoặc `,` là dấu thập phân, nhận phân số `a/b`; từ hai dấu trở lên là không phải số.

Nơi chỉ dùng được câu `classic`: ngân hàng cho bài tập về nhà (`HomeworkRules.prepare` và danh sách chọn câu của bài tập), AI sửa và viết câu. Câu khác dạng bị lọc khỏi danh sách; gửi thẳng mã thì 400 `QUESTION_NOT_USABLE`. Mô hình câu của bài tập không đổi.

- [ ] Test `MarkingTest`:
```java
credit(TRUE_FALSE, steps("A1B0C1D0"), "A1B0C1D0") == 1;      // rồi 3, 2, 1, 0 ý đúng: .5, .25, .1, 0
credit(TRUE_FALSE, steps("A1B0C1D0"), "A1B0") == .25;         // hai ý bỏ trống
credit(MULTI_SELECT, partial("AC", 4), "ABC") == .5;          // 2/2 − 1/2
credit(MULTI_SELECT, partial("ABC", 4), "ABCD") == 0;         // chọn tất cả
credit(MULTI_SELECT, allOrNothing("AC", 4), "ABC") == 0;
credit(SHORT_ANSWER, number("3.5", "0"), " 3,50 ") == 1;
credit(SHORT_ANSWER, number("0.33", "0.01"), "1/3") == 1;
credit(SHORT_ANSWER, text("Hà Nội", COLLAPSE), "hà  nội") == 1;
credit(SHORT_ANSWER, text("x+1", IGNORE), "x + 1") == 1;
credit(SHORT_ANSWER, text("Hà Nội", KEEP), "Hà  Nội") == 0;
credit(SHORT_ANSWER, number("1000", "0"), "1.000.000") == 0;
```
- [ ] Test `AnswerCodeTest`: thứ tự `CADB`, học sinh chọn `A` → gốc `C`; nhiều đáp án `AB` → gốc `AC`; `"AA"`, `"E"` khi có 4 phương án, `"A2"` → 400.
- [ ] Test `LegacyDataPostgresTest`: nạp dữ liệu ở V22 gồm đề nháp có phiên bản cũ, đề xuất AI đang chờ, đề chưa có bản chép câu, bài đang làm, bài đã chấm có tự luận, phiên luyện, báo cáo; chạy hết migration; so từng `score`, `correct`, phương án hiển thị, đáp án; khôi phục phiên bản cũ; nhận đề xuất cũ; bắt đầu đề cũ; seed demo nạp lại vẫn có `body`.
- [ ] Test `HomeworkPostgresTest`: câu ngân hàng 4 phương án chép đúng như trước; câu nhiều đáp án, câu 5 phương án → 400.
- [ ] Test trên database nâng từ V22: tạo câu mới → giao → làm → tự chấm → xem kết quả → tự luyện, mỗi bước đúng; `INSERT` thẳng đủ năm dạng vào bốn bảng; câu luyện 10 phương án.
- [ ] Test `QuestionKeyPostgresTest`: `5 mW` và `5 MW` khác khóa; đảo phương án của một đáp án cùng khóa; đảo ý đúng/sai khác khóa; cùng câu dẫn khác ngữ liệu khác khóa.
- [ ] Chạy toàn bộ test assessment cũ, không sửa kỳ vọng về điểm.
- [ ] Commit `feat(assessment): give questions a typed body`

### Task 2: phần, ngữ liệu chung và điểm

**Files:**
- Create: `exams/{Layout,Points,ItemResult}.java`, `V24__exam_layout.sql`
- Modify: `drafts/{Drafts,DraftRules,DraftController,DraftQuestion}.java`, `exams/{Exams,Scoring,Comparison,Attempts,Reports}.java`
- Test: `exams/{PointsTest,ItemResultTest}.java`, `drafts/DraftRulesTest.java`, `DraftApiPostgresTest.java`

**Interfaces:**
- Consumes: `QuestionBody`, `Marking` (T1)
- Produces: `Layout(List<Section>, List<Stimulus>)`, `Layout.of(JsonNode)` trả phần mặc định khi trống; `Points.max(Layout, List<Item(UUID id, UUID sectionId, Double own)>) → Map<UUID, Double>`; `Points.total(Layout, List<Item>) → double`; `ItemResult.of(Row, double max) → ItemResult(Double earned, double max, Outcome outcome)`; `PUT /drafts/{id}/layout {revision, sections, stimuli}`; `PUT /drafts/{id}/order {revision, items: [{id, sectionId, stimulusId}]}` (dạng `questionIds` cũ vẫn nhận); `QuestionRequest` nhận `type` năm dạng, `body`, `maxPoints` tới 100; `GradeRequest.points` tới 100; `static ItemResult.shown(ItemResult r, boolean essay, boolean scored, boolean learner)`.

- Giới hạn điểm đổi cùng lúc ở `DraftController.QuestionRequest`, `ExamController.GradeRequest`, `DraftRules` và ô nhập trên web, vì hiện cả ba đang chặn ở 10.
- `Scoring.pointsPerChoice` và hai chỗ gọi `perChoice` trong `Exams` chuyển sang `Points`. `Drafts.Snapshot` chứa thêm `layout`; bản cũ không có thì đọc là mặc định.
- Câu cùng ngữ liệu phải liền nhau và cùng phần: `order` trả 400 `STIMULUS_SPLIT`. Xóa ngữ liệu thì câu ở lại, `stimulus_id` trống.
- `assign` chép `layout`, câu, ghi `passage` từ ngữ liệu, và đặt `source_question_id = coalesce(source_question_id, id)`.
- `DraftRules` thêm lỗi chặn giao: `SECTION_EMPTY`, `ACCEPTED_MISSING`, `CORRECT_MISSING` (theo dạng), `RUBRIC_SUM` (tổng tiêu chí khác điểm câu), `STEPS_NEEDS_FOUR`, `PARTIAL_NEEDS_WRONG` (kiểu từng phần cần ít nhất một phương án sai). `SECTION_POINTS` khi: tổng điểm riêng vượt điểm phần; không còn điểm cho câu chưa có điểm riêng; mọi câu có điểm riêng mà tổng thấp hơn điểm phần; tổng đề bằng 0. Bỏ giới hạn tự luận chỉ môn Văn (`ESSAY_SUBJECT`).

- [ ] Test `PointsTest`, đề Toán: phần I 12 câu 3 điểm, phần II 4 câu 4 điểm, phần III 6 câu 3 điểm → mỗi câu 0,25 / 1 / 0,5. Đúng hết = 10. Phần I đúng 9, phần II đúng 4, 3, 2, 1 ý, phần III đúng 4 → 2,25 + 1,85 + 2 = **6,10**. Bỏ trống = 0.
- [ ] Test: phần tổng 20 điểm có tự luận 12 điểm quy về 10; 30 câu chia đều không lệch (đúng hết = 10); đề cũ Văn có tự luận 4 điểm và 12 câu trắc nghiệm ra đúng điểm cũ; từng trường hợp `SECTION_POINTS`.
- [ ] Test `ItemResultTest`: câu 1/3 điểm nhập 0,33 → đủ điểm, `RIGHT`; câu 1/6 điểm nhập được 0,17; tự luận 12 và 100 điểm; lượt chưa có điểm thì học sinh nhận `WAITING`; mỗi `outcome`; ghi đè thắng điểm máy; ghi đè 0 cho câu đã trả lời → `WRONG`; ghi đè đủ điểm cho câu sai → `RIGHT`.
- [ ] Test PostgreSQL: giao đề hai phần có ngữ liệu, sửa nháp, bài đã giao không đổi; khôi phục phiên bản lấy lại cả phần và ngữ liệu.
- [ ] Commit `feat(assessment): sections, shared passages and one rule for points`

### Task 3: một nơi tính mốc công bố

Làm trước mọi tệp và dạng mới, với hành vi hiện tại: một lượt, hai chính sách. T16 thêm chính sách và nhiều lượt vào cùng chỗ.

**Files:**
- Create: `exams/Releases.java`, `V25__release_times.sql`
- Modify: `exams/{Exams,Attempts,ExamController,ExplainController,Reports,ReportController}.java`, `practice/Practice.java`, `notification/.../AssessmentEvents.java`, `web/.../{result-view,gradebook,tutor-exam,reports}.tsx`
- Test: `exams/ReleasesTest.java`, `ReleasePostgresTest.java`, `AssessmentEventsPostgresTest.java`

**Interfaces (Produces):** `void Releases.settle(UUID exam)` (người gọi đã khóa `exams`); `record Seen(boolean score, boolean answers, boolean explanations)`; `static Seen Releases.seen(Exam e, AttemptSummary a, boolean learner)`; hằng SQL `Releases.ANSWERS_OPEN`; `Result`, `ExamView`, bảng điểm, so sánh trả trường trống theo bảng "Trường nào theo mốc nào".

- `V25`: `attempts.score_visible_at`, `exams.{answers_visible_at, explanations_visible_at, answers_opened_once_at}`, `answer_explanations.with_solution boolean` vào khóa chính (dòng cũ là `true`). Điền theo bảng dưới.

| Bài cũ | `score_visible_at` | `answers_visible_at`, `explanations_visible_at`, `answers_opened_once_at` |
|---|---|---|
| lượt chưa nộp, hoặc chưa có lượt | trống | trống, **kể cả khi `answers_released_at` có giá trị** |
| đã nộp, `score` trống (chờ chấm, chấm dở) | trống | như dòng dưới |
| đã nộp, có `score` | `graded_at` mới nhất, không có thì `submitted_at` | `AFTER_SUBMIT`: `submitted_at`; `WHEN_RELEASED` đã mở: lúc muộn hơn giữa `answers_released_at` và `submitted_at`; chưa mở hoặc đã đóng: trống |

- Bài `WHEN_RELEASED` mà gia sư đã bấm mở khi học sinh chưa nộp: đổi thành `AFTER_SUBMIT`, nên nộp xong là mở, đúng như hiện nay, và không lộ trong lúc làm.
- Không biết được bài cũ từng mở rồi đóng. Không gây hại: bài cũ có `max_attempts = 1` và số lượt không sửa được sau khi giao.
- `PATCH /exams/{id} {answersReleased}` theo quy tắc mở và đóng ở mục "Công bố", gồm 409 `ATTEMPT_OPEN` khi học sinh đang làm.
- `Exams.answersVisible` và phần kiểm mốc trong `IN_CLOSED_EXAM` bị thay. `taking()` giữ nguyên.
- `closeOverdue` và `submit` khóa `exams` trước `attempts`.
- Thay đổi có chủ ý: điểm theo chủ đề và số câu đúng ẩn với học sinh khi đáp án đang đóng. Trước đây vẫn hiện. Điểm bài không đổi.
- Báo cáo: công bố khi có bài đang đóng đáp án thì cảnh báo gia sư; khi đọc thì bỏ dòng chủ đề của bài đó.
- `EXAM_SUBMITTED` bỏ số câu đúng, `EXAM_GRADED` bỏ điểm. Bản notification mới đọc được cả sự kiện cũ còn trong Kafka và không in số từ chúng.

- [ ] Test `ReleasePostgresTest` đặt chuỗi đánh dấu trong đáp án, lời giải, nhận xét rồi gọi kết quả, danh sách bài, bảng điểm, so sánh, báo cáo, giải thích AI, tự luyện ở bốn trạng thái: đang làm, đã nộp đáp án đóng, đáp án mở lời giải đóng, đóng lại sau khi mở.
- [ ] Test: gia sư hỏi AI khi lời giải đóng, học sinh hỏi cùng câu → không nhận bản viết có lời giải.
- [ ] Test: hai câu tự luận mới chấm một, đáp án đã mở → học sinh không thấy điểm, nhận xét hay trạng thái của câu đã chấm.
- [ ] Test dữ liệu cũ sau `V25`: cùng điểm, đáp án, lời giải như trước; bài gia sư mở đáp án khi học sinh **đang làm** → đáp án vẫn đóng, tự luyện vẫn chặn câu đó, nộp xong thì mở; bài chấm dở; bài đã đóng lại.
- [ ] Commit `feat(assessment): keep one set of release times`

### Task 4: làm bài với dạng mới và ảnh bài giải

**Files:**
- Create: `V26__exam_files.sql`, `exams/AnswerFiles.java`
- Modify: `exams/{Attempts,AttemptJob,ExamController}.java`, `files/{Blobs,FileAccess}.java`, `retention/Retention.java`, `web/.../{use-attempt.ts,take-exam.tsx}`
- Test: `AttemptPostgresTest.java`, `EssayPostgresTest.java`, `FilesPostgresTest.java`, `RetentionPostgresTest.java`

**Interfaces (Produces):**

| Method | Path (`/api/v1/assessments/exams/{id}/attempts/{attemptId}`) | Ghi chú |
|---|---|---|
| PUT | `/answers` | thay `PUT /exams/{id}/answers` |
| POST | `/submit` | thay `POST /exams/{id}/submit` |
| PUT | `/questions/{position}/files {fileIds, version}` | LEARNER, tối đa 10 tệp JPG, PNG, PDF; trả `{files, version}` |

`Attempts.{save,submit,closeOverdue}(UUID attemptId, ...)`, `overdue()` trả mã lượt. `Answer.choice` nhận tối đa 200 ký tự, kiểm theo dạng câu. `AttemptView {attemptId, sections, stimuli, items[{..., sectionId, stimulusId, maxPoints, files}]}`.

- Hai đường dẫn cũ được giữ làm lớp đệm, để tab mở từ trước khi nâng cấp vẫn lưu và nộp được. Lúc này mỗi bài chỉ có một lượt nên không cần kiểm gì thêm; T16 thêm điều kiện khi có nhiều lượt. Câu trả lời chưa gửi vẫn nằm trong `localStorage` như hiện nay, nên tải lại không mất.
- `take-exam.tsx` lấy `attemptId` từ `ExamView.attempt.id` khi bài hết giờ, thay cho lệnh nộp không định danh.
- `attempt_items.id` là `ref_id` của tệp. `Blobs` có kiểm tra `SOURCE_FILE` từ task này, trước khi có loại tệp nào gắn vào đề.
- `close` mở rộng cho mọi dạng câu và cho tự luận có tệp. Điểm tối đa của tự luận bằng điểm câu khi có chữ hoặc có tệp.
- Gắn tệp dùng khóa của `save`, sau `CUT_OFF` trả 409 `TIME_OVER`. `version` khác `files_version` → 409 `FILES_CHANGED` kèm danh sách hiện có, web gộp hai danh sách rồi gửi lại; danh sách đã đúng như gửi thì trả 200 và không đổi phiên bản.
- `AttemptView` không chứa `correct`, `accepted`, `rubric`, số đáp án đúng; chỉ có mô tả cách chấm bằng chữ.
- `Retention`: `EXAM_ANSWER`, `EXAM_MARKED` của lớp hết hạn lưu được xóa như bài nộp; lớp còn bài thi chờ chấm thì chưa. Ảnh của đề giữ lại.

- [ ] Test: nộp cùng lúc hết giờ và job tự nộp → một lần chấm, một sự kiện; chỉ có ảnh, không chữ → chờ chấm rồi chấm được đủ điểm; gia sư đọc ảnh trước khi nộp → 404, sau khi nộp → 200; gia sư khác → 404.
- [ ] Test: hai tab cùng thêm ảnh khác nhau → còn cả hai; gửi lại vì mất phản hồi → không đổi; gắn tệp cùng lúc nộp → hoặc có trong bài nộp, hoặc 409.
- [ ] Test: lưu và nộp qua đường cũ vẫn được.
- [ ] Test `Blobs`: tệp có `source_at`, tệp trùng `sha256`, và bản chép qua `copy` đều bị từ chối ở bốn loại; lượt nhập đã xóa vẫn từ chối; hai thao tác ngược chiều chạy cùng lúc.
- [ ] Test: `attemptId` của bài khác, của học sinh khác → 404; lượt đã nộp nhận lưu muộn → 409 và không đổi gì.
- [ ] Test: JSON của `start` không chứa chuỗi đánh dấu đặt trong đáp án, lời giải, `accepted`, tiêu chí.
- [ ] Commit `feat(assessment): answer every kind of question and add photos of the working`

### Task 5: giao diện làm bài và kết quả

**Files:**
- Create: `web/src/features/assessment/questions/{answer-code,answer-input,question-view}.{ts,tsx}`
- Modify: `take-exam.tsx`, `result-view.tsx`, `answers.ts`, `essay-grade.tsx`, `composer/{question-card,question-text,pickers,history,edits}.tsx`, `types/api.ts`
- Test: `questions/answer-code.test.ts`, `answers.test.ts`

**Interfaces (Produces):** `<QuestionView question answer? onAnswer? solution? />` dùng chung cho làm bài, xem trước, kết quả, luyện tập, sổ tay; `readNumber(text): string | null` cùng quy tắc `Marking.number`; `sayAnswer(type, code): string` cho hộp xung đột hai thiết bị.

- Trả lời ngắn dạng số hiện "Hệ thống hiểu là 3,5" hoặc "Chưa đọc được thành số" ngay dưới ô.
- Trang giới thiệu bài ghi từng phần: số câu, điểm, cách chấm. Hộp giao bài của gia sư hiện cùng bảng đó. Thanh câu hỏi chia theo phần. Màn hình từ 1024 px: ngữ liệu cố định bên trái, câu bên phải; nhỏ hơn: ngữ liệu thu gọn phía trên nhóm câu.
- Trình soạn: thêm được đủ năm dạng với ô nhập cơ bản (T8 nâng cấp).

- [ ] Test `answer-code.test.ts`: `1.000` hiện là 1, `3,50` hiện là 3,5, `1.000.000` hiện "Chưa đọc được thành số". Bộ ví dụ số đặt ở `web/src/features/assessment/questions/numbers.json`, `MarkingTest` đọc cùng tệp qua đường dẫn tương đối.
- [ ] Chạy tay trên `lumi-e2e`: đề Toán 12 + 4 + 6, ba bài làm của `PointsTest`, điểm trên web khớp 10 / 6,10 / 0; đề tự luận có ảnh bài giải.
- [ ] Commit `feat(web): take and review exams with every kind of question`

### Task 6: tự luyện với mọi dạng câu

**Files:**
- Create: `V27__practice_types.sql`
- Modify: `practice/{Practice,PracticeController,PracticeReportController}.java`, `files/FileAccess.java`, `web/.../{practice-run,practice,practice-reports}.tsx`
- Test: `PracticePostgresTest.java`

**Interfaces (Produces):** `AnswerRequest.choice` nhận tối đa 200 ký tự, kiểm bằng `AnswerCode`; câu trả lời `{closed: true}` khi nguồn đóng; hằng SQL `Practice.SOURCE_ANSWERS_OPEN`, `Practice.SOURCE_EXPLANATIONS_OPEN`; `practice_questions.{source_ref, source_item, credit, outcome}`; `practice_sessions.origin` (`NORMAL`, `MISTAKES`, `SIMILAR`).

- Chấm bằng `Marking.credit`, không so chuỗi. `is_correct` là `credit = 1`. Điểm phiên tính theo tổng `credit` trên số câu còn tính.
- Tự luận không vào phiên luyện; câu có dạng khác hiện bằng `QuestionView`.
- Hỏi AI trong phiên chỉ với câu `classic`; dạng khác hiện lý do, vì `QuestionExplainer` chỉ nhận `A`–`D`. Nút AI cho mọi dạng có ở T22.
- "Làm lại phiên" chép cả `source_ref`, `source_item`, `passage` và nguồn cấp phiên, nên quyền đi theo câu qua nhiều lần chép. Lịch sử hỏi AI của câu đóng cũng ẩn.
- Mỗi lượt hỏi AI trong `practice_questions.turns` lưu thêm `withSolution`. Lời giải đang đóng thì không gửi lời giải cho AI, và ẩn các lượt `withSolution`; lượt cũ coi là `true`.
- Câu không rõ chủ đề (`topic_id` trống) hiện "Chưa rõ chủ đề" và không vào thống kê theo chủ đề.
- **Mẫu số khi nguồn đóng.** Điểm của phiên có câu `EXAM`, `HOMEWORK` tính lại khi đọc trên các câu còn mở; cột `score` chỉ dùng cho phiên không có câu như vậy. Còn 0 câu: điểm trống, hiện "Bài nguồn đang đóng đáp án", không cập nhật tiến độ. Phiên dở như vậy vẫn bấm kết thúc được, nên không chặn phiên mới cùng môn. Nguồn mở lại thì câu và điểm hiện lại, phiên đã kết thúc không mở lại để trả lời.

- [ ] Test: luyện đủ bốn dạng tự chấm, 5 phương án, đảo thứ tự; phiên và điểm cũ không đổi.
- [ ] Test: phiên có câu nguồn `EXAM`, gia sư đóng đáp án → đọc, trả lời, nộp, hỏi AI, tải ảnh, làm lại phiên đều không lộ nội dung; câu đóng không tính vào mẫu số; mở lại thì hiện lại; mọi nguồn cùng đóng trước và sau khi nộp → kết thúc được, tạo được phiên mới.
- [ ] Test: đáp án mở, lời giải đóng, học sinh trả lời ngay → JSON, tệp, AI, kết quả, phiên làm lại lần hai đều không có lời giải.
- [ ] Commit `feat: practise every kind of question`

---

## Đợt 2: trình soạn nâng cao (6.2)

### Task 7: văn bản có định dạng

**Files:**
- Create: `web/src/lib/rich.ts`, `web/src/components/{rich-text,rich-editor}.tsx`, `web/src/lib/paste.ts`, `assessment/.../questions/RichText.java`, `assessment/.../files/ContentFiles.java`
- Modify: `DraftRules.java`, `Drafts.java`, `QuestionBank.java`
- Test: `web/src/lib/{rich,paste}.test.ts`, `questions/RichTextTest.java`, `FilesPostgresTest.java`

**Interfaces (Produces):**
- Cú pháp `RICH`: `**đậm**`, `*nghiêng*`, `__gạch chân__`, dòng `- ` và `1. `, bảng `| a | b |`, `$LaTeX$`, `![mô tả](file:uuid)`, khối ` ```chart bar|line|pie ` với mỗi dòng `nhãn | số`. `\` làm ký tự sau thành chữ thường.
- `rich(source): RichNode[]`; `<RichText text format />`; `plainToRich(text)`; `cleanPaste(html): string`; Java `RichText.files(String) → List<UUID>`, `RichText.problem(String) → String|null`.
- `ContentFiles.sync(Use kind, UUID ref, UUID tutor, List<String> texts, List<Source> from)`.

- Câu mới vẫn là `PLAIN`, chỉ thành `RICH` (qua `plainToRich`) khi gia sư dùng định dạng, bảng hoặc ảnh lần đầu. Nhờ vậy câu thường vẫn là `classic`, dùng được cho bài tập về nhà và AI.
- Trình soạn là ô chữ có thanh công cụ và khung xem ngay bên dưới, không dùng `contenteditable`. Nút công thức mở hộp có mẫu (phân số, căn, mũ, tích phân, ma trận) và hình xem trước.
- Dán từ Word hoặc web: đọc `text/html` bằng `DOMParser`, chỉ giữ đậm, nghiêng, gạch chân, danh sách, bảng, xuống dòng; ảnh dán được tải lên qua `toUpload`; còn lại thành chữ.
- `ContentFiles.sync` nhận tệp khi: của chính gia sư, hoặc đang được dùng ở chính nơi này, hoặc thuộc câu nguồn gia sư được dùng. Tệp của người khác mà không qua câu nguồn → 404. Tệp nguồn → 409 `SOURCE_FILE` do `Blobs` trả. `EXAM_DRAFT` tính cả ảnh trong các phiên bản còn giữ.
- Ảnh thiếu mô tả là cảnh báo `ALT_MISSING`; ảnh mất nội dung là lỗi `IMAGE_BROKEN`.

- [ ] Test: `<script>`, `onerror`, `javascript:` trong nội dung và trong HTML dán vào chỉ hiện thành chữ hoặc biến mất; công thức hỏng trong ô bảng được báo đúng vị trí; câu `PLAIN` có `*` hiển thị y như trước.
- [ ] Test: gia sư A đưa câu có ảnh vào ngân hàng chung, gia sư B giao cho học sinh, A xóa bản của mình → học sinh vẫn mở được ảnh; B viết tay mã ảnh riêng của A → 404.
- [ ] Commit `feat: formatted text, tables, charts and pictures in questions`

### Task 8: soạn nhanh và xem trước

**Files:**
- Create: `composer/{sections,answer-editor,preview,problems}.tsx`, `composer/convert.ts`
- Modify: `composer/{composer,question-card,use-draft,history,edits,assistant}.tsx`, `DraftController.java`, `DraftAiController.java`, `Proposals.java`
- Test: `composer/{convert,history}.test.ts`, `DraftApiPostgresTest.java`, `EditTaskPostgresTest.java`

**Interfaces (Produces):** `convert(q, to): {question, lost: string[]}`; `Op` thêm `{type: "layout"; layout}` và `order` có `sectionId`, `stimulusId`; bulk `MOVE_SECTION`, `SET_POINTS`, `MARK_READ`.

- Kéo thả bằng Pointer Events trên tay nắm; cùng tay nắm nhận phím mũi tên và menu "Chuyển tới phần…". Mỗi lần chuyển đọc vị trí mới qua `aria-live`.
- Đổi dạng: hộp xác nhận liệt kê `lost` (ví dụ "Mất 3 phương án"), hoàn tác lấy lại đủ.
- Bảng vấn đề: bấm một dòng thì cuộn tới và đưa con trỏ vào đúng ô; lỗi chặn giao tách khỏi cảnh báo. Tổng điểm mỗi phần luôn hiện.
- Xem trước dùng `QuestionView` trong khung 375 px hoặc toàn rộng, không kèm đáp án; công tắc "Xem đáp án" riêng.
- AI sửa và viết câu chỉ nhận câu `classic`; dạng khác hiện lý do. AI không đổi `layout`. Câu khóa giữ nguyên quy tắc cũ.

- [ ] Test `convert`: một đáp án → nhiều đáp án giữ đáp án; → đúng/sai biến đáp án đúng thành ý đúng, các ý khác sai; → trả lời ngắn lấy chữ của đáp án đúng; → tự luận liệt kê phương án mất.
- [ ] E2E: đề có ngữ liệu chung, công thức và ảnh trong phương án → đổi dạng → hoàn tác → tải lại → xem trước → giao; bài học sinh nhận khớp bản xem trước; sửa nháp sau đó không đổi bài.
- [ ] Commit `feat(web): arrange, convert and preview exams in the composer`

---

## Đợt 3: nhập Word (6.3)

### Task 9: bản thử chuyển đổi

Thử trước khi viết bộ đọc đầy đủ. Mã thử không vào sản phẩm.

**Files:** Create `docs/acceptance/2027-01-phase-6-import-trial.md`, `server/services/assessment-service/src/test/resources/imports/trial/*` (5 tệp tự soạn: Word có OMML và đánh số tự động; Word có bảng và ảnh; Word có đáp án in đậm và bảng cuối đề; PDF chữ; ảnh chụp).

- [ ] Kiểm `docx-preview` giữ đúng thứ tự `w:p` để nối với `Block.no`. Không giữ thì T12 dùng cột trái hiển thị chính các `Block` theo thứ tự nguồn, kèm nút tải tệp gốc.
- [ ] Đổi thử OMML của 10 công thức (phân số, căn, mũ, tích phân, hệ phương trình, ma trận) sang LaTeX bằng StAX; đổi thử MathML của KaTeX sang OMML và mở bằng Word.
- [ ] Chạy Tesseract trên ảnh chụp: thời gian mỗi trang, bộ nhớ trình duyệt, dung lượng tải.
- [ ] Ghi kết quả và chốt từng phần: làm như kế hoạch, hoặc hạ xuống "giữ ảnh và đánh dấu". Hạ phạm vi khác thì hỏi người dùng trước.
- [ ] Commit `docs: record the trial of converting exams`

### Task 10: đọc tệp Word

**Files:**
- Create: `assessment/.../imports/{Block,DocxReader,DocxNumbers,OmmlToLatex}.java`
- Test: `imports/{DocxReaderTest,OmmlToLatexTest}.java`, `src/test/resources/imports/*.docx`

**Interfaces (Produces):**
```java
record PageRef(UUID fileId, int index)                                                                      // trang trong tệp gốc, không đổi khi sắp lại
record Block(String id, int no, PageRef page, List<Double> box, Kind kind, String text, List<Mark> marks)   // Kind: TEXT, TABLE, IMAGE, UNREADABLE
record Mark(int from, int to, Style style)                                                                 // Style: BOLD, UNDERLINE, COLOR, HIGHLIGHT
record Read(List<Block> blocks, List<Picture> pictures)                                                    // text theo cú pháp RICH
Read DocxReader.read(byte[] docx)                                                                          // 422 DOCX_BROKEN
```

- `Block.id` của Word là vị trí của phần tử trong `document.xml` (`p12`, `t3.r2.c1`), không đổi khi đọc lại cùng tệp.
- Đọc bằng `java.util.zip` và StAX, tắt DTD và thực thể ngoài. `OfficeFile` đã giới hạn 100 MB giải nén và 2.000 mục cho cả tệp; thêm 20 MB cho mỗi phần XML, 200 ảnh, 25 megapixel mỗi ảnh đọc từ phần đầu tệp trước khi giải mã (cách của `Pictures.jpegOf`).
- Phải đọc: đánh số tự động (`numbering.xml`, vì "Câu 1." và "A." thường không nằm trong chữ), tab giữa các phương án, bảng, ảnh PNG/JPEG qua `rels`, chữ trong hộp văn bản, kiểu thừa kế từ `styles.xml`, thay đổi đang theo dõi (lấy bản đã chấp nhận).
- `OmmlToLatex`: phân số, mũ, chỉ số, căn, tổng, tích phân, ngoặc, ma trận, hệ phương trình, dấu trên, giới hạn, hàm. Phần tử lạ thì cả công thức thành `UNREADABLE`, không bỏ sót im lặng.
- MathType, WMF, EMF, SmartArt, biểu đồ Word: `UNREADABLE` kèm lý do.

- [ ] Test OMML: mỗi phần tử một ví dụ, kết quả qua được `Formulas.problem`.
- [ ] Test: tệp có DTD, tệp nén quá giới hạn, ảnh 30.000 × 30.000, tệp đổi đuôi, tệp cụt → 422, không lỗi 500.
- [ ] Commit `feat(assessment): read Word documents with formulas, tables and numbering`

### Task 11: tách câu và đáp án

**Files:**
- Create: `imports/{ExamSplitter,AnswerKeys,Parsed}.java`
- Test: `imports/{ExamSplitterTest,AnswerKeysTest}.java`

**Interfaces (Produces):** `Parsed ExamSplitter.split(List<Block>)` → `{sections, stimuli, questions[{ref, section, no, type, content, options, correct, suggested, explanation, points, blocks[], answerFrom[], problems[]}], leftovers[], keyTable}`. `ref` là `id` của khối mở đầu câu.

| Nhận ra | Quy ước |
|---|---|
| Phần | dòng đầu `PHẦN I`, `Phần 1`, `I.` kèm chữ hoa; điểm trong ngoặc `(3,0 điểm)` |
| Câu | `Câu 1.`, `Câu 1:`, `Bài 1`, `Question 1`; số thuần `1.` chỉ khi cả phần dùng kiểu đó. Số được đếm lại từ 1 ở phần mới |
| Ngữ liệu | `Đọc đoạn … câu 5 đến câu 10`, `Dựa vào … câu 5, 6`; gắn đúng các số câu nêu ra |
| Dạng câu | ghi rõ sau số câu thì theo đó: `(Chọn nhiều đáp án)`, `(Đúng/Sai)`, `(Trả lời ngắn)`, `(Tự luận)`; nếu không: có A–J: một đáp án; có a)–j) dưới câu: đúng/sai; không phương án: trả lời ngắn nếu phần nói "trả lời ngắn", còn lại tự luận |
| Đáp án | `Đáp án: B`, `Chọn B`, bảng cuối đề (`1.A 2.B`, `3.AC`, `4.a)Đ b)S`, `5. 3,5` hoặc bảng hai hàng), nhấn mạnh phương án |
| Lời giải | sau `Lời giải`, `Hướng dẫn giải` tới câu kế |

- Nhấn mạnh (đậm, gạch chân, màu, tô nền) là một nguồn khi kiểu đó phủ **toàn bộ chữ** của **đúng một** phương án (câu nhiều đáp án: ít nhất một, không phải tất cả). Nhấn mạnh vài từ trong phương án, hoặc chỉ nhãn `A.`, không tính.
- Nhấn mạnh là nguồn **duy nhất** thì không bao giờ tự điền: để trống `correct`, ghi vào `suggested` với vấn đề `ANSWER_UNCERTAIN`. Gia sư xác nhận từng câu, hoặc cả nhóm sau khi xem danh sách. Từ 3 câu trở lên mà mọi gợi ý dồn về một chữ thì bỏ cả nhóm, thành `ANSWER_MISSING`.
- Gom mọi nguồn vào `answerFrom`. Cùng một kết quả thì điền; khác nhau thì để trống với `ANSWER_CONFLICT`; không có thì `ANSWER_MISSING`; đúng/sai thiếu ý thì `ANSWER_INCOMPLETE`. Không suy từ lời giải tự do.
- Bảng đáp án ghép theo phần và số câu. Có số không khớp câu nào, thiếu số hoặc trùng số: `KEY_MISMATCH` cho cả đề, không điền câu nào từ bảng tới khi gia sư xác nhận cách ghép.
- Chữ không thuộc câu nào vào `leftovers`, màn hình luôn hiện số này.

- [ ] Test: đề 40 câu đủ đáp án; đề ba phần, mỗi phần đánh số lại từ 1, có bảng đáp án chung; bảng lệch một số; thiếu đáp án; in đậm mâu thuẫn bảng; đề 4 câu và đề 40 câu có mọi phương án A in đậm → không có gợi ý nào; 5 câu, mỗi câu in đậm một từ khóa trong một phương án → không có gợi ý; chữ màu do kiểu trình bày thừa kế; phương án đúng in đậm cả dòng → có gợi ý, `correct` trống; bốn dấu ghi rõ dạng câu; `Câu 12` nằm giữa lời giải của câu 3; phương án chứa chữ "A." bên trong; 4 phương án trên một dòng cách nhau bằng tab.
- [ ] Commit `feat(assessment): split an exam into questions without guessing answers`

### Task 12: nhập, đối chiếu và sửa

**Files:**
- Create: `imports/{Imports,ImportController,ImportMatch}.java`, `V28__imports.sql`, `web/src/features/assessment/importing/{import-page,source-word,source-pages,review-list,key-table,changes}.tsx`, `web/src/app/(workspace)/tutor/exams/imports/[id]/page.tsx`, `web/public/mau-de/mau-de-lumi.docx`
- Modify: `web/package.json` (`docx-preview`), `tutor-exams.tsx`, `DraftController.java`, `DraftRules.java`, `files/Blobs.java`
- Test: `imports/ImportMatchTest.java`, `ImportPostgresTest.java`, `importing/key-table.test.ts`

**Interfaces (Produces):**

| Method | Path (`/api/v1/assessments/imports`) | Việc |
|---|---|---|
| POST | `` `{clientRequestId, fileIds, kind: DOCX\|PAGES, subject, level, topicId?, blocks?}` `` | tạo lượt nhập và đề nháp; gửi lại cùng mã trả lượt cũ |
| GET | `/{id}` | trạng thái, khối nguồn, câu, vấn đề, tiến độ |
| POST | `/{id}/retry {blocks?}` | đọc lại từ tệp gốc |
| GET | `/{id}/changes` | khác biệt giữa bản đã áp, bản đọc mới và đề nháp |
| POST | `/{id}/apply {revision, readNo, accept[]}` | áp các thay đổi được chọn |
| POST | `/{id}/confirm-emphasis {revision, questionIds}` | nhận các gợi ý từ chữ nhấn mạnh gia sư đã xem |
| POST | `/{id}/keys {revision, offset?, map?}` | ghép lại bảng đáp án |
| POST | `/api/v1/assessments/drafts/{id}/questions/{qid}/split`, `/merge` | `{revision, blockId?}`: tách tại một khối nguồn, gộp với câu sau |

- `V28`: `exam_imports(id, tutor_id, client_request_id, draft_id, kind, applied_no, created_at, UNIQUE (tutor_id, client_request_id))`; `exam_import_reads(import_id, no, status READING|READY|FAILED, error_code, draft_revision, blocks, parsed, started_at, PRIMARY KEY (import_id, no))`; `import_questions(import_id, ref, question_ids uuid[], state LIVE|DELETED|SPLIT|MERGED, PRIMARY KEY (import_id, ref))`. Tệp gốc: `file_uses` loại `IMPORT`; chọn được tệp DOCX từ kho giai đoạn 5.
- Mỗi lần đọc là một dòng riêng, không ghi đè lần trước. Lần đọc chỉ hoàn thành bằng `UPDATE ... WHERE import_id AND no AND status = 'READING'`; chỉ lần có `no` lớn nhất được áp, `readNo` cũ → 409 `READ_OUTDATED`.
- Trạng thái `READING` quá 5 phút thành `FAILED`, thử lại được. Lần cũ xong muộn thì bị bỏ. Mỗi lúc máy chủ chỉ đọc 2 tệp; quá thì xếp hàng và hiện "Đang chờ".
- **Ghép khi đọc lại**, `ImportMatch.of(cũ, mới)`: Word khớp theo `ref`; trang ảnh khớp khi cùng `PageRef` và khối mở đầu chồng nhau từ 50% theo tọa độ trang gốc, **duy nhất ở cả hai chiều**: một câu mới chỉ chạm một câu cũ và ngược lại. Không khớp chắc chắn thì là câu mới hoặc câu mất, không đoán theo số thứ tự.
- Đề nháp chưa ai sửa, và `revision` vẫn bằng `draft_revision` lúc bắt đầu đọc, thì áp thẳng. Có câu đã sửa, xóa, tách, gộp thì hiện màn hình "Thay đổi", gia sư chọn; câu đã sửa và câu đã xóa mặc định giữ như gia sư để. Trước khi áp lưu phiên bản `BEFORE_IMPORT`.
- Câu nhập vào có `reviewed = false`, nên `NOT_REVIEWED` sẵn có chặn giao. `MARK_READ` hàng loạt chỉ nhận câu có `problems` trống: **máy chủ** trả 409 `HAS_PROBLEMS` kèm danh sách. Câu có vấn đề phải sửa hoặc bấm xác nhận riêng từng câu (`PATCH .../questions/{qid} {resolved: [mã]}`).
- Cùng kiểm tra đó ở **mọi** đường đổi `reviewed` thành `true`: `PATCH` có `reviewed: true` (hiện nhận thẳng từ request), bulk, hoàn tác, khôi phục phiên bản, nhân bản câu, sao chép đề. `problems` nằm trong `Snapshot` và theo câu khi chép. `DraftRules` thêm lỗi chặn giao `UNRESOLVED`, nên `assign` kiểm lại lần cuối.
- `confirm-emphasis` chỉ nhận câu có đúng một vấn đề `ANSWER_UNCERTAIN`: chép `suggested` vào `correct`, xóa vấn đề đó.
- Bản gốc Word vẽ bằng `docx-preview` vào `iframe sandbox="allow-same-origin"`, không `allow-scripts`, có CSP `default-src 'none'; img-src data: blob:; font-src data:; style-src 'unsafe-inline'` để tệp không tải gì từ ngoài. Chọn câu thì cuộn tới và tô các khối `blocks[]`.
- Điện thoại: hai cột thành hai thẻ "Bản gốc" và "Bản chuyển đổi".

- [ ] Test `ImportMatchTest`: OCR lần hai thấy thêm một câu ở đầu → mọi câu sau vẫn khớp đúng; hai khối mới cùng chồng một khối cũ → không khớp, đưa gia sư xem; đổi thứ tự, xoay, cắt trang rồi đọc lại → vẫn khớp; hai phần cùng có câu 1; câu đã tách và đã gộp.
- [ ] Test: nhập lại cùng `clientRequestId` → một đề; hai gia sư trùng mã → hai đề; lỗi giữa chừng rồi `retry` → không trùng câu; sửa câu 3, xóa câu 5, đọc lại → câu 3 giữ, câu 5 không quay lại, câu 4 mới; `revision` cũ → 409; `MARK_READ` có một câu còn vấn đề → 409, không câu nào đổi; gửi thẳng `reviewed: true`, khôi phục, nhân bản câu còn vấn đề → không vượt được, giao → `UNRESOLVED`; hai lần `retry` chồng nhau, lần đầu xong sau → không ghi đè; sửa nháp trong lúc đọc → không áp thẳng; `offset = 1` ghép đúng bảng lệch; gia sư khác → 404 cho lượt nhập và tệp gốc.
- [ ] Test trình duyệt: Word chứa ảnh liên kết ngoài → không có yêu cầu mạng nào tới địa chỉ đó.
- [ ] Commit `feat: import Word exams and review them beside the original`

---

## Đợt 4: PDF, ảnh và giữ nguyên đề (6.4)

### Task 13: PDF và ảnh thành khối nguồn

**Files:**
- Create: `importing/{pages,pdf-blocks,ocr,page-tools}.{ts,tsx}`, `web/scripts/copy-ocr.mjs`
- Modify: `web/package.json` (`tesseract.js`, `@tesseract.js-data/vie`, `prebuild`, `predev`), `web/Dockerfile`, `ImportController.java`
- Test: `importing/{pages,pdf-blocks}.test.ts`

**Interfaces:**
- Consumes: `POST /imports` với `kind = PAGES` và `blocks` (T12), `ExamSplitter` (T11), `pageSize`, `toUpload` (giai đoạn 5)
- Produces: `Page {source, index, turns, crop, removed}`; `pageBlocks(page): Promise<Block[]>`, có `page: PageRef` và `box` theo tỷ lệ 0–1 **trên trang gốc**, trước khi xoay và cắt; `id` là `{fileId}:{index}:{thứ tự}`. `toOriginal(page, box)` đổi tọa độ từ trang đã chỉnh về trang gốc.

- Bước chuẩn bị: xem, xoay, cắt, bỏ trang, đổi thứ tự bằng chuột và bàn phím; tối đa 30 trang.
- Trang có lớp chữ thì lấy chữ từ `pdf.js`, ghép dòng theo tọa độ, nhận hai cột. Trang không có chữ, hoặc chữ vỡ bảng mã (trên 20% ký tự ngoài tiếng Việt và ký hiệu), mới chạy OCR. Gia sư chọn được OCR cho một vùng.
- OCR chạy trong Web Worker, từng trang, có tiến độ, dừng và làm lại một trang. Tệp ngôn ngữ và wasm phục vụ từ chính Lumi, chỉ tải khi cần.
- Từ có độ tin cậy dưới 70 làm khối có vấn đề `HARD_TO_READ`. Vùng hình, công thức, bảng qua trang: `UNREADABLE`, gia sư gõ lại hoặc bấm "Giữ vùng ảnh" để cắt vùng đó thành ảnh trong câu.
- Máy chủ coi `blocks` là dữ liệu chưa tin: tối đa 5.000 khối, 400.000 ký tự, kiểm kiểu và khoảng `box`.

- [ ] Test `pages.test.ts`: `toOriginal` đúng với bốn góc xoay có cắt.
- [ ] Test `pdf-blocks`: hai cột, chữ nghiêng hàng, số câu ở cuối trang và phương án ở trang sau.
- [ ] Chạy tay, ghi số đo: PDF chữ, scan nghiêng 3°, ảnh mờ, trang đảo thứ tự.
- [ ] Commit `feat(web): read PDF pages and photos into exam questions`

### Task 14: làm bài trên đề gốc

**Files:**
- Create: `V29__paper.sql`, `importing/paper-setup.tsx`, `web/src/features/assessment/paper-view.tsx`
- Modify: `DraftController.java`, `DraftRules.java`, `exams/Attempts.java`, `files/ContentFiles.java`, `take-exam.tsx`, `result-view.tsx`
- Test: `PaperPostgresTest.java`

**Interfaces (Produces):** `exam_drafts.paper jsonb`, `exams.paper jsonb`: `{pages: [{fileId}], checkedAt}`; `PUT /drafts/{id}/paper {revision, pages}`; `POST /drafts/{id}/paper/check {revision}`; `POST /drafts/{id}/answer-sheet {revision, rows: [{type, count, options, points, page}]}` tạo câu có `body.paper {fileId, page, no}`; `PUT /drafts/{id}/questions/{qid}/region {revision, fileId}`.

- Trang cho học sinh là **ảnh mới vẽ** trong trình duyệt gia sư sau khi xoay, cắt, bỏ trang và tô kín vùng chọn. Không gửi PDF gốc, không có lớp chữ, chú thích hay siêu dữ liệu.
- Máy chủ chỉ nhận trang là JPEG hoặc PNG của chính gia sư; `Blobs` từ chối tệp nguồn (`SOURCE_FILE`). Giao được khi gia sư đã mở "Bản học sinh nhận" và xác nhận; đổi trang hoặc vùng che thì phải xác nhận lại (`PAPER_NOT_CHECKED`).
- Số câu trên phiếu theo đúng số in trên trang. Chế độ này không đảo câu, phương án, mã đề: công tắc đảo bị khóa kèm lý do, máy chủ trả 400 `PAPER_FIXED`.
- **Câu dùng lại được:** gia sư khoanh vùng của câu trên trang, trình duyệt cắt thành ảnh và ghi vào `content` là `![Câu 7](file:…)`. Câu có vùng ảnh lưu được vào kho, xuất, luyện lại như câu thường. Câu chưa khoanh (quyết định 21): làm và chấm bình thường, nhưng không lưu được vào kho (`REGION_MISSING`) và không luyện lại riêng được. Sổ tay vẫn hiện đủ câu trả lời, đáp án, điểm, nhận xét, lời giải, ghi chú, lịch sử theo quyền, cùng nút mở đúng trang của đề nguồn. Hộp giao ghi "12 câu chưa khoanh vùng, học sinh sẽ không luyện lại riêng được". Không bao giờ đưa cả trang vào phiên luyện, vì lộ câu khác.
- `DraftRules` bỏ `CONTENT_MISSING`, phương án chữ trống cho câu có `paper`; câu chưa khoanh là cảnh báo.
- Màn hình làm bài: đề bên trái, phiếu bên phải; điện thoại chuyển bằng nút cố định giữ nguyên vị trí cuộn. Phóng to bằng hai ngón và nút. Chọn câu thì mở trang của câu; chuyển trang không đổi câu đang chọn.

- [ ] Test: không API nào của học sinh trả `fileId` của tệp gốc; gọi thẳng tệp gốc → 404; gắn tệp gốc, hoặc tải lại đúng tệp gốc dưới mã khác, làm trang đề → 409; tệp vừa là `IMPORT` vừa chia sẻ qua học liệu → cảnh báo `SOURCE_SHARED`.
- [ ] Chạy tay: tải ảnh trang về, phóng to vùng đã che và xem siêu dữ liệu, không thấy đáp án.
- [ ] Test: cùng một đề làm ở hai chế độ với cùng câu trả lời → cùng điểm; hai đề giấy khác nhau cùng có câu 1 trang 1 → hai `text_key`.
- [ ] Commit `feat: take an exam on its original pages`

---

## Đợt 5: kho đề (6.5)

### Task 15: kho đề và câu hỏi riêng

**Files:**
- Create: `V30__exam_library.sql`, `questions/{PrivateQuestions,PrivateQuestionController}.java`, `drafts/DraftLibrary.java`, `web/src/features/assessment/library/{exam-library,question-library,question-history,duplicates}.tsx`
- Modify: `library/{Folders,LibraryJobs}.java`, `drafts/DraftController.java`, `questions/QuestionBank.java`, `tutor-exams.tsx`, `composer/{assigning,dialogs,pickers}`
- Test: `ExamLibraryPostgresTest.java`, `LibraryPostgresTest.java`

**Interfaces (Produces):**

| Method | Path (`/api/v1/assessments`) | Việc |
|---|---|---|
| GET | `/questions/mine`, `/drafts` | lọc `folderId, tag, subject, grade, topicId, difficulty, starred, trash, q, page, size`; trả `total` |
| PATCH, DELETE | `/questions/{id}`, `/drafts/{id}` | sửa, chuyển thư mục, gắn nhãn, yêu thích, vào thùng rác |
| POST | `/questions/{id}/copy`, `/drafts/{id}/copy`, `.../restore`, `.../purge` | sao chép, lấy lại, xóa hẳn |
| GET, POST | `/questions/{id}/versions`, `/versions/{no}/restore` | phiên bản câu; đề đã có sẵn |
| GET | `/questions/{id}/uses`, `/drafts/{id}/uses` | lịch sử sử dụng: bài, lớp, ngày giao |
| POST | `/questions/from-draft {draftId, questionIds, decisions?: {questionId: KEEP_OLD\|KEEP_BOTH\|REPLACE}}` | 409 `DUPLICATES` kèm từng cặp khi còn câu trùng chưa chọn |
| POST | `/drafts/{id}/fill {revision, folderId?, tag?, cells: [{topicId, difficulty, count}]}` | tạo đề từ bộ câu |

- Đề mẫu chính là đề nháp: tạo được không cần lớp từ trước. Dùng chung cây `library_folders` của giai đoạn 5; `exam_drafts` và `questions` thêm `folder_id, tags, starred, deleted_at, deleted_with`. `Folders.trash`, `restore`, `empty` và `LibraryJobs` xử lý thêm hai bảng; thùng rác 30 ngày như cũ. Đề đã từng giao thì xóa hẳn chỉ ẩn khỏi kho, vì `exams.draft_version_id` trỏ tới phiên bản của nó.
- `question_versions(question_id, no, snapshot, created_at)`: mỗi lần sửa giữ bản trước, xem và lấy lại được. Chỉ câu riêng. Câu chung giữ quy trình duyệt hiện có.
- Trùng câu chắc chắn: cùng `text_key` trong kho của gia sư; câu nháp tính khóa bằng `question_key` với ngữ liệu hiện tại. Giống từ 0,85 theo `DraftRules.similarity` chỉ gợi ý.
- `fill` thiếu câu thì không thêm câu nào, trả 409 `NOT_ENOUGH_QUESTIONS` với từng ô thiếu bao nhiêu; giao diện cho chọn "Thêm số đang có".
- Số lần dùng: số bài đã giao có `source_question_id` là câu này. Tỷ lệ đúng: `outcome = RIGHT` trên lượt đầu đã chấm, kèm số lượt; dưới 5 lượt chỉ hiện số lượt.
- Giao nhiều lớp: hộp giao chọn nhiều lớp, mỗi lớp giờ mở và hạn riêng, mỗi lớp một lệnh `assign` với `clientRequestId` riêng. Lớp lỗi hiện lý do và thử lại riêng; lớp đã giao không bị giao lại. Mọi lệnh gửi cùng `revision`, nên nếu nháp bị sửa giữa chừng thì lớp còn lại nhận 409 `DRAFT_CHANGED` như hiện nay. Khi đó hộp giao nói rõ "Lớp A đã nhận bản trước khi sửa" và cho chọn giao bản mới, hoặc khôi phục phiên bản đã giao cho lớp A rồi giao.

- [ ] Test: 230 câu, phân trang đủ và không lặp; tìm câu cũ nhất; lọc theo từng trường; ba câu trùng chọn ba cách khác nhau trong một lần lưu; xóa thư mục có đề và câu rồi khôi phục; sửa, xóa hẳn bản mẫu → bài đã giao nguyên vẹn; câu có ngữ liệu lưu vào kho vẫn kèm ngữ liệu; gia sư khác → 404 ở mọi đường dẫn.
- [ ] Test giao hai lớp: lớp A được, lớp B lỗi, gửi lại → lớp A không có bài thứ hai; sửa nháp rồi thử lại → 409, chọn từng cách đều đúng bản.
- [ ] Commit `feat: a private library of exams and questions`

---

## Đợt 6: thi, chấm, xem xét điểm, xuất đề (6.6 và phần xuất của 6.5)

### Task 16: mã đề, nhiều lượt và chính sách công bố

**Files:**
- Create: `exams/{Variants,Retakes,ExamReleaseJob}.java`, `V31__attempts_and_policies.sql`, `web/.../attempt-history.tsx`
- Modify: `exams/{Releases,Exams,Attempts,ExamController,ExplainController,Reports}.java`, `practice/Practice.java`, `DraftController.java`, `tutor-exam.tsx`, `tutor-exams.tsx`, `learner-exams.tsx`, `take-exam.tsx`, `gradebook.tsx`, `composer/assigning.ts`
- Test: `exams/{VariantsTest,RetakesTest,ReleasesTest}.java`, `ReleasePostgresTest.java`, `RetakePostgresTest.java`

**Interfaces (Produces):**
```java
List<Variant> Variants.make(Layout l, List<Item> questions, int count, Random rnd)   // Variant(String code, List<Place(UUID questionId, String optionOrder)>)
Right Retakes.of(Exam e, List<AttemptSummary> attempts, OffsetDateTime now)           // NOT_OPEN, FIRST, CONTINUE, AGAIN, WAIT, WAIT_GRADING, NONE
List<AttemptSummary> Exams.attempts(UUID exam)
Optional<AttemptSummary> Exams.official(UUID exam)
Optional<AttemptSummary> Exams.running(UUID exam)
```

| Method | Path (`/api/v1/assessments/exams`) | Ai |
|---|---|---|
| GET | `/{id}/attempts` | học sinh, gia sư: số lượt, mã đề, trạng thái, điểm theo mốc, lượt chính thức |
| GET | `/{id}/attempts/{attemptId}/result` | học sinh, gia sư; `/{id}/result` cũ chỉ dùng cho bài một lượt |
| POST | `/{id}/attempts/{attemptId}/questions/{position}/explain` | thay đường cũ không định danh lượt |
| POST | `/{id}/no-retake` | học sinh: "Không thi lại" |
| POST | `/{id}/end` | gia sư: "Kết thúc lượt thi" |
| POST | `/{id}/release {score?, answers?, explanations?: OPEN\|CLOSED}` | gia sư; điểm chỉ mở, không đóng |
| GET | `/to-grade` | gia sư: mỗi **lượt** chờ chấm một dòng |

- `V31`: bỏ `UNIQUE (exam_id)` của `attempts`; thêm `no`, `variant_code`, `UNIQUE (exam_id, no)`, chỉ mục duy nhất một phần cho lượt đang mở; `exams` thêm `max_attempts` (1–10, mặc định 1), `retake_rule` (`ANY`, `BELOW_SCORE`), `retake_below`, `retake_wait_minutes`, `official_rule` (`BEST`, `LATEST`, `FIRST`), `official_attempt_id`, `ended_at`, ba chính sách; bảng `exam_variants`. Số lượt, điều kiện thi lại và cách lấy điểm không sửa được sau khi giao. Bài cũ: một lượt, `official_attempt_id` là lượt đã có điểm.
- Trộn: câu trong từng phần có `shuffle`; ngữ liệu đi cả nhóm, thứ tự câu trong nhóm giữ nguyên; câu `pinned` giữ đúng vị trí; phương án trộn theo quy tắc hiện có. 1–4 mã, số từ 101. Lượt thứ n dùng mã kế tiếp, mã đầu chọn ngẫu nhiên theo bài.
- `Exams.attempt(examId)` bị bỏ. Mỗi chỗ gọi chọn rõ:

| Chỗ gọi | Lượt |
|---|---|
| bảng điểm, so sánh, `standings`, báo cáo | chính thức |
| trang bài của học sinh, làm tiếp | đang mở, nếu không có thì mới nhất |
| chấm, kết quả, giải thích, xem xét điểm | theo `attemptId` được gửi |
| thu hồi, dời hạn | có lượt nào chưa |

- Điểm chính thức chỉ tính lượt đã có điểm; bằng điểm thì lấy lượt trước. Bảng điểm ghi "còn lượt chờ chấm" khi có.
- Học sinh thấy trước khi bắt đầu: số lượt còn, điều kiện, thời gian chờ, hạn, cách lấy điểm chính thức, khi nào xem được gì.
- Tên lớp là `ExamReleaseJob`, vì `materials.ReleaseJob` đã chiếm tên bean `releaseJob`. Kiểm cửa sổ thi của `Exams.state` vẫn giữ trong `start`.
- Đường lưu, nộp, kết quả, giải thích cũ vẫn chạy cho bài có `max_attempts = 1`; bài khác trả 409 `RELOAD_NEEDED`, không suy ra lượt.

- [ ] Test `RetakesTest`: từng dòng của thứ tự xét, kể cả điểm chính thức vừa bằng X, lượt chờ chấm, sửa điểm xuống dưới X trước và sau khi đáp án từng mở.
- [ ] Test `ReleasesTest`: mọi ô của bảng chính sách và mọi dòng của bảng "Việc xảy ra".
- [ ] Test đồng hồ demo: nộp lượt 1 còn hai lượt, không thi tiếp, nhảy qua hạn → `ExamReleaseJob` mở đáp án; nhảy qua hạn khi lượt còn mở → tự nộp trước, mở sau; bài quá hạn chờ gia sư mở tay, tua tiếp 30 ngày → `nextDue()` không trả mốc quá khứ, lần tua chạy hết.
- [ ] Test context Spring của assessment khởi động được với cả hai job; bốn đường cũ chạy với bài một lượt, trả 409 `RELOAD_NEEDED` với bài nhiều lượt.
- [ ] Test PostgreSQL chạy lại toàn bộ `ReleasePostgresTest` với hai lượt, thêm trạng thái "đã nộp còn lượt".
- [ ] Test: tab cũ của lượt 1 lưu, nộp, gắn tệp khi lượt 2 đang mở và cả hai câu đều ở phiên bản 0 → 409, lượt 2 không đổi; hai tab cùng bấm bắt đầu lượt 2 → một lượt; mở đáp án và bắt đầu lượt mới cùng lúc → chỉ một việc thành công; tải lại giữ mã đề và thứ tự; lượt 1 chính thức, lượt 2 chờ chấm → gia sư chấm đúng lượt 2.
- [ ] Commit `feat(assessment): exam codes, retakes and release policies`

### Task 17: chấm theo tiêu chí, trả bài, xem xét lại điểm

**Files:**
- Create: `V32__reviews.sql`, `exams/{Grading,ScoreReviews,ScoreReviewController}.java`, `web/src/features/assessment/{grade-exam,score-review}.tsx`
- Modify: `exams/{Attempts,Reports}.java`, `files/FileAccess.java`, `AssessmentEvents.java`, `result-view.tsx`, `essay-grade.tsx`
- Test: `GradingPostgresTest.java`

**Interfaces (Produces):** dưới `/exams/{id}/attempts/{attemptId}`: `PUT /questions/{position}/grade {version, points, criteria?: {id: points}, comment, fileIds?, reason?}` → `{version}`, `version` cũ → 409 `GRADE_CHANGED`; `POST /return`; `POST /questions/{position}/review {reason}` (LEARNER). `GET /score-reviews?status=`, `PUT /score-reviews/{id} {decision: KEEP|CHANGE, points?, answer}` (TUTOR).

- Lượt có tự luận chỉ có `score` khi gia sư bấm "Trả bài" và mọi câu đã chấm. Trước đó học sinh thấy "Đang chờ chấm", không thấy điểm nháp. Bài cũ chờ chấm lúc nâng cấp cũng cần bấm "Trả bài"; bài đã có điểm giữ nguyên.
- `V32`: `score_reviews(id, attempt_id, position, learner_id, reason, status OPEN|KEPT|CHANGED, answer, decided_by, created_at, decided_at, UNIQUE (attempt_id, position))`; `attempts.returned_at`, điền bằng `graded_at` mới nhất cho lượt đã có điểm; `attempt_items.criteria`, `grade_version`. Tổng tiêu chí phải bằng `points`. Quyết định dùng `UPDATE ... WHERE status = 'OPEN'`; `KEEP` bắt buộc có `answer` và không tạo `score_changes`.
- `score_changes(id, attempt_id, position, actor_id, review_id, before, after, reason, created_at)`: mọi thay đổi sau khi trả, kể cả `override_points` của câu tự chấm. Lý do bắt buộc.
- Đổi điểm chạy trong một transaction, khóa `exams` trước: cột điểm → `outcome` và `correct_count` → điểm lượt → `official_attempt_id` → `Releases.settle` → sự kiện `EXAM_SCORE_CHANGED`.
- Hạn 7 ngày tính từ `attempts.score_visible_at` của đúng lượt. Lần trả sau không mở lại hạn của lượt khác.
- Báo cáo đã công bố không tự đổi; hiện cho gia sư "Điểm đã thay đổi sau khi công bố" và nút cập nhật.
- Tệp đã chữa là `EXAM_MARKED` theo câu của đúng lượt; ảnh gốc không đổi.

- [ ] Test: còn một câu chưa chấm thì `return` → 409; gửi yêu cầu xem xét lần hai, sau 7 ngày, hoặc khi điểm chưa mở → 409; lượt 2 trả muộn 10 ngày sau lượt 1 vẫn còn hạn của nó.
- [ ] Test: sửa điểm lên và xuống sau khi công bố → bảng điểm, so sánh, số câu đúng, `outcome` cùng đổi; lượt 1 vượt lượt 2 thì điểm chính thức đổi; hai tab cùng quyết định một yêu cầu → một lần.
- [ ] Test: tệp đã chữa khi điểm mở mà đáp án đóng → học sinh 404.
- [ ] Test chấm nháp: đáp án đã mở, gia sư chấm đủ nhưng chưa trả → API, tệp, thông báo không lộ điểm, tiêu chí, nhận xét; bấm trả thì hiện cùng lúc.
- [ ] Test: `KEEP` lưu phản hồi, không đổi điểm; hai tab chấm cùng câu → tab sau nhận 409, không mất nhận xét đang gõ.
- [ ] Commit `feat: grade by criteria, hand back and review scores`

### Task 18: sự kiện trong lúc thi

**Files:** Create `V33__attempt_events.sql`, `exams/AttemptEvents.java`, `web/src/features/assessment/watch.ts`; Modify `take-exam.tsx`, `tutor-exam.tsx`, `DraftController.java`; Test `AttemptEventsPostgresTest.java`, `watch.test.ts`.

**Interfaces (Produces):** `exams.watch boolean` (mặc định tắt); `POST /exams/{id}/attempts/{attemptId}/events [{clientId, kind, at}]`, `kind`: `HIDDEN`, `SHOWN`, `FULLSCREEN_LEFT`, `OFFLINE`, `ONLINE`; `SaveRequest` và `SubmitRequest` thêm `times?: {tabId, seconds: {position: n}}`; bảng `attempt_times(attempt_id, tab_id, position, seconds, updated_at, PRIMARY KEY (attempt_id, tab_id, position))`.

- Học sinh được báo trước khi bắt đầu, ghi rõ ghi những gì và ai xem. Giờ máy chủ là giờ chính, giờ thiết bị để tham khảo. Tối đa 500 sự kiện một lượt.
- Gia sư thấy dòng thời gian với câu "Chỉ để tham khảo, có thể do mất mạng hoặc thông báo trên máy". Không có điểm trừ, nhãn nghi vấn hay thông báo.
- Thời gian từng câu đo cho mọi bài, không phụ thuộc `watch`, vì chỉ dùng cho thống kê ước tính; trang giới thiệu bài có một dòng nói rõ.
- `seconds` là **số tích lũy của tab đó**, không phải phần tăng thêm; `tabId` giữ trong `sessionStorage`, tải lại thì đọc tiếp. Máy chủ lưu `greatest(cũ, mới)`, nên gửi lại hay đến trễ không cộng đôi. Chỉ cộng khi tab hiện và câu nằm giữa màn hình, kể cả lúc mất mạng.
- Gửi kèm `save`, và mỗi 60 giây khi không có câu trả lời mới; vì vậy `SaveRequest.answers` được rỗng khi có `times`. Lần gửi chỉ có `times` không đổi `last_saved_at`.
- Thời gian một câu là tổng các tab. Tổng mọi câu vượt thời gian thật của lượt thì chia lại theo tỷ lệ. Phần chưa kịp gửi khi tự nộp thì mất, không đoán; T23 loại lượt như vậy.

- [ ] Test: tắt `watch` thì API trả 409 và trang không gửi; gửi lại cùng `clientId` không nhân đôi; sự kiện không đổi điểm; mất mạng 5 phút rồi nối lại → thời gian đủ; cùng gói gửi ba lần, tải lại trang, gói cũ đến sau gói mới → không cộng đôi; hai tab cùng mở → tổng không vượt thời gian thật.
- [ ] Commit `feat: show tutors what happened during an attempt`

### Task 19: xuất Word và PDF

**Files:**
- Create: `exams/ExportController.java`, `web/src/features/assessment/export/{docx,mathml-to-omml,print-view}.{ts,tsx}`, `web/src/app/print/exams/[id]/page.tsx`
- Modify: `web/package.json` (`jszip` khai báo trực tiếp)
- Test: `export/{docx,mathml-to-omml}.test.ts`, `ExportPostgresTest.java`

**Interfaces (Produces):** `GET /drafts/{id}/export?kind=STUDENT|KEY` và `GET /exams/{id}/export?kind=STUDENT|KEY&code=` → `{title, sections, stimuli, questions, paper?, code}`. `STUDENT` không có trường đáp án, lời giải, tiêu chí. Chỉ gia sư sở hữu.

- Word theo đúng quy ước T11 đọc được: mỗi câu ghi dạng sau số câu (`Câu 5. (Chọn nhiều đáp án)`), mỗi phần ghi điểm; bản `KEY` có bảng đáp án cuối đề và `Lời giải` dưới từng câu.
- Word: dựng `document.xml` trong trình duyệt, KaTeX xuất MathML rồi đổi sang OMML. Công thức không đổi được thì chèn chữ LaTeX và báo số lượng trước khi tải.
- PDF: trang in A4, `break-inside: avoid` cho câu và nhóm ngữ liệu, số trang, mã đề ở đầu trang.
- Đề giữ nguyên: bản in gồm các trang đề và phiếu trả lời; xuất Word chỉ khi mọi câu đã khoanh vùng, nếu không thì nút tắt kèm lý do.

- [ ] Test: tệp `STUDENT` giải nén không chứa chuỗi đánh dấu của đáp án và lời giải; thứ tự câu và phương án theo mã đề khớp lượt làm.
- [ ] Đọc ngược bản `KEY` của một đề có đủ năm dạng câu: xuất Word rồi nhập lại qua T10–T11, số câu, dạng câu, phương án, đáp án khớp bản đầu. Trả lời ngắn so đáp án đầu tiên. Cách chấm, sai số, đáp án tương đương và tiêu chí không có trong Word, nên không so.
- [ ] Mở bằng Word thật và LibreOffice, ghi kết quả.
- [ ] Commit `feat: export exams to Word and print`

---

## Đợt 7: sổ tay lỗi sai (6.7)

### Task 20: sổ tay

**Files:**
- Create: `V34__mistakes.sql`, `mistakes/{Mistakes,Mastery,MistakeController}.java`, `web/src/features/assessment/mistakes/{mistakes-page,mistake-detail}.tsx`, `web/src/app/(workspace)/learner/mistakes/page.tsx`
- Modify: `practice/Practice.java`, điều hướng của học sinh
- Test: `mistakes/MasteryTest.java`, `MistakePostgresTest.java`

**Interfaces (Produces):**
```java
record Ref(Source source, UUID id, UUID item)                                         // Source: EXAM, MOCK_EXAM, PRACTICE, HOMEWORK, SIMILAR
record Answered(OffsetDateTime at, Outcome outcome, Ref ref)
record Mastery(Status status, int streak, OffsetDateTime nextReview) { static Mastery of(List<Answered> inOrder, OffsetDateTime lastSelfCheck) }
enum Status { UNFIXED, PRACTISING, MASTERED }
```

| Method | Path (`/api/v1/assessments/mistakes`, LEARNER) | Việc |
|---|---|---|
| GET | `?subject&topicId&source&status&from&to&page` | danh sách đã gom câu |
| GET | `/summary?subject` | mỗi chủ đề: tổng câu sai, đã nắm vững, cần ôn |
| GET | `/{key}` | từng lần sai: câu trả lời, đáp án, nhận xét gia sư, phân tích AI đã lưu, và `link` mở đúng bài, lượt, phiên bản, câu |
| PUT | `/{key}/note` | ghi chú riêng |
| POST | `/{key}/self-check` | "Đã làm lại được", chỉ với tự luận |
| POST | `/practice {keys}` | phiên `origin = MISTAKES`, tối đa 20 câu |

View `learner_answers`, mỗi dòng một câu đã trả lời:

| Nguồn | `Ref` | Lấy khi | Kết quả |
|---|---|---|---|
| bài thi, mọi lượt đã nộp | `attempt_items.id` | `ANSWERS_OPEN` | `outcome`; tự luận của lượt chưa có `score` là `WAITING` |
| tự luyện, thi thử | `practice_questions.id` | câu đã được mở đáp án, `SOURCE_ANSWERS_OPEN`, không nằm trong bài có đáp án chưa mở, không bị báo sai, phiên không phải `SIMILAR` | `outcome` |
| bài tập về nhà | lần nộp và mã câu | lần nộp **mới nhất có `state = 'RETURNED'`** và `homework.solution_released_at` có giá trị | câu trả lời trong `submissions.answers` trống → `BLANK`; nếu không thì điểm câu trong `grade_versions` mới nhất so với điểm tối đa; không có điểm câu thì `auto_marks.right`; câu mở không có điểm riêng thì không lấy |
| phiên tương tự | phiên | T22 thêm dòng này | T22 |

- Câu của bài tập không có chủ đề và độ khó: có `bankId` thì lấy của câu ngân hàng, không thì chủ đề trống, độ khó 2, xếp vào nhóm "Chưa rõ chủ đề". Khóa tính bằng `question_key` trên `body` dựng từ phương án của bài tập.
- Câu giấy chưa khoanh vùng hiện đủ thông tin (T14). `POST /practice` bỏ qua câu đó và trả `skipped` kèm lý do; chỉ có câu như vậy thì 409 `NOTHING_TO_PRACTICE`.
- Đề và đáp án của bài tập đọc từ đúng phiên bản mà lần nộp đó dùng. Lần nộp `REPLACED`, `GRADING`, `SUBMITTED`, `REDO` không lấy.
- Câu vào sổ tay khi có ít nhất một kết quả `WRONG`, `PARTIAL` hoặc `BLANK`. Câu `WAITING` hiện riêng ở nhãn "Đang chờ chấm", không tính vào tổng. Mọi lần sai được sửa thành đúng thì câu tự rời sổ tay.
- Không chép câu hay đếm sẵn, nên sửa điểm, đóng đáp án, gia hạn kỳ đều đúng ngay và không đếm trùng. Gom theo `text_key`, giữ từng lần với nguồn và phiên bản riêng. `V34` chỉ tạo view, chỉ mục và `mistake_notes(learner_id, text_key, note, self_checked_at)`, `review_settings(learner_id, enabled, last_sent_on)`.
- `Mastery.of` xếp theo lúc trả lời, không theo lúc chấm: `WRONG`, `PARTIAL`, `BLANK` → `UNFIXED`, chuỗi về 0. `RIGHT` → `PRACTISING`. Quyết định 15 → `MASTERED`. Sửa điểm cũ thì tính lại cả chuỗi. `nextReview` theo chuỗi 0, 1, 2, 3, 4 → 1, 3, 7, 14, 30 ngày sau lần cuối hoặc lần tự đánh giá gần hơn; chuỗi 5 thì thôi.
- Tự luận chỉ thành `MASTERED` qua bài được gia sư chấm đủ điểm. Tự đánh giá hiện nhãn riêng.
- Phiên `MISTAKES` chép câu với `source_ref`, nên quyền kiểm lại khi đọc (T6). Giữ quy tắc không luyện khi đang thi.
- **Tốc độ:** chỉ mục `attempts (learner_id, submitted_at)`, `practice_questions (text_key)`, `exam_questions (text_key)`, `submissions (homework_id, no) WHERE state = 'RETURNED'`. Gom và phân trang trong SQL; chỉ tính `Mastery` cho câu của trang, trừ khi lọc theo trạng thái.

- [ ] Test `MasteryTest`: sai → đúng, đúng, đúng cùng ngày vẫn `PRACTISING`; thêm một lần đúng hôm sau → `MASTERED`; 23:30 và 00:30 giờ Việt Nam là hai ngày; sai lại → `UNFIXED`, nhắc sau 1 ngày; tự đánh giá không đổi trạng thái.
- [ ] Test PostgreSQL: cùng câu sai ở bài thi, tự luyện và bài về nhà → một dòng, ba lần; cùng câu dẫn khác ngữ liệu → hai dòng; sửa điểm thành đúng → lần đó đổi; gia sư đóng đáp án → câu biến mất, ghi chú còn khi mở lại; câu chưa mở không có trong danh sách, tổng, và phiên luyện.
- [ ] Test bài tập: bỏ trống là `BLANK`, không phải `WRONG`; câu tự gõ không có chủ đề vẫn luyện lại được; `link` mở đúng lần nộp và phiên bản; nộp lại trước khi chấm, yêu cầu làm lại, sửa kết quả đã trả, đổi đề sau khi nộp, gia hạn kỳ học.
- [ ] Test: gia sư, Admin gọi API → 403.
- [ ] Đo `EXPLAIN (ANALYZE, BUFFERS)` với 50 học sinh, mỗi người 2.000 câu trả lời; danh sách và tổng dưới 300 ms trên máy phát triển. Ghi số đo. Vượt thì mới bàn bảng tổng hợp.
- [ ] Commit `feat: a notebook of mistakes`

### Task 21: nhắc ôn

**Files:** Create `mistakes/ReviewJob.java`; Modify `MistakeController.java`, `AssessmentEvents.java`, `mistakes-page.tsx`; Test `ReviewPostgresTest.java`.

**Interfaces (Produces):** `GET /mistakes/reminders` → `{enabled, due}`; `PUT /mistakes/reminders {enabled}`; sự kiện `MISTAKES_DUE {learnerId, count}`.

- Lúc 18:00 giờ Việt Nam, tính câu đến hạn tại thời điểm đó cho học sinh đã bật, mỗi lô 50 người một transaction; không có câu thì không gửi. Không lưu lịch, nên không có nhắc cũ phải bỏ. `last_sent_on` ghi cùng transaction với sự kiện.
- Thông báo: "Bạn có 6 câu cần ôn", chỉ web, không nội dung câu.
- `nextDue()` là 18:00 kế tiếp khi có ít nhất một học sinh bật nhắc, nếu không thì trống. Tua nhiều ngày vì vậy gửi như thời gian thật: mỗi ngày demo tối đa một thông báo, ngày không có câu đến hạn thì không có.

- [ ] Test đồng hồ demo: nhảy 1, 3, 7, 14, 30 ngày; nhảy một lần 30 ngày → mỗi ngày tối đa một thông báo, số câu đúng theo từng ngày; gọi `runDue()` hai lần cùng ngày → một; tắt rồi bật; gia sư đóng đáp án trước 18:00 thì câu không tính; một học sinh lỗi không chặn lô.
- [ ] Commit `feat: remind learners to review`

---

## Đợt 8: AI phân tích và luyện tương tự (6.8)

### Task 22: phân tích lỗi và 5 câu tương tự

**Files:**
- Create: `ai/.../questions/{MistakeAnalyst,SimilarWriter}.java`, `ai/.../V9__mistake_ai.sql`, `assessment/.../mistakes/MistakeAi.java`, `V35__similar_practice.sql`, `web/src/features/assessment/mistakes/{analysis,similar}.tsx`
- Modify: `AiStep.java`, `AiService.java`, `MockAi.java`, `assessment/.../ai/{AiClient,AiTasks}.java`, `Practice.java`
- Test: `MistakeAnalystTest.java`, `SimilarWriterTest.java`, `MistakeAiPostgresTest.java`

**Interfaces (Produces):**
- ai: `POST /internal/mistakes/analyse {operationId, userId, role, subject, level, grade?, question: Item, answer?, working?, message?}` → `{observed[], possible[], ask?, steps[], review[], simulated}`; `POST /internal/mistakes/similar {operationId, userId, role, subject, level, grade?, question: Item, difficulty[5], avoid[]}` → `{items: Written[], missing, simulated}`.
- `Item {type, content ≤ 4000, passage? ≤ 8000, options[] ≤ 10 × 1000, correct, explanation? ≤ 4000}`; `answer` ≤ 4000 và viết bằng nội dung phương án, không bằng chữ cái; `working` ≤ 4000; `message` ≤ 500; `avoid` ≤ 30 câu × 500. `Written {content, options[4], correct, explanation, difficulty}`.
- Bước mới `MISTAKE_ANALYSE` (tính năng `EXPLAIN`), `SIMILAR_WRITE` (tính năng `PRACTICE`). `userId` chỉ để tính hạn mức và đồng ý dùng AI, không vào lời nhắc.
- assessment: `POST /mistakes/{key}/analyse {clientRequestId, occurrence: Ref, working?, message?}` → `{analysisId, taskId}`; `POST /mistakes/{key}/similar {clientRequestId, occurrence: Ref, from: AI|BANK}` → phiên luyện `origin = SIMILAR` với `source_key` và `Ref` của lần sai nguồn.
- `V35`: `mistake_analyses(id, learner_id, source, source_ref, source_item, content jsonb, with_solution, simulated, created_at)`; `ai_tasks.analysis_id`, `kind` thêm `MISTAKE`; `AiTasks.On` thêm `MISTAKE`.

**Chống lặp.** Cả hai thao tác chạy qua `AiTasks.start` sẵn có, khóa theo `(owner_id, client_request_id)`. Phân tích chạy với `On.MISTAKE`; câu tương tự chạy với `On.PRACTICE` sẵn có, trên phiên `GENERATING` tạo trong cùng transaction. Trước khi tạo, tìm việc cũ theo khóa đó: có rồi thì trả đúng phân tích hoặc phiên của nó, kể cả khi đang chạy; `ai_tasks.request` khác nội dung gửi lên → 409 `REQUEST_ID_REUSED` (`AiTasks.start` hiện không so). `operationId` là `ai_tasks.id`. Trang hỏi trạng thái như các việc AI khác, nên hết giờ chờ của trình duyệt không mất kết quả.

**Giới hạn mỗi yêu cầu.** Phân tích: một lần gọi, `AiService.answer` gọi lại tối đa một lần khi hỏng định dạng. Tương tự: tối đa hai vòng viết, mỗi vòng một lần viết và một lần `QUESTION_SOLVE` cho cả nhóm, tổng không quá 120 giây. Một yêu cầu trừ một lượt; không có câu nào dùng được thì hoàn lượt bằng `AiService.finish(work, false)`.

- Chỉ gửi câu, câu trả lời, đáp án, lời giải khi được xem, và phần bài làm dạng chữ. Không gửi ảnh, tên, lớp, ghi chú, nhận xét gia sư. `avoid` chỉ gồm câu học sinh đã luyện; **không** gửi câu của bài chưa mở, việc so với các bài đó làm ở assessment sau khi nhận kết quả. Kiểm mốc công bố ngay trước khi gọi **và** trước khi lưu kết quả; đóng giữa chừng thì bỏ kết quả. Phân tích đã lưu đọc lại theo cùng mốc; bản viết có lời giải cần `explanations`.
- Câu chỉ có ảnh: báo "Câu này là ảnh, AI chưa đọc được", vẫn cho luyện lại và chọn câu từ ngân hàng. Câu có ngữ liệu thì gửi kèm ngữ liệu.
- `working` trống thì `observed` phải rỗng: máy chủ chuyển mọi mục sang `possible` và bắt buộc có `ask`. Giao diện dùng "Có thể bạn…" cho `possible`, "Trong bài bạn viết…" cho `observed`.
- Câu tương tự là câu `classic`, độ khó d, d, d+1, d+1, 3 (không quá 3). Loại câu khi sai cấu trúc, trùng `text_key`, giống từ 0,85 trở lên với câu gốc, câu đã luyện hoặc câu trong bài chưa mở (`DraftRules.similarity`), hoặc bước `QUESTION_SOLVE` giải độc lập ra đáp án khác.
- **Kết quả phiên tương tự.** Câu bị báo sai rời mẫu số, cả khi báo sau lúc nộp. Còn từ 3 câu hợp lệ: đúng từ 80% là một lần `RIGHT` của câu nguồn lúc nộp, thấp hơn là một lần `WRONG`. Dưới 3 câu: chỉ ghi lịch sử. `V35` tạo lại view `learner_answers` với đúng một dòng cho mỗi phiên đã nộp: `text_key = source_key`, `Ref = (SIMILAR, phiên)`, giờ là `finished_at`, tính trực tiếp nên báo sai là đổi ngay. Câu con của phiên này không vào sổ tay thành lỗi riêng, để một phiên không tính hai lần. AI viết được dưới 3 câu thì bù bằng câu cùng chủ đề trong ngân hàng, nói rõ câu nào từ đâu.
- Bài nguồn đóng đáp án (quyết định 22): phiên tương tự vẫn mở và làm được, nhưng ẩn liên kết và tên bài nguồn, dòng `SIMILAR` không tính. Mở lại thì tính lại. Làm lại phiên giữ nguyên nguồn.
- AI tắt, lỗi hoặc hết lượt: hiện lý do cùng hai nút "Làm lại câu này" và "Câu cùng chủ đề trong ngân hàng". `from: BANK` chạy không cần AI, chọn bằng `fromBank` với cùng chủ đề, độ khó gần nhất.
- Mock: dùng lại mẫu của `MockQuestions` theo chủ đề: Toán có đáp án tính lại được, tiếng Anh theo bảng động từ. Môn hoặc chủ đề không có mẫu thì mock trả `missing = 5`, phiên lấy câu cùng chủ đề trong ngân hàng và ghi rõ nguồn. Ngân hàng cũng thiếu thì báo không đủ câu, không đưa bài số học cho môn khác.
- Nhật ký chỉ số liệu (`numbersOnly`) cho hai bước mới.

- [ ] Test: cùng đáp án sai, có và không có `working`; model trả `observed` khi không có bài làm vẫn không hiện thành khẳng định; đáp án sai bị loại; câu giống bài chưa mở bị loại; điểm thi và `attempts` không đổi; chuỗi đánh dấu trong ghi chú và nhận xét không có trong yêu cầu gửi đi hay `ai_logs`.
- [ ] Test: phiên 5, 3, 2 câu hợp lệ; báo sai sau khi nộp làm 4/5 thành 4/4, và 4/5 đúng thành 2/3 → từ `RIGHT` sang `WRONG`; báo hết câu → không còn lần nào tính; gửi lại cùng `clientRequestId` → một lần trừ hạn mức; đóng đáp án khi AI đang viết → không lưu.
- [ ] Test: hai yêu cầu cùng mã chạy đồng thời → một lần gọi AI; trình duyệt hết giờ chờ rồi gửi lại → cùng kết quả; không câu nào đạt → hoàn lượt; yêu cầu gửi AI không chứa câu của bài chưa mở.
- [ ] Test: đóng đáp án sau khi tạo phiên, sau khi nộp, sau khi làm lại phiên → không lộ liên kết nguồn, không tính kết quả.
- [ ] Test câu tiếng Anh và câu Ngữ văn: không nhận bài số học; câu lấy từ ngân hàng cùng chủ đề.
- [ ] Test: AI tắt, `from: BANK` vẫn tạo được phiên.
- [ ] Biên bản ghi riêng: đã thử với Mock; AI thật chỉ ghi khi đã thử với khóa thật.
- [ ] Commit `feat(ai): explain mistakes and write similar questions`

---

## Đợt 9: thống kê và nghiệm thu (6.9)

### Task 23: thống kê đề

**Files:** Create `exams/{ExamStats,StatsController}.java`, `web/src/features/assessment/exam-stats.tsx`; Test `ExamStatsPostgresTest.java`.

**Interfaces (Produces):** `GET /drafts/{id}/stats` (gom mọi bài giao từ đề này), `GET /exams/{id}/stats` → `{exam, sections[], topics[], questions[], difficulty[]}`. Bốn mức dùng cùng một hàm gom trên `ItemResult`.

| Chỉ số | Mẫu số |
|---|---|
| đúng, sai một phần, sai, bỏ trống, theo đề, phần, chủ đề, câu | lượt **đầu** đã chấm của mỗi bài, theo câu; câu chờ chấm không tính, ghi số câu đang chờ |
| câu thường sai | 5 câu có tỷ lệ `RIGHT` thấp nhất, chỉ câu có từ 5 lượt |
| phân bố độ khó | số câu theo độ khó gia sư đặt, cạnh tỷ lệ đúng thực tế từ 5 lượt |
| điểm trung bình | điểm chính thức của mỗi bài |
| thời gian mỗi câu | lượt có dòng trong `attempt_times`; ghi "ước tính", dùng trung vị; lượt tự nộp mà `attempt_times.updated_at` mới nhất cách giờ nộp hơn 10% thời gian làm thì loại và ghi số lượt bị loại |
| tỷ lệ khắc phục | học sinh `MASTERED` trên học sinh từng sai câu đó; chỉ hiện con số gộp |

- Gom nhiều lần giao theo cặp `source_question_id` và `text_key`. Câu bị sửa giữa hai lần giao thành hai dòng cạnh nhau, ghi "Bản 1", "Bản 2" và số lượt của từng bản; không cộng chung. Câu chỉ đổi điểm tối đa vẫn một dòng, vì tỷ lệ tính theo `outcome`.
- Mỗi số hiện kèm mẫu số và một dòng cách tính. Sửa điểm thì tính lại khi đọc. Gia sư chỉ thấy lớp của mình; tỷ lệ khắc phục chỉ hiện từ 3 học sinh, để không lộ sổ tay của một người.

- [ ] Test: bảng tính tay 2 lớp, 3 lượt, hai phần, hai chủ đề, một câu sửa điểm, một câu chờ chấm, một lượt bỏ trống, một lượt mất mạng, một câu sửa nội dung giữa hai lần giao; mẫu số 0 hiện "Chưa có".
- [ ] Commit `feat: statistics for exams and questions`

### Task 24: bộ đề chuẩn và nghiệm thu

**Files:** Create `server/.../src/test/resources/imports/expected/*.json`, `imports/ImportAccuracyTest.java`, `web/tests/e2e/{exam-import,exam-phase6}.spec.ts`; Modify `web/tests/e2e/permissions.spec.ts`, `docs/acceptance/2027-01-phase-6-exams.md`, `docs/architecture/diagrams.md`, `web/src/features/assessment/README.md`, `task.md`.

- [ ] Bộ đề tự soạn, không chép đề có bản quyền: 4 Word, 3 PDF chữ, 2 scan, 3 ảnh chụp. `ImportAccuracyTest` đo phần Word và bộ tách câu. `exam-import.spec.ts` chạy **từ tệp thật** qua pdf.js và Tesseract trong trình duyệt tới câu hỏi, so với cùng `expected/*.json`.
- [ ] In riêng tỷ lệ câu, đáp án, công thức, bảng, hình. Lỗi **không được đánh dấu** đếm riêng; với đáp án phải bằng 0 (quyết định 7).
- [ ] Ghi số câu sửa tay, thời gian xử lý theo loại tệp; chi phí là 0 đồng vì không gọi AI.
- [ ] Đối chiếu bảng tính tay cho từng dạng câu, mã đề, quy tắc điểm và lượt thi.
- [ ] Nâng cấp trên bản sao dữ liệu thật: đề nháp, đề đã giao, bài đang làm, bài đã chấm, báo cáo trước và sau phải khớp, trừ thay đổi có chủ ý ở T3.
- [ ] E2E xuyên suốt: nhập đề → rà soát → lưu kho → giao hai lớp → thi trên khung điện thoại → mất mạng → tự nộp → chấm tự luận → trả bài → mở đáp án → xem xét điểm → sổ tay → luyện câu tương tự. Sau mỗi bước so bảng điểm, thống kê, quyền của cả hai lớp.
- [ ] Rà lại quyền: mọi endpoint và tệp của giai đoạn 6, đường dẫn cũ, bản xuất, dữ liệu gửi AI.
- [ ] AI: Mock, tắt, lỗi nhà cung cấp, hết lượt.
- [ ] 360 px, 1440 px, bàn phím, mạng chậm, hai tab. Nghiệm thu, tiền mô phỏng, EXP, Hạng không đổi.
- [ ] Danh sách "Xong một đợt" ở đầu kế hoạch, chạy lần cuối cho mọi service.
- [ ] Commit `docs: record the acceptance of phase 6`

## Thứ tự và phát hành

Làm theo đúng số task. Mỗi task chỉ cần các task có số nhỏ hơn.

| Task | Cần |
|---|---|
| T2, T3 | T1 |
| T4, T5, T6 | T2, T3 |
| T7, T8 | T5 |
| T10–T12 | T9; T12 thêm T7, T8 |
| T13, T14 | T12 |
| T15 | T7 |
| T16 | T3, T4 |
| T17, T18 | T16 |
| T19 | T10, T14, T15, T16 |
| T20 | T6, T17 |
| T21, T22 | T20 |
| T23 | T17, T18, T20 |

Mỗi đợt là một PR vào `develop` và qua danh sách "Xong một đợt". Triển khai: sao lưu, rồi ai, notification, assessment, gateway, web.

**Khi có lỗi sau triển khai:** mặc định là sửa tiến, bằng bản vá hoặc migration mới. Quay lại bản code cũ chỉ khi chưa có câu, bài hay lượt nào được tạo bằng bản mới, vì bản cũ không đọc được `body`. Khôi phục bản sao lưu làm mất bài thi và bài nộp phát sinh sau lúc sao lưu, nên chỉ dùng khi dữ liệu hỏng và người dùng đồng ý.

## Truy vết yêu cầu

| Mục | Task |
|---|---|
| 6.1 phần, dạng câu, cách chấm, tự luận | T1, T2, T4–T6 |
| 6.2 định dạng, kéo thả, đổi dạng, xem trước | T7, T8 |
| 6.3 Word | T9–T12 |
| 6.4 PDF, ảnh, giữ nguyên đề | T13, T14 |
| 6.5 kho, tạo đề, lịch sử dùng, phiên bản, câu trùng | T15 |
| 6.5 xuất Word, PDF | T19 |
| 6.6 mã đề, lượt thi | T16 |
| 6.6 công bố | T3, T16 |
| 6.6 chấm, trả bài, xem xét điểm | T17 |
| 6.6 sự kiện | T18 |
| 6.7 sổ tay, luyện lại | T6, T20 |
| 6.7 nhắc ôn | T21 |
| 6.8 AI | T22 |
| 6.9 thống kê | T23 |
| 6.9 bộ chuẩn, nghiệm thu | T24 |
| Kiểm tra chung | "Xong một đợt" |

## Không làm

- Nét vẽ trên bài, chat với gia sư, AI chấm tự luận, AI đọc ảnh bài làm.
- Giám sát bằng camera, khóa màn hình, kết luận gian lận.
- Lộ trình và tiến bộ dài hạn (giai đoạn 7), làm bài trong phòng học trực tuyến (giai đoạn 8).
- Chuyển MathType và công thức trong ảnh sang LaTeX.
- Đưa dạng câu mới vào bài tập về nhà.
- Sửa các tệp DOCX trong `Tai lieu/`.
