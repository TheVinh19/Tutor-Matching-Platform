"use client";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useState } from "react";
import { SlidersHorizontal } from "lucide-react";
import { Empty, ErrorBox, Field, Loading, NativeSelect, PageTitle, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { HOMEWORK_GRADING } from "@/config/labels";
import { coursesOf, learnerTag } from "@/features/booking/courses";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { api, fmtClock, fmtDate, fmtDateTime } from "@/lib/api";
import { appNow, fromInputTime, toInputTime } from "@/lib/app-time";
import { longDayText } from "@/lib/week";
import type { GiveResult, HomeworkContent, LibraryItem, PlanCard, PlanPage, TutorHomework, UsedFile } from "@/types/api";
import { LessonSelect } from "../materials/share-dialog";
import { useLeaveGuard } from "../lessons/use-leave-guard";
import { HomeworkBody, shownToTutor } from "./homework-body";
import { HomeworkEditor } from "./homework-editor";
import { contentBody, contentError, contentForm, EMPTY_HOMEWORK, NEW_SETTINGS, settingsBody, settingsError, settingsForm, type ContentForm, type SettingsForm } from "./homework-form";
import { SettingsFields } from "./settings-fields";

type Whole = { title: string; content: ContentForm; settings: SettingsForm };
const wholeError = (w: Whole, now: number) => (!w.title.trim() ? "Nhập tên bài" : contentError(w.content) || settingsError(w.settings, now));
const filesOf = (h: TutorHomework) => [...h.files.question, ...h.files.reference, ...h.files.solution];
/** The same homework again, for another class or in another place: a deadline that is over says nothing any more. */
export const wholeOf = (h: TutorHomework): Whole => ({ title: h.homework.title, content: contentForm(h.content, filesOf(h)), settings: settingsForm(h.homework) });

/** /tutor/homework/new. ?mau= a template, ?tu= or ?thay= a homework it starts from (thay: it is cancelled in turn), ?lop= and ?buoi= where it is given. */
export function GiveHomework() {
  const ask = useSearchParams();
  const [item, from] = [ask.get("mau"), ask.get("thay") ?? ask.get("tu")];
  const template = useLoad<LibraryItem>(item && `/v1/coursework/library/items/${item}`);
  const names = useLoad<UsedFile[]>(item && `/v1/coursework/library/items/${item}/files`);
  const old = useLoad<TutorHomework>(from && `/v1/coursework/homework/${from}`);
  const plans = useLoad<PlanCard[]>("/v1/bookings/plans/me");
  const error = template.error ?? names.error ?? old.error ?? plans.error;
  const ready = plans.data && (!item || template.data && names.data) && (!from || old.data);
  const start: Whole = old.data ? wholeOf(old.data) : { title: template.data?.title ?? "", content: contentForm((template.data?.content as HomeworkContent | undefined) ?? EMPTY_HOMEWORK, names.data ?? []), settings: NEW_SETTINGS };
  return (
    <>
      <Link href="/tutor/homework" className="max-md:tap text-sm text-muted-foreground hover:text-primary">← Bài tập</Link>
      <PageTitle title={ask.get("thay") ? "Giao bài thay thế" : "Giao bài tập"} description={ask.get("thay") ? "Bài cũ được hủy khi bài này được giao. Bài đã nộp và kết quả cũ vẫn xem lại được." : "Soạn một lần, giao cho một hoặc nhiều lớp. Mỗi lớp giữ bản riêng."} />
      {ready ? <Body start={start} template={template.data} old={old.data} plans={plans.data!} replaces={ask.get("thay")} plan={ask.get("lop") ?? (ask.get("thay") ? old.data?.homework.planId ?? null : null)} lesson={ask.get("buoi") ?? (ask.get("thay") ? old.data?.homework.sessionId ?? null : null)} />
        : error ? <ErrorBox error={error} onRetry={() => { void template.reload(); void names.reload(); void old.reload(); void plans.reload(); }} /> : <Loading className="h-96" />}
    </>
  );
}

function Body({ start, template, old, plans, replaces, plan, lesson }: { start: Whole; template: LibraryItem | null; old: TutorHomework | null; plans: PlanCard[]; replaces: string | null; plan: string | null; lesson: string | null }) {
  const router = useRouter();
  const now = useNow();
  const { catalog, subjectLevel } = useCatalog();
  const [all, setAll] = useState(start);
  const courses = coursesOf(plans, now).filter((c) => c.group !== "da-ket-thuc");
  const first = plans.find((p) => p.id === (plan ?? old?.homework.planId));
  const [chosen, setChosen] = useState<string[]>(plan ? [plan] : []);
  const [lessons, setLessons] = useState<Record<string, string>>(plan && lesson ? { [plan]: lesson } : {});
  /** What differs for one class. */
  const [own, setOwn] = useState<Record<string, Whole>>({});
  const [editing, setEditing] = useState<string | null>(null);
  const [mode, setMode] = useState<"NOW" | "AT" | "DRAFT">("NOW");
  const [openAt, setOpenAt] = useState("");
  const [bank, setBank] = useState({ subject: template?.subjectCode ?? first?.subjectCode ?? "", level: template?.levelCode ?? first?.levelCode ?? "" });
  const [refused, setRefused] = useState<GiveResult[]>([]);
  const [wrong, setWrong] = useState("");
  const [busy, setBusy] = useState(false);
  const [batchId] = useState(() => crypto.randomUUID()); // one for the page: sent again, it gives nothing twice
  const [sent, setSent] = useState(false);
  const { pending, error, run } = useAction();
  useLeaveGuard(!sent && JSON.stringify(all) !== JSON.stringify(start));
  const planOf = (id: string) => plans.find((p) => p.id === id);
  const nameOf = (id: string) => { const p = planOf(id); return p ? `${learnerTag(p)} · ${subjectLevel(p)} · ${fmtDate(p.startDate)} – ${fmtDate(p.endDate)}` : "Lớp"; };
  const wholeFor = (id: string) => own[id] ?? all;

  const give = () => {
    const bad = chosen.map((id) => [id, wholeError(wholeFor(id), appNow())]).find(([, e]) => e);
    const at = fromInputTime(openAt);
    const words = !chosen.length ? "Chọn ít nhất một lớp" : bad ? (own[bad[0]] ? `${nameOf(bad[0])}: ${bad[1]}` : bad[1]) : mode === "AT" && (!at || Date.parse(at) <= appNow()) ? "Giờ giao phải ở tương lai" : "";
    setWrong(words);
    if (words) return;
    const body = { batchId, sourceItemId: template?.id ?? old?.homework.sourceItemId ?? undefined, start: mode, openAt: mode === "AT" ? at : undefined,
      targets: chosen.map((planId) => { const w = wholeFor(planId); return { planId, sessionId: lessons[planId] || undefined, title: w.title.trim(), content: contentBody(w.content), settings: settingsBody(w.settings) }; }) };
    void run(async () => {
      if (replaces) {
        const made = await api<TutorHomework>(`/v1/coursework/homework/${replaces}/replace`, { method: "POST", body });
        setSent(true);
        return router.push(`/tutor/homework/${made.homework.id}`);
      }
      const results = await api<GiveResult[]>("/v1/coursework/homework/batches", { method: "POST", body });
      const bad = results.filter((r) => r.code);
      setRefused(bad);
      if (bad.length) return setChosen(bad.map((r) => r.planId)); // the others have it
      setSent(true);
      router.push(results.length === 1 ? `/tutor/homework/${results[0].homeworkId}` : "/tutor/homework?muc=da-giao");
    });
  };

  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
      <fieldset disabled={pending} className="contents">
        <div className="grid gap-4 sm:grid-cols-[minmax(0,1fr)_10rem_10rem]">
          <Field label="Tên bài"><Input maxLength={160} placeholder="Ví dụ: Bài tập đạo hàm, buổi 5" value={all.title} onChange={(e) => setAll({ ...all, title: e.target.value })} /></Field>
          <Field label="Môn" optional><NativeSelect value={bank.subject} onChange={(e) => setBank({ ...bank, subject: e.target.value })}><option value="">Không chọn</option>{catalog?.subjects.map((s) => <option key={s.code} value={s.code}>{s.name}</option>)}</NativeSelect></Field>
          <Field label="Cấp" optional><NativeSelect value={bank.level} onChange={(e) => setBank({ ...bank, level: e.target.value })}><option value="">Không chọn</option>{catalog?.levels.map((l) => <option key={l.code} value={l.code}>{l.name}</option>)}</NativeSelect></Field>
        </div>
        <HomeworkEditor value={all.content} onChange={(change) => setAll((w) => ({ ...w, content: change(w.content) }))} subject={bank.subject} level={bank.level} onBusy={setBusy} />
        <Card><CardHeader><CardTitle><h2>Hạn và cách nộp</h2></CardTitle></CardHeader><CardContent><SettingsFields value={all.settings} mode={all.content.mode} onChange={(patch) => setAll((w) => ({ ...w, settings: { ...w.settings, ...patch } }))} /></CardContent></Card>
        <Card>
          <CardHeader><CardTitle><h2>Giao cho</h2></CardTitle></CardHeader>
          <CardContent className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm">
            {!replaces && (courses.length ? (
              <fieldset className="grid gap-2">
                <legend className="mb-2 text-muted-foreground">Chọn lớp, tối đa 30.</legend>
                {courses.map((c) => <label key={c.id} className="flex min-h-11 items-center gap-2 rounded-lg border px-3 py-2 has-checked:border-primary/40 has-checked:bg-accent"><input type="checkbox" className="size-4 accent-primary" checked={chosen.includes(c.current.id)} disabled={!chosen.includes(c.current.id) && chosen.length >= 30}
                  onChange={(e) => { setRefused([]); setChosen(e.target.checked ? [...chosen, c.current.id] : chosen.filter((x) => x !== c.current.id)); }} /><span className="min-w-0 wrap-anywhere">{nameOf(c.current.id)}</span></label>)}
              </fieldset>
            ) : <Empty>Bạn chưa có lớp nào đang dạy.</Empty>)}
            {chosen.length > 0 && (
              <section className="grid grid-cols-[minmax(0,1fr)] gap-3">
                <h3 className="font-semibold text-heading">Xem trước từng người nhận</h3>
                {chosen.map((id) => <Recipient key={id} name={nameOf(id)} planId={id} whole={wholeFor(id)} special={!!own[id]} lesson={lessons[id] ?? ""} onLesson={(to) => setLessons({ ...lessons, [id]: to })} from={mode === "AT" && openAt ? Date.parse(fromInputTime(openAt)!) : now}
                  refused={refused.find((r) => r.planId === id)?.message ?? null} onEdit={() => setEditing(id)} onSame={() => setOwn(Object.fromEntries(Object.entries(own).filter(([k]) => k !== id)))} />)}
              </section>
            )}
            <div className="grid gap-4 sm:grid-cols-2">
              <Field label="Thời điểm giao"><NativeSelect value={mode} onChange={(e) => setMode(e.target.value as typeof mode)}><option value="NOW">Giao ngay</option>{!replaces && <><option value="AT">Hẹn giờ</option><option value="DRAFT">Chưa giao, lưu nháp</option></>}</NativeSelect></Field>
              {mode === "AT" && <Field label="Ngày giờ giao"><Input type="datetime-local" min={toInputTime(new Date(now).toISOString())} value={openAt} onChange={(e) => setOpenAt(e.target.value)} /></Field>}
            </div>
          </CardContent>
        </Card>
      </fieldset>
      <div className="sticky bottom-0 z-10 -mx-4 grid gap-2 border-t bg-white px-4 py-3 md:mx-0 md:rounded-t-xl">
        {refused.length > 0 && <p role="alert" className="text-sm text-destructive">Chưa giao được cho {refused.length} lớp, lý do ghi ở từng lớp. Các lớp khác đã nhận bài.</p>}
        {wrong && <p role="alert" className="text-sm text-destructive">{wrong}</p>}
        <ErrorBox error={error} />
        <div className="flex flex-wrap items-center gap-3"><Button disabled={pending || busy || !chosen.length} onClick={give}>{pending ? "Đang lưu…" : busy ? "Đang gửi tệp…" : refused.length ? "Thử lại lớp bị lỗi" : mode === "DRAFT" ? "Lưu nháp" : mode === "AT" ? "Hẹn giờ giao" : replaces ? "Giao và hủy bài cũ" : chosen.length > 1 ? `Giao cho ${chosen.length} lớp` : "Giao bài"}</Button>
          {!chosen.length && <span className="text-sm text-muted-foreground">Chưa chọn lớp nào</span>}</div>
      </div>
      <Modal title="Chỉnh riêng cho lớp này" wide full open={!!editing} onClose={() => setEditing(null)}>
        {editing && <Own start={wholeFor(editing)} plan={planOf(editing)} onSave={(w) => { setOwn({ ...own, [editing]: w }); setEditing(null); }} />}
      </Modal>
    </div>
  );
}

