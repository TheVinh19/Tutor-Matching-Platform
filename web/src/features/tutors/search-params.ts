import type { Point } from "../places/place";
import type { Filters, Slot } from "./filter-labels";

/** Same names as the search API's `sort`. */
export const SORTS = ["POPULAR", "NEWEST", "EXPERIENCE", "RANK_DESC", "RANK_ASC", "NEAREST"] as const;
export type Sort = (typeof SORTS)[number];
/** Used when the URL names no order, or one that does not exist (any more). Stays out of the URL. */
export const DEFAULT_SORT: Sort = "POPULAR";
/** Everything the result list depends on; the URL is the only place it is kept. page counts from 0. */
export type SearchState = { filters: Filters; sort: Sort; page: number };

export const NO_FILTERS: Filters = { subjects: [], level: "", ranks: [], mode: "", slots: [], budget: "", modeFlexible: false };
/** Starts of a two-hour session between 08:00 and 22:00, every 30 minutes. */
const START = /^((0[89]|1\d):[03]0|20:00)$/;

/** Whole VND, up to 9 digits. */
const BUDGET = /^[1-9]\d{0,8}$/;

/** Reads /tutors?...; a value the API would refuse is dropped instead of breaking the page. */
export function parseSearch(q: Pick<URLSearchParams, "get" | "getAll">): SearchState {
  const list = (key: string) => [...new Set(q.getAll(key).join(",").split(",").map((s) => s.trim()).filter(Boolean))];
  const mode = q.get("mode") ?? "";
  const from = q.getAll("from");
  const slots: Slot[] = q.getAll("day").map((day, i) => ({ day, from: from[i] ?? "" }))
    .filter((s) => /^[1-7]$/.test(s.day) && START.test(s.from)).slice(0, 7);
  const page = q.get("page") ?? "";
  const budget = q.get("budget") ?? "";
  return {
    filters: {
      subjects: list("subjects"),
      level: q.get("level") ?? "",
      ranks: list("ranks").filter((r) => /^[1-3]$/.test(r)),
      mode: mode === "ONLINE" || mode === "OFFLINE" ? mode : "",
      slots,
      budget: BUDGET.test(budget) ? budget : "",
      modeFlexible: q.get("modeFlexible") === "true" && (mode === "ONLINE" || mode === "OFFLINE"),
    },
    sort: SORTS.find((s) => s === q.get("sort")) ?? DEFAULT_SORT,
    page: /^[1-9]\d{0,4}$/.test(page) ? Number(page) - 1 : 0,
  };
}

/** The reverse of parseSearch. The page in the URL counts from 1, like the pager. */
export function searchQuery({ filters: f, sort, page }: SearchState): URLSearchParams {
  const q = new URLSearchParams();
  if (f.subjects.length) q.set("subjects", f.subjects.join(","));
  for (const key of ["level", "mode"] as const) if (f[key]) q.set(key, f[key]);
  if (f.ranks.length) q.set("ranks", f.ranks.join(","));
  for (const s of f.slots) { q.append("day", s.day); q.append("from", s.from); }
  if (f.budget) q.set("budget", f.budget);
  if (f.modeFlexible && f.mode) q.set("modeFlexible", "true"); // means nothing without a mode
  if (sort !== DEFAULT_SORT) q.set("sort", sort);
  if (page > 0) q.set("page", String(page + 1));
  return q;
}

/** What the result list depends on: a new budget must not load it again. */
export function listQuery(state: SearchState): URLSearchParams {
  return searchQuery({ ...state, filters: { ...state.filters, budget: "", modeFlexible: false } });
}

/** In person nobody can say who would come until the learner names a place (Q13 of the teaching range plan). */
export const needsPlace = (f: Filters) => f.mode === "OFFLINE";
/** The other mode may be in person too. */
export const usesPlace = (f: Filters) => f.mode === "OFFLINE" || (f.mode === "ONLINE" && f.modeFlexible);

/** Nearest means nothing without a place, for example after opening a shared link. */
export const sortOf = (state: SearchState, place: Point | null): Sort => (state.sort === "NEAREST" && !(place && needsPlace(state.filters)) ? DEFAULT_SORT : state.sort);

/** Where to read from: with a place it is sent as a form, so that it stays out of the URL. */
export const request = (path: string, query: string, place: Point | null): { path: string; form?: string } =>
  (place ? { path, form: `${query}&${new URLSearchParams({ lat: String(place.lat), lng: String(place.lng) })}` } : { path: `${path}?${query}` });

/** What the recommendations depend on; null when there are none to show: they need a subject and a level, and sit above the first page. */
export function recommendQuery({ filters, page }: SearchState, place: Point | null): string | null {
  if (!filters.subjects.length || !filters.level || page > 0 || (needsPlace(filters) && !place)) return null;
  return searchQuery({ filters: usesPlace(filters) && !place ? { ...filters, modeFlexible: false } : filters, sort: DEFAULT_SORT, page: 0 }).toString();
}
