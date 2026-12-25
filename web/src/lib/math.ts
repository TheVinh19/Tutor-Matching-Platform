export type MathPart = { math: boolean; text: string };

/**
 * Splits text into plain parts and formulas between two dollar signs. A backslash makes the next character plain, so \$ is a price
 * and \{ a set. assessment-service checks drafts by the same rule (DraftRules.formulaProblem).
 */
export function mathParts(source: string): MathPart[] {
  const parts: MathPart[] = [];
  let plain = "";
  for (let i = 0; i < source.length; i++) {
    const next = source[i + 1];
    if (source[i] === "\\" && next !== undefined) {
      plain += "$\\{}".includes(next) ? next : `\\${next}`;
      i++;
      continue;
    }
    const end = source[i] === "$" ? closing(source, i + 1) : -1;
    if (end < 0) {
      plain += source[i];
      continue;
    }
    if (plain) parts.push({ math: false, text: plain });
    plain = "";
    parts.push({ math: true, text: source.slice(i + 1, end) });
    i = end;
  }
  if (plain) parts.push({ math: false, text: plain });
  return parts;
}

function closing(source: string, from: number) {
  for (let i = from; i < source.length; i++) {
    if (source[i] === "\\") i++;
    else if (source[i] === "$") return i;
  }
  return -1;
}
