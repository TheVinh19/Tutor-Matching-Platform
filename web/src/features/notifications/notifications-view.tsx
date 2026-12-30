"use client";
import Link from "next/link";
import { useCallback, useEffect, useId, useRef, useState } from "react";
import {
  Bell, CalendarClock, CalendarDays, CalendarX, CheckCheck, ChevronDown, ClipboardList, GraduationCap, LifeBuoy, ReceiptText, Repeat, Scale, UserRound, type LucideIcon,
} from "lucide-react";
import { Empty, ErrorBox, PageTitle, Skeleton, TabBar, useAction } from "@/components/common";
import { Button, buttonVariants } from "@/components/ui/button";
import type { Role } from "@/features/booking/plan/session-state";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { api, fmtClock, fmtDateTime } from "@/lib/api";
import { appNow } from "@/lib/app-time";
import { fmtShift } from "@/lib/demo-time";
import { cn } from "@/lib/utils";
import type { MyTicket, Notice, Plan, Session, SlotChange } from "@/types/api";
import { bucketOf, BUCKETS, groupNotices, markRead, mergeNotices, readable, refreshNotices, withNames, type NoticeGroup } from "./notices";
import { linkOf, liveTodos, type Live } from "./todos";
import { useUnread } from "./unread";

const PAGE = 50; // of notification-service
type Tab = "ALL" | "UNREAD" | "TODO";

/** What a notice is about, by its type first and what it points at second. */
function iconOf(n: Notice): LucideIcon {
  if (/^(PAYMENT|REFUND|PAYOUT|PENALTY)_|_PAYMENT$/.test(n.type)) return ReceiptText;
  if (n.type.startsWith("SLOT_CHANGE_") || n.type.startsWith("SESSION_RESCHEDULE")) return Repeat;
  if (/REMINDER$/.test(n.type)) return CalendarClock;
  if (/_(CANCELLED|CANCEL_REPORTED|FORFEITED|LOCKED|REJECTED|ABSENT)$/.test(n.type)) return CalendarX;
  switch (n.refType) {
    case "PLAN": case "PROGRESS": return GraduationCap;
    case "SESSION": return CalendarDays;
    case "EXAM": return ClipboardList;
    case "TICKET": return LifeBuoy;
    case "CASE": return Scale;
    case "PROFILE": return UserRound;
    default: return Bell;
  }
}

/** The notices of one filter, page by page. */
function useNotices(unreadOnly: boolean) {
  const [list, setList] = useState<Notice[] | null>(null);
  const [more, setMore] = useState(false);
  const cursor = useRef<string | null>(null);
  const shown = useRef<Notice[] | null>(null);
  useEffect(() => { shown.current = list; }, [list]);
  const latest = useRef(0);
  const start = (page: Notice[]) => {
    cursor.current = page.at(-1)?.id ?? null;
    setMore(page.length === PAGE);
    setList(page);
  };
  // What is new could not be put into the list: a button starts it again.
  const [newer, setNewer] = useState(false);
  const first = useCallback(async () => {
    const request = ++latest.current;
    const page = await api<Notice[]>(`/v1/notifications/me?unreadOnly=${unreadOnly}`);
    if (request !== latest.current) return;
    start(page);
    setNewer(false);
  }, [unreadOnly]);
  /** Puts what is new into the list, which keeps its older pages. allRead: nothing in the list is unread any more. */
  const refresh = useCallback(async (allRead: boolean) => {
    const request = ++latest.current;
    const page = await api<Notice[]>(`/v1/notifications/me?unreadOnly=${unreadOnly}`).catch(() => null);
    if (request !== latest.current) return;
    const merge = (was: Notice[]) => page && (was.length ? refreshNotices(was, page, { unreadOnly, allRead, full: page.length === PAGE, now: appNow() }) : page);
    const fits = !!merge(shown.current ?? []);
    if (page && !shown.current?.length) start(page); // nothing to keep, and the older pages begin after this one
    else if (fits) setList((was) => was && merge(was));
    setNewer(!fits);
  }, [unreadOnly]);
  const next = useCallback(async () => {
    const page = await api<Notice[]>(`/v1/notifications/me?unreadOnly=${unreadOnly}&before=${cursor.current}`);
    cursor.current = page.at(-1)?.id ?? cursor.current;
    setMore(page.length === PAGE);
    setList((was) => mergeNotices(was ?? [], page));
  }, [unreadOnly]);
  return { list, setList, more, newer, first, refresh, next };
}

