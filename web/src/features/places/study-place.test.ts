import test from "node:test";
import assert from "node:assert/strict";
import { forget } from "../../lib/keep.ts";
import { claimStudyPlace, setStudyPlace } from "./study-place.ts";

const store = new Map<string, string>();
Object.defineProperty(globalThis, "sessionStorage", { configurable: true, value: {
  get length() { return store.size; },
  key: (i: number) => [...store.keys()][i] ?? null,
  getItem: (k: string) => store.get(k) ?? null,
  setItem: (k: string, v: string) => void store.set(k, v),
  removeItem: (k: string) => void store.delete(k),
} });
Object.defineProperty(globalThis, "localStorage", { configurable: true, value: { length: 0 } });
const home = { lat: 21.03, lng: 105.79, line: "", detail: "", ward: "", province: "" };
const kept = () => JSON.parse(store.get("study-place") ?? "null");

test("a guest's place is theirs after signing in, nobody else gets it", () => {
  setStudyPlace(home);
  assert.deepEqual(kept(), { owner: null, place: home });
  claimStudyPlace("a");
  assert.deepEqual(kept(), { owner: "a", place: home });
  claimStudyPlace("a");
  assert.equal(kept().owner, "a");
  claimStudyPlace("b");
  assert.equal(kept(), null);
});
test("signed out in another tab: a guest here does not get the account's place", () => {
  claimStudyPlace("a");
  setStudyPlace(home);
  claimStudyPlace(null);
  assert.equal(kept(), null);
  setStudyPlace(home);
  claimStudyPlace(null);
  assert.deepEqual(kept(), { owner: null, place: home });
});
test("signing out removes it", () => {
  setStudyPlace(home);
  forget("b");
  assert.equal(kept(), null);
});
