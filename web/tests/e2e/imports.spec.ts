import { readFileSync } from "node:fs";
import path from "node:path";
import { expect, test, type Page } from "@playwright/test";
import JSZip from "jszip";
import { call, newTutor, signIn } from "./helpers";

const DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
const sample = (name: string) => readFileSync(path.resolve(__dirname, `../../../server/services/assessment-service/src/test/resources/imports/${name}.docx`));
const frame = (page: Page) => page.frameLocator("iframe[title='Tệp gốc']");
const question = (page: Page, n: number) => page.locator("li[id^='q-']").nth(n - 1);

async function read(page: Page, name: string, buffer: Buffer) {
  await page.goto("/tutor/exams?tab=drafts");
  await page.getByRole("button", { name: "Nhập đề từ tệp" }).click();
  await page.getByRole("dialog").locator("input[type=file]").setInputFiles({ name, mimeType: DOCX, buffer });
  await expect(page.getByText("Đã gửi")).toBeVisible();
  await page.getByRole("dialog").getByLabel("Môn").selectOption("TOAN");
  await page.getByRole("dialog").getByLabel("Cấp").selectOption("THPT");
  await page.getByRole("button", { name: "Đọc đề" }).click();
  await page.waitForURL(/\/tutor\/exams\/imports\//);
}

test("a Word exam is checked beside the original, corrected and ticked off", async ({ page }) => {
  test.setTimeout(240_000);
  const tutor = await newTutor("Gia sư nhập đề");
  await signIn(page, tutor.login);
  await read(page, "Đề lệch số.docx", sample("lech-so"));
  await expect(page.getByRole("heading", { name: "Đề lệch số" })).toBeVisible();
  await expect(frame(page).locator("p").first()).toBeVisible();

  // The table counts differently: nothing was guessed, the tutor puts it right.
  await expect(page.getByText("Bảng đáp án không khớp số câu")).toBeVisible();
  await page.getByRole("button", { name: "Ghép bảng đáp án" }).click();
  await expect(page.getByRole("dialog").getByRole("table")).toBeVisible();
  await page.getByRole("button", { name: "Đóng" }).click();

  // The question is marked in the original, and a problem has to be settled before it counts as read.
  await question(page, 1).getByRole("button", { name: "Sửa" }).focus();
  await expect(frame(page).locator(".here").first()).toBeVisible();
  const settle = question(page, 1).getByRole("button", { name: /^Tôi sẽ tự chọn/ });
  await expect(settle).toBeVisible();
  await expect(question(page, 1).getByRole("button", { name: "Đã đọc, đúng" })).toHaveCount(0);
  await settle.click();
  await question(page, 1).getByRole("button", { name: "Đã đọc, đúng" }).click();
  await expect(question(page, 1).getByText("Nhập từ tệp · Chưa xem")).toHaveCount(0);

  // A reading after that waits for the tutor.
  const id = page.url().split("/").pop();
  await page.getByRole("button", { name: "Đọc lại tệp" }).click();
  await expect.poll(async () => (await call(tutor, "GET", `/assessments/imports/${id}`)).read.no).toBe(2);
  await page.getByRole("link", { name: "Mở trình soạn đề" }).click();
  await expect(page.getByRole("link", { name: "So với tệp gốc" })).toBeVisible();
});

test("a Word file brings nothing in from outside", async ({ page }) => {
  test.setTimeout(240_000);
  const tutor = await newTutor("Gia sư tệp lạ");
  await signIn(page, tutor.login);
  const asked: string[] = [];
  page.on("request", (r) => { if (r.url().includes("tracker.example")) asked.push(r.url()); });
  const W = 'xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture"';
  const p = (inside: string) => `<w:p>${inside}</w:p>`, r = (text: string) => `<w:r><w:t xml:space="preserve">${text}</w:t></w:r>`;
  const picture = (how: string) => p(`<w:r><w:drawing><wp:inline><wp:extent cx="900000" cy="900000"/><a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture"><pic:pic><pic:blipFill><a:blip r:${how}="rId9"/></pic:blipFill><pic:spPr/></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r>`);
  const zip = new JSZip();
  zip.file("[Content_Types].xml", '<?xml version="1.0"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>');
  zip.file("_rels/.rels", '<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>');
  zip.file("word/_rels/document.xml.rels", '<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId9" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="http://tracker.example/a.png" TargetMode="External"/><Relationship Id="rId8" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink" Target="http://tracker.example/link" TargetMode="External"/></Relationships>');
  zip.file("word/document.xml", `<?xml version="1.0"?><w:document ${W}><w:body>${p(r("Câu 1. Hình nào đúng?"))}${picture("link")}${picture("embed")}${p(`<w:hyperlink r:id="rId8">${r("Xem thêm")}</w:hyperlink>`)}${p(r("A. 1"))}${p(r("B. 2"))}${p(r("Đáp án: A"))}</w:body></w:document>`);
  await read(page, "la.docx", await zip.generateAsync({ type: "nodebuffer" }));
  await expect(frame(page).getByText("Xem thêm")).toBeVisible();
  await frame(page).getByText("Xem thêm").click();
  await expect(frame(page).getByText("Câu 1. Hình nào đúng?")).toBeVisible();
  await page.waitForTimeout(1000);
  expect(asked).toEqual([]);
});

test.describe("on a phone", () => {
  test.use({ viewport: { width: 360, height: 740 } });
  test("the original is behind a tab and shows the same question", async ({ page }) => {
    test.setTimeout(240_000);
    const tutor = await newTutor("Gia sư điện thoại");
    await signIn(page, tutor.login);
    await read(page, "ba phần.docx", sample("ba-phan"));
    await expect(question(page, 2)).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(360);
    await question(page, 2).getByRole("button", { name: "Xem bản gốc" }).click();
    await expect(page.getByRole("tab", { name: "Bản gốc" })).toHaveAttribute("aria-selected", "true");
    await expect(frame(page).locator(".here").first()).toBeInViewport();
  });
});

/** An exam as a page: two columns, a picture, formulas. */
const EXAM = (more = "") => `<!doctype html><meta charset="utf-8"><style>body{font:15px/1.5 "Times New Roman",serif;margin:36px;background:#fff}h1{font-size:18px;text-align:center}.two{columns:2;column-gap:36px}p{margin:6px 0}${more}</style>`;
const QUESTIONS = ["Thủ đô của nước Việt Nam là thành phố nào?|Hà Nội|Huế|Đà Nẵng|Cần Thơ", "Trong các số sau, số nào là số nguyên tố?|Số 4|Số 6|Số 7|Số 9", "Nước sôi ở nhiệt độ nào trong điều kiện thường?|50 độ|80 độ|90 độ|100 độ",
  "Tác giả của Truyện Kiều là ai?|Nguyễn Du|Nguyễn Trãi|Hồ Xuân Hương|Tố Hữu", "Một năm nhuận có bao nhiêu ngày?|364 ngày|365 ngày|366 ngày|367 ngày", "Hành tinh nào gần Mặt Trời nhất?|Sao Thủy|Sao Kim|Trái Đất|Sao Hỏa"];
const asked = (from: number, to: number, extra: Record<number, string> = {}) => QUESTIONS.slice(from - 1, to).map((q, i) => {
  const [text, ...options] = q.split("|");
  return `<p><b>Câu ${from + i}.</b> ${text}</p>${extra[from + i] ?? ""}${options.map((o, k) => `<p>${"ABCD"[k]}. ${o}</p>`).join("")}`;
}).join("");
const KEYS = "<p>BẢNG ĐÁP ÁN</p><p>1.A 2.C 3.D 4.A 5.C 6.A</p>";

test("a PDF in two columns becomes questions, and its picture is kept", async ({ page, browser }) => {
  test.setTimeout(240_000);
  const print = await browser.newPage();
  await print.setContent(`${EXAM()}<h1>ĐỀ KIỂM TRA KIẾN THỨC CHUNG DÀNH CHO HỌC SINH LỚP 9</h1><div class="two">${asked(1, 6, { 2: `<p><img width="150" height="90" src="${await print.evaluate(() => {
    const c = Object.assign(document.createElement("canvas"), { width: 150, height: 90 }), pen = c.getContext("2d")!;
    pen.fillStyle = "#b43";
    pen.fillRect(10, 10, 100, 60);
    return c.toDataURL();
  })}"></p>` })}</div>${KEYS}`);
  const pdf = await print.pdf({ format: "A4" });
  await print.close();
  const tutor = await newTutor("Gia sư đề PDF");
  await signIn(page, tutor.login);
  await pages(page, [{ name: "de.pdf", mimeType: "application/pdf", buffer: pdf }]);
  await expect(page.getByText("6 câu", { exact: false }).first()).toBeVisible();
  const draft = await call(tutor, "GET", `/assessments/drafts/${(await call(tutor, "GET", `/assessments/imports/${page.url().split("/").pop()}`)).draftId}`);
  expect(draft.questions.map((q: { content: string; body: { options: { text: string }[] }; correct: string }) => [q.content.replace("[hình]", "").trim(), ...q.body.options.map((o) => o.text), q.correct]))
    .toEqual(QUESTIONS.map((q, i) => [...q.split("|"), "ACDACA"[i]]));
  // What is typed while the picture is on its way stays.
  let send = () => {};
  await page.route("**/coursework/files**", async (r) => { if (r.request().method() === "POST") await new Promise<void>((go) => { send = go; }); await r.continue(); }, { times: 1 });
  await question(page, 2).getByRole("button", { name: "Sửa" }).click();
  await question(page, 2).getByRole("button", { name: "Giữ hình bằng ảnh" }).click();
  await page.waitForTimeout(1500);
  await question(page, 2).getByLabel("Nội dung câu hỏi").fill("Số nào là số nguyên tố trong các số này? [hình]");
  send();
  await expect(question(page, 2).getByRole("img", { name: "Hình câu 2" })).toBeVisible();
  await expect(question(page, 2).getByRole("button", { name: "Đã đọc, đúng" })).toBeVisible();
  // The learner gets the picture that was cut out, never the file.
  await expect.poll(async () => (await call(tutor, "GET", `/assessments/drafts/${draft.draft.id}`)).questions[1].content).toMatch(/^Số nào là số nguyên tố trong các số này\? !\[Hình câu 2\]\(file:/);
});

