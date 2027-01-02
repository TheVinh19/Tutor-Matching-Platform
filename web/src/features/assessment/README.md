# assessment

- `tutor-exams.tsx`: trang `/tutor/exams` (bài đã giao, "Chờ chấm", đề nháp, câu hỏi riêng). `tutor-exam.tsx`: một bài đã giao; dời hạn, thu hồi, mở đáp án, nhận xét, chấm bài viết bằng `grade-exam.tsx`.
- `composer/`: trình soạn đề `/tutor/exams/drafts/[id]`. `use-draft.ts` giữ đề, tự lưu và hoàn tác (`history.ts`, `edits.ts`); `edit-panel.tsx`, `assistant.tsx`, `scope.ts`, `wishes.ts` là phần nhờ AI; `compare.tsx`, `diff.ts` so bản trước và bản đề xuất; `assigning.ts` giao bài. `sections.tsx` là phần thi và ngữ liệu, `use-drag.ts` kéo thả, `convert.ts` đổi dạng câu, `problems.tsx` và `where.ts` đưa tới chỗ có lỗi, `preview.tsx` xem như học sinh.
- `library/`: kho đề và câu hỏi riêng. `shelf.tsx` là danh sách chung với thư mục của Kho học liệu; `question-editor.tsx` soạn một câu bằng phần soạn của `composer/question-card.tsx`; `duplicates.tsx` lưu câu từ đề và xử lý câu trùng.
- `export/`: xuất đề. `docx.ts` dựng tệp Word theo đúng cách bộ nhập đề đọc được (sửa chữ ở `outline.ts` thì chạy lại `export.spec.ts`), `mathml-to-omml.ts` đổi công thức, `print-view.tsx` là trang in `/print/[from]/[id]`.
- `questions/`: hiển thị và trả lời mọi dạng câu, dùng chung cho làm bài, kết quả, tự luyện và xem trước. `groups.ts` chia câu theo phần và ngữ liệu, tính chỗ mới khi chuyển câu.
- `take-exam.tsx`: làm bài. `use-attempt.ts` và `attempt-sync.ts` lưu từng câu, gửi lại khi mất mạng, xử lý hai máy cùng sửa; `answers.ts` chứa quy tắc không phụ thuộc React.
- `watch.ts`, `use-watch.ts`: đo thời gian mỗi câu và, khi gia sư bật, ghi lúc rời trang, thoát toàn màn hình, mất mạng. Chỉ kể lại, không kết luận.
- `result-view.tsx`, `explain.tsx`: kết quả, đáp án và AI giải thích câu sai. `gradebook.tsx`, `progress.tsx`, `progress-charts.tsx`, `comparing.ts`: bảng điểm và so sánh; mọi kết luận do máy chủ tính. `reports.tsx`, `reporting.ts`: báo cáo của gia sư.
- `practice.tsx`, `practice-run.tsx`: tự luyện của học sinh.
- `mistakes/`: sổ tay lỗi sai. Mỗi lần xem một môn, vì một phiên luyện chỉ có một môn. Link "Mở bài gốc" trỏ tới `#q<số câu>`, trang kết quả cuộn tới đó bằng `hooks/use-hash-target.ts`.
- `mistakes/analysis.tsx`, `mistakes/similar.tsx`: nhờ AI xem một lần sai và luyện 5 câu tương tự. AI tắt hoặc hết lượt thì phần còn lại của sổ tay vẫn dùng được.
- `exam-stats.tsx`, `stats.ts`: thống kê của một bài hoặc của đề qua mọi lớp, mở từ trang bài đã giao và từ kho đề. Mỗi tỷ lệ luôn đi kèm mẫu số.
- `importing/`: nhập đề. `pages.ts`, `pdf-blocks.ts`, `ocr.ts` đọc PDF và ảnh ngay trong trình duyệt; Word do máy chủ đọc. Đổi cách đọc thì chạy `ImportAccuracyTest` và `exam-import.spec.ts`, chúng in tỷ lệ đọc đúng của bộ đề chuẩn trong `imports/expected`.
- `question-bank.tsx`, `topic-manager.tsx`, `practice-reports.tsx`: trang `/admin/questions`.

Nội dung câu hỏi hiển thị qua `components/rich-text.tsx` (công thức qua `math-text.tsx`) và soạn bằng `components/rich-editor.tsx`; không chèn HTML từ nội dung câu hỏi.

Xem [luồng khảo thí](../../../../docs/architecture/flows.md) và [kịch bản demo](../../../../docs/demo-khao-thi-ai.md).
