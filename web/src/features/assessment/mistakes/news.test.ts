import assert from "node:assert/strict";
import { test } from "node:test";
import { practiceNews } from "./news.ts";

test("nothing to say when every question is in the new session", () => {
  assert.equal(practiceNews({ created: true, skipped: [] }), "");
});

test("left out questions are counted, each reason once", () => {
  assert.equal(practiceNews({ created: true, skipped: [{ key: "a", reason: "CLOSED" }, { key: "b", reason: "ESSAY" }, { key: "c", reason: "CLOSED" }] }),
    "Đã bỏ qua 3 câu không luyện được: câu đang đóng đáp án, câu tự luận.");
});

test("an unfinished session is not the one asked for, whatever was left out", () => {
  assert.match(practiceNews({ created: false, skipped: [{ key: "a", reason: "ESSAY" }] }), /^Bạn còn một phiên luyện môn này chưa xong/);
});
