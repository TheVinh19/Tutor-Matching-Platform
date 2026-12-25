import type { AttemptItem } from "@/types/api";

/** version: how many times the server had changed this answer when it had this choice. For an essay the choice is its text. */
export type Answer = { choice: string | null; version: number };
/** answerId: new for every choice, so that my B is not taken for the B of another device. */
export type AnswerAt = Answer & { position: number; answerId: string };
/** An answer of the final submission. sent: the ids of my earlier choices on the same version that got no reply. */
export type LastAnswer = AnswerAt & { sent: string[] };
/** What the server has. Without an id it was not saved by this version of the page. */
type Theirs = Answer & { answerId: string | null };
export type SaveReply = { saved: { position: number; version: number }[]; conflicts: (Theirs & { position: number })[] };
/** sent: the ids of my choices that went out without a reply. One of them may be on the server already. */
type Unsent = Answer & { answerId: string; sent: string[] };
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

/** Not crypto.randomUUID(): a page opened over plain HTTP in the local network does not have it. */
const newId = () => Array.from(crypto.getRandomValues(new Uint32Array(4)), (n) => n.toString(36)).join("-");

export const chosen = (sheet: Sheet, position: number): string | null => (sheet.unsent[position] ?? sheet.saved[position]).choice;

/** What the server does not have yet, without the questions that wait for a choice. */
export const unsentAnswers = (sheet: Sheet): AnswerAt[] =>
  Object.entries(sheet.unsent).filter(([p]) => !(p in sheet.conflicts)).map(([p, { choice, version, answerId }]) => ({ position: Number(p), choice, version, answerId }));

/**
 * The same for the submission, after which nothing can be put right any more: the server has to see by itself that the answer it has is an
 * earlier one of mine. Saving goes without it, because only then is the version one ahead at most, however many replies get lost.
 */
export const lastAnswers = (sheet: Sheet): LastAnswer[] =>
  unsentAnswers(sheet).map((a) => ({ ...a, sent: sheet.unsent[a.position].sent }));

/** The learner picks an answer; on a question in conflict this also ends the conflict. */
export function choose(sheet: Sheet, position: number, choice: string | null): Sheet {
  const { saved, unsent, conflicts } = sheet;
  if (!(position in conflicts) && unsent[position]?.choice === choice) return sheet;
  const sent = position in conflicts ? [] : unsent[position]?.sent ?? [];
  const same = choice === saved[position].choice && sent.length === 0;
  return {
    saved,
    unsent: same ? without(unsent, position) : { ...unsent, [position]: { choice, version: saved[position].version, answerId: newId(), sent } },
    conflicts: without(conflicts, position),
  };
}

/** Remembers that these answers went out, in case the reply is lost. */
export function sending(sheet: Sheet, batch: AnswerAt[]): Sheet {
  const unsent = { ...sheet.unsent };
  for (const { position, answerId } of batch) unsent[position] = { ...unsent[position], sent: [...new Set(unsent[position].sent).add(answerId)] };
  return { ...sheet, unsent };
}

export function received(sheet: Sheet, batch: AnswerAt[], reply: SaveReply): Sheet {
  let result = sheet;
  for (const { position, version } of reply.saved) {
    const { choice } = batch.find((b) => b.position === position)!;
    const mine = result.unsent[position];
    result = {
      ...result, saved: { ...result.saved, [position]: { choice, version } },
      unsent: mine && mine.choice !== choice ? { ...result.unsent, [position]: { ...mine, version, sent: [] } } : without(result.unsent, position),
    };
  }
  for (const { position, ...theirs } of reply.conflicts) result = meet(result, position, theirs);
  return result;
}

/** My unsent answer meets the one the server has. */
function meet(sheet: Sheet, position: number, { answerId, ...theirs }: Theirs): Sheet {
  const saved = { ...sheet.saved, [position]: theirs };
  const mine = sheet.unsent[position];
  if (mine?.version === theirs.version) return { ...sheet, saved }; // still to be sent, also the same letter: only a new version keeps an older request out
  if (!mine || mine.choice === theirs.choice) return { ...sheet, saved, unsent: without(sheet.unsent, position) };
  const ownReplyLost = answerId !== null && mine.sent.includes(answerId);
  if (ownReplyLost) return { ...sheet, saved, unsent: { ...sheet.unsent, [position]: { ...mine, version: theirs.version, sent: [] } } };
  return { ...sheet, saved, conflicts: { ...sheet.conflicts, [position]: theirs } };
}

type Item = Pick<AttemptItem, "position" | "type" | "chosen" | "text" | "version" | "answerId">;
const given = (item: Pick<Item, "type" | "chosen" | "text">) => (item.type === "ESSAY" ? item.text : item.chosen);

/** The server keeps essays and choices apart: an essay goes out as text and comes back as text. */
export function wire(items: Pick<Item, "position" | "type">[]) {
  const essays = new Set(items.filter((i) => i.type === "ESSAY").map((i) => i.position));
  return {
    out: <T extends AnswerAt>(answers: T[]) => answers.map(({ choice, ...a }) => (essays.has(a.position) ? { ...a, text: choice } : { ...a, choice })),
    in: ({ saved, conflicts }: { saved: SaveReply["saved"]; conflicts: (SaveReply["conflicts"][number] & { text: string | null })[] }): SaveReply =>
      ({ saved, conflicts: conflicts.map(({ text, ...c }) => ({ ...c, choice: essays.has(c.position) ? text : c.choice })) }),
  };
}

/** The attempt as the server returns it, with the answers this browser kept because they had not been sent. */
export function openSheet(items: Item[], kept: unknown): Sheet {
  let sheet: Sheet = { saved: {}, unsent: {}, conflicts: {} };
  for (const { position, version, ...item } of items) sheet.saved[position] = { choice: given(item), version };
  if (kept === null || typeof kept !== "object") return sheet;
  for (const { position, version, answerId, ...item } of items) {
    const mine = (kept as Record<number, Partial<Unsent> | null | undefined>)[position];
    if (!mine || typeof mine.version !== "number" || !(item.type === "ESSAY" ? typeof mine.choice === "string" : CHOICES.includes(mine.choice)) || ![mine.answerId, ...(Array.isArray(mine.sent) ? mine.sent : [null])].every((id) => typeof id === "string")) continue;
    sheet = meet({ ...sheet, unsent: { ...sheet.unsent, [position]: mine as Unsent } }, position, { choice: given(item), version, answerId });
  }
  return sheet;
}
