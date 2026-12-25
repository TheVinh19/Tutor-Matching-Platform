import assert from "node:assert/strict";
import { test } from "node:test";
import { callCost, fmtCost, totalCost } from "./cost.ts";

test("a cost keeps the digits that say something", () => {
  assert.equal(fmtCost(0), "0 USD");
  assert.equal(fmtCost(0.0000354), "0,000035 USD");
  assert.equal(fmtCost(0.0123), "0,01 USD");
  assert.equal(fmtCost(12.5), "12,50 USD");
  assert.equal(fmtCost(1234.5), "1.234,50 USD");
});

test("a call without a price is not shown as free", () => {
  assert.equal(callCost({ tokensIn: 10, tokensOut: null, costUsd: null }), "Chưa có giá");
  assert.equal(callCost({ tokensIn: null, tokensOut: null, costUsd: null }), "–");
  assert.equal(callCost({ tokensIn: 10, tokensOut: 5, costUsd: 0 }), "0 USD");
});

test("a sum says when prices are missing", () => {
  assert.equal(totalCost({ costUsd: 0, unpriced: 2 }), "Chưa có giá");
  assert.equal(totalCost({ costUsd: 0, unpriced: 0 }), "0 USD");
  assert.equal(totalCost({ costUsd: 1.5, unpriced: 2 }), "1,50 USD");
});
