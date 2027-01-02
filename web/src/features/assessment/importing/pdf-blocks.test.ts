import { test } from "node:test";
import assert from "node:assert/strict";
import { blocksOf, garbled, keysApart, lineOf, linesOf, paragraphs, picturesIn, unsure, withFigures, withoutFurniture, type Line, type Word } from "./pdf-blocks.ts";

const W = 600, H = 800;
/** Words of one line from x on, 6 wide for each letter. */
const words = (text: string, x: number, y: number, slope = 0): Word[] => {
  let at = x;
  return text.split(" ").map((t) => { const w = { text: t, box: [at, y + (at - x) * slope, t.length * 6, 10] as Word["box"] }; at += t.length * 6 + 4; return w; });
};
const texts = (lines: Line[]) => lines.map((l) => l.text);

test("words of a line that runs a little askew stay together, in reading order", () => {
  const page = [...words("A. một B. hai C. ba D. bốn", 50, 120, 0.05), ...words("Câu 1. Số nào là số nguyên tố trong các số sau?", 50, 100, 0.05)];
  assert.deepEqual(texts(linesOf(page, W)), ["Câu 1. Số nào là số nguyên tố trong các số sau?", "A. một B. hai C. ba D. bốn"]);
});

test("two columns are read one after the other, a heading over both first", () => {
  const page = [...words("ĐỀ KIỂM TRA MÔN TOÁN LỚP MƯỜI HAI HỌC KỲ MỘT NĂM HỌC NÀY", 100, 40)];
  for (let i = 0; i < 6; i++) page.push(...words(`Câu ${i + 1}. Câu bên trái số ${i + 1}`, 40, 100 + i * 20), ...words(`Câu ${i + 7}. Câu bên phải số ${i + 7}`, 330, 100 + i * 20));
  const lines = texts(linesOf(page, W));
  assert.match(lines[0], /^ĐỀ KIỂM TRA/);
  assert.deepEqual(lines.slice(1).map((l) => Number(/^Câu (\d+)/.exec(l)![1])), [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12]);
});

test("options set out with tabs are one line, not columns", () => {
  const page: Word[] = [];
  for (let i = 0; i < 6; i++) {
    page.push(...words(`Câu ${i + 1}. Tính nhanh`, 40, 100 + i * 40));
    "ABCD".split("").forEach((l, k) => page.push(...words(`${l}. ${k}`, 40 + k * 140, 120 + i * 40)));
  }
  assert.deepEqual(texts(linesOf(page, W)).slice(0, 2), ["Câu 1. Tính nhanh", "A. 0\tB. 1\tC. 2\tD. 3"]);
});

test("a line that goes on in the next one is one paragraph, a new question or option is not", () => {
  const line = (text: string, y: number, right: number): Line => ({ text, box: [40, y, right - 40, 10], doubtful: [], figure: false });
  const all = paragraphs([line("Câu 1. Một câu hỏi dài tới cuối dòng rồi", 100, 560), line("còn viết tiếp.", 114, 120), line("A. một phương án dài tới hết cả dòng này", 128, 558), line("B. hai", 142, 90), line("đứng riêng", 156, 100)]);
  assert.deepEqual(texts(all), ["Câu 1. Một câu hỏi dài tới cuối dòng rồi còn viết tiếp.", "A. một phương án dài tới hết cả dòng này", "B. hai", "đứng riêng"]);
  assert.deepEqual(all[0].box, [40, 100, 520, 24]);
});

test("what every page repeats at its edge is not part of a question", () => {
  const line = (text: string, y: number): Line => ({ text, box: [40, y, 300, 10], doubtful: [], figure: false });
  const pages = [[line("Trường THPT Lumi", 20), line("Câu 5. Hỏi gì?", 700), line("Trang 1/2 - Mã đề 101", 780)], [line("Trường THPT Lumi", 20), line("A. 1 B. 2 C. 3 D. 4", 60), line("2", 785)]];
  assert.deepEqual(withoutFurniture(pages, [H, H]).map(texts), [["Câu 5. Hỏi gì?"], ["A. 1 B. 2 C. 3 D. 4"]]);
  const options = [[line("A. 1 B. 2", 20)], [line("A. 3 B. 4", 20)]];
  assert.deepEqual(withoutFurniture(options, [H, H]), options, "options on top of two pages look alike too");
});

