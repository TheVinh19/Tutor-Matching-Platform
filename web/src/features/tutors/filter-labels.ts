export type Slot = { day: string; from: string };
export type Filters = { subjects: string[]; level: string; ranks: string[]; mode: string; area: string; slots: Slot[] };
type Names = { subject: (code: string) => string; level: (code: string) => string; area: (code: string) => string };

/** Applied filters as short labels shown next to the result count, in the same order as the form. */
export function filterLabels(f: Filters, n: Names): string[] {
  return [
    ...f.subjects.map(n.subject),
    ...(f.level ? [n.level(f.level)] : []),
    ...(f.mode ? [f.mode === "ONLINE" ? "Online" : "Trực tiếp"] : []),
    ...(f.ranks.length ? [`Hạng ${f.ranks.join(", ")}`] : []),
    ...(f.area ? [n.area(f.area)] : []),
    ...(f.slots.length ? [`Rảnh đủ ${f.slots.length} buổi đã chọn`] : []),
  ];
}
