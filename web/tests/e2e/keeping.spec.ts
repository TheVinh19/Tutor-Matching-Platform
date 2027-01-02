import { randomUUID } from "node:crypto";
import { expect, test } from "@playwright/test";
import { call, exam, newTutor, newUser, pay, proposed, signIn, type User } from "./helpers";

/** Gives the only draft of the tutor again, on other terms. */
async function given(tutor: User, planId: string, terms: object): Promise<string> {
  const { items: [{ id }] } = await call(tutor, "GET", "/assessments/drafts");
  const { draft: { revision } } = await call(tutor, "GET", `/assessments/drafts/${id}`);
  return (await call(tutor, "POST", `/assessments/drafts/${id}/assign`, { clientRequestId: randomUUID(), planId, revision, shuffleOptions: false, ...terms })).examId;
}

async function pair(name: string) {
  const tutor = await newTutor(name), learner = await newUser("LEARNER"), plan = await proposed(learner, tutor);
  await pay(learner, plan);
  return { tutor, learner, plan };
}

test("a tab left behind never hands in another attempt, and a result is as new as the server has it", async ({ page }) => {
  test.setTimeout(200_000);
  const { tutor, learner, plan } = await pair("Gia sư hai thẻ");
  await exam(tutor, plan, "Đề hai thẻ");
  const id = await given(tutor, plan, { maxAttempts: 3 }), path = `/assessments/exams/${id}`;
  const first = await call(learner, "POST", `${path}/start`, { no: 1 }), before = await call(learner, "GET", path);
  await call(learner, "POST", `${path}/attempts/${first.attemptId}/submit`, { answers: [] });
  await call(learner, "POST", `${path}/start`, { no: 2 });

  // What this tab knew when the other one handed in the first attempt and began the second.
  await page.route(`**${path}`, (r) => r.fulfill({ json: before }), { times: 1 });
  await page.route(`**${path}/start`, (r) => r.fulfill({ status: 409, json: { code: "ALREADY_SUBMITTED", message: "Bài đã nộp" } }), { times: 1 });
  await signIn(page, learner.login);
  await page.goto(`/learner/exams/${id}`);
  await expect(page.getByText("Lượt 2/3")).toBeVisible();
  await page.waitForTimeout(1000);
  expect((await call(learner, "GET", `${path}/attempts`)).attempts[1].submittedAt).toBeNull();

  await page.route(`**${path}/attempts/*/submit`, async (r) => {
    const response = await r.fetch(), result = await response.json();
    await r.fulfill({ response, json: { ...result, attempt: { ...result.attempt, score: 1.23 } } });
  });
  await page.getByRole("button", { name: "Nộp bài" }).click();
  await page.getByRole("button", { name: "Nộp bài" }).click();
  await expect(page.getByText("0/10 điểm")).toBeVisible();
});

test("marks being typed are not lost", async ({ page }) => {
  test.setTimeout(200_000);
  const { tutor, learner, plan } = await pair("Gia sư đang gõ");
  const [topic] = await call(tutor, "GET", "/assessments/topics?subject=TOAN&level=THPT");
  const { draft: { id: draft } } = await call(tutor, "POST", "/assessments/drafts", { planId: plan, title: "Hai bài viết", kind: "PERIODIC", grade: 10 });
  for (const content of ["Viết một", "Viết hai"]) await call(tutor, "POST", `/assessments/drafts/${draft}/questions`, { question: { topicId: topic.id, difficulty: 1, type: "ESSAY", maxPoints: 5, content, body: {} } });
  const id = await given(tutor, plan, { maxAttempts: 2 }), path = `/assessments/exams/${id}`;
  for (const no of [1, 2]) {
    const { attemptId } = await call(learner, "POST", `${path}/start`, { no });
    await call(learner, "POST", `${path}/attempts/${attemptId}/submit`, { answers: [1, 2].map((position) => ({ position, text: "Bài làm", version: 0 })) });
  }
  await signIn(page, tutor.login);
  await page.goto(`/tutor/exams/${id}`);
  const one = page.getByRole("form", { name: "Chấm câu 1" }), two = page.getByRole("form", { name: "Chấm câu 2" }), back = page.getByRole("button", { name: "Trả bài" });
  await two.getByLabel("Nhận xét").fill("Đang gõ dở");

  // Another attempt only after a yes.
  const asked: string[] = [];
  page.once("dialog", (d) => { asked.push(d.message()); void d.dismiss(); });
  await page.getByRole("button", { name: /^Lượt 1/ }).click();
  await expect(two.getByLabel("Nhận xét")).toHaveValue("Đang gõ dở");
  expect(asked).toHaveLength(1);

  // The list cannot be loaded again after saving: what is typed stays.
  await page.route(`**${path}/attempts/*/result`, (r) => r.fulfill({ status: 500, json: { code: "X", message: "Máy chủ bận" } }), { times: 1 });
  await one.getByLabel(/^Điểm câu 1/).fill("4");
  await one.getByRole("button", { name: "Lưu nháp" }).click();
  await expect(page.getByText("Máy chủ bận")).toBeVisible();
  await expect(two.getByLabel("Nhận xét")).toHaveValue("Đang gõ dở");
  await page.getByRole("button", { name: "Thử lại" }).click();
  await expect(page.getByText("Máy chủ bận")).toHaveCount(0);

  // Nothing is handed back while a mark is on its way.
  await two.getByLabel(/^Điểm câu 2/).fill("3");
  await two.getByRole("button", { name: "Lưu nháp" }).click();
  await expect(back).toBeEnabled();
  let answer = () => {};
  await page.route(`**${path}/attempts/*/questions/2/grade`, async (r) => { await new Promise<void>((go) => { answer = go; }); await r.continue(); });
  await two.getByLabel(/^Điểm câu 2/).fill("5");
  await two.getByRole("button", { name: "Lưu nháp" }).click();
  await expect(two.getByRole("button", { name: "Đang lưu…" })).toBeVisible();
  await expect(back).toBeDisabled();
  answer();
  await expect(back).toBeEnabled();
});