export function NotificationsView({ base }: { base: "/learner" | "/tutor" }) {
  const role: Role = base === "/tutor" ? "TUTOR" : "LEARNER";
  const [tab, setTab] = useState<Tab>("ALL");
  const { unread, setUnread } = useUnread();
  // Counts up when the number of unread notices changed by itself, not by a mark made here: the page is behind then.
  const [news, setNews] = useState(0);
  const known = useRef(unread);
  useEffect(() => {
    if (known.current !== null && unread !== known.current) setNews((was) => was + 1);
    known.current = unread;
  }, [unread]);
  /** expected: what is left when nothing else happened. */
  const marked = (count: number, expected: number) => {
    known.current = count;
    setUnread(count);
    if (count !== expected) setNews((was) => was + 1);
  };
  const { subject, level } = useCatalog();
  const now = useNow();
  // How things stand now. A notice only tells how they stood when it was sent.
  const plans = useLoad<Plan[]>("/v1/bookings/plans/me");
  const sessions = useLoad<Session[]>("/v1/bookings/sessions/me?from=2000-01-01&to=2100-01-01");
  const changes = useLoad<SlotChange[]>("/v1/bookings/slot-changes/me");
  const tickets = useLoad<MyTicket[]>("/v1/care/tickets/me");
  const name = (s: string, l: string) => `${subject(s)} ${level(l)}`;
  const live: Live | null = plans.data && sessions.data && changes.data ? { plans: plans.data, sessions: sessions.data, changes: changes.data, tickets: tickets.data ?? [] } : null;
  const todos = live && liveTodos(live, role, now, (p) => name(p.subjectCode, p.levelCode));
  const reloadLive = () => { void plans.reload(); void sessions.reload(); void changes.reload(); void tickets.reload(); };
  // eslint-disable-next-line react-hooks/exhaustive-deps -- only news asks again
  useEffect(() => { if (news) reloadLive(); }, [news]);
  const liveError = plans.error ?? sessions.error ?? changes.error ?? tickets.error;

  return (
    <>
      <PageTitle title="Thông báo" description="Cập nhật về kế hoạch, buổi học, thanh toán và hỗ trợ của bạn." />
      <TabBar value={tab} onChange={setTab} tabs={[["ALL", "Tất cả"], ["UNREAD", unread ? `Chưa đọc (${unread})` : "Chưa đọc"], ["TODO", todos?.length ? `Cần xử lý (${todos.length})` : "Cần xử lý"]]} />
      {tab !== "TODO" ? <NoticeList key={tab} unreadOnly={tab === "UNREAD"} role={role} now={now} live={live} name={name} unread={unread} news={news} onMarked={marked} /> : (
        <div className="grid gap-3">
          <p className="text-sm text-muted-foreground">Việc đang chờ bạn lúc này, kể cả khi thông báo đã đọc.</p>
          {liveError && <ErrorBox error={liveError} onRetry={reloadLive} />}
          {!todos && !liveError && <Loading />}
          {todos && !todos.length && !liveError && <Empty>Bạn không có việc nào cần xử lý.</Empty>}
          {!!todos?.length && (
            <ul className="divide-y overflow-hidden rounded-xl border bg-card">
              {todos.map((t) => (
                <li key={t.key} className="flex flex-wrap items-center justify-between gap-3 px-4 py-3">
                  <div className="grid min-w-0 flex-1 basis-64 gap-0.5 text-sm">
                    <p className="font-medium">{t.text}</p>
                    {t.deadline && <p className="text-muted-foreground">Hạn {fmtDateTime(t.deadline)}{Date.parse(t.deadline) > now && ` (còn ${fmtShift((Date.parse(t.deadline) - now) / 1000)})`}. {t.after}</p>}
                    {!t.deadline && t.after && <p className="text-muted-foreground">{t.after}</p>}
                  </div>
                  <Link href={t.href} className={buttonVariants({ size: "sm" })}>{t.label}</Link>
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
    </>
  );
}

function Loading() {
  return <div role="status" className="grid gap-2"><span className="sr-only">Đang tải thông báo…</span>{[1, 2, 3, 4].map((i) => <Skeleton key={i} className="h-18" />)}</div>;
}

type ListProps = {
  unreadOnly: boolean; role: Role; now: number; live: Live | null; name: (subject: string, level: string) => string; unread: number | null; news: number; onMarked: (count: number, expected: number) => void;
};

function NoticeList({ unreadOnly, role, now, live, name, unread, news, onMarked }: ListProps) {
  const { list, setList, more, newer, first, refresh, next } = useNotices(unreadOnly);
  const load = useAction();
  const act = useAction();
  const { run } = load;
  const restart = useCallback(() => run(first), [run, first]);
  useEffect(() => { void restart(); }, [restart]);
  const seen = useRef(news);
  const ready = !!list && !load.pending; // news during a load waits for its end: the page on its way may be older
  useEffect(() => {
    if (seen.current === news || !ready) return;
    seen.current = news;
    void refresh(unread === 0);
  }, [news, ready, refresh, unread]);
  /** Notices whose group is unfolded. By notice, as a group changes its place and its key when something new comes into it. */
  const [unfolded, setUnfolded] = useState<ReadonlySet<string>>(new Set());
  const unfold = (g: NoticeGroup, open: boolean) => setUnfolded((was) => {
    const next = new Set(was);
    for (const n of g.notices) if (open) next.add(n.id); else next.delete(n.id);
    return next;
  });

  /** Marked at once on the page: the list keeps its places until it is loaded again. */
  const mark = (ids: string[]) => act.run(async () => {
    if (!ids.length) return;
    let left = unread;
    for (let i = 0; i < ids.length; i += 200) left = await api<number>("/v1/notifications/me/read", { method: "POST", body: { ids: ids.slice(i, i + 200) } });
    setList((was) => was && markRead(was, new Set(ids), now));
    if (left !== null) onMarked(left, (unread ?? 0) - ids.length);
  });
  const markAll = () => act.run(async () => {
    if (!list?.length) return;
    const sent = new Set(list.map((n) => n.id));
    onMarked(await api<number>("/v1/notifications/me/read", { method: "POST", body: { upTo: list[0].id } }), 0);
    setList((was) => was && markRead(was, sent, now));
  });

  if (!list) return load.error ? <ErrorBox error={load.error} onRetry={() => void restart()} /> : <Loading />;
  const groups = groupNotices(list);
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      {(!!unread || newer) && (
        <div className="flex flex-wrap items-center justify-end gap-2">
          {newer && <Button size="sm" variant="outline" disabled={load.pending} onClick={() => void restart()}>Tải thông báo mới</Button>}
          {!!unread && !!list.length && <Button size="sm" variant="ghost" disabled={act.pending} onClick={() => void markAll()}><CheckCheck aria-hidden /> Đánh dấu tất cả đã đọc</Button>}
        </div>
      )}
      <ErrorBox error={act.error} />
      {!list.length && <Empty>{unreadOnly ? "Bạn đã đọc hết thông báo." : "Chưa có thông báo. Cập nhật về việc học của bạn sẽ hiện ở đây."}</Empty>}
      {BUCKETS.map((bucket) => {
        const own = groups.filter((g) => bucketOf(g.notices[0].createdAt, now) === bucket);
        return own.length > 0 && (
          <section key={bucket} className="grid grid-cols-[minmax(0,1fr)] gap-2">
            <h2 className="text-sm font-semibold text-muted-foreground">{bucket}</h2>
            <ul className="divide-y overflow-hidden rounded-xl border bg-card">
              {own.map((g) => <Group key={g.key} group={g} open={g.notices.some((n) => unfolded.has(n.id))} onOpen={(open) => unfold(g, open)} clock={bucket === "Hôm nay" || bucket === "Hôm qua"} role={role} now={now} live={live} name={name} busy={act.pending} onRead={(ids) => void mark(ids)} />)}
            </ul>
          </section>
        );
      })}
      {load.error && <ErrorBox error={load.error} />}
      {more && <Button variant="outline" className="justify-self-center" disabled={load.pending} onClick={() => void run(next)}>{load.pending ? "Đang tải…" : "Xem thông báo cũ hơn"}</Button>}
    </div>
  );
}

type GroupProps = { group: NoticeGroup; open: boolean; onOpen: (open: boolean) => void; /** The heading already names the day. */ clock: boolean; role: Role; now: number; live: Live | null; name: ListProps["name"]; busy: boolean; onRead: (ids: string[]) => void };

/** The newest notice about one thing, with the older ones folded under it. Unfolding reads nothing; opening a notice reads that one. */
function Group({ group, open, onOpen, clock, role, now, live, name, busy, onRead }: GroupProps) {
  const id = useId();
  const [top, ...older] = group.notices;
  const unread = group.notices.filter((n) => !n.readAt).map((n) => n.id);
  const olderUnread = older.filter((n) => !n.readAt).length;
  const link = linkOf(top, role, now, live);
  const Icon = iconOf(top);
  const when = clock ? fmtClock(top.createdAt) : fmtDateTime(top.createdAt);
  const text = (n: Notice) => readable(withNames(n, name));
  return (
    <li className={cn("grid gap-2 px-4 py-3", !top.readAt && "bg-accent/40")}>
      <div className="flex gap-3">
        <span className="flex size-9 shrink-0 items-center justify-center rounded-lg bg-muted text-heading"><Icon className="size-4.5" aria-hidden /></span>
        <div className="grid min-w-0 flex-1 gap-1">
          <div className="flex items-start gap-2">
            <p className={cn("min-w-0 flex-1 text-sm break-words", top.readAt ? "font-medium" : "font-semibold text-heading")}>
              {!top.readAt && <span className="sr-only">Chưa đọc: </span>}{readable(top.title)}
            </p>
            <time dateTime={top.createdAt} className={cn("shrink-0 text-xs text-muted-foreground tabular-nums", !clock && "max-sm:hidden")}>{when}</time>
            {!top.readAt && <span aria-hidden className="mt-1 size-2 shrink-0 rounded-full bg-primary" />}
          </div>
          {!clock && <time dateTime={top.createdAt} className="text-xs text-muted-foreground tabular-nums sm:hidden">{when}</time>}
          {top.body && <p className="text-sm break-words text-muted-foreground">{text(top)}</p>}
          <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-sm">
            {link && (
              <Link href={link.href} onClick={() => { if (!top.readAt) onRead([top.id]); }} className={link.act ? buttonVariants({ size: "sm" }) : "py-1.5 font-medium text-primary hover:underline"}>{link.label}</Link>
            )}
            {older.length > 0 && (
              <button type="button" aria-expanded={open} aria-controls={id} onClick={() => onOpen(!open)} className="flex items-center gap-1 py-1.5 text-muted-foreground hover:text-foreground">
                {older.length} cập nhật trước đó{olderUnread > 0 && <><span className="sr-only">, {olderUnread} chưa đọc</span><span aria-hidden className="size-2 rounded-full bg-primary" /></>} <ChevronDown aria-hidden className={cn("size-4 transition-transform", open && "rotate-180")} />
              </button>
            )}
            {unread.length > 0 && <button type="button" disabled={busy} onClick={() => onRead(unread)} className="py-1.5 text-muted-foreground hover:text-foreground hover:underline disabled:opacity-50">{unread.length > 1 ? `Đánh dấu đã đọc (${unread.length})` : "Đánh dấu đã đọc"}</button>}
          </div>
        </div>
      </div>
      <ul id={id} hidden={!open} className="ml-4.5 grid gap-3 border-l pl-7.5">
        {open && older.map((n) => (
          <li key={n.id} className="grid gap-0.5 text-sm">
            <p className={cn("break-words", !n.readAt && "font-semibold")}>{!n.readAt && <span className="sr-only">Chưa đọc: </span>}{readable(n.title)}{!n.readAt && <span aria-hidden className="ml-2 inline-block size-2 rounded-full bg-primary" />}</p>
            {n.body && <p className="break-words text-muted-foreground">{text(n)}</p>}
            <p className="flex flex-wrap gap-x-4 text-xs text-muted-foreground">
              <time dateTime={n.createdAt}>{fmtDateTime(n.createdAt)}</time>
              {!n.readAt && <button type="button" disabled={busy} className="hover:text-foreground hover:underline disabled:opacity-50" onClick={() => onRead([n.id])}>Đánh dấu đã đọc</button>}
            </p>
          </li>
        ))}
      </ul>
    </li>
  );
}
