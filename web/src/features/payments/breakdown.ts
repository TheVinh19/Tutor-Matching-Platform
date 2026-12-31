import type { ChargeItem, SessionFund } from "@/types/api";

export type PriceLine = { count: number; each: number; amount: number; rank: number; mode: ChargeItem["mode"] };

/** Sessions of an invoice that cost the same under the same conditions, as one line. null: the lines would not add up to the official total, so show every session. */
export function priceLines(items: readonly ChargeItem[], total: number): PriceLine[] | null {
  const lines: PriceLine[] = [];
  for (const i of items) {
    const same = lines.find((l) => l.each === i.amount && l.rank === i.rank && l.mode === i.mode);
    if (same) { same.count++; same.amount += i.amount; }
    else lines.push({ count: 1, each: i.amount, amount: i.amount, rank: i.rank, mode: i.mode });
  }
  return lines.length && lines.reduce((sum, l) => sum + l.amount, 0) === total ? lines : null;
}

/** The time to pay is over, from the last second on: what became of a payment made just before is for the backend to say. */
export const timeIsUp = (until: string, now: number) => Date.parse(until) - now < 1000;

/** Where the tuition is, in total: one line per place. Top-ups and penalties are other money and are left out. */
export function fundTotals(funds: readonly SessionFund[]) {
  const totals = new Map<SessionFund["status"], { count: number; amount: number }>();
  for (const f of funds) {
    if (f.kind !== "SESSION") continue;
    const t = totals.get(f.status) ?? { count: 0, amount: 0 };
    totals.set(f.status, { count: t.count + 1, amount: t.amount + f.amount });
  }
  return [...totals].map(([status, t]) => ({ status, ...t }));
}
