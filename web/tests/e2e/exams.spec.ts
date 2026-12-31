import { randomUUID } from "node:crypto";
import { expect, test, type Page } from "@playwright/test";
import { advance, call, newTutor, newUser, now, pay, proposed, signIn, type User } from "./helpers";

/** Four questions of the tutor's own; B is right in all of them. */
async function exam(tutor: User, planId: string, title: string): Promise<string> {
  const [topic] = await call(tutor, "GET", "/assessments/topics?subject=TOAN&level=THPT");
  const { draft: { id } } = await call(tutor, "POST", "/assessments/drafts", { planId, title, kind: "PERIODIC", grade: 10 });
  for (const n of [1, 2, 3, 4]) {
    await call(tutor, "POST", `/assessments/drafts/${id}/questions`, {
      question: { topicId: topic.id, difficulty: 1, content: `Số nào bằng ${n} + 1?`, options: [`${n}`, `${n + 1}`, `${n + 2}`, `${n + 3}`], correct: "B", explanation: `${n} + 1 = ${n + 1}.` },
    });
  }
  const { draft: { revision } } = await call(tutor, "PATCH", `/assessments/drafts/${id}`, { revision: (await call(tutor, "GET", `/assessments/drafts/${id}`)).draft.revision, durationMinutes: 10 });
  const { examId } = await call(tutor, "POST", `/assessments/drafts/${id}/assign`, { clientRequestId: randomUUID(), planId, revision, shuffleOptions: false });
  return examId;
}
const answer = (page: Page, question: number, letter: string) => page.getByRole("radiogroup", { name: `Câu ${question}`, exact: true }).getByRole("radio", { name: new RegExp(`^${letter}\\.`) });
const saved = (page: Page) => expect(page.getByText(/Đã lưu lúc/)).toBeVisible();

test("an exam survives a lost connection, a reload, a second tab and the end of its time", async ({ page, context }) => {
  test.setTimeout(300_000);
  const [tutor, learner] = [await newTutor("Gia sư ra đề"), await newUser("LEARNER")];
  const plan = await proposed(learner, tutor);
  await pay(learner, plan);
  const [first, second] = [await exam(tutor, plan, "Bài nhiều tab"), await exam(tutor, plan, "Bài hết giờ")];

  await signIn(page, learner.login);
  await page.goto(`/learner/exams/${first}`);
  await page.getByRole("button", { name: "Bắt đầu làm bài" }).click();
  await answer(page, 1, "B").click();
  await saved(page);

  // Offline: the answer stays, and goes out when the connection is back.
  await context.setOffline(true);
  await answer(page, 2, "B").click();
  await expect(page.getByText("Chưa lưu được, sẽ gửi lại khi có mạng")).toBeVisible();
  await context.setOffline(false);
  await saved(page);

  // Answered offline and reloaded before it could be sent.
  await page.route("**/answers", (r) => r.abort());
  await answer(page, 3, "B").click();
  await expect(page.getByText("Chưa lưu được, sẽ gửi lại khi có mạng")).toBeVisible();
  await page.unroute("**/answers");
  await page.reload();
  for (const n of [1, 2, 3]) await expect(answer(page, n, "B")).toBeChecked();
  await saved(page);

  // A second tab starts from what was saved. Both hand in: one attempt, one result.
  const other = await context.newPage();
  await other.goto(`/learner/exams/${first}`);
  for (const n of [1, 2, 3]) await expect(answer(other, n, "B")).toBeChecked();
  await answer(other, 4, "A").click();
  await saved(other);
  for (const tab of [page, other]) await tab.getByRole("button", { name: "Nộp bài" }).click();
  await Promise.all([page, other].map((tab) => tab.getByRole("button", { name: "Nộp bài" }).click()));
  for (const tab of [page, other]) await expect(tab.getByRole("button", { name: "Nộp bài" })).toHaveCount(0);
  const result = await call(learner, "GET", `/assessments/exams/${first}/result`);
  expect(result.items.filter((i: { correct: boolean | null }) => i.correct).length).toBe(3);
  await other.close();

  // Nobody presses anything: the time runs out and what was saved is marked.
  await page.goto(`/learner/exams/${second}`);
  await page.getByRole("button", { name: "Bắt đầu làm bài" }).click();
  await answer(page, 1, "B").click();
  await saved(page);
  const { deadlineAt } = await call(learner, "POST", `/assessments/exams/${second}/start`);
  await advance(Date.parse(deadlineAt) - 25_000);
  expect(await now()).toBeLessThan(Date.parse(deadlineAt));
  await page.reload();
  await expect(answer(page, 1, "B")).toBeChecked();
  await expect(page.getByRole("timer")).toHaveCount(0, { timeout: 60_000 });
  const late = await call(learner, "GET", `/assessments/exams/${second}/result`);
  expect(late.items.filter((i: { correct: boolean | null }) => i.correct).length).toBe(1);
  await call(learner, "PUT", `/assessments/exams/${second}/answers`, { answers: [{ position: 2, choice: "B", version: 0 }] }, "ALREADY_SUBMITTED");

  // Another tutor and another learner see neither the exam nor its result.
  for (const stranger of [await newUser("LEARNER"), await newUser("TUTOR")]) {
    await expect(call(stranger, "GET", `/assessments/exams/${first}`)).rejects.toThrow(/40[34]/);
    await expect(call(stranger, "GET", `/assessments/exams/${first}/result`)).rejects.toThrow(/40[34]/);
  }
});
