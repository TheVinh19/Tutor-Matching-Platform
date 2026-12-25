import assert from "node:assert/strict";
import { test } from "node:test";
import { filled, publishProblem, textsOf } from "./reporting.ts";
import type { ReportDraft } from "@/types/api";

const draft: ReportDraft = {
  strengths: [{ topic: "Đại số", text: "[Mock] Đại số: đúng 4/4 câu.", evidence: ["Đại số"] }], weaknesses: [{ topic: "Hình học", text: "Nhầm cạnh huyền.", evidence: ["Bài 1, câu 4"] }],
  advice: ["Ôn Pythagore", "Làm bài ngắn"], summary: "Tổng quan", simulated: true,
};

test("AI's remarks become lines that name their topic once", () => {
  assert.deepEqual(textsOf(draft), { SUMMARY: "Tổng quan", STRENGTHS: "- Đại số: [Mock] đúng 4/4 câu.", WEAKNESSES: "- Hình học: Nhầm cạnh huyền.", ADVICE: "- Ôn Pythagore\n- Làm bài ngắn" });
});

test("what the tutor wrote is never replaced", () => {
  const all = filled({ SUMMARY: "Của tôi", ADVICE: "  " }, draft);
  assert.equal(all.SUMMARY, "Của tôi");
  assert.equal(all.ADVICE, "- Ôn Pythagore\n- Làm bài ngắn");
});

test("a report needs text in a section that is shared", () => {
  assert.ok(publishProblem({ NOTE: "Riêng" }, ["SUMMARY"]));
  assert.equal(publishProblem({ SUMMARY: "Tốt" }, ["SUMMARY"]), null);
});
