import test from "node:test";
import assert from "node:assert/strict";
import { forget, keep, kept, unsaved } from "./keep.ts";

const store = new Map<string, string>();
Object.defineProperty(globalThis, "localStorage", { configurable: true, value: {
  get length() { return store.size; },
  key: (i: number) => [...store.keys()][i] ?? null,
  getItem: (k: string) => store.get(k) ?? null,
  setItem: (k: string, v: string) => void store.set(k, v),
  removeItem: (k: string) => void store.delete(k),
} });

test("signing out finds and removes the unsaved work of this account only", () => {
  keep("draft-edits:me:1", { a: 1 });
  keep("draft-edits:me:2", { a: 1 });
  keep("exam:me:3", { 1: "A" });
  keep("exam:someone:4", { 1: "B" });
  keep("theme:me:5", { dark: true });
  assert.equal(unsaved("me"), true);
  forget("me");
  assert.equal(unsaved("me"), false);
  assert.deepEqual([...store.keys()], ["exam:someone:4", "theme:me:5"]);
  assert.deepEqual(kept("exam:someone:4"), { 1: "B" });
  assert.equal(unsaved("some"), false);
});

test("a browser that stores nothing has nothing unsaved", () => {
  Object.defineProperty(globalThis, "localStorage", { get() { throw new Error("denied"); } });
  assert.equal(unsaved("me"), false);
  forget("me");
});
