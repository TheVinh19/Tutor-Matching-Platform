import type { CaseInfo, CaseOutcome } from "@/types/api";

const KEPT = "Tiền phạt đã đóng cho buổi này không được hoàn.";

/**
 * What a conclusion does to the lesson and its money, said before the admin saves it. It follows CaseController.decide, Incidents.settledByCase
 * and MoneyOutcomes of booking-service.
 */
export function outcomeEffect({ kind }: Pick<CaseInfo, "kind">, outcome: CaseOutcome): string {
  switch (outcome) {
    case "TUTOR_FAULT": return "Buổi ghi lỗi gia sư. Người thuê được hoàn cả buổi, gia sư không nhận tiền buổi này. Tiền phạt người thuê đã đóng cho buổi này cũng được hoàn.";
    case "TUTOR_SHORT": return `Người thuê được hoàn phần phút thiếu, gia sư nhận phần còn lại. ${KEPT}`;
    case "NO_FAULT": return "Buổi bị hủy, không ghi lỗi bên nào. Người thuê được hoàn cả buổi. Nếu vụ việc về việc người thuê vắng, lỗi vắng được gỡ và tiền phạt của lần vắng đó được hoàn; tiền phạt khác giữ nguyên.";
    case "LEARNER_WRONG":
      if (kind === "PLACE" || kind === "MAKEUP") return `Người thuê mất buổi, không được hoàn tiền. ${KEPT}`;
      return kind === "SHORT" ? `Không hoàn tiền vì phút thiếu. ${KEPT}`
        : `Buổi được tính là đã dạy, hoặc tiếp tục từ trạng thái trước khiếu nại. Không hoàn tiền vì khiếu nại này. Nếu chính người thuê mở vụ, họ bị ghi một vi phạm khiếu nại sai. ${KEPT}`;
  }
}
