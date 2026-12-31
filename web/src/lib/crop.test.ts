import assert from "node:assert/strict";
import { test } from "node:test";
import { CENTERED, cropOf, dragged } from "./crop.ts";

test("a tall picture keeps its width, a wide one its height, and the choice moves the frame", () => {
  assert.deepEqual(cropOf(300, 500, 1, { x: 0.5, y: 0, zoom: 1 }), { x: 0, y: 0, width: 300, height: 300 });
  assert.deepEqual(cropOf(300, 500, 1, { x: 0.5, y: 1, zoom: 1 }), { x: 0, y: 200, width: 300, height: 300 });
  assert.deepEqual(cropOf(900, 200, 3, CENTERED), { x: 150, y: 0, width: 600, height: 200 });
});

test("zooming in keeps a smaller part of the same shape", () => {
  assert.deepEqual(cropOf(1600, 1000, 4, { x: 0.5, y: 0.5, zoom: 2 }), { x: 400, y: 400, width: 800, height: 200 });
});

test("dragging moves the picture with the hand and stops at its edges", () => {
  // A quarter of the frame to the right shows a quarter of the frame more of the left side.
  assert.equal(cropOf(900, 200, 3, dragged(900, 200, 3, CENTERED, 0.25, 0)).x, 0);
  assert.equal(cropOf(900, 200, 3, dragged(900, 200, 3, CENTERED, 0.125, 0)).x, 75);
  assert.equal(dragged(900, 200, 3, CENTERED, -5, 0).x, 1);
  // Nothing to spare up and down until it is zoomed.
  assert.equal(dragged(900, 200, 3, CENTERED, 0, 0.4).y, 0.5);
  assert.ok(dragged(900, 200, 3, { ...CENTERED, zoom: 2 }, 0, 0.1).y < 0.5);
});
