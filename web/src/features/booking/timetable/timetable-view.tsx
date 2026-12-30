"use client";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useEffect, useState, useSyncExternalStore } from "react";
import { ChevronLeft, ChevronRight } from "lucide-react";
import { DatePicker } from "@/components/date-picker";
import { ErrorBox, NativeSelect, PageTitle, Skeleton } from "@/components/common";
import { Button } from "@/components/ui/button";
import { coursesOf, personOf } from "@/features/booking/courses";
import { movedFrom, pendingChangeOf } from "@/features/booking/plan/schedule";
import type { Role } from "@/features/booking/plan/session-state";
import { SessionList } from "@/features/booking/session-list";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { SHIFT_EVENT } from "@/lib/app-time";
import { addDays, dayOf, dayText } from "@/lib/week";
import type { PlanCard, Session, SessionMove, Slot, SlotChange } from "@/types/api";
import { DayList } from "./day-list";
import { daysOfWeek, fitsFilter, openOn, weekTitle, type TimetableFilter } from "./layout";
import type { About } from "./session-block";
import { SessionPanel } from "./session-panel";
import { WeekGrid } from "./week-grid";

type View = "tuan" | "ngay" | "danh-sach";
const VIEWS: [View, string][] = [["tuan", "Tuần"], ["ngay", "Ngày"], ["danh-sach", "Danh sách"]];
const STATES: [TimetableFilter["status"], string][] = [
  ["", "Mọi trạng thái"], ["hien-hanh", "Ẩn buổi đã hủy"], ["sap-hoc", "Sắp học"], ["cho-xu-ly", "Đang chờ xử lý"], ["da-hoc", "Đã học"], ["da-huy", "Đã hủy hoặc vắng"],
];
const NO_FILTER: TimetableFilter = { course: "", subject: "", status: "" };
const DATE = /^\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\d|3[01])$/;

const WIDE = "(min-width: 1024px)";
const useWide = () => useSyncExternalStore((tick) => { const m = matchMedia(WIDE); m.addEventListener("change", tick); return () => m.removeEventListener("change", tick); }, () => matchMedia(WIDE).matches, () => true);

