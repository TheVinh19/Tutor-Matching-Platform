import assert from "node:assert/strict";
import { test } from "node:test";
import { followed, reshaped } from "./paper.ts";

const whole = { turns: 0, crop: null } as const;
const near = (got: number[] | null, want: number[]) => { assert.ok(got); want.forEach((v, i) => assert.ok(Math.abs(got[i] - v) < 1e-9, `${got} != ${want}`)); };

test("a region stays on its question when the page is cropped", () => {
  near(reshaped(whole, { turns: 0, crop: [0, 0.5, 1, 0.5] }, [0.1, 0.6, 0.5, 0.2]), [0.1, 0.2, 0.5, 0.4]);
});

test("a region turns with the page", () => {
  near(reshaped(whole, { turns: 1, crop: null }, [0, 0, 0.2, 0.1]), [0.9, 0, 0.1, 0.2]);
});

test("the part of a region that was cropped away is gone, and all of it when nothing is left", () => {
  near(reshaped(whole, { turns: 0, crop: [0, 0.5, 1, 0.5] }, [0, 0.4, 1, 0.2]), [0, 0, 1, 0.2]);
  assert.equal(reshaped(whole, { turns: 0, crop: [0, 0.5, 1, 0.5] }, [0, 0.1, 1, 0.2]), null);
});

test("a question put on a later page takes the ones after it along, within its part", () => {
  const q = (id: string, sectionId: string, page: number) => ({ id, sectionId, body: { paper: { fileId: "", page, no: 1, box: null } } });
  const all = [q("a", "1", 1), q("b", "1", 1), q("c", "1", 1), q("d", "1", 3), q("e", "2", 1)];
  assert.deepEqual(followed(all, "b", 2), ["b", "c"]);
  assert.deepEqual(followed(all, "d", 1), ["d"]);
});
