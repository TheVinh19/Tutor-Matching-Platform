import assert from "node:assert/strict";
import { test } from "node:test";
import { intoHomework, intoLesson, pieceText, piecesOf, rewriteSource } from "./insert.ts";
import type { LessonPlan, MaterialDraft } from "@/types/api";

const plan: LessonPlan = { goals: ["Của tôi", ""], preparation: "", activities: [], examples: "Ví dụ của tôi", practice: "", homeworkItemId: null, answers: "", privateNotes: "riêng", attachments: [] };
const question = { type: "MULTIPLE_CHOICE" as const, content: "1+1?", options: ["1", "2", "3", "4"], correct: "B", explanation: "Cộng lại", difficulty: 1 };
const draft: MaterialDraft = { text: "", goals: ["Mới"], preparation: "Phiếu", parts: [{ name: "Mở bài", minutes: 10, content: "Nội dung", method: "Hỏi" }], examples: "Ví dụ mới", practice: "", answers: "", questions: [question] };

test("only the parts a draft has become pieces", () => {
  assert.deepEqual(piecesOf(draft).map((p) => p.type), ["goals", "preparation", "activity", "examples", "question"]);
});

test("a lesson keeps what the tutor wrote and gets the piece after it", () => {
  const done = piecesOf(draft).reduce<LessonPlan>((now, p, i) => intoLesson(now, p, `n${i}`)!, plan);
  assert.deepEqual(done.goals, ["Của tôi", "Mới"]);
  assert.equal(done.examples, "Ví dụ của tôi\n\nVí dụ mới");
  assert.deepEqual(done.activities, [{ id: "n2", name: "Mở bài", minutes: 10, content: "Nội dung", method: "Hỏi", itemIds: [] }]);
  assert.equal(done.privateNotes, "riêng");
  assert.ok(!done.practice.includes("Cộng lại") && done.practice.includes("B. 2") && done.answers.includes("Đáp án B. Cộng lại"));
});

test("a piece that does not fit is refused, not cut", () => {
  assert.equal(intoLesson({ ...plan, examples: "a".repeat(7999) }, { type: "examples", text: "mới" }, "x"), null);
  assert.equal(intoLesson({ ...plan, goals: Array(10).fill("g") }, { type: "goals", goals: ["x"] }, "x"), null);
});

test("homework gets a question with its solution apart", () => {
  const empty = { instructions: "Làm bài", mode: "BOTH" as const, grading: "OVERALL" as const, maxPoints: "10", questions: [], files: [], references: [], solution: "", solutionFiles: [] };
  const done = intoHomework(empty, { type: "question", question }, "q1")!;
  assert.deepEqual(done.questions, [{ id: "q1", type: "MULTIPLE_CHOICE", content: "1+1?", options: question.options, correct: "B", explanation: "Cộng lại", points: "", bankId: null }]);
  assert.equal(intoHomework(empty, { type: "text", text: "Ôn tập" }, "x")!.instructions, "Làm bài\n\nÔn tập");
  assert.equal(intoHomework(empty, { type: "answers", text: "x = 1" }, "x")!.instructions, "Làm bài");
  assert.ok(pieceText({ type: "question", question }).includes("Lời giải: Đáp án B."));
});

test("what is written again never carries the solution or the way of teaching", () => {
  assert.equal(rewriteSource({ type: "question", question }), "1+1?\nA. 1\nB. 2\nC. 3\nD. 4");
  assert.equal(rewriteSource({ type: "activity", name: "Mở bài", minutes: 10, content: "Nội dung", method: "Hỏi" }), "Nội dung");
  assert.deepEqual([rewriteSource({ type: "answers", text: "x = 1" }), rewriteSource({ type: "preparation", text: "Phiếu" })], [null, null]);
  assert.equal(rewriteSource({ type: "text", text: "Ôn tập" }), "Ôn tập");
});
