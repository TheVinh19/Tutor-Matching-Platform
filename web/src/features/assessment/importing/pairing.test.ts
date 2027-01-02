import { test } from "node:test";
import assert from "node:assert/strict";
import { paired, tally } from "./pairing.ts";

const keys = [{ question: "p1" }, { question: "p2" }, { question: null }];

test("a key goes to another question and its old owner lets go", () => {
  assert.deepEqual(paired(keys, 2, "p3"), { 0: "p1", 1: "p2", 2: "p3" });
  assert.deepEqual(paired(keys, 2, "p1"), { 1: "p2", 2: "p1" });
  assert.deepEqual(paired(keys, 0, "p2"), { 0: "p2" });
});

test("a key can be left without a question", () => {
  assert.deepEqual(paired(keys, 1, null), { 0: "p1" });
  assert.deepEqual(paired([{ question: null }], 0, null), {});
});

test("what is missing on either side", () => {
  assert.deepEqual(tally(keys, 4), { without: 2, unused: 1 });
  assert.deepEqual(tally([], 2), { without: 2, unused: 0 });
});
