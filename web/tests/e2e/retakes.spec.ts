import { randomUUID } from "node:crypto";
import { expect, test, type Page } from "@playwright/test";
import { call, exam, newTutor, newUser, pay, proposed, signIn, until } from "./helpers";

const fits = (page: Page) => page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth);

test("an exam in two codes is taken twice: the better score counts and the answers open after the last attempt", async ({ page, browser }) => {
  test.setTimeout(300_000);
  const tutor = await newTutor("Gia sư cho thi lại"), learner = await newUser("LEARNER");
  const plan = await proposed(learner, tutor);
  await pay(learner, plan);
  await exam(tutor, plan, "Đề thi nhiều lượt");
  const { items: [{ id }] } = await call(tutor, "GET", "/assessments/drafts");

  await signIn(page, tutor.login);
  await page.goto(`/tutor/exams/drafts/${id}`);
  await page.getByRole("button", { name: "Giao bài" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel("Số lượt thi").selectOption("3");
  await dialog.getByLabel("Mã đề").selectOption("2");
  await dialog.getByLabel("Xem đáp án").selectOption("AFTER_DUE");
  await expect(dialog.getByText("Chọn mở sau hạn nộp thì mỗi lớp cần có hạn nộp.")).toBeVisible();
  await expect(dialog.getByRole("button", { name: "Giao bài" })).toBeDisabled();
  await dialog.getByLabel("Xem đáp án").selectOption("AFTER_SUBMIT");
  await page.screenshot({ path: ".next/e2e/assign-terms.png" });
  await dialog.getByRole("button", { name: "Giao bài" }).click();
  await expect(dialog.getByText("Đã giao bài.")).toBeVisible();
  const given = (await call(learner, "GET", "/assessments/exams/me"))[0].exam;
  expect([given.maxAttempts, given.title]).toEqual([3, "Đề thi nhiều lượt"]);

  const desk = await (await browser.newContext({ viewport: { width: 360, height: 760 } })).newPage();
  await signIn(desk, learner.login);
  await desk.goto(`/learner/exams/${given.id}`);
  await expect(desk.getByText("Làm tối đa 3 lượt.")).toBeVisible();
  /** Answers n questions well: the codes have them in different orders. */
  const take = async (no: number, n: number) => {
    await desk.getByRole("button", { name: no === 1 ? "Bắt đầu làm bài" : `Thi lượt ${no}` }).click();
    await expect(desk.getByText(new RegExp(`Lượt ${no}/3 · Mã đề 10[12]`))).toBeVisible();
    const code = (await desk.getByText(/Mã đề 10[12]/).textContent())!.match(/10\d/)![0];
    const { items } = await call(learner, "POST", `/assessments/exams/${given.id}/start`);
    for (const i of items.slice(0, n)) {
      const right = Number(/bằng (\d)/.exec(i.content)![1]) + 1;
      await desk.getByRole("radiogroup", { name: `câu ${i.position}`, exact: true }).getByRole("radio", { name: new RegExp(`^${"ABCD"[i.options.indexOf(String(right))]}\\.`) }).click();
    }
    await expect(desk.getByText(/Đã lưu lúc/)).toBeVisible();
    await desk.getByRole("button", { name: "Nộp bài" }).click();
    await desk.getByRole("button", { name: "Nộp bài" }).click();
    return code;
  };
  const code = await take(1, 3);
  await expect(desk.getByText("Bạn còn 2 lượt.")).toBeVisible();
  await expect(desk.getByText(/vì bạn còn lượt thi/)).toBeVisible();
  expect(await fits(desk)).toBe(true);
  await desk.screenshot({ path: ".next/e2e/retakes-phone.png", fullPage: true });
  expect(await take(2, 1)).not.toBe(code);
  const tries = desk.getByRole("list", { name: "Các lượt thi" });
  await expect(tries.getByRole("button", { name: /Lượt 1.*Điểm chính thức.*7,5 điểm/ })).toBeVisible();
  await expect(tries.getByRole("button", { name: /Lượt 2.*2,5 điểm/ })).toHaveAttribute("aria-current", "true");
  await tries.getByRole("button", { name: /Lượt 1/ }).click();
  await expect(desk).toHaveURL(/luot=1/);
  await expect(desk.getByText("Lượt 1/3")).toBeVisible();

  // The tutor sees both, and ends it by opening the answers.
  await page.goto(`/tutor/exams/${given.id}`);
  await expect(page.getByText("Học sinh còn 1 lượt.")).toBeVisible();
  await page.screenshot({ path: ".next/e2e/retakes-tutor.png", fullPage: true });
  await page.getByRole("button", { name: "Mở đáp án cho học sinh" }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Mở đáp án" }).click();
  await expect(page.getByText("Không còn lượt thi nào.")).toBeVisible();
  await desk.reload();
  await expect(desk.getByText("Bài này không thi lại được nữa.")).toBeVisible();
  await expect(desk.getByText(/Giải thích:/).first()).toBeVisible();
});

test("a learner who does not want another attempt sees the answers", async ({ page }) => {
  test.setTimeout(200_000);
  const tutor = await newTutor("Gia sư hai lượt"), learner = await newUser("LEARNER");
  const plan = await proposed(learner, tutor);
  await pay(learner, plan);
  await exam(tutor, plan, "Đề một lượt");
  const { items: [{ id, revision }] } = await call(tutor, "GET", "/assessments/drafts");
  const { examId } = await call(tutor, "POST", `/assessments/drafts/${id}/assign`, { clientRequestId: randomUUID(), planId: plan, revision: revision ?? (await call(tutor, "GET", `/assessments/drafts/${id}`)).draft.revision, shuffleOptions: false, maxAttempts: 2 });
  const { attemptId } = await call(learner, "POST", `/assessments/exams/${examId}/start`, { no: 1 });
  await call(learner, "POST", `/assessments/exams/${examId}/attempts/${attemptId}/submit`, { answers: [] });
  await signIn(page, learner.login);
  await page.goto(`/learner/exams/${examId}`);
  await page.getByRole("button", { name: "Không thi lại" }).click();
  await page.getByRole("dialog").getByRole("button", { name: "Không thi lại" }).click();
  await expect(page.getByText("Bài này không thi lại được nữa.")).toBeVisible();
  await expect(page.getByText(/Giải thích:/).first()).toBeVisible();
  await until("closed", async () => (await call(learner, "GET", `/assessments/exams/${examId}`)).right.kind === "NONE");
});
