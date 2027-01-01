import test from "node:test";
import assert from "node:assert/strict";
import { forget, keep, keepText, kept, keptText, searchKey, unsaved } from "./keep.ts";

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

test("what was typed in a search box is kept for its account and removed at sign-out", () => {
  const session = new Map<string, string>();
  Object.defineProperty(globalThis, "sessionStorage", { configurable: true, value: {
    get length() { return session.size; },
    key: (i: number) => [...session.keys()][i] ?? null,
    getItem: (k: string) => session.get(k) ?? null,
    setItem: (k: string, v: string) => void session.set(k, v),
    removeItem: (k: string) => void session.delete(k),
  } });
  keepText(searchKey("me", "courses"), "Bình");
  keepText(searchKey("other", "courses"), "An");
  assert.equal(keptText(searchKey("me", "courses")), "Bình");
  assert.equal(keptText(searchKey("me", "tickets")), "");
  assert.equal(unsaved("me"), false);
  forget("me");
  assert.deepEqual([...session.keys()], [searchKey("other", "courses")]);
});

test("a browser that stores nothing has nothing unsaved", () => {
  Object.defineProperty(globalThis, "localStorage", { get() { throw new Error("denied"); } });
  assert.equal(unsaved("me"), false);
  forget("me");
});
