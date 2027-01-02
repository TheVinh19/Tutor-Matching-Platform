import { plainToRich } from "../../../lib/rich.ts";
import { pageKey, toOriginal, type Page } from "./pages.ts";
import type { SourceBlock } from "@/types/api";

/** Places here are in the units of the page (points, or dots of a picture): x, y from the top left corner, width, height. */
type Place = [number, number, number, number];
export type Word = { text: string; box: Place; /** From 0 to 100; left out when it is not a guess. */ sure?: number; /** From a font for formulas, or a sign no font explains. */ strange?: boolean };
/** doubtful: words that were hard to read. figure: a picture, without text. */
export type Line = { text: string; box: Place; doubtful: string[]; figure: boolean; noise?: boolean };

const SURE = 70, NOISE = 45;
const right = (b: Place) => b[0] + b[2], bottom = (b: Place) => b[1] + b[3];
export function around(boxes: Place[]): Place {
  const x = Math.min(...boxes.map((b) => b[0])), y = Math.min(...boxes.map((b) => b[1]));
  return [x, y, Math.max(...boxes.map(right)) - x, Math.max(...boxes.map(bottom)) - y];
}
/** Where a question, an option, an answer or a part begins; never the rest of the line above. */
const STARTS = /^\s*(?:(?:câu|bài|question|phần|part|section)\s*(?:\d|[IVX]+\b)|(?:đáp án|lời giải|hướng dẫn|bảng|answer|key|solution)\b|\d+\s*[.)]|[A-J]\s*[.)]|[a-j]\s*\)|[-•+]\s)/iu;
const NEW_COLUMN = /^\s*(?:(?:câu|bài|question)\s*\d|\d+\s*[.)]|A\s*[.)])/iu;

const SIGNS = "0123456789+-=()", RAISED = "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁼⁽⁾", LOWERED = "₀₁₂₃₄₅₆₇₈₉₊₋₌₍₎";

/** A line of words, which are apart or belong together as their gaps say. */
export function lineOf(words: Word[]): Line {
  const sorted = words.toSorted((a, b) => a.box[0] - b.box[0]);
  const tall = sorted.map((w) => w.box[3]).toSorted((a, b) => a - b)[Math.floor(sorted.length / 2)];
  const usual = sorted.filter((w) => w.box[3] >= tall * 0.9), middle = usual.reduce((sum, w) => sum + w.box[1] + w.box[3] / 2, 0) / usual.length;
  const doubtful: string[] = [];
  let text = "";
  sorted.forEach((w, i) => {
    const gap = i === 0 ? 0 : w.box[0] - right(sorted[i - 1].box), off = w.box[1] + w.box[3] / 2 - middle;
    let t = w.text;
    if (w.sure === undefined && w.box[3] < tall * 0.8 && Math.abs(off) > tall * 0.12 && t.trim()) { // an exponent or an index
      t = [...t.trim()].map((c) => (off < 0 ? RAISED : LOWERED)[SIGNS.indexOf(c)] ?? c).join("");
      doubtful.push(t);
    } else if (w.strange || (w.sure !== undefined && w.sure < SURE)) doubtful.push(t.trim());
    text += (gap > tall * 2 ? "\t" : gap > tall * 0.15 && !text.endsWith(" ") && !t.startsWith(" ") ? " " : "") + t; // a wide gap sets options apart
  });
  const sure = words.reduce((sum, w) => sum + (w.sure ?? 100), 0) / words.length;
  return { text: text.replace(/ +/g, " ").replace(/ ?\t ?/g, "\t").trim(), box: around(words.map((w) => w.box)), doubtful, figure: false, noise: sure < NOISE };
}

