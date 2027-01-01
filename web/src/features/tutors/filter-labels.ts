import { shortDay } from "../../lib/week.ts";

export type Slot = { day: string; from: string };
export type Filters = { subjects: string[]; level: string; ranks: string[]; mode: string; slots: Slot[];
  /** Only for the recommendations, never for the result list: VND per session, and whether the mode not chosen would do too. */
  budget: string; modeFlexible: boolean };
type Names = { subject: (code: string) => string; level: (code: string) => string };
/** without: the filters once this one is taken off. */
export type FilterLabel = { label: string; without: Filters };

/** Applied filters as short labels shown next to the result count, in the same order as the form. place: the learner chose one, which only counts in person. */
export function filterLabels(f: Filters, n: Names, place = false): FilterLabel[] {
  const off = (label: string, patch: Partial<Filters>): FilterLabel => ({ label, without: { ...f, ...patch } });
  return [
    ...f.subjects.map((s) => off(n.subject(s), { subjects: f.subjects.filter((x) => x !== s) })),
    ...(f.level ? [off(n.level(f.level), { level: "" })] : []),
    // Being open to the other mode means nothing once no mode is chosen.
    ...(f.mode ? [off(f.mode === "ONLINE" ? "Online" : place ? "Trực tiếp, tới được nơi bạn chọn" : "Trực tiếp", { mode: "", modeFlexible: false })] : []),
    ...f.ranks.map((r) => off(`Hạng ${r}`, { ranks: f.ranks.filter((x) => x !== r) })),
    ...f.slots.map((s, i) => off(`Rảnh ${shortDay(Number(s.day))} ${s.from}`, { slots: f.slots.filter((_, j) => j !== i) })),
  ];
}
