import { readFileSync } from "node:fs";
import { randomUUID } from "node:crypto";
import path from "node:path";
import { expect, test, type Page } from "@playwright/test";
import { advance, call, newTutor, newUser, now, pay, proposed, signIn, until, type User } from "./helpers";

const A = "/assessments", MINUTE = 60_000;
const answer = (page: Page, n: number, letter: string) => page.getByRole("radiogroup", { name: `câu ${n}`, exact: true }).getByRole("radio", { name: new RegExp(`^${letter}\\.`) });

/** From a Word file to a question like the one that went wrong. After every step each side is asked what it sees, and the other class and a stranger what they do not. */
test("one exam through all of phase 6, in two classes", async ({ page, browser }) => {
  test.setTimeout(400_000);
  const tutor = await newTutor("Gia sư đi hết luồng"), stranger = await newTutor("Gia sư người lạ");
  const learners = [await newUser("LEARNER"), await newUser("LEARNER")], plans: string[] = [];
  for (const l of learners) { plans.push(await proposed(l, tutor, { preferredSlots: [{ dayOfWeek: 2 + plans.length, startTime: "15:00" }] })); await pay(l, plans[plans.length - 1]); }
  const closed = (who: User, url: string) => expect(call(who, "GET", url)).rejects.toThrow(/40[34]/);

  // 1. The file. The tutor reads what came of it, gives every question a topic and adds an essay.
  await signIn(page, tutor.login);
  await page.goto("/tutor/exams?tab=drafts");
  await page.getByRole("button", { name: "Nhập đề từ tệp" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.locator("input[type=file]").setInputFiles({ name: "Đề ba phần.docx", mimeType: "application/vnd.openxmlformats-officedocument.wordprocessingml.document", buffer: readFileSync(path.resolve(__dirname, "../../../server/services/assessment-service/src/test/resources/imports/ba-phan.docx")) });
  await expect(page.getByText("Đã gửi")).toBeVisible();
  await dialog.getByLabel("Môn").selectOption("TOAN");
  await dialog.getByLabel("Cấp").selectOption("THPT");
  await dialog.getByRole("button", { name: "Đọc đề" }).click();
  await page.waitForURL(/\/imports\/[0-9a-f-]{36}$/);
  await expect(page.locator("li[id^='q-']")).toHaveCount(5);
  const importId = page.url().split("/").pop();
  const { draftId } = await call(tutor, "GET", `${A}/imports/${importId}`);
  const draft = () => call(tutor, "GET", `${A}/drafts/${draftId}`);
  const [topic] = await call(tutor, "GET", `${A}/topics?subject=TOAN&level=THPT`);
  const ids = (await draft()).questions.map((q: { id: string }) => q.id);
  const bulk = async (action: string, value?: string) => call(tutor, "POST", `${A}/drafts/${draftId}/questions/bulk`, { revision: (await draft()).draft.revision, action, ids, value });
  await bulk("SET_TOPIC", topic.id);
  await bulk("MARK_READ");
  await call(tutor, "POST", `${A}/drafts/${draftId}/questions`, { question: { type: "ESSAY", topicId: topic.id, difficulty: 2, maxPoints: 2, content: "Giải thích vì sao 6 không phải số nguyên tố." }, sectionId: (await draft()).questions[4].sectionId });
  await closed(stranger, `${A}/imports/${importId}`);
  await closed(stranger, `${A}/drafts/${draftId}`);

  // 2. Into the tutor's own library: once, and nobody else's.
  expect((await call(tutor, "POST", `${A}/questions/from-draft`, { draftId, questionIds: ids })).saved).toHaveLength(5);
  expect((await call(tutor, "GET", `${A}/questions/mine`)).total).toBe(5);
  expect((await call(stranger, "GET", `${A}/questions/mine`)).total).toBe(0);

  // 3. To two classes: ten minutes, the answers when the tutor opens them.
  const exams: string[] = [];
  const { draft: { revision } } = await call(tutor, "PATCH", `${A}/drafts/${draftId}`, { revision: (await draft()).draft.revision, durationMinutes: 10 });
  for (const planId of plans) exams.push((await call(tutor, "POST", `${A}/drafts/${draftId}/assign`, { clientRequestId: randomUUID(), planId, revision, shuffleOptions: false, answerPolicy: "WHEN_RELEASED", explanationPolicy: "WHEN_RELEASED" })).examId);
  const stats = () => call(tutor, "GET", `${A}/drafts/${draftId}/stats`);
  const book = async (n: number) => (await call(tutor, "GET", `${A}/plans/${plans[n]}/gradebook`)).exams[0];
  expect((await stats()).exam).toMatchObject({ exams: 2, attempts: 0, scored: 0, averageScore: null });
  await closed(learners[0], `${A}/exams/${exams[1]}`);
  await closed(learners[1], `${A}/exams/${exams[0]}`);

  // 4. The first learner on a phone: A is right and is sent, then the connection goes, and the time runs out with the rest only on the phone.
  const phone = await (await browser.newContext({ viewport: { width: 360, height: 760 } })).newPage();
  await signIn(phone, learners[0].login);
  await phone.goto(`/learner/exams/${exams[0]}`);
  await phone.getByRole("button", { name: "Bắt đầu làm bài" }).click();
  await answer(phone, 1, "A").click();
  await answer(phone, 2, "A").click(); // wrong: C is right
  await expect(phone.getByText(/Đã lưu lúc/)).toBeVisible();
  const saved = () => call(learners[0], "POST", `${A}/exams/${exams[0]}/start`);
  await until("both answers to arrive", async () => (await saved()).items.filter((i: { chosen: string | null }) => i.chosen).length === 2);
  await phone.context().setOffline(true);
  await phone.getByLabel(/Trả lời câu 4|Câu trả lời/).first().fill("3,5");
  await expect(phone.getByText("Chưa lưu được, sẽ gửi lại khi có mạng")).toBeVisible();
  await advance(await now() + 12 * MINUTE);
  await until("the clock to hand it in", async () => !!(await call(tutor, "GET", `${A}/exams/${exams[0]}`)).attempt?.submittedAt);
  await phone.context().setOffline(false);
  await phone.reload();
  await expect(phone.getByText(/Gia sư chưa mở đáp án|chưa mở/).first()).toBeVisible();
  expect(await phone.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true);
  // The essay was left empty, so there is nothing to mark: 30 % for the first part's half, by hand 1.5 of 10.
  const first = await call(tutor, "GET", `${A}/exams/${exams[0]}`);
  expect(first.attempt.submitKind).toBe("AUTO");

  // 5. The second learner has all of it and an essay, which waits for the tutor.
  const { attemptId } = await call(learners[1], "POST", `${A}/exams/${exams[1]}/start`);
  await call(learners[1], "POST", `${A}/exams/${exams[1]}/attempts/${attemptId}/submit`, { answers: [[1, "A"], [2, "C"], [3, "A1B0C1D0"], [4, "3,5"], [5, "12"]].map(([position, choice]) => ({ position, choice, version: 0 })).concat([{ position: 6, text: "Vì 6 chia hết cho 2 và 3.", version: 0 } as never]) });
  let s = await stats();
  expect(s.exam).toMatchObject({ exams: 2, attempts: 2, scored: 1, count: { answers: 11, right: 6, wrong: 1, blank: 4, waiting: 1 } });
  expect((await book(1)).percent).toBeNull();
  await closed(learners[0], `${A}/exams/${exams[1]}/attempts/${attemptId}/result`);
  await closed(stranger, `${A}/exams/${exams[1]}/stats`);

  // 6. Marked and handed back: 1 of 2.
  await call(tutor, "PUT", `${A}/exams/${exams[1]}/attempts/${attemptId}/questions/6/grade`, { version: 0, points: 1, comment: "Thiếu định nghĩa" });
  expect((await call(learners[1], "GET", `${A}/exams/${exams[1]}/attempts/${attemptId}/result`)).attempt.score).toBeNull();
  await call(tutor, "POST", `${A}/exams/${exams[1]}/attempts/${attemptId}/return`);
  s = await stats();
  expect(s.exam).toMatchObject({ scored: 2, count: { answers: 12, right: 6, partial: 1, wrong: 1, blank: 4, waiting: 0 } });
  const before = (await book(1)).percent;

  // 7. The answers of the first class are opened, the second keeps theirs closed.
  expect((await call(learners[0], "GET", `${A}/mistakes`)).total).toBe(0);
  await call(tutor, "POST", `${A}/exams/${exams[0]}/release`, { answers: "OPEN", explanations: "OPEN" });
  const result = (n: number, attempt: string) => call(learners[n], "GET", `${A}/exams/${exams[n]}/attempts/${attempt}/result`);
  expect((await result(0, first.attempt.id)).answersVisible).toBe(true);
  expect((await result(1, attemptId)).answersVisible).toBe(false);

  // 8. Another look at the essay's points: 2 of 2 now, in the gradebook and the statistics at once.
  await call(learners[1], "POST", `${A}/exams/${exams[1]}/attempts/${attemptId}/questions/6/review`, { reason: "Em có nêu ước của 6" });
  const [asked] = await call(tutor, "GET", `${A}/score-reviews?status=OPEN`);
  const { gradeVersion: version } = (await call(tutor, "GET", `${A}/exams/${exams[1]}/attempts/${attemptId}/result`)).items[5];
  await call(tutor, "PUT", `${A}/score-reviews/${asked.id}`, { version, decision: "CHANGE", points: 2, answer: "Đúng, đủ ý" });
  s = await stats();
  expect(s.exam.count).toMatchObject({ right: 7, partial: 0 });
  expect((await book(1)).percent).toBeGreaterThan(before);
  expect((await book(1)).percent).toBe(100);

  // 9. What the first learner got wrong is in their notebook, and only there; then questions like it.
  const notebook = await call(learners[0], "GET", `${A}/mistakes`);
  expect(notebook.total).toBe(5); // one wrong, four empty
  expect((await call(learners[1], "GET", `${A}/mistakes`)).total).toBe(0);
  const wrong = notebook.items.find((m: { content: string }) => m.content.startsWith("Buổi chiều bán"));
  await closed(learners[1], `${A}/mistakes/${wrong.key}`);
  await expect(call(tutor, "GET", `${A}/mistakes`)).rejects.toThrow(/403/);
  await phone.goto(`/learner/mistakes/${wrong.key}`);
  await phone.getByRole("button", { name: "5 câu tương tự" }).click();
  await expect(phone).toHaveURL(/learner\/practice\//);
  await expect(phone.getByText(/^Đã làm 0\//)).toBeVisible({ timeout: 60_000 });
  const session = phone.url().split("/").pop();
  await closed(learners[1], `${A}/practice/${session}`);
  await closed(tutor, `${A}/practice/${session}`);
  // Practice is no part of the exam's numbers.
  expect((await stats()).exam.count).toEqual(s.exam.count);
});
