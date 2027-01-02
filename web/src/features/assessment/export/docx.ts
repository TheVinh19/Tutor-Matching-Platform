import JSZip from "jszip";
import { mathParts } from "../../../lib/math.ts";
import { rich, type Inline } from "../../../lib/rich.ts";
import { LETTERS } from "../questions/answer-code.ts";
import { grouped, numberOf } from "../questions/groups.ts";
import { escaped, omml } from "./mathml-to-omml.ts";
import { keysOf, points, sectionHead, sharedFor, TYPE_REMARK, unequal } from "./outline.ts";
import type { ExamExport, ExportItem, TextFormat } from "@/types/api";

export type Picture = { data: Uint8Array; type: string; width: number; height: number };
/** What the file could not take as it is: formulas left as LaTeX, charts turned into tables, pictures that did not load. */
export type Lost = { formulas: number; charts: number; pictures: number };

const WIDTH = 6120000, HEIGHT = 8000000, PIXEL = 9525; // the widest and the highest picture, 17 cm and 22 cm
const CHART = { bar: "Biểu đồ cột", line: "Biểu đồ đường", pie: "Biểu đồ tròn" };

const texts = (e: ExamExport): string[] => [...e.stimuli.map((s) => s.content), ...e.questions.flatMap((q) => [q.content, ...q.options, q.key?.explanation ?? ""])];
export const picturesOf = (e: ExamExport) => [...new Set(texts(e).flatMap((t) => [...t.matchAll(/\]\(file:([0-9a-f-]{36})\)/gi)].map((m) => m[1])))];

