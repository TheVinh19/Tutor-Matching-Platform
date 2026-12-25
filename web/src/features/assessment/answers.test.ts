import assert from "node:assert/strict";
import { test } from "node:test";
import { choose, chosen, lastAnswers, openSheet, received, sending, unsentAnswers, wire, type Sheet } from "./answers.ts";

const items = (...rows: [number, "A" | "B" | "C" | "D" | null, number, string?][]) =>
  rows.map(([position, chosen, version, answerId = "theirs"]) => ({ position, type: "MULTIPLE_CHOICE" as const, chosen, text: null, version, answerId }));
const blank = () => openSheet(items([1, null, 0], [2, null, 0]), null);
/** What goes out, without the ids. */
const waiting = (sheet: Sheet) => unsentAnswers(sheet).map(({ position, choice, version }) => ({ position, choice, version }));
/** Sends what is waiting; nothing comes back yet. */
const send = (sheet: Sheet) => {
  const batch = unsentAnswers(sheet);
  return { batch, sheet: sending(sheet, batch) };
};

test("a choice waits until the server has it", () => {
  const one = send(choose(blank(), 1, "B"));
  assert.deepEqual(waiting(choose(blank(), 1, "B")), [{ position: 1, choice: "B", version: 0 }]);
  const saved = received(one.sheet, one.batch, { saved: [{ position: 1, version: 1 }], conflicts: [] });
  assert.deepEqual(unsentAnswers(saved), []);
  assert.equal(chosen(saved, 1), "B");
  assert.deepEqual(unsentAnswers(choose(saved, 1, "B")), []);
  assert.deepEqual(waiting(choose(saved, 1, "C")), [{ position: 1, choice: "C", version: 1 }]);
});

test("a choice made while the last one was on its way goes next, on the new version", () => {
  const first = send(choose(blank(), 1, "B"));
  const changed = choose(first.sheet, 1, "D");
  const after = received(changed, first.batch, { saved: [{ position: 1, version: 1 }], conflicts: [] });
  assert.equal(chosen(after, 1), "D");
  assert.deepEqual(waiting(after), [{ position: 1, choice: "D", version: 1 }]);
});

test("the same question answered on another device waits for the learner to choose", () => {
  const mine = send(choose(choose(blank(), 1, "B"), 2, "A"));
  const after = received(mine.sheet, mine.batch, { saved: [{ position: 2, version: 1 }], conflicts: [{ position: 1, choice: "C", version: 1, answerId: "theirs" }] });
  assert.deepEqual(after.conflicts, { 1: { choice: "C", version: 1 } });
  assert.equal(chosen(after, 1), "B");
  assert.deepEqual(unsentAnswers(after), []);

  const keepMine = choose(after, 1, "B");
  assert.deepEqual(keepMine.conflicts, {});
  assert.deepEqual(waiting(keepMine), [{ position: 1, choice: "B", version: 1 }]);
  const takeTheirs = choose(after, 1, "C");
  assert.deepEqual(takeTheirs.conflicts, {});
  assert.deepEqual(unsentAnswers(takeTheirs), []);
  assert.equal(chosen(takeTheirs, 1), "C");
});

test("my own answer whose reply was lost is not another device", () => {
  const lost = send(choose(blank(), 1, "B")); // saved by the server, the reply never came
  const next = send(choose(lost.sheet, 1, "D"));
  const after = received(next.sheet, next.batch, { saved: [], conflicts: [{ position: 1, choice: "B", version: 1, answerId: lost.batch[0].answerId }] });
  assert.deepEqual(after.conflicts, {});
  assert.deepEqual(waiting(after), [{ position: 1, choice: "D", version: 1 }]);
});

test("another device that chose the letter I had sent is still another device", () => {
  const lost = send(choose(blank(), 1, "B")); // never arrived
  const next = send(choose(lost.sheet, 1, "D"));
  for (const answerId of ["theirs", null]) {
    const after = received(next.sheet, next.batch, { saved: [], conflicts: [{ position: 1, choice: "B", version: 1, answerId }] });
    assert.deepEqual(after.conflicts, { 1: { choice: "B", version: 1 } });
    assert.deepEqual(unsentAnswers(after), []);
  }
});

test("going back to the saved answer is sent when another one may have arrived", () => {
  const sheet = openSheet(items([1, "A", 3]), null);
  const lost = send(choose(sheet, 1, "B"));
  const back = choose(lost.sheet, 1, "A");
  assert.deepEqual(waiting(back), [{ position: 1, choice: "A", version: 3 }]);
  // Also after a reload: the other one may arrive later still, and only a new version keeps it out.
  assert.deepEqual(unsentAnswers(openSheet(items([1, "A", 3]), JSON.parse(JSON.stringify(back.unsent)))), unsentAnswers(back));
});

