# Web khảo thí và CSKH — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Màn hình web cho P16 (khảo thí) và P18 (CSKH) trên 4 vai trò, gồm vai trò `SUPPORT` mới.

**Architecture:** Next.js App Router; trang trong `app/(workspace)/<role>/...` chỉ render một component trong `features/assessment/` hoặc `features/care/`. Gọi gateway qua `api()` và `useLoad()`; kiểu ở `types/api.ts`, nhãn ở `config/labels.ts`.

**Tech Stack:** Next 16, React 19, Tailwind 4, `@base-ui/react`, `lucide-react`. Spring Boot cho một endpoint bổ sung.

**Spec:** `docs/superpowers/specs/2026-11-29-assessment-care-web-design.md`

## Global Constraints

- Không thêm dependency npm.
- Chữ hiển thị tiếng Việt, theo giọng các màn hiện có.
- Web không có test runner: kiểm tra mỗi task bằng `npm run typecheck` (trong `web/`) và chạy thử trên trình duyệt ở task cuối.
- CSKH không có nút kết luận vụ việc, ghi vi phạm, hoàn tiền.

## Review Focus

- Tải lại trang giữa bài làm: đáp án còn nguyên (sessionStorage theo `attemptId`), đồng hồ theo `deadlineAt` của server.
- Hết giờ khi đang mở trang: tự nộp đúng một lần (không gửi trùng khi effect chạy lại).
- Mở `/learner/exams/[id]` của bài đã nộp: hiện kết quả, không gọi `start` (backend trả `ALREADY_SUBMITTED`).
- Tài khoản `SUPPORT` vào `/learner` hay `/admin`: bị đưa về `/support`; JWT role `SUPPORT` không bị coi là chưa đăng nhập.
- FAQ đã ẩn vẫn thấy và hiện lại được trong màn CSKH.

---

## Thay đổi so với spec

Spec ghi "không thêm endpoint". Khi rà code: `GET /care/faqs` chỉ trả mục đã đăng, nên FAQ bị ẩn sẽ biến mất khỏi web. Thêm một endpoint đọc `GET /api/v1/care/support/faqs` (SUPPORT, ADMIN; mọi trạng thái), có test.

### Task 1: Vai trò SUPPORT

**Files:** Modify `web/src/lib/session.ts`, `web/src/proxy.ts`, `web/src/components/layout/site-header.tsx`

- [ ] `Role` thêm `"SUPPORT"`; danh sách hợp lệ trong `decodeSession` thêm `SUPPORT`; `HOME_BY_ROLE.SUPPORT = "/support"`.
- [ ] `AREA_ROLE["/support"] = "SUPPORT"`; `matcher` thêm `"/support/:path*"`.
- [ ] `NAV.SUPPORT`: `/support` Tổng quan, `/support/tickets` Phiếu hỗ trợ, `/support/care` Chăm sóc, `/support/cases` Vụ việc, `/support/faqs` FAQ. `ROLE_LABEL.SUPPORT = "CSKH"`. Thêm `/learner/exams` "Bài kiểm tra", `/learner/support` "Hỗ trợ"; `/tutor/exams` "Khảo thí", `/tutor/support` "Hỗ trợ"; `/admin/questions` "Câu hỏi", `/admin/support` "CSKH".
- [ ] `npm run typecheck` sạch. Commit.

### Task 2: Kiểu và nhãn

**Files:** Modify `web/src/types/api.ts`, `web/src/config/labels.ts`

**Produces:** kiểu `ExamKind`, `Exam`, `AttemptSummary`, `ExamView`, `AttemptView`, `ExamResult`, `TopicScore`, `Gradebook`, `Question`, `Ticket`, `TicketDetail`, `TicketCategory`, `CategoryStats`, `Faq`, `FaqGap`, `TierRow`, `CareLearner`, `CareTask`, `CareStats`, `StrikeProposal`; `CaseInfo` thêm `proposedOutcome|proposalReason|proposedAt`; `CaseDetail` thêm `contacts: CaseContact[]`. Nhãn `EXAM_KIND`, `TICKET_CATEGORY`, `TICKET_STATUS`, `TIER_LABEL`, `CHANNEL_LABEL`, `PROPOSAL_STATUS`, `QUESTION_STATUS`, `DIFFICULTY_LABEL`. Hàm `shortId(id) = id.slice(0, 8)`.

- [ ] Kiểu khớp record Java (tên trường camelCase như JSON). Typecheck. Gộp commit với Task 3.

### Task 3: Khảo thí — học sinh

**Files:** Create `features/assessment/{learner-exams.tsx, take-exam.tsx, result-view.tsx, gradebook.tsx}`; pages `learner/exams/page.tsx`, `learner/exams/[id]/page.tsx`

- [ ] `LearnerExams`: `/plans/me` → lọc kỳ trạng thái ≠ REQUESTED/PROPOSED/REJECTED/CANCELLED/EXPIRED → `Promise.all` `exams?planId=` (comment `shortcut:`). Nhóm theo kỳ, mỗi bài link `/learner/exams/{id}`; khối `Gradebook planId`.
- [ ] `Gradebook({ planId, base })`: bài đã nộp (điểm %, cờ muộn, link kết quả) + mỗi chủ đề 2 thanh (đầu kỳ / mới nhất) và chênh lệch.
- [ ] `TakeExam({ id })`: tìm bài qua kết quả `GET result` 200 = đã nộp → `ResultView`. Ngược lại màn giới thiệu → `start` → làm bài. Đáp án `sessionStorage["exam:" + attemptId]`. Đồng hồ 1s; về 0 thì nộp một lần (ref chặn trùng). Nộp → xóa storage → `ResultView`.
- [ ] `ResultView({ result })`: điểm, theo chủ đề, từng câu (chọn / đúng / giải thích), cờ muộn.
- [ ] Typecheck. Commit.

