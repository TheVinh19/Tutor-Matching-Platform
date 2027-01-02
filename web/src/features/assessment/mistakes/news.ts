import type { MistakePractice } from "@/types/api";

const WHY: Record<MistakePractice["skipped"][number]["reason"], string> = { ESSAY: "câu tự luận", PAPER: "câu chỉ có trên trang đề", CLOSED: "câu đang đóng đáp án" };

/** What the learner should know before the session opens; empty when there is nothing to say. */
export function practiceNews({ created, skipped }: Pick<MistakePractice, "created" | "skipped">): string {
  if (!created) return "Bạn còn một phiên luyện môn này chưa xong. Làm xong phiên đó rồi quay lại sổ tay để luyện các câu vừa chọn.";
  const why = [...new Set(skipped.map((s) => WHY[s.reason]))];
  return why.length ? `Đã bỏ qua ${skipped.length} câu không luyện được: ${why.join(", ")}.` : "";
}
