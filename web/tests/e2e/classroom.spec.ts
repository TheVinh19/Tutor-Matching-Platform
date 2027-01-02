import { expect, test, type Browser, type Page } from "@playwright/test";
import { advance, call, dayIn, HOME, newTutor, newUser, pay, proposed, signIn, until, type User } from "./helpers";

const MINUTE = 60_000;
const ROOM = "https://meet.google.com/abc-defg-hij";

async function open(browser: Browser, user: User): Promise<Page> {
  const page = await (await browser.newContext({ locale: "vi-VN", timezoneId: "Asia/Ho_Chi_Minh", viewport: { width: 1280, height: 900 } })).newPage();
  await signIn(page, user.login);
  return page;
}
/** As when the person comes back to the tab. */
const back = (page: Page) => page.evaluate(() => document.dispatchEvent(new Event("visibilitychange")));
/** Waits, since a page that is opened right after the demo clock moved loads itself once more (demo-clock-bar.tsx). */
const fits = (page: Page) => page.waitForFunction(() => document.documentElement.scrollWidth <= innerWidth, undefined, { timeout: 5000 }).then(() => true);

test("two people go through lessons online: no link yet, late, forgotten, moved and absent", async ({ page, browser }) => {
  test.setTimeout(600_000);
  const [tutor, learner] = [await newTutor("Gia sư trang buổi học"), await newUser("LEARNER")];
  const plan = await proposed(learner, tutor);
  await pay(learner, plan);
  const lesson = async (i: number) => (await call(learner, "GET", `/bookings/plans/${plan}`)).sessions[i];
  await signIn(page, learner.login);
  const other = await open(browser, tutor);

  // 50 minutes before: only "ready" can be said, and there is no link.
  const first = await lesson(0);
  await advance(Date.parse(first.startAt) - 50 * MINUTE);
  await page.goto(`/learner/sessions/${first.id}`);
  await expect(page.getByRole("heading", { name: "Chuẩn bị vào học" })).toBeVisible();
  await expect(page.getByText("Gia sư chưa thêm link học.", { exact: false })).toBeVisible();
  await expect(page.getByRole("button", { name: "Tôi đã có mặt" })).toHaveCount(0);
  await page.getByRole("button", { name: "Tôi sẵn sàng" }).click();
  await expect(page.getByText(/Sẵn sàng lúc/)).toHaveCount(1);
  await other.goto(`/tutor/sessions/${first.id}`);
  await expect(other.getByText(/Sẵn sàng lúc/)).toHaveCount(1); // the learner's
  await other.getByLabel(/Link/).first().fill(ROOM);
  await other.getByRole("button", { name: /Lưu/ }).first().click();
  await expect(other.getByText("Chưa có link học.", { exact: false })).toHaveCount(0);
  await back(page);
  await expect(page.getByText("Gia sư vừa đổi link học.", { exact: false })).toBeVisible();

  // Both are there, the tutor begins 12 minutes late; a second press adds nothing.
  await advance(Date.parse(first.startAt) + 12 * MINUTE);
  await page.goto(`/learner/sessions/${first.id}`);
  await expect(page.getByRole("link", { name: "Vào lớp học" }).first()).toHaveAttribute("href", ROOM);
  await page.getByRole("button", { name: "Tôi đã có mặt" }).click();
  await expect(page.getByText(/Có mặt lúc/)).toHaveCount(1);
  const mark = { kind: "PRESENT", startAt: first.startAt };
  await Promise.all([1, 2, 3].map(() => call(tutor, "POST", `/bookings/sessions/${first.id}/attendance`, mark)));
  expect((await call(tutor, "GET", `/bookings/sessions/${first.id}/attendance`)).marks).toHaveLength(3);
  await other.goto(`/tutor/sessions/${first.id}`);
  await other.getByRole("button", { name: "Bắt đầu buổi học" }).click();
  await expect(other.getByRole("heading", { name: "Đang học", exact: true })).toBeVisible();
  expect((await lesson(0)).lateMinutes).toBe(12);

  // It ends, the report takes off a break, and the learner reads it on the same page before confirming.
  await advance(Date.parse(first.endAt) + 1000);
  await other.goto(`/tutor/sessions/${first.id}`);
  await other.getByRole("button", { name: "Kết thúc buổi học" }).first().click();
  const dialog = other.getByRole("dialog");
  await dialog.getByLabel("Nội dung đã dạy").fill("Ôn hàm số bậc hai");
  await dialog.getByLabel(/gián đoạn/i).fill("10");
  for (const box of [dialog.getByLabel(/Lý do (nghỉ sớm|thiếu|buổi)/i), dialog.getByLabel(/lệch/i)]) if (await box.count()) await box.first().fill("Mất mạng 10 phút, bắt đầu muộn");
  await dialog.getByRole("button", { name: "Kết thúc buổi học" }).click();
  const reported = await until("the lesson to be reported", async () => { const s = await lesson(0); return s.status === "COMPLETED_PENDING_CONFIRM" && s; });
  expect(reported.reportedMinutes).toBeLessThan(120);
  await page.goto(`/learner/sessions/${first.id}`);
  await expect(page.getByRole("heading", { name: "Đọc báo cáo rồi xác nhận" })).toBeVisible();
  await expect(page.getByText("Ôn hàm số bậc hai").first()).toBeVisible();
  await page.getByRole("button", { name: "Xác nhận đã học" }).first().click();
  await until("the lesson to be confirmed", async () => (await lesson(0)).status === "CONFIRMED");

  // Nobody pressed start. Both said they were there, so the tutor hands the report in late.
  const second = await lesson(1);
  await advance(Date.parse(second.startAt) + MINUTE);
  for (const user of [tutor, learner]) await call(user, "POST", `/bookings/sessions/${second.id}/attendance`, { kind: "PRESENT", startAt: second.startAt });
  await advance(Date.parse(second.endAt) + MINUTE);
  await other.goto(`/tutor/sessions/${second.id}`);
  await expect(other.getByRole("heading", { name: "Nộp báo cáo muộn" })).toBeVisible();
  await other.getByLabel("Nội dung đã dạy").fill("Chữa đề, quên bấm bắt đầu");
  for (const box of [other.getByLabel(/lệch/i)]) if (await box.count()) await box.first().fill("Quên bấm bắt đầu");
  await other.getByRole("button", { name: "Nộp báo cáo muộn" }).click();
  await until("the late report", async () => (await lesson(1)).status === "COMPLETED_PENDING_CONFIRM");
  expect((await lesson(1)).startedAt).toBeNull();
  await page.goto(`/learner/sessions/${second.id}`);
  await page.getByRole("button", { name: "Xác nhận đã học" }).first().click();
  await until("the late lesson to be confirmed", async () => (await lesson(1)).status === "CONFIRMED");

  // The tutor cancels and the learner takes another time while both pages are open.
  const third = await lesson(2);
  await advance(Date.parse(third.startAt) - 50 * MINUTE);
  await page.goto(`/learner/sessions/${third.id}`);
  await other.goto(`/tutor/sessions/${third.id}`);
  await expect(other.getByRole("button", { name: "Tôi sẵn sàng" })).toBeVisible();
  await call(tutor, "POST", `/bookings/sessions/${third.id}/cancel`, { reason: "Bận đột xuất" });
  await back(page);
  await expect(page.getByRole("heading", { name: "Buổi này chưa có giờ mới" })).toBeVisible();
  const fromDate = await dayIn(1);
  const [free] = await call(learner, "GET", `/bookings/sessions/${third.id}/reschedule/free?fromDate=${fromDate}`);
  let date = fromDate;
  while ((new Date(`${date}T00:00:00Z`).getUTCDay() || 7) !== free.dayOfWeek) date = new Date(Date.parse(`${date}T00:00:00Z`) + 86_400_000).toISOString().slice(0, 10);
  await call(learner, "POST", `/bookings/sessions/${third.id}/reschedule`, { startAt: `${date}T${free.startTime.slice(0, 5)}:00+07:00` });
  // The tutor's tab still shows the old time: what it says must not count for the new one.
  await call(tutor, "POST", `/bookings/sessions/${third.id}/attendance`, { kind: "READY", startAt: third.startAt }, "SESSION_MOVED");
  await back(other);
  await expect(other.getByText(/Buổi học vừa đổi sang/)).toBeVisible();

  // The learner does not come: a note of a call is not a report, the report waits 15 minutes.
  const moved = (await call(learner, "GET", `/bookings/plans/${plan}`)).sessions.find((s: { id: string }) => s.id === third.id);
  await advance(Date.parse(moved.startAt) + MINUTE);
  await call(tutor, "POST", `/bookings/sessions/${third.id}/start`);
  await other.goto(`/tutor/sessions/${third.id}`);
  await other.getByLabel(/Kết quả/).fill("Gọi hai lần không nghe máy");
  await other.getByRole("button", { name: "Ghi lại" }).click();
  await expect(other.getByText(/Gọi hai lần không nghe máy/).first()).toBeVisible();
  expect((await call(tutor, "GET", `/bookings/sessions/${third.id}`)).status).toBe("IN_PROGRESS");
  await expect(other.getByRole("button", { name: /vắng/ })).toHaveCount(0);
  await advance(Date.parse(moved.startAt) + 17 * MINUTE);
  await other.goto(`/tutor/sessions/${third.id}`);
  await other.getByRole("button", { name: /vắng/ }).first().click();
  const logged = (await call(tutor, "GET", `/bookings/sessions/${third.id}/attendance`)).contacts[0].at;
  const absent = other.getByRole("dialog");
  await expect(absent.getByLabel("Lúc", { exact: true })).toHaveValue(new Date(Date.parse(logged) + 7 * 60 * MINUTE).toISOString().slice(11, 16)); // taken from the note
  await absent.getByPlaceholder(/Học viên trả lời thế nào/).fill("Gọi hai lần không nghe máy");
  await absent.getByRole("button", { name: "Báo vắng" }).click();
  await until("the absence", async () => (await call(tutor, "GET", `/bookings/sessions/${third.id}`)).status === "LEARNER_ABSENT_PENDING");
  await page.goto(`/learner/sessions/${third.id}`);
  await expect(page.getByRole("heading", { name: "Gia sư báo bạn vắng" })).toBeVisible();
  await call(learner, "POST", `/bookings/sessions/${third.id}/dispute`, { reason: "Tôi có mặt trong phòng học" });
  await back(page);
  await expect(page.getByRole("heading", { name: "Đang có vụ việc" })).toBeVisible();
  for (const p of [page, other]) { await p.setViewportSize({ width: 360, height: 800 }); expect(await fits(p)).toBe(true); }
});