/** /learner/schedule, /tutor/schedule. ?xem=tuan|ngay|danh-sach, a week from 1024px and a day below it; ?ngay= the date to show, else today. */
export function TimetableView({ role }: { role: Role }) {
  const params = useSearchParams();
  const wide = useWide();
  const now = useNow();
  const today = dayOf(new Date(now).toISOString());
  const wanted = params.get("xem");
  const view = VIEWS.find(([v]) => v === wanted)?.[0] ?? (wide ? "tuan" : "ngay");
  const asked = params.get("ngay");
  const day = asked && DATE.test(asked) ? asked : today;
  const [filter, setFilter] = useState(NO_FILTER);
  const plans = useLoad<PlanCard[]>("/v1/bookings/plans/me");
  const { subject, subjectLevel } = useCatalog();
  const tutor = role === "TUTOR";

  const go = (to: { xem?: View; ngay?: string | null }) => {
    const next = new URLSearchParams(params);
    if (to.xem) next.set("xem", to.xem);
    if (to.ngay === null) next.delete("ngay"); else if (to.ngay) next.set("ngay", to.ngay);
    window.history.pushState(null, "", `?${next}`);
  };
  const courses = plans.data ? coursesOf(plans.data, now) : [];
  const planOf = (s: Pick<Session, "planId">) => plans.data?.find((p) => p.id === s.planId);
  const aboutOf = (s: Session) => {
    const p = planOf(s);
    return { subject: p ? subjectLevel(p) : "Buổi học", person: p ? personOf(p.partner, role) : "", color: courses.find((c) => c.id === p?.courseId)?.color ?? null };
  };
  const fits = (s: Session) => fitsFilter(s, planOf(s), filter);
  const subjects = [...new Set(plans.data?.filter((p) => p.courseId !== null).map((p) => p.subjectCode))];
  const filtered = !!(filter.course || filter.subject || filter.status);

  return (
    <>
      <PageTitle title="Thời khóa biểu" description="Giờ Việt Nam." />
      <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
        <div className="flex flex-wrap items-center gap-2">
          <div role="group" aria-label="Kiểu xem" className="flex gap-1 rounded-lg border bg-white p-1">
            {VIEWS.map(([v, label]) => <Button key={v} size="sm" variant={view === v ? "default" : "ghost"} aria-pressed={view === v} onClick={() => go({ xem: v })}>{label}</Button>)}
          </div>
          <div className="grid w-full grid-cols-2 gap-2 sm:flex sm:w-auto">
            {courses.length > 1 && (
              <NativeSelect aria-label="Khóa học" className="bg-white max-sm:col-span-2 sm:max-w-56" value={filter.course} onChange={(e) => setFilter({ ...filter, course: e.target.value })}>
                <option value="">{tutor ? "Mọi lớp học" : "Mọi khóa học"}</option>
                {courses.map((c) => <option key={c.id} value={c.id}>{subjectLevel(c.current)}, {personOf(c.current.partner, role)}</option>)}
              </NativeSelect>
            )}
            {subjects.length > 1 && (
              <NativeSelect aria-label="Môn" className="bg-white" value={filter.subject} onChange={(e) => setFilter({ ...filter, subject: e.target.value })}>
                <option value="">Mọi môn</option>{subjects.map((code) => <option key={code} value={code}>{subject(code)}</option>)}
              </NativeSelect>
            )}
            <NativeSelect aria-label="Trạng thái" className="bg-white" value={filter.status} onChange={(e) => setFilter({ ...filter, status: e.target.value as TimetableFilter["status"] })}>
              {STATES.map(([v, label]) => <option key={v} value={v}>{label}</option>)}
            </NativeSelect>
          </div>
          {filtered && <Button size="sm" variant="ghost" onClick={() => setFilter(NO_FILTER)}>Xóa bộ lọc</Button>}
        </div>
        {plans.error && <ErrorBox error={plans.error} onRetry={() => void plans.reload()} />}
        {view === "danh-sach" ? <SessionList role={role} fits={fits} nameOf={(s) => { const a = aboutOf(s); return [a.subject, a.person].filter(Boolean).join(", "); }} />
          : <Calendar {...{ role, view, day, today, now, fits, filtered, aboutOf, planOf }} plans={plans.data} onGo={go} onChanged={() => void plans.reload()} />}
      </div>
    </>
  );
}

