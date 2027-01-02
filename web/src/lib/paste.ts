import { plainToRich } from "./rich.ts";

/** The little of the DOM that is read here. */
export type PastedNode = { nodeType: number; nodeName: string; textContent: string | null; childNodes: ArrayLike<PastedNode>; getAttribute?: (name: string) => string | null };
type Style = { b: boolean; i: boolean; u: boolean };
type Run = Style & { text: string };
type Line = { mark: string; runs: Run[] };

const SKIP = new Set(["SCRIPT", "STYLE", "HEAD", "TITLE", "META", "LINK", "TEMPLATE", "NOSCRIPT", "IFRAME", "OBJECT", "SVG", "MATH", "IMG", "BUTTON", "INPUT", "SELECT", "TEXTAREA"]);
const BLOCK = new Set(["P", "DIV", "SECTION", "ARTICLE", "HEADER", "FOOTER", "H1", "H2", "H3", "H4", "H5", "H6", "UL", "OL", "LI", "BLOCKQUOTE", "PRE", "TABLE", "TR", "FIGURE", "DL", "DT", "DD"]);

/** What was copied in Word or on a web page as text with formatting: bold, italic, underlined, lists, tables and line breaks. All else is only its words. */
export function cleanPaste(html: string) { return fromNode(new DOMParser().parseFromString(html, "text/html").body); }

export function fromNode(body: PastedNode): string {
  const out: string[] = [];
  let line: Line = { mark: "", runs: [] };
  const end = (always = false) => {
    const text = written(line.runs);
    if (text) out.push(line.mark + text);
    else if (always) out.push("");
    line = { mark: "", runs: [] };
  };
  const walk = (node: PastedNode, style: Style, list: { next: number | null } | null) => {
    if (node.nodeType === 3) return void line.runs.push({ ...style, text: (node.textContent ?? "").replace(/[\s\u00a0]+/g, " ") });
    const name = node.nodeName.toUpperCase();
    if (node.nodeType !== 1 || SKIP.has(name)) return;
    if (name === "BR") return end(true);
    const css = node.getAttribute?.("style") ?? "", now = styled(name, css, style);
    const children = Array.from(node.childNodes);
    if (name === "TABLE") {
      end();
      table(node).forEach((row) => out.push(row));
      return;
    }
    const block = BLOCK.has(name);
    if (block) end();
    if (name === "LI") line.mark = list?.next ? `${list.next++}. ` : "- ";
    if (/mso-list:(?!\s*ignore)/i.test(css)) { // a list of Word is paragraphs that begin with the number or the dot as text
      children.forEach((c) => walk(c, now, null));
      const sign = /^\s*(?:(\d{1,3})[.)]|[·•o§▪-])\s+/.exec(line.runs.map((r) => r.text).join(""));
      if (sign) {
        let cut = sign[0].length;
        line.runs = line.runs.map((r) => { const t = r.text.slice(cut); cut = Math.max(0, cut - r.text.length); return { ...r, text: t }; });
        line.mark = sign[1] ? `${sign[1]}. ` : "- ";
      }
      return end();
    }
    const inside = name === "OL" ? { next: Number(node.getAttribute?.("start")) || 1 } : name === "UL" ? { next: null } : list;
    children.forEach((c) => walk(c, now, inside));
    if (block) end();
  };
  const table = (node: PastedNode) => {
    const rows: { head: boolean; cells: string[] }[] = [];
    const find = (n: PastedNode) => Array.from(n.childNodes).forEach((c) => {
      if (c.nodeName.toUpperCase() !== "TR") return c.nodeType === 1 && find(c);
      const row = Array.from(c.childNodes).filter((x) => /^T[DH]$/i.test(x.nodeName));
      if (row.length > 0) rows.push({
        head: row.every((x) => x.nodeName.toUpperCase() === "TH"),
        cells: row.flatMap((x) => [cell(x), ...Array<string>(Math.min(20, Math.max(1, Number(x.getAttribute?.("colspan")) || 1)) - 1).fill("")]),
      });
    });
    find(node);
    const wide = Math.max(0, ...rows.map((r) => r.cells.length));
    const write = (cells: string[]) => `| ${[...cells, ...Array<string>(wide - cells.length).fill("")].join(" | ")} |`;
    return rows.flatMap((r, i) => (i === 0 && r.head && rows.length > 1 ? [write(r.cells), `|${"---|".repeat(wide)}`] : [write(r.cells)]));
  };
  const cell = (node: PastedNode) => {
    const runs: Run[] = [];
    const read = (n: PastedNode, style: Style) => {
      if (n.nodeType === 3) return void runs.push({ ...style, text: (n.textContent ?? "").replace(/[\s\u00a0]+/g, " ") });
      const name = n.nodeName.toUpperCase();
      if (n.nodeType !== 1 || SKIP.has(name)) return;
      if (name === "BR" || BLOCK.has(name)) runs.push({ ...style, text: " " });
      Array.from(n.childNodes).forEach((c) => read(c, styled(name, n.getAttribute?.("style") ?? "", style)));
    };
    Array.from(node.childNodes).forEach((c) => read(c, { b: false, i: false, u: false }));
    return written(runs).replace(/\\?\|/g, "\\|");
  };
  walk(body, { b: false, i: false, u: false }, null);
  end();
  return out.join("\n").replace(/\n{3,}/g, "\n\n").trim();
}

function styled(name: string, css: string, s: Style): Style {
  const weight = /font-weight:\s*(\w+)/i.exec(css)?.[1], slant = /font-style:\s*(\w+)/i.exec(css)?.[1], line = /text-decoration(?:-line)?:\s*([\w ]+)/i.exec(css)?.[1];
  return {
    b: weight ? weight === "bold" || weight === "bolder" || Number(weight) >= 600 : s.b || name === "B" || name === "STRONG" || /^H[1-6]$/.test(name),
    i: slant ? slant === "italic" || slant === "oblique" : s.i || name === "I" || name === "EM",
    u: s.u || (line ? line.includes("underline") : name === "U"),
  };
}

/** The pieces of one line. Spaces are outside the marks, or these would not be read as such. */
function written(runs: Run[]) {
  const joined: Run[] = [];
  for (const r of runs) {
    const last = joined.at(-1);
    if (!r.text) continue;
    if (last && (!r.text.trim() || (last.b === r.b && last.i === r.i && last.u === r.u))) last.text += r.text;
    else joined.push({ ...r });
  }
  let out = "";
  for (const { text, b, i, u } of joined) {
    const words = text.trim();
    if (!words) { out += " "; continue; }
    const stars = out.endsWith("*") && !/^\s/.test(text) ? "" : (b ? "**" : "") + (i ? "*" : ""); // two marks side by side cannot be told apart
    const line = u ? "__" : "";
    out += (/^\s/.test(text) ? " " : "") + line + stars + plainToRich(words) + stars + line + (/\s$/.test(text) ? " " : "");
  }
  return out.replace(/ {2,}/g, " ").trim();
}
