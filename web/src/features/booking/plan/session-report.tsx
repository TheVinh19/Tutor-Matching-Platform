"use client";
import { useState } from "react";
import { ErrorBox, NativeSelect, ReasonAction, ReasonForm, StatusBadge, useAction } from "@/components/common";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { PARTY_LABEL, PROMISE_STATUS } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtClock, fmtDateTime } from "@/lib/api";
import { appNow } from "@/lib/app-time";
import { dayOf, dayText, SESSION } from "@/lib/week";
import type { MinutePromise, PlanDetail, LessonDraft, Session, SessionReport, SessionReports } from "@/types/api";
import { notesNeeded, reportTimes } from "./report-rules";
import type { Role } from "./session-state";

/**
 * What was taught and when (P04). Pressed at the end of a lesson, handed in later, or corrected while the learner has not accepted it.
 * early: the lesson ends before its planned time, so who wanted that is asked too. last: the version being corrected.
 */
export function ReportForm({ session: s, last, early, submit, onSubmit, onLater, onClose }: {
  session: Session; last?: SessionReport; early?: boolean; submit: string; onSubmit: (report: LessonDraft, earlyEndBy: Role) => Promise<unknown>; onLater?: () => Promise<unknown>; /** Left out where the form is always there. */ onClose?: () => void;
}) {
  const [first] = useState(() => reportTimes(s, last, appNow()));
  const [content, setContent] = useState(last?.content ?? "");
  const [from, setFrom] = useState(first.from);
  const [to, setTo] = useState(first.to);
  const [by, setBy] = useState<Role>("LEARNER");
  const [breaks, setBreaks] = useState(String(last?.breakMinutes ?? 0));
  const [lengthNote, setLengthNote] = useState(last?.lengthNote ?? s.earlyEndNote ?? "");
  const [timeNote, setTimeNote] = useState(last?.timeNote ?? "");
  const [editReason, setEditReason] = useState("");
  const { pending, error, run } = useAction();
  const iso = (time: string) => `${dayOf(s.startAt)}T${time || "00:00"}:00+07:00`;
  const need = notesNeeded({ ...s, completedAt: s.completedAt ?? new Date(appNow()).toISOString() }, iso(from), iso(to), Number(breaks));
  const short = need.minutes < SESSION;
  const send = async () => {
    if (await run(() => onSubmit({
      content: content.trim(), actualStart: iso(from), actualEnd: iso(to), breakMinutes: Number(breaks), lengthNote: short ? lengthNote.trim() || null : null,
      timeNote: need.time ? timeNote.trim() || null : null, editReason: last ? editReason.trim() : null,
    }, by))) onClose?.();
  };
  return (
    <form className="grid gap-3" onSubmit={(e) => { e.preventDefault(); void send(); }}>
      {early && (
        <div className="grid gap-2">
          <span className="text-sm font-medium">Ai muốn nghỉ sớm?</span>
          <div className="flex gap-2" role="group" aria-label="Ai muốn nghỉ sớm">
            {(["LEARNER", "TUTOR"] as const).map((p) => (
              <Button key={p} type="button" size="sm" variant={by === p ? "default" : "outline"} aria-pressed={by === p} onClick={() => setBy(p)}>{PARTY_LABEL[p]}</Button>
            ))}
          </div>
        </div>
      )}
      <label className="grid gap-1.5 text-sm font-medium">Nội dung đã dạy
        <Textarea required maxLength={2000} placeholder="VD: ôn phương trình bậc hai, chữa bài 3 và 4" value={content} onChange={(e) => setContent(e.target.value)} />
      </label>
      <div className="grid grid-cols-2 gap-3">
        <label className="grid gap-1.5 text-sm font-medium">Bắt đầu dạy lúc<Input type="time" required value={from} onChange={(e) => setFrom(e.target.value)} /></label>
        <label className="grid gap-1.5 text-sm font-medium">Dạy xong lúc<Input type="time" required value={to} onChange={(e) => setTo(e.target.value)} /></label>
      </div>
      <label className="grid gap-1.5 text-sm font-medium">Gián đoạn (phút)
        <Input type="number" className="w-28" required min={0} max={240} value={breaks} onChange={(e) => setBreaks(e.target.value)} />
        <span className="font-normal text-muted-foreground">Mất mạng, nghỉ giữa giờ. Không có thì để 0.</span>
      </label>
      <p className={need.minutes < 1 ? "text-sm text-destructive" : "text-sm text-muted-foreground"} role="status">
        {need.minutes < 1 ? "Giờ dạy xong phải sau giờ bắt đầu, và thời gian gián đoạn phải ngắn hơn buổi học." : `Thực học ${need.minutes} phút${short ? `, thiếu ${SESSION - need.minutes} phút so với ${SESSION} phút` : ""}.`}
      </p>
      {(early || short && need.minutes > 0) && (
        <label className="grid gap-1.5 text-sm font-medium">{early ? "Lý do nghỉ sớm" : "Lý do buổi ngắn hơn"}
          <Textarea required maxLength={500} placeholder="Lý do, hoặc hai bên đã thỏa thuận thế nào" value={lengthNote} onChange={(e) => setLengthNote(e.target.value)} />
        </label>
      )}
      {need.time && need.minutes > 0 && (
        <label className="grid gap-1.5 text-sm font-medium">Vì sao giờ dạy lệch với giờ hệ thống ghi?
          <Textarea required maxLength={500} placeholder={`Hệ thống ghi ${s.startedAt ? fmtClock(s.startedAt) : "chưa có"} – ${fmtClock(s.completedAt ?? new Date(appNow()).toISOString())}. VD: quên bấm kết thúc`} value={timeNote} onChange={(e) => setTimeNote(e.target.value)} />
        </label>
      )}
      {last && (
        <label className="grid gap-1.5 text-sm font-medium">Lý do sửa
          <Textarea required maxLength={500} placeholder="Học viên xem được lý do này" value={editReason} onChange={(e) => setEditReason(e.target.value)} />
        </label>
      )}
      {last && <p className="text-sm text-muted-foreground">Sửa giờ dạy thì học viên được báo lại và có đủ 24 giờ mới để trả lời.</p>}
      <ErrorBox error={error} />
      <div className="flex flex-wrap gap-2">
        <Button size="sm" type="submit" disabled={pending || need.minutes < 1}>{pending ? "Đang gửi…" : submit}</Button>
        {onLater && <Button size="sm" type="button" variant="outline" disabled={pending} onClick={async () => { if (await run(onLater)) onClose?.(); }}>Kết thúc, nộp báo cáo sau</Button>}
        {onClose && <Button size="sm" type="button" variant="ghost" onClick={onClose}>Hủy</Button>}
      </div>
      {onLater && <p className="text-sm text-muted-foreground">Chưa có báo cáo thì buổi không được tự nghiệm thu và tiền chưa trả cho bạn.</p>}
    </form>
  );
}