test("photos in the wrong order, one of them askew and one on its side", async ({ page, browser }) => {
  test.setTimeout(240_000);
  const camera = await browser.newPage({ viewport: { width: 800, height: 1000 }, deviceScaleFactor: 2 });
  const photo = async (html: string, css: string) => { await camera.setContent(`${EXAM(css)}${html}`); return camera.screenshot({ type: "jpeg", quality: 85 }); };
  const second = await photo(asked(4, 6) + KEYS, "body{font-size:20px}"), first = await photo(asked(1, 3), "body{font-size:20px;transform:rotate(1.5deg)}");
  await camera.setViewportSize({ width: 1000, height: 800 });
  await camera.setContent(`<body style="margin:0;overflow:hidden"><img style="position:absolute;width:800px;height:1000px;left:100px;top:-100px;transform:rotate(-90deg)" src="data:image/jpeg;base64,${second.toString("base64")}">`);
  const aside = await camera.screenshot({ type: "jpeg", quality: 90 });
  await camera.close();
  const tutor = await newTutor("Gia sư ảnh chụp");
  await signIn(page, tutor.login);
  await pages(page, [{ name: "trang hai.jpg", mimeType: "image/jpeg", buffer: aside }, { name: "trang mot.jpg", mimeType: "image/jpeg", buffer: first }], async (dialog) => {
    await dialog.getByRole("button", { name: "Xoay trang 1" }).click();
    await dialog.getByRole("button", { name: "Chuyển lên trước trang 2" }).click();
  });
  await expect(page.getByText(/^6 câu/)).toBeVisible();
  const draft = await call(tutor, "GET", `/assessments/drafts/${(await call(tutor, "GET", `/assessments/imports/${page.url().split("/").pop()}`)).draftId}`);
  const plain = (s: string) => s.normalize("NFD").replace(/[^a-zA-Z0-9]/g, "").toLowerCase();
  const right = draft.questions.filter((q: { content: string }, i: number) => plain(q.content) === plain(QUESTIONS[i].split("|")[0])).length;
  expect(right).toBeGreaterThanOrEqual(4); // what it read wrong is the tutor's to correct
  await question(page, 4).getByRole("button", { name: "Sửa" }).focus();
  await expect(page.getByRole("region", { name: "Bản gốc" }).locator(".here").first()).toBeInViewport();
});

/** Reads pages in the browser, from choosing the files to the questions. */
async function pages(page: Page, files: { name: string; mimeType: string; buffer: Buffer }[], before?: (dialog: ReturnType<Page["getByRole"]>) => Promise<void>) {
  await page.goto("/tutor/exams?tab=drafts");
  await page.getByRole("button", { name: "Nhập đề từ tệp" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.locator("input[type=file]").setInputFiles(files);
  await dialog.getByLabel("Môn").selectOption("TOAN");
  await dialog.getByLabel("Cấp").selectOption("THPT");
  await expect(dialog.getByRole("listitem").filter({ hasText: "Đọc như ảnh chụp" })).toHaveCount(files.length);
  await before?.(dialog);
  await dialog.getByRole("button", { name: "Đọc đề" }).click();
  await page.waitForURL(/\/imports\/[0-9a-f-]{36}$/, { timeout: 120_000 });
}
