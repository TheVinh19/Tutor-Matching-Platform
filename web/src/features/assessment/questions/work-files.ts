import type { UsedFile } from "@/types/api";

export const MAX_PAGES = 10;
export const samePages = (a: UsedFile[], b: UsedFile[]) => a.length === b.length && a.every((f, i) => f.id === b[i].id && f.note.trim() === b[i].note.trim());

/** Pages changed here and on another device, both starting from base: what either added stays, what either took away is gone. */
export function mergedPages(base: UsedFile[], mine: UsedFile[], theirs: UsedFile[]): UsedFile[] {
  const at = (list: UsedFile[], f: UsedFile) => list.find((x) => x.id === f.id);
  const kept = theirs.filter((f) => at(mine, f) || !at(base, f)).map((f) => {
    const here = at(mine, f);
    return here && here.note !== at(base, f)?.note ? { ...f, note: here.note } : f;
  });
  return [...kept, ...mine.filter((f) => !at(base, f) && !at(theirs, f))].slice(0, MAX_PAGES);
}
