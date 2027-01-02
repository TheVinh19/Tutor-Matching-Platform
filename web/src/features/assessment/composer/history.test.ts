import test from "node:test";
import assert from "node:assert/strict";
import { changeOf, completeOrder, EMPTY_HISTORY, moved, push, remap, takeRedo, takeUndo, type Step } from "./history.ts";
import { plainBody } from "./body.ts";
import type { DraftQuestion } from "@/types/api";

const edit = (id: string, before: string, after: string, at = 0): Step =>
  ({ key: `content:${id}`, at, undo: { type: "edit", changes: [{ id, fields: { content: before } }] }, redo: { type: "edit", changes: [{ id, fields: { content: after } }] } });

test("undo and redo walk the same steps; a new change drops what could be redone", () => {
  let h = push(push(EMPTY_HISTORY, edit("a", "", "x")), { ...edit("b", "", "y"), at: 5000 });
  const [step, after] = takeUndo(h)!;
  assert.deepEqual(step.undo, { type: "edit", changes: [{ id: "b", fields: { content: "" } }] });
  assert.equal(takeRedo(after)![0], step);
  h = push(after, edit("c", "", "z", 9000));
  assert.equal(takeRedo(h), null);
  assert.deepEqual(h.past.map((s) => s.key), ["content:a", "content:c"]);
});

test("typing in one field without a pause is one step", () => {
  let h = push(EMPTY_HISTORY, edit("a", "", "T", 0));
  h = push(h, edit("a", "T", "Tí", 600));
  h = push(h, edit("a", "Tí", "Tính", 1200));
  assert.equal(h.past.length, 1);
  assert.deepEqual(h.past[0].undo, { type: "edit", changes: [{ id: "a", fields: { content: "" } }] });
  assert.deepEqual(h.past[0].redo, { type: "edit", changes: [{ id: "a", fields: { content: "Tính" } }] });
  h = push(h, edit("a", "Tính", "Tính ", 9000)); // after a pause
  assert.equal(h.past.length, 2);
});

test("only the last 50 steps are kept", () => {
  let h = EMPTY_HISTORY;
  for (let i = 0; i < 60; i++) h = push(h, { ...edit(`q${i}`, "", "x"), at: i * 10_000 });
  assert.equal(h.past.length, 50);
  assert.equal(h.past[0].key, "content:q10");
});

test("a question that came back with a new id is followed by the other steps", () => {
  const removed: Step = { at: 0, undo: { type: "add", questions: [] }, redo: { type: "delete", ids: ["a"] } };
  const h = remap({ past: [edit("a", "", "x")], future: [removed] }, "a", "a2");
  assert.deepEqual(h.past[0].undo, { type: "edit", changes: [{ id: "a2", fields: { content: "" } }] });
  assert.deepEqual(h.future[0].redo, { type: "delete", ids: ["a2"] });
});

test("an old order still works after questions were added or removed", () => {
  assert.deepEqual(completeOrder(["c", "a", "b"], ["a", "b", "d", "c"]), ["c", "a", "b", "d"]);
  assert.deepEqual(completeOrder(["c", "gone", "a"], ["a", "c"]), ["c", "a"]);
});

const text = { type: "MULTIPLE_CHOICE" as const, maxPoints: null, topicId: "t1", difficulty: 1, content: "Cũ", body: plainBody(["1", "2", "3", "4"], "A"), explanation: "" };
const question = (id: string, more: Partial<DraftQuestion> = {}): DraftQuestion => ({
  id, position: 1, topic: "T", options: text.body.options.map((o) => o.text), correct: "A", ...text, version: 1, locked: false, reviewed: true, origin: "MANUAL", lastChangedBy: "TUTOR",
  sourceQuestionId: null, sectionId: null, stimulusId: null, pinned: false, ...more,
});

test("what AI rewrote is one step that gives back the old text, and whether it had been read", () => {
  const before = [question("a"), question("b", { reviewed: false }), question("c"), question("d")];
  const after = [
    { ...before[0], content: "Mới", topicId: "t2", reviewed: false, version: 2, lastChangedBy: "AI" as const },
    { ...before[1], explanation: "Giải", reviewed: true, version: 2, lastChangedBy: "AI" as const },
    { ...before[2], content: "Sửa ở tab khác", version: 2 },
    before[3],
  ];
  assert.deepEqual(changeOf(before, after), {
    undo: { type: "edit", changes: [{ id: "a", fields: { ...text, reviewed: true } }, { id: "b", fields: { ...text, reviewed: false } }] },
    redo: { type: "edit", changes: [{ id: "a", fields: { ...text, content: "Mới", topicId: "t2", reviewed: false } }, { id: "b", fields: { ...text, explanation: "Giải", reviewed: true } }] },
  });
});

test("questions that were added are taken away again; without a change there is no step", () => {
  const [a, b] = [question("a"), question("b", { position: 2 })];
  assert.deepEqual(changeOf([a], [a, b]), { undo: { type: "delete", ids: ["b"] }, redo: { type: "add", questions: [{ question: b, position: 2 }] } });
  assert.equal(changeOf([a, b], [a, b]), null);
});

test("a question moves to the position asked for", () => {
  assert.deepEqual(moved(["a", "b", "c", "d"], "a", 3), ["b", "c", "a", "d"]);
  assert.deepEqual(moved(["a", "b", "c", "d"], "d", 1), ["d", "a", "b", "c"]);
});
