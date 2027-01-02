import test from "node:test";
import assert from "node:assert/strict";
import { change, paired, patchOf, rebase, reopen, saved, sending, withEdit, type Edits } from "./edits.ts";
import { plainBody } from "./body.ts";
import type { DraftQuestion } from "@/types/api";

const BODY = plainBody(["1", "2", "3", "4"], null), A = { ...BODY, correct: "A" }, C = { ...BODY, correct: "C" };
const q = (id: string, version: number, extra: Partial<DraftQuestion> = {}): DraftQuestion => ({
  id, position: 1, type: "MULTIPLE_CHOICE", maxPoints: null, topicId: null, topic: null, difficulty: 2, content: "", body: BODY, options: ["1", "2", "3", "4"],
  correct: null, explanation: "", version, locked: false, reviewed: true, origin: "MANUAL", lastChangedBy: "TUTOR", sourceQuestionId: null, sectionId: null, stimulusId: null, pinned: false, problems: [], ...extra,
});

test("changes of one question pile up on the version they started from", () => {
  let edits: Edits = change({}, q("a", 3), { content: "Tính" });
  edits = change(edits, q("a", 3), { content: "Tính 1 + 1", body: A });
  assert.equal(withEdit(q("a", 3), edits.a).content, "Tính 1 + 1");
  assert.deepEqual(edits, { a: { version: 3, fields: { content: "Tính 1 + 1", body: A } } });
});

test("a field back at its saved value has nothing to save", () => {
  const edits = change({}, q("a", 3), { body: plainBody(["1", "2", "3", "5"], null), content: "x" });
  assert.deepEqual(change(edits, q("a", 3), { body: BODY, content: "" }), {});
});

test("what is typed while a save is on its way is saved next, on the new version", () => {
  const sent = { version: 3, fields: { content: "Tính 1", body: A } };
  const typed = change({ a: sent }, q("a", 3), { content: "Tính 1 + 1" });
  assert.deepEqual(saved(typed, sent, q("a", 4, { content: "Tính 1", body: A })), { a: { version: 4, fields: { content: "Tính 1 + 1" } } });
  assert.deepEqual(saved({ a: sent }, sent, q("a", 4, { content: "Tính 1", body: A })), {});
});

test("typed back to the saved value while another one is on its way still has to be saved", () => {
  const typed = change({}, q("a", 3, { content: "A" }), { content: "B" });
  const onTheWay = sending(typed, "a");
  const back = change(onTheWay, q("a", 3, { content: "A" }), { content: "A" });
  assert.equal(withEdit(q("a", 3, { content: "A" }), back.a).content, "A");
  const after = saved(back, onTheWay.a, q("a", 4, { content: "B" }));
  assert.deepEqual(after, { a: { version: 4, fields: { content: "A" } } });
  // The reply never came: whatever was sent before may be what the server has now.
  const again = change(sending(change(sending(back, "a"), q("a", 3, { content: "A" }), { body: C }), "a"), q("a", 3, { content: "A" }), { content: "A" });
  assert.deepEqual(again.a.fields, { content: "A", body: C });
  assert.deepEqual(rebase(again, [q("a", 5, { content: "A", body: C })]), {}); // the server was asked: nothing to save
  assert.deepEqual(reopen(JSON.parse(JSON.stringify(back)), [q("a", 4, { content: "B" })]).edits, { a: { version: 3, fields: { content: "A" } } });
});

test("a topic or points that were emptied are named, because null means not sent", () => {
  assert.deepEqual(patchOf({ version: 3, fields: { topicId: null, content: "x" } }), { version: 3, topicId: null, content: "x", clear: ["TOPIC"] });
  assert.deepEqual(patchOf({ version: 3, fields: { maxPoints: null } }), { version: 3, maxPoints: null, clear: ["POINTS"] });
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

test("the short fields beside the body follow it, and a new type never goes without its body", () => {
  const edits = change({}, q("a", 3), { body: A });
  assert.deepEqual([withEdit(q("a", 3), edits.a).correct, withEdit(q("a", 3), edits.a).options], ["A", ["1", "2", "3", "4"]]);
  assert.deepEqual(change({}, q("a", 3), { type: "MULTI_SELECT", body: BODY }).a.fields, { type: "MULTI_SELECT", body: BODY });
});

test("a new type taken back while it is being saved is sent back with its body", () => {
  const onTheWay = sending(change({}, q("a", 3), { type: "MULTI_SELECT", body: A }), "a");
  const back = change(onTheWay, q("a", 3), { type: "MULTIPLE_CHOICE", body: A });
  assert.deepEqual(saved(back, onTheWay.a, q("a", 4, { type: "MULTI_SELECT", body: A })).a.fields, { type: "MULTIPLE_CHOICE", body: A });
});

test("a change of the answers keeps the type it was made for, also against another type saved elsewhere", () => {
  assert.deepEqual(paired(q("a", 3), { body: A }), { type: "MULTIPLE_CHOICE", body: A });
  assert.deepEqual(paired(q("a", 3), { content: "x" }), { content: "x" });
  const mine = change({}, q("a", 3), paired(q("a", 3), { body: A })), theirs = q("a", 4, { type: "ESSAY", body: { ...BODY, options: [] } });
  assert.equal(withEdit(theirs, mine.a).type, "MULTIPLE_CHOICE");
  assert.deepEqual(change({}, theirs, mine.a.fields).a.fields, { type: "MULTIPLE_CHOICE", body: A });
});

test("edits kept by a page from before questions had a body go on", () => {
  const stored = { a: { version: 3, fields: { correct: "C" } }, b: { version: 3, fields: { options: ["1", "2", "3", "9"], content: "x" } } };
  assert.deepEqual(reopen(stored, [q("a", 3), q("b", 3)]).edits, { a: { version: 3, fields: { type: "MULTIPLE_CHOICE", body: C } }, b: { version: 3, fields: { type: "MULTIPLE_CHOICE", content: "x", body: plainBody(["1", "2", "3", "9"], null) } } });
});
