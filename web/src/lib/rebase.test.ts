import test from "node:test";
import assert from "node:assert/strict";
import { rebase } from "./rebase.ts";

test("only what was changed survives new content underneath", () => {
  const old = { headline: "Chờ duyệt", avatarId: "refused", areas: ["a"] };
  const saved = { headline: "Công khai", avatarId: null, areas: ["a", "b"] };
  assert.deepEqual(rebase({ ...old, headline: "Đang gõ" }, old, saved as never), { headline: "Đang gõ", avatarId: null, areas: ["a", "b"] });
  assert.deepEqual(rebase({ ...old, areas: ["a"] }, old, saved as never), saved);
  assert.deepEqual(rebase({ ...old, areas: [] }, old, saved as never).areas, []);
});
