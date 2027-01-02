import { readFileSync } from "node:fs";
import path from "node:path";
import { expect, test, type Browser, type Page } from "@playwright/test";
import { call, newTutor, signIn, until, type User } from "./helpers";

/**
 * The standard set as a tutor sends it in: each file goes through pdf.js or Tesseract in the browser, the server makes questions of it, and they are compared with what a person wrote down in
 * imports/expected. ImportAccuracyTest does the same with the Word files. Real photos are not in the set: these are drawn, with what a camera adds.
 */
const FILES = path.resolve(__dirname, "../../../server/services/assessment-service/src/test/resources/imports");
type Expected = { no: number; content: string; options: string[]; correct: string | null; tables?: string[]; pictures?: number };
type Draft = { questions: { content: string; body: { options: { text: string }[]; correct: string | null; accepted: { value: string }[] }; correct: string | null; problems: string[] }[] };
const expected = (name: string): Expected[] => JSON.parse(readFileSync(`${FILES}/expected/${name}.json`, "utf8")).questions;
const words = (s: string) => s.replace(/!\[[^\]]*\]\([^)]*\)|\[hình\]/g, "").replace(/^\|.*\|$/gm, "").replace(/\s+/g, " ").trim();
/** Without accents and signs: what is left of a word when only an accent was misread. */
const bare = (s: string) => words(s).normalize("NFD").replace(/đ/gi, "d").replace(/[^a-zA-Z0-9]/g, "").toLowerCase();

async function read(page: Page, tutor: User, name: string, buffer: Buffer, mimeType: string, wanted: Expected[]) {
  await page.goto("/tutor/exams?tab=drafts");
  await page.getByRole("button", { name: "Nhập đề từ tệp" }).click();
  const dialog = page.getByRole("dialog"), start = Date.now();
  await dialog.locator("input[type=file]").setInputFiles({ name, mimeType, buffer });
  await dialog.getByLabel("Môn").selectOption("TOAN");
  await dialog.getByLabel("Cấp").selectOption("THPT");
  const go = dialog.getByRole("button", { name: "Đọc đề" });
  await expect(go).toBeEnabled({ timeout: 60_000 });
  await go.click();
  await page.waitForURL(/\/imports\/[0-9a-f-]{36}$/, { timeout: 120_000 });
  const source = () => call(tutor, "GET", `/assessments/imports/${page.url().split("/").pop()}`);
  await until("the server to read it", async () => (await source()).read.status === "READY");
  const seconds = (Date.now() - start) / 1000;
  const { questions }: Draft = await call(tutor, "GET", `/assessments/drafts/${(await source()).draftId}`);
  const sum = { found: questions.length, exact: 0, letters: 0, answers: 0, unmarked: 0, tables: 0, pictures: 0 };
  wanted.forEach((w, i) => {
    const q = questions[i];
    if (!q) return;
    const got = [q.content, ...q.body.options.map((o) => o.text)], want = [w.content, ...w.options];
    const same = (as: (s: string) => string) => got.length === want.length && got.every((t, k) => as(t) === as(want[k]));
    sum.exact += Number(same(words));
    sum.letters += Number(same(bare));
    const key = q.correct ?? q.body.correct ?? q.body.accepted[0]?.value ?? null;
    if (key === w.correct) sum.answers++;
    else if (key && !q.problems.length) sum.unmarked++;
    sum.tables += (w.tables ?? []).filter((t) => q.content.includes(t)).length;
    sum.pictures += q.content.includes("[hình]") || /!\[/.test(q.content) ? w.pictures ?? 0 : 0;
  });
  const of = wanted.length, tables = wanted.flatMap((w) => w.tables ?? []).length, pictures = wanted.reduce((n, w) => n + (w.pictures ?? 0), 0);
  console.log(`IMPORT ${name}: found ${sum.found}/${of}, exact ${sum.exact}/${of}, but for accents ${sum.letters}/${of}, answers ${sum.answers}/${of}, wrong answers not marked ${sum.unmarked}, tables ${sum.tables}/${tables}, pictures ${sum.pictures}/${pictures}, ${seconds.toFixed(1)} s`);
  expect(sum.unmarked).toBe(0);
  return sum;
}

test("PDF files with text", async ({ page }) => {
  test.setTimeout(240_000);
  const tutor = await newTutor("Gia sư bộ chuẩn PDF");
  await signIn(page, tutor.login);
  for (const name of ["bon-muoi-cau", "ba-phan", "bang-va-anh"]) {
    const wanted = expected(name), got = await read(page, tutor, `${name}.pdf`, readFileSync(`${FILES}/${name}.pdf`), "application/pdf", wanted);
    expect(got.found).toBe(wanted.length);
    expect(got.answers).toBe(wanted.length);
  }
});

const wanted = expected("kien-thuc");
const PAPER = `<h1>ĐỀ KIỂM TRA KIẾN THỨC CHUNG</h1>${wanted.map((q) => `<p><b>Câu ${q.no}.</b> ${q.content}</p>${q.options.map((o, k) => `<p>${"ABCD"[k]}. ${o}</p>`).join("")}`).join("")}<p>BẢNG ĐÁP ÁN</p><p>${wanted.map((q) => `${q.no}.${q.correct}`).join(" ")}</p>`;
/** The exam as a picture. css: what the machine or the camera does to it. */
async function shot(browser: Browser, css: string, scale = 2) {
  const camera = await browser.newPage({ viewport: { width: 800, height: 1130 }, deviceScaleFactor: scale });
  await camera.setContent(`<!doctype html><meta charset="utf-8"><style>html{background:#777}body{font:17px/1.45 "Times New Roman",serif;margin:0;padding:36px 48px;background:#fff;height:1058px;box-sizing:border-box}h1{font-size:19px;text-align:center}p{margin:5px 0}${css}</style>${PAPER}`);
  const picture = await camera.screenshot({ type: "jpeg", quality: 80 });
  await camera.close();
  return picture;
}

test("scans and photos", async ({ page, browser }) => {
  test.setTimeout(400_000);
  const tutor = await newTutor("Gia sư bộ chuẩn ảnh");
  await signIn(page, tutor.login);
  for (const [name, css, scale] of [["scan-nghieng.pdf", "body{transform:rotate(1.2deg);background:#f4f2ea}", 2], ["scan-den-trang.pdf", "html{filter:grayscale(1) contrast(1.6)}", 1.6]] as const) {
    const print = await browser.newPage();
    await print.setContent(`<body style="margin:0"><img style="width:100%" src="data:image/jpeg;base64,${(await shot(browser, css, scale)).toString("base64")}">`);
    const pdf = await print.pdf({ format: "A4" });
    await print.close();
    expect((await read(page, tutor, name, pdf, "application/pdf", wanted)).found).toBeGreaterThanOrEqual(5);
  }
  for (const [name, css] of [["anh-ro.jpg", "body{transform:rotate(-.8deg)}"], ["anh-nghieng.jpg", "body{transform:perspective(1600px) rotateX(6deg) rotate(2.5deg) scale(.95)}"], ["anh-toi-mo.jpg", "html{filter:brightness(.55) blur(.7px)}"]]) {
    expect((await read(page, tutor, name, await shot(browser, css), "image/jpeg", wanted)).found).toBeGreaterThanOrEqual(4);
  }
});