test("a learner asks about a question by its number while the answers are closed", async ({ page }) => {
  test.setTimeout(200_000);
  const { tutor, learner, plan } = await pair("Gia sư giữ đáp án");
  await exam(tutor, plan, "Đề giữ đáp án");
  const id = await given(tutor, plan, { answerPolicy: "WHEN_RELEASED", explanationPolicy: "WHEN_RELEASED" }), path = `/assessments/exams/${id}`;
  const { attemptId } = await call(learner, "POST", `${path}/start`, { no: 1 });
  await call(learner, "POST", `${path}/attempts/${attemptId}/submit`, { answers: [] });
  await page.setViewportSize({ width: 360, height: 760 });
  await signIn(page, learner.login);
  await page.goto(`/learner/exams/${id}`);
  await page.getByRole("button", { name: "Xin xem lại điểm" }).click();
  await page.getByLabel("Câu cần xem lại").selectOption("3");
  await page.getByLabel("Vì sao cần xem lại?").fill("Em chọn đúng câu này");
  await page.screenshot({ path: ".next/e2e/ask-closed.png", fullPage: true });
  await page.getByRole("button", { name: "Gửi gia sư" }).click();
  await expect(page.getByText("Đã gửi yêu cầu cho câu 3.")).toBeVisible();
  const [asked] = await call(tutor, "GET", "/assessments/score-reviews?status=OPEN");
  expect([asked.position, asked.reason]).toEqual([3, "Em chọn đúng câu này"]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true);
});

test("the tutor hears before giving an exam that its file is shared", async ({ page }) => {
  test.setTimeout(200_000);
  const { tutor, plan } = await pair("Gia sư chia sẻ tệp");
  await exam(tutor, plan, "Đề đã chia sẻ");
  const { items: [{ id }] } = await call(tutor, "GET", "/assessments/drafts");
  await page.route(new RegExp(`/drafts/${id}/validation`), async (r) => {
    const response = await r.fetch(), check = await response.json();
    await r.fulfill({ response, json: { ...check, issues: [...check.issues, { questionId: null, position: null, level: "WARNING", code: "SOURCE_SHARED", message: "Tệp đề gốc \"de.docx\" đang được chia sẻ trong học liệu, học sinh có thể thấy đáp án" }] } });
  });
  await signIn(page, tutor.login);
  await page.goto(`/tutor/exams/drafts/${id}`);
  await page.getByRole("button", { name: "Giao bài" }).click();
  await expect(page.getByRole("dialog").getByText(/"de.docx" đang được chia sẻ/)).toBeVisible();
  await expect(page.getByRole("dialog").getByRole("button", { name: "Giao bài" })).toBeEnabled();
});

test("a question of the library cannot be changed while it is being saved", async ({ page }) => {
  test.setTimeout(200_000);
  const tutor = await newTutor("Gia sư sửa kho");
  const [topic] = await call(tutor, "GET", "/assessments/topics?subject=TOAN&level=THPT");
  await call(tutor, "POST", "/assessments/questions", { topicId: topic.id, difficulty: 1, explanation: "", options: ["6", "9", "12", "27"], correct: "B", subjectCode: "TOAN", levelCode: "THPT", content: "Câu đang lưu" });
  let answer = () => {};
  await page.route("**/assessments/questions/*", async (r) => { if (r.request().method() === "PATCH") await new Promise<void>((go) => { answer = go; }); await r.continue(); });
  await signIn(page, tutor.login);
  await page.goto("/tutor/exams?tab=questions");
  await page.getByRole("button", { name: /^Thao tác với câu/ }).click();
  await page.getByRole("menuitem", { name: "Sửa" }).click();
  const text = page.getByRole("dialog").getByLabel("Nội dung câu hỏi");
  await text.fill("Câu đã sửa");
  await page.getByRole("button", { name: "Lưu câu hỏi" }).click();
  await expect(page.getByRole("button", { name: "Đang lưu…" })).toBeVisible();
  await expect(text).toBeDisabled();
  answer();
  await expect(page.getByRole("dialog")).toHaveCount(0);
});