function Own({ start, plan, onSave }: { start: Whole; plan?: PlanCard; onSave: (w: Whole) => void }) {
  const [w, setW] = useState(start);
  const [busy, setBusy] = useState(false);
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      <p className="text-sm text-muted-foreground">Thay đổi ở đây chỉ áp dụng cho lớp này. Sửa phần chung sau đó không đổi bản riêng.</p>
      <Field label="Tên bài"><Input maxLength={160} value={w.title} onChange={(e) => setW({ ...w, title: e.target.value })} /></Field>
      <HomeworkEditor value={w.content} onChange={(change) => setW((x) => ({ ...x, content: change(x.content) }))} subject={plan?.subjectCode ?? ""} level={plan?.levelCode ?? ""} onBusy={setBusy} />
      <SettingsFields value={w.settings} mode={w.content.mode} onChange={(patch) => setW((x) => ({ ...x, settings: { ...x.settings, ...patch } }))} />
      <div className="sticky -bottom-1 -mb-1 flex justify-end border-t bg-white pt-3 pb-1"><Button disabled={busy} onClick={() => onSave(w)}>Dùng cho lớp này</Button></div>
    </div>
  );
}

/** One class as its learner will get it. from: when it is given. */
function Recipient({ name, planId, whole: w, special, lesson, onLesson, from, refused, onEdit, onSame }: {
  name: string; planId: string; whole: Whole; special: boolean; lesson: string; onLesson: (id: string) => void; from: number; refused: string | null; onEdit: () => void; onSame: () => void;
}) {
  const plan = useLoad<PlanPage>(`/v1/bookings/plans/${planId}`);
  const [open, setOpen] = useState(false);
  const own = plan.data?.sessions.find((s) => s.id === lesson);
  const after = Math.max(from, own ? Date.parse(own.startAt) : 0);
  const next = plan.data?.sessions.filter((s) => s.status === "SCHEDULED" && s.id !== lesson && Date.parse(s.startAt) > after).sort((a, b) => a.startAt.localeCompare(b.startAt))[0];
  const body = contentBody(w.content);
  const due = w.settings.mode === "NONE" ? "Không có hạn" : w.settings.mode === "FIXED" ? (w.settings.at ? `Hạn ${fmtDateTime(fromInputTime(w.settings.at))}` : "Chưa chọn hạn") : next ? `Hạn ${longDayText(next.startAt)}, ${fmtClock(next.startAt)} (buổi kế tiếp)` : plan.data ? "Lớp không còn buổi kế tiếp, hãy chọn hạn khác" : "Đang tìm buổi kế tiếp…";
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-3 rounded-xl border p-4">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div className="grid min-w-0 gap-0.5">
          <p className="font-medium wrap-anywhere">{name}</p>
          <p className="text-muted-foreground wrap-anywhere">{w.title || "Chưa có tên"} · {body.questions.length ? `${body.questions.length} câu` : `${body.files.length} tệp đề`} · {body.maxPoints ? `thang điểm ${body.maxPoints.toLocaleString("vi-VN")}` : HOMEWORK_GRADING.COMMENT.toLowerCase()}</p>
          <p className={w.settings.mode === "NEXT_SESSION" && plan.data && !next ? "text-warning" : "text-muted-foreground"}>{due}</p>
        </div>
        <div className="flex flex-wrap gap-2">
          <Button type="button" size="sm" variant="ghost" onClick={() => setOpen(true)}>Xem đề</Button>
          <Button type="button" size="sm" variant="outline" onClick={onEdit}><SlidersHorizontal aria-hidden /> {special ? "Sửa bản riêng" : "Chỉnh riêng"}</Button>
          {special && <Button type="button" size="sm" variant="ghost" onClick={onSame}>Dùng bản chung</Button>}
        </div>
      </div>
      <div className="max-w-sm"><LessonSelect optional planId={planId} value={lesson} onChange={onLesson} /><p className="mt-1 text-xs text-muted-foreground">Chọn để bài hiện trong trang của buổi đó.</p></div>
      {refused && <p role="alert" className="text-destructive">{refused}</p>}
      <Modal title={w.title || "Xem đề"} wide full open={open} onClose={() => setOpen(false)}>
        <HomeworkBody c={shownToTutor({ ...body, questions: body.questions.map((q) => ({ ...q, correct: null, explanation: null })), solution: "" }, { question: w.content.files, reference: w.content.references.flatMap((r) => (r.file ? [{ ...r.file, note: "", purged: false }] : [])), solution: [] })} />
      </Modal>
    </div>
  );
}

