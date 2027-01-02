import { expect, test, type Locator, type Page } from "@playwright/test";
import { call, newTutor, newUser, pay, proposed, signIn } from "./helpers";

const SECRET = "ĐÁP ÁN: 1A 2B 3C 4D 5A 6B";
const QUESTIONS = (from: number, to: number) => Array.from({ length: to - from + 1 }, (_, i) => `<p style="margin:40px 0"><b>Câu ${from + i}.</b> Nội dung câu ${from + i} trên trang đề.<br>A. một &nbsp; B. hai &nbsp; C. ba &nbsp; D. bốn</p>`).join("");

/** Draws a frame on an element, from and to in parts of it. */
async function drag(page: Page, on: Locator, [x, y]: [number, number], [x2, y2]: [number, number]) {
  const at = (await on.boundingBox())!, top = Math.max(at.y, 0);
  await page.mouse.move(at.x + x * at.width, top + y * at.height);
  await page.mouse.down();
  await page.mouse.move(at.x + ((x + x2) / 2) * at.width, top + ((y + y2) / 2) * at.height);
  await page.mouse.move(at.x + x2 * at.width, top + y2 * at.height);
  await page.mouse.up();
}

test("an exam is taken on its own pages, without the answers that were printed there", async ({ page, browser }) => {
  test.setTimeout(300_000);
  const print = await browser.newPage();
  await print.setContent(`<meta charset="utf-8"><body style="font:16px serif;margin:40px">${QUESTIONS(1, 3)}<div style="break-before:page;height:1px"></div><p id="key" style="font-size:22px;background:#fd0;height:120px;margin:0">${SECRET}</p>${QUESTIONS(4, 6)}`);
  const pdf = await print.pdf({ format: "A4", printBackground: true, title: SECRET } as object);
  await print.close();
  const [tutor, learner] = [await newTutor("Gia sư đề giấy"), await newUser("LEARNER")];
  const plan = await proposed(learner, tutor);
  await pay(learner, plan);
  const { draft } = await call(tutor, "POST", "/assessments/drafts", { planId: plan, title: "Đề trên giấy", kind: "PERIODIC" });

  await signIn(page, tutor.login);
  await page.goto(`/tutor/exams/drafts/${draft.id}`);
  await page.getByLabel("Chọn PDF hoặc ảnh đề").setInputFiles({ name: "de.pdf", mimeType: "application/pdf", buffer: pdf });
  await expect(page.getByText("Trang 1/2")).toBeVisible({ timeout: 60_000 });

  // The sheet. Putting question 4 on page 2 takes the ones after it along.
  const sheet = page.getByRole("form", { name: "Thêm phần vào phiếu" });
  await sheet.getByLabel("Số câu").fill("6");
  await sheet.getByLabel("Chủ đề cho mọi câu").selectOption({ index: 1 });
  await sheet.getByRole("button", { name: "Lập phiếu" }).click();
  await page.getByLabel("Trang của câu 4").selectOption("2");
  await expect(page.getByLabel("Trang của câu 6")).toHaveValue("2");
  for (let i = 1; i <= 6; i++) await page.getByRole("radiogroup", { name: `Đáp án câu ${i}` }).getByRole("radio", { name: "ABCDAB"[i - 1] }).click();
  await expect(page.getByText(/^Đã lưu/).first()).toBeVisible();

  // The answers printed on page 2 are covered.
  await page.getByLabel("Trang của câu 4").focus();
  await expect(page.getByText("Trang 2/2")).toBeVisible();
  await page.getByRole("button", { name: "Xoay, cắt, che" }).click();
  const area = page.getByRole("group", { name: /^Trang đang sửa/ });
  await expect(page.getByRole("img", { name: "Trang đang sửa" }).locator("canvas")).toBeVisible();
  await drag(page, area, [0.001, 0.001], [0.999, 0.14]);
  await page.getByRole("button", { name: "Che vùng này" }).click();
  await page.getByRole("button", { name: "Lưu trang" }).click();
  await expect(page.getByText("Trang 2/2")).toBeVisible({ timeout: 30_000 });

  // Question 1 is framed, so that it can be read alone.
  await page.getByRole("button", { name: "Khoanh vùng câu 1", exact: true }).click();
  await drag(page, page.getByRole("group", { name: /^Trang 1\. Kéo/ }), [0.05, 0.02], [0.95, 0.12]);
  await page.getByRole("button", { name: "Lưu vùng câu 1" }).click();
  await expect(page.getByText("Kéo một khung quanh câu 2.")).toBeVisible();
  await page.getByRole("button", { name: "Xong" }).click();
  await expect(page.getByText(/^5 câu chưa khoanh vùng/)).toBeVisible();

  // Not before the tutor has seen what the learner gets.
  await page.getByRole("button", { name: "Giao bài" }).click();
  await expect(page.getByRole("dialog").getByRole("button", { name: "Giao bài" })).toBeDisabled();
  await page.getByRole("button", { name: "Đóng" }).click();
  await page.getByRole("button", { name: "Bản học sinh nhận" }).click();
  await page.getByRole("button", { name: "Đã xem hết, đúng bản cần giao" }).click();
  await expect(page.getByText("Đã xem bản học sinh nhận")).toBeVisible();
  await page.getByRole("button", { name: "Giao bài" }).click();
  const dialog = page.getByRole("dialog");
  await expect(dialog.getByLabel("Đảo thứ tự phương án của mỗi câu")).toBeDisabled();
  await dialog.getByRole("button", { name: "Giao bài" }).click();
  await expect(dialog.getByText(/^Đã giao bài/)).toBeVisible();

  const exam = (await call(learner, "GET", "/assessments/exams/me")).find((e: { exam: { title: string } }) => e.exam.title === "Đề trên giấy").exam.id;
  const other = await browser.newContext({ viewport: { width: 1280, height: 800 } }), desk = await other.newPage();
  await signIn(desk, learner.login);
  await desk.goto(`/learner/exams/${exam}`);
  await desk.getByRole("button", { name: "Bắt đầu làm bài" }).click();
  const picture = desk.getByRole("img", { name: /^Trang \d của đề/ });
  await expect(picture).toHaveAccessibleName("Trang 1 của đề");

  // Choosing a question opens its page; another page does not change the question.
  const pick = (on: Page, n: number, letter: string) => on.getByRole("radiogroup", { name: `câu ${n}`, exact: true }).getByRole("radio", { name: letter }).click();
  await pick(desk, 4, "D");
  await expect(picture).toHaveAccessibleName("Trang 2 của đề");
  await desk.getByRole("button", { name: "Trang trước" }).click();
  await expect(picture).toHaveAccessibleName("Trang 1 của đề");
  await expect(desk.locator("li[aria-current=true]")).toContainText("Câu 4");
  await expect(desk.getByText("Nội dung câu")).toHaveCount(0);
  await expect(desk.getByText(/Đã lưu lúc/)).toBeVisible();

  // The page as it reaches the learner: black where the answers were, and nothing of the file in it.
  const file = await call(learner, "POST", `/assessments/exams/${exam}/start`).then((a) => a.pages[1]);
  const sent = await (await desk.request.get(`/bff/v1/coursework/files/${file}`)).body();
  expect(sent.subarray(0, 3).toString("hex")).toBe("ffd8ff");
  for (const trace of ["Exif", "xmp", "%PDF", "P\0N"]) expect(sent.includes(trace)).toBe(false);
  const light = await desk.evaluate(async (data) => {
    const image = await createImageBitmap(await (await fetch(data)).blob()), c = Object.assign(document.createElement("canvas"), { width: image.width, height: image.height }), pen = c.getContext("2d")!;
    pen.drawImage(image, 0, 0);
    const d = pen.getImageData(Math.round(image.width * 0.01), Math.round(image.height * 0.01), Math.round(image.width * 0.98), Math.round(image.height * 0.12)).data;
    return d.reduce((most, v, i) => (i % 4 === 3 ? most : Math.max(most, v)), 0);
  }, `data:image/jpeg;base64,${sent.toString("base64")}`);
  expect(light).toBeLessThan(16);
  await other.close();

  // The same attempt on a phone: the pages and the sheet take turns, each where it was.
  const pocket = await browser.newContext({ viewport: { width: 360, height: 740 }, hasTouch: true, isMobile: true }), phone = await pocket.newPage();
  await signIn(phone, learner.login);
  await phone.goto(`/learner/exams/${exam}`);
  await expect(phone.getByRole("radiogroup", { name: "câu 4", exact: true }).getByRole("radio", { name: "D" })).toBeChecked();
  expect(await phone.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(360);
  await pick(phone, 6, "B");
  await expect(phone.getByText(/Đã lưu lúc/)).toBeVisible(); // it takes a line of its own
  const before = await phone.evaluate(() => window.scrollY);
  expect(before).toBeGreaterThan(100);
  await phone.getByRole("button", { name: "Xem trang đề" }).click();
  await expect(phone.getByRole("img", { name: "Trang 2 của đề" })).toBeInViewport();
  await expect(phone.getByRole("radiogroup", { name: "câu 6", exact: true })).toBeHidden();
  const room = phone.getByRole("group", { name: "Trang 2, cuộn để xem" });
  for (let i = 0; i < 2; i++) await phone.getByRole("button", { name: "Phóng to" }).click();
  const moved = await room.evaluate((el) => { el.scrollTo(120, 200); return [el.scrollLeft, el.scrollTop]; });
  await phone.getByRole("button", { name: "Về phiếu trả lời" }).click();
  expect(Math.abs((await phone.evaluate(() => window.scrollY)) - before)).toBeLessThan(2);
  await phone.getByRole("button", { name: "Xem trang đề" }).click();
  expect(await room.evaluate((el) => [el.scrollLeft, el.scrollTop])).toEqual(moved);
  await phone.getByRole("button", { name: "Về phiếu trả lời" }).click();
  for (const [n, letter] of [[1, "A"], [2, "B"], [3, "A"]] as const) await pick(phone, n, letter);
  await expect(phone.getByText(/Đã lưu lúc/)).toBeVisible();
  await phone.getByRole("button", { name: "Nộp bài" }).click();
  await phone.getByRole("button", { name: "Nộp bài" }).click();
  await expect(phone.getByText("4/6 câu đúng")).toBeVisible();
  await phone.getByRole("button", { name: "Xem câu 5 ở trang 2" }).click();
  await expect(phone.getByRole("img", { name: "Trang 2 của đề" })).toBeInViewport();
  await pocket.close();
});
