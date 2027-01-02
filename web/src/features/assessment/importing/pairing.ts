import type { ImportKey } from "@/types/api";

/** The pairs as they are, with this key given to that question; a question has one key, so another one lets go of it. ref: null takes the key away. */
export function paired(keys: Pick<ImportKey, "question">[], at: number, ref: string | null): Record<number, string> {
  const map: Record<number, string> = {};
  keys.forEach(({ question }, i) => {
    const mine = i === at ? ref : question === ref ? null : question;
    if (mine) map[i] = mine;
  });
  return map;
}

/** How many questions have a key, and how many keys have no question. */
export function tally(keys: Pick<ImportKey, "question">[], questions: number) {
  const used = new Set(keys.flatMap((k) => (k.question ? [k.question] : []))).size;
  return { without: questions - used, unused: keys.filter((k) => !k.question).length };
}
