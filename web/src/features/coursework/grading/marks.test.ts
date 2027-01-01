import assert from "node:assert/strict";
import { test } from "node:test";
import { markForm, marksError, marksOf, missingMarks, parsePoints, pointsText, splitEvenly, sumPoints, totalSoFar } from "./marks.ts";

const each = { grading: "PER_QUESTION", maxPoints: 10, questions: [{ id: "a", points: 7.5 }, { id: "b", points: 2.5 }] };
const auto = { points: { b: 2.5 } };

test("points are written with a comma", () => {
  assert.deepEqual(["7,5", "7.5", " 10 ", "", "0"].map(parsePoints), [7.5, 7.5, 10, null, 0]);
  for (const wrong of ["7,555", "-1", "bảy", "1e2", "7,"]) assert.ok(Number.isNaN(parsePoints(wrong)), wrong);
  assert.deepEqual([pointsText(7.5), pointsText(10), pointsText(null)], ["7,5", "10", ""]);
});

test("the sum is exact", () => {
  assert.equal(sumPoints([0.1, 0.2]), 0.3);
  assert.deepEqual(splitEvenly(10, 3), [3.33, 3.33, 3.34]);
  assert.equal(sumPoints(splitEvenly(10, 7)), 10);
});

test("what the tutor writes counts over what the server marked", () => {
  const f = { ...markForm(null), points: { a: "5,25" } };
  assert.equal(totalSoFar(f, each, auto), 7.75);
  assert.equal(totalSoFar({ ...f, points: { a: "5,25", b: "1" } }, each, auto), 6.25);
  assert.equal(totalSoFar({ ...f, points: { a: "x" } }, each, auto), 2.5);
});

test("no more than a question is worth, and nothing left out", () => {
  assert.equal(marksError({ ...markForm(null), points: { a: "7,6" } }, each), "Điểm câu 1 phải từ 0 tới 7,5");
  assert.equal(marksError({ ...markForm(null), points: { a: "7,5" } }, each), "");
  assert.equal(missingMarks(markForm(null), each, auto, 0), "Chưa có điểm câu 1");
  assert.equal(missingMarks({ ...markForm(null), points: { a: "0" } }, each, auto, 0), "");
  const whole = { grading: "OVERALL", maxPoints: 10, questions: [] };
  assert.equal(marksError({ ...markForm(null), total: "10,5" }, whole), "Điểm phải từ 0 tới 10");
  assert.equal(missingMarks(markForm(null), whole, null, 1), "Chưa nhập điểm của bài");
  const words = { grading: "COMMENT", maxPoints: null, questions: [] };
  assert.notEqual(missingMarks(markForm(null), words, null, 0), "");
  assert.equal(missingMarks(markForm(null), words, null, 1), "");
});

test("only what belongs to the way of marking is sent", () => {
  const f = { total: "8", points: { a: "5", b: "" }, notes: { a: " rõ hơn ", b: " " }, comment: " Tốt " };
  assert.deepEqual(marksOf(f, each), { total: null, points: { a: 5 }, notes: { a: "rõ hơn" }, comment: "Tốt" });
  assert.deepEqual(marksOf(f, { ...each, grading: "OVERALL" }), { total: 8, points: {}, notes: { a: "rõ hơn" }, comment: "Tốt" });
});
