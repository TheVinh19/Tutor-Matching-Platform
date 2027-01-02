import assert from "node:assert/strict";
import { test } from "node:test";
import { whereOf } from "./where.ts";

const questions = [{ id: "a", position: 1, stimulusId: null }, { id: "b", position: 2, stimulusId: "T" }];
const at = (code: string, message: string, questionId: string | null = null) => whereOf({ code, message, questionId }, questions);

test("a problem leads to the field it is about", () => {
  assert.deepEqual(at("TOPIC_MISSING", "Chưa chọn chủ đề", "a"), { place: "q-a", field: "topic" });
  assert.deepEqual(at("FORMULA", "Công thức ở lời giải: thiếu dấu $", "a"), { place: "q-a", field: "explanation" });
  assert.deepEqual(at("FORMULA", "Lỗi ở phương án C: bảng, hàng 1, cột 1: thiếu dấu $", "a"), { place: "q-a", field: "answer", option: "C" });
  assert.deepEqual(at("DUPLICATE", "Trùng nội dung với câu 1", "b"), { place: "q-b", field: "content" });
  assert.deepEqual(at("SECTION_POINTS", "Phần 2 đáng 3 điểm nhưng các câu cộng lại được 2"), { place: "section-2" });
  assert.deepEqual(at("SECTION_POINTS", "Đề đang đáng 0 điểm"), { place: "section-1" });
  assert.deepEqual(at("STIMULUS_EMPTY", "Ngữ liệu của câu 2 đang trống"), { place: "text-T" });
  assert.equal(at("EMPTY_DRAFT", "Đề chưa có câu nào"), null);
});