test("a picture stands between the lines beside it", () => {
  const line = (text: string, y: number): Line => ({ text, box: [40, y, 300, 10], doubtful: [], figure: false });
  const all = withFigures([line("Câu 1. Nhìn hình", 100), line("A. 1", 300)], [[60, 120, 200, 150]]);
  assert.deepEqual(all.map((l) => l.figure), [false, true, false]);
});

test("text in an old Vietnamese font is known by its signs", () => {
  assert.equal(garbled("C©u 1: KÕt qu¶ cña phÐp tÝnh lµ bao nhiªu? §¸p ¸n ®óng"), true);
  assert.equal(garbled("Câu 1: Kết quả của phép tính x² ≤ √2 + π là bao nhiêu? Đáp án đúng"), false);
  assert.equal(garbled("Question 1: Which is right? “One” – or two…"), false);
});

test("pictures of a page are found with their places", () => {
  const OPS = { save: 1, restore: 2, transform: 3, paintImageXObject: 4, paintInlineImageXObject: 5, paintFormXObjectBegin: 6, paintFormXObjectEnd: 7 };
  const ops = { fnArray: [1, 3, 4, 2, 4], argsArray: [null, [200, 0, 0, 100, 50, 600], ["a"], null, ["b"]] };
  assert.deepEqual(picturesIn(ops, OPS, [1, 0, 0, -1, 0, 800]), [[50, 100, 200, 100], [0, 799, 1, 1]]);
});

test("a small raised or lowered sign keeps its meaning, and the tutor is asked to look", () => {
  const line = lineOf([{ text: "x", box: [0, 10, 6, 12] }, { text: "2", box: [6, 7, 4, 7] }, { text: "+ H", box: [14, 10, 20, 12] }, { text: "2", box: [34, 17, 4, 7] }, { text: "O = k", box: [38, 10, 30, 12] }, { text: "n", box: [68, 7, 4, 7] }]);
  assert.equal(line.text, "x² + H₂O = kn");
  assert.deepEqual(line.doubtful, ["²", "₂", "n"]);
});

test("a line of only a few signs may be a piece of a fraction", () => {
  const line = (text: string): Line => ({ text, box: [40, 100, 30, 10], doubtful: [], figure: false });
  assert.deepEqual([line("2"), line("A."), line("Câu 3."), line("x + 1"), line("Đúng rồi bạn")].map((l) => unsure(l).doubtful), [["2"], [], [], ["x + 1"], []]);
});

test("words that a picture gave are marked when they were hard to read, and a line of nothing but those is a picture", () => {
  const word = (text: string, x: number, sure: number): Word => ({ text, box: [x, 10, 20, 10], sure });
  assert.deepEqual(lineOf([word("Câu", 0, 95), word("hởi", 25, 50)]).doubtful, ["hởi"]);
  const noise = unsure(lineOf([word("~|", 0, 20), word("=", 25, 31)]));
  assert.deepEqual([noise.figure, noise.text], [true, ""]);
});