/** The exam as a Word file, in the way people set exams, which is also the way the import reads them. */
export function build(exam: ExamExport, pictures: Map<string, Picture>): { zip: JSZip } & Lost {
  const lost: Lost = { formulas: 0, charts: 0, pictures: 0 }, zip = new JSZip(), used: string[] = [], out: string[] = [];

  const run = (text: string, style = "") => text.split("\n").map((line) => (line ? `<w:r>${style && `<w:rPr>${style}</w:rPr>`}<w:t xml:space="preserve">${escaped(line).replaceAll("\t", '</w:t><w:tab/><w:t xml:space="preserve">')}</w:t></w:r>` : "")).join("\n");
  const bold = (text: string) => run(text, "<w:b/>");
  const para = (content: string, format = "") => `<w:p>${format && `<w:pPr>${format}</w:pPr>`}${content}</w:p>`;
  const table = (rows: string[][], widths: number[]) => `<w:tbl><w:tblPr><w:tblW w:w="0" w:type="auto"/><w:tblBorders>${["top", "left", "bottom", "right", "insideH", "insideV"].map((s) => `<w:${s} w:val="single" w:sz="4" w:space="0" w:color="auto"/>`).join("")}</w:tblBorders></w:tblPr>`
    + `<w:tblGrid>${widths.map((w) => `<w:gridCol w:w="${w}"/>`).join("")}</w:tblGrid>${rows.map((r) => `<w:tr><w:trPr><w:cantSplit/></w:trPr>${widths.map((w, i) => `<w:tc><w:tcPr><w:tcW w:w="${w}" w:type="dxa"/></w:tcPr>${(r[i] ?? "").split("\n").map((l) => para(l)).join("")}</w:tc>`).join("")}</w:tr>`).join("")}</w:tbl>`;

  const math = (latex: string, style: string) => {
    const made = omml(latex);
    if (!made) lost.formulas++;
    return made ?? run(`$${latex}$`, style);
  };
  const picture = (id: string, alt: string) => {
    const p = pictures.get(id);
    if (!p) { lost.pictures++; return run(`[Thiếu ảnh${alt && `: ${alt}`}]`, "<w:i/>"); }
    if (!used.includes(id)) used.push(id);
    const n = used.indexOf(id) + 1, scale = Math.min(PIXEL, WIDTH / p.width, HEIGHT / p.height), cx = Math.round(p.width * scale), cy = Math.round(p.height * scale);
    return `<w:r><w:drawing><wp:inline distT="0" distB="0" distL="0" distR="0"><wp:extent cx="${cx}" cy="${cy}"/><wp:docPr id="${n}" name="Ảnh ${n}" descr="${escaped(alt)}"/><a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">`
      + `<pic:pic><pic:nvPicPr><pic:cNvPr id="${n}" name="Ảnh ${n}"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed="p${n}"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>`
      + `<pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="${cx}" cy="${cy}"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r>`;
  };
  /** A line break of the text is one between the runs. */
  const inline = (parts: Inline[], style = ""): string => parts.map((p) => {
    switch (p.kind) {
      case "text": return run(p.text, style);
      case "math": return math(p.text, style);
      case "image": return picture(p.id, p.alt);
      case "bold": return inline(p.children, `<w:b/>${style.replace("<w:b/>", "")}`);
      case "italic": return inline(p.children, style.includes("<w:i/>") ? style : style.replace(/(<w:b\/>)?/, "$1<w:i/>"));
      case "underline": return inline(p.children, style.replace('<w:u w:val="single"/>', "") + '<w:u w:val="single"/>');
    }
  }).join("");
  /** Lines of text and tables. */
  const blocks = (text: string, format: TextFormat): { line?: string; table?: string }[] => {
    const lines = (content: string) => content.split("\n").map((line) => ({ line }));
    if (format !== "RICH") return lines(inline(mathParts(text).map((p) => ({ kind: p.math ? "math" : "text", text: p.text }))));
    return rich(text).flatMap((n) => {
      switch (n.kind) {
        case "text": return lines(inline(n.children));
        case "list": return n.items.map((item, i) => ({ line: run(n.start === null ? "- " : `${n.start + i}. `) + inline(item) }));
        case "table": {
          const rows = [...(n.head ? [n.head] : []), ...n.rows], columns = Math.max(...rows.map((r) => r.length));
          return [{ table: table(rows.map((r, i) => r.map((c) => inline(c, n.head && i === 0 ? "<w:b/>" : ""))), Array(columns).fill(Math.floor(9600 / columns))) }];
        }
        case "chart":
          lost.charts++;
          return [{ line: run(CHART[n.form], "<w:i/>") }, { table: table(n.points.map((p) => [run(p.label), run(String(p.value).replace(".", ","))]), [4000, 2000]) }];
      }
    });
  };
  /** Puts the text below what is there; before: goes into its first line. */
  const write = (text: string, format: TextFormat, before = "", style = "") => {
    const all = blocks(text, format);
    if (before && all[0]?.line === undefined) all.unshift({ line: "" });
    all.forEach((b, i) => out.push(b.table ?? para((i === 0 ? before : "") + b.line, i === 0 && before.includes("<w:b/>") ? `<w:keepNext/>${style}` : style)));
    if (all.at(-1)?.table) out.push(para("")); // two tables in a row would grow together
  };

  out.push(para(bold(exam.title), '<w:jc w:val="center"/>'), para(run(`Thời gian làm bài: ${exam.durationMinutes} phút`), '<w:jc w:val="center"/>'));
  if (exam.code) out.push(para(bold(`Mã đề ${exam.code}`), '<w:jc w:val="center"/>'));
  const answers = exam.questions.some((q) => q.key);
  if (!answers) out.push(para(run("Họ và tên: ……………………………………………………  Lớp: ……………")));
  if (exam.instructions.trim()) write(exam.instructions, "PLAIN");

  grouped(exam, exam.questions).forEach(({ section, items, groups }, index) => {
    if (items.length === 0) return;
    const head = sectionHead(exam, index, items), worth = unequal(items);
    if (head) out.push(para(bold(head), "<w:keepNext/>"));
    if (section.instructions.trim()) write(section.instructions, "PLAIN");
    for (const { stimulus, items: together } of groups) {
      if (stimulus && together.length > 1) {
        out.push(para(run(sharedFor(together), "<w:i/>"), "<w:keepNext/>"));
        write(stimulus.content, stimulus.format);
      }
      for (const q of together) question(q, worth, stimulus && together.length === 1 ? stimulus : null);
    }
  });

  function question(q: ExportItem, worth: boolean, own: { content: string; format: TextFormat } | null) {
    const before = bold(`Câu ${numberOf(q.position, q.paper)}. `) + run([TYPE_REMARK[q.type], worth && `(${points(q.maxPoints)})`].filter(Boolean).map((r) => `${r} `).join(""), "<w:i/>");
    if (own) write(own.content, own.format, before);
    write(q.content, q.format, own ? "" : before);
    const label = (i: number) => bold(q.type === "TRUE_FALSE" ? `${LETTERS[i].toLowerCase()}) ` : `${LETTERS[i]}. `);
    if (q.options.some(Boolean) || !q.paper) { // else they are in the picture
      if (q.type !== "TRUE_FALSE" && q.options.length === 4 && q.options.every((o) => o.length <= 20 && !/[\n|!]/.test(o))) {
        out.push(para(q.options.map((o, i) => (i ? '<w:r><w:tab/></w:r>' : "") + label(i) + blocks(o, q.format).map((b) => b.line).join("")).join(""), `<w:tabs>${[2400, 4800, 7200].map((at) => `<w:tab w:val="left" w:pos="${at}"/>`).join("")}</w:tabs>`));
      } else q.options.forEach((o, i) => write(o, q.format, label(i), '<w:ind w:left="240"/>'));
    }
    if (!q.key) return;
    const solution = [...(q.key.explanation.trim() ? [{ text: q.key.explanation, format: q.format }] : []), ...q.key.rubric.map((r) => ({ text: `${r.name} (${points(r.points)})`, format: "PLAIN" as const }))];
    solution.forEach((s, i) => write(s.text, s.format, i === 0 ? run("Lời giải: ", "<w:b/><w:i/>") : ""));
  }

  const keys = keysOf(exam);
  if (keys.length > 0) out.push(para(bold("BẢNG ĐÁP ÁN"), '<w:keepNext/><w:pageBreakBefore/><w:jc w:val="center"/>'));
  for (const { head, answers } of keys) {
    if (head) out.push(para(bold(head), "<w:keepNext/>"));
    out.push(table([["Câu", "Đáp án"].map(bold), ...answers.map(([no, answer]) => [run(String(no)), blocks(answer, "PLAIN").map((b) => b.line).join(" ")])], [1200, 6000]), para(""));
  }

  const XML = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>', W = 'xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"', REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships", PACKAGE = "http://schemas.openxmlformats.org/package/2006", TYPE = "application/vnd.openxmlformats-officedocument.wordprocessingml";
  const kinds = new Map(used.map((id) => [id, pictures.get(id)!.type === "image/png" ? "png" : "jpeg"]));
  zip.file("[Content_Types].xml", `${XML}<Types xmlns="${PACKAGE}/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Default Extension="png" ContentType="image/png"/><Default Extension="jpeg" ContentType="image/jpeg"/>`
    + ["document:document.main", "styles:styles", "header1:header", "footer1:footer"].map((p) => p.split(":")).map(([file, type]) => `<Override PartName="/word/${file}.xml" ContentType="${TYPE}.${type}+xml"/>`).join("") + "</Types>");
  zip.file("_rels/.rels", `${XML}<Relationships xmlns="${PACKAGE}/relationships"><Relationship Id="r1" Type="${REL}/officeDocument" Target="word/document.xml"/></Relationships>`);
  zip.file("word/_rels/document.xml.rels", `${XML}<Relationships xmlns="${PACKAGE}/relationships">${["styles:styles", "header:header1", "footer:footer1"].map((p) => p.split(":")).map(([type, file]) => `<Relationship Id="${type}" Type="${REL}/${type}" Target="${file}.xml"/>`).join("")}`
    + used.map((id, i) => `<Relationship Id="p${i + 1}" Type="${REL}/image" Target="media/${i + 1}.${kinds.get(id)}"/>`).join("") + "</Relationships>");
  zip.file("word/styles.xml", `${XML}<w:styles ${W}><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii="Times New Roman" w:hAnsi="Times New Roman" w:eastAsia="Times New Roman" w:cs="Times New Roman"/><w:sz w:val="24"/><w:szCs w:val="24"/><w:lang w:val="vi-VN"/></w:rPr></w:rPrDefault>`
    + `<w:pPrDefault><w:pPr><w:spacing w:before="40" w:after="40"/></w:pPr></w:pPrDefault></w:docDefaults><w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/></w:style></w:styles>`);
  zip.file("word/header1.xml", `${XML}<w:hdr ${W}>${para(exam.code ? run(`Mã đề ${exam.code}`) : "", '<w:jc w:val="right"/>')}</w:hdr>`);
  zip.file("word/footer1.xml", `${XML}<w:ftr ${W}>${para('<w:r><w:t xml:space="preserve">Trang </w:t></w:r><w:fldSimple w:instr=" PAGE "><w:r><w:t>1</w:t></w:r></w:fldSimple>', '<w:jc w:val="center"/>')}</w:ftr>`);
  zip.file("word/document.xml", `${XML}<w:document ${W} xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math" xmlns:r="${REL}" xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture"><w:body>${out.join("")}`
    + `<w:sectPr><w:headerReference w:type="default" r:id="header"/><w:footerReference w:type="default" r:id="footer"/><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1134" w:right="1134" w:bottom="1134" w:left="1134" w:header="567" w:footer="567" w:gutter="0"/></w:sectPr></w:body></w:document>`);
  used.forEach((id, i) => zip.file(`word/media/${i + 1}.${kinds.get(id)}`, pictures.get(id)!.data));
  return { zip, ...lost };
}
