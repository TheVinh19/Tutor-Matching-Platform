import test from "node:test";
import assert from "node:assert/strict";
import { firstStep, stepNotes } from "./profile-steps.ts";

const toan = { subjectCode: "TOAN", levelCode: "THCS" };
const none = { subjects: [], evidence: [], videos: [], pendingRevision: false };
const rejected = { ...none, subjects: [{ accountId: "t", ...toan, status: "REJECTED" as const, rejectReason: "Thiếu bằng" }] };

test("a new tutor starts with the name, then the subject, then the optional part", () => {
  assert.equal(firstStep(stepNotes({ fullName: " ", subjects: [] }, null)), "thong-tin");
  assert.equal(firstStep(stepNotes({ fullName: "An", subjects: [] }, none, "DRAFT")), "mon-day");
  assert.equal(firstStep(stepNotes({ fullName: "An", subjects: [toan] }, none, "DRAFT")), "minh-chung");
});

test("a sent-back subject opens its section until it is unticked", () => {
  assert.equal(firstStep(stepNotes({ fullName: "An", subjects: [toan] }, rejected, "REJECTED")), "mon-day");
  assert.equal(stepNotes({ fullName: "An", subjects: [] }, rejected, "REJECTED")["mon-day"].tone, "todo");
});

test("a submitted profile opens on its status", () => assert.equal(firstStep(stepNotes({ fullName: "An", subjects: [toan] }, none, "PENDING")), "kiem-tra"));
