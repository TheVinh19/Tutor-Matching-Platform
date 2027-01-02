import assert from "node:assert/strict";
import { test } from "node:test";
import { placed, stepped, tidy, type Place } from "./groups.ts";
import type { ExamLayout } from "@/types/api";

const section = (id: string) => ({ id, title: "", instructions: "", points: 5, shuffle: true });
const layout: ExamLayout = { sections: [section("P1"), section("P2"), section("P3")], stimuli: [{ id: "T", sectionId: "P1", format: "PLAIN", content: "Đoạn văn" }] };
/** "a b/T c/T | d": questions, those of text T, sections apart. */
const read = (text: string): Place[] => text.split("|").flatMap((s, i) => s.trim().split(/\s+/).filter(Boolean).map((q) => ({ id: q[0], sectionId: `P${i + 1}`, stimulusId: q[2] ?? null })));
const write = (places: Place[] | null) => places && ["P1", "P2", "P3"].map((s) => places.filter((p) => p.sectionId === s).map((p) => p.id + (p.stimulusId ? "/T" : "")).join(" ")).join(" | ");

test("questions of a text stand together and follow it into its section", () => {
  assert.equal(write(tidy(layout, read("b/T a c/T | d/T"))), "b/T c/T d/T a |  | ");
  assert.deepEqual(tidy(layout, [{ id: "a", sectionId: "gone", stimulusId: "gone" }]), [{ id: "a", sectionId: "P1", stimulusId: null }]);
  const first = { ...layout, sections: [{ ...section("x"), id: null }], stimuli: [] };
  assert.deepEqual(tidy(first, [{ id: "a", sectionId: null, stimulusId: null }]), [{ id: "a", sectionId: null, stimulusId: null }]);
});

test("steps go past a shared text as a whole and into the next section", () => {
  const walk = (from: string, id: string, by: 1 | -1, ...to: (string | null)[]) => {
    let now: Place[] | null = read(from);
    for (const t of to) { now = stepped(layout, now!, id, by); assert.equal(write(now), t); }
  };
  walk("a b/T c/T | d", "a", 1, "b/T c/T a | d | ", "b/T c/T | a d | ", "b/T c/T | d a | ", "b/T c/T | d | a", null);
  walk("b/T c/T | d", "d", -1, "b/T c/T d |  | ", "d b/T c/T |  | ", null);
  walk("b/T c/T a", "b", 1, "c/T b/T a |  | ", "c/T b a |  | ");
  walk("a b/T c/T", "c", -1, "a c/T b/T |  | ", "a c b/T |  | ");
});

test("a question goes beside another, before a text, or to an end of a section", () => {
  const at = (target: Parameters<typeof placed>[3], id = "d") => write(placed(layout, read("a b/T c/T | d e"), id, target));
  assert.equal(at({ at: "after", question: "b" }), "a b/T d/T c/T | e | ");
  assert.equal(at({ at: "before", stimulus: "T" }), "a d b/T c/T | e | ");
  assert.equal(at({ at: "start", section: 0 }), "d a b/T c/T | e | ");
  assert.equal(at({ at: "end", section: 0 }), "a b/T c/T d | e | ");
  assert.equal(at({ at: "end", section: 2 }), "a b/T c/T | e | d");
  assert.equal(at({ at: "start", section: 2 }, "a"), "b/T c/T | d e | a");
  assert.equal(at({ at: "before", question: "d" }), "a b/T c/T | d e | ");
});
