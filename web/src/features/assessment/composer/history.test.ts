import test from "node:test";
import assert from "node:assert/strict";
import { changeOf, completeOrder, EMPTY_HISTORY, named, push, remap, takeRedo, takeUndo, type Step } from "./history.ts";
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

test("a step that grows by more fields takes back and does again all of them", () => {
  const plain = { format: "PLAIN" as const }, rich = { format: "RICH" as const };
  const bold: Step = { key: "content:a", at: 500, undo: { type: "edit", changes: [{ id: "a", fields: { content: "T", explanation: "*", body: plain as never } }] }, redo: { type: "edit", changes: [{ id: "a", fields: { content: "**T**", explanation: "\\*", body: rich as never } }] } };
  const h = push(push(push(EMPTY_HISTORY, edit("a", "", "T", 0)), bold), edit("a", "**T**", "**T**i", 900));
  assert.equal(h.past.length, 1);
  assert.deepEqual(h.past[0].undo, { type: "edit", changes: [{ id: "a", fields: { content: "", explanation: "*", body: plain } }] });
  assert.deepEqual(h.past[0].redo, { type: "edit", changes: [{ id: "a", fields: { content: "**T**i", explanation: "\\*", body: rich } }] });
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
  const places = (ids: string) => [...ids].map((id) => ({ id, sectionId: "P", stimulusId: null }));
  assert.deepEqual(completeOrder(places("cab"), places("abdc")), places("cabd"));
  assert.deepEqual(completeOrder(places("cxa"), places("ac")), places("ca"));
});

const text = { type: "MULTIPLE_CHOICE" as const, maxPoints: null, topicId: "t1", difficulty: 1, content: "Cũ", body: plainBody(["1", "2", "3", "4"], "A"), explanation: "" };
const question = (id: string, more: Partial<DraftQuestion> = {}): DraftQuestion => ({
  id, position: 1, topic: "T", options: text.body.options.map((o) => o.text), correct: "A", ...text, version: 1, locked: false, reviewed: true, origin: "MANUAL", lastChangedBy: "TUTOR",
  sourceQuestionId: null, sectionId: null, stimulusId: null, pinned: false, problems: [], ...more,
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

test("the one section of an undivided draft gets an id, and its texts stay with it", () => {
  const section = { title: "", instructions: "", points: 10, shuffle: true }, text = { id: "T", format: "PLAIN" as const, content: "x" };
  assert.deepEqual(named({ sections: [{ ...section, id: null }], stimuli: [{ ...text, sectionId: null }] }, () => "P"), { sections: [{ ...section, id: "P" }], stimuli: [{ ...text, sectionId: "P" }] });
  const layout = { sections: [{ ...section, id: "P" }, { ...section, id: "Q" }], stimuli: [{ ...text, sectionId: "Q" }] };
  assert.deepEqual(named(layout), layout);
});

test("places in a layout step follow a question that came back with a new id", () => {
  const places = [{ id: "a", sectionId: "P", stimulusId: null }], layout = { sections: [], stimuli: [] };
  const h = remap({ past: [{ at: 0, undo: { type: "layout", layout, places }, redo: { type: "order", places } }], future: [] }, "a", "a2");
  assert.deepEqual([h.past[0].undo, h.past[0].redo], [{ type: "layout", layout, places: [{ ...places[0], id: "a2" }] }, { type: "order", places: [{ ...places[0], id: "a2" }] }]);
});
