import assert from "node:assert/strict";
import { test } from "node:test";
import JSZip from "jszip";
import { build, picturesOf, type Picture } from "./docx.ts";
import type { ExamExport, ExportItem } from "@/types/api";

const IMAGE = "0b8f6d1e-0000-4000-8000-000000000001";
const key = (correct: string | null, more: Partial<NonNullable<ExportItem["key"]>> = {}) => ({ correct, accepted: [], rubric: [], explanation: "", ...more });
const item = (position: number, more: Partial<ExportItem>): ExportItem => ({ position, sectionId: null, stimulusId: null, type: "MULTIPLE_CHOICE", format: "PLAIN", maxPoints: 1, content: `Nội dung ${position}`, options: [], numeric: false, ...more });
const exam = (questions: ExportItem[], more: Partial<ExamExport> = {}): ExamExport => ({
  title: "Kiểm tra <15 phút>", durationMinutes: 15, instructions: "", sections: [{ id: null, title: "", instructions: "", points: 10, shuffle: true }], stimuli: [], questions, pages: [], codes: [], ...more,
});

async function open(e: ExamExport, pictures = new Map<string, Picture>()) {
  const { zip, ...said } = build(e, pictures);
  const read = await JSZip.loadAsync(await zip.generateAsync({ type: "uint8array" }));
  const xml = await read.file("word/document.xml")!.async("string");
  const lines = [...xml.matchAll(/<w:p>([^]*?)<\/w:p>/g)].map((p) => p[1].replace(/<w:tab\/>/g, "\t").replace(/<(?!\/?m:oMath)[^>]+>/g, "").replace(/<m:oMath>.*?<\/m:oMath>/g, "∎")).filter(Boolean);
  return { read, xml, lines, said };
}

test("every kind of question stands in the way the import reads it", async () => {
  const { lines, xml, said } = await open(exam([
    item(1, { options: ["một", "hai", "ba", "$x^2$"], maxPoints: 2 }),
    item(2, { type: "MULTI_SELECT", options: ["một lựa chọn dài hơn hai mươi chữ", "hai", "ba"], maxPoints: 2 }),
    item(3, { type: "TRUE_FALSE", options: ["một", "hai"], maxPoints: 1 }),
    item(4, { type: "SHORT_ANSWER", numeric: true, maxPoints: 1 }),
    item(5, { type: "ESSAY", maxPoints: 4, content: "dòng một\ndòng hai" }),
  ]));
  assert.ok(lines.includes("Kiểm tra &lt;15 phút&gt;"));
  assert.deepEqual(lines.slice(lines.findIndex((l) => l.startsWith("Câu 1."))), [
    "Câu 1. (2 điểm) Nội dung 1", "A. một\tB. hai\tC. ba\tD. ∎",
    "Câu 2. (Chọn nhiều đáp án) (2 điểm) Nội dung 2", "A. một lựa chọn dài hơn hai mươi chữ", "B. hai", "C. ba",
    "Câu 3. (Đúng/Sai) (1 điểm) Nội dung 3", "a) một", "b) hai",
    "Câu 4. (Trả lời ngắn) (1 điểm) Nội dung 4", "Câu 5. (Tự luận) (4 điểm) dòng một", "dòng hai",
  ]);
  assert.ok(!xml.includes("BẢNG ĐÁP ÁN"));
  assert.deepEqual(said, { formulas: 0, charts: 0, pictures: 0 });
});

