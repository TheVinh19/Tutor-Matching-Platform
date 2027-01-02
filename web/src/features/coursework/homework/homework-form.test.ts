import assert from "node:assert/strict";
import { test } from "node:test";
import { contentBody, contentError, contentForm, dueBody, dueError, EMPTY_HOMEWORK, NEW_SETTINGS, settingsBody, type ContentForm, type QuestionForm } from "./homework-form.ts";

const empty = contentForm(EMPTY_HOMEWORK, []);
const essay: QuestionForm = { id: "a", type: "OPEN", content: "Viết", options: [], correct: null, explanation: "", points: "7,5", bankId: null };
const choice: QuestionForm = { id: "b", type: "MULTIPLE_CHOICE", content: "Chọn", options: ["1", "2"], correct: "B", explanation: "", points: "2,5", bankId: null };
const each = (...questions: QuestionForm[]): ContentForm => ({ ...empty, grading: "PER_QUESTION", questions });

test("what keeps homework from being given", () => {
  assert.equal(contentError(empty), "Viết hướng dẫn, thêm câu hỏi hoặc đính kèm đề");
  assert.equal(contentError({ ...empty, instructions: "Làm bài" }), "");
  assert.equal(contentError(each(essay, choice)), "");
  assert.equal(contentError(each(essay, { ...choice, points: "2" })), "Tổng điểm các câu là 9,5, chưa bằng thang điểm 10");
  assert.equal(contentError(each(essay, { ...choice, points: "" })), "Câu 2 chưa có điểm");
  assert.equal(contentError(each(essay, { ...choice, options: ["1", " "] })), "Câu 2 còn lựa chọn bỏ trống");
  assert.equal(contentError(each(essay, { ...choice, correct: "C" })), "Câu 2 chưa chọn đáp án đúng");
  assert.equal(contentError({ ...empty, instructions: "x", maxPoints: "0" }), "Thang điểm phải từ 1 tới 100");
  assert.equal(contentError({ ...each(), mode: "CONFIRM", instructions: "Đọc trang 5" }), "");
});

test("only what fits the way of answering and marking is sent", () => {
  const confirm = contentBody({ ...each(essay), mode: "CONFIRM" });
  assert.deepEqual([confirm.questions, confirm.grading, confirm.maxPoints], [[], "COMMENT", null]);
  const whole = contentBody({ ...each(essay), grading: "OVERALL" });
  assert.deepEqual([whole.questions[0].points, whole.maxPoints], [null, 10]);
  assert.equal(contentBody(each(essay)).questions[0].points, 7.5);
});

test("a file that is gone keeps its place", () => {
  const f = contentForm({ ...EMPTY_HOMEWORK, files: [{ fileId: "x", note: "trang 1" }] }, []);
  assert.equal(f.files[0].purged, true);
  assert.deepEqual(contentBody(f).files, [{ fileId: "x", note: "trang 1" }]);
});

test("deadlines", () => {
  const now = Date.parse("2027-01-10T08:00:00+07:00");
  const at = { ...NEW_SETTINGS, mode: "FIXED" as const, at: "2027-01-11T08:00" };
  assert.equal(dueError({ ...at, at: "" }, now), "Chọn ngày giờ hạn nộp");
  assert.equal(dueError({ ...at, at: "2027-01-10T07:59" }, now), "Hạn nộp phải ở tương lai");
  assert.equal(dueError({ ...at, late: true, lateUntil: "2027-01-11T08:00" }, now), "Hạn cuối nhận bài muộn phải sau hạn nộp");
  assert.equal(dueError({ ...at, late: true }, now), "");
  assert.deepEqual(dueBody({ ...at, late: true }), { mode: "FIXED", at: "2027-01-11T08:00:00+07:00", sessionId: undefined, late: "ACCEPT", lateUntil: undefined });
  assert.equal(settingsBody({ ...at, mode: "NONE", solution: "AFTER_DUE" }).solution, "WITH_RESULT");
});
