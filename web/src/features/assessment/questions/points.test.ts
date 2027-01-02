import assert from "node:assert/strict";
import { test } from "node:test";
import { pointsOf, readPoints } from "./points.ts";

const q = (id: string, sectionId: string | null, maxPoints: number | null = null) => ({ id, sectionId, maxPoints });
const section = (id: string | null, points: number | null) => ({ id, title: "", instructions: "", points, shuffle: true });

test("a question without points of its own shares what its section has left", () => {
  const points = pointsOf({ sections: [section("a", 3), section("b", 7), section("c", null)], stimuli: [] }, [q("1", "a"), q("2", "a"), q("3", "gone"), q("4", "b", 4), q("5", "b"), q("6", "c", 2), q("7", "c")]);
  assert.deepEqual(Object.fromEntries(points), { 1: 1, 2: 1, 3: 1, 4: 4, 5: 3, 6: 2, 7: 0 });
});

test("typed points go from 0,01 to 100", () => {
  assert.deepEqual(["100", "0,01", " 2.5 ", "100.00"].map(readPoints), [100, 0.01, 2.5, 100]);
  for (const wrong of ["", "0", "100,01", "1,234", "-1", "1e2", "abc"]) assert.equal(readPoints(wrong), null);
});
