import assert from "node:assert/strict";
import { test } from "node:test";
import { readPicture } from "./ocr.ts";

test("the reader is not started for a page that was left", { timeout: 2000 }, async () => {
  await assert.rejects(readPicture({} as HTMLCanvasElement, AbortSignal.abort()), { name: "AbortError" });
});
