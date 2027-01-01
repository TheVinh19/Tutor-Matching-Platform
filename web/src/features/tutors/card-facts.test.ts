import test from "node:test";
import assert from "node:assert/strict";
import { cardDays, cardPrice, cardTrust } from "./card-facts.ts";

const BOTH = {
  fees: [{ mode: "ONLINE" as const, perSession: 180000 }, { mode: "OFFLINE" as const, perSession: 220000 }],
  freeDays: [{ mode: "ONLINE" as const, days: [4, 2] }, { mode: "OFFLINE" as const, days: [2, 7] }],
};

test("the price and the days follow the mode being looked for", () => {
  assert.equal(cardPrice(BOTH, ""), "Từ 180.000đ/buổi");
  assert.equal(cardPrice(BOTH, "OFFLINE"), "220.000đ/buổi");
  assert.equal(cardDays(BOTH, ""), "Còn lịch T3, T5, CN");
  assert.equal(cardDays(BOTH, "OFFLINE"), "Còn lịch T3, CN");
});
test("what the service did not say is left out, never shown as 0đ or as no free time", () => {
  for (const unknown of [{}, { fees: null, freeDays: null }]) {
    assert.equal(cardPrice(unknown, ""), null);
    assert.equal(cardDays(unknown, ""), null);
    assert.equal(cardTrust(unknown), null);
  }
  assert.equal(cardDays({ freeDays: [{ mode: "ONLINE", days: [] }] }, ""), "Kín lịch trong 4 tuần tới");
});
test("a tutor nobody has commented on is told apart from one with comments", () => {
  assert.equal(cardTrust({ reviewCount: 0, taughtSessions: 0 }), "Chưa có nhận xét");
  assert.equal(cardTrust({ reviewCount: 0, taughtSessions: 4 }), "Chưa có nhận xét · 4 buổi đã dạy");
  assert.equal(cardTrust({ reviewCount: 12, taughtSessions: 86 }), "12 nhận xét · 86 buổi đã dạy");
});
