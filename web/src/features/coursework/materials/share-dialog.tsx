"use client";
import { useState } from "react";
import { Empty, ErrorBox, Field, Loading, NativeSelect, useAction } from "@/components/common";
import { GuardedModal, useUnsaved } from "@/components/edit-dialog";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { coursesOf, learnerTag, type Course } from "@/features/booking/courses";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { api, fmtClock, fmtDate } from "@/lib/api";
import { appNow, fromInputTime, toInputTime } from "@/lib/app-time";
import { dayText } from "@/lib/week";
import type { PlanCard, PlanPage, ReleaseMode, Session, SessionStatus, Share, ShareResult, ShareScope } from "@/types/api";
import { canPreview } from "../files/files";
import { modesFor, OFFSETS, offsetText } from "./release-text";

/** Lessons that will not happen; the server refuses them too. */
const STOPPED: SessionStatus[] = ["CANCELLED", "FORFEITED", "LEARNER_ABSENT", "FAILED_TUTOR", "RELEASED"];

type Item = { id: string; title: string; version: { file: { mime: string } | null } | null };
/** The class it is opened from. sessionId: that lesson and no other. */
export type Target = { planId: string; name: string; sessionId?: string };

export type Opening = { mode: ReleaseMode; releaseAt: string; offsetMinutes: number; canDownload: boolean };
const NOW: Opening = { mode: "NOW", releaseAt: "", offsetMinutes: 1440, canDownload: true };
export const openingOf = (s: Share): Opening => ({ mode: s.mode, releaseAt: s.releaseAt ? toInputTime(s.releaseAt) : "", offsetMinutes: s.offsetMinutes, canDownload: s.canDownload });
export const openingBody = (o: Opening) => ({ mode: o.mode, releaseAt: o.mode === "AT" ? fromInputTime(o.releaseAt) : undefined, offsetMinutes: o.mode === "BEFORE_SESSION" ? o.offsetMinutes : 0, canDownload: o.canDownload });
export const openingError = (o: Opening) => (o.mode !== "AT" ? "" : !o.releaseAt ? "Chọn ngày giờ mở" : Date.parse(fromInputTime(o.releaseAt)!) <= appNow() ? "Giờ mở phải ở tương lai" : "");

/** How and when the learner gets it. onlyDownload: a kind of file that cannot be shown in the page. */
export function OpeningFields({ scope, value, onChange, onlyDownload, fixedMode }: { scope: ShareScope; value: Opening; onChange: (patch: Partial<Opening>) => void; onlyDownload: boolean; fixedMode?: boolean }) {
  return (
    <>
      {!fixedMode && (
        <div className="grid gap-4 sm:grid-cols-2">
          <Field label="Mở cho học sinh">
            <NativeSelect value={value.mode} onChange={(e) => onChange({ mode: e.target.value as ReleaseMode })}>{modesFor(scope).map((m) => <option key={m.mode} value={m.mode}>{m.label}</option>)}</NativeSelect>
          </Field>
          {value.mode === "AT" && <Field label="Ngày giờ mở"><Input type="datetime-local" min={toInputTime(new Date(appNow()).toISOString())} value={value.releaseAt} onChange={(e) => onChange({ releaseAt: e.target.value })} /></Field>}
          {value.mode === "BEFORE_SESSION" && (
            <Field label="Mở trước bao lâu"><NativeSelect value={value.offsetMinutes} onChange={(e) => onChange({ offsetMinutes: Number(e.target.value) })}>{OFFSETS.map((m) => <option key={m} value={m}>{offsetText(m)}</option>)}</NativeSelect></Field>
          )}
        </div>
      )}
      <label className="flex items-start gap-2">
        <input type="checkbox" className="mt-0.5 size-4 accent-primary" checked={value.canDownload} disabled={onlyDownload} onChange={(e) => onChange({ canDownload: e.target.checked })} />
        <span>Cho tải về<span className="block text-xs text-muted-foreground">{onlyDownload ? "Word và PowerPoint chỉ tải về, không xem trực tiếp được." : "Bỏ chọn thì học sinh chỉ xem trong Lumi. Việc này không chặn được chụp màn hình."}</span></span>
      </label>
    </>
  );
}

