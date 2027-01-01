"use client";
import Link from "next/link";
import { useEffect, useEffectEvent, useState } from "react";
import { Check, CircleDashed, LifeBuoy, TriangleAlert } from "lucide-react";
import { ErrorBox, NativeSelect, Skeleton, StatusBadge, useAction } from "@/components/common";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { CHANNEL_LABEL, CLOSED_PLAN, MODE_LABEL, PARTY_LABEL, SESSION_STATUS, STARTED_PLAN } from "@/config/labels";
import { Gradebook } from "@/features/assessment/gradebook";
import { personOf } from "@/features/booking/courses";
import { ClassHomework } from "@/features/coursework/homework/homework-lists";
import { LearnerLessonCard } from "@/features/coursework/lessons/learner-lesson";
import { LessonPlanCard } from "@/features/coursework/lessons/session-lesson";
import { ClassMaterials } from "@/features/coursework/materials/class-materials";
import { ContactNotes } from "@/features/disputes/case-box";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { useOnReturn } from "@/hooks/use-on-return";
import { api, fmtClock } from "@/lib/api";
import { dayOf, dayText, longDayText } from "@/lib/week";
import type { AttendanceMark, Channel, PlanPage, Session, SessionContact, SessionReports, SessionRoom } from "@/types/api";
import { ContactCard } from "./plan-info";
import { TodoDeadline } from "./plan-overview";
import { MeetLink, SessionActions, SessionInfo, sessionPath } from "./session-actions";
import { checklist, markOf, mayMark, mayNote, phaseOf, worthAsking } from "./session-phase";
import { ReportForm, ReportView } from "./session-report";
import { nextSession, todoOf, type Role } from "./session-state";

/** /learner/sessions/{id}, /tutor/sessions/{id}: one lesson from an hour before it until it is settled. Notices and emails lead here. */
export function LessonPage({ id, role }: { id: string; role: Role }) {
  const room = useLoad<SessionRoom>(`/v1/bookings/sessions/${id}/attendance`);
  const plan = useLoad<PlanPage>(room.data && `/v1/bookings/plans/${room.data.session.planId}`);
  const taught = room.data && room.data.session.reportedMinutes !== null || room.data?.session.status === "COMPLETED_PENDING_CONFIRM";
  const report = useLoad<SessionReports>(taught ? `/v1/bookings/sessions/${id}/report` : null);
  const now = useNow();
  const reload = async () => { await Promise.all([room.reload(), plan.reload(), report.reload()]); };
  // useNow moves every half minute: often enough to see the other side arrive.
  const ask = useEffectEvent(() => {
    if (document.visibilityState === "visible" && room.data && worthAsking(room.data.session, now)) { void room.reload(); void report.reload(); }
  });
  useEffect(() => ask(), [now]);
  useOnReturn(() => void reload());

  if (!room.data) {
    return room.error ? <><h1 className="sr-only">Buổi học</h1><ErrorBox error={room.error} onRetry={() => void room.reload()} /></>
      : <div role="status" className="grid gap-6"><h1 className="sr-only">Buổi học</h1><span className="sr-only">Đang tải buổi học…</span><Skeleton className="h-20" /><Skeleton className="h-64" /></div>;
  }
  return <Lesson room={room.data} plan={plan.data} report={report} role={role} now={now} failed={room.error ?? plan.error} reload={reload} />;
}

/** Whether a value is no longer the one this person has seen, and a way to say they have. */
function useChanged<T>(value: T): [boolean, () => void] {
  const [seen, setSeen] = useState(value);
  return [seen !== value, () => setSeen(value)];
}

