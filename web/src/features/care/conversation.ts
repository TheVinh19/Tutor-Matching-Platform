import type { TicketMessage } from "@/types/api";

/** Old and new messages by id, oldest first: the same message may come twice. */
export function mergeMessages(old: TicketMessage[], more: TicketMessage[]): TicketMessage[] {
  if (more.length === 0) return old;
  return [...new Map([...old, ...more].map((m) => [m.id, m])).values()].sort((a, b) => a.id - b.id);
}

/** A message on its way, or one that did not get through. It is done once the server lists its clientId. */
export type Pending = { clientId: string; body: string; file?: File; waitForUser?: boolean; at: string; error?: string };
export const stillPending = (pending: Pending[], messages: TicketMessage[]) => {
  const arrived = new Set(messages.map((m) => m.clientId));
  return pending.some((p) => arrived.has(p.clientId)) ? pending.filter((p) => !arrived.has(p.clientId)) : pending;
};

/** Milliseconds to the next look for messages, null to stop until the tab is shown again. */
export function pollDelay({ hidden, staff, errors, quietMs }: { hidden: boolean; staff: boolean; errors: number; quietMs: number }): number | null {
  if (hidden) return staff ? 60_000 : null;
  if (errors > 0) return Math.min(30_000, 3000 * 2 ** errors);
  return quietMs >= 120_000 ? 10_000 : 3000;
}

/** "HT-000123" → 123, the cursor of a list of requests. */
export const ticketNo = (code: string) => Number(code.replace(/\D/g, ""));

const plain = (text: string) => text.normalize("NFD").replace(/\p{M}/gu, "").replace(/đ/gi, "d").toLowerCase();
/** Every word of the search is somewhere in the text; accents and case do not matter. */
export const matches = (query: string, ...text: string[]) => {
  const all = plain(text.join(" "));
  return plain(query).split(/\s+/).every((word) => all.includes(word));
};

/** Puts a text under what is in a box already. */
export const addText = (now: string, text: string) => (now.trim() ? `${now.trimEnd()}\n${text}` : text);
/** A draft written from the text in the box takes its place, unless that was changed meanwhile; any other draft goes under it. */
export const putDraft = (now: string, draft: { text: string; from: string }) => (now === draft.from ? draft.text : addText(now, draft.text));
/** Something in it was hidden from AI: ai-service puts these words in its place (PiiMasker). */
export const hasHidden = (text: string) => /\[(EMAIL|ID|PHONE|LINK|CODE|NUMBER|NAME)\]/.test(text);

export const fmtBytes = (n: number) => (n < 1024 * 1024 ? `${Math.max(1, Math.round(n / 1024))} KB` : `${(n / 1024 / 1024).toLocaleString("vi-VN", { maximumFractionDigits: 1 })} MB`);

/** "còn 2 giờ" or "quá hạn 30 phút". */
export function dueText(due: string, now: number): string {
  const minutes = Math.round((new Date(due).getTime() - now) / 60_000);
  const n = Math.abs(minutes);
  const span = n < 60 ? `${n} phút` : n < 48 * 60 ? `${Math.floor(n / 60)} giờ` : `${Math.floor(n / 1440)} ngày`;
  return minutes < 0 ? `quá hạn ${span}` : `còn ${span}`;
}
