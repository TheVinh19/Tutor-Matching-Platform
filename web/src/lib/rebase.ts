/** form was started from old; the saved content is now something else. What the person changed stays, everything else follows what is saved. */
export function rebase<T extends object>(form: T, old: T, saved: T): T {
  const same = (a: unknown, b: unknown) => JSON.stringify(a) === JSON.stringify(b);
  return Object.fromEntries((Object.keys(form) as (keyof T)[]).map((k) => [k, same(form[k], old[k]) ? saved[k] : form[k]])) as T;
}
