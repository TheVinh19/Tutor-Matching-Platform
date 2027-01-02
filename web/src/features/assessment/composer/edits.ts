import { plainBody } from "./body.ts";
import type { DraftQuestion } from "@/types/api";

/** What a tutor can change in a question; sent as it is in the PATCH. */
export type QuestionFields = Partial<Pick<DraftQuestion, "type" | "topicId" | "difficulty" | "content" | "body" | "explanation" | "reviewed" | "maxPoints">>;
/**
 * Changes of one question that are not saved yet, and the version of the question they were made on. sent: fields the server may have by now in
 * the wording of a request that is not answered; these are sent again even when they are back at the saved value.
 */
export type Edit = { version: number; fields: QuestionFields; sent?: string[] };
export type Edits = Record<string, Edit>;

const same = (a: unknown, b: unknown) => JSON.stringify(a) === JSON.stringify(b);
/** The body means something only with the type it was written for, and the server changes the type only with a body: they go together or not at all. */
const PAIR = ["type", "body"] as const;
const isPair = (name: string) => name === "type" || name === "body";
/** Fields that change the answers of q, with the type these are for. */
export const paired = (q: Pick<DraftQuestion, "type">, fields: QuestionFields): QuestionFields => (fields.body ? { type: q.type, ...fields } : fields);
const unsaved = (fields: QuestionFields, q: DraftQuestion, sent: string[] = []) => {
  const needed = (name: string, value: unknown) => sent.includes(name) || !same(value, q[name as keyof DraftQuestion]);
  const answers = PAIR.some((name) => name in fields && needed(name, fields[name]));
  return Object.fromEntries(Object.entries(fields).filter(([name, value]) => (isPair(name) ? answers : needed(name, value)))) as QuestionFields;
};

/** The question as the tutor sees it: the saved one with the unsaved changes on top. */
export const withEdit = (q: DraftQuestion, edit: Edit | undefined): DraftQuestion => (edit ? merge(q, edit.fields) : q);
const merge = (q: DraftQuestion, fields: QuestionFields): DraftQuestion =>
  ({ ...q, ...fields, ...(fields.body && { options: fields.body.options.map((o) => o.text), correct: fields.body.correct }) });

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

const CLEAR = { topicId: "TOPIC", maxPoints: "POINTS" } as const;
/** The body of the PATCH. There null means "not sent", so what the tutor emptied goes by name. */
export const patchOf = ({ version, fields }: Edit) =>
  ({ version, ...fields, clear: (["topicId", "maxPoints"] as const).filter((f) => fields[f] === null).map((f) => CLEAR[f]) });

/** After a save that returned q: only what was typed while it was on its way is left, on the new version. */
export function saved(edits: Edits, sent: Edit, q: DraftQuestion): Edits {
  const now = edits[q.id]?.fields ?? {};
  const typed = Object.fromEntries(Object.entries(now).filter(([name, value]) => (isPair(name) ? PAIR.some((p) => !same(now[p], sent.fields[p])) : !same(value, sent.fields[name as keyof QuestionFields]))));
  return put(edits, q.id, { version: q.version, fields: unsaved(typed, q) });
}

/** After a change of the whole draft that I made: nobody else changed these questions, so my edits go on from their new versions. */
export function rebase(edits: Edits, questions: DraftQuestion[]): Edits {
  let result: Edits = {};
  for (const q of questions) if (edits[q.id]) result = put(result, q.id, { version: q.version, fields: unsaved(edits[q.id].fields, q) });
  return result;
}

/** Edits kept by a page from before questions had a body named options and correct. */
function upgraded(fields: QuestionFields & { options?: string[]; correct?: string | null }, q: DraftQuestion): QuestionFields {
  const { options, correct, ...rest } = fields;
  return options === undefined && correct === undefined ? fields : { ...rest, body: plainBody(options ?? q.options, correct === undefined ? q.correct : correct) };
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
    edits = put(edits, q.id, { version: edit.version, fields: unsaved(paired(q, upgraded(edit.fields, q)), q) });
    if (edits[q.id] && edit.version !== q.version) conflicts[q.id] = q;
  }
  return { edits, conflicts };
}