function Lesson({ room: { session: s, marks, contacts }, plan, report, role, now, failed, reload }: {
  room: SessionRoom; plan: PlanPage | null; report: ReturnType<typeof useLoad<SessionReports>>; role: Role; now: number; failed: Error | null; reload: () => Promise<void>;
}) {
  const { subjectLevel } = useCatalog();
  const [newLink, linkSeen] = useChanged(s.meetLink);
  const [newTime, timeSeen] = useChanged(s.startAt);
  const base = role === "TUTOR" ? "/tutor" : "/learner";
  const { phase, title, hint, lateReport } = phaseOf(s, marks, role, now);
  const active = ["SCHEDULED", "IN_PROGRESS"].includes(s.status) && now < Date.parse(s.endAt);
  const linkless = active && s.mode === "ONLINE" && !s.meetLink;
  const next = plan && nextSession(plan.sessions.filter((x) => x.id !== s.id && x.startAt > s.startAt), now);
  const todo = ["SCHEDULED", "IN_PROGRESS"].includes(s.status) ? null : todoOf(s, role, now); // before that the title and the hint say it all
  const changed = () => void reload();
  const changes = plan?.pendingSlotChange ? [plan.pendingSlotChange] : [];

  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
      <div>
        <p className="flex flex-wrap gap-x-4 text-sm text-muted-foreground">
          <Link href={`${base}/plans/${s.planId}?session=${s.id}`} className="max-md:tap hover:text-primary">← {role === "TUTOR" ? "Về lớp học" : "Về khóa học"}</Link>
          <Link href={`${base}/schedule?xem=ngay&ngay=${dayOf(s.startAt)}&buoi=${s.id}`} className="max-md:tap hover:text-primary">Xem trong lịch</Link>
        </p>
        <div className="mt-2 flex flex-wrap items-center gap-x-3 gap-y-1">
          <h1 className="text-2xl font-bold tracking-tight text-heading wrap-anywhere">{plan ? `Buổi ${subjectLevel(plan.plan)}` : "Buổi học"}</h1>
          <StatusBadge value={SESSION_STATUS[s.status]} />
        </div>
        <p className="mt-1 font-medium">{longDayText(s.startAt)}, <span className="tabular-nums">{fmtClock(s.startAt)} – {fmtClock(s.endAt)}</span> · {MODE_LABEL[s.mode]}</p>
        {plan?.partner && <p className="text-sm text-muted-foreground wrap-anywhere">{role === "TUTOR" ? "Học sinh" : "Gia sư"}: {personOf(plan.partner, role)}</p>}
      </div>
      {failed && <ErrorBox error={failed} onRetry={changed} />}
      <div aria-live="polite" className="grid gap-3 empty:hidden">
        {newTime && <Notice onSeen={timeSeen}>Buổi học vừa đổi sang {longDayText(s.startAt)}, {fmtClock(s.startAt)}. Báo sẵn sàng và có mặt của giờ cũ không còn tính.</Notice>}
        {newLink && role === "LEARNER" && active && <Notice onSeen={linkSeen}>{s.meetLink ? "Gia sư vừa đổi link học. Nút “Vào lớp học” đã dùng link mới." : "Gia sư vừa xóa link học."}</Notice>}
      </div>
      <div className="grid grid-cols-[minmax(0,1fr)] gap-6 lg:grid-cols-[minmax(0,1fr)_320px]">
        <div className="grid grid-cols-[minmax(0,1fr)] content-start gap-6">
          <Card className="ring-primary/40">
            <CardHeader><CardTitle><h2>{title}</h2></CardTitle></CardHeader>
            <CardContent className="grid gap-4">
              <div className="grid gap-1 text-sm"><p>{hint}</p>{todo && <TodoDeadline session={s} todo={todo} />}</div>
              {linkless && (role === "TUTOR" ? (
                <div className="grid gap-2 rounded-lg bg-warning-soft p-3">
                  <p className="text-sm font-medium text-warning">Chưa có link học. Học sinh chưa vào lớp được.</p>
                  <MeetLink session={s} onDone={changed} />
                </div>
              ) : (
                <div className="grid justify-items-start gap-2 rounded-lg bg-warning-soft p-3 text-sm text-warning">
                  <p className="font-medium">Gia sư chưa thêm link học. Hãy gọi cho gia sư, hoặc nhờ Lumi giúp.</p>
                  <Link href={`${base}/support?plan=${s.planId}&session=${s.id}`} className={buttonVariants({ size: "sm", variant: "outline" })}><LifeBuoy aria-hidden /> Liên hệ hỗ trợ</Link>
                </div>
              ))}
              {phase === "BEFORE" && <ul className="list-disc pl-5 text-sm text-muted-foreground">{checklist(s, role).map((x) => <li key={x}>{x}</li>)}</ul>}
              <SessionActions page session={s} role={role} now={now} moves={plan?.moves} changes={changes} onChange={changed} reportVersion={report.data ? report.data.reports[0]?.version ?? 0 : undefined} />
            </CardContent>
          </Card>
          {lateReport && (
            <Card>
              <CardHeader><CardTitle><h2>Nộp báo cáo muộn</h2></CardTitle></CardHeader>
              <CardContent>
                <ReportForm session={s} submit="Nộp báo cáo muộn" onSubmit={async (draft) => { await api(`/v1/bookings/sessions/${s.id}/complete`, { method: "POST", body: { report: draft } }); await reload(); }} />
              </CardContent>
            </Card>
          )}
          {role === "TUTOR" ? <LessonPlanCard sessionId={s.id} planId={s.planId} /> : <LearnerLessonCard sessionId={s.id} />}
          {plan && (
            <Card>
              <CardHeader><CardTitle><h2>Tài liệu của buổi</h2></CardTitle></CardHeader>
              <CardContent><ClassMaterials planId={s.planId} sessionId={s.id} role={role} name={plan.partner ? personOf(plan.partner, role) : "Lớp"} closed={CLOSED_PLAN.includes(plan.plan.status)} /></CardContent>
            </Card>
          )}
          {plan && (
            <Card>
              <CardHeader><CardTitle><h2>Bài tập của buổi</h2></CardTitle></CardHeader>
              <CardContent><ClassHomework planId={s.planId} sessionId={s.id} role={role} closed={CLOSED_PLAN.includes(plan.plan.status)} /></CardContent>
            </Card>
          )}
          {(active || marks.length > 0) && <Presence session={s} marks={marks} role={role} now={now} onChange={reload} />}
          {(report.data || report.error) && (
            <Card>
              <CardHeader><CardTitle><h2>Báo cáo buổi học</h2></CardTitle></CardHeader>
              <CardContent><ReportView session={s} role={role} loaded={report} onChange={changed} /></CardContent>
            </Card>
          )}
          {(mayNote(s, now) || contacts.length > 0) && <Contacts session={s} contacts={contacts} now={now} onChange={reload} />}
          {phase === "AFTER" && (
            <Card>
              <CardHeader><CardTitle><h2>Bài kiểm tra và tiến bộ</h2></CardTitle></CardHeader>
              <CardContent><Gradebook planId={s.planId} base={base} /></CardContent>
            </Card>
          )}
        </div>
        <div className="grid grid-cols-[minmax(0,1fr)] content-start gap-4">
          <Card>
            <CardHeader><CardTitle><h2>Chi tiết</h2></CardTitle></CardHeader>
            <CardContent className="grid gap-3"><SessionInfo session={s} role={role} now={now} moves={plan?.moves ?? []} changes={changes} narrow /></CardContent>
          </Card>
          {plan && STARTED_PLAN.includes(plan.plan.status) && <ContactCard planId={s.planId} role={role} />}
          {next && (
            <Card>
              <CardHeader><CardTitle><h2>Buổi tiếp theo</h2></CardTitle></CardHeader>
              <CardContent className="text-sm">
                <Link href={sessionPath(next.id, role)} className="max-md:tap font-medium text-primary hover:underline">{dayText(next.startAt)}, {fmtClock(next.startAt)} – {fmtClock(next.endAt)}</Link>
              </CardContent>
            </Card>
          )}
        </div>
      </div>
    </div>
  );
}

