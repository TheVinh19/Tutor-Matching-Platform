import { at, EARLY, isDone, READY, UNSETTLED, type Role } from "./session-state.ts";
import type { AttendanceMark, Session } from "@/types/api";

export type Phase = "BEFORE" | "DURING" | "AFTER" | "HALTED";
/** hint: what to do now. lateReport: the tutor forgot to press start, both said they were there, so the report can still be handed in. */
export type PhaseInfo = { phase: Phase; title: string; hint: string; lateReport?: boolean };

/** What each side said for itself. Saying nothing is not being absent. */
export const markOf = (marks: readonly AttendanceMark[], party: Role, kind: AttendanceMark["kind"]) => marks.find((m) => m.party === party && m.kind === kind) ?? null;

/** What can be said now, by the windows of booking-service: ready from 60 minutes before, present from 15, both until the planned end. */
export function mayMark(s: Pick<Session, "status" | "startAt" | "endAt">, now: number): AttendanceMark["kind"][] {
  if (!["SCHEDULED", "IN_PROGRESS"].includes(s.status) || now > at(s.endAt)) return [];
  return [...(now >= at(s.startAt) - READY ? ["READY" as const] : []), ...(now >= at(s.startAt) - EARLY ? ["PRESENT" as const] : [])];
}

/** Notes of who was called are taken from 60 minutes before until a day after. */
export const mayNote = (s: Pick<Session, "status" | "startAt" | "endAt">, now: number) =>
  s.status !== "HELD" && s.status !== "RELEASED" && now >= at(s.startAt) - READY && now <= at(s.endAt) + 24 * 3_600_000;

/** From an hour before until it is settled, the other side can change something at any moment. */
export const worthAsking = (s: Pick<Session, "status" | "startAt">, now: number) => !isDone(s) && now >= at(s.startAt) - READY;