/** The report of one session for its two people: versions, minutes still missing, and what they agreed about them (P08). */
export function ReportBox({ session: s, role, onChange }: { session: Session; role: Role; onChange: () => void }) {
  const loaded = useLoad<SessionReports>(`/v1/bookings/sessions/${s.id}/report`);
  return <ReportView session={s} role={role} loaded={loaded} onChange={onChange} />;
}

/** The same for a page that loads the report itself. */
export function ReportView({ session: s, role, loaded: { data, error, reload }, onChange }: {
  session: Session; role: Role; loaded: Pick<ReturnType<typeof useLoad<SessionReports>>, "data" | "error" | "reload">; onChange: () => void;
}) {
  const [writing, setWriting] = useState(false);
  if (error && !data) return <ErrorBox error={error} onRetry={reload} />;
  if (!data) return <p role="status" className="text-sm text-muted-foreground">Đang tải báo cáo…</p>;
  const done = async () => { await reload(); onChange(); };
  const last = data.reports[0];
  const mayWrite = role === "TUTOR" && s.status === "COMPLETED_PENDING_CONFIRM";
  if (mayWrite && (writing || !last)) {
    return <ReportForm session={s} last={last} submit={last ? "Lưu bản sửa" : "Nộp báo cáo"} onClose={() => setWriting(false)}
      onSubmit={async (report) => { await api(`/v1/bookings/sessions/${s.id}/report`, { method: "PUT", body: report }); await done(); }} />;
  }
  const waiting = data.promises.some((p) => p.fromSession === s.id && ["PROPOSED", "AGREED"].includes(p.status));
  return (
    <div className="grid gap-4 text-sm">
      {last ? <Version report={last} /> : <p className="text-muted-foreground">Gia sư chưa nộp báo cáo.</p>}
      {mayWrite && <Button size="sm" variant="outline" className="w-fit" onClick={() => setWriting(true)}>Sửa báo cáo</Button>}
      {data.reports.length > 1 && (
        <details>
          <summary className="cursor-pointer text-primary">Các bản trước ({data.reports.length - 1})</summary>
          <ul className="mt-2 grid gap-3 border-l pl-3">{data.reports.slice(1).map((r) => <li key={r.version}><Version report={r} /></li>)}</ul>
        </details>
      )}
      {data.promises.length > 0 && (
        <section className="grid gap-2">
          <h3 className="font-medium">Bù phút</h3>
          <ul className="grid gap-2">{data.promises.map((p) => <PromiseRow key={p.id} promise={p} role={role} onDone={done} />)}</ul>
        </section>
      )}
      {data.missing > 0 && s.status !== "PARTIAL_REFUND" && (
        <section className="grid gap-2 rounded-md bg-muted p-3">
          <p>Còn thiếu <span className="font-medium">{data.missing} phút</span> chưa được bù.</p>
          {role === "TUTOR" && ["COMPLETED_PENDING_CONFIRM", "CONFIRMED", "DISPUTED"].includes(s.status) && <Propose session={s} missing={data.missing} again={waiting} onDone={done} />}
          {role === "LEARNER" && data.mayAsk && (
            <>
              <p className="text-muted-foreground">Không được bù đủ thì gửi Lumi kiểm tra. Tiền của buổi được giữ tới khi có kết luận.</p>
              <ReasonAction label="Yêu cầu kiểm tra" placeholder="Hai bên đã hẹn bù thế nào, bạn còn thiếu bao nhiêu?"
                onSubmit={async (reason) => { await api(`/v1/bookings/sessions/${s.id}/length-check`, { method: "POST", body: { reason } }); await done(); }} />
            </>
          )}
        </section>
      )}
    </div>
  );
}

