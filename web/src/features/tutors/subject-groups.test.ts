import test from "node:test";
import assert from "node:assert/strict";
import { groupSubjects, rank2Gaps, reviewBySubject } from "./subject-groups.ts";

const at = (subjectCode: string, levelCode: string) => ({ subjectCode, levelCode });
const levels = (groups: { subjectCode: string; levelCodes: string[] }[]) => groups.map((g) => [g.subjectCode, ...g.levelCodes]);

test("levels of a subject form one group", () =>
  assert.deepEqual(levels(groupSubjects([at("TOAN", "THCS"), at("LY", "THPT"), at("TOAN", "THPT")])), [["TOAN", "THCS", "THPT"], ["LY", "THPT"]]));

test("a level waiting for review stays apart from approved ones", () =>
  assert.deepEqual(
    levels(groupSubjects([{ ...at("TOAN", "THCS"), status: "APPROVED" as const }, { ...at("TOAN", "THPT"), status: "PENDING" as const }])),
    [["TOAN", "THCS"], ["TOAN", "THPT"]],
  ));

const extras = {
  subjects: [
    { accountId: "t", ...at("LY", "THPT"), status: "APPROVED" as const, rejectReason: null },
    { accountId: "t", ...at("TOAN", "THCS"), status: "APPROVED" as const, rejectReason: null },
  ],
  evidence: [
    { id: 1, kind: "DEGREE" as const, title: "Cử nhân", url: "https://x", note: null, status: "APPROVED" as const, rejectReason: null, createdAt: "", subjectCodes: ["LY", "TOAN"] },
    { id: 2, kind: "EXPERIENCE" as const, title: "2 năm", url: "https://x", note: null, status: "APPROVED" as const, rejectReason: null, createdAt: "", subjectCodes: ["LY"] },
    { id: 3, kind: "EXPERIENCE" as const, title: "Văn", url: "https://x", note: null, status: "PENDING" as const, rejectReason: null, createdAt: "", subjectCodes: ["VAN"] },
  ],
  videos: [], pendingRevision: false,
};

test("shared evidence shows under each subject but is decided under one; evidence of a dropped subject is kept", () => {
  const { subjects, other } = reviewBySubject(extras);
  assert.deepEqual(subjects.map((s) => [s.subjectCode, ...s.evidence.map((e) => `${e.id}@${e.decidedUnder}`)]), [["LY", "1@LY", "2@LY"], ["TOAN", "1@LY"]]);
  assert.deepEqual(other.evidence.map((e) => e.id), [3]);
});

test("rank 2 entry needs approved degree and experience for each approved subject", () =>
  assert.deepEqual(rank2Gaps(extras), [{ subjectCode: "TOAN", missing: ["EXPERIENCE"] }]));
