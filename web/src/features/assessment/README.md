# assessment

- `tutor-exams.tsx`: trang `/tutor/exams` (bài đã giao, "Chờ chấm", đề nháp, câu hỏi riêng). `tutor-exam.tsx`: một bài đã giao; dời hạn, thu hồi, mở đáp án, nhận xét, chấm bài viết bằng `essay-grade.tsx`.
- `composer/`: trình soạn đề `/tutor/exams/drafts/[id]`. `use-draft.ts` giữ đề, tự lưu và hoàn tác (`history.ts`, `edits.ts`); `edit-panel.tsx`, `assistant.tsx`, `scope.ts`, `wishes.ts` là phần nhờ AI; `compare.tsx`, `diff.ts` so bản trước và bản đề xuất; `assigning.ts` giao bài.
- `take-exam.tsx`: làm bài. `use-attempt.ts` và `attempt-sync.ts` lưu từng câu, gửi lại khi mất mạng, xử lý hai máy cùng sửa; `answers.ts` chứa quy tắc không phụ thuộc React.
- `result-view.tsx`, `explain.tsx`: kết quả, đáp án và AI giải thích câu sai. `gradebook.tsx`, `progress.tsx`, `progress-charts.tsx`, `comparing.ts`: bảng điểm và so sánh; mọi kết luận do máy chủ tính. `reports.tsx`, `reporting.ts`: báo cáo của gia sư.
- `practice.tsx`, `practice-run.tsx`: tự luyện của học sinh.
- `question-bank.tsx`, `topic-manager.tsx`, `practice-reports.tsx`: trang `/admin/questions`.

Công thức toán luôn hiển thị qua `components/math-text.tsx`, không chèn HTML từ nội dung câu hỏi.

Xem [luồng khảo thí](../../../../docs/architecture/flows.md) và [kịch bản demo](../../../../docs/demo-khao-thi-ai.md).
