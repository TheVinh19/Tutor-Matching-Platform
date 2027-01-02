import assert from "node:assert/strict";
import { test } from "node:test";
import { countWords, deadlineOf, dueTag, inOrder, isOpen } from "./homework-state.ts";
import type { LearnerHomeworkRow } from "@/types/api";

const NOW = Date.parse("2027-01-10T08:00:00Z");
const at = (hours: number) => new Date(NOW + hours * 3_600_000).toISOString();
const row = (id: string, patch: Partial<LearnerHomeworkRow> = {}) =>
  ({ id, right: "NORMAL", progress: "NOT_STARTED", dueAt: null, dueWaiting: false, redoDueAt: null, latestAt: null, openedAt: at(-50), ...patch }) as LearnerHomeworkRow;

test("what needs the learner most comes first", () => {
  const all = [row("done", { right: "NONE", progress: "DONE", latestAt: at(-1) }), row("none"), row("far", { dueAt: at(90) }), row("sent", { progress: "SUBMITTED", latestAt: at(-2), dueAt: at(1) }), row("soon", { dueAt: at(5) }),
    row("late", { dueAt: at(-3) }), row("redo", { right: "REDO", progress: "REDO", redoDueAt: at(60), dueAt: at(-90) }), row("lost", { right: "NONE", dueAt: at(-3) }), row("near", { dueAt: at(30) })];
  assert.deepEqual(inOrder(all, NOW).map((h) => h.id), ["redo", "late", "soon", "near", "far", "none", "sent", "done", "lost"]);
});

test("the tag is about the deadline that counts", () => {
  assert.equal(dueTag(row("a"), NOW), null);
  assert.equal(dueTag(row("a", { dueAt: at(25) }), NOW), null);
  assert.deepEqual(dueTag(row("a", { dueAt: at(24) }), NOW), ["Sắp hết hạn", "warning"]);
  assert.deepEqual(dueTag(row("a", { dueAt: at(-1) }), NOW), ["Quá hạn", "destructive"]);
  assert.equal(dueTag(row("a", { dueAt: at(-1), progress: "SUBMITTED" }), NOW), null);
  assert.equal(dueTag(row("a", { dueAt: at(-1), dueWaiting: true }), NOW), null);
  assert.equal(deadlineOf(row("a", { right: "REDO", progress: "REDO", dueAt: at(-9), redoDueAt: at(9) })), at(9));
  assert.equal(isOpen(row("a", { progress: "GRADED" })), false);
});

test("words are counted between spaces", () => assert.deepEqual(["", "  ", "Xin chào", " một\n hai  ba "].map(countWords), [0, 0, 2, 3]));