/** Two answers of a table: 1.A 2.C */
const KEYS = /\d+\s*[.:)-]?\s*[A-D]\b.*\d+\s*[.:)-]?\s*[A-D]\b/;
/** A table of answers loses its spaces when its picture is read, and its name an accent. Options set out with tabs may touch: "A. ĐềuB. Vuông". */
export const keysApart = (text: string) => (/^(?:\s*\d+\s*[.:)-]?\s*[A-D]){2,}\s*$/.test(text) ? text.replace(/([A-D])(?=\d)/g, "$1 ") : /^A[.)]/.test(text) ? text.replace(/(?<=[\p{Ll}\d])(?=[B-J][.)]\s)/gu, " ") : text.replace(/^b[\p{L}]ng (?=đáp án)/iu, "BẢNG "));
/** What a line may hide: a piece of a fraction that stands alone, or a picture that was read as if it was text. */
export function unsure(l: Line): Line {
  if (l.noise && !STARTS.test(l.text) && !KEYS.test(l.text)) return { ...l, text: "", doubtful: [], figure: true };
  return l.text.length <= 6 && !l.figure && !STARTS.test(l.text) ? { ...l, doubtful: [...new Set([...l.doubtful, l.text])] } : l;
}

/** Each word goes to the line whose last word is beside it, so a page that lies a little askew does no harm. */
function rows(words: Word[]): Word[][] {
  const lines: Word[][] = [];
  for (const w of words.toSorted((a, b) => a.box[0] - b.box[0])) {
    const off = (l: Word[]) => { const b = l.at(-1)!.box; return Math.abs(b[1] + b[3] / 2 - w.box[1] - w.box[3] / 2); };
    const beside = lines.filter((l) => { const b = l.at(-1)!.box; return Math.min(bottom(b), bottom(w.box)) - Math.max(b[1], w.box[1]) >= Math.min(b[3], w.box[3]) / 2; });
    if (beside.length > 0) beside.reduce((a, b) => (off(b) < off(a) ? b : a)).push(w);
    else lines.push([w]);
  }
  return lines.toSorted((a, b) => around(a.map((w) => w.box))[1] - around(b.map((w) => w.box))[1]);
}

const ENDS = /^[-–\s]*(?:bảng|đáp án|hướng dẫn|lời giải|hết|answer|key)(?![\p{L}])/iu;
/** The lines in reading order. With two columns: what goes over both keeps its place, and between two such lines the left one comes first. */
export function linesOf(all: Word[], width: number): Line[] {
  const words = all.filter((w) => w.text.trim());
  const edge = gutter(words, width);
  if (edge === null) return rows(words).map(lineOf);
  const result: Line[] = [];
  let band: Word[] = [];
  const close = () => {
    for (const side of [band.filter((w) => w.box[0] < edge), band.filter((w) => w.box[0] >= edge)]) result.push(...rows(side).map(lineOf));
    band = [];
  };
  const ordered = rows(words);
  ordered.forEach((row, i) => {
    // The answers stand under both columns, even when they are short enough for one.
    if (ENDS.test(lineOf(row).text) && !ordered.slice(i).flat().some((w) => w.box[0] >= edge)) close();
    const next = row.findIndex((w) => w.box[0] >= edge), last = row[next - 1];
    // It goes over both when nothing but a space is left free between them.
    if (row.some((w) => w.box[0] < edge && right(w.box) > edge) || (next > 0 && row[next].box[0] - right(last.box) < last.box[3] * 0.8)) { close(); result.push(lineOf(row)); }
    else band.push(...row);
  });
  close();
  return result;
}

/** Between two columns; null when there is one. Options set out with tabs leave a gap as well, but no question begins behind it. */
function gutter(words: Word[], width: number): number | null {
  let best: { at: number; over: number } | null = null;
  for (let at = width * 0.35; at <= width * 0.65; at += width * 0.01) {
    const over = words.filter((w) => w.box[0] < at && right(w.box) > at).length;
    const right_ = words.filter((w) => w.box[0] >= at);
    if (over > Math.max(2, words.length * 0.03) || (best && over >= best.over)) continue;
    const lines = rows(right_).map(lineOf);
    if (lines.length >= 4 && rows(words.filter((w) => right(w.box) <= at)).length >= 4 && lines.filter((l) => NEW_COLUMN.test(l.text)).length >= 1 && !lines.some((l) => /^\s*[B-D]\s*[.)]/.test(l.text) && !lines.some((x) => /^\s*A\s*[.)]/.test(x.text)))) best = { at, over };
  }
  return best?.at ?? null;
}