### Task 4: Khảo thí — gia sư và admin

**Files:** Create `features/assessment/{tutor-exams.tsx, question-form.tsx, question-bank.tsx}`; pages `tutor/exams/page.tsx`, `tutor/exams/[id]/page.tsx`, `admin/questions/page.tsx`

- [ ] `TutorExams`: tab "Bài đã giao" (chọn kỳ từ `/plans/me` có trạng thái CONFIRMED/HOAN_TAT_NGHIA_VU/KET_THUC_CO_HOAN_MOT_PHAN/HET_KY_CON_NGHIA_VU; form giao bài: loại, tiêu đề ≤200, số câu 5–50, phút 5–180, chủ đề mỗi dòng một; danh sách bài + `Gradebook base="/tutor"`), tab "Câu hỏi của tôi" (`questions/mine` + `QuestionForm`).
- [ ] `QuestionForm({ endpoint, onSaved })`: môn/cấp từ `useCatalog`, chủ đề, độ khó 1–3, nội dung, 4 đáp án, đúng A–D, giải thích, nguồn.
- [ ] `tutor/exams/[id]`: `GET result` → `ResultView`; 409/404 khi chưa nộp → "Học sinh chưa nộp bài".
- [ ] `QuestionBank`: lọc trạng thái/môn/cấp; `QuestionForm endpoint="/v1/assessments/admin/questions"`; nhập CSV (textarea + `<input type=file accept=".csv">` → `file.text()`), lỗi `INVALID_CSV` details `[{line,message}]` hiện danh sách; câu PENDING có Duyệt / Từ chối (lý do).
- [ ] `ErrorBox` hiện details của `INVALID_CSV`. Typecheck. Commit.

### Task 5: Phiếu hỗ trợ — học sinh, gia sư

**Files:** Create `features/care/{my-tickets.tsx, ticket-thread.tsx}`; pages `learner/support/page.tsx`, `tutor/support/page.tsx`; Modify `features/booking/session-card.tsx`

- [ ] `TicketThread({ id, staff, onChange })`: tin nhắn, ô trả lời; `staff` thêm Đã giải quyết, Chuyển vụ việc (khi có `sessionId` và chưa `caseId`), Tạo FAQ (prop `onMakeFaq(question, answer, ticketId)`).
- [ ] `MyTickets`: đọc `?plan=&session=` (useSearchParams, bọc Suspense ở page) để mở form điền sẵn; form nhóm/tiêu đề/nội dung/kỳ; danh sách trái, `TicketThread` phải.
- [ ] Session card: link "Liên hệ hỗ trợ" → `/{learner|tutor}/support?plan={planId}&session={id}`.
- [ ] Typecheck. Commit.

### Task 6: Vùng CSKH

**Files:** Create `features/care/{support-home.tsx, ticket-queue.tsx, care-board.tsx, support-cases.tsx, faq-manager.tsx, strike-proposal-form.tsx}`; pages `support/{page,tickets/page,care/page,cases/page,faqs/page}.tsx`; Modify `features/disputes/case-box.tsx`; backend `FaqController` + `CareApiPostgresTest`

- [ ] Backend: test gọi `GET /api/v1/care/support/faqs` bằng SUPPORT thấy mục HIDDEN; LEARNER bị 403. Thêm endpoint. Chạy test.
- [ ] `SupportHome`: `care/stats`, `tickets/stats`, `care/tasks`.
- [ ] `TicketQueue`: lọc trạng thái, `TicketThread staff`; Tạo FAQ mở `FaqManager` form điền sẵn (điều hướng `/support/faqs?ticket=` không cần: hiện form ngay trong trang).
- [ ] `CareBoard`: lọc tầng, Xếp tầng lại, chi tiết học sinh (tầng, lý do, lịch sử, việc + đánh dấu xong, liên hệ + form, xem SĐT).
- [ ] `CaseBox viewer="SUPPORT"`: nhật ký liên hệ, form liên hệ (bên, kênh, liên lạc được, nội dung), xem SĐT từng bên, đề xuất kết luận; ẩn bằng chứng/kháng nghị/kết luận. `SupportCases` = danh sách như `CaseReview` + `StrikeProposalForm` (learnerId từ vụ đang chọn, loại SELF_CANCEL/NO_SHOW, lý do).
- [ ] `FaqManager`: `support/faqs`, thêm/sửa/ẩn-hiện; danh sách gap + Đã xử lý.
- [ ] Typecheck. Commit.

### Task 7: Admin CSKH

**Files:** Create `features/admin/{support-admin.tsx, strike-proposals.tsx}`; page `admin/support/page.tsx`; Modify `admin/cases/page.tsx`

- [ ] `SupportAdmin`: form tạo tài khoản (`POST /v1/identity/admin/accounts/support` username/password), thống kê phiếu + tầng.
- [ ] `StrikeProposals`: đề xuất PENDING, Duyệt (ghi chú tùy chọn) / Từ chối (lý do). Gắn dưới `CaseReview`.
- [ ] Typecheck. Commit.

### Task 8: Kiểm tra toàn bộ

- [ ] Chạy stack, đi qua kịch bản ở mục Kiểm tra của spec bằng tài khoản demo. Sửa lỗi phát hiện. Cập nhật `docs/api/README.md`. Commit.
