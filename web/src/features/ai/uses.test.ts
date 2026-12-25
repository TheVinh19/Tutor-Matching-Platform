import assert from "node:assert/strict";
import { test } from "node:test";
import { blocked, hidesAssistant, isHeld, usesLeft } from "./uses.ts";
import type { AiStatus } from "@/types/api";

const status = (change: Partial<AiStatus>, own: Partial<AiStatus["features"][number]> = {}): AiStatus => ({
  enabled: true, message: null, simulated: true, consentRequired: false, dailyLimit: 30, usedToday: 0, remainingToday: 30, resetAt: "2026-12-26T00:00:00+07:00",
  features: [{ feature: "GENERATE", enabled: true, dailyLimit: 10, usedToday: 0, remainingToday: 10, maxItems: 50, ...own }], heldOperations: [], ...change,
});

test("the limit that ends first counts", () => {
  assert.equal(usesLeft(status({}), "GENERATE"), 10);
  assert.equal(usesLeft(status({ remainingToday: 3 }), "GENERATE"), 3);
  assert.equal(usesLeft(status({}), "REPORT"), 0);
});

test("says why a feature cannot be used", () => {
  assert.equal(blocked(status({}), "GENERATE"), null);
  assert.equal(blocked(status({ enabled: false }), "GENERATE"), "OFF");
  assert.equal(blocked(status({}, { enabled: false }), "GENERATE"), "FEATURE_OFF");
  assert.equal(blocked(status({}), "REPORT"), "FEATURE_OFF"); // no rule for this role
  assert.equal(blocked(status({}, { remainingToday: 0 }), "GENERATE"), "NO_USES");
  assert.equal(blocked(status({ remainingToday: 0 }), "GENERATE"), "NO_USES");
});

test("a use is held only while the server says so", () => {
  const none = { remainingToday: 0, usedToday: 30 };
  const during = status({ ...none, heldOperations: ["op"] }), givenBack = status({ remainingToday: 1 }), usedElsewhere = status(none);
  const can = (s: AiStatus, operation?: string) => blocked(s, "GENERATE", isHeld(s, operation)) === null;
  assert.equal(can(during, "op"), true); // the last use of the day
  assert.equal(can(during, "another"), false);
  assert.equal(can(during), false);
  assert.equal(can(givenBack, "op"), true); // the next step takes a new one
  assert.equal(can(usedElsewhere, "op"), false);
});

test("a use that is held already can be finished when none is left", () => {
  assert.equal(blocked(status({ remainingToday: 0 }, { remainingToday: 0 }), "GENERATE", true), null);
  assert.equal(blocked(status({ enabled: false }), "GENERATE", true), "OFF");
  assert.equal(blocked(status({}, { enabled: false }), "GENERATE", true), "FEATURE_OFF");
});

test("the assistant's button leaves the exam pages alone", () => {
  for (const path of ["/learner/exams/1", "/learner/practice/1", "/tutor/exams/drafts/1", "/learner/support/1", "/tutor/support/1"]) assert.equal(hidesAssistant(path), true, path);
  for (const path of ["/learner", "/learner/exams", "/learner/practice", "/tutor/exams", "/learner/plans/1", "/tutor/support"]) assert.equal(hidesAssistant(path), false, path);
});
