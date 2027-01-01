/**
 * The way back from a tutor's page: which list it was opened from, with its filters, and which card. Kept for this tab only. The list keeps
 * everything in its URL but the place to study, which never gets there (study-place.ts).
 */
const KEY = "tutor-list";
export type ListPart = "list" | "match";
export type ListReturn = { query: string; tutorId: string; part: ListPart };

export const cardId = (part: ListPart, tutorId: string) => `${part}-${tutorId}`;

/** null forgets: the page was opened from somewhere else. */
export function keepReturn(from: ListReturn | null) {
  try {
    if (from) sessionStorage.setItem(KEY, JSON.stringify(from));
    else sessionStorage.removeItem(KEY);
  } catch { /* only the way back is lost */ }
}

function kept(): ListReturn | null {
  try {
    const from = JSON.parse(sessionStorage.getItem(KEY) ?? "null") as ListReturn | null;
    return typeof from?.query === "string" && typeof from.tutorId === "string" && (from.part === "list" || from.part === "match") ? from : null;
  } catch {
    return null;
  }
}

/** Where "Danh sách gia sư" leads from the page of this tutor. */
export function backToList(tutorId: string): string {
  const from = kept();
  return `/tutors${from?.tutorId === tutorId ? from.query : ""}`;
}

/** The card to go back to, once: only for the same list, and only in the part that has just been loaded. */
export function takeReturn(query: string, part: ListPart): string | null {
  const from = kept();
  if (!from || from.query !== query || from.part !== part) return null;
  keepReturn(null);
  return cardId(part, from.tutorId);
}
