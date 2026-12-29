import { fmtMoney } from "../../../lib/api.ts";
import type { Draft, StudyMode } from "./request-flow.ts";

/** What tutor-service answers: VND for one session, one row per mode the tutor teaches. Prices are never worked out here. */
export type Price = { mode: StudyMode; perSession: number };
export const tuitionPath = (tutorId: string) => `/v1/tutors/${tutorId}/tuition`;

/** "200.000đ/buổi", or "Từ 200.000đ/buổi" when the modes cost differently. */
export function priceFrom(prices: Price[]): string {
  const all = prices.map((p) => p.perSession);
  const least = Math.min(...all);
  return `${all.some((p) => p !== least) ? "Từ " : ""}${fmtMoney(least)}/buổi`;
}

/** The whole period at today's price; null until a mode is chosen. Only an estimate: payment-service bills what the tutor accepted. */
export function estimate(prices: Price[], { mode, perWeek, weeks }: Pick<Draft, "mode" | "perWeek" | "weeks">) {
  const price = prices.find((p) => p.mode === mode);
  if (!price) return null;
  const sessions = perWeek * weeks;
  return { perSession: price.perSession, sessions, total: price.perSession * sessions };
}
