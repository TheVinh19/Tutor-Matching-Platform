import type { DraftQuestion } from "@/types/api";

/** What a tutor can change in a question; sent as it is in the PATCH. */
export type QuestionFields = Partial<Pick<DraftQuestion, "topicId" | "difficulty" | "content" | "options" | "correct" | "explanation" | "reviewed" | "maxPoints">>;
/**
 * Changes of one question that are not saved yet, and the version of the question they were made on. sent: fields the server may have by now in
 * the wording of a request that is not answered; these are sent again even when they are back at the saved value.
 */
export type Edit = { version: number; fields: QuestionFields; sent?: string[] };
export type Edits = Record<string, Edit>;

const same = (a: unknown, b: unknown) => JSON.stringify(a) === JSON.stringify(b);
const unsaved = (fields: QuestionFields, q: DraftQuestion, sent: string[] = []) =>
  Object.fromEntries(Object.entries(fields).filter(([name, value]) => sent.includes(name) || !same(value, q[name as keyof DraftQuestion]))) as QuestionFields;

/** The question as the tutor sees it: the saved one with the unsaved changes on top. */
export const withEdit = (q: DraftQuestion, edit: Edit | undefined): DraftQuestion => (edit ? { ...q, ...edit.fields } : q);

export const without = (edits: Edits, id: string): Edits => Object.fromEntries(Object.entries(edits).filter(([key]) => key !== id));

const put = (edits: Edits, id: string, edit: Edit): Edits =>
  (Object.keys(edit.fields).length > 0 ? { ...edits, [id]: edit } : without(edits, id));

/** A change the tutor makes to q, the question as the server has it. */
export function change(edits: Edits, q: DraftQuestion, fields: QuestionFields): Edits {
  const before = edits[q.id];
  return put(edits, q.id, { ...before, version: before?.version ?? q.version, fields: unsaved({ ...before?.fields, ...fields }, q, before?.sent) });
}

/** Before the changes of this question go out. */
export const sending = (edits: Edits, id: string): Edits =>
  ({ ...edits, [id]: { ...edits[id], sent: [...new Set([...(edits[id].sent ?? []), ...Object.keys(edits[id].fields)])] } });

const CLEAR = { topicId: "TOPIC", correct: "CORRECT", maxPoints: "POINTS" } as const;
/** The body of the PATCH. There null means "not sent", so what the tutor emptied goes by name. */
export const patchOf = ({ version, fields }: Edit) =>
  ({ version, ...fields, clear: (["topicId", "correct", "maxPoints"] as const).filter((f) => fields[f] === null).map((f) => CLEAR[f]) });

/** After a save that returned q: only what was typed while it was on its way is left, on the new version. */
export function saved(edits: Edits, sent: Edit, q: DraftQuestion): Edits {
  const now = edits[q.id]?.fields ?? {};
  const typed = Object.fromEntries(Object.entries(now).filter(([name, value]) => !same(value, sent.fields[name as keyof QuestionFields])));
  return put(edits, q.id, { version: q.version, fields: unsaved(typed, q) });
}

/** After a change of the whole draft that I made: nobody else changed these questions, so my edits go on from their new versions. */
export function rebase(edits: Edits, questions: DraftQuestion[]): Edits {
  let result: Edits = {};
  for (const q of questions) if (edits[q.id]) result = put(result, q.id, { version: q.version, fields: unsaved(edits[q.id].fields, q) });
  return result;
}

/**
 * Edits kept in the browser when the page was closed. One made on an older version than the question has now is a conflict, unless
 * the question already has the same text (the save arrived, only its answer was lost).
 */
export function reopen(stored: unknown, questions: DraftQuestion[]): { edits: Edits; conflicts: Record<string, DraftQuestion> } {
  let edits: Edits = {};
  const conflicts: Record<string, DraftQuestion> = {};
  if (stored === null || typeof stored !== "object") return { edits, conflicts };
  for (const q of questions) {
    const edit = (stored as Record<string, Partial<Edit> | undefined>)[q.id];
    if (!edit || typeof edit.version !== "number" || edit.fields === null || typeof edit.fields !== "object") continue;
    edits = put(edits, q.id, { version: edit.version, fields: unsaved(edit.fields, q) });
    if (edits[q.id] && edit.version !== q.version) conflicts[q.id] = q;
  }
  return { edits, conflicts };
}
