import assert from "node:assert/strict";
import { test } from "node:test";
import { cropOf } from "./crop.ts";

test("a tall picture keeps its width, a wide one its height, and the choice moves the frame", () => {
  assert.deepEqual(cropOf(300, 500, 1, 0), { x: 0, y: 0, width: 300, height: 300 });
  assert.deepEqual(cropOf(300, 500, 1, 1), { x: 0, y: 200, width: 300, height: 300 });
  assert.deepEqual(cropOf(900, 200, 3, 0.5), { x: 150, y: 0, width: 600, height: 200 });
});
