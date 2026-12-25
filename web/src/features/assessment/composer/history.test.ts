import test from "node:test";
import assert from "node:assert/strict";
import { completeOrder, EMPTY_HISTORY, moved, push, remap, takeRedo, takeUndo, type Step } from "./history.ts";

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

test("a question moves to the position asked for", () => {
  assert.deepEqual(moved(["a", "b", "c", "d"], "a", 3), ["b", "c", "a", "d"]);
  assert.deepEqual(moved(["a", "b", "c", "d"], "d", 1), ["d", "a", "b", "c"]);
});