test("a tutor is warned about the way between two homes and may still agree", async ({ page }) => {
  test.setTimeout(300_000);
  const [tutor, north, south] = [await newTutor("Gia sư đi lại"), await newUser("LEARNER"), await newUser("LEARNER")];
  const day = await dayIn(3);
  const dayOfWeek = new Date(`${day}T00:00:00Z`).getUTCDay() || 7;
  const at = (lat: number) => ({ ...HOME, lat, lng: 105.85 });
  // About 18 km between them, an hour of rest between the lessons.
  const first = await proposed(north, tutor, { mode: "OFFLINE", place: at(21.11), preferredSlots: [{ dayOfWeek, startTime: "09:00" }] }, day);
  await pay(north, first);
  const { plan: { id } } = await call(south, "POST", "/bookings/plans", {
    tutorId: tutor.id, subjectCode: "TOAN", levelCode: "THPT", mode: "OFFLINE", sessionsPerWeek: 1, startDate: day, weeks: 4, preferredSlots: [{ dayOfWeek, startTime: "12:00" }], place: at(20.95),
  });
  await signIn(page, tutor.login);
  await page.goto(`/tutor/plans/${id}`);
  await expect(page.getByText("Có thể không kịp di chuyển")).toBeVisible();
  await expect(page.getByText(/cách nhau 60 phút, đi khoảng \d+ phút/).first()).toBeVisible();
  await expect(page.locator("main")).not.toContainText("Lý Thái Tổ");
  await page.getByRole("button", { name: "Gửi kế hoạch cho học sinh" }).click();
  await expect(page.getByText("Chờ học sinh thanh toán")).toBeVisible();
});

