import { expect, test } from "@playwright/test";
import { advance, call, demo, newTutor, newUser, pay, proposed, signIn, until } from "./helpers";

const MINUTE = 60_000;

test("a short lesson is made up later, or refunded for the minutes that are missing", async ({ page }) => {
  test.setTimeout(420_000);
  const [tutor, learner, admin] = [await newTutor("Gia sư báo cáo"), await newUser("LEARNER"), await demo("admin")];
  const plan = await proposed(learner, tutor);
  await pay(learner, plan);
  const lesson = async (i: number) => (await call(learner, "GET", `/bookings/plans/${plan}`)).sessions[i];
  const start = async (i: number) => {
    const s = await lesson(i);
    await advance(Date.parse(s.startAt) + 1000);
    await call(tutor, "POST", `/bookings/sessions/${s.id}/start`);
    return s;
  };
  const dialog = page.getByRole("dialog");

  // 90 minutes, reported when the tutor ends the lesson.
  const first = await start(0);
  await advance(Date.parse(first.startAt) + 90 * MINUTE + 1000);
  await signIn(page, tutor.login);
  await page.goto(`/tutor/sessions/${first.id}`);
  await page.getByRole("button", { name: "Kết thúc buổi học" }).first().click();
  await expect(dialog.getByText("Thực học 90 phút, thiếu 30 phút so với 120 phút.")).toBeVisible();
  await dialog.getByLabel("Nội dung đã dạy").fill("Ôn phương trình bậc hai");
  await dialog.getByLabel("Lý do nghỉ sớm").fill("Học viên xin nghỉ sớm, hẹn bù buổi sau");
  await dialog.getByRole("button", { name: "Kết thúc buổi học" }).click();
  await until("the lesson to be reported", async () => (await lesson(0)).reportedMinutes === 90);
  await expect(dialog).toBeHidden();

  // The tutor offers to make up for it, the learner agrees.
  const open = async (id: string) => {
    const row = page.locator(`#buoi-${id}`);
    // The page scrolls to the lesson and focuses it right after it loads, which closes a menu opened that early.
    await expect(async () => {
      await row.getByRole("button", { name: /Thao tác khác/ }).click({ timeout: 2_000 });
      await page.getByRole("menuitem", { name: "Báo cáo buổi học" }).click({ timeout: 2_000 });
    }).toPass();
  };
  await open(first.id);
  await dialog.getByRole("button", { name: "Hẹn dạy bù" }).click();
  await expect(dialog.getByText("Chờ học viên trả lời")).toBeVisible();
  await signIn(page, learner.login);
  await page.goto(`/learner/sessions/${first.id}`);
  await open(first.id);
  await dialog.getByRole("button", { name: "Đồng ý", exact: true }).click();
  await expect(dialog.getByText("Đã hẹn")).toBeVisible();
  await call(learner, "POST", `/bookings/sessions/${first.id}/confirm`);

  // 150 minutes: the learner confirms the 30.
  const second = await start(1);
  const end = Date.parse(second.startAt) + 150 * MINUTE;
  await advance(end + 1000);
  await call(tutor, "POST", `/bookings/sessions/${second.id}/complete`, { report: { content: "Ôn và bù 30 phút", actualStart: second.startAt, actualEnd: new Date(end).toISOString() } });
  await page.goto(`/learner/sessions/${first.id}`);
  await open(first.id);
  await dialog.getByRole("button", { name: "Xác nhận đã được bù" }).click();
  await expect(dialog.getByText("Đã bù")).toBeVisible();
  await expect(dialog.getByText("Còn thiếu")).toHaveCount(0);
  await call(learner, "POST", `/bookings/sessions/${second.id}/confirm`);

  // 90 minutes again and nothing arranged: the learner asks, the admin refunds 30 of 120.
  const third = await start(2);
  await advance(Date.parse(third.startAt) + 90 * MINUTE + 1000);
  await call(tutor, "POST", `/bookings/sessions/${third.id}/complete`, {
    earlyEndBy: "TUTOR", earlyEndNote: "Gia sư bận việc", report: { content: "Chữa đề", actualStart: third.startAt, actualEnd: new Date(Date.parse(third.startAt) + 90 * MINUTE).toISOString() },
  });
  await page.goto(`/learner/sessions/${third.id}`);
  await open(third.id);
  await dialog.getByRole("button", { name: "Yêu cầu kiểm tra" }).click();
  await dialog.getByRole("textbox").fill("Gia sư nghỉ sớm 30 phút, không hẹn bù");
  await dialog.getByRole("button", { name: "Gửi" }).click();
  const { caseInfo } = await until("the case", async () => call(learner, "GET", `/bookings/sessions/${third.id}/case`).catch(() => null));

  await signIn(page, admin.login);
  await page.goto(`/admin/cases?case=${caseInfo.id}`);
  await page.getByRole("button", { name: "Thiếu giờ do gia sư" }).click();
  await page.getByLabel("Số phút thiếu được hoàn").fill("30");
  await page.getByLabel("Căn cứ kết luận").fill("Báo cáo của gia sư ghi 90 phút");
  const untold = page.getByRole("checkbox");
  if (await untold.count()) await untold.first().check();
  await page.getByRole("button", { name: "Lưu kết luận" }).click();
  await until("the lesson to be judged", async () => (await lesson(2)).status === "PARTIAL_REFUND");
  const refund = await until("the refund", async () => (await call(learner, "GET", `/payments/plans/${plan}/charge`)).refunds?.find((r: any) => r.reason === "SHORT"));
  expect(refund.amount).toBe((await lesson(2)).price * 30 / 120);

  await signIn(page, learner.login);
  await page.goto(`/learner/sessions/${third.id}`);
  await expect(page.locator(`#buoi-${third.id}`).getByText("Đã học, hoàn một phần")).toBeVisible();
  await page.setViewportSize({ width: 390, height: 844 });
  await open(third.id);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
});
