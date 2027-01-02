import type { UsedFile } from "@/types/api";

export const MAX_PAGES = 10;
export const samePages = (a: UsedFile[], b: UsedFile[]) => a.length === b.length && a.every((f, i) => f.id === b[i].id && f.note.trim() === b[i].note.trim());

/**
 * Pages changed here and on another device, both starting from base: what either added stays, what either took away is gone. There may be more than
 * MAX_PAGES then, and the learner has to choose.
 */
export function mergedPages(base: UsedFile[], mine: UsedFile[], theirs: UsedFile[]): UsedFile[] {
  const at = (list: UsedFile[], f: UsedFile) => list.find((x) => x.id === f.id);
  const kept = theirs.filter((f) => at(mine, f) || !at(base, f)).map((f) => {
    const here = at(mine, f);
    return here && here.note !== at(base, f)?.note ? { ...f, note: here.note } : f;
  });
  return [...kept, ...mine.filter((f) => !at(base, f) && !at(theirs, f))];
}

const isPage = (f: unknown) => typeof f === "object" && f !== null && ["id", "name", "mime", "note"].every((k) => typeof (f as Record<string, unknown>)[k] === "string");
/** stored: {base, files} kept in this browser because the server had not got the pages; now: what it has. */
export function reopenedPages(stored: unknown, now: UsedFile[]): UsedFile[] {
  const { base, files } = (stored ?? {}) as { base?: UsedFile[]; files?: UsedFile[] };
  return [base, files].every((list) => Array.isArray(list) && list.every(isPage)) ? mergedPages(base!, files!, now) : now;
}