function Version({ report: r }: { report: SessionReport }) {
  return (
    <dl className="grid gap-x-4 gap-y-1 sm:grid-cols-[120px_minmax(0,1fr)] [&_dd]:break-words [&_dd]:whitespace-pre-line [&_dt]:text-muted-foreground">
      <dt>Nội dung</dt><dd>{r.content}</dd>
      <dt>Giờ dạy</dt><dd className="tabular-nums">{fmtClock(r.actualStart)} – {fmtClock(r.actualEnd)} ({r.minutes} phút{r.breakMinutes > 0 && `, đã trừ ${r.breakMinutes} phút gián đoạn`})</dd>
      {r.lengthNote && <><dt>Vì sao ngắn hơn</dt><dd>{r.lengthNote}</dd></>}
      {r.timeNote && <><dt>Vì sao lệch giờ</dt><dd>{r.timeNote}</dd></>}
      {r.editReason && <><dt>Lý do sửa</dt><dd>{r.editReason}</dd></>}
      <dt>Nộp lúc</dt><dd>{fmtDateTime(r.createdAt)}</dd>
    </dl>
  );
}

function PromiseRow({ promise: p, role, onDone }: { promise: MinutePromise; role: Role; onDone: () => Promise<void> }) {
  const { pending, error, run } = useAction();
  const [minutes, setMinutes] = useState(String(p.minutes));
  const [declining, setDeclining] = useState(false);
  const post = (action: string, body: unknown) => run(async () => { await api(`/v1/bookings/promises/${p.id}/${action}`, { method: "POST", body }); await onDone(); });
  return (
    <li className="grid gap-2 rounded-md border p-3">
      <p className="flex flex-wrap items-center gap-2">
        <span>Bù {p.doneMinutes ?? p.minutes} phút của buổi {dayText(p.fromStart)} vào buổi {dayText(p.toStart)}, {fmtClock(p.toStart)}</span>
        <StatusBadge value={PROMISE_STATUS[p.status]} />
      </p>
      {p.note && <p className="text-muted-foreground">{p.note}</p>}
      {p.answerNote && <p className="text-muted-foreground">Học viên: {p.answerNote}</p>}
      {role === "LEARNER" && p.status === "PROPOSED" && (declining
        ? <ReasonForm placeholder="Vì sao bạn không đồng ý?" submit="Không đồng ý" onClose={() => setDeclining(false)}
          onSubmit={async (note) => { await api(`/v1/bookings/promises/${p.id}/answer`, { method: "POST", body: { accept: false, note } }); await onDone(); }} />
        : (
          <div className="flex flex-wrap gap-2">
            <Button size="sm" disabled={pending} onClick={() => post("answer", { accept: true })}>Đồng ý</Button>
            <Button size="sm" variant="outline" disabled={pending} onClick={() => setDeclining(true)}>Không đồng ý</Button>
          </div>
        ))}
      {role === "LEARNER" && p.status === "AGREED" && Date.parse(p.toStart) < appNow() && (
        <form className="flex flex-wrap items-end gap-2" onSubmit={(e) => { e.preventDefault(); void post("done", { minutes: Number(minutes) }); }}>
          <label className="grid gap-1.5 font-medium">Số phút đã được bù
            <Input type="number" className="w-28" required min={1} max={p.minutes} value={minutes} onChange={(e) => setMinutes(e.target.value)} />
          </label>
          <Button size="sm" type="submit" disabled={pending}>Xác nhận đã được bù</Button>
        </form>
      )}
      <ErrorBox error={error} />
    </li>
  );
}

