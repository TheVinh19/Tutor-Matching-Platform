import test from "node:test";
import assert from "node:assert/strict";
import { change, rebase, reopen, saved, withEdit, type Edits } from "./edits.ts";
import type { DraftQuestion } from "@/types/api";

const q = (id: string, version: number, extra: Partial<DraftQuestion> = {}): DraftQuestion => ({
  id, position: 1, type: "MULTIPLE_CHOICE", maxPoints: null, topicId: null, topic: null, difficulty: 2, content: "", options: ["1", "2", "3", "4"],
  correct: null, explanation: "", version, locked: false, reviewed: true, origin: "MANUAL", lastChangedBy: "TUTOR", sourceQuestionId: null, ...extra,
});

test("changes of one question pile up on the version they started from", () => {
  let edits: Edits = change({}, q("a", 3), { content: "Tính" });
  edits = change(edits, q("a", 3), { content: "Tính 1 + 1", correct: "A" });
  assert.equal(withEdit(q("a", 3), edits.a).content, "Tính 1 + 1");
  assert.deepEqual(edits, { a: { version: 3, fields: { content: "Tính 1 + 1", correct: "A" } } });
});

test("a field back at its saved value has nothing to save", () => {
  const edits = change({}, q("a", 3), { options: ["1", "2", "3", "5"], content: "x" });
  assert.deepEqual(change(edits, q("a", 3), { options: ["1", "2", "3", "4"], content: "" }), {});
});

test("what is typed while a save is on its way is saved next, on the new version", () => {
  const sent = { version: 3, fields: { content: "Tính 1", correct: "A" as const } };
  const typed = change({ a: sent }, q("a", 3), { content: "Tính 1 + 1" });
  assert.deepEqual(saved(typed, sent, q("a", 4, { content: "Tính 1", correct: "A" })), { a: { version: 4, fields: { content: "Tính 1 + 1" } } });
  assert.deepEqual(saved({ a: sent }, sent, q("a", 4, { content: "Tính 1", correct: "A" })), {});
});

test("my own bulk change moves what I am typing to the new version instead of making a conflict", () => {
  const edits = { a: { version: 3, fields: { content: "đang gõ" } }, gone: { version: 2, fields: { content: "x" } } };
  assert.deepEqual(rebase(edits, [q("a", 5, { topicId: "t" })]), { a: { version: 5, fields: { content: "đang gõ" } } });
});

test("changes kept over a page reload go on, or wait for a choice when the question changed elsewhere", () => {
  const stored = {
    same: { version: 3, fields: { content: "chưa gửi" } }, done: { version: 3, fields: { content: "đã lưu" } },
    other: { version: 1, fields: { content: "của tôi" } }, gone: { version: 1, fields: { content: "x" } }, broken: 5,
  };
  const now = [q("same", 3), q("done", 4, { content: "đã lưu" }), q("other", 2, { content: "của tab kia" })];
  const { edits, conflicts } = reopen(stored, now);
  assert.deepEqual(edits, { same: { version: 3, fields: { content: "chưa gửi" } }, other: { version: 1, fields: { content: "của tôi" } } });
  assert.deepEqual(conflicts, { other: now[2] });
});