/** items null: closed. onDone: in how many classes it worked. */
export function ShareDialog({ items, to, onClose, onDone }: { items: Item[] | null; to?: Target; onClose: () => void; onDone: (classes: number) => Promise<unknown> | void }) {
  return (
    <GuardedModal title={items?.length === 1 ? `Chia sẻ “${items[0].title}”` : `Chia sẻ ${items?.length ?? 0} tài liệu`} open={!!items} onClose={onClose}>
      {(setDirty) => items && <ShareForm items={items} to={to} onClose={onClose} onDone={onDone} setDirty={setDirty} />}
    </GuardedModal>
  );
}

function ShareForm({ items, to, onClose, onDone, setDirty }: { items: Item[]; to?: Target; onClose: () => void; onDone: (classes: number) => Promise<unknown> | void; setDirty: (dirty: boolean) => void }) {
  const { subjectLevel } = useCatalog();
  const now = useNow();
  const plans = useLoad<PlanCard[]>(to ? null : "/v1/bookings/plans/me");
  const courses = coursesOf(plans.data ?? [], now).filter((c) => c.group !== "da-ket-thuc");
  // Sent again after a lost answer, the same share stays one.
  const [batchId, setBatchId] = useState(() => crypto.randomUUID());
  const [scope, setScope] = useState<ShareScope>(to?.sessionId ? "SESSION" : "COURSE");
  const [chosen, setChosen] = useState<string[]>([]);
  const [lessons, setLessons] = useState<Record<string, string>>(to?.sessionId ? { [to.planId]: to.sessionId } : {});
  const onlyDownload = items.some((i) => i.version?.file && !canPreview(i.version.file));
  const [opening, setOpening] = useState<Opening>(NOW);
  const [refused, setRefused] = useState<ShareResult[]>([]);
  const [wrong, setWrong] = useState("");
  const { pending, error, run } = useAction();
  useUnsaved(setDirty, chosen.length > 0);
  // With the dates: one learner may have two classes of the same subject.
  const nameOf = (c: Course) => `${learnerTag(c.current)} · ${subjectLevel(c.current)} · ${fmtDate(c.current.startDate)} – ${fmtDate(c.current.endDate)}`;
  const targets = to ? [to.planId] : chosen;
  const names = (planId: string) => { const c = courses.find((x) => x.current.id === planId); return to?.name ?? (c ? nameOf(c) : "Lớp"); };
  const change = (patch: () => void) => { patch(); setBatchId(crypto.randomUUID()); setRefused([]); setWrong(""); };

  const send = () => {
    const missing = !targets.length ? "Chọn ít nhất một lớp" : scope === "SESSION" && targets.some((t) => !lessons[t]) ? "Chọn buổi học cho từng lớp" : openingError(opening);
    setWrong(missing);
    if (missing) return;
    void run(async () => {
      const results = await api<ShareResult[]>("/v1/coursework/shares", { method: "POST", body: { batchId, itemIds: items.map((i) => i.id), scope, targets: targets.map((planId) => ({ planId, sessionId: scope === "SESSION" ? lessons[planId] : undefined })), ...openingBody(opening) } });
      const bad = results.filter((r) => r.code);
      setRefused(bad);
      const good = results.length - bad.length;
      if (good) await onDone(good);
      if (bad.length) { if (!to) setChosen(bad.map((r) => r.planId)); } else { setDirty(false); onClose(); }
    });
  };

  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm">
      {items.length > 1 && <ul className="list-disc pl-5 text-muted-foreground">{items.map((i) => <li key={i.id} className="wrap-anywhere">{i.title}</li>)}</ul>}
      {!to?.sessionId && (
        <Field label="Dùng cho" hint={scope === "COURSE" ? "Học sinh vẫn thấy sau khi gia hạn." : scope === "PLAN" ? "Gắn với kỳ hiện tại của lớp." : "Hiện ngay trong trang của buổi học."}>
          <NativeSelect value={scope} onChange={(e) => change(() => { const next = e.target.value as ShareScope; setScope(next); if (!modesFor(next).some((m) => m.mode === opening.mode)) setOpening({ ...opening, mode: "NOW" }); })}>
            <option value="COURSE">Cả lớp, mọi kỳ</option><option value="PLAN">Chỉ kỳ này</option><option value="SESSION">Một buổi học</option>
          </NativeSelect>
        </Field>
      )}
      {to ? !to.sessionId && scope === "SESSION" && <LessonSelect planId={to.planId} value={lessons[to.planId] ?? ""} onChange={(id) => change(() => setLessons({ [to.planId]: id }))} /> : (
        <fieldset className="grid gap-2">
          <legend className="mb-1.5 font-medium">Lớp <span aria-hidden className="text-destructive">*</span></legend>
          {plans.error ? <ErrorBox error={plans.error} onRetry={plans.reload} /> : !plans.data ? <Loading className="h-20" /> : !courses.length ? <Empty>Bạn chưa có lớp nào đang dạy.</Empty> : courses.map((c) => {
            const id = c.current.id;
            return (
              <div key={id} className="grid gap-2 rounded-lg border px-3 py-2 has-checked:border-primary/40 has-checked:bg-accent">
                <label className="flex min-h-7 items-center gap-2"><input type="checkbox" className="size-4 accent-primary" checked={chosen.includes(id)} onChange={() => change(() => setChosen(chosen.includes(id) ? chosen.filter((x) => x !== id) : [...chosen, id]))} /><span className="min-w-0 wrap-anywhere">{nameOf(c)}</span></label>
                {scope === "SESSION" && chosen.includes(id) && <LessonSelect planId={id} value={lessons[id] ?? ""} onChange={(lesson) => change(() => setLessons({ ...lessons, [id]: lesson }))} />}
              </div>
            );
          })}
        </fieldset>
      )}
      <OpeningFields scope={scope} value={{ ...opening, canDownload: opening.canDownload || onlyDownload }} onlyDownload={onlyDownload} onChange={(patch) => change(() => setOpening({ ...opening, ...patch }))} />
      {refused.length > 0 && <div role="alert" className="grid gap-1 rounded-lg border border-destructive/30 bg-destructive/5 px-3 py-2 text-destructive"><p>Chưa chia sẻ được vào {refused.length} lớp:</p><ul className="list-disc pl-5">{refused.map((r) => <li key={r.planId + (r.sessionId ?? "")}>{names(r.planId)}: {r.message}</li>)}</ul></div>}
      {wrong && <p role="alert" className="text-destructive">{wrong}</p>}
      <ErrorBox error={error} />
      <div className="sticky -bottom-1 -mb-1 flex justify-end gap-2 border-t bg-white pt-3 pb-1">
        <Button disabled={pending} onClick={send}>{pending ? "Đang chia sẻ…" : refused.length ? "Thử lại lớp bị lỗi" : opening.mode === "PRIVATE" ? "Lưu vào lớp" : "Chia sẻ"}</Button>
      </div>
    </div>
  );
}

