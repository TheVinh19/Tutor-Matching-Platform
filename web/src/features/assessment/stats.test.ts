import assert from "node:assert/strict";
import { test } from "node:test";
import { others, rateText, spent } from "./stats.ts";

const none = { answers: 0, right: 0, partial: 0, wrong: 0, blank: 0, waiting: 0 };

test("a rate comes with what it is of, and nothing is not 0%", () => {
  assert.equal(rateText(2, 3), "67% (2/3)");
  assert.equal(rateText(0, 4), "0% (0/4)");
  assert.equal(rateText(0, 0), "Chưa có");
});

test("what else was answered, only what there is", () => {
  assert.equal(others({ ...none, wrong: 2, blank: 1, waiting: 3 }), "Sai 2 · Bỏ trống 1 · Chờ chấm 3");
  assert.equal(others(none), "");
});

test("time in minutes and seconds", () => {
  assert.deepEqual([0, 45, 120, 125].map(spent), ["0 giây", "45 giây", "2 phút", "2 phút 5 giây"]);
});
