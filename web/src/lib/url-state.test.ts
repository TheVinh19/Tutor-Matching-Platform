import assert from "node:assert/strict";
import { test } from "node:test";
import { isUuid, withParam } from "./url-state.ts";

test("a filter changes only its own parameter and disappears at its default", () => {
  assert.equal(withParam("?tab=checks&case=1", "trang-thai", "OPEN", ""), "?tab=checks&case=1&trang-thai=OPEN");
  assert.equal(withParam("?tab=checks&trang-thai=OPEN", "trang-thai", "", ""), "?tab=checks");
  assert.equal(withParam("?trang-thai=OPEN", "trang-thai", "", ""), "");
});
test("only a whole id opens something", () => {
  assert.equal(isUuid("00000000-0000-4000-8000-000000000001"), true);
  for (const bad of ["", "1", "../plans", "00000000-0000-4000-8000-000000000001/decide"]) assert.equal(isUuid(bad), false);
});
