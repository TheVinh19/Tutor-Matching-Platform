import test from "node:test";
import assert from "node:assert/strict";
import { filterLabels } from "./filter-labels.ts";

const NAMES = { subject: (c: string) => ({ TOAN: "Toán", ANH: "Tiếng Anh" })[c] ?? c, level: () => "THCS" };
const NONE = { subjects: [], level: "", ranks: [], mode: "", slots: [], budget: "", modeFlexible: false };

test("no filter gives no label", () => assert.deepEqual(filterLabels(NONE, NAMES), []));
test("every applied filter gets one readable label, in form order", () =>
  assert.deepEqual(
    filterLabels({ ...NONE, subjects: ["TOAN", "ANH"], level: "THCS", ranks: ["2", "3"], mode: "OFFLINE", slots: [{ day: "1", from: "08:00" }, { day: "3", from: "18:00" }] }, NAMES, true),
    ["Toán", "Tiếng Anh", "THCS", "Trực tiếp", "Tới được nơi bạn chọn", "Hạng 2, 3", "Rảnh đủ 2 buổi đã chọn"],
  ));
test("online mode reads Online", () => assert.deepEqual(filterLabels({ ...NONE, mode: "ONLINE" }, NAMES, true), ["Online"]));
