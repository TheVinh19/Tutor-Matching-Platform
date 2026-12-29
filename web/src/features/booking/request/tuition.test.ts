import assert from "node:assert/strict";
import { test } from "node:test";
import { estimate, priceFrom, type Price } from "./tuition.ts";

const BOTH: Price[] = [{ mode: "ONLINE", perSession: 200_000 }, { mode: "OFFLINE", perSession: 250_000 }];

test("one price is shown as it is, different ones from the lowest", () => {
  assert.equal(priceFrom([BOTH[1]]), "250.000đ/buổi");
  assert.equal(priceFrom(BOTH), "Từ 200.000đ/buổi");
  assert.equal(priceFrom([BOTH[1], BOTH[0]]), "Từ 200.000đ/buổi");
  assert.equal(priceFrom([BOTH[0], { mode: "OFFLINE", perSession: 200_000 }]), "200.000đ/buổi");
});

test("the estimate follows the mode, the sessions a week and the weeks", () => {
  assert.deepEqual(estimate(BOTH, { mode: "ONLINE", perWeek: 2, weeks: 4 }), { perSession: 200_000, sessions: 8, total: 1_600_000 });
  assert.deepEqual(estimate(BOTH, { mode: "OFFLINE", perWeek: 3, weeks: 12 }), { perSession: 250_000, sessions: 36, total: 9_000_000 });
});

test("without a mode, or a price for it, there is no amount rather than 0", () => {
  assert.equal(estimate(BOTH, { mode: null, perWeek: 2, weeks: 4 }), null);
  assert.equal(estimate([BOTH[0]], { mode: "OFFLINE", perWeek: 2, weeks: 4 }), null);
});
