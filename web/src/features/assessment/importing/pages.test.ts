import { test } from "node:test";
import assert from "node:assert/strict";
import { moved, toOriginal, toShown, type Box } from "./pages.ts";

const near = (a: Box, b: Box) => a.forEach((v, i) => assert.ok(Math.abs(v - b[i]) < 1e-9, `${a} is not ${b}`));

test("a place on the turned and cropped page is found on the page as it was uploaded", () => {
  const place: Box = [0.3, 0.2, 0.1, 0.05];
  near(toShown({ turns: 0, crop: null }, place), place);
  near(toShown({ turns: 1, crop: null }, place), [0.75, 0.3, 0.05, 0.1]); // the top is at the right now
  near(toShown({ turns: 2, crop: null }, place), [0.6, 0.75, 0.1, 0.05]);
  near(toShown({ turns: 3, crop: null }, place), [0.2, 0.6, 0.05, 0.1]);
  for (const turns of [0, 1, 2, 3] as const) for (const crop of [null, [0.1, 0.15, 0.8, 0.7]] as (Box | null)[]) near(toOriginal({ turns, crop }, toShown({ turns, crop }, place)), place);
});

test("the crop is measured on the page as it was turned", () => near(toOriginal({ turns: 1, crop: [0.5, 0, 0.5, 1] }, [0, 0, 1, 1]), [0, 0, 1, 0.5]));

test("what reaches over the edge ends there", () => near(toOriginal({ turns: 0, crop: null }, [-0.1, 0.9, 0.4, 0.3]), [0, 0.9, 0.3, 0.1]));

test("a page goes one place up or down", () => {
  assert.deepEqual(moved(["a", "b", "c"], 2, -1), ["a", "c", "b"]);
  assert.deepEqual(moved(["a", "b", "c"], 0, -1), ["a", "b", "c"]);
  assert.deepEqual(moved(["a", "b", "c"], 2, 1), ["a", "b", "c"]);
});
