import { expect, test, type Page } from "@playwright/test";
import { randomUUID } from "node:crypto";
import { call, newTutor, newUser, pay, proposed, signIn } from "./helpers";

const fits = (page: Page) => page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth);

test("a tutor sees how an exam went over two classes and in one of them", async ({ page }) => {
  test.setTimeout(240_000);
  const tutor = await newTutor("Gia sư xem thống kê");
  const [topic] = await call(tutor, "GET", "/assessments/topics?subject=TOAN&level=THPT");
  const { draft: { id } } = await call(tutor, "POST", "/assessments/drafts", { title: "Đề có thống kê", subjectCode: "TOAN", levelCode: "THPT", grade: 10 });
  for (const n of [1, 2]) await call(tutor, "POST", `/assessments/drafts/${id}/questions`, { question: { topicId: topic.id, difficulty: n, content: `Số nào bằng $${n} + 1$?`, options: [`${n}`, `${n + 1}`, `${n + 2}`, `${n + 3}`], correct: "B", explanation: "Cộng thêm một." } });
  let examId = "";
  for (const [dayOfWeek, answers] of [[2, ["B", "A"]], [4, ["B", null]]] as const) {
    const learner = await newUser("LEARNER"), planId = await proposed(learner, tutor, { preferredSlots: [{ dayOfWeek, startTime: "15:00" }] });
    await pay(learner, planId);
    const { draft: { revision } } = await call(tutor, "GET", `/assessments/drafts/${id}`);
    ({ examId } = await call(tutor, "POST", `/assessments/drafts/${id}/assign`, { clientRequestId: randomUUID(), planId, revision, shuffleOptions: false }));
    const { attemptId, items } = await call(learner, "POST", `/assessments/exams/${examId}/start`);
    await call(learner, "POST", `/assessments/exams/${examId}/attempts/${attemptId}/submit`, { answers: items.map((i: { position: number; version: number }, n: number) => ({ position: i.position, choice: answers[n], baseVersion: i.version })) });
  }

  await page.setViewportSize({ width: 360, height: 760 });
  await signIn(page, tutor.login);
  await page.goto("/tutor/exams?tab=drafts");
  await page.getByRole("button", { name: /^Thao tác với Đề có thống kê/ }).click();
  await page.getByRole("menuitem", { name: "Thống kê" }).click();
  const dialog = page.getByRole("dialog");
  await expect(dialog.getByText("2/2", { exact: true })).toBeVisible();
  await expect(dialog.getByText("50%", { exact: true })).toBeVisible();
  await expect(dialog.getByText("2/4 câu đã chấm")).toBeVisible();
  const each = dialog.getByRole("heading", { name: "Từng câu" }).locator("..").getByRole("listitem");
  await expect(each.nth(0)).toContainText("Đúng: 100% (2/2)");
  await expect(each.nth(1)).toContainText("Đúng: 0% (0/2)");
  await expect(each.nth(1)).toContainText("Sai 1 · Bỏ trống 1");
  await expect(dialog.getByText("Câu thường sai")).toHaveCount(0);
  expect(await fits(page)).toBe(true);
  await page.screenshot({ path: ".next/e2e/stats-phone.png" });
  await each.nth(1).scrollIntoViewIfNeeded();
  await page.screenshot({ path: ".next/e2e/stats-phone-questions.png" });

  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto(`/tutor/exams/${examId}`);
  await page.getByRole("button", { name: "Thống kê" }).click();
  await expect(dialog.getByText("1/1", { exact: true })).toBeVisible();
  await expect(dialog.getByText("1/2 câu đã chấm")).toBeVisible();
  await page.screenshot({ path: ".next/e2e/stats-desktop.png" });
});
