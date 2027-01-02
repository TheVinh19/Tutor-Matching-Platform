import assert from "node:assert/strict";
import { test } from "node:test";
import { pageSize } from "./photo.ts";

test("a page fits the limit and changes its sides when it is turned", () => {
  assert.deepEqual(pageSize(4000, 3000, 0), { w: 2200, h: 1650, width: 2200, height: 1650 });
  assert.deepEqual(pageSize(4000, 3000, 1), { w: 2200, h: 1650, width: 1650, height: 2200 });
  assert.deepEqual(pageSize(800, 600, 2), { w: 800, h: 600, width: 800, height: 600 });
});
