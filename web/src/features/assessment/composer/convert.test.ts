import assert from "node:assert/strict";
import { test } from "node:test";
import { blankBody, plainBody } from "./body.ts";
import { convert } from "./convert.ts";
import type { QuestionBody } from "@/types/api";

const choice = { type: "MULTIPLE_CHOICE" as const, body: plainBody(["Một", "$3,5$", "Ba", "Bốn"], "B") };
const several = (correct: string, more: Partial<QuestionBody> = {}) => ({ type: "MULTI_SELECT" as const, body: { ...choice.body, correct, ...more } });

test("options stay with their letters between the types that have them", () => {
  assert.deepEqual(convert(choice, "MULTI_SELECT"), { question: several("B"), lost: [] });
  assert.deepEqual(convert(choice, "TRUE_FALSE"), { question: { type: "TRUE_FALSE", body: { ...choice.body, correct: "A0B1C0D0" } }, lost: [] });
  assert.equal(convert({ type: "TRUE_FALSE", body: { ...choice.body, correct: "A0B1C0D1" } }, "MULTI_SELECT").question.body.correct, "BD");
  assert.deepEqual(convert(several("B"), "MULTIPLE_CHOICE"), { question: choice, lost: [] });
  const back = convert(several("BD", { rule: "PARTIAL" }), "MULTIPLE_CHOICE");
  assert.equal(back.question.body.correct, null);
  assert.deepEqual(back.lost, ["2 đáp án đúng, bạn chọn lại một đáp án", "cách chấm đã chọn"]);
});

test("a short answer takes the words of the right option", () => {
  const { question, lost } = convert(choice, "SHORT_ANSWER");
  assert.deepEqual(question.body.accepted, [{ kind: "NUMBER", value: "3,5", tolerance: null, matchCase: false, spaces: null }]);
  assert.deepEqual([question.body.options, lost], [[], ["3 phương án"]]);
  const text = convert({ ...choice, body: { ...choice.body, correct: "A" } }, "SHORT_ANSWER").question.body.accepted[0];
  assert.deepEqual([text.kind, text.value], ["TEXT", "Một"]);
  const formula = convert({ ...choice, body: plainBody(["$\\frac{1}{2}$", "1", "2", "3"], "A") }, "SHORT_ANSWER"); // nobody types that
  assert.deepEqual([formula.question.body.accepted.length, formula.lost], [1, ["4 phương án và đáp án đúng"]]);
  assert.equal(formula.question.body.accepted[0].value, "");
  const first = convert({ type: "SHORT_ANSWER", body: { ...question.body, accepted: [{ ...text, tolerance: "0,1" }, text] } }, "MULTIPLE_CHOICE");
  assert.deepEqual([first.question.body.options.map((o) => o.text), first.question.body.correct, first.lost], [["Một", "", "", ""], "A", ["1 đáp án được chấp nhận", "sai số cho phép"]]);
});

test("a formatted option gives the words the learner sees", () => {
  const rich = (text: string) => convert({ ...choice, body: { ...choice.body, format: "RICH", correct: "A", options: [{ id: "A", text }, { id: "B", text: "x" }] } }, "SHORT_ANSWER");
  for (const [text, value] of [["**Hà Nội**", "Hà Nội"], ["*Hà* __Nội__", "Hà Nội"], ["2 \\* 3", "2 * 3"], ["**$3,5$**", "3,5"]]) assert.equal(rich(text).question.body.accepted[0].value, value);
  for (const text of ["- một", "| a | b |", "$x^2$", "![](file:01234567-89ab-cdef-0123-456789abcdef)"]) {
    assert.equal(rich(text).question.body.accepted[0].value, "");
    assert.deepEqual(rich(text).lost, ["2 phương án và đáp án đúng"]);
  }
  const back = convert({ type: "SHORT_ANSWER", body: { ...blankBody("SHORT_ANSWER"), format: "RICH", accepted: [{ kind: "TEXT", value: "2 * 3", tolerance: null, matchCase: false, spaces: null }] } }, "MULTIPLE_CHOICE");
  assert.equal(back.question.body.options[0].text, "2 \\* 3");
});

test("an essay tells which options and criteria are lost", () => {
  assert.deepEqual(convert(choice, "ESSAY"), { question: { type: "ESSAY", body: blankBody("ESSAY") }, lost: ["4 phương án và đáp án đúng"] });
  const essay = { type: "ESSAY" as const, body: { ...blankBody("ESSAY"), rubric: [{ id: "1", name: "Ý", points: 1 }] } };
  assert.deepEqual(convert(essay, "TRUE_FALSE").lost, ["1 tiêu chí chấm"]);
  assert.deepEqual(convert(essay, "ESSAY"), { question: essay, lost: [] });
  assert.deepEqual(convert({ type: "MULTIPLE_CHOICE", body: blankBody("MULTIPLE_CHOICE") }, "ESSAY").lost, []);
});

test("the format and the place on the paper stay", () => {
  const rich = { ...choice, body: { ...choice.body, format: "RICH" as const } };
  assert.equal(convert(rich, "SHORT_ANSWER").question.body.format, "RICH");
});