test("every choice has an id of its own, and keeps it when it is sent again or picked twice", () => {
  const first = send(choose(blank(), 1, "B"));
  assert.deepEqual(unsentAnswers(first.sheet), first.batch);
  assert.deepEqual(unsentAnswers(choose(first.sheet, 1, "B")), first.batch);
  const again = choose(choose(first.sheet, 1, "C"), 1, "B");
  assert.notEqual(unsentAnswers(again)[0].answerId, first.batch[0].answerId);
});

test("answers kept in the browser go on after a reload", () => {
  const offline = choose(choose(choose(blank(), 1, "B"), 2, "A"), 2, "D");
  const kept: unknown = JSON.parse(JSON.stringify(offline.unsent));
  assert.deepEqual(unsentAnswers(openSheet(items([1, null, 0], [2, null, 0]), kept)), unsentAnswers(offline));
  const arrived = openSheet(items([1, "B", 1], [2, null, 0]), kept);
  assert.deepEqual(waiting(arrived), [{ position: 2, choice: "D", version: 0 }]);
  assert.deepEqual(arrived.conflicts, {});
  const elsewhere = openSheet(items([1, "C", 1], [2, null, 0]), kept);
  assert.deepEqual(elsewhere.conflicts, { 1: { choice: "C", version: 1 } });
  assert.equal(chosen(elsewhere, 1), "B");
});

test("a broken copy in the browser is ignored", () => {
  for (const kept of [null, 5, "x", [], { 9: { choice: "A", version: 0, answerId: "x", sent: [] } }, { 1: null }, { 1: { choice: "Z", version: 0, answerId: "x", sent: [] } },
    { 1: { choice: "A" } }, { 1: { choice: "A", version: 0, sent: [] } }, { 1: { choice: "A", version: 0, answerId: "x", sent: [null] } }]) {
    assert.deepEqual(unsentAnswers(openSheet(items([1, null, 0]), kept)), []);
  }
});

test("the submission names what went out without a reply, also after a reload", () => {
  let sheet = blank();
  const ids: string[] = [];
  for (const choice of ["A", "A", "B", null] as const) { // offline: the same answer goes out again and again
    const out = send(choose(sheet, 1, choice));
    sheet = out.sheet;
    ids.push(out.batch[0].answerId);
  }
  assert.equal(new Set(ids).size, 3);
  sheet = choose(sheet, 1, "D");
  const last = [{ ...unsentAnswers(sheet)[0], choice: "D", sent: [...new Set(ids)] }];
  assert.deepEqual(lastAnswers(sheet), last);
  assert.deepEqual(lastAnswers(openSheet(items([1, null, 0], [2, null, 0]), JSON.parse(JSON.stringify(sheet.unsent)))), last);
  assert.deepEqual(waiting(sheet), [{ position: 1, choice: "D", version: 0 }]);
  assert.deepEqual(lastAnswers(choose(blank(), 2, "C"))[0].sent, []);
});

test("an essay goes out as text, comes back as text and is kept like a choice", () => {
  const list = [{ position: 1, type: "ESSAY" as const, chosen: null, text: "Bản cũ", version: 2, answerId: "theirs" }, ...items([2, null, 0])];
  const sheet = choose(choose(openSheet(list, null), 1, "Bản mới"), 2, "C");
  assert.equal(chosen(openSheet(list, null), 1), "Bản cũ");
  assert.deepEqual(wire(list).out(unsentAnswers(sheet)).map(({ answerId, ...rest }) => (void answerId, rest)),
    [{ position: 1, version: 2, text: "Bản mới" }, { position: 2, version: 0, choice: "C" }]);
  const reply = wire(list).in({ saved: [], conflicts: [{ position: 1, choice: null, text: "Máy khác", version: 3, answerId: "x" }, { position: 2, choice: "D", text: null, version: 1, answerId: "y" }] });
  const { batch, sheet: sent } = send(sheet);
  assert.deepEqual(received(sent, batch, reply).conflicts, { 1: { choice: "Máy khác", version: 3 }, 2: { choice: "D", version: 1 } });
  assert.equal(chosen(openSheet(list, sheet.unsent), 1), "Bản mới"); // after a reload
  assert.equal(chosen(openSheet(items([1, null, 0]), { 1: { choice: "Bản mới", version: 0, answerId: "a", sent: [] } }), 1), null);
});
