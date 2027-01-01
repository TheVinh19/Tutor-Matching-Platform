import assert from "node:assert/strict";
import { test } from "node:test";
import { payOnce } from "./pay.ts";
import type { Charge } from "@/types/api";

const made = { id: "new" } as Charge;
const attempt = async (last: () => Promise<Pick<Charge, "status" | "failReason"> | null>) => {
  let times = 0;
  const result = await payOnce(last, async () => { times++; return made; }).catch((e: Error) => e.message);
  return [result, times];
};

test("a tab opened before the payment does not make a second invoice while VNPAY looks into the first", async () => {
  assert.deepEqual(await attempt(async () => ({ status: "FAILED", failReason: "07" })), [null, 0]);
});
test("nor while the plan does not know yet that it is paid", async () => {
  assert.deepEqual(await attempt(async () => ({ status: "PAID", failReason: null })), [null, 0]);
});
test("nor does one that cannot tell how the last payment ended", async () => {
  assert.deepEqual(await attempt(async () => { throw new Error("down"); }), ["down", 0]);
});
test("no invoice yet, or one that plainly failed, can be paid", async () => {
  assert.deepEqual(await attempt(async () => null), [made, 1]);
  assert.deepEqual(await attempt(async () => ({ status: "FAILED", failReason: "CANCELLED" })), [made, 1]);
});
