import { expect, test, type Page } from "@playwright/test";
import { call, exam, newTutor, newUser, pay, proposed, signIn } from "./helpers";

const fits = (page: Page) => page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth);

/** With the sample AI: what it says is not judged here, only how it is shown and counted. */
test("AI says what may have gone wrong and a session of similar questions counts once", async ({ page }) => {
  test.setTimeout(240_000);
  const tutor = await newTutor("Gia sư câu tương tự"), learner = await newUser("LEARNER");
  const plan = await proposed(learner, tutor);
  await pay(learner, plan);
  const examId = await exam(tutor, plan, "Bài có câu sai");
  const { attemptId, items } = await call(learner, "POST", `/assessments/exams/${examId}/start`);
  await call(learner, "POST", `/assessments/exams/${examId}/attempts/${attemptId}/submit`, { answers: items.map((i: { position: number; version: number }, n: number) => ({ position: i.position, choice: n === 0 ? "A" : "B", baseVersion: i.version })) });

  await page.setViewportSize({ width: 360, height: 760 });
  await signIn(page, learner.login);
  await page.goto("/learner/mistakes");
  await page.getByRole("link", { name: "Số nào bằng 1 + 1?" }).click();

  // Without the learner's own work there are only guesses, and a question back.
  await page.getByRole("button", { name: "Nhờ AI tìm chỗ sai" }).click();
  await page.getByRole("button", { name: "Nhờ AI phân tích" }).click();
  await expect(page.getByText("Có thể bạn", { exact: true })).toBeVisible({ timeout: 30_000 });
  await expect(page.getByText("Trong bài bạn viết")).toHaveCount(0);
  await expect(page.getByText("Mô phỏng").first()).toBeVisible();

  await page.getByRole("button", { name: "Hỏi AI lần nữa" }).click();
  await page.getByLabel(/^Bạn đã làm thế nào/).fill("1 + 1 = 1");
  await page.getByRole("button", { name: "Nhờ AI phân tích" }).click();
  await expect(page.getByText("Trong bài bạn viết", { exact: true })).toBeVisible({ timeout: 30_000 });
  expect(await fits(page)).toBe(true);
  await page.screenshot({ path: ".next/e2e/mistake-ai-phone.png", fullPage: true });

  await page.getByRole("button", { name: "5 câu tương tự" }).click();
  await expect(page).toHaveURL(/learner\/practice\//);
  await expect(page.getByText(/^Đã làm 0\//)).toBeVisible({ timeout: 60_000 });
  await expect(page.getByText("của bài Bài có câu sai")).toBeVisible();
  expect(await fits(page)).toBe(true);
  await page.screenshot({ path: ".next/e2e/similar-phone.png", fullPage: true });
  const session = page.url().split("/").pop()!;
  const { questions } = await call(learner, "GET", `/assessments/practice/${session}`);
  expect(questions.length).toBeGreaterThanOrEqual(3);
  for (const q of questions) await call(learner, "POST", `/assessments/practice/${session}/questions/${q.id}/answer`, { choice: q.type === "TRUE_FALSE" ? "A1" : q.type === "SHORT_ANSWER" ? "0" : "A" });

  await page.reload();
  await expect(page.getByText(/tính là một lần làm (đúng|sai) câu đó/)).toBeVisible();
  await page.screenshot({ path: ".next/e2e/similar-done-phone.png", fullPage: true });
  await page.getByRole("link", { name: "câu trong sổ tay" }).click();
  await expect(page.getByRole("heading", { name: "Các phiên câu tương tự" })).toBeVisible();
  await expect(page.getByRole("link", { name: new RegExp(`/${questions.length} câu`) })).toBeVisible();
});
