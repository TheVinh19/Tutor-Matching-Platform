export type InitialFilters = { subjects: string[]; mode: "" | "ONLINE" | "OFFLINE" };

/** Filters a link (e.g. the home page search box) can preset on /tutors; anything unknown means "no filter". */
export function filtersFromParams(sp: Record<string, string | string[] | undefined>): InitialFilters {
  const raw = [sp.subjects ?? []].flat().join(",");
  const subjects = [...new Set(raw.split(",").map((s) => s.trim()).filter(Boolean))];
  const mode = [sp.mode].flat()[0];
  return { subjects, mode: mode === "ONLINE" || mode === "OFFLINE" ? mode : "" };
}
