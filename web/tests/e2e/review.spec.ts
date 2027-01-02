import { expect, test } from "@playwright/test";
import { advance, call, exam, newTutor, newUser, now, pay, proposed, signIn } from "./helpers";

test("a learner who asks for it is told at six how many questions to review", async ({ page }) => {
  test.setTimeout(240_000);
  const tutor = await newTutor("Gia sư nhắc ôn"), learner = await newUser("LEARNER");
  const plan = await proposed(learner, tutor);
  await pay(learner, plan);
  const examId = await exam(tutor, plan, "Bài có câu sai");
  const { attemptId } = await call(learner, "POST", `/assessments/exams/${examId}/start`);
  await call(learner, "POST", `/assessments/exams/${examId}/attempts/${attemptId}/submit`, { answers: [] });

  await page.setViewportSize({ width: 360, height: 760 });
  await signIn(page, learner.login);
  await page.goto("/learner/mistakes");
  const remind = page.getByRole("checkbox", { name: /Nhắc tôi lúc 18:00/ });
  await expect(remind).not.toBeChecked();
  await remind.click();
  await expect(remind).toBeChecked();
  await page.reload();
  await expect(remind).toBeChecked();
  await page.getByLabel(/^Trạng thái/).selectOption("Cần ôn hôm nay");
  await expect(page.getByText("Không có câu nào khớp bộ lọc.")).toBeVisible();

  await advance((await now()) + 2 * 86_400_000);
  await page.goto("/learner/notifications");
  const notice = page.getByText("Bạn có 4 câu cần ôn").first();
  await expect(notice).toBeVisible();
  await page.screenshot({ path: ".next/e2e/review-notice.png", fullPage: true });
  await page.getByRole("link", { name: "Xem câu cần ôn" }).first().click();
  await expect(page).toHaveURL(/learner\/mistakes\?trang-thai=DUE/);
  await expect(page.getByRole("list", { name: "Câu trong sổ tay" }).getByRole("listitem")).toHaveCount(4);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true);
  await page.screenshot({ path: ".next/e2e/review-phone.png", fullPage: true });
  await remind.click(); // the next jumps of the clock need not stop for it
  await expect(remind).not.toBeChecked();
});
