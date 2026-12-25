import assert from "node:assert/strict";
import { test } from "node:test";
import { fromDraft, fromPlan, problem, toConfig } from "./wishes.ts";
import type { DraftConfig, Topic } from "@/types/api";

const EMPTY: DraftConfig = { questionCount: null, easy: null, medium: null, hard: null, topics: null, note: null };
const TOPICS = [{ id: "a" }, { id: "b" }] as Topic[];

test("a new draft starts with 20 questions and the usual mix, but without topics", () => {
  const wish = fromDraft({ config: EMPTY, durationMinutes: 45 }, TOPICS);
  assert.deepEqual(wish, { count: "20", minutes: "45", easy: "30", medium: "50", hard: "20", weights: {}, note: "" });
  assert.equal(problem(wish), "Chọn ít nhất một chủ đề.");
});

test("saved settings come back; a topic that is gone does not", () => {
  const config = { questionCount: 12, easy: 100, medium: 0, hard: 0, topics: [{ topicId: "b", weight: 3 }, { topicId: "gone", weight: 1 }], note: "Bài thực tế" };
  const wish = fromDraft({ config, durationMinutes: 30 }, TOPICS);
  assert.deepEqual(wish, { count: "12", minutes: "30", easy: "100", medium: "0", hard: "0", weights: { b: "3" }, note: "Bài thực tế" });
  assert.deepEqual(toConfig(wish), { ...config, topics: [{ topicId: "b", weight: 3 }] });
});

test("a sentence changes only what it says", () => {
  assert.deepEqual(fromPlan({ operationId: "o", simulated: false, basis: [], durationMinutes: null, config: { ...EMPTY, questionCount: 15, topics: [] } }), { count: "15" });
  assert.deepEqual(fromPlan({
    operationId: "o", simulated: false, basis: [], durationMinutes: 60, config: { questionCount: null, easy: 0, medium: 40, hard: 60, topics: [{ topicId: "a", weight: 2 }], note: "Có hình" },
  }), { minutes: "60", easy: "0", medium: "40", hard: "60", weights: { a: "2" }, note: "Có hình" });
});

test("the mix must add up", () => {
  const wish = { ...fromDraft({ config: EMPTY, durationMinutes: 45 }, TOPICS), weights: { a: "1" } };
  assert.equal(problem(wish), null);
  assert.equal(problem({ ...wish, hard: "10" }), "Dễ, trung bình và khó phải cộng lại bằng 100%, hiện là 90%.");
  assert.equal(toConfig({ ...wish, note: "  " }).note, null);
});
