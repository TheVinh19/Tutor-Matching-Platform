import { readFileSync, writeFileSync } from "node:fs";
import { expect, test } from "@playwright/test";
import { call, newTutor, signIn } from "./helpers";

const options = (...texts: string[]) => texts.map((text, i) => ({ id: "ABCDEFGHIJ"[i], text }));
const QUESTIONS = [
  { type: "MULTIPLE_CHOICE", content: "Rút gọn $\\frac{x^2-1}{x-1}$", explanation: "Phân tích tử.", body: { options: options("$x+1$", "$x-1$", "$\\sqrt{x}$", "1"), correct: "A" } },
  { type: "MULTI_SELECT", content: "Số nào chia hết cho 2?", explanation: "", body: { options: options("2", "3", "4", "5", "6"), correct: "ACE" } },
  { type: "TRUE_FALSE", content: "Cho hàm số $y=\\left|x\\right|$.", explanation: "", body: { options: options("Hàm số chẵn", "Hàm số lẻ", "$y\\ge 0$", "Đồ thị qua điểm (1; 2)"), correct: "A1B0C1D0" } },
  { type: "SHORT_ANSWER", content: "Tính $\\int_0^3 1\\,dx$", explanation: "", body: { accepted: [{ kind: "NUMBER", value: "3", tolerance: null }, { kind: "NUMBER", value: "3,0", tolerance: null }] } },
  { type: "ESSAY", content: "Chứng minh tổng ba góc của tam giác ABC bằng 180 độ.", explanation: "Kẻ đường thẳng song song.", maxPoints: 4, body: { rubric: [{ id: "1", name: "Lập luận", points: 4 }] } },
];
const essence = (q: { type: string; body: { options: { text: string }[]; correct: string | null; accepted: { value: string }[] } }) =>
  ({ type: q.type, options: q.body.options.length, correct: q.body.correct, accepted: q.body.accepted[0]?.value ?? null });

test("an exam goes out to Word with its answers and comes back the same, and prints on A4", async ({ page }) => {
  test.setTimeout(300_000);
  const tutor = await newTutor("Gia sư xuất đề");
  const { draft } = await call(tutor, "POST", "/assessments/drafts", { subjectCode: "TOAN", levelCode: "THPT", title: "Đề đủ năm dạng" });
  const [{ id: topicId }] = await call(tutor, "GET", "/assessments/topics?subject=TOAN&level=THPT");
  for (const q of QUESTIONS) await call(tutor, "POST", `/assessments/drafts/${draft.id}/questions`, { question: { topicId, difficulty: 1, ...q } });
  await signIn(page, tutor.login);

  await page.goto(`/tutor/exams/drafts/${draft.id}`);
  await page.getByRole("button", { name: "Xuất đề", exact: true }).click();
  const dialog = page.getByRole("dialog");
  const save = async () => {
    const button = dialog.getByRole("button", { name: "Tải tệp Word" });
    await expect(button).toBeEnabled();
    const [file] = await Promise.all([page.waitForEvent("download"), button.click()]);
    return { name: file.suggestedFilename(), data: readFileSync(await file.path()) };
  };
  const student = await save();
  expect(student.name).toBe("Đề đủ năm dạng.docx");
  await dialog.getByLabel(/Bản có đáp án/).check();
  const key = await save();
  expect(key.name).toBe("Đề đủ năm dạng - đáp án.docx");
  writeFileSync(".next/e2e/export-key.docx", key.data);

  // The print view has the same exam, and the browser makes a PDF of it.
  const print = await page.context().newPage();
  await print.goto((await dialog.getByRole("link", { name: "Mở bản in hoặc PDF" }).getAttribute("href"))!);
  await expect(print.getByText("BẢNG ĐÁP ÁN")).toBeVisible();
  await expect(print.getByText("a) Đ b) S c) Đ d) S")).toBeVisible();
  await print.goto(`/print/drafts/${draft.id}?kind=STUDENT`);
  await expect(print.getByText("Họ và tên:")).toBeVisible();
  await expect(print.getByText(/Lời giải|BẢNG ĐÁP ÁN|Lập luận/)).toHaveCount(0);
  await print.emulateMedia({ media: "print" });
  await expect(print.getByRole("button", { name: "In hoặc lưu PDF" })).toBeHidden();
  await print.screenshot({ path: ".next/e2e/export-print.png", fullPage: true });
  await print.close();

  await page.goto("/tutor/exams?tab=drafts");
  await page.getByRole("button", { name: "Nhập đề từ tệp" }).click();
  await dialog.locator("input[type=file]").setInputFiles({ name: key.name, mimeType: "application/vnd.openxmlformats-officedocument.wordprocessingml.document", buffer: key.data });
  await expect(page.getByText("Đã gửi")).toBeVisible();
  await dialog.getByLabel("Môn").selectOption("TOAN");
  await dialog.getByLabel("Cấp").selectOption("THPT");
  await page.getByRole("button", { name: "Đọc đề" }).click();
  await page.waitForURL(/\/tutor\/exams\/imports\//);
  const id = page.url().split("/").pop();
  await expect.poll(async () => (await call(tutor, "GET", `/assessments/imports/${id}`)).read.status).toBe("READY");
  const { draftId } = await call(tutor, "GET", `/assessments/imports/${id}`);
  const before = (await call(tutor, "GET", `/assessments/drafts/${draft.id}`)).questions, after = (await call(tutor, "GET", `/assessments/drafts/${draftId}`)).questions;
  expect(after.map(essence)).toEqual(before.map(essence));
  expect(after.map((q: { problems: string[] }) => q.problems)).toEqual([[], [], [], [], []]);
  expect(after[0].content).toContain("\\frac");
  expect(after[4].maxPoints).toBe(4);
  expect(after[0].explanation).toBe("Phân tích tử.");

  await page.setViewportSize({ width: 360, height: 760 });
  await page.goto(`/tutor/exams/drafts/${draft.id}`);
  await page.getByRole("button", { name: "Xuất đề", exact: true }).click();
  await expect(dialog.getByRole("button", { name: "Tải tệp Word" })).toBeEnabled();
  await page.screenshot({ path: ".next/e2e/export-phone.png" });
});