test("sections say what they are worth, and a shared text says for which questions it is", async () => {
  const [a, b] = ["s1", "s2"];
  const { lines } = await open(exam([
    item(1, { sectionId: a, maxPoints: 1.5 }), item(2, { sectionId: a, maxPoints: 1.5 }),
    item(3, { sectionId: b, stimulusId: "t", maxPoints: 2 }), item(4, { sectionId: b, stimulusId: "t", maxPoints: 2 }), item(5, { sectionId: b, stimulusId: "u", maxPoints: 3 }),
  ], {
    sections: [{ id: a, title: "Trắc nghiệm", instructions: "Chọn một ý.", points: 3, shuffle: true }, { id: b, title: "PHẦN II. Đọc hiểu (7 điểm)", instructions: "", points: 7, shuffle: true }],
    stimuli: [{ id: "t", sectionId: b, format: "PLAIN", content: "Đoạn chung" }, { id: "u", sectionId: b, format: "PLAIN", content: "Đoạn riêng" }], code: "101", codes: ["101"],
  }));
  assert.deepEqual(lines.slice(lines.indexOf("PHẦN I. Trắc nghiệm (3 điểm)")), [
    "PHẦN I. Trắc nghiệm (3 điểm)", "Chọn một ý.", "Câu 1. Nội dung 1", "Câu 2. Nội dung 2", "PHẦN II. Đọc hiểu (7 điểm)",
    "Đọc nội dung sau và trả lời các câu từ 3 đến 4.", "Đoạn chung", "Câu 3. (2 điểm) Nội dung 3", "Câu 4. (2 điểm) Nội dung 4", "Câu 5. (3 điểm) Đoạn riêng", "Nội dung 5",
  ]);
  assert.ok(lines.includes("Mã đề 101"));
});

test("the copy with the answers has the solutions under the questions and a table at the end", async () => {
  const { lines } = await open(exam([
    item(1, { options: ["một", "hai"], key: key("B", { explanation: "Vì hai." }) }), item(2, { type: "MULTI_SELECT", options: ["một", "hai", "ba"], key: key("AC") }),
    item(3, { type: "TRUE_FALSE", options: ["một", "hai"], key: key("A1B0") }),
    item(4, { type: "SHORT_ANSWER", key: key(null, { accepted: [{ kind: "NUMBER", value: "3,5", tolerance: null, matchCase: false, spaces: null }, { kind: "NUMBER", value: "7/2", tolerance: null, matchCase: false, spaces: null }] }) }),
    item(5, { type: "ESSAY", key: key(null, { rubric: [{ id: "1", name: "Lập luận", points: 1 }] }) }),
  ]));
  assert.ok(lines.includes("Lời giải: Vì hai."));
  assert.deepEqual(lines.slice(lines.indexOf("Lời giải: Lập luận (1 điểm)")), ["Lời giải: Lập luận (1 điểm)", "BẢNG ĐÁP ÁN", "Câu", "Đáp án", "1", "B", "2", "A, C", "3", "a) Đ  b) S", "4", "3,5"]);
});

test("formatted text keeps its marks, tables and pictures, and what cannot be kept is counted", async () => {
  const e = exam([
    item(1, { format: "RICH", content: `**đậm** và $\\frac{1}{2}$\n| a | b |\n|---|---|\n| 1 | 2 |\n![Hình](file:${IMAGE})\n\`\`\`chart bar\nLan | 3\n\`\`\`` }),
    item(2, { content: "Tính $\\cancel{x}$" }), item(3, { format: "RICH", content: "![mất](file:0b8f6d1e-0000-4000-8000-000000000002)" }),
  ]);
  assert.deepEqual(picturesOf(e), [IMAGE, "0b8f6d1e-0000-4000-8000-000000000002"]);
  const { xml, read, lines, said } = await open(e, new Map([[IMAGE, { data: new Uint8Array([1, 2]), type: "image/png", width: 2000, height: 1000 }]]));
  assert.match(xml, /<w:b\/>.*?đậm/);
  assert.match(xml, /<m:f>/);
  assert.equal(xml.match(/<w:tbl>/g)!.length, 2);
  assert.match(xml, /<wp:extent cx="6120000" cy="3060000"\/>/); // as wide as the page allows
  assert.deepEqual([...(await read.file("word/media/1.png")!.async("uint8array"))], [1, 2]);
  assert.match(await read.file("word/_rels/document.xml.rels")!.async("string"), /Target="media\/1.png"/);
  assert.ok(lines.some((l) => l.includes("$\\cancel{x}$")));
  assert.ok(lines.some((l) => l.includes("[Thiếu ảnh: mất]")));
  assert.deepEqual(said, { formulas: 1, charts: 1, pictures: 1 });
});

test("an exam on pages gives the picture of each question, whose options are in it", async () => {
  const { lines } = await open(exam([item(1, { format: "RICH", content: "Vùng", options: ["", "", "", ""], paper: { page: 1, no: 7, box: [0, 0, 1, 1] } })], { pages: [IMAGE] }));
  assert.equal(lines.at(-1), "Câu 7. Vùng");
});
