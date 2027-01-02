import type { DraftQuestion, ExamLayout } from "@/types/api";
import type { Place } from "../questions/groups";
import type { QuestionFields } from "./edits";

/** One thing the composer can do, as data, so it can be done again or taken back. Questions are named by id. */
export type Op =
  | { type: "edit"; changes: { id: string; fields: QuestionFields }[] }
  | { type: "add"; questions: { question: DraftQuestion; position: number }[] }
  | { type: "delete"; ids: string[] }
  | { type: "order"; places: Place[] }
  | { type: "layout"; layout: ExamLayout; places: Place[] };
/** key: the field being typed in; steps with the same key and no pause between them count as one. */
export type Step = { undo: Op; redo: Op; key?: string; at: number };
export type History = { past: Step[]; future: Step[] };

export const EMPTY_HISTORY: History = { past: [], future: [] };
const LIMIT = 50;
const PAUSE_MS = 1000;

/** Both change the same question; where both change a field, the second counts. */
const over = (first: Op, second: Op): Op => (first.type !== "edit" || second.type !== "edit" ? second
  : { type: "edit", changes: [{ id: first.changes[0].id, fields: { ...first.changes[0].fields, ...second.changes[0].fields } }] });

export function push(h: History, step: Step): History {
  const last = h.past.at(-1);
  const typing = last !== undefined && step.key !== undefined && last.key === step.key && step.at - last.at < PAUSE_MS && h.future.length === 0;
  const past = typing ? [...h.past.slice(0, -1), { ...step, undo: over(step.undo, last.undo), redo: over(last.redo, step.redo) }] : [...h.past, step].slice(-LIMIT);
  return { past, future: [] };
}

export function takeUndo(h: History): [Step, History] | null {
  const step = h.past.at(-1);
  return step ? [step, { past: h.past.slice(0, -1), future: [...h.future, step] }] : null;
}

export function takeRedo(h: History): [Step, History] | null {
  const step = h.future.at(-1);
  return step ? [step, { past: [...h.past, step], future: h.future.slice(0, -1) }] : null;
}

/** Everything the tutor can change in a question, as it is now. */
export const fieldsOf = ({ type, maxPoints, topicId, difficulty, content, body, explanation, reviewed }: DraftQuestion): QuestionFields =>
  ({ type, maxPoints, topicId, difficulty, content, body, explanation, reviewed });

/** How to take back a change of the whole draft: the questions it added, or those AI rewrote. Null when it did neither. */
export function changeOf(before: DraftQuestion[], after: DraftQuestion[]): Pick<Step, "undo" | "redo"> | null {
  const old = new Map(before.map((q) => [q.id, q]));
  const added = after.filter((q) => !old.has(q.id));
  if (added.length > 0) {
    return { undo: { type: "delete", ids: added.map((q) => q.id) }, redo: { type: "add", questions: added.map((q) => ({ question: q, position: q.position })) } };
  }
  const rewritten = after.filter((q) => q.lastChangedBy === "AI" && q.version !== old.get(q.id)!.version);
  if (rewritten.length === 0) return null;
  const edit = (questions: DraftQuestion[]): Op => ({ type: "edit", changes: questions.map((q) => ({ id: q.id, fields: fieldsOf(q) })) });
  return { undo: edit(rewritten.map((q) => old.get(q.id)!)), redo: edit(rewritten) };
}

/** A question that was deleted and added back has a new id. */
export function remap(h: History, from: string, to: string): History {
  const id = (x: string) => (x === from ? to : x);
  const op = (o: Op): Op => {
    switch (o.type) {
      case "edit": return { ...o, changes: o.changes.map((c) => ({ ...c, id: id(c.id) })) };
      case "add": return { ...o, questions: o.questions.map((a) => ({ ...a, question: { ...a.question, id: id(a.question.id) } })) };
      case "delete": return { ...o, ids: o.ids.map(id) };
      default: return { ...o, places: o.places.map((p) => ({ ...p, id: id(p.id) })) };
    }
  };
  const step = (s: Step): Step => ({ ...s, undo: op(s.undo), redo: op(s.redo) });
  return { past: h.past.map(step), future: h.future.map(step) };
}

/** The order asked for, without questions that are gone and with new ones at the end, because the server wants every question. */
export function completeOrder(wanted: Place[], current: Place[]): Place[] {
  return [...wanted.filter((p) => current.some((c) => c.id === p.id)), ...current.filter((c) => !wanted.some((p) => p.id === c.id))];
}

/** The layout with an id for the section of a draft nobody divided yet, because the server wants one from everybody who changes it. */
export function named({ sections, stimuli }: ExamLayout, newId: () => string = () => crypto.randomUUID()): ExamLayout {
  const only = sections.some((s) => s.id === null) ? newId() : null;
  return { sections: sections.map((s) => ({ ...s, id: s.id ?? only })), stimuli: stimuli.map((s) => ({ ...s, sectionId: s.sectionId ?? only })) };
}
