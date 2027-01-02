import type { TextFormat } from "@/types/api";

export type Inline = { kind: "text" | "math"; text: string } | { kind: "bold" | "italic" | "underline"; children: Inline[] } | { kind: "image"; id: string; alt: string };
export type ChartForm = "bar" | "line" | "pie";
export type Point = { label: string; value: number };
export type RichNode =
  | { kind: "text"; children: Inline[] } // line breaks are kept
  | { kind: "list"; start: number | null; items: Inline[][] } // start: the first number, null for dots
  | { kind: "table"; head: Inline[][] | null; rows: Inline[][][] }
  | { kind: "chart"; form: ChartForm; points: Point[] };

const UUID = "[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}";
const IMAGE = new RegExp(`!\\[((?:[^\\]\\\\\\n]|\\\\.)*)\\]\\(file:(${UUID})\\)`, "y");
const CHART = /^```chart (bar|line|pie)\s*$/;
const ITEM = /^(?:- |(\d{1,3})\. )(.*)$/;
const RULE = /^\|(?:\s*:?-{3,}:?\s*\|)+\s*$/;
const POINT = /^([^|]*\S[^|]*)\|\s*(-?\d{1,12}(?:[.,]\d{1,6})?)\s*$/;

/**
 * Reads text with a little formatting: **bold**, *italic*, __underlined__, lines that begin with "- " or "1. ", tables "| a | b |", $formulas$,
 * ![what it shows](file:id) and ```chart bar|line|pie with "label | number" lines. A backslash makes a sign plain. What is none of these is text.
 * assessment-service splits it into the same blocks to check it (RichText.java).
 */
export function rich(source: string): RichNode[] {
  const lines = source.split(/\r?\n/), nodes: RichNode[] = [];
  let run: string[] = [];
  const flush = (last = false) => {
    let text = run.join("\n");
    if (nodes.length > 0) text = text.replace(/^\n+/, "");
    if (!last) text = text.replace(/\n+$/, "");
    if (text) nodes.push({ kind: "text", children: inline(text) });
    run = [];
  };
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i], item = ITEM.exec(line), form = CHART.exec(line)?.[1] as ChartForm | undefined;
    if (item) {
      flush();
      const start = item[1] === undefined ? null : Number(item[1]), items = [inline(item[2])];
      for (let next; (next = ITEM.exec(lines[i + 1] ?? "")) && (next[1] === undefined) === (start === null); i++) items.push(inline(next[2]));
      nodes.push({ kind: "list", start, items });
    } else if (line.startsWith("|")) {
      flush();
      const rows = [cells(line).map(inline)], named = RULE.test(lines[i + 1] ?? "");
      if (named) i++;
      for (; lines[i + 1]?.startsWith("|"); i++) rows.push(cells(lines[i + 1]).map(inline));
      nodes.push({ kind: "table", head: named ? rows[0] : null, rows: named ? rows.slice(1) : rows });
    } else if (form) {
      const end = lines.findIndex((l, n) => n > i && l.trim() === "```");
      const points = end < 0 ? null : chartPoints(lines.slice(i + 1, end).join("\n"));
      if (!points) { run.push(line); continue; }
      flush();
      nodes.push({ kind: "chart", form, points });
      i = end;
    } else run.push(line);
  }
  flush(true);
  return nodes;
}

/** "label | number" lines, or null if one of them is something else. */
export function chartPoints(text: string): Point[] | null {
  const points = text.split("\n").filter((l) => l.trim()).map((l) => POINT.exec(l));
  return points.length > 0 && points.every((p) => p !== null) ? points.map((p) => ({ label: p![1].trim(), value: Number(p![2].replace(",", ".")) })) : null;
}

/** A bar inside a formula, or after a backslash, does not end the cell. */
function cells(line: string) {
  const found: string[] = [];
  let cell = "", formula = false;
  for (let i = 1; i < line.length; i++) {
    const c = line[i];
    if (c === "\\" && i + 1 < line.length) cell += c + line[++i];
    else if (c === "|" && !(formula && line.includes("$", i))) {
      found.push(cell.trim());
      cell = "";
      formula = false;
    } else {
      if (c === "$") formula = !formula;
      cell += c;
    }
  }
  if (cell.trim()) found.push(cell.trim());
  return found;
}

const KIND = { "*": "italic", "**": "bold", __: "underline" } as const;

function inline(s: string): Inline[] {
  const parts: Inline[] = [];
  let plain = "";
  const push = (part: Inline, end: number) => {
    if (plain) parts.push({ kind: "text", text: plain });
    plain = "";
    parts.push(part);
    return end;
  };
  for (let i = 0; i < s.length; i++) {
    const c = s[i];
    if (c === "\\" && i + 1 < s.length) {
      plain += /[\p{L}\p{N}\s]/u.test(s[i + 1]) ? c + s[i + 1] : s[i + 1];
      i++;
    } else if (c === "$") {
      const end = formulaEnd(s, i);
      if (end > 0) i = push({ kind: "math", text: s.slice(i + 1, end) }, end);
      else plain += c;
    } else if (c === "!") {
      IMAGE.lastIndex = i;
      const m = IMAGE.exec(s);
      if (m) i = push({ kind: "image", id: m[2], alt: m[1].replace(/\\(.)/g, "$1").trim() }, i + m[0].length - 1);
      else plain += c;
    } else if (c === "*" || c === "_") {
      const long = runAt(s, i);
      const marks = c === "_" ? (long === 2 ? ["__"] : []) : long === 3 ? ["***", "**", "*"] : long < 3 ? ["*".repeat(long)] : [];
      const mark = marks.find((m) => closing(s, i + m.length, m) > 0);
      if (!mark) {
        plain += s.slice(i, i + long); // a blank to fill in: ____
        i += long - 1;
        continue;
      }
      const end = closing(s, i + mark.length, mark), children = inline(s.slice(i + mark.length, end));
      i = push(mark === "***" ? { kind: "bold", children: [{ kind: "italic", children }] } : { kind: KIND[mark as keyof typeof KIND], children }, end + mark.length - 1);
    } else plain += c;
  }
  if (plain) parts.push({ kind: "text", text: plain });
  return parts;
}

