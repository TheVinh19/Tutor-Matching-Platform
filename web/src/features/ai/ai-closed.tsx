import { AI_FEATURE } from "@/config/labels";
import { fmtDateTime } from "@/lib/api";
import { blocked } from "./uses";
import type { AiFeature, AiStatus } from "@/types/api";

/** Why AI cannot do this now; nothing when it can. held: as in blocked. children: what still works without it. */
export function AiClosed({ status, feature, held, children }: { status: AiStatus; feature: AiFeature; held?: boolean; children: React.ReactNode }) {
  const reason = blocked(status, feature, held);
  if (!reason) return null;
  return (
    <p className="rounded-lg bg-muted px-3 py-2 text-sm">
      {reason === "OFF" ? status.message
        : reason === "FEATURE_OFF" ? `Quản trị viên đang tắt chức năng "${AI_FEATURE[feature]}" của AI.`
          : `Bạn đã dùng hết lượt ${status.remainingToday > 0 ? AI_FEATURE[feature].toLowerCase() : "AI"} hôm nay. Có lượt mới lúc ${fmtDateTime(status.resetAt)}.`}{" "}
      {children}
    </p>
  );
}