function Notice({ children, onSeen }: { children: React.ReactNode; onSeen: () => void }) {
  return (
    <div className="flex flex-wrap items-center gap-3 rounded-xl bg-warning-soft px-4 py-3 text-sm font-medium text-warning">
      <TriangleAlert className="size-4 shrink-0" aria-hidden /><p className="min-w-0 flex-1 basis-52">{children}</p>
      <Button size="sm" variant="outline" onClick={onSeen}>Đã xem</Button>
    </div>
  );
}

const SAID = { READY: "Sẵn sàng", PRESENT: "Có mặt" } as const;

/** What each side says for itself. The server writes the time; nobody can say it for the other. */
function Presence({ session: s, marks, role, now, onChange }: { session: Session; marks: AttendanceMark[]; role: Role; now: number; onChange: () => Promise<void> }) {
  const { pending, error, run } = useAction();
  const open = mayMark(s, now).filter((kind) => !markOf(marks, role, kind));
  // Once present, nobody needs to hear that they are ready.
  const offered = markOf(marks, role, "PRESENT") ? [] : open;
  return (
    <Card>
      <CardHeader><CardTitle><h2>Điểm danh</h2></CardTitle></CardHeader>
      <CardContent className="grid gap-4 text-sm">
        <div className="grid gap-3 sm:grid-cols-2">
          {([role, role === "TUTOR" ? "LEARNER" : "TUTOR"] as const).map((party) => {
            const child = marks.find((m) => m.party === party && m.onBehalfOf)?.onBehalfOf;
            return (
              <section key={party} className="grid content-start gap-1.5 rounded-lg border p-3">
                <h3 className="font-medium">{party === role ? "Bạn" : PARTY_LABEL[party]}</h3>
                {(["READY", "PRESENT"] as const).map((kind) => {
                  const m = markOf(marks, party, kind);
                  return (
                    <p key={kind} className={m ? "flex items-center gap-2 text-success" : "flex items-center gap-2 text-muted-foreground"}>
                      {m ? <Check className="size-4 shrink-0" aria-hidden /> : <CircleDashed className="size-4 shrink-0" aria-hidden />}
                      {m ? `${SAID[kind]} lúc ${fmtClock(m.at)}` : `Chưa báo ${SAID[kind].toLowerCase()}`}
                    </p>
                  );
                })}
                {child && <p className="text-muted-foreground wrap-anywhere">Phụ huynh báo cho {child}</p>}
              </section>
            );
          })}
        </div>
        {offered.length > 0 && (
          <div className="flex flex-wrap gap-2">
            {offered.map((kind) => (
              <Button key={kind} disabled={pending} variant={kind === "PRESENT" || offered.length === 1 ? "default" : "outline"}
                onClick={() => void run(async () => {
                  try { await api(`/v1/bookings/sessions/${s.id}/attendance`, { method: "POST", body: { kind, startAt: s.startAt } }); } finally { await onChange(); }
                })}>
                {kind === "READY" ? "Tôi sẵn sàng" : "Tôi đã có mặt"}
              </Button>
            ))}
          </div>
        )}
        <ErrorBox error={error} />
        <p className="text-muted-foreground">Chưa báo không có nghĩa là vắng. Mở link học không tự điểm danh.</p>
      </CardContent>
    </Card>
  );
}

