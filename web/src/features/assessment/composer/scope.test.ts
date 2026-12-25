import assert from "node:assert/strict";
import { test } from "node:test";
import { inWords, numbersIn, scopeOf } from "./scope.ts";
import type { DraftQuestion } from "@/types/api";

test("question numbers in a sentence", () => {
  const cases: [string, number[]][] = [
    ["Viết lại lời giải câu 5", [5]],
    ["câu 3, 7, 12", [3, 7, 12]],
    ["Câu 1 và 4", [1, 4]],
    ["câu 1 và câu 4 khó hơn", [1, 4]],
    ["đổi câu số 2", [2]],
    ["từ câu 3 đến câu 6", [3, 4, 5, 6]],
    ["câu 3-5, 9", [3, 4, 5, 9]],
    ["câu 6 tới 4", [4, 5, 6]],
    ["câu 7, câu 2, câu 7", [2, 7]],
    ["CÂU 10", [10]],
    ["câu 3".normalize("NFD"), [3]],
  ];
  for (const [text, numbers] of cases) assert.deepEqual(numbersIn(text), numbers, text);
});

test("a count or a number of something else is no question", () => {
  for (const text of ["thêm 5 câu", "20 câu, 45 phút", "đổi số 3 thành 4", "", "câu khó", "câu 100"]) assert.deepEqual(numbersIn(text), [], text);
  assert.deepEqual(numbersIn("câu 3, 20% khó"), [3]);
  assert.deepEqual(numbersIn("câu 3 lớp 9, thêm 2 câu"), [3]);
  assert.deepEqual(numbersIn("câu 3: đổi 5 thành 7"), [3]);
});

const question = (position: number, locked = false) => ({ id: `id${position}`, position, locked }) as DraftQuestion;
const DRAFT = [question(1), question(2, true), question(3), question(4), question(5, true)];
const numbers = (qs: DraftQuestion[]) => qs.map((q) => q.position);

test("chosen questions come before those in the sentence, and without either it must be asked", () => {
  const chosen = scopeOf(DRAFT, ["id4", "id1"], "sửa câu 3");
  assert.deepEqual([chosen.by, numbers(chosen.questions)], ["CHOSEN", [1, 4]]);
  const named = scopeOf(DRAFT, [], "sửa câu 3 và 9");
  assert.deepEqual([named.by, numbers(named.questions)], ["NAMED", [3]]);
  assert.deepEqual([scopeOf(DRAFT, [], "sửa lời giải").by, scopeOf(DRAFT, [], "sửa câu 9").by], ["NONE", "NONE"]);
});

test("locked questions are left out of an edit and named", () => {
  const some = scopeOf(DRAFT, ["id1", "id2", "id5"], "");
  assert.deepEqual([numbers(some.free), numbers(some.locked)], [[1], [2, 5]]);
  // Naming only a locked question must not turn into "all the others".
  const none = scopeOf(DRAFT, [], "sửa câu 2");
  assert.deepEqual([none.by, numbers(none.free), numbers(none.locked)], ["NAMED", [], [2]]);
});

test("numbers read like a sentence", () => {
  assert.equal(inWords([question(3)]), "câu 3");
  assert.equal(inWords([question(1), question(2), question(3), question(5), question(7), question(8)]), "câu 1–3, 5, 7, 8");
});
