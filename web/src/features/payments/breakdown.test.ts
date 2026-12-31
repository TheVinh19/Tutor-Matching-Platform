import assert from "node:assert/strict";
import { test } from "node:test";
import type { ChargeItem, SessionFund } from "@/types/api";
import { fundTotals, priceLines, timeIsUp } from "./breakdown.ts";

const item = (amount: number, more: Partial<ChargeItem> = {}): ChargeItem => ({ sessionId: "s", startAt: "2027-01-06T04:00:00Z", rank: 1, mode: "ONLINE", unitPrice: amount, amount, ...more });

test("one line per price and condition", () => {
  assert.deepEqual(priceLines(Array.from({ length: 8 }, () => item(200_000)), 1_600_000), [{ count: 8, each: 200_000, amount: 1_600_000, rank: 1, mode: "ONLINE" }]);
  const mixed = [item(200_000), item(250_000, { mode: "OFFLINE" }), item(200_000), item(200_000, { rank: 2 })];
  assert.deepEqual(priceLines(mixed, 850_000)?.map((l) => [l.count, l.each, l.mode, l.rank]), [[2, 200_000, "ONLINE", 1], [1, 250_000, "OFFLINE", 1], [1, 200_000, "ONLINE", 2]]);
});

test("no summary that does not add up to the official total", () => {
  assert.equal(priceLines([item(200_000), item(200_000)], 390_000), null);
  assert.equal(priceLines([], 0), null);
});

test("paying stops with the countdown", () => {
  const until = "2026-12-31T10:00:00+07:00";
  const at = (time: string) => timeIsUp(until, Date.parse(`2026-12-31T${time}+07:00`));
  assert.deepEqual([at("09:59:59.000"), at("09:59:59.001"), at("10:00:30.000")], [false, true, true]);
});

test("where the tuition is", () => {
  const fund = (status: SessionFund["status"], kind: SessionFund["kind"] = "SESSION") => ({ status, kind, amount: 200_000 }) as SessionFund;
  assert.deepEqual(fundTotals([fund("HELD"), fund("PAID_OUT"), fund("HELD"), fund("HELD", "PENALTY")]),
    [{ status: "HELD", count: 2, amount: 400_000 }, { status: "PAID_OUT", count: 1, amount: 200_000 }]);
});
