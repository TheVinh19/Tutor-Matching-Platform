import assert from "node:assert/strict";
import { test } from "node:test";
import type { LibraryFolder } from "@/types/api";
import { folderTree, pathOf } from "./folders.ts";

const folder = (id: string, parentId: string | null): LibraryFolder => ({ id, parentId, name: id, starred: false, items: 0, exams: 0, questions: 0, deletedAt: null });
const all = [folder("c", "b"), folder("a", null), folder("b", "a"), folder("d", null)];

test("the path goes from the top to the folder", () => {
  assert.deepEqual(pathOf(all, "c").map((f) => f.id), ["a", "b", "c"]);
  assert.deepEqual(pathOf(all, null), []);
  assert.deepEqual(pathOf(all, "gone"), []);
});

test("a folder is never offered a place inside itself", () => {
  assert.deepEqual(folderTree(all).map((x) => `${x.folder.id}${x.depth}`), ["a0", "b1", "c2", "d0"]);
  assert.deepEqual(folderTree(all, "b").map((x) => x.folder.id), ["a", "d"]);
});
