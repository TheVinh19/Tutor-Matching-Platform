import { randomUUID } from "node:crypto";
import { expect, test } from "@playwright/test";
import { call, newTutor, newUser, pay, proposed, signIn } from "./helpers";

test("an essay is marked by criteria in private, handed back once, and looked at again when asked", async ({ page, browser }) => {
  test.setTimeout(300_000);
  const tutor = await newTutor("Gia sư chấm bài"), learner = await newUser("LEARNER");
  const plan = await proposed(learner, tutor);
  await pay(learner, plan);
  const [topic] = await call(tutor, "GET", "/assessments/topics?subject=TOAN&level=THPT");
  const { draft: { id } } = await call(tutor, "POST", "/assessments/drafts", { planId: plan, title: "Bài có tự luận", kind: "PERIODIC", grade: 10 });
  const add = (question: object) => call(tutor, "POST", `/assessments/drafts/${id}/questions`, { question: { topicId: topic.id, difficulty: 1, ...question } });
  await add({ type: "ESSAY", maxPoints: 8, content: "Giải và biện luận.", body: { rubric: [{ id: "x", name: "Lập luận", points: 5 }, { id: "y", name: "Trình bày", points: 3 }] } });
  await add({ content: "1 + 1 = ?", options: ["1", "2", "3", "4"], correct: "B" });
  const { draft: { revision } } = await call(tutor, "GET", `/assessments/drafts/${id}`);
  const { examId } = await call(tutor, "POST", `/assessments/drafts/${id}/assign`, { clientRequestId: randomUUID(), planId: plan, revision, shuffleOptions: false });
  const { attemptId } = await call(learner, "POST", `/assessments/exams/${examId}/start`, { no: 1 });
  await call(learner, "POST", `/assessments/exams/${examId}/attempts/${attemptId}/submit`, { answers: [{ position: 1, text: "Bài làm của em", version: 0 }, { position: 2, choice: "B", version: 0 }] });

  await signIn(page, tutor.login);
  await page.goto("/tutor/exams");
  await page.getByRole("link", { name: "Chấm bài Bài có tự luận" }).click();
  const form = page.getByRole("form", { name: "Chấm câu 1" }), back = page.getByRole("button", { name: "Trả bài" });
  await expect(back).toBeDisabled();
  await form.getByLabel(/^Lập luận/).fill("3");
  await expect(form.getByText("Tổng: chưa đủ/8")).toBeVisible();
  await form.getByLabel(/^Trình bày/).fill("1.5");
  await expect(form.getByText("Tổng: 4,5/8")).toBeVisible();
  await form.getByLabel("Nhận xét").fill("Thiếu một trường hợp");
  await form.getByRole("button", { name: "Lưu nháp" }).click();
  await expect(form.getByText("Đã lưu nháp. Học sinh chưa thấy.")).toBeVisible();

  // Another tab marks the same question: what is typed here stays until the tutor chooses.
  const grade = `/assessments/exams/${examId}/attempts/${attemptId}/questions/1/grade`;
  await call(tutor, "PUT", grade, { version: 1, points: 5, criteria: { x: 3, y: 2 }, comment: "Ở máy khác" });
  await form.getByLabel("Nhận xét").fill("Thiếu trường hợp m = 0");
  await expect(page.getByText(/Câu 1 có phần chưa lưu/)).toBeVisible();
  await form.getByRole("button", { name: "Lưu nháp" }).click();
  await expect(form.getByRole("alert")).toContainText("vừa được chấm ở nơi khác: 5 điểm");
  await expect(form.getByLabel("Nhận xét")).toHaveValue("Thiếu trường hợp m = 0");
  await form.getByRole("button", { name: "Giữ bản tôi gõ" }).click();
  await form.getByRole("button", { name: "Lưu nháp" }).click();
  await expect(form.getByText("Đã lưu nháp. Học sinh chưa thấy.")).toBeVisible();
  await page.screenshot({ path: ".next/e2e/grading.png", fullPage: true });

  const phone = await (await browser.newContext({ viewport: { width: 360, height: 760 } })).newPage();
  await signIn(phone, learner.login);
  await phone.goto(`/learner/exams/${examId}`);
  await expect(phone.getByText(/Gia sư đang chấm phần tự luận/)).toBeVisible();
  await expect(phone.getByText("Thiếu trường hợp m = 0")).toHaveCount(0);

  await back.click();
  await page.getByRole("dialog").getByRole("button", { name: "Trả bài" }).click();
  await expect(page.getByText("6,5/10 điểm")).toBeVisible();

  await phone.reload();
  await expect(phone.getByText("Thiếu trường hợp m = 0")).toBeVisible();
  await phone.getByRole("button", { name: "Xin xem lại điểm câu 1" }).click();
  await phone.getByLabel("Vì sao cần xem lại?").fill("Em có xét m = 0 ở dòng cuối");
  await phone.getByRole("button", { name: "Gửi gia sư" }).click();
  await expect(phone.getByText("Gia sư chưa trả lời.")).toBeVisible();

  await page.goto("/tutor/exams");
  await page.getByRole("link", { name: /Xem yêu cầu ở bài Bài có tự luận/ }).click();
  const request = page.getByRole("group", { name: "Trả lời yêu cầu ở câu 1" });
  await expect(request.getByRole("button", { name: "Giữ điểm" })).toBeDisabled();
  await request.getByLabel("Trả lời học sinh").fill("Đúng, cộng thêm 1 điểm");
  await request.getByLabel(/^Lập luận/).fill("4");
  await request.getByRole("button", { name: "Đổi điểm" }).click();
  await expect(page.getByText("7,5/10 điểm")).toBeVisible();
  await phone.reload();
  await expect(phone.getByText("7,5/10 điểm")).toBeVisible();
  await expect(phone.getByText(/Điểm đổi từ 4,5 thành 5,5/)).toBeVisible();
  expect(await phone.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true);
  await phone.screenshot({ path: ".next/e2e/grading-phone.png", fullPage: true });
});
