import test, { beforeEach } from "node:test";
import assert from "node:assert/strict";
import { backToList, keepReturn, takeReturn } from "./list-return.ts";

const store = new Map<string, string>();
beforeEach(() => {
  store.clear();
  globalThis.sessionStorage = { getItem: (k: string) => store.get(k) ?? null, setItem: (k: string, v: string) => void store.set(k, v), removeItem: (k: string) => void store.delete(k) } as unknown as Storage;
});

test("the link back keeps the filters, for the tutor it was opened from only", () => {
  keepReturn({ query: "?subjects=TOAN&page=2", tutorId: "a", part: "list" });
  assert.equal(backToList("a"), "/tutors?subjects=TOAN&page=2");
  assert.equal(backToList("b"), "/tutors");
  keepReturn(null);
  assert.equal(backToList("a"), "/tutors");
});
test("the card is found once, in the same list and the same part", () => {
  keepReturn({ query: "?subjects=TOAN", tutorId: "a", part: "match" });
  assert.equal(takeReturn("", "match"), null);
  assert.equal(takeReturn("?subjects=TOAN", "list"), null);
  assert.equal(takeReturn("?subjects=TOAN", "match"), "match-a");
  assert.equal(takeReturn("?subjects=TOAN", "match"), null);
});
test("something else under the key counts as nothing", () => {
  for (const text of ["{", "{}", "[1]", '{"query":1,"tutorId":"a","part":"list"}']) {
    store.set("tutor-list", text);
    assert.equal(backToList("a"), "/tutors");
    assert.equal(takeReturn("", "list"), null);
  }
});
test("a browser that stores nothing still has a way back", () => {
  globalThis.sessionStorage = undefined as unknown as Storage;
  keepReturn({ query: "", tutorId: "a", part: "list" });
  assert.equal(backToList("a"), "/tutors");
});
