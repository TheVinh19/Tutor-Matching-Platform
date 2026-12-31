import test from "node:test";
import assert from "node:assert/strict";
import { firstStep, stepNotes } from "./profile-steps.ts";

const toan = { subjectCode: "TOAN", levelCode: "THCS" };
const ONLINE = { teachingMode: "ONLINE" as const, travelRange: null };
const none = { subjects: [], evidence: [], videos: [], pendingRevision: false };
const rejected = { ...none, subjects: [{ accountId: "t", ...toan, status: "REJECTED" as const, rejectReason: "Thiếu bằng" }] };

test("a new tutor starts with the name, then the subject, then the optional part", () => {
  assert.equal(firstStep(stepNotes({ fullName: " ", subjects: [], ...ONLINE }, null)), "thong-tin");
  assert.equal(firstStep(stepNotes({ fullName: "An", subjects: [], ...ONLINE }, none, "DRAFT")), "mon-day");
  assert.equal(firstStep(stepNotes({ fullName: "An", subjects: [toan], ...ONLINE }, none, "DRAFT")), "minh-chung");
});

test("a sent-back subject opens its section until it is unticked", () => {
  assert.equal(firstStep(stepNotes({ fullName: "An", subjects: [toan], ...ONLINE }, rejected, "REJECTED")), "mon-day");
  assert.equal(stepNotes({ fullName: "An", subjects: [], ...ONLINE }, rejected, "REJECTED")["mon-day"].tone, "todo");
});

test("a submitted profile opens on its status", () => assert.equal(firstStep(stepNotes({ fullName: "An", subjects: [toan], ...ONLINE }, none, "PENDING")), "kiem-tra"));

test("teaching in person needs the travel range before the profile can be sent", () => {
  const form = { fullName: "An", subjects: [toan], teachingMode: "FLEX" as const, travelRange: null };
  assert.equal(stepNotes(form, none, "DRAFT")["mon-day"].tone, "todo");
  assert.equal(stepNotes({ ...form, travelRange: {} }, none, "DRAFT")["mon-day"].tone, "done");
});