/** Puts lines that only ended at the edge of the column together again. */
export function paragraphs(lines: Line[]): Line[] {
  const result: Line[] = [];
  let last: Line | null = null; // the last line of the paragraph, for its place
  lines.forEach((l, i) => {
    const before = result.at(-1);
    const column = lines.filter((x) => !x.figure && Math.abs(x.box[0] - l.box[0]) < l.box[3] * 4).map((x) => right(x.box));
    const goesOn = before && last && !before.figure && !l.figure && !STARTS.test(l.text) && right(last.box) >= Math.max(...column, right(last.box)) - l.box[3] * 4 && column.length > 1
      && l.box[1] > last.box[1] && l.box[1] - bottom(last.box) < l.box[3] * 1.2 && Math.abs(l.box[0] - before.box[0]) < l.box[3] * 6 && right(last.box) - last.box[0] > l.box[3] * 12;
    if (goesOn) result[result.length - 1] = { text: `${before.text} ${l.text}`, box: around([before.box, l.box]), doubtful: [...before.doubtful, ...l.doubtful], figure: false };
    else result.push(l);
    last = lines[i];
  });
  return result;
}

/** Without page numbers, and without what several pages repeat at the top or the bottom. heights: of the pages. */
export function withoutFurniture(pages: Line[][], heights: number[]): Line[][] {
  const edge = (l: Line, h: number) => bottom(l.box) < h * 0.08 || l.box[1] > h * 0.92;
  const masked = (l: Line) => l.text.replace(/\d+/g, "#").toLowerCase();
  const seen = new Map<string, number>();
  pages.forEach((lines, i) => new Set(lines.filter((l) => edge(l, heights[i])).map(masked)).forEach((t) => seen.set(t, (seen.get(t) ?? 0) + 1)));
  return pages.map((lines, i) => lines.filter((l) => l.figure || !edge(l, heights[i]) || !(/^(?:trang|page)\s*\d/iu.test(l.text) || (l.box[1] > heights[i] * 0.92 && /^[-–\s]*\d+(?:\s*\/\s*\d+)?[-–\s]*$/.test(l.text))
    || (seen.get(masked(l))! > 1 && !STARTS.test(l.text)))));
}

/** With the pictures of the page between the lines they stand between. */
export function withFigures(lines: Line[], figures: Place[]): Line[] {
  const result = [...lines];
  for (const box of figures.toSorted((a, b) => a[1] - b[1])) {
    const middle = box[1] + box[3] / 2;
    const above = result.findLastIndex((l) => l.box[1] + l.box[3] / 2 < middle && l.box[0] < right(box) && right(l.box) > box[0]);
    result.splice(above + 1, 0, { text: "", box, doubtful: [], figure: true });
  }
  return result;
}

/** Whether the text layer uses a code of its own, such as the old Vietnamese fonts: many of its signs are in no Vietnamese text. */
export function garbled(text: string): boolean {
  const special = [...text].filter((c) => c.charCodeAt(0) > 126 && !/\s/u.test(c));
  const known = /[àáảãạăằắẳẵặâầấẩẫậđèéẻẽẹêềếểễệìíỉĩịòóỏõọôồốổỗộơờớởỡợùúủũụưừứửữựỳýỷỹỵ\u0300\u0301\u0303\u0309\u0323\u0302\u0306\u031b\u0370-\u03ff\u2010-\u214f\u2190-\u23ff\u2460-\u24ff\u25a0-\u27bf\u{1d400}-\u{1d7ff}°±²³¹·×÷¼½¾«»£€ﬁﬂ]/iu;
  const strange = special.filter((c) => !known.test(c)).length;
  return strange >= 5 && strange > special.length * 0.2;
}