function Calendar({ role, view, day, today, now, plans, fits, filtered, aboutOf, planOf, onGo, onChanged }: {
  role: Role; view: "tuan" | "ngay"; day: string; today: string; now: number; plans: PlanCard[] | null; fits: (s: Session) => boolean; filtered: boolean;
  aboutOf: (s: Session) => Pick<About, "subject" | "person" | "color">; planOf: (s: Session) => PlanCard | undefined; onGo: (to: { ngay: string | null }) => void; onChanged: () => void;
}) {
  const days = daysOfWeek(day);
  // Only the week on the page, asked for anew every time: a session can have gone to another week meanwhile.
  const { data, error, loading, reload } = useLoad<Session[]>(`/v1/bookings/sessions/me?from=${days[0]}&to=${days[6]}&includeHeld=true`);
  const moves = useLoad<SessionMove[]>("/v1/bookings/sessions/me/moves");
  const changes = useLoad<SlotChange[]>("/v1/bookings/slot-changes/me");
  const [showOpen, setShowOpen] = useState(false);
  const open = useLoad<Slot[]>(showOpen ? "/v1/bookings/availability/me" : null);
  const [chosen, setChosen] = useState<string | null>(null);

  const reloadMoves = moves.reload;
  const reloadChanges = changes.reload;
  // The other side can have moved a session, or the demo clock was turned.
  useEffect(() => {
    const again = () => { if (document.visibilityState === "visible") { void reload(); void reloadMoves(); void reloadChanges(); } };
    document.addEventListener("visibilitychange", again);
    window.addEventListener(SHIFT_EVENT, again);
    return () => { document.removeEventListener("visibilitychange", again); window.removeEventListener(SHIFT_EVENT, again); };
  }, [reload, reloadMoves, reloadChanges]);

  const inWeek = data?.filter((s) => days.includes(dayOf(s.startAt))) ?? []; // the week before stays in data until this one has come
  const shown = inWeek.filter(fits);
  const was = movedFrom(inWeek, moves.data ?? []);
  const about = (s: Session): About => ({ ...aboutOf(s), was: was.get(s.id) ?? null, asked: !!pendingChangeOf(s, changes.data ?? [], now) });
  const session = inWeek.find((s) => s.id === chosen) ?? null;
  const next = plans?.flatMap((p) => p.nextSession ?? []).sort((a, b) => a.startAt.localeCompare(b.startAt))[0];
  const failed = error ?? moves.error ?? changes.error ?? open.error;
  const reloadAll = () => { void reload(); void moves.reload(); void changes.reload(); void open.reload(); };
  const shared = { days, sessions: shown, now, about, onOpen: (s: Session) => setChosen(s.id) };

  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-3" aria-busy={loading}>
      <div className="flex flex-wrap items-center gap-2">
        <div className="flex items-center gap-1">
          <Button size="icon" variant="outline" aria-label="Tuần trước" onClick={() => onGo({ ngay: addDays(day, -7) })}><ChevronLeft aria-hidden /></Button>
          <Button variant="outline" disabled={day === today} onClick={() => onGo({ ngay: null })}>Hôm nay</Button>
          <Button size="icon" variant="outline" aria-label="Tuần sau" onClick={() => onGo({ ngay: addDays(day, 7) })}><ChevronRight aria-hidden /></Button>
        </div>
        <p aria-live="polite" className="font-semibold text-heading tabular-nums">{weekTitle(day)}</p>
        <div className="w-36 max-sm:hidden"><DatePicker quiet id="timetable-day" label="Đi tới ngày" value={day} min="2020-01-01" onChange={(ngay) => onGo({ ngay })} /></div>
        {role === "TUTOR" && view === "tuan" && (
          <label className="ml-auto flex min-h-9 items-center gap-2 text-sm">
            <input type="checkbox" className="size-4 accent-primary" checked={showOpen} onChange={(e) => setShowOpen(e.target.checked)} /> Hiện lịch rảnh
          </label>
        )}
      </div>
      {showOpen && view === "tuan" && <p className="text-sm text-muted-foreground">Ô viền xanh nét đứt là giờ bạn mở nhận lớp. <Link href="/tutor/availability" className="font-medium text-primary hover:underline">Sửa lịch rảnh</Link></p>}
      {failed && <ErrorBox error={failed} onRetry={reloadAll} />}
      {!data ? !error && <div role="status"><span className="sr-only">Đang tải thời khóa biểu…</span><Skeleton className="h-96" /></div> : (
        <>
          {!loading && !shown.length && (
            <p className="flex flex-wrap items-center gap-x-3 gap-y-1 rounded-lg bg-muted px-4 py-3 text-sm">
              {inWeek.length && filtered ? "Tuần này không có buổi nào khớp bộ lọc." : "Tuần này không có buổi nào."}
              {next && !days.includes(dayOf(next.startAt)) && <button type="button" className="font-medium text-primary hover:underline" onClick={() => onGo({ ngay: dayOf(next.startAt) })}>Đi tới buổi gần nhất, {dayText(next.startAt)}</button>}
            </p>
          )}
          {view === "tuan" ? <WeekGrid {...shared} open={showOpen && open.data ? (date) => openOn(open.data!, date) : undefined} />
            : <DayList {...shared} day={day} onDay={(ngay) => onGo({ ngay })} />}
        </>
      )}
      <SessionPanel session={session} plan={session ? planOf(session) : undefined} about={session && about(session)} role={role} now={now} moves={moves.data ?? []} changes={changes.data ?? []}
        onChange={() => { reloadAll(); onChanged(); }} onClose={() => setChosen(null)} />
    </div>
  );
}
