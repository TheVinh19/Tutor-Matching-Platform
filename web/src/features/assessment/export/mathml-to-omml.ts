import katex from "katex";

type Node = { name: string; attrs: string; children: Node[]; text: string };

const SIGNS = "∑∏∐∫∬∭∮⋃⋂⋁⋀";
const ACCENT: Record<string, string> = {
  "→": "\u20d7", "⃗": "\u20d7", "←": "\u20d6", "↔": "\u20e1", "‾": "\u0305", "¯": "\u0305", "ˉ": "\u0305", "^": "\u0302", "ˆ": "\u0302", "~": "\u0303", "˜": "\u0303", "˙": "\u0307", "¨": "\u0308",
  "˘": "\u0306", "ˇ": "\u030c", "ˊ": "\u0301", "´": "\u0301", "ˋ": "\u0300", "`": "\u0300",
};
const FENCE: Record<string, string> = { "∣": "|", "∥": "‖" };
/** How a letter looks, by mathvariant. */
const LOOK: Record<string, string> = {
  normal: '<m:sty m:val="p"/>', bold: '<m:sty m:val="b"/>', "bold-italic": '<m:sty m:val="bi"/>', "double-struck": '<m:scr m:val="double-struck"/><m:sty m:val="p"/>', script: '<m:scr m:val="script"/>',
  fraktur: '<m:scr m:val="fraktur"/>', "sans-serif": '<m:scr m:val="sans-serif"/><m:sty m:val="p"/>', monospace: '<m:scr m:val="monospace"/><m:sty m:val="p"/>',
};
const FONT = '<w:rPr><w:rFonts w:ascii="Cambria Math" w:hAnsi="Cambria Math"/></w:rPr>';

class Unknown extends Error {}

/** A formula in the form Word edits; null when a part of it has none, because a formula that lacks a part is worse than none. */
export function omml(latex: string): string | null {
  try {
    const semantics = tree(katex.renderToString(latex, { output: "mathml", strict: "ignore", trust: false, maxSize: 20, maxExpand: 200 }));
    return el("oMath", one(semantics.children[0]));
  } catch {
    return null; // KaTeX does not read it, or Word has no such part
  }
}

/** What KaTeX writes is well formed, so its tags can be read without a browser. */
function tree(markup: string): Node {
  const root: Node = { name: "", attrs: "", children: [], text: "" }, open = [root];
  for (const [, close, name, attrs, alone, text] of markup.matchAll(/<(\/?)([\w-]+)([^>]*?)(\/?)>|([^<]+)/g)) {
    const at = open.at(-1)!;
    if (text !== undefined) at.text += text.replace(/&(lt|gt|quot|#x27|amp);/g, (_, e: string) => ({ lt: "<", gt: ">", quot: '"', "#x27": "'", amp: "&" })[e]!);
    else if (close) open.pop();
    else {
      const node: Node = { name, attrs, children: [], text: "" };
      at.children.push(node);
      if (!alone) open.push(node);
    }
  }
  const find = (n: Node): Node | undefined => (n.name === "semantics" ? n : n.children.map(find).find(Boolean));
  return find(root)!;
}

export const escaped = (s: string) => s.replace(/[^\t\n\r\x20-\uD7FF\uE000-\uFFFD\u{10000}-\u{10FFFF}]/gu, "").replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]!);

const el = (name: string, content: string) => (content ? `<m:${name}>${content}</m:${name}>` : `<m:${name}/>`);
const set = (name: string, value: string) => `<m:${name} m:val="${escaped(value)}"/>`;
const letters = (text: string, look = "") => (text ? `<m:r>${look ? `<m:rPr>${look}</m:rPr>` : ""}${FONT}<m:t xml:space="preserve">${escaped(text)}</m:t></m:r>` : "");
const attr = (n: Node, name: string) => new RegExp(`\\b${name}="([^"]*)"`).exec(n.attrs)?.[1];
const words = (n: Node): string => n.text + n.children.map(words).join("");
const fence = (n?: Node) => n?.name === "mo" && attr(n, "fence") === "true";

/** Where the limits of a sum or an integral stand among the parts of this element. */
const LIMITS: Record<string, [lower: number, upper: number]> = { mo: [0, 0], msub: [1, 0], munder: [1, 0], msup: [0, 1], mover: [0, 1], msubsup: [1, 2], munderover: [1, 2] };

