import assert from "node:assert/strict";
import { test } from "node:test";
import { modesFor, releaseText, viewText } from "./release-text.ts";

const share = { mode: "NOW", releaseAt: null, offsetMinutes: 0, dueAt: null, releasedAt: null, stoppedReason: null, revokedAt: null } as const;

test("each way of opening says when", () => {
  assert.match(releaseText({ ...share, mode: "AT", releaseAt: "2027-01-05T03:00:00Z" })[0], /^Mở lúc .*10:00/);
  assert.match(releaseText({ ...share, mode: "BEFORE_SESSION", offsetMinutes: 1440, dueAt: "2027-01-05T03:00:00Z" })[0], /^Mở trước 1 ngày, lúc /);
  assert.equal(releaseText({ ...share, mode: "BEFORE_SESSION", offsetMinutes: 60 })[0], "Chờ buổi học có lịch mới");
  assert.equal(releaseText({ ...share, mode: "ON_START" })[0], "Mở khi buổi học bắt đầu");
  assert.equal(releaseText({ ...share, mode: "AFTER_SESSION" })[0], "Mở sau khi buổi học kết thúc");
  assert.equal(releaseText({ ...share, mode: "PRIVATE" })[0], "Chỉ mình bạn thấy");
});

test("what happened comes before what was planned", () => {
  const at = "2027-01-05T03:00:00Z";
  assert.match(releaseText({ ...share, mode: "ON_START", releasedAt: at })[0], /^Đã mở/);
  assert.equal(releaseText({ ...share, releasedAt: at, revokedAt: at })[0], "Đã thu hồi");
  assert.equal(releaseText({ ...share, mode: "ON_START", stoppedReason: "SESSION_CANCELLED" })[0], "Không mở: buổi học đã hủy");
  assert.equal(releaseText({ ...share, mode: "AT", stoppedReason: "CLASS_ENDED" })[0], "Không mở: lớp đã kết thúc");
});

test("only a lesson has a start and an end to wait for", () => {
  assert.deepEqual(modesFor("COURSE").map((m) => m.mode), ["NOW", "AT", "PRIVATE"]);
  assert.equal(modesFor("SESSION").length, 6);
});

test("the tutor reads what the learner did", () => {
  const view = { opens: 0, downloads: 0, firstOpenedAt: null, lastOpenedAt: null, readAt: null, starred: false };
  assert.equal(viewText(view), "Chưa mở");
  assert.equal(viewText({ ...view, opens: 2, downloads: 1 }), "Mở 2 lần, tải 1 lần");
  assert.match(viewText({ ...view, opens: 2, firstOpenedAt: "2027-01-05T03:00:00Z", lastOpenedAt: "2027-01-06T03:00:00Z" }), /^Mở 2 lần \(lần đầu .*, gần nhất .*\)$/);
  assert.equal(viewText({ ...view, opens: 2, readAt: "2027-01-05T03:00:00Z" }), "Đã đọc, mở 2 lần");
});
