import { expect, test, type Page } from "@playwright/test";
import { call, exam, newTutor, newUser, pay, proposed, signIn } from "./helpers";

const fits = (page: Page) => page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth);

test("questions that went wrong come into the notebook, are practised again and lead back to where they were", async ({ page }) => {
  test.setTimeout(240_000);
  const tutor = await newTutor("Gia sư sổ tay"), learner = await newUser("LEARNER");
  const plan = await proposed(learner, tutor);
  await pay(learner, plan);
  const examId = await exam(tutor, plan, "Bài có câu sai");

  await page.setViewportSize({ width: 360, height: 760 });
  await signIn(page, learner.login);
  await page.goto("/learner/mistakes");
  await expect(page.getByText("Chưa có câu sai nào.")).toBeVisible();

  // The right option is B; the last question is right.
  const { attemptId, items } = await call(learner, "POST", `/assessments/exams/${examId}/start`);
  await call(learner, "POST", `/assessments/exams/${examId}/attempts/${attemptId}/submit`, { answers: items.map((i: { position: number; version: number }, n: number) => ({ position: i.position, choice: n === 3 ? "B" : "A", baseVersion: i.version })) });

  await page.reload();
  const lines = page.getByRole("list", { name: "Câu trong sổ tay" }).getByRole("listitem");
  await expect(lines).toHaveCount(3);
  await expect(page.getByText("3 câu sai · 0 đã nắm vững")).toBeVisible();
  await expect(lines.first()).toContainText("Chưa khắc phục");
  await expect(lines.first()).toContainText("Sai 1 lần");
  expect(await fits(page)).toBe(true);
  await page.screenshot({ path: ".next/e2e/mistakes-phone.png", fullPage: true });

  // A filter is in the address and may leave nothing.
  await page.getByLabel(/^Trạng thái/).selectOption("MASTERED");
  await expect(page.getByText("Không có câu nào khớp bộ lọc.")).toBeVisible();
  await expect(page).toHaveURL(/trang-thai=MASTERED/);
  await page.getByLabel(/^Trạng thái/).selectOption("");

  // One question: a note, and the way back to it in the exam.
  await page.getByRole("link", { name: "Số nào bằng 3 + 1?" }).click();
  await expect(page.getByText("Hiện đúng 0 lần liên tiếp.")).toBeVisible();
  await page.getByLabel("Ghi chú của bạn").fill("Cộng thiếu 1");
  await page.getByRole("button", { name: "Lưu ghi chú" }).click();
  await expect(page.getByText("Đã lưu ghi chú")).toBeVisible();
  expect(await fits(page)).toBe(true);
  await page.screenshot({ path: ".next/e2e/mistake-phone.png", fullPage: true });
  await page.getByRole("link", { name: "Mở bài gốc" }).click();
  await expect(page).toHaveURL(new RegExp(`/learner/exams/${examId}\\?luot=1#q3$`));
  await expect(page.locator("#q3")).toBeInViewport();
  await page.goBack();
  await expect(page.getByLabel("Ghi chú của bạn")).toHaveValue("Cộng thiếu 1");

  // Two of them again in a session, one of them right this time.
  await page.goto("/learner/mistakes");
  await page.getByLabel("Chọn câu: Số nào bằng 1 + 1?").check();
  await page.getByLabel("Chọn câu: Số nào bằng 3 + 1?").check();
  await page.getByRole("button", { name: "Luyện 2 câu đã chọn" }).click();
  await expect(page).toHaveURL(/learner\/practice\//);
  const text = await page.getByText(/Số nào bằng \d \+ 1\?/).textContent(), n = Number(/bằng (\d)/.exec(text!)![1]);
  await page.getByRole("radio", { name: new RegExp(`^[A-D]\\.\\s*${n + 1}$`) }).click();
  await page.getByRole("button", { name: "Trả lời" }).click();
  await expect(page.getByText("Đúng", { exact: true })).toBeVisible();

  // The session is not over, so the next wish leads back to it.
  await page.goto("/learner/mistakes");
  await expect(lines.filter({ hasText: text! })).toContainText("Đang luyện");
  await page.getByRole("button", { name: "Luyện 3 câu trên trang này" }).click();
  await expect(page.getByText(/Bạn còn một phiên luyện môn này chưa xong/)).toBeVisible();
  await page.getByRole("link", { name: "Mở phiên luyện" }).click();
  await expect(page.getByText("Đã làm 1/2")).toBeVisible();
});
