import assert from "node:assert/strict";
import { test } from "node:test";
import { given, sameMarks, typedOf } from "./grading.ts";
import type { ResultItem } from "@/types/api";

const essay = (points: number | null, criteria: Record<string, number> | null) =>
  ({ points, criteria, maxPoints: 8, rubric: [{ id: "x", name: "Lập luận", points: 5 }, { id: "y", name: "Trình bày", points: 3 }] }) as ResultItem;
const choice = (points: number | null) => ({ points, criteria: null, maxPoints: 2, rubric: [] as ResultItem["rubric"] }) as ResultItem;

test("points by criteria are added up, and missing until every one is there", () => {
  assert.deepEqual(given(essay(null, null), { points: "", criteria: { x: "3.1", y: "" } }), { points: null });
  assert.deepEqual(given(essay(null, null), { points: "", criteria: { x: "3.1", y: "1.2" } }), { points: 4.3, criteria: { x: 3.1, y: 1.2 } });
  assert.deepEqual(given(choice(null), { points: "1.5", criteria: {} }), { points: 1.5 });
});

test("what was typed is saved once the server has the same numbers", () => {
  const typed = { points: "", criteria: { x: "3", y: "1.50" } };
  assert.equal(sameMarks(essay(null, null), typed), false);
  assert.equal(sameMarks(essay(4.5, { x: 3, y: 1.5 }), typed), true);
  assert.equal(sameMarks(essay(4.5, { x: 2, y: 2.5 }), typed), false); // the same sum from other numbers
  assert.equal(sameMarks(essay(null, null), { points: "", criteria: { x: "3", y: "" } }), false); // half typed
  assert.equal(sameMarks(choice(0.5), { points: "0.50", criteria: {} }), true);
});

test("a question marked before it had criteria keeps its points until criteria are typed", () => {
  const old = essay(4, null);
  assert.deepEqual(given(old, typedOf(old)), { points: 4 });
  assert.equal(sameMarks(old, typedOf(old)), true);
  const typed = { points: "4", criteria: { x: "3", y: "1" } };
  assert.equal(sameMarks(old, typed), false);
  assert.equal(sameMarks(essay(4, { x: 3, y: 1 }), typed), true);
});