function runAt(s: string, i: number) {
  let end = i;
  while (s[end] === s[i]) end++;
  return end - i;
}

function formulaEnd(s: string, from: number) {
  for (let i = from + 1; i < s.length; i++) {
    if (s[i] === "\\") i++;
    else if (s[i] === "$") return i;
  }
  return -1;
}

/** Where the mark that opened just before `from` ends; -1 if it does not. The other kind of star may open and close inside. */
function closing(s: string, from: number, mark: string) {
  if (!s[from] || /\s/.test(s[from])) return -1;
  let inner = false;
  for (let i = from; i < s.length; i++) {
    if (s[i] === "\\") i++;
    else if (s[i] === "$") i = Math.max(i, formulaEnd(s, i));
    else if (s[i] === mark[0]) {
      const long = runAt(s, i), after = !/\s/.test(s[i - 1]);
      if (long === mark.length && after && i > from) return i;
      if (long === 3 && mark.length < 3 && inner && after) return i + 3 - mark.length;
      if (long < 3 && mark.length < 3) inner = !inner;
      i += long - 1;
    }
  }
  return -1;
}

/** Text that says in the other format what it says now. Whoever adds the first table or picture to a plain question does not change its words. */
export function plainToRich(text: string) {
  let out = "", first = true; // first: at the beginning of a line
  for (let i = 0; i < text.length; i++) {
    const c = text[i], rest = text.slice(i, i + 5);
    const end = c === "$" ? formulaEnd(text, i) : -1;
    if (end > 0) {
      out += text.slice(i, end + 1).replace(/\r?\n/g, " "); // a line of a formula must not look like a list
      i = end;
    } else if (c === "\\" && "$\\{}".includes(text[i + 1] ?? " ")) out += c + text[++i];
    else if (c === "\\" && /[^\p{L}\p{N}\s]/u.test(text[i + 1] ?? " ")) out += "\\\\";
    else if (c === "*" || c === "_" || (c === "!" && text[i + 1] === "[") || (first && (c === "|" || rest.startsWith("- ") || rest.startsWith("```")))) out += `\\${c}`;
    else if (first && /^\d{1,3}\. /.test(rest)) {
      const number = rest.slice(0, rest.indexOf("."));
      out += `${number}\\.`;
      i += number.length;
    } else out += c;
    first = c === "\n";
  }
  return out;
}

const PLAIN_KINDS = ["text", "math"];
/** Whether the text needs the format RICH at all. */
export const isFormatted = (source: string) => rich(source).some((n) => n.kind !== "text" || n.children.some((c) => !PLAIN_KINDS.includes(c.kind)));

export type Selected = { text: string; start: number; end: number };

/** Puts the mark around what is selected, or takes it away if it is there. Spaces at the ends stay outside. */
export function toggleMark({ text, start, end }: Selected, mark: "*" | "**" | "__"): Selected {
  while (start < end && /\s/.test(text[start])) start++;
  while (end > start && /\s/.test(text[end - 1])) end--;
  const n = mark.length, c = mark[0];
  const outside = (at: number, step: number) => { let k = 0; while (text[at + step * k] === c) k++; return k; };
  const around = Math.min(outside(start - 1, -1), outside(end, 1));
  if (around === n || (around === 3 && c === "*")) return { text: text.slice(0, start - n) + text.slice(start, end) + text.slice(end + n), start: start - n, end: end - n };
  const inner = text.slice(start, end);
  return { text: text.slice(0, start) + mark + inner + mark + text.slice(end), start: start + n, end: end + n };
}

/** Makes every selected line an item of a list. */
export function toggleList({ text, start, end }: Selected, numbered: boolean): Selected {
  const from = text.lastIndexOf("\n", start - 1) + 1, to = text.indexOf("\n", end) < 0 ? text.length : text.indexOf("\n", end);
  const lines = text.slice(from, to).split("\n"), all = lines.every((l) => { const m = ITEM.exec(l); return m && (m[1] !== undefined) === numbered; });
  const next = lines.map((l, i) => (all ? "" : numbered ? `${i + 1}. ` : "- ") + (ITEM.exec(l)?.[2] ?? l)).join("\n");
  return { text: text.slice(0, from) + next + text.slice(to), start: from, end: from + next.length };
}

/** Puts a piece in place of what is selected; block: on lines of its own. */
export function insert({ text, start, end }: Selected, piece: string, block = false): Selected {
  const before = text.slice(0, start), after = text.slice(end);
  const put = (block && before && !before.endsWith("\n") ? "\n" : "") + piece + (block && !after.startsWith("\n") ? "\n" : "");
  const at = before.length + put.length;
  return { text: before + put + after, start: at, end: at };
}

/** The selection in the text made rich, and the same if it is rich already. */
export function enrich(s: Selected, format: TextFormat): Selected {
  if (format === "RICH") return s;
  const text = plainToRich(s.text), at = (n: number) => Math.min(text.length, plainToRich(s.text.slice(0, n)).length);
  return { text, start: at(s.start), end: at(s.end) };
}
