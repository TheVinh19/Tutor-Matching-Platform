import test from "node:test";
import assert from "node:assert/strict";
import { filterLabels } from "./filter-labels.ts";

const NAMES = { subject: (c: string) => ({ TOAN: "Toán", ANH: "Tiếng Anh" })[c] ?? c, level: () => "THCS", area: () => "Cầu Giấy, Hà Nội" };
const NONE = { subjects: [], level: "", ranks: [], mode: "", area: "", slots: [], budget: "", modeFlexible: false };

test("no filter gives no label", () => assert.deepEqual(filterLabels(NONE, NAMES), []));
test("every applied filter gets one readable label, in form order", () =>
  assert.deepEqual(
    filterLabels({ ...NONE, subjects: ["TOAN", "ANH"], level: "THCS", ranks: ["2", "3"], mode: "OFFLINE", area: "CG", slots: [{ day: "1", from: "08:00" }, { day: "3", from: "18:00" }] }, NAMES),
    ["Toán", "Tiếng Anh", "THCS", "Trực tiếp", "Hạng 2, 3", "Cầu Giấy, Hà Nội", "Rảnh đủ 2 buổi đã chọn"],
  ));
test("online mode reads Online", () => assert.deepEqual(filterLabels({ ...NONE, mode: "ONLINE" }, NAMES), ["Online"]));