test("a free trial lesson from the profile to the request for a real course", async ({ page, browser }) => {
  test.setTimeout(420_000);
  const [tutor, learner] = [await newTutor("Gia sư học thử"), await newUser("LEARNER")];
  await call(learner, "PUT", "/identity/me/basics", { fullName: "Trần Học Thử", phone: "0912345678" });
  const other = await open(browser, tutor);
  await signIn(page, learner.login);
  await page.goto(`/tutors/${tutor.id}`);
  await expect(page.getByRole("button", { name: "Đặt lịch học" }).first()).toBeVisible();
  await expect(page.getByRole("button", { name: /Học thử/ })).toHaveCount(0); // not until the tutor agrees to it
  await other.goto("/tutor/availability");
  await other.getByRole("switch", { name: "Nhận yêu cầu học thử 60 phút" }).click();
  await until("the switch", async () => (await call(tutor, "GET", "/bookings/trials/settings")).open);

  await page.reload();
  await page.getByRole("button", { name: "Học thử miễn phí 60 phút" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByRole("button", { name: "Trực tuyến" }).or(dialog.getByRole("button", { name: "Online" })).first().click();
  await dialog.getByRole("button", { name: "Gửi yêu cầu học thử" }).click();
  await expect(dialog.getByText("Chọn một giờ học thử.")).toBeVisible();
  await dialog.getByRole("button", { name: /^\d\d:\d\d$/ }).first().click();
  await dialog.getByRole("button", { name: "Gửi yêu cầu học thử" }).click();
  await expect(page).toHaveURL(/\/learner\/trials\//);
  const id = page.url().split("/").pop()!;
  await expect(page.getByRole("heading", { level: 1 })).toContainText("Học thử");

  await other.goto("/tutor/requests?tab=hoc-thu");
  await other.getByRole("link", { name: /Trần Học Thử/ }).click();
  await other.getByLabel(/Link học online/).fill(ROOM);
  await other.getByRole("button", { name: "Nhận buổi học thử" }).click();
  await until("the trial to be accepted", async () => (await call(learner, "GET", `/bookings/trials/${id}`)).status === "ACCEPTED");
  await back(page);
  await expect(page.getByRole("link", { name: "Vào lớp học" })).toHaveAttribute("href", ROOM);
  const trial = await call(learner, "GET", `/bookings/trials/${id}`);
  // Somebody else's trial is not theirs to read, and its hour is taken for a course.
  const stranger = await newUser("LEARNER");
  await expect(call(stranger, "GET", `/bookings/trials/${id}`)).rejects.toThrow(/40[34]/);
  await page.goto(`/learner/schedule?xem=ngay&ngay=${new Date(Date.parse(trial.startAt) + 7 * 60 * MINUTE).toISOString().slice(0, 10)}`);
  await expect(page.getByRole("heading", { name: "Học thử trong tuần" })).toBeVisible();

  await advance(Date.parse(trial.endAt) + MINUTE);
  await until("the trial to be over", async () => (await call(learner, "GET", `/bookings/trials/${id}`)).status === "DONE");
  await other.goto(`/tutor/trials/${id}`);
  await other.getByLabel("Bạn viết").fill("Em nắm chắc đại số, nên luyện thêm hình.");
  await other.getByRole("button", { name: "Gửi phản hồi" }).click();
  await expect(other.getByRole("button", { name: "Lưu bản sửa" })).toBeVisible();
  await page.goto(`/learner/trials/${id}`);
  await expect(page.getByText("Em nắm chắc đại số, nên luyện thêm hình.")).toBeVisible();
  for (const p of [page, other]) { await p.setViewportSize({ width: 360, height: 800 }); expect(await fits(p)).toBe(true); await p.setViewportSize({ width: 1280, height: 900 }); }
  await page.getByRole("button", { name: "Đăng ký học chính thức" }).click();
  await expect(page).toHaveURL(new RegExp(`/tutors/${tutor.id}`));
  await expect(page.getByRole("dialog")).toBeVisible();
  // Nothing was booked or charged for it, and the one trial is used.
  expect(await call(learner, "GET", "/bookings/plans/me")).toEqual([]);
  expect((await call(learner, "GET", `/bookings/trials/tutors/${tutor.id}`)).barredBy).toBe("TRIAL_USED");
});

test("a lesson in person on two phones, by keyboard, with a slow and a lost connection", async ({ page, browser }) => {
  test.setTimeout(420_000);
  const [tutor, learner] = [await newTutor("Gia sư tới nhà"), await newUser("LEARNER")];
  const plan = await proposed(learner, tutor, { mode: "OFFLINE", place: HOME });
  await pay(learner, plan);
  const lesson = async () => (await call(learner, "GET", `/bookings/plans/${plan}`)).sessions[0];
  const s = await lesson();
  await signIn(page, learner.login);
  const other = await open(browser, tutor);
  for (const p of [page, other]) await p.setViewportSize({ width: 360, height: 800 });
  const press = async (p: Page, name: string) => { const button = p.getByRole("button", { name, exact: true }).first(); await button.focus(); await p.keyboard.press("Enter"); };
  const marks = async () => (await call(tutor, "GET", `/bookings/sessions/${s.id}/attendance`)).marks;

  // At the door. The learner's connection drops while they say so: nothing is written, and the second press counts once.
  await advance(Date.parse(s.startAt) - 10 * MINUTE);
  await page.goto(`/learner/sessions/${s.id}`);
  await other.goto(`/tutor/sessions/${s.id}`);
  await expect(other.getByText(/12 Lý Thái Tổ/).first()).toBeVisible();
  await expect(other.getByRole("link", { name: "Chỉ đường" })).toHaveAttribute("href", /google\.com\/maps/);
  await expect(page.getByRole("link", { name: "Vào lớp học" })).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Tôi đã có mặt" })).toBeVisible();
  await page.context().setOffline(true);
  await press(page, "Tôi đã có mặt");
  await expect(page.getByRole("alert").filter({ hasText: /\S/ }).first()).toBeVisible();
  expect(await marks()).toHaveLength(0);
  await page.context().setOffline(false);
  await press(page, "Tôi đã có mặt");
  await expect(page.getByText(/Có mặt lúc/)).toHaveCount(1);

  // Every request of the tutor takes two seconds: a second Enter while it is on its way adds nothing.
  await other.route("**/bff/**", async (route) => { await new Promise((r) => setTimeout(r, 2000)); await route.continue(); });
  await press(other, "Tôi đã có mặt");
  await other.keyboard.press("Enter");
  await expect(other.getByText(/Có mặt lúc/)).toHaveCount(2, { timeout: 20_000 });
  expect(await marks()).toHaveLength(2);
  await other.unroute("**/bff/**");

  await advance(Date.parse(s.startAt));
  await other.reload();
  await press(other, "Bắt đầu buổi học");
  await expect(other.getByRole("heading", { name: "Đang học", exact: true })).toBeVisible();
  expect((await lesson()).lateMinutes ?? 0).toBe(0);

  await advance(Date.parse(s.endAt));
  await other.reload();
  await press(other, "Kết thúc buổi học");
  const dialog = other.getByRole("dialog");
  await dialog.getByLabel("Nội dung đã dạy").fill("Hệ thức lượng trong tam giác");
  await dialog.getByRole("button", { name: "Kết thúc buổi học" }).focus();
  await other.keyboard.press("Enter");
  await until("the lesson to be reported", async () => (await lesson()).status === "COMPLETED_PENDING_CONFIRM");

  // From the period there is no confirming without the report: it leads to the lesson.
  await page.goto(`/learner/plans/${plan}?session=${s.id}`);
  await expect(page.getByRole("button", { name: "Xác nhận đã học" })).toHaveCount(0);
  await page.getByRole("link", { name: "Đọc báo cáo và xác nhận" }).first().press("Enter");
  await expect(page).toHaveURL(new RegExp(`/learner/sessions/${s.id}`));
  await expect(page.getByText("Hệ thức lượng trong tam giác").first()).toBeVisible();
  await call(learner, "POST", `/bookings/sessions/${s.id}/confirm`, undefined, "REPORT_CHANGED");
  await press(page, "Xác nhận đã học");
  await until("the lesson to be confirmed", async () => (await lesson()).status === "CONFIRMED");
  await call(learner, "POST", `/bookings/sessions/${s.id}/confirm?reportVersion=1`, undefined, "INVALID_STATUS"); // accepted and counted once
  expect((await call(tutor, "GET", "/tutors/me/exp")).view.stats.taughtSessions).toBe(1);
  for (const p of [page, other]) expect(await fits(p)).toBe(true);
});
