import test from "node:test";
import assert from "node:assert/strict";
import { activeHref } from "./active-href.ts";

const LEARNER = ["/learner", "/learner/courses", "/learner/schedule", "/learner/exams", "/tutors"];

test("exact match picks the item", () => assert.equal(activeHref("/learner", LEARNER), "/learner"));
test("deep link picks the longest prefix", () => assert.equal(activeHref("/learner/exams/42", LEARNER), "/learner/exams"));
test("detail page without its own item falls back to the area home", () => assert.equal(activeHref("/learner/cases/7", LEARNER), "/learner"));
test("the pages of a plan belong to the courses", () => {
  assert.equal(activeHref("/learner/plans/7", LEARNER), "/learner/courses");
  assert.equal(activeHref("/learner/plans/7/payment", LEARNER), "/learner/courses");
  assert.equal(activeHref("/tutor/plans/7/progress", ["/tutor", "/tutor/courses"]), "/tutor/courses");
});
test("prefix must end at a path segment", () => assert.equal(activeHref("/tutors", ["/tutor", "/tutor/profile"]), null));
test("no match returns null", () => assert.equal(activeHref("/admin", LEARNER), null));
