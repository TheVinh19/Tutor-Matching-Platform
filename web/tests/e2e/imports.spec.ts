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
  await page.getByLabel("Môn").selectOption("TOAN");
  await page.getByLabel("Cấp").selectOption("THPT");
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