type Matrix = [number, number, number, number, number, number];
const times = (m: Matrix, n: number[]): Matrix => [m[0] * n[0] + m[2] * n[1], m[1] * n[0] + m[3] * n[1], m[0] * n[2] + m[2] * n[3], m[1] * n[2] + m[3] * n[3], m[0] * n[4] + m[2] * n[5] + m[4], m[1] * n[4] + m[3] * n[5] + m[5]];

/** Where a PDF page paints pictures: each fills the unit square of its matrix. view: from the page to the screen. shortcut: a figure drawn with lines is not found, the tutor sees it beside the question; upgrade when tutors miss many. */
export function picturesIn(ops: { fnArray: number[]; argsArray: unknown[] }, OPS: Record<string, number>, view: number[]): Place[] {
  let now = view as Matrix;
  const stack: Matrix[] = [], found: Place[] = [];
  ops.fnArray.forEach((fn, i) => {
    const args = ops.argsArray[i] as never;
    if (fn === OPS.save) stack.push(now);
    else if (fn === OPS.restore) now = stack.pop() ?? now;
    else if (fn === OPS.transform) now = times(now, args);
    else if (fn === OPS.paintFormXObjectBegin) { stack.push(now); if ((args as unknown[])?.[0]) now = times(now, (args as number[][])[0]); }
    else if (fn === OPS.paintFormXObjectEnd) now = stack.pop() ?? now;
    else if (fn === OPS.paintImageXObject || fn === OPS.paintInlineImageXObject) {
      const xs = [now[4], now[4] + now[0], now[4] + now[2], now[4] + now[0] + now[2]], ys = [now[5], now[5] + now[1], now[5] + now[3], now[5] + now[1] + now[3]];
      found.push([Math.min(...xs), Math.min(...ys), Math.max(...xs) - Math.min(...xs), Math.max(...ys) - Math.min(...ys)]);
    }
  });
  return found;
}

/** width, height: of the page, in the units of the lines. */
export type PageRead = { page: Page; lines: Line[]; width: number; height: number };

/** "1. 3,5" is a question or an answer with its number here, so that is no list to guard against. */
const words = (line: string) => plainToRich(line).replace(/^(\d{1,3})\\\./, "$1.");

/** Every page that was read, in the order of the exam, as the blocks the server takes questions from. */
export function blocksOf(reads: PageRead[]): SourceBlock[] {
  const clean = withoutFurniture(reads.map((r) => r.lines.map((l) => (l.noise ? unsure(l) : l)).map((l) => ({ ...l, text: keysApart(l.text) }))), reads.map((r) => r.height));
  const blocks: SourceBlock[] = [];
  reads.forEach(({ page, width, height }, i) => {
    const lines = paragraphs(together(clean[i])).map(unsure);
    // A page that gave nothing must not go missing without a word.
    if (lines.length === 0) lines.push({ text: "[trang không đọc được]", box: [0, 0, width, height], doubtful: [], figure: true });
    lines.forEach((l, n) => blocks.push({
      id: `${pageKey(page)}:${n}`, no: blocks.length + 1, page: { fileId: page.fileId, index: page.index }, box: toOriginal(page, [l.box[0] / width, l.box[1] / height, l.box[2] / width, l.box[3] / height]),
      kind: l.figure ? "UNREADABLE" : "TEXT", text: l.figure ? l.text || FIGURE : words(l.text.replaceAll("\0", "")), marks: [], note: l.doubtful.length > 0 ? `Khó đọc: ${l.doubtful.join(", ")}`.slice(0, 200) : null,
    }));
  });
  return blocks;
}

/** What stands in a question where a picture was. */
export const FIGURE = "[hình]";

/** Pictures right under each other are pieces of one. */
function together(lines: Line[]): Line[] {
  const result: Line[] = [];
  for (const l of lines) {
    const before = result.at(-1);
    if (before?.figure && l.figure && l.box[1] - bottom(before.box) < 24) result[result.length - 1] = { ...before, box: around([before.box, l.box]) };
    else result.push(l);
  }
  return result;
}
