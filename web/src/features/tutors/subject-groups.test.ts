import test from "node:test";
import assert from "node:assert/strict";
import { groupSubjects } from "./subject-groups.ts";

const at = (subjectCode: string, levelCode: string) => ({ subjectCode, levelCode });

test("a credential shows only on the subjects it was checked for", () => {
  const degree = { kind: "DEGREE" as const, title: "Cử nhân Sư phạm Toán", subjects: [at("TOAN", "THCS")] };
  assert.deepEqual(groupSubjects([at("TOAN", "THCS"), at("LY", "THPT")], [degree]), [
    { subjectCode: "TOAN", levelCodes: ["THCS"], credentials: [degree] },
    { subjectCode: "LY", levelCodes: ["THPT"], credentials: [] },
  ]);
});

test("levels of one subject merge only when the same credentials back them", () => {
  const degree = { kind: "DEGREE" as const, title: "Cử nhân", subjects: [at("TOAN", "THCS"), at("TOAN", "THPT")] };
  const levels = groupSubjects([at("TOAN", "THCS"), at("TOAN", "THPT"), at("TOAN", "LUYEN_THI")], [degree]).map((g) => g.levelCodes);
  assert.deepEqual(levels, [["THCS", "THPT"], ["LUYEN_THI"]]);
});
