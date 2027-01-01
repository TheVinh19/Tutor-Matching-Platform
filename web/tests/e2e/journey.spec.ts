import { expect, test, type Page } from "@playwright/test";
import { advance, call, confirmLesson, demo, draftTutor, loginAs, mailTo, newUser, now, pay, signIn, until, type User } from "./helpers";

/** The demo's own password, of infra/e2e.env. */
const PASSWORD = "Demo@12345";
const DAY = 86_400_000;
const money = (n: number) => new RegExp(n.toLocaleString("vi-VN").replaceAll(".", "\\."));
const notices = async (user: User) => (await call<{ type: string }[]>(user, "GET", "/notifications/me")).map((n) => n.type);

async function register(page: Page): Promise<User> {
  const username = `hv${Date.now().toString(36)}`, email = `${username}@example.test`;
  await page.goto("/register?role=LEARNER");
  await page.getByLabel("Email").fill(email);
  await page.getByLabel("Tên đăng nhập").fill(username);
  await page.getByLabel("Mật khẩu", { exact: true }).fill(PASSWORD);
  await page.getByLabel("Nhập lại mật khẩu").fill(PASSWORD);
  await page.locator("form").getByRole("button", { name: /tài khoản|Đăng ký/ }).last().click();
  await expect(page).toHaveURL(/verify-email/);
  await page.getByRole("textbox").last().fill(/\b\d{6}\b/.exec((await mailTo(email)).Text)![0]);
  await page.getByRole("button", { name: /Xác minh|Xác nhận/ }).first().click();
  await expect(page).toHaveURL(/\/learner/); // the page goes there by itself, which would cut off the next navigation
  await page.waitForLoadState("networkidle");
  return loginAs(email);
}

