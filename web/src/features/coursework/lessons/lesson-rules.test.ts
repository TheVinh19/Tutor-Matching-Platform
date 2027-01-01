import assert from "node:assert/strict";
import { test } from "node:test";
import type { LessonPlan } from "@/types/api";
import { cleaned, leftOver, moved, newActivity, planError, planForm, timeText, totalMinutes } from "./lesson-rules.ts";

const plan: LessonPlan = { goals: [" Hiểu đạo hàm ", ""], preparation: "", activities: [{ ...newActivity("a"), name: "Ôn bài", minutes: 30 }, { ...newActivity("b"), name: "Luyện tập", minutes: 100 }], examples: "", practice: "", homeworkItemId: null, answers: "", privateNotes: "", attachments: [] };

test("a plan longer than the lesson is said, not refused", () => {
  assert.equal(totalMinutes(plan), 130);
  assert.deepEqual(timeText(130, 120), { text: "130/120 phút, dài hơn buổi học 10 phút", over: true });
  assert.equal(timeText(120, 120).over, false);
  assert.equal(planError(plan), "");
});

test("activities change places and stay inside the list", () => {
  assert.deepEqual(moved([1, 2, 3], 0, 2), [2, 3, 1]);
  assert.deepEqual(moved([1, 2, 3], 0, -1), [1, 2, 3]);
  assert.deepEqual(moved([1, 2, 3], 2, 3), [1, 2, 3]);
});

test("empty goals are not sent and an activity needs a name", () => {
  assert.deepEqual(cleaned(plan).goals, ["Hiểu đạo hàm"]);
  assert.equal(planError({ ...plan, activities: [...plan.activities, newActivity("c")] }), "Hoạt động 3 chưa có tên");
  assert.equal(planError({ ...plan, activities: [{ ...plan.activities[0], minutes: NaN }] }), "Số phút phải từ 0 đến 600");
});

test("a saved plan reads the same whatever order the database gives its fields in", () => {
  const turned = <T extends object>(o: T) => Object.fromEntries(Object.entries(o).reverse()) as T;
  const saved = turned({ ...plan, activities: plan.activities.map(turned) });
  assert.notEqual(JSON.stringify(saved), JSON.stringify(plan));
  assert.equal(JSON.stringify(planForm(saved)), JSON.stringify(plan));
});

test("what was not taught goes to the next lesson", () => {
  assert.deepEqual(leftOver(plan, ["a"]).map((a) => a.id), ["b"]);
});
