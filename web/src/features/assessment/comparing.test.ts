import assert from "node:assert/strict";
import { test } from "node:test";
import { chartColor, defaultPick, signed, warningTexts } from "./comparing.ts";

test("the first choice is every exam, or the first one and the last five", () => {
  assert.deepEqual(defaultPick(["a", "b"]), ["a", "b"]);
  assert.deepEqual(defaultPick(["a", "b", "c", "d", "e", "f"]), ["a", "b", "c", "d", "e", "f"]);
  assert.deepEqual(defaultPick(["a", "b", "c", "d", "e", "f", "g", "h"]), ["a", "d", "e", "f", "g", "h"]);
});

test("a change carries its sign and a decimal comma", () => {
  assert.deepEqual([30, -12.5, 0].map(signed), ["+30", "−12,5", "0"]);
});

test("older exams are lighter and no two of them share a color", () => {
  for (const n of [2, 3, 4, 5, 6]) {
    const steps = Array.from({ length: n }, (_, i) => Number(chartColor(i, n).match(/\d/)![0]));
    assert.deepEqual(steps, [...new Set(steps)].sort((a, b) => a - b));
    assert.equal(steps[0], 1);
    assert.ok(steps.at(-1)! <= 6);
  }
  assert.equal(chartColor(5, 6), "var(--chart-6)");
});

test("a warning names the exams by their number on the page, one sentence for each kind", () => {
  const texts = warningTexts([{ code: "DIFFERENT_TOPICS", exam: null }, { code: "HARDER", exam: 1 }, { code: "EASIER", exam: 2 }, { code: "HARDER", exam: 3 }]);
  assert.equal(texts.length, 3);
  assert.match(texts[0], /không so tổng điểm/);
  assert.match(texts[1], /^Bài 2, 4 khó hơn bài 1/);
  assert.match(texts[2], /^Bài 3 dễ hơn bài 1/);
  assert.deepEqual(warningTexts([]), []);
});
