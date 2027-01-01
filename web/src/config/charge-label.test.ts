import assert from "node:assert/strict";
import { test } from "node:test";
import { chargeLabel, isUnverified } from "./labels.ts";

test("money VNPAY took and then stopped to look into is not a plain failure", () => {
  assert.equal(isUnverified({ status: "FAILED", failReason: "07" }), true);
  assert.deepEqual(chargeLabel({ status: "FAILED", failReason: "07" }), ["Đang xác minh", "warning"]);
  for (const reason of [null, "CANCELLED", "24"]) assert.equal(isUnverified({ status: "FAILED", failReason: reason }), false);
  assert.equal(isUnverified({ status: "PAID", failReason: "07" }), false);
});
