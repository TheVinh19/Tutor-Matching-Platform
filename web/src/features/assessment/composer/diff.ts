import type { MathPart } from "@/lib/math";

export type Piece = MathPart & { changed: boolean };

/** Below this share of equal words, marking single words says less than showing the two texts. */
const ALIKE = 0.5;

const blank = (p: MathPart) => !p.math && !p.text.trim();
const same = (a: MathPart, b: MathPart) => a.math === b.math && a.text === b.text;

/** Marks the words and formulas that differ. Null when the texts have too little in common to be compared word by word. */
export function compare(before: MathPart[], after: MathPart[]): { before: Piece[]; after: Piece[] } | null {
  const a = tokens(before);
  const b = tokens(after);
  const x = a.filter((t) => !blank(t));
  const y = b.filter((t) => !blank(t));
  // common[i][j]: most words that x from i and y from j share in the same order.
  const common = Array.from({ length: x.length + 1 }, () => new Uint16Array(y.length + 1));
  for (let i = x.length - 1; i >= 0; i--) {
    for (let j = y.length - 1; j >= 0; j--) common[i][j] = same(x[i], y[j]) ? common[i + 1][j + 1] + 1 : Math.max(common[i + 1][j], common[i][j + 1]);
  }
  if (!((2 * common[0][0]) / (x.length + y.length) >= ALIKE)) return null;
  const kept = new Set<MathPart>();
  for (let i = 0, j = 0; i < x.length && j < y.length;) {
    if (same(x[i], y[j])) {
      kept.add(x[i++]);
      kept.add(y[j++]);
    } else if (common[i + 1][j] >= common[i][j + 1]) i++;
    else j++;
  }
  return { before: pieces(a, kept), after: pieces(b, kept) };
}

function tokens(parts: MathPart[]): MathPart[] {
  return parts.flatMap((p) => (p.math ? [{ ...p }] : (p.text.match(/\s+|\S+/g) ?? []).map((text) => ({ math: false, text }))));
}

/** Words next to each other with the same mark become one piece; the space between two marked words is marked with them. */
function pieces(all: MathPart[], kept: Set<MathPart>): Piece[] {
  const marked = (t: MathPart | undefined) => t !== undefined && !blank(t) && !kept.has(t);
  const result: Piece[] = [];
  all.forEach((t, i) => {
    const changed = blank(t) ? marked(all[i - 1]) && marked(all[i + 1]) : marked(t);
    const last = result.at(-1);
    if (last && !last.math && !t.math && last.changed === changed) last.text += t.text;
    else result.push({ ...t, changed });
  });
  return result;
}
