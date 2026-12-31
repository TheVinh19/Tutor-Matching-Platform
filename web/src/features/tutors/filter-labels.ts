export type Slot = { day: string; from: string };
export type Filters = { subjects: string[]; level: string; ranks: string[]; mode: string; slots: Slot[];
  /** Only for the recommendations, never for the result list: VND per session, and whether the mode not chosen would do too. */
  budget: string; modeFlexible: boolean };
type Names = { subject: (code: string) => string; level: (code: string) => string };

/** Applied filters as short labels shown next to the result count, in the same order as the form. place: the learner chose one, which only counts in person. */
export function filterLabels(f: Filters, n: Names, place = false): string[] {
  return [
    ...f.subjects.map(n.subject),
    ...(f.level ? [n.level(f.level)] : []),
    ...(f.mode ? [f.mode === "ONLINE" ? "Online" : "Trực tiếp"] : []),
    ...(f.mode === "OFFLINE" && place ? ["Tới được nơi bạn chọn"] : []),
    ...(f.ranks.length ? [`Hạng ${f.ranks.join(", ")}`] : []),
    ...(f.slots.length ? [`Rảnh đủ ${f.slots.length} buổi đã chọn`] : []),
  ];
}