function Propose({ session: s, missing, again, onDone }: { session: Session; missing: number; again: boolean; onDone: () => Promise<void> }) {
  const { data, error: failed } = useLoad<PlanDetail>(`/v1/bookings/plans/${s.planId}`);
  const [to, setTo] = useState("");
  const [minutes, setMinutes] = useState(String(missing));
  const [note, setNote] = useState("");
  const { pending, error, run } = useAction();
  if (failed) return <ErrorBox error={failed} />;
  const later = (data?.sessions ?? []).filter((x) => Date.parse(x.startAt) > Date.parse(s.startAt) && ["SCHEDULED", "IN_PROGRESS"].includes(x.status))
    .sort((a, b) => Date.parse(a.startAt) - Date.parse(b.startAt));
  if (!data) return null;
  if (!later.length) return <p className="text-muted-foreground">Kỳ học không còn buổi nào sau buổi này để bù.</p>;
  const chosen = to || later[0].id;
  return (
    <form className="grid gap-3" onSubmit={(e) => {
      e.preventDefault();
      void run(async () => { await api(`/v1/bookings/sessions/${s.id}/promises`, { method: "POST", body: { toSession: chosen, minutes: Number(minutes), note: note.trim() || null } }); setNote(""); await onDone(); });
    }}>
      <div className="grid gap-3 sm:grid-cols-[minmax(0,1fr)_auto]">
        <label className="grid gap-1.5 font-medium">Dạy bù vào buổi
          <NativeSelect value={chosen} onChange={(e) => setTo(e.target.value)}>
            {later.map((x) => <option key={x.id} value={x.id}>{dayText(x.startAt)}, {fmtClock(x.startAt)}</option>)}
          </NativeSelect>
        </label>
        <label className="grid gap-1.5 font-medium">Số phút
          <Input type="number" className="w-24" required min={1} max={missing} value={minutes} onChange={(e) => setMinutes(e.target.value)} />
        </label>
      </div>
      <Input aria-label="Ghi chú cho học viên" maxLength={500} placeholder="Ghi chú cho học viên (tùy chọn)" value={note} onChange={(e) => setNote(e.target.value)} />
      <ErrorBox error={error} />
      <Button size="sm" type="submit" variant="outline" className="w-fit bg-card" disabled={pending}>{again ? "Gửi lời hẹn khác" : "Hẹn dạy bù"}</Button>
      {again && <p className="text-muted-foreground">Lời hẹn mới thay lời hẹn đang có.</p>}
    </form>
  );
}
