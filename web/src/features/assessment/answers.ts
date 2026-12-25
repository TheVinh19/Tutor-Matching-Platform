import type { Choice } from "@/types/api";

/** version: how many times the server had changed this answer when it had this choice. */
export type Answer = { choice: Choice | null; version: number };
export type AnswerAt = Answer & { position: number };
/** sent: my choices that went out without a reply. One of them may be on the server already. */
type Unsent = Answer & { sent: (Choice | null)[] };
/** The answers of an attempt in this browser, by question position. */
export type Sheet = {
  saved: Record<number, Answer>;
  unsent: Record<number, Unsent>;
  /** Answered on another device while I was answering here: what the server has. They wait for the learner to choose. */
  conflicts: Record<number, Answer>;
};

const CHOICES: unknown[] = ["A", "B", "C", "D", null];
const without = <T,>(record: Record<number, T>, position: number): Record<number, T> =>
  Object.fromEntries(Object.entries(record).filter(([p]) => Number(p) !== position));

export const chosen = (sheet: Sheet, position: number): Choice | null => (sheet.unsent[position] ?? sheet.saved[position]).choice;

/** What the server does not have yet, without the questions that wait for a choice. */
export const unsentAnswers = (sheet: Sheet): AnswerAt[] =>
  Object.entries(sheet.unsent).filter(([p]) => !(p in sheet.conflicts)).map(([p, { choice, version }]) => ({ position: Number(p), choice, version }));

/** The learner picks an answer; on a question in conflict this also ends the conflict. */
export function choose(sheet: Sheet, position: number, choice: Choice | null): Sheet {
  const { saved, unsent, conflicts } = sheet;
  const sent = position in conflicts ? [] : unsent[position]?.sent ?? [];
  const same = choice === saved[position].choice && sent.length === 0;
  return {
    saved,
    unsent: same ? without(unsent, position) : { ...unsent, [position]: { choice, version: saved[position].version, sent } },
    conflicts: without(conflicts, position),
  };
}

/** Remembers that these answers went out, in case the reply is lost. */
export function sending(sheet: Sheet, batch: AnswerAt[]): Sheet {
  const unsent = { ...sheet.unsent };
  for (const { position, choice } of batch) unsent[position] = { ...unsent[position], sent: [...unsent[position].sent, choice] };
  return { ...sheet, unsent };
}

export function received(sheet: Sheet, batch: AnswerAt[], reply: { saved: { position: number; version: number }[]; conflicts: AnswerAt[] }): Sheet {
  let result = sheet;
  for (const { position, version } of reply.saved) {
    const { choice } = batch.find((b) => b.position === position)!;
    const mine = result.unsent[position];
    result = {
      ...result, saved: { ...result.saved, [position]: { choice, version } },
      unsent: mine && mine.choice !== choice ? { ...result.unsent, [position]: { choice: mine.choice, version, sent: [] } } : without(result.unsent, position),
    };
  }
  for (const { position, choice, version } of reply.conflicts) result = meet(result, position, { choice, version });
  return result;
}

/** My unsent answer meets the one the server has. */
function meet(sheet: Sheet, position: number, theirs: Answer): Sheet {
  const saved = { ...sheet.saved, [position]: theirs };
  const mine = sheet.unsent[position];
  if (!mine || mine.choice === theirs.choice) return { ...sheet, saved, unsent: without(sheet.unsent, position) };
  if (theirs.version === mine.version) return { ...sheet, saved };
  const ownReplyLost = theirs.version === mine.version + 1 && mine.sent.includes(theirs.choice);
  if (ownReplyLost) return { ...sheet, saved, unsent: { ...sheet.unsent, [position]: { choice: mine.choice, version: theirs.version, sent: [] } } };
  return { ...sheet, saved, conflicts: { ...sheet.conflicts, [position]: theirs } };
}

/** The attempt as the server returns it, with the answers this browser kept because they had not been sent. */
export function openSheet(items: { position: number; chosen: Choice | null; version: number }[], kept: unknown): Sheet {
  let sheet: Sheet = { saved: {}, unsent: {}, conflicts: {} };
  for (const { position, chosen, version } of items) sheet.saved[position] = { choice: chosen, version };
  if (kept === null || typeof kept !== "object") return sheet;
  for (const { position } of items) {
    const mine = (kept as Record<number, Partial<Unsent> | null | undefined>)[position];
    if (!mine || typeof mine.version !== "number" || !CHOICES.includes(mine.choice) || !Array.isArray(mine.sent)) continue;
    sheet = meet({ ...sheet, unsent: { ...sheet.unsent, [position]: mine as Unsent } }, position, sheet.saved[position]);
  }
  return sheet;
}
