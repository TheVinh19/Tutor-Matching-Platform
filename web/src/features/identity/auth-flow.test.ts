import assert from "node:assert/strict";
import { test } from "node:test";
import { authLink, bookingPath, googlePerson, isBooking, landing, person, safeNext, TUTOR_ONBOARDING } from "./auth-flow.ts";

const EVIL = ["//evil.com", "/\\evil.com", "\\\\evil.com", "https://evil.com", "javascript:alert(1)", "/\t/evil.com", "/..//evil.com", "/tutors/..//evil.com", "tutors", "", null, undefined];

test("next never leads off the site", () => {
  for (const next of EVIL) {
    assert.equal(safeNext(next), null, String(next));
    assert.equal(landing("LEARNER", next), "/learner", String(next));
    assert.equal(authLink("/login", { next }), "/login", String(next));
  }
  assert.equal(safeNext("/tutors?subject=TOAN&page=2#top"), "/tutors?subject=TOAN&page=2#top");
});

test("public pages are for every role, an area only for its own", () => {
  for (const role of ["LEARNER", "TUTOR", "ADMIN", "SUPPORT"] as const) {
    for (const next of ["/tutors?subject=TOAN", "/tutors/t1?book=1", "/help"]) assert.equal(landing(role, next), next);
  }
  assert.equal(landing("SUPPORT", "/support/tickets?view=mine&id=7"), "/support/tickets?view=mine&id=7");
  assert.equal(landing("TUTOR", "/tutor/schedule"), "/tutor/schedule");
  assert.equal(landing("LEARNER", "/tutor/schedule"), "/learner");
  assert.equal(landing("LEARNER", "/learner/../admin"), "/learner");
  assert.equal(landing("TUTOR", "/tutorial"), "/tutor");
  assert.equal(landing("LEARNER", "/"), "/learner");
});

test("a tutor made just now goes to the profile, one who comes back does not", () => {
  assert.equal(landing("TUTOR", "/tutors/t1", true), TUTOR_ONBOARDING);
  assert.equal(landing("TUTOR", "/tutors/t1"), "/tutors/t1");
  assert.equal(landing("LEARNER", "/tutors/t1", true), "/tutors/t1");
});

test("links carry next through every page and read back the same", () => {
  const next = "/tutors?subject=TOAN&q=Nguyễn An";
  const url = new URL(authLink("/verify-email", { next, email: "a+b@example.org", sentAt: 5 }), "http://x");
  assert.deepEqual([url.searchParams.get("email"), url.searchParams.get("sentAt")], ["a+b@example.org", "5"]);
  assert.equal(decodeURIComponent(url.searchParams.get("next")!), next);
  assert.equal(authLink("/register", { role: "TUTOR" }), "/register?role=TUTOR");
  assert.equal(authLink("/login", { next: bookingPath("t1") }), "/login?next=%2Ftutors%2Ft1%3Fbook%3D1");
  assert.equal(isBooking(bookingPath("t1")), true);
  assert.equal(isBooking("/tutors/t1"), false);
  assert.equal(isBooking("/learner?book=1"), false);
});

test("a Google token gives the name with its accents, and nothing made up", () => {
  const token = (payload: object) => `x.${Buffer.from(JSON.stringify(payload)).toString("base64url")}.y`;
  assert.deepEqual(googlePerson(token({ name: "Nguyễn Thị Ánh", picture: "https://lh3.googleusercontent.com/a", email: "anh@example.org" })),
    { name: "Nguyễn Thị Ánh", picture: "https://lh3.googleusercontent.com/a", email: "anh@example.org" });
  assert.deepEqual(googlePerson(token({ email: "anh@example.org" })), { name: undefined, picture: undefined, email: "anh@example.org" });
  assert.deepEqual(googlePerson("garbage"), {});
  assert.equal(person({ picture: "javascript:alert(1)" }).picture, undefined);
});
