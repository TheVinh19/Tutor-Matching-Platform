import { expect, test } from "@playwright/test";
import { advance, call, demo, newTutor, newUser, pay, proposed, signIn, until } from "./helpers";

test("a shared phone holds EXP until the admin decides, and a test period counts for nothing", async ({ page }) => {
  test.setTimeout(240_000);
  const phone = `08${String(Date.now()).slice(-8)}`;
  const [tutor, learner, admin] = [await newTutor("Gia sư chung số"), await newUser("LEARNER", phone), await demo("admin")];
  await call(tutor, "PUT", "/identity/me/phone", { phone });
  const plan = await proposed(learner, tutor);
  await pay(learner, plan);
  const { sessions: [first] } = await call(learner, "GET", `/bookings/plans/${plan}`);
  await advance(Date.parse(first.startAt) + 1000);
  await call(tutor, "POST", `/bookings/sessions/${first.id}/start`);
  await advance(Date.parse(first.endAt) + 1000);
  await call(tutor, "POST", `/bookings/sessions/${first.id}/complete`, { report: { content: "Ôn hàm số", actualStart: first.startAt, actualEnd: first.endAt } });
  await call(learner, "POST", `/bookings/sessions/${first.id}/confirm`);
  const exp = async () => (await call(tutor, "GET", "/tutors/me/exp")).view;
  expect(await exp()).toMatchObject({ exp: 0, verifying: true, stats: { taughtSessions: 1 } });

  await signIn(page, admin.login);
  await page.goto("/admin/ranks");
  await page.getByRole("button", { name: /Gia sư chung số/ }).filter({ hasText: "Đang xác minh" }).first().click();
  const flag = page.getByRole("article", { name: "Dùng chung số điện thoại" });
  await expect(flag.getByText(/Gia sư và 1 học viên dùng chung số điện thoại/)).toBeVisible();
  await expect(flag.getByText(/Toán THPT · học viên/)).toBeVisible();
  await expect(page.getByText(phone)).toHaveCount(0);
  await flag.getByRole("button", { name: "Gỡ dấu hiệu, cộng đủ EXP" }).click();
  await flag.getByLabel("Vì sao không phải gian lận?").fill("Phụ huynh nhập nhầm số của gia sư");
  await flag.getByRole("button", { name: "Gửi", exact: true }).click();
  await expect(flag.getByText("Đã gỡ", { exact: true })).toBeVisible();
  await until("the EXP to be added", async () => (await exp()).exp === 10);

  await page.getByRole("button", { name: "Đánh dấu kỳ thử" }).click();
  await page.getByLabel("Vì sao đây là kỳ thử?").fill("Đơn chạy thử");
  await page.getByRole("button", { name: "Gửi", exact: true }).click();
  await expect(page.getByText("Kỳ thử", { exact: true })).toBeVisible();
  for (let i = 0; i < 2; i++) expect(await exp()).toMatchObject({ exp: 0, verifying: false, stats: { taughtSessions: 0, distinctLearners: 0 } });
  expect((await call(null, "GET", `/tutors/${tutor.id}`)).taughtSessions).toBe(0);
  expect((await call(learner, "GET", `/bookings/plans/${plan}`)).plan.status).toBe("CONFIRMED");
});
