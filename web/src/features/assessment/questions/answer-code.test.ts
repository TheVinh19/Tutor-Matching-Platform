import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { isAnswer, readNumber, said, sayAccepted, sayAnswer, shownCode, stated, toggled } from "./answer-code.ts";

const numbers = JSON.parse(readFileSync(new URL("./numbers.json", import.meta.url), "utf8")) as { typed: string; read: string | null }[];

test("a typed number is read like the server reads it", () => { // MarkingTest goes through the same examples
  for (const { typed, read } of numbers) assert.equal(readNumber(typed), read, typed);
});

test("options and statements come in order, and none is no answer", () => {
  assert.equal(toggled(null, "C"), "C");
  assert.equal(toggled("C", "A"), "AC");
  assert.equal(toggled("AC", "C"), "A");
  assert.equal(toggled("A", "A"), null);
  assert.equal(stated(null, "B", false), "B0");
  assert.equal(stated("B0", "A", true), "A1B0");
  assert.equal(stated("A1B0", "B", true), "A1B1");
  assert.deepEqual([said("A1B0", "A"), said("A1B0", "B"), said("A1B0", "C"), said(null, "A")], [true, false, undefined, undefined]);
});

test("an answer in words", () => {
  assert.equal(sayAnswer("MULTIPLE_CHOICE", "B"), "B");
  assert.equal(sayAnswer("MULTI_SELECT", "ACJ"), "A, C, J");
  assert.equal(sayAnswer("TRUE_FALSE", "A1C0"), "A đúng, C sai");
  assert.equal(sayAnswer("SHORT_ANSWER", "3,5"), "“3,5”");
  const number = { kind: "NUMBER", value: "3.50", tolerance: "0.1", matchCase: false, spaces: null } as const;
  assert.equal(sayAccepted(number), "3,5 (sai số 0,1)");
  assert.equal(sayAccepted({ ...number, tolerance: "0" }), "3,5");
  assert.equal(sayAccepted({ ...number, kind: "TEXT", value: "Hà Nội", tolerance: null }), "Hà Nội");
});

test("only what fits the type is an answer", () => {
  assert.deepEqual([isAnswer("MULTIPLE_CHOICE", "E"), isAnswer("MULTIPLE_CHOICE", "AB"), isAnswer("MULTIPLE_CHOICE", "Z")], [true, false, false]);
  assert.deepEqual([isAnswer("MULTI_SELECT", "AE"), isAnswer("TRUE_FALSE", "A1B0"), isAnswer("TRUE_FALSE", "A2"), isAnswer("SHORT_ANSWER", "x = 2"), isAnswer("SHORT_ANSWER", 3)], [true, true, false, true, false]);
});

test("the right answer is told in the letters shown, whatever letters the options have", () => {
  const options = ["C", "A", "B"].map((id) => ({ id, text: id }));
  assert.equal(shownCode({ correct: "C", options }), "A");
  assert.equal(shownCode({ correct: "A1B0C1", options }), "B1C0A1");
  assert.equal(shownCode({ correct: null, options }), null);
});
