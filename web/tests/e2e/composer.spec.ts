import { randomUUID } from "node:crypto";
import { expect, test, type Page } from "@playwright/test";
import { call, newTutor, newUser, pay, proposed, signIn, until } from "./helpers";

const PNG = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAACgAAAAeCAIAAADRv8uKAAAAK0lEQVR4nO3NMQ0AAAgDsMlBE4qRhQw4mvRvputExGKxWCwWi8VisVj8N16ZMgs77CzDpgAAAABJRU5ErkJggg==", "base64");
const body = (more: object) => ({ format: "PLAIN", options: [], correct: null, rule: null, accepted: [], fixedOrder: false, rubric: [], paper: null, ...more });
const options = (...texts: string[]) => texts.map((text, i) => ({ id: "ABCD"[i], text }));
const card = (page: Page, n: number) => page.getByRole("listitem").filter({ has: page.getByRole("checkbox", { name: `Câu ${n}`, exact: true }) });
const saved = (page: Page) => expect(page.getByText(/Đã lưu/).first()).toBeVisible();
/** What a question says, without the line with its number. */
const words = async (page: Page, list: string) => (await page.locator(list).allInnerTexts()).map((t) => t.split("\n").slice(1).join(" ").replace(/\s+/g, " ").trim());

test("a tutor arranges, converts and previews an exam, and the learner gets what the preview showed", async ({ page }) => {
  test.setTimeout(300_000);
  const [tutor, learner] = [await newTutor("Gia sư soạn đề"), await newUser("LEARNER")];
  const plan = await proposed(learner, tutor);
  await pay(learner, plan);
  const [topic] = await call(tutor, "GET", "/assessments/topics?subject=TOAN&level=THPT");
  const { draft: { id } } = await call(tutor, "POST", "/assessments/drafts", { planId: plan, title: "Đề nhiều phần", kind: "PERIODIC", grade: 10 });
  const add = (question: object) => call(tutor, "POST", `/assessments/drafts/${id}/questions`, { question: { topicId: topic.id, difficulty: 1, explanation: "", ...question } });
  await add({ content: "Tính $x^2$ khi $x = 3$", options: ["6", "9", "12", "27"], correct: "B" });
  await add({ content: "Số nào là số nguyên tố?", options: ["4", "7", "9", "15"], correct: "B" });
  await add({ type: "SHORT_ANSWER", content: "Giải $2x = 5$", body: body({ accepted: [{ kind: "NUMBER", value: "2,5", tolerance: null, matchCase: false, spaces: null }] }) });

  await signIn(page, tutor.login);
  await page.goto(`/tutor/exams/drafts/${id}`);

  // A picture in an option makes the question rich and keeps its words.
  await card(page, 1).getByRole("button", { name: "Sửa" }).click();
  await card(page, 1).getByRole("button", { name: "Chèn ảnh: Phương án C" }).click();
  await page.getByLabel("Tệp ảnh").setInputFiles({ name: "hinh.png", mimeType: "image/png", buffer: PNG });
  await page.getByLabel("Mô tả ảnh").fill("Hình chữ nhật màu cam");
  await page.getByRole("dialog").getByRole("button", { name: "Chèn ảnh" }).click();
  await expect(card(page, 1).getByRole("img", { name: "Hình chữ nhật màu cam" })).toBeVisible();
  await saved(page);

  // Another type loses the options; undo brings them back, also after a reload.
  await card(page, 1).getByLabel("Dạng câu").selectOption({ label: "Tự luận" });
  await expect(card(page, 1).getByRole("alert")).toContainText("4 phương án và đáp án đúng");
  await card(page, 1).getByRole("button", { name: "Đổi dạng" }).click();
  await expect(card(page, 1).getByLabel("Phương án C", { exact: true })).toHaveCount(0);
  await page.getByRole("button", { name: "Hoàn tác" }).click();
  await expect(card(page, 1).getByLabel("Phương án C", { exact: true })).toHaveValue(/file:/);
  await until("the undo to be saved", async () => (await call(tutor, "GET", `/assessments/drafts/${id}`)).questions[0].type === "MULTIPLE_CHOICE");
  await page.reload();
  await expect(card(page, 1).getByRole("img", { name: "Hình chữ nhật màu cam" })).toBeVisible();

  // Two sections and a shared text with a table.
  await page.getByRole("button", { name: "Chia đề thành phần" }).click();
  await page.getByLabel(/Tên phần/).fill("Trắc nghiệm");
  await page.getByLabel(/Tổng điểm của phần/).fill("4");
  await page.getByRole("dialog").getByRole("button", { name: "Lưu", exact: true }).click();
  await page.getByRole("button", { name: "Thêm phần" }).click();
  await page.getByLabel(/Tên phần/).fill("Trả lời ngắn");
  await page.getByLabel(/Tổng điểm của phần/).fill("6");
  await page.getByRole("dialog").getByRole("button", { name: "Thêm phần", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Phần 2: Trả lời ngắn" })).toBeVisible();
  await page.getByRole("button", { name: "Thêm ngữ liệu chung" }).last().click();
  await page.getByRole("textbox", { name: "Nội dung ngữ liệu" }).fill("Bảng giá vé:");
  await page.getByRole("dialog").getByRole("button", { name: "Chèn bảng" }).click();
  await page.getByRole("dialog", { name: "Chèn bảng" }).getByRole("button", { name: "Chèn bảng" }).click();
  await page.getByRole("button", { name: "Lưu ngữ liệu" }).click();
  await expect(page.getByRole("columnheader", { name: "Cột 1" })).toBeVisible();

  // The keyboard takes question 3 into the next section, the menu binds it to the text, a drag changes the first two.
  await page.locator("[id^=grip-]").nth(2).focus();
  await page.keyboard.press("ArrowDown");
  await expect(page.getByText("Giờ là câu 3, Phần 2: Trả lời ngắn")).toBeAttached();
  await page.getByRole("button", { name: "Thao tác với câu 3" }).click();
  await page.getByRole("menuitem", { name: /Gắn với ngữ liệu 1/ }).click();
  await expect(page.getByText("Ngữ liệu cho câu 3")).toBeVisible();
  await card(page, 1).evaluate((el) => el.scrollIntoView()); // out from under the toolbar that stays at the top
  const [grip, onto] = [await page.locator("[id^=grip-]").nth(1).boundingBox(), await card(page, 1).boundingBox()];
  await page.mouse.move(grip!.x + 10, grip!.y + 10);
  await page.mouse.down();
  await page.mouse.move(onto!.x + 60, onto!.y + 30, { steps: 8 });
  await page.mouse.up();
  await expect(card(page, 1)).toContainText("Số nào là số nguyên tố?");
  await page.getByRole("button", { name: "Hoàn tác" }).click();
  await expect(card(page, 1)).toContainText("khi");
  await page.getByRole("button", { name: "Làm lại" }).click();
  await expect(card(page, 1)).toContainText("Số nào là số nguyên tố?");

  // A problem leads to its field.
  await add({ type: "ESSAY", content: "", maxPoints: 2, body: body({ rubric: [] }) });
  await page.reload();
  await page.getByRole("button", { name: /\d+ lỗi/ }).click();
  await page.getByRole("button", { name: "Câu 4: Chưa có nội dung câu hỏi" }).click();
  await expect(card(page, 4).getByLabel("Đề bài")).toBeFocused();
  await page.keyboard.type("Trình bày cách giải.");
  await expect(page.getByRole("button", { name: "Giao được" })).toBeVisible();

  // No answers in the preview until asked for; then the same words reach the learner.
  await page.getByRole("button", { name: "Xem trước" }).click();
  const preview = page.getByTestId("preview");
  await expect(preview.getByText("Đáp án: 2,5")).toHaveCount(0);
  await page.getByLabel("Xem đáp án").check();
  await expect(preview.getByText("Đáp án: 2,5")).toBeVisible();
  await page.getByLabel("Xem đáp án").uncheck();
  const shown = await words(page, "[data-testid=preview] ol > li");
  await page.getByRole("button", { name: "Điện thoại" }).click();
  expect((await preview.boundingBox())!.width).toBeLessThanOrEqual(375);
  expect(await preview.evaluate((e) => e.scrollWidth <= e.clientWidth)).toBe(true);
  await page.screenshot({ path: ".next/e2e/composer-preview-phone.png" });
  await page.getByRole("button", { name: "Đóng" }).click();
  await page.screenshot({ path: ".next/e2e/composer.png", fullPage: true });

  await page.getByRole("button", { name: "Giao bài" }).click();
  await page.getByLabel("Đảo thứ tự phương án của mỗi câu").uncheck();
  await page.getByRole("dialog").getByRole("button", { name: "Giao bài" }).click();
  await expect(page.getByText("Đã giao bài.")).toBeVisible();
  const [{ exam }] = await call(learner, "GET", "/assessments/exams/me");
  const { draft, questions } = await call(tutor, "GET", `/assessments/drafts/${id}`);
  await call(tutor, "PATCH", `/assessments/drafts/${id}/questions/${questions[0].id}`, { version: questions[0].version, content: "Đã sửa sau khi giao" });
  expect(draft.layout.sections).toHaveLength(2);

  await signIn(page, learner.login);
  await page.goto(`/learner/exams/${exam.id}`);
  await page.getByRole("button", { name: "Bắt đầu làm bài" }).click();
  await expect(page.getByRole("heading", { name: "Phần 1: Trắc nghiệm" })).toBeVisible();
  const got = await words(page, "li[id^=q]");
  expect(got.slice(0, 3)).toEqual(shown.slice(0, 3)); // an essay has a place for photos besides
  expect(got[3]).toContain("Trình bày cách giải.");
  await expect(page.getByRole("img", { name: "Hình chữ nhật màu cam" })).toBeVisible();
  await page.screenshot({ path: ".next/e2e/take.png", fullPage: true });
});

test("an exam of 12 + 4 + 6 questions is marked by the rules of each type", async ({ page }) => {
  test.setTimeout(300_000);
  const [tutor, learner] = [await newTutor("Gia sư chấm điểm"), await newUser("LEARNER")];
  const plan = await proposed(learner, tutor);
  await pay(learner, plan);
  const [topic] = await call(tutor, "GET", "/assessments/topics?subject=TOAN&level=THPT");
  const sections = [["Nhiều lựa chọn", 3], ["Đúng sai", 4], ["Trả lời ngắn", 3]].map(([title, points]) => ({ id: randomUUID(), title, points, instructions: "", shuffle: true }));
  const { draft: { id, revision } } = await call(tutor, "POST", "/assessments/drafts", { planId: plan, title: "Đề 12 + 4 + 6", kind: "PERIODIC", grade: 10 });
  await call(tutor, "PUT", `/assessments/drafts/${id}/layout`, { revision, sections, stimuli: [] });
  const add = (section: number, question: object) => call(tutor, "POST", `/assessments/drafts/${id}/questions`, { sectionId: sections[section].id, question: { topicId: topic.id, difficulty: 1, explanation: "", ...question } });
  for (let n = 1; n <= 12; n++) await add(0, { content: `Chọn số ${n}`, body: body({ options: options(`${n}`, `${n + 1}`, `${n + 2}`, `${n + 3}`), correct: "A" }), type: "MULTIPLE_CHOICE" });
  for (let n = 1; n <= 4; n++) await add(1, { content: `Xét số ${n}`, body: body({ options: options("dương", "âm", "nguyên", "bằng 0"), correct: "A1B0C1D0", rule: "STEPS" }), type: "TRUE_FALSE" });
  for (let n = 1; n <= 6; n++) await add(2, { content: `Tính ${n} : 2`, body: body({ accepted: [{ kind: "NUMBER", value: `${n}/2`, tolerance: null, matchCase: false, spaces: null }] }), type: "SHORT_ANSWER" });
  const give = async () => {
    const now = (await call(tutor, "GET", `/assessments/drafts/${id}`)).draft.revision;
    return (await call(tutor, "POST", `/assessments/drafts/${id}/assign`, { clientRequestId: randomUUID(), planId: plan, revision: now, shuffleOptions: false })).examId as string;
  };
  const best = (n: number) => (n <= 12 ? "A" : n <= 16 ? "A1B0C1D0" : String((n - 16) / 2).replace(".", ","));
  const score = async (answers: { position: number; choice: string }[]) => {
    const exam = await give(), { attemptId } = await call(learner, "POST", `/assessments/exams/${exam}/start`);
    return (await call(learner, "POST", `/assessments/exams/${exam}/attempts/${attemptId}/submit`, { answers: answers.map((a) => ({ ...a, version: 0 })) })).attempt.score;
  };
  const all = Array.from({ length: 22 }, (_, i) => ({ position: i + 1, choice: best(i + 1) }));
  expect(await score(all)).toBe(10);
  // Every statement question with three of four right: 50 % of 4 points; two short answers wrong: 1 point less.
  expect(await score(all.map((a) => (a.position > 12 && a.position <= 16 ? { ...a, choice: "A1B0C1D1" } : a.position > 20 ? { ...a, choice: "99" } : a)))).toBe(7);
  expect(await score([])).toBe(0);

  // The same on a page: one of each type by hand.
  const exam = await give();
  await signIn(page, learner.login);
  await page.goto(`/learner/exams/${exam}`);
  await expect(page.getByText("4 câu đúng/sai")).toBeVisible();
  await page.getByRole("button", { name: "Bắt đầu làm bài" }).click();
  await page.getByRole("radiogroup", { name: "câu 1", exact: true }).getByRole("radio", { name: /^A\./ }).click();
  for (const [letter, yes] of [["A", "Đúng"], ["B", "Sai"], ["C", "Đúng"], ["D", "Sai"]]) await page.getByRole("radiogroup", { name: `câu 13, ý ${letter}` }).getByRole("radio", { name: yes }).click();
  await page.getByLabel("Câu trả lời câu 17").fill("0.5");
  await expect(page.getByText(/Đã lưu lúc/)).toBeVisible();
  await page.getByRole("button", { name: "Nộp bài" }).click();
  await page.getByRole("button", { name: "Nộp bài" }).click();
  await until("the result", () => call(learner, "GET", `/assessments/exams/${exam}/result`).catch(() => null));
  await expect(page.getByText("1,75").first()).toBeVisible();
});
