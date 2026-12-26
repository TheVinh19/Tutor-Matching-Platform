import assert from "node:assert/strict";
import { test } from "node:test";
import { categoryGroups, lookupSections } from "./support.ts";

test("payout and platform fee are for tutors only", () => {
  const all = (role: "LEARNER" | "TUTOR") => categoryGroups(role).flatMap((g) => g.items);
  assert.equal(all("TUTOR").length, 19);
  assert.equal(all("LEARNER").length, 17);
  assert.ok(!all("LEARNER").includes("PAYOUT"));
});

test("look-ups follow the category and the author's role", () => {
  assert.deepEqual(lookupSections("REFUND", "LEARNER", false), ["ACCOUNT", "PLANS", "PAYMENTS"]);
  assert.deepEqual(lookupSections("TECHNICAL", "LEARNER", false), ["ACCOUNT"]);
  assert.deepEqual(lookupSections("PAYOUT", "TUTOR", false), ["ACCOUNT", "PAYOUTS"]);
  assert.deepEqual(lookupSections("RANK_EXP", "LEARNER", false), ["ACCOUNT"]);
  assert.deepEqual(lookupSections("OTHER", "LEARNER", true), ["ACCOUNT", "PLANS", "PAYMENTS"]);
});
