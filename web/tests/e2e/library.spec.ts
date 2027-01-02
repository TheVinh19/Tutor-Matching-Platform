import { expect, test, type Page } from "@playwright/test";
import { call, exam as giveExam, newTutor, newUser, pay, proposed, signIn, until } from "./helpers";

const card = (page: Page, n: number) => page.getByRole("listitem").filter({ has: page.getByRole("checkbox", { name: `Câu ${n}`, exact: true }) });
const phone = (page: Page) => page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth);

test("a tutor keeps questions, settles duplicates and fills an exam from a folder", async ({ page }) => {
  test.setTimeout(240_000);
  const tutor = await newTutor("Gia sư giữ kho");
  const [topic] = await call(tutor, "GET", "/assessments/topics?subject=TOAN&level=THPT");
  const question = { topicId: topic.id, difficulty: 1, explanation: "", options: ["6", "9", "12", "27"], correct: "B" };
  const own = (content: string) => call(tutor, "POST", "/assessments/questions", { ...question, subjectCode: "TOAN", levelCode: "THPT", content });
  await own("Câu trùng thứ nhất"); await own("Câu trùng thứ hai"); await own("Câu trùng thứ ba");
  const { draft: { id } } = await call(tutor, "POST", "/assessments/drafts", { title: "Đề giữa kỳ của tôi", subjectCode: "TOAN", levelCode: "THPT", grade: 10 });
  for (const content of ["Câu trùng thứ nhất", "Câu trùng thứ hai", "Câu trùng thứ ba", "Câu hoàn toàn mới"]) await call(tutor, "POST", `/assessments/drafts/${id}/questions`, { question: { ...question, content, correct: "C" } });

  await signIn(page, tutor.login);
  await page.goto("/tutor/exams?tab=questions");
  await page.getByRole("button", { name: "Thư mục mới" }).click();
  await page.getByLabel(/Tên thư mục/).fill("Ôn giữa kỳ");
  await page.getByRole("dialog").getByRole("button", { name: "Tạo thư mục" }).click();
  await expect(page.getByRole("button", { name: /^Ôn giữa kỳ/ })).toBeVisible();

  await page.goto(`/tutor/exams/drafts/${id}`);
  await page.getByRole("checkbox", { name: "Chọn tất cả" }).check();
  await page.getByRole("button", { name: "Lưu vào kho" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel(/^Thư mục/).selectOption({ label: "Ôn giữa kỳ" });
  await dialog.getByRole("button", { name: "Lưu vào kho" }).click();
  await expect(dialog.getByText("3 câu đã có trong kho.")).toBeVisible();
  await expect(dialog.getByRole("button", { name: "Lưu vào kho" })).toBeDisabled();
  await page.screenshot({ path: ".next/e2e/library-duplicates.png" });
  await dialog.getByRole("group", { name: "Câu 1" }).getByLabel("Giữ câu trong kho").check();
  await dialog.getByRole("group", { name: "Câu 2" }).getByLabel("Giữ cả hai").check();
  await dialog.getByRole("group", { name: "Câu 3" }).getByLabel("Thay câu trong kho").check();
  await dialog.getByRole("button", { name: "Lưu vào kho" }).click();
  await expect(dialog.getByText("2 câu đã thêm vào kho, 1 câu trong kho đã thay, 1 câu có sẵn trong kho.")).toBeVisible();

  // The one that was replaced has its old text, and can have it back.
  await page.goto("/tutor/exams?tab=questions");
  await page.getByRole("searchbox", { name: "Tìm câu hỏi" }).fill("trùng thứ ba");
  await expect(page.getByText("1 kết quả trong cả kho")).toBeVisible();
  await page.getByRole("button", { name: /^Thao tác với câu/ }).click();
  await page.getByRole("menuitem", { name: "Lịch sử" }).click();
  await page.getByRole("button", { name: "Lấy lại bản 1" }).click();
  await until("the old answer", async () => (await call(tutor, "GET", `/assessments/questions/mine?q=${encodeURIComponent("trùng thứ ba")}`)).items[0].body.correct === "B");

  // A new one of another type, in the folder that is open; then the bin and back.
  await page.getByRole("button", { name: "Xóa bộ lọc" }).click();
  await page.getByRole("button", { name: /^Ôn giữa kỳ/ }).click();
  await page.getByRole("button", { name: "Thêm câu hỏi" }).click();
  await dialog.getByLabel("Môn").selectOption("TOAN");
  await dialog.getByLabel("Cấp").selectOption("THPT");
  await dialog.getByLabel("Dạng câu").selectOption({ label: "Trả lời ngắn" });
  await dialog.getByLabel("Nội dung câu hỏi").fill("Giải $2x = 5$");
  await dialog.getByLabel("Đáp án 1", { exact: true }).fill("2,5");
  await dialog.getByLabel("Chủ đề").selectOption(topic.id);
  await page.screenshot({ path: ".next/e2e/library-question.png" });
  await dialog.getByRole("button", { name: "Thêm vào kho" }).click();
  await expect(dialog).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Xem cả câu" })).toHaveCount(3);
  const short = page.getByRole("listitem").filter({ hasText: "Trả lời ngắn" });
  await short.getByRole("button", { name: /^Thao tác với câu/ }).click();
  await page.getByRole("menuitem", { name: "Bỏ vào thùng rác" }).click();
  await expect(page.getByRole("button", { name: "Xem cả câu" })).toHaveCount(2);
  await page.getByLabel("Trạng thái").selectOption({ label: "Thùng rác" });
  await page.getByRole("button", { name: /^Lấy lại câu/ }).click();
  await expect(page.getByText("Thùng rác trống.")).toBeVisible();
  await page.screenshot({ path: ".next/e2e/library-bin.png" });
  await page.getByRole("button", { name: "Xóa bộ lọc" }).click();
  await expect(page.getByRole("button", { name: "Xem cả câu" })).toHaveCount(3);
  await page.screenshot({ path: ".next/e2e/library.png", fullPage: true });
  await page.setViewportSize({ width: 360, height: 760 });
  expect(await phone(page)).toBe(true);
  await page.screenshot({ path: ".next/e2e/library-phone.png", fullPage: true });
  await page.setViewportSize({ width: 1440, height: 900 });

  // An exam out of the folder: nothing is added while there are too few, then as many as there are.
  const { draft: { id: second } } = await call(tutor, "POST", "/assessments/drafts", { title: "Đề từ bộ câu", subjectCode: "TOAN", levelCode: "THPT", grade: 10 });
  await page.goto(`/tutor/exams/drafts/${second}`);
  await page.getByRole("button", { name: "Lấy theo bộ câu" }).click();
  await dialog.getByLabel("Lấy từ").selectOption({ label: "Một thư mục trong kho của tôi" });
  await dialog.getByLabel(/^Thư mục/).selectOption({ label: "Ôn giữa kỳ" });
  await dialog.getByLabel("Chủ đề, dòng 1").selectOption(topic.id);
  await dialog.getByRole("button", { name: "Thêm 5 câu" }).click();
  await expect(dialog.getByText(/cần 5, có 2/)).toBeVisible();
  expect((await call(tutor, "GET", `/assessments/drafts/${second}`)).questions).toHaveLength(0);
  await dialog.getByRole("button", { name: "Thêm số đang có" }).click();
  await expect(card(page, 2)).toBeVisible();
  await expect(card(page, 3)).toHaveCount(0);

  await page.goto("/tutor/exams?tab=drafts");
  await expect(page.getByRole("link", { name: "Đề từ bộ câu" })).toBeVisible();
  await page.screenshot({ path: ".next/e2e/library-exams.png", fullPage: true });
});

test("one exam for two classes: the one that failed is tried again, and after a change the tutor says which version it gets", async ({ page }) => {
  test.setTimeout(300_000);
  const tutor = await newTutor("Gia sư hai lớp"), [an, binh] = [await newUser("LEARNER"), await newUser("LEARNER")];
  const first = await proposed(an, tutor), second = await proposed(binh, tutor, { preferredSlots: [{ dayOfWeek: 2, startTime: "15:00" }] });
  await pay(an, first); await pay(binh, second);
  await giveExam(tutor, first, "Đề cho hai lớp");
  const { items: [{ id }] } = await call(tutor, "GET", "/assessments/drafts");
  const got = async (who: typeof an) => (await call(who, "GET", "/assessments/exams/me")).length;
  const before = await got(an);

  await signIn(page, tutor.login);
  await page.goto(`/tutor/exams/drafts/${id}`);
  const dialog = page.getByRole("dialog");
  // The second class gets no answer: nobody knows whether it has the exam, so the same request goes out again.
  let drop = true;
  await page.route("**/assign", async (route) => {
    if (drop && route.request().postDataJSON().planId === second) { drop = false; await route.fetch(); return route.abort(); }
    return route.continue();
  });
  await page.getByRole("button", { name: "Giao bài" }).click();
  await expect(dialog.getByText(/đã nhận đề này ngày/)).toBeVisible();
  const other = dialog.getByRole("listitem").nth(1).getByRole("checkbox"), one = dialog.getByRole("listitem").nth(0).getByRole("checkbox");
  await one.check(); await other.check();
  await page.screenshot({ path: ".next/e2e/assign-two.png" });
  await dialog.getByRole("button", { name: "Giao bài cho 2 lớp" }).click();
  await expect(dialog.getByText("Lần giao trước chưa có phản hồi.")).toBeVisible();
  await dialog.getByRole("button", { name: /^Gửi lại/ }).click();
  await expect(dialog.getByText("Đã giao bài cho 2 lớp.")).toBeVisible();
  expect([await got(an) - before, await got(binh)]).toEqual([1, 1]);

  // The second class is refused, then the draft changes.
  await dialog.getByRole("button", { name: "Giao cho lớp khác" }).click();
  await page.unroute("**/assign");
  let refuse = true;
  await page.route("**/assign", (route) => refuse && route.request().postDataJSON().planId === second
    ? route.fulfill({ status: 409, contentType: "application/json", body: JSON.stringify({ code: "PLAN_NOT_ACTIVE", message: "Kỳ học chưa chốt", details: null, requestId: "x" }) }) : route.continue());
  await one.check(); await other.check();
  await dialog.getByRole("button", { name: "Giao bài cho 2 lớp" }).click();
  await expect(dialog.getByText("Chưa giao được: Kỳ học chưa chốt")).toBeVisible();
  expect(await got(an) - before).toBe(2);
  refuse = false;
  const { questions: [q] } = await call(tutor, "GET", `/assessments/drafts/${id}`);
  await call(tutor, "PATCH", `/assessments/drafts/${id}/questions/${q.id}`, { version: q.version, content: "Nội dung sửa giữa chừng" });
  await dialog.getByRole("button", { name: "Giao lại lớp này" }).click();
  await expect(dialog.getByText(/đã nhận bản trước khi sửa/)).toBeVisible();
  await page.screenshot({ path: ".next/e2e/assign-changed.png" });
  await dialog.getByRole("button", { name: "Khôi phục bản đã giao rồi giao" }).click();
  await expect(dialog.getByText("Đã giao bài cho 2 lớp.")).toBeVisible();
  expect([await got(an) - before, await got(binh)]).toEqual([2, 2]);
  const { draft, questions } = await call(tutor, "GET", `/assessments/drafts/${id}`);
  expect(questions[0].content).toBe(q.content);
  expect(draft.status).toBe("ACTIVE");
});
