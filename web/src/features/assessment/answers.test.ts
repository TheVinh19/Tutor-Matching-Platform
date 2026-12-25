import assert from "node:assert/strict";
import { test } from "node:test";
import { choose, chosen, openSheet, received, sending, unsentAnswers, type Sheet } from "./answers.ts";

const items = (...rows: [number, "A" | "B" | "C" | "D" | null, number][]) => rows.map(([position, chosen, version]) => ({ position, chosen, version }));
const blank = () => openSheet(items([1, null, 0], [2, null, 0]), null);
/** Sends what is waiting; nothing comes back yet. */
const send = (sheet: Sheet) => {
  const batch = unsentAnswers(sheet);
  return { batch, sheet: sending(sheet, batch) };
};

test("a choice waits until the server has it", () => {
  const one = send(choose(blank(), 1, "B"));
  assert.deepEqual(one.batch, [{ position: 1, choice: "B", version: 0 }]);
  const saved = received(one.sheet, one.batch, { saved: [{ position: 1, version: 1 }], conflicts: [] });
  assert.deepEqual(unsentAnswers(saved), []);
  assert.equal(chosen(saved, 1), "B");
  assert.deepEqual(unsentAnswers(choose(saved, 1, "B")), []);
  assert.deepEqual(unsentAnswers(choose(saved, 1, "C")), [{ position: 1, choice: "C", version: 1 }]);
});

test("a choice made while the last one was on its way goes next, on the new version", () => {
  const first = send(choose(blank(), 1, "B"));
  const changed = choose(first.sheet, 1, "D");
  const after = received(changed, first.batch, { saved: [{ position: 1, version: 1 }], conflicts: [] });
  assert.equal(chosen(after, 1), "D");
  assert.deepEqual(unsentAnswers(after), [{ position: 1, choice: "D", version: 1 }]);
});

test("the same question answered on another device waits for the learner to choose", () => {
  const mine = send(choose(choose(blank(), 1, "B"), 2, "A"));
  const after = received(mine.sheet, mine.batch, { saved: [{ position: 2, version: 1 }], conflicts: [{ position: 1, choice: "C", version: 1 }] });
  assert.deepEqual(after.conflicts, { 1: { choice: "C", version: 1 } });
  assert.equal(chosen(after, 1), "B");
  assert.deepEqual(unsentAnswers(after), []);

  const keepMine = choose(after, 1, "B");
  assert.deepEqual(keepMine.conflicts, {});
  assert.deepEqual(unsentAnswers(keepMine), [{ position: 1, choice: "B", version: 1 }]);
  const takeTheirs = choose(after, 1, "C");
  assert.deepEqual(takeTheirs.conflicts, {});
  assert.deepEqual(unsentAnswers(takeTheirs), []);
  assert.equal(chosen(takeTheirs, 1), "C");
});

test("my own answer whose reply was lost is not another device", () => {
  const lost = send(choose(blank(), 1, "B")); // saved by the server, the reply never came
  const next = send(choose(lost.sheet, 1, "D"));
  const after = received(next.sheet, next.batch, { saved: [], conflicts: [{ position: 1, choice: "B", version: 1 }] });
  assert.deepEqual(after.conflicts, {});
  assert.deepEqual(unsentAnswers(after), [{ position: 1, choice: "D", version: 1 }]);
});

test("going back to the saved answer is sent when another one may have arrived", () => {
  const sheet = openSheet(items([1, "A", 3]), null);
  const lost = send(choose(sheet, 1, "B"));
  assert.deepEqual(unsentAnswers(choose(lost.sheet, 1, "A")), [{ position: 1, choice: "A", version: 3 }]);
});

test("answers kept in the browser go on after a reload", () => {
  const offline = choose(choose(choose(blank(), 1, "B"), 2, "A"), 2, "D");
  const kept: unknown = JSON.parse(JSON.stringify(offline.unsent));
  assert.deepEqual(unsentAnswers(openSheet(items([1, null, 0], [2, null, 0]), kept)), unsentAnswers(offline));
  const arrived = openSheet(items([1, "B", 1], [2, null, 0]), kept);
  assert.deepEqual(unsentAnswers(arrived), [{ position: 2, choice: "D", version: 0 }]);
  assert.deepEqual(arrived.conflicts, {});
  const elsewhere = openSheet(items([1, "C", 1], [2, null, 0]), kept);
  assert.deepEqual(elsewhere.conflicts, { 1: { choice: "C", version: 1 } });
  assert.equal(chosen(elsewhere, 1), "B");
});

test("a broken copy in the browser is ignored", () => {
  for (const kept of [null, 5, "x", [], { 9: { choice: "A", version: 0, sent: [] } }, { 1: null }, { 1: { choice: "Z", version: 0, sent: [] } }, { 1: { choice: "A" } }]) {
    assert.deepEqual(unsentAnswers(openSheet(items([1, null, 0]), kept)), []);
  }
});
