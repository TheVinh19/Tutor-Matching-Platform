import test from "node:test";
import assert from "node:assert/strict";
import { filterLabels } from "./filter-labels.ts";

const NAMES = { subject: (c: string) => ({ TOAN: "Toán", ANH: "Tiếng Anh" })[c] ?? c, level: () => "THCS" };
const labels = (...args: Parameters<typeof filterLabels>) => filterLabels(...args).map((l) => l.label);
const NONE = { subjects: [], level: "", ranks: [], mode: "", slots: [], budget: "", modeFlexible: false };

test("no filter gives no label", () => assert.deepEqual(labels(NONE, NAMES), []));
test("every applied filter gets one readable label, in form order", () =>
  assert.deepEqual(
    labels({ ...NONE, subjects: ["TOAN", "ANH"], level: "THCS", ranks: ["2", "3"], mode: "OFFLINE", slots: [{ day: "1", from: "08:00" }, { day: "3", from: "18:00" }] }, NAMES, true),
    ["Toán", "Tiếng Anh", "THCS", "Trực tiếp, tới được nơi bạn chọn", "Hạng 2", "Hạng 3", "Rảnh T2 08:00", "Rảnh T4 18:00"],
  ));
test("online mode reads Online", () => assert.deepEqual(labels({ ...NONE, mode: "ONLINE" }, NAMES, true), ["Online"]));
test("taking one off leaves the others, and the mode takes being open to the other one with it", () => {
  const all = { subjects: ["TOAN", "ANH"], level: "THCS", ranks: ["2", "3"], mode: "ONLINE", slots: [{ day: "1", from: "08:00" }, { day: "3", from: "18:00" }], budget: "300000", modeFlexible: true };
  const without = Object.fromEntries(filterLabels(all, NAMES).map((l) => [l.label, l.without]));
  assert.deepEqual(without["Toán"], { ...all, subjects: ["ANH"] });
  assert.deepEqual(without["Online"], { ...all, mode: "", modeFlexible: false });
  assert.deepEqual(without["Hạng 2"], { ...all, ranks: ["3"] });
  assert.deepEqual(without["Rảnh T4 18:00"], { ...all, slots: [all.slots[0]] });
});