/** Lessons something can still be given to: those cancelled are left out, those taught stay. */
export function LessonSelect({ planId, value, onChange, without, optional }: { planId: string; value: string; onChange: (id: string) => void; without?: string; optional?: boolean }) {
  const plan = useLoad<PlanPage>(`/v1/bookings/plans/${planId}`);
  const now = useNow();
  if (plan.error) return <ErrorBox error={plan.error} onRetry={plan.reload} />;
  const sessions = (plan.data?.sessions ?? []).filter((s) => s.id !== without && !STOPPED.includes(s.status)).sort((a, b) => a.startAt.localeCompare(b.startAt));
  const option = (s: Session) => <option key={s.id} value={s.id}>{dayText(s.startAt)}, {fmtClock(s.startAt)}</option>;
  return (
    <Field label="Buổi học" optional={optional}>
      <NativeSelect value={value} disabled={!plan.data} onChange={(e) => onChange(e.target.value)}>
        <option value="">{plan.data ? "Chọn buổi" : "Đang tải…"}</option>
        <optgroup label="Sắp tới">{sessions.filter((s) => Date.parse(s.endAt) > now).map(option)}</optgroup>
        <optgroup label="Đã qua">{sessions.filter((s) => Date.parse(s.endAt) <= now).reverse().map(option)}</optgroup>
      </NativeSelect>
    </Field>
  );
}
