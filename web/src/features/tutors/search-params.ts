import type { Filters, Slot } from "./filter-labels";

/** Same names as the search API's `sort`. Matching score (RELEVANCE) joins this list once the API has it. */
export const SORTS = ["POPULAR", "NEWEST", "EXPERIENCE", "RANK_DESC", "RANK_ASC"] as const;
export type Sort = (typeof SORTS)[number];
/** Used when the URL names no order, or one that does not exist (any more, or yet). Stays out of the URL. */
export const DEFAULT_SORT: Sort = "POPULAR";
/** Everything the result list depends on; the URL is the only place it is kept. page counts from 0. */
export type SearchState = { filters: Filters; sort: Sort; page: number };

export const NO_FILTERS: Filters = { subjects: [], level: "", ranks: [], mode: "", area: "", slots: [] };
/** Starts of a two-hour session between 08:00 and 22:00, every 30 minutes. */
const START = /^((0[89]|1\d):[03]0|20:00)$/;

/** Reads /tutors?...; a value the API would refuse is dropped instead of breaking the page. */
export function parseSearch(q: Pick<URLSearchParams, "get" | "getAll">): SearchState {
  const list = (key: string) => [...new Set(q.getAll(key).join(",").split(",").map((s) => s.trim()).filter(Boolean))];
  const mode = q.get("mode") ?? "";
  const from = q.getAll("from");
  const slots: Slot[] = q.getAll("day").map((day, i) => ({ day, from: from[i] ?? "" }))
    .filter((s) => /^[1-7]$/.test(s.day) && START.test(s.from)).slice(0, 7);
  const page = q.get("page") ?? "";
  return {
    filters: {
      subjects: list("subjects"),
      level: q.get("level") ?? "",
      ranks: list("ranks").filter((r) => /^[1-3]$/.test(r)),
      mode: mode === "ONLINE" || mode === "OFFLINE" ? mode : "",
      area: q.get("area") ?? "",
      slots,
    },
    sort: SORTS.find((s) => s === q.get("sort")) ?? DEFAULT_SORT,
    page: /^[1-9]\d{0,4}$/.test(page) ? Number(page) - 1 : 0,
  };
}

/** The reverse of parseSearch. The page in the URL counts from 1, like the pager. */
export function searchQuery({ filters: f, sort, page }: SearchState): URLSearchParams {
  const q = new URLSearchParams();
  if (f.subjects.length) q.set("subjects", f.subjects.join(","));
  for (const key of ["level", "mode", "area"] as const) if (f[key]) q.set(key, f[key]);
  if (f.ranks.length) q.set("ranks", f.ranks.join(","));
  for (const s of f.slots) { q.append("day", s.day); q.append("from", s.from); }
  if (sort !== DEFAULT_SORT) q.set("sort", sort);
  if (page > 0) q.set("page", String(page + 1));
  return q;
}
