import { dayOf } from "../../lib/week.ts";
import type { Notice } from "@/types/api";

const VN = 7 * 3_600_000;
const two = (n: number) => String(n).padStart(2, "0");

/**
 * Notices are stored as text, older ones with times like "2026-12-28T22:47:17.9": shown as "22:47 ngày 28/12/2026". A time without an offset is
 * Vietnam time already. Anything that is not a whole, real date is left as it is.
 */
export function readable(text: string) {
  return text
    .replace(/(?<![\w/.=:-])(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::\d{2}(?:\.\d+)?)?(Z|[+-]\d{2}:\d{2})?)?(?![\w/-]|[.:]\w)/g,
      (all, y: string, m: string, d: string, hh?: string, mm?: string, zone?: string) => {
        const day = new Date(Date.UTC(+y, +m - 1, +d));
        if (day.getUTCMonth() !== +m - 1 || day.getUTCDate() !== +d || +(hh ?? 0) > 23 || +(mm ?? 0) > 59) return all;
        if (!hh) return `${d}/${m}/${y}`;
        const local = zone ? new Date(Date.parse(`${y}-${m}-${d}T${hh}:${mm}:00${zone}`) + VN) : new Date(Date.UTC(+y, +m - 1, +d, +hh, +mm!));
        return `${two(local.getUTCHours())}:${two(local.getUTCMinutes())} ngày ${two(local.getUTCDate())}/${two(local.getUTCMonth() + 1)}/${local.getUTCFullYear()}`;
      })
    .replace(/\b(\d{2}:\d{2}) (\d{2}\/\d{2}\/\d{4})\b/g, "$1 ngày $2");
}

/** A request for lessons is stored with the codes of its subject and level. */
export const withNames = (n: Notice, name: (subject: string, level: string) => string) =>
  n.type === "PLAN_REQUESTED" ? n.body.replace(/([A-Z][A-Z_]+) ([A-Z][A-Z_]+)(?=\.$)/, (_, s: string, l: string) => name(s, l)) : n.body;

export const BUCKETS = ["Hôm nay", "Hôm qua", "7 ngày trước đây", "Trước đó"] as const;
/** By calendar days in Vietnam. A notice from before the demo clock was turned back counts as today. */
export function bucketOf(createdAt: string, now: number): (typeof BUCKETS)[number] {
  const days = Math.round((Date.parse(dayOf(new Date(now).toISOString())) - Date.parse(dayOf(createdAt))) / 86_400_000);
  return days <= 0 ? "Hôm nay" : days === 1 ? "Hôm qua" : days <= 7 ? "7 ngày trước đây" : "Trước đó";
}

/** The list with these marked as read, and no other: it may have taken in new ones while the mark was on its way. */
export const markRead = (list: readonly Notice[], ids: ReadonlySet<string>, now: number): Notice[] =>
  list.map((n) => (ids.has(n.id) && !n.readAt ? { ...n, readAt: new Date(now).toISOString() } : n));

/**
 * The list with its first page asked again: new notices on top, what was read elsewhere marked, the loaded older ones kept. full: there are more
 * than this page; allRead: this person has no unread notice left. null when a full page does not reach what is there already: the notices between them are unknown.
 */
export function refreshNotices(list: readonly Notice[], page: readonly Notice[], { unreadOnly, allRead, full, now }: { unreadOnly: boolean; allRead: boolean; full: boolean; now: number }): Notice[] | null {
  const ids = new Set(page.map((n) => n.id));
  if (full && !list.some((n) => ids.has(n.id))) return null;
  const last = full ? Date.parse(page.at(-1)!.createdAt) : -Infinity;
  // A page of unread notices that leaves one out within its reach says that it has been read.
  const gone = (n: Notice) => !n.readAt && (allRead || (unreadOnly && !ids.has(n.id) && Date.parse(n.createdAt) > last));
  return mergeNotices(list.map((n) => (gone(n) ? { ...n, readAt: new Date(now).toISOString() } : n)), page);
}

/** What a notice is about, null when that cannot be told for sure. Money notices name only the plan, not the transaction, so each stands alone. */
function subjectOf(n: Notice): string | null {
  if (!n.refId || !n.refType || /^(PAYMENT|REFUND|PAYOUT)_/.test(n.type)) return null;
  if (n.refType === "PLAN") return n.type.startsWith("SLOT_CHANGE_") ? `SLOT:${n.refId}` : n.type.startsWith("PLACE_CHANGE_") ? `PLACE:${n.refId}` : n.type === "PLAN_RENEWAL_REMINDER" ? `RENEWAL:${n.refId}` : `PLAN:${n.refId}`;
  return ["SESSION", "TRIAL", "TICKET", "CASE", "EXAM", "PROGRESS"].includes(n.refType) ? `${n.refType}:${n.refId}` : null;
}
/** A plan has one open change of its weekly times or its place at a time: these end it, so an older notice is about it and a newer one is not. */
const CHANGE_OVER = ["SLOT_CHANGE_ACCEPTED", "SLOT_CHANGE_DECLINED", "SLOT_CHANGE_EXPIRED", "SLOT_CHANGE_CANCELLED", "SLOT_CHANGE_FAILED",
  "PLACE_CHANGE_ACCEPTED", "PLACE_CHANGE_DECLINED", "PLACE_CHANGE_EXPIRED"];
const isChange = (about: string | null) => !!about && /^(SLOT|PLACE):/.test(about);

/** key: stable while the group grows older notices. notices: newest first. */
export type NoticeGroup = { key: string; notices: Notice[] };

/** notices: newest first. A group stands where its newest notice does. */
export function groupNotices(notices: readonly Notice[]): NoticeGroup[] {
  const groups: NoticeGroup[] = [];
  const open = new Map<string, NoticeGroup>();
  for (const n of notices) {
    const about = subjectOf(n);
    const group = about ? open.get(about) : undefined;
    const other = isChange(about) && group && (CHANGE_OVER.includes(n.type) || group.notices.at(-1)!.type.endsWith("_CHANGE_REQUESTED"));
    if (group && !other) { group.notices.push(n); continue; }
    const fresh = { key: about && !isChange(about) ? about : n.id, notices: [n] };
    groups.push(fresh);
    if (about) open.set(about, fresh);
  }
  return groups;
}

/** Puts pages together, newest first; the copy that came last wins, but a notice once read stays read: a page asked for before that may come after it. */
export function mergeNotices(old: readonly Notice[], fresh: readonly Notice[]): Notice[] {
  const byId = new Map(old.map((n) => [n.id, n]));
  for (const n of fresh) byId.set(n.id, { ...n, readAt: n.readAt ?? byId.get(n.id)?.readAt ?? null });
  return [...byId.values()].sort((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt) || (a.id < b.id ? 1 : -1));
}
