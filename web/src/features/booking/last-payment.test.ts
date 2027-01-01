import assert from "node:assert/strict";
import { test } from "node:test";
import { planLabel } from "../../config/labels.ts";
import { turnText } from "./courses.ts";
import { mayUrge, paymentOf, type LastPayment } from "./last-payment.ts";

const NOW = Date.parse("2027-01-06T03:00:00Z");
const plan = (lastPayment?: LastPayment) => ({ status: "PROPOSED" as const, startDate: null, holdExpiresAt: "2027-01-06T08:00:00Z", lastPayment });

test("only a plan that can be paid asks to be paid", () => {
  assert.equal(paymentOf({ status: "FAILED", failReason: "24" }), "none");
  assert.equal(paymentOf({ status: "FAILED", failReason: "07" }), "verifying");
  assert.equal(paymentOf({ status: "PAID", failReason: null }), "unknown"); // booking has not confirmed the plan yet
  assert.deepEqual([undefined, "none", "verifying", "unknown"].map((p) => mayUrge(plan(p as LastPayment))), [true, true, false, false]);
  assert.match(turnText(plan("none"), "LEARNER", NOW)!, /Đến lượt bạn: thanh toán/);
  for (const p of ["verifying", "unknown"] as const) {
    assert.doesNotMatch(turnText(plan(p), "LEARNER", NOW)!, /Đến lượt bạn/);
    assert.notEqual(planLabel(plan(p), "LEARNER", NOW)[0], "Chờ bạn thanh toán");
  }
});
