import type { AiLog, AiUsage } from "@/types/api";

/** US dollars. A small sum keeps two digits that say something, for example 0,000035 USD. */
export const fmtCost = (usd: number) =>
  `${usd.toLocaleString("vi-VN", usd === 0 ? {} : usd < 0.01 ? { maximumSignificantDigits: 2 } : { minimumFractionDigits: 2, maximumFractionDigits: 2 })} USD`;

/** One call: "–" when the provider named no tokens. */
export const callCost = (l: Pick<AiLog, "tokensIn" | "tokensOut" | "costUsd">) =>
  l.costUsd !== null ? fmtCost(l.costUsd) : l.tokensIn === null && l.tokensOut === null ? "–" : "Chưa có giá";

/** Many calls; the ones without a price are not in costUsd. */
export const totalCost = (u: Pick<AiUsage, "costUsd" | "unpriced">) => (u.costUsd === 0 && u.unpriced > 0 ? "Chưa có giá" : fmtCost(u.costUsd));