/** Where a lesson stands for this person, in one title and one sentence. */
export function phaseOf(s: Session, marks: readonly AttendanceMark[], role: Role, now: number): PhaseInfo {
  const learner = role === "LEARNER";
  const online = s.mode === "ONLINE";
  if (s.status === "HELD") return { phase: "HALTED", title: "Đang giữ chỗ", hint: learner ? "Buổi này chỉ chắc chắn sau khi bạn thanh toán kỳ học." : "Buổi này chỉ chắc chắn sau khi học sinh thanh toán kỳ học." };
  if (s.status === "LOCKED") return { phase: "HALTED", title: "Buổi học tạm khóa", hint: learner ? "Đóng phạt để xếp lịch khác, hoặc bỏ buổi này." : "Chờ học sinh đóng phạt để xếp lịch khác, hoặc bỏ buổi." };
  if (UNSETTLED.includes(s.status)) return { phase: "HALTED", title: "Buổi này chưa có giờ mới", hint: "Giờ cũ không còn hiệu lực. Đừng vào lớp theo giờ cũ." };
  if (["CANCELLED", "FAILED_TUTOR", "RELEASED", "FORFEITED", "LEARNER_ABSENT"].includes(s.status)) return { phase: "HALTED", title: "Buổi này không diễn ra", hint: "Xem lý do ở phần chi tiết. Cần xem lại thì liên hệ hỗ trợ." };
  if (["DISPUTED", "TUTOR_ABSENT_REPORTED"].includes(s.status)) return { phase: "AFTER", title: "Đang có vụ việc", hint: "Lumi giữ tiền buổi học tới khi có kết luận. Hai bên đều nộp được bằng chứng." };
  if (s.status === "LEARNER_ABSENT_PENDING") {
    return { phase: "AFTER", title: learner ? "Gia sư báo bạn vắng" : "Đã báo học sinh vắng", hint: learner ? "Đồng ý nếu đúng, phản đối nếu bạn đã có mặt." : "Chờ học sinh trả lời." };
  }
  if (s.status === "CONFIRMED" || s.status === "PARTIAL_REFUND") return { phase: "AFTER", title: "Buổi học đã hoàn tất", hint: s.status === "CONFIRMED" ? "Buổi học đã được nghiệm thu." : "Buổi học đã được nghiệm thu và hoàn tiền phần phút thiếu." };
  if (s.status === "COMPLETED_PENDING_CONFIRM") {
    if (!learner) return { phase: "AFTER", title: "Đã kết thúc", hint: s.reportDue ? "Nộp báo cáo để học sinh xác nhận." : "Chờ học sinh đọc báo cáo và xác nhận." };
    return { phase: "AFTER", title: s.reportDue ? "Chờ báo cáo của gia sư" : "Đọc báo cáo rồi xác nhận", hint: s.reportDue ? "Bạn đọc báo cáo trước khi xác nhận thì chắc chắn hơn." : "Đúng như đã học thì xác nhận, sai thì phản đối." };
  }
  const start = at(s.startAt);
  const over = now >= at(s.endAt);
  if (s.status === "IN_PROGRESS") {
    if (over) return { phase: "AFTER", title: "Đã hết giờ học", hint: learner ? "Chờ gia sư kết thúc buổi và nộp báo cáo." : "Kết thúc buổi học và nộp báo cáo." };
    return { phase: "DURING", title: "Đang học", hint: online ? "Mất kết nối thì mở lại Google Meet bằng nút “Vào lớp học”." : "Có chuyện ở nơi học thì báo ngay cho bên kia và cho Lumi." };
  }
  // SCHEDULED
  if (over) {
    const both = !!markOf(marks, "LEARNER", "PRESENT") && !!markOf(marks, "TUTOR", "PRESENT");
    if (!both) return { phase: "AFTER", title: "Đã qua giờ học mà chưa bắt đầu", hint: learner ? "Gia sư không dạy thì báo cho Lumi. Nếu đã học, hãy liên hệ hỗ trợ." : "Hai bên chưa cùng báo có mặt nên không nộp báo cáo muộn được. Nếu đã dạy, hãy liên hệ hỗ trợ." };
    return learner ? { phase: "AFTER", title: "Chờ báo cáo của gia sư", hint: "Gia sư quên bấm bắt đầu. Gia sư nộp báo cáo muộn rồi bạn xác nhận." }
      : { phase: "AFTER", title: "Bạn quên bấm bắt đầu", hint: "Hai bên đều đã báo có mặt nên bạn nộp được báo cáo muộn. Học sinh phải tự xác nhận và buổi này không có EXP đúng giờ.", lateReport: true };
  }
  if (now >= start) return { phase: "DURING", title: "Đã đến giờ học", hint: learner ? "Báo đã có mặt và chờ gia sư bắt đầu." : "Học sinh vào rồi thì bấm bắt đầu buổi học." };
  if (now >= start - EARLY) return { phase: "BEFORE", title: "Sắp vào học", hint: online ? "Vào lớp rồi báo đã có mặt." : "Tới nơi rồi báo đã có mặt." };
  if (now >= start - READY) return { phase: "BEFORE", title: "Chuẩn bị vào học", hint: "Báo sẵn sàng để bên kia yên tâm. Nút báo có mặt mở 15 phút trước giờ học." };
  return { phase: "BEFORE", title: "Buổi học sắp tới", hint: "Nút báo sẵn sàng mở 60 phút trước giờ học." };
}

/** What to have at hand before the lesson. */
export function checklist(s: Pick<Session, "mode">, role: Role): string[] {
  if (role === "LEARNER") return s.mode === "ONLINE" ? ["Mở thử link học, kiểm tra micro và camera", "Chuẩn bị sách vở và bài tập gia sư đã giao"] : ["Chuẩn bị chỗ học yên tĩnh, đủ sáng", "Để điện thoại bên mình, gia sư có thể gọi hỏi đường", "Chuẩn bị sách vở và bài tập gia sư đã giao"];
  return s.mode === "ONLINE" ? ["Kiểm tra link học mở được", "Chuẩn bị bài giảng và tài liệu sẽ chia sẻ"] : ["Xem đường đi và tính giờ xuất phát", "Mang tài liệu, bài tập của buổi này"];
}