/** Calls and messages to the other side, as proof for later. Not a report of an absence. */
function Contacts({ session: s, contacts, now, onChange }: { session: Session; contacts: SessionContact[]; now: number; onChange: () => Promise<void> }) {
  const [channel, setChannel] = useState<Channel>("PHONE");
  const [note, setNote] = useState("");
  const { pending, error, run } = useAction();
  return (
    <Card>
      <CardHeader><CardTitle><h2>Nhật ký liên hệ</h2></CardTitle></CardHeader>
      <CardContent className="grid gap-4 text-sm">
        {contacts.length > 0 && <ContactNotes contacts={contacts} />}
        {mayNote(s, now) && (
          <form className="grid gap-3" onSubmit={(e) => {
            e.preventDefault();
            void run(async () => { await api(`/v1/bookings/sessions/${s.id}/contacts`, { method: "POST", body: { channel, note: note.trim() || null } }); setNote(""); await onChange(); });
          }}>
            <div className="grid gap-3 sm:grid-cols-[10rem_minmax(0,1fr)]">
              <label className="grid gap-1.5 font-medium">Đã liên hệ qua
                <NativeSelect value={channel} onChange={(e) => setChannel(e.target.value as Channel)}>
                  {(Object.keys(CHANNEL_LABEL) as Channel[]).map((k) => <option key={k} value={k}>{CHANNEL_LABEL[k]}</option>)}
                </NativeSelect>
              </label>
              <label className="grid gap-1.5 font-medium">Kết quả (tùy chọn)
                <Input maxLength={500} placeholder="VD: gọi hai lần không nghe máy" value={note} onChange={(e) => setNote(e.target.value)} />
              </label>
            </div>
            <ErrorBox error={error} />
            <Button size="sm" type="submit" variant="outline" className="w-fit" disabled={pending}>{pending ? "Đang ghi…" : "Ghi lại"}</Button>
            <p className="text-muted-foreground">Ghi lại khi bạn đã gọi hoặc nhắn cho bên kia. Đây không phải là báo vắng. Cả hai bên và Lumi đều đọc được.</p>
          </form>
        )}
      </CardContent>
    </Card>
  );
}