test("a period from the first visit to the tutor's payout, seen by each role", async ({ page, browser }) => {
  test.setTimeout(600_000);
  const name = `Gia sư hành trình ${Date.now().toString(36)}`;
  const [tutor, admin, support] = [await draftTutor(name), await demo("admin"), await demo("support")];
  const open = async (user: User) => {
    const p = await (await browser.newContext({ locale: "vi-VN", timezoneId: "Asia/Ho_Chi_Minh", viewport: { width: 1280, height: 900 } })).newPage();
    await signIn(p, user.login);
    return p;
  };

  // The tutor sends the profile, the admin approves it, and only then can learners find it.
  const tutorPage = await open(tutor);
  await tutorPage.goto("/tutor/teaching-profile?muc=kiem-tra");
  await tutorPage.getByRole("button", { name: "Gửi hồ sơ để duyệt" }).click();
  await until("the profile to be sent", async () => (await call(tutor, "GET", "/tutors/me/profile")).status === "PENDING");
  await expect(call(null, "GET", `/tutors/${tutor.id}`)).rejects.toThrow(/404/);
  const adminPage = await open(admin);
  await adminPage.goto(`/admin/profiles/${tutor.id}`);
  await call(admin, "POST", "/tutors/admin/subjects/approve", { accountId: tutor.id, subjectCode: "TOAN", levelCodes: ["THPT"] });
  const { videos } = await call(admin, "GET", `/tutors/admin/profiles/${tutor.id}/extras`);
  await call(admin, "POST", `/tutors/admin/videos/${videos[0].id}/approve`);
  await adminPage.reload();
  await adminPage.getByRole("button", { name: "Duyệt hồ sơ" }).click();
  await until("the profile to be public", async () => call(null, "GET", `/tutors/${tutor.id}`).catch(() => null));
  await call(tutor, "PUT", "/bookings/availability/me", { windows: [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, startTime: "08:00", endTime: "22:00" })) });
  await call(tutor, "PUT", "/payments/tutor/payout-account", { bankCode: "VCB", accountNo: "0123456789", holder: "GIA SU HANH TRINH" });

  // The learner registers, finds the tutor and asks for a period of one lesson a week.
  const learner = await register(page);
  await page.goto(`/tutors?subjects=TOAN&level=THPT`);
  await expect(page.getByRole("button", { name: "Tìm gia sư" })).toBeVisible();
  await page.goto(`/tutors/${tutor.id}`);
  await expect(page.getByRole("heading", { name }).first()).toBeVisible();
  await page.getByRole("button", { name: "Đặt lịch học" }).first().click();
  const dialog = page.getByRole("dialog");
  await dialog.getByText("Trực tuyến", { exact: true }).or(dialog.getByText("Online", { exact: true })).first().click();
  await dialog.getByRole("button", { name: "Tiếp tục" }).click();
  await dialog.getByText("1 buổi", { exact: true }).click();
  await dialog.getByRole("button", { name: "Tiếp tục" }).click();
  await dialog.getByRole("button", { name: /Chủ nhật/ }).first().press("Enter");
  await dialog.getByRole("button", { name: "Tiếp tục" }).click();
  await dialog.getByRole("button", { name: "Gửi yêu cầu học" }).click();
  await expect(dialog.getByText("Đã gửi yêu cầu học")).toBeVisible();
  const [{ id: plan }] = await call(tutor, "GET", "/bookings/plans/me");
  await tutorPage.goto(`/tutor/plans/${plan}`);
  await tutorPage.getByRole("button", { name: "Gửi kế hoạch cho học sinh" }).click();
  await expect(tutorPage.getByText("Chờ học sinh thanh toán")).toBeVisible();
  await pay(learner, plan);
  await page.goto(`/learner/plans/${plan}/payment`);
  const charge = await call(learner, "GET", `/payments/plans/${plan}/charge`);
  await expect(page.getByText(money(charge.amount)).first()).toBeVisible();

  // Every lesson is taught and confirmed, the first one with buttons on both sides.
  const { sessions } = await call(learner, "GET", `/bookings/plans/${plan}`);
  expect(sessions.reduce((n: number, s: { price: number }) => n + s.price, 0)).toBe(charge.amount);
  for (const [i, s] of sessions.entries()) {
    await advance(Date.parse(s.startAt) + 1000);
    if (i === 0) {
      await tutorPage.goto(`/tutor/sessions/${s.id}`);
      await tutorPage.getByRole("button", { name: "Bắt đầu buổi học" }).first().click();
      await until("the lesson to start", async () => (await call(tutor, "GET", `/bookings/sessions/${s.id}`)).status === "IN_PROGRESS");
    } else await call(tutor, "POST", `/bookings/sessions/${s.id}/start`);
    await advance(Date.parse(s.endAt) + 1000);
    if (i === 0) {
      await tutorPage.goto(`/tutor/sessions/${s.id}`);
      await tutorPage.getByRole("button", { name: "Kết thúc buổi học" }).first().click();
      await tutorPage.getByRole("dialog").getByLabel("Nội dung đã dạy").fill("Ôn hàm số bậc hai");
      await tutorPage.getByRole("dialog").getByRole("button", { name: "Kết thúc buổi học" }).click();
      await until("the lesson to end", async () => (await call(tutor, "GET", `/bookings/sessions/${s.id}`)).status === "COMPLETED_PENDING_CONFIRM");
      await page.goto(`/learner/sessions/${s.id}`);
      await page.getByRole("button", { name: "Xác nhận đã học" }).first().click();
      await until("the lesson to be confirmed", async () => (await call(learner, "GET", `/bookings/sessions/${s.id}`)).status === "CONFIRMED");
    } else {
      await call(tutor, "POST", `/bookings/sessions/${s.id}/complete`, { report: { content: "Buổi học theo kế hoạch", actualStart: s.startAt, actualEnd: s.endAt } });
      await confirmLesson(learner, s.id);
    }
  }

  // The period closes by itself; the learner writes a review that everybody can read.
  const closed = async () => (await call(learner, "GET", `/bookings/plans/${plan}`)).plan.status === "HOAN_TAT_NGHIA_VU";
  for (let i = 0; i < 5 && !await closed(); i++) await advance(await now() + DAY);
  expect(await closed()).toBe(true);
  await page.goto(`/learner/plans/${plan}`);
  if (!await page.getByLabel("Nội dung nhận xét").isVisible()) await page.getByRole("tab", { name: /Nhận xét|Tổng quan/ }).first().click().catch(() => {});
  await page.getByLabel("Nội dung nhận xét").fill("Gia sư dạy dễ hiểu, đúng giờ, bài tập vừa sức.");
  await page.getByRole("button", { name: "Gửi nhận xét" }).click();
  await expect(page.getByText("Cảm ơn bạn đã gửi nhận xét.")).toBeVisible();
  await page.goto(`/tutors/${tutor.id}`);
  await expect(page.getByText("Gia sư dạy dễ hiểu, đúng giờ").first()).toBeVisible();

  // Payday: the tutor, the admin and the learner's invoice tell the same amounts.
  const last = Date.parse(sessions.at(-1).endAt);
  const vn = new Date(last + 7 * 3_600_000);
  for (let month = 1; month <= 2; month++) {
    const payday = Date.UTC(vn.getUTCFullYear(), vn.getUTCMonth() + month, 10) - 7 * 3_600_000 + 60_000;
    if (payday > await now()) await advance(payday);
  }
  const income = await until("the payout", async () => {
    const i = await call(tutor, "GET", "/payments/tutor/income");
    return i.funds.every((f: { status: string }) => f.status === "PAID_OUT") && i;
  });
  expect(income.funds).toHaveLength(sessions.length);
  const paid = income.funds.reduce((n: number, f: { tutorAmount: number }) => n + f.tutorAmount, 0);
  expect(paid).toBe(charge.amount * 0.85);
  await tutorPage.goto("/tutor/income");
  await expect(tutorPage.getByText(money(paid)).first()).toBeVisible();
  await adminPage.goto(`/admin/finance/charges/${charge.id}`);
  await expect(adminPage.getByText(money(charge.amount)).first()).toBeVisible();
  const batches = await call(admin, "GET", "/payments/admin/payout-batches");
  const details = await Promise.all(batches.map((b: { id: string }) => call(admin, "GET", `/payments/admin/payout-batches/${b.id}`)));
  const mine = details.flatMap((d) => d.payouts).filter((p: { tutorId: string }) => p.tutorId === tutor.id);
  expect(mine.reduce((n: number, p: { amount: number }) => n + p.amount, 0)).toBe(paid);
  await adminPage.goto(`/admin/payouts?batch=${batches[details.findIndex((d) => d.payouts.includes(mine[0]))].id}`);
  await expect(adminPage.getByText("GIA SU HANH TRINH").first()).toBeVisible();

  // The same plan for four people.
  expect(await notices(learner)).toEqual(expect.arrayContaining(["PAYMENT_RECEIVED", "PLAN_CONFIRMED"]));
  expect(await notices(tutor)).toEqual(expect.arrayContaining(["PLAN_CONFIRMED"]));
  const stranger = await newUser("LEARNER");
  for (const path of [`/bookings/plans/${plan}`, `/payments/plans/${plan}/charge`, `/payments/plans/${plan}/funds`]) await expect(call(stranger, "GET", path)).rejects.toThrow(/40[34]/);
  await expect(call(learner, "GET", "/payments/tutor/income")).rejects.toThrow(/403/);
  for (const user of [learner, tutor, support]) await expect(call(user, "GET", "/payments/admin/payout-batches")).rejects.toThrow(/403/);
});
