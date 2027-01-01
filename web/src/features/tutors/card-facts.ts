import { shortDay } from "../../lib/week.ts";
import { priceFrom } from "../booking/request/tuition.ts";
import type { PublicTutor } from "@/types/api";

type Facts = Pick<PublicTutor, "fees" | "freeDays" | "reviewCount" | "taughtSessions">;
/** The study mode the learner is looking for; "" when they did not say. */
export type WantedMode = "ONLINE" | "OFFLINE" | "";

/** "Từ 180.000đ/buổi" for the wanted mode, or for every mode the tutor teaches; null when the price is not known. */
export function cardPrice({ fees }: Facts, mode: WantedMode): string | null {
  const own = fees?.filter((f) => !mode || f.mode === mode);
  return own?.length ? priceFrom(own) : null;
}

/** "Còn lịch T2, T4, CN" in the wanted mode, or in any; null when booking did not answer. */
export function cardDays({ freeDays }: Facts, mode: WantedMode): string | null {
  if (!freeDays) return null;
  const days = [...new Set(freeDays.filter((f) => !mode || f.mode === mode).flatMap((f) => f.days))].sort((a, b) => a - b);
  return days.length === 7 ? "Còn lịch cả tuần" : days.length ? `Còn lịch ${days.map(shortDay).join(", ")}` : "Kín lịch trong 4 tuần tới";
}

/** What others went through with this tutor. There are no stars: learners write a comment, they do not score (P12). */
export function cardTrust({ reviewCount, taughtSessions }: Facts): string | null {
  if (reviewCount === undefined) return null;
  return [reviewCount ? `${reviewCount} nhận xét` : "Chưa có nhận xét", taughtSessions ? `${taughtSessions} buổi đã dạy` : null].filter(Boolean).join(" · ");
}