test("the lines of all pages become blocks with their places on the pages as uploaded", () => {
  const line = (text: string, y: number): Line => ({ text, box: [60, y, 300, 20], doubtful: [], figure: false });
  const page = (fileId: string, turns: 0 | 2) => ({ page: { fileId, index: 0, turns, crop: null, removed: false, ocr: false }, width: W, height: H });
  const blocks = blocksOf([
    { ...page("b", 0), lines: [line("Câu 1. Giá 5$ hay *6*?", 80), { text: "", box: [60, 120, 300, 200], doubtful: [], figure: true }] },
    { ...page("a", 2), lines: [{ ...line("A. mộI B. hai", 80), doubtful: ["mộI"] }] },
    { ...page("c", 0), lines: [] },
  ]);
  assert.deepEqual(blocks.map((b) => [b.id, b.no, b.kind, b.text, b.note]), [
    ["b:0:0", 1, "TEXT", "Câu 1. Giá 5$ hay \\*6\\*?", null], ["b:0:1", 2, "UNREADABLE", "[hình]", null],
    ["a:0:0", 3, "TEXT", "A. mộI B. hai", "Khó đọc: mộI"], ["c:0:0", 4, "UNREADABLE", "[trang không đọc được]", null],
  ]);
  assert.deepEqual(blocks[0].box!.map((v) => Math.round(v * 1000) / 1000), [0.1, 0.1, 0.5, 0.025]);
  assert.deepEqual(blocks[2].box!.map((v) => Math.round(v * 1000) / 1000), [0.4, 0.875, 0.5, 0.025]);
});

test("pieces of one picture are one block", () => {
  const piece = (y: number): Line => ({ text: "", box: [50, y, 100, 20], doubtful: [], figure: true });
  assert.equal(blocksOf([{ page: { fileId: "a", index: 0, turns: 0, crop: null, removed: false, ocr: false }, width: W, height: H, lines: [piece(100), piece(130), piece(400)] }]).length, 2);
});

test("a table of answers under two columns is read after both", () => {
  const page: Word[] = [];
  for (let i = 0; i < 6; i++) page.push(...words(`Câu ${i + 1}. Câu bên trái`, 40, 100 + i * 20), ...words(`Câu ${i + 7}. Câu bên phải`, 330, 100 + i * 20));
  page.push(...words("BẢNG ĐÁP ÁN", 40, 240), ...words("1.A 2.B", 40, 260));
  assert.deepEqual(texts(linesOf(page, W)).slice(-3), ["Câu 12. Câu bên phải", "BẢNG ĐÁP ÁN", "1.A 2.B"]);
});

test("answers and options that were hard to read stay text: a guess to check is better than a picture there", () => {
  const line = (...all: string[]) => unsure(lineOf(all.map((text, i): Word => ({ text, box: [i * 25, 10, 20, 10], sure: 30 }))));
  assert.deepEqual([line("1.A", "2.C", "3.D"), line("A.", "x?"), line("~|", "=")].map((l) => l.figure), [false, false, true]);
  assert.deepEqual(line("1.A", "2.C").doubtful, ["1.A", "2.C"]);
});

test("a table of answers read without its spaces comes apart again", () => {
  assert.equal(keysApart("1A2.C3.D4.A"), "1A 2.C 3.D 4.A");
  assert.equal(keysApart("BẰNG ĐÁP ÁN"), "BẢNG ĐÁP ÁN");
  assert.equal(keysApart("Mã A1B2 là gì?"), "Mã A1B2 là gì?");
});

test("options that touch each other come apart, other words do not", () => {
  assert.equal(keysApart("A. ĐềuB. Vuông C. 3D. Tù"), "A. Đều B. Vuông C. 3 D. Tù");
  assert.equal(keysApart("Hộp sữaB. là gì?"), "Hộp sữaB. là gì?");
  assert.equal(keysApart("A. Vitamin B. B. Canxi"), "A. Vitamin B. B. Canxi");
});

test("the number a question or an answer begins with reads as the server expects it, like in a Word file", () => {
  const line = (text: string, y: number): Line => ({ text, box: [40, y, 200, 10], doubtful: [], figure: false });
  const blocks = blocksOf([{ page: { fileId: "a", index: 0, turns: 0, crop: null, removed: false, ocr: false }, width: W, height: H, lines: [line("1. a)Đ b)S", 100), line("2. 3,5", 200), line("- x_1", 300)] }]);
  assert.deepEqual(blocks.map((b) => b.text), ["1. a)Đ b)S", "2. 3,5", "\\- x\\_1"]);
});
