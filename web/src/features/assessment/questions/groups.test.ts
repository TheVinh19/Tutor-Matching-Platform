import assert from "node:assert/strict";
import { test } from "node:test";
import { divided, grouped } from "./groups.ts";

const section = (id: string | null, title = "") => ({ id, title, instructions: "", points: 10, shuffle: true });
const text = { id: "t", sectionId: "b", format: "PLAIN" as const, content: "Đoạn văn" };
const at = (position: number, sectionId: string | null, stimulusId: string | null = null) => ({ position, sectionId, stimulusId });

test("questions stand by section and next to the text they share", () => {
  const all = grouped({ sections: [section("a"), section("b")], stimuli: [text] }, [at(1, "a"), at(2, null), at(3, "gone"), at(4, "b"), at(5, "b", "t"), at(6, "b", "t"), at(7, "b", "gone")]);
  assert.deepEqual(all.map((s) => s.groups.map((g) => [g.stimulus?.id ?? null, g.items.map((i) => i.position)])), [[[null, [1, 2, 3]]], [[null, [4]], ["t", [5, 6]], [null, [7]]]]);
});

test("an exam nobody divided is one list", () => {
  assert.equal(divided({ sections: [section(null)], stimuli: [] }), false);
  assert.equal(divided({ sections: [section("a", "Đọc hiểu")], stimuli: [] }), true);
  assert.equal(divided({ sections: [section("a"), section("b")], stimuli: [] }), true);
});
