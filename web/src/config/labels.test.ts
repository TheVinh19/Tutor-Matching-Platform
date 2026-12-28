import assert from "node:assert/strict";
import { test } from "node:test";
import { PAYOUT_LINE, payoutLine } from "./labels.ts";

test("a payout line waits between the closing and payday, then shows its result", () => {
  assert.deepEqual(payoutLine(null), ["Chờ chi", "warning"]);
  for (const result of Object.keys(PAYOUT_LINE) as (keyof typeof PAYOUT_LINE)[]) assert.equal(payoutLine(result), PAYOUT_LINE[result]);
});