/** The homework of one class, while nothing was handed in. */
export function EditHomework({ h, onDone, onClose }: { h: TutorHomework; onDone: () => Promise<unknown>; onClose: () => void }) {
  const [start] = useState(() => wholeOf(h));
  const [w, setW] = useState(start);
  const [busy, setBusy] = useState(false);
  const plans = useLoad<PlanCard[]>("/v1/bookings/plans/me");
  const plan = plans.data?.find((p) => p.id === h.homework.planId);
  const { pending, error, run } = useAction();
  useLeaveGuard(JSON.stringify(w) !== JSON.stringify(start));
  // A deadline that stays as it is may be over by now.
  const due = JSON.stringify(w.settings) !== JSON.stringify(start.settings);
  const wrong = !w.title.trim() ? "Nhập tên bài" : contentError(w.content) || (due ? settingsError(w.settings, appNow()) : "");
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
      {h.homework.openedAt && <p className="rounded-xl bg-warning-soft px-4 py-3 text-sm text-warning">Học sinh đã nhận bài này và sẽ được báo khi bạn lưu thay đổi. Phần học sinh đang làm vẫn được giữ.</p>}
      <fieldset disabled={pending} className="contents">
        <Field label="Tên bài"><Input maxLength={160} value={w.title} onChange={(e) => setW({ ...w, title: e.target.value })} /></Field>
        <HomeworkEditor value={w.content} onChange={(change) => setW((x) => ({ ...x, content: change(x.content) }))} subject={plan?.subjectCode ?? ""} level={plan?.levelCode ?? ""} onBusy={setBusy} />
        <Card><CardHeader><CardTitle><h2>Hạn và cách nộp</h2></CardTitle></CardHeader><CardContent><SettingsFields value={w.settings} mode={w.content.mode} onChange={(patch) => setW((x) => ({ ...x, settings: { ...x.settings, ...patch } }))} /></CardContent></Card>
      </fieldset>
      <div className="sticky bottom-0 z-10 -mx-4 grid gap-2 border-t bg-white px-4 py-3 md:mx-0 md:rounded-t-xl">
        <ErrorBox error={error} />
        <div className="flex flex-wrap items-center gap-2">
          <Button disabled={pending || busy || !!wrong} onClick={async () => { if (await run(async () => { await api(`/v1/coursework/homework/${h.homework.id}`, { method: "PATCH", body: { version: h.homework.version, title: w.title.trim(), content: contentBody(w.content), settings: settingsBody(w.settings, h.homework.dueSessionId) } }); await onDone(); })) onClose(); }}>{pending ? "Đang lưu…" : busy ? "Đang gửi tệp…" : "Lưu thay đổi"}</Button>
          <Button variant="outline" disabled={pending} onClick={onClose}>Bỏ thay đổi</Button>
          {wrong && <span role="status" className="text-sm text-muted-foreground">{wrong}</span>}
        </div>
      </div>
    </div>
  );
}