function row(nodes: Node[]): string {
  const first = fence(nodes[0]), last = nodes.length > 1 && fence(nodes.at(-1));
  if (first || last) {
    const sign = (n: Node) => FENCE[n.text] ?? n.text;
    return el("d", el("dPr", set("begChr", first ? sign(nodes[0]) : "") + set("endChr", last ? sign(nodes.at(-1)!) : "")) + el("e", row(nodes.slice(first ? 1 : 0, last ? -1 : undefined))));
  }
  let out = "";
  for (let i = 0; i < nodes.length; i++) {
    const n = nodes[i], limits = LIMITS[n.name], sign = limits && words(n.children[0] ?? n);
    if (!sign || !SIGNS.includes(sign)) { out += one(n); continue; }
    const [lower, upper] = limits;
    // Word keeps what is summed inside the sign: here that is the rest of the row.
    return out + el("nary", el("naryPr", set("chr", sign) + (n.name.startsWith("mun") ? set("limLoc", "undOvr") : "") + (lower ? "" : set("subHide", "1")) + (upper ? "" : set("supHide", "1")))
      + el("sub", lower ? one(n.children[lower]) : "") + el("sup", upper ? one(n.children[upper]) : "") + el("e", row(nodes.slice(i + 1))));
  }
  return out;
}

function one(n: Node): string {
  const c = n.children, part = (name: string, i: number) => el(name, one(c[i]));
  switch (n.name) {
    case "mrow": case "mstyle": case "mpadded": case "mtd": return row(c);
    case "mi": case "mn": case "mo": {
      if (c.length > 0) return row(c); // \overset
      const text = n.text.replace(/[\u2061-\u2064]/g, "");
      return letters(text, LOOK[attr(n, "mathvariant") ?? ""] ?? (n.name === "mi" && text.length > 1 ? LOOK.normal : ""));
    }
    case "mtext": return letters(n.text, "<m:nor/>");
    case "mspace": return parseFloat(attr(n, "width") ?? "0") >= 1 ? letters("\u2003") : "";
    case "mfrac": return el("f", (/^0(px|em)?$/.test(attr(n, "linethickness") ?? "") ? el("fPr", set("type", "noBar")) : "") + part("num", 0) + part("den", 1));
    case "msqrt": return el("rad", el("radPr", set("degHide", "1")) + el("deg", "") + el("e", row(c)));
    case "mroot": return el("rad", part("deg", 1) + part("e", 0));
    case "msup": return el("sSup", part("e", 0) + part("sup", 1));
    case "msub": return el("sSub", part("e", 0) + part("sub", 1));
    case "msubsup": return el("sSubSup", part("e", 0) + part("sub", 1) + part("sup", 2));
    case "munderover": return el("limUpp", el("e", el("limLow", part("e", 0) + part("lim", 1))) + part("lim", 2));
    case "munder": case "mover": {
      const over = n.name === "mover", sign = words(c[1]);
      if (over && attr(n, "accent") === "true" && ACCENT[sign]) return el("acc", el("accPr", set("chr", ACCENT[sign])) + part("e", 0));
      if (!over && attr(n, "accentunder") === "true" && sign === "‾") return el("bar", el("barPr", set("pos", "bot")) + part("e", 0));
      if (sign === "⏞" || sign === "⏟") return el("groupChr", el("groupChrPr", set("chr", sign) + set("pos", over ? "top" : "bot")) + part("e", 0));
      return el(over ? "limUpp" : "limLow", part("e", 0) + part("lim", 1));
    }
    case "mtable": {
      const sides = attr(n, "columnalign")?.split(" ") ?? [];
      const columns = sides.map((s) => el("mc", el("mcPr", set("count", "1") + set("mcJc", s)))).join("");
      return el("m", (columns && el("mPr", el("mcs", columns))) + c.map(one).join(""));
    }
    case "mtr": return el("mr", c.map((cell) => el("e", row(cell.children))).join(""));
    case "menclose": if (attr(n, "notation") === "box") return el("borderBox", el("e", row(c)));
  }
  throw new Unknown(n.name);
}
