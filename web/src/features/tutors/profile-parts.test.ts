import test from "node:test";
import assert from "node:assert/strict";
import { classesDropped, contentRequest, movedProfile, partRequest, sameContent, settingsRequest, waitingParts, yearsTaught } from "./profile-parts.ts";
import type { MyTutorProfile, PlanCard } from "@/types/api";

const content = { fullName: "An", bio: "Chào", experience: "", education: "", teachingMethod: "", avatarId: null, coverId: null, headline: "Gia sư Toán", teachingSince: 2023 };
const settings = { teachingMode: "FLEX" as const, areaCodes: ["HN-CG"], languages: [], coverPreset: null };
const profile = (status: string) => ({ ...content, ...settings, subjects: [{ subjectCode: "TOAN", levelCode: "THCS" }], status, contentVersion: "7-PENDING" }) as unknown as MyTutorProfile;

test("old addresses of the profile lead to the page that has the content now", () => {
  assert.equal(movedProfile("day-hoc", "minh-chung"), "/tutor/teaching-profile?muc=minh-chung");
  assert.equal(movedProfile(undefined, "a&b"), "/tutor/teaching-profile?muc=a%26b");
  assert.equal(movedProfile("day-hoc"), "/tutor/teaching-profile");
  assert.equal(movedProfile("lien-he"), "/tutor/profile?tab=tai-khoan");
  for (const tab of [undefined, "nhan-tien", "tai-khoan", "giang-day"]) assert.equal(movedProfile(tab), null);
});

test("an approved tutor sends only the part that changes, a draft is saved whole", () => {
  assert.deepEqual(contentRequest(profile("APPROVED"), content), { path: "/v1/tutors/me/profile/revision?version=7-PENDING", body: content });
  assert.deepEqual(settingsRequest(profile("APPROVED"), settings), { path: "/v1/tutors/me/teaching-settings", body: settings });
  const whole = { ...content, ...settings, subjects: [{ subjectCode: "TOAN", levelCode: "THCS" }] };
  assert.deepEqual(contentRequest(profile("DRAFT"), { ...content, bio: "Mới" }), { path: "/v1/tutors/me/profile", body: { ...whole, bio: "Mới" } });
  assert.deepEqual(settingsRequest(profile("REJECTED"), settings).body, whole);
});

test("spaces at the ends are no change, a removed picture is one", () => {
  assert.ok(sameContent(content, { ...content, bio: " Chào \n" }));
  assert.ok(!sameContent({ ...content, avatarId: "a" }, content));
});

test("counts the classes whose mode the tutor stops offering", () => {
  const plan = (id: string, mode: string, status = "CONFIRMED") => ({ id, courseId: id, mode, status, renewedFrom: null, startDate: "2026-12-01", createdAt: id, nextSession: null }) as unknown as PlanCard;
  const plans = [plan("1", "ONLINE"), plan("2", "ONLINE", "HOAN_TAT_NGHIA_VU"), plan("3", "OFFLINE"), plan("4", "ONLINE")];
  const now = Date.parse("2026-12-20T00:00:00Z");
  assert.deepEqual([classesDropped(plans, "OFFLINE", now), classesDropped(plans, "ONLINE", now), classesDropped(plans, "FLEX", now)], [2, 1, 0]);
});

const mine = (status: string, sent?: object, state = "PENDING") => ({ ...profile(status), revision: sent ? { status: state, content: { ...content, ...sent } } : null }) as unknown as MyTutorProfile;

test("a second part joins the edit that waits, but not one that was sent back", () => {
  assert.deepEqual(partRequest(mine("APPROVED", { headline: "Mới" }), { bio: "Khác" }), { path: "/v1/tutors/me/profile/revision?version=7-PENDING", method: "PUT", body: { ...content, headline: "Mới", bio: "Khác" } });
  assert.deepEqual(partRequest(mine("APPROVED", { avatarId: "refused" }, "REJECTED"), { headline: "Mới" })?.body, { ...content, headline: "Mới" });
  assert.deepEqual(waitingParts(mine("APPROVED", { headline: "Mới", bio: "Khác" })), { keys: ["headline", "bio"], words: "tiêu đề, giới thiệu" });
  assert.equal(waitingParts(mine("APPROVED", { headline: "Mới" }, "REJECTED")).words, "");
});

test("changing a part back to what is public withdraws the edit", () => {
  assert.deepEqual(partRequest(mine("APPROVED", { bio: "Khác" }), { bio: "Chào " }), { path: "/v1/tutors/me/profile/revision?version=7-PENDING", method: "DELETE" });
  assert.equal(partRequest(mine("APPROVED"), { bio: "Chào" }), null);
  assert.equal(partRequest(mine("DRAFT"), { bio: "Chào" })?.method, "PUT");
});

test("years of teaching follow the business year", () => {
  assert.deepEqual([yearsTaught(2023, "2026-12-31"), yearsTaught(2023, "2027-01-01"), yearsTaught(2026, "2026-12-31"), yearsTaught(null, "2026-12-31")], [3, 4, null, null]);
});
