import assert from "node:assert/strict";
import { test } from "node:test";
import { mergedPages, samePages } from "./work-files.ts";
import type { UsedFile } from "@/types/api";

const page = (id: string, note = ""): UsedFile => ({ id, name: `${id}.jpg`, mime: "image/jpeg", size: 1, note, purged: false });
const [a, b, c] = ["a", "b", "c"].map((id) => page(id));
const ids = (list: UsedFile[]) => list.map((f) => f.id);

test("pages two devices add are all kept", () => {
  assert.deepEqual(ids(mergedPages([], [a], [b])), ["b", "a"]);
  assert.deepEqual(ids(mergedPages([a], [a, b], [a, c])), ["a", "c", "b"]);
});

test("a page taken away on one device does not come back", () => {
  assert.deepEqual(ids(mergedPages([a, b], [b], [a, b, c])), ["b", "c"]);
  assert.deepEqual(ids(mergedPages([a, b], [a, b, c], [b])), ["b", "c"]);
});

test("my own note stays, a note from there comes", () => {
  assert.deepEqual(mergedPages([a, b], [page("a", "trang 1"), b], [a, page("b", "trang 2")]).map((f) => f.note), ["trang 1", "trang 2"]);
  assert.equal(samePages([a], [page("a", " ")]), true);
  assert.equal(samePages([a, b], [b, a]), false);
});
