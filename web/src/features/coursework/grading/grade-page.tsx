"use client";
import Link from "next/link";
import { useState } from "react";
import { ClipboardPen, CornerUpLeft, Undo2 } from "lucide-react";
import { ErrorBox, Field, Loading, PageTitle, StatusBadge, TabBar, useAction } from "@/components/common";
import { ConfirmModal } from "@/components/confirm-modal";
import { EditDialog, EditField } from "@/components/edit-dialog";
import { MathText } from "@/components/math-text";
import { Modal } from "@/components/modal";
import { useToast } from "@/components/toast";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { SUBMISSION_STATE } from "@/config/labels";
import { learnerTag } from "@/features/booking/courses";
import { useMyPlans } from "@/features/booking/use-my-plans";
import { useCatalog } from "@/features/tutors/catalog";
import { useDraft } from "@/hooks/use-draft";
import { useLoad } from "@/hooks/use-load";
import { api, ApiError, fmtDateTime } from "@/lib/api";
import { appNow, fromInputTime, toInputTime } from "@/lib/app-time";
import { cn } from "@/lib/utils";
import type { HomeworkContent, TutorSubmission, UsedFile } from "@/types/api";
import { fileSrc } from "../files/files";
import { FileList, FilesField } from "../files/files-field";
import { HomeworkBody, RedoNote, shownToTutor } from "../homework/homework-body";
import { refsOf } from "../homework/homework-form";
import { useLeaveGuard } from "../lessons/use-leave-guard";
import { markForm, marksError, marksOf, missingMarks, pointsText, totalSoFar, type MarkForm } from "./marks";
import { Answered, ResultCard, scoreText } from "./result";

const PANELS = [["bai-lam", "Bài làm"], ["cham", "Chấm"], ["de", "Đề và đáp án"]] as const;
type Form = { marks: MarkForm; files: UsedFile[] };

/** /tutor/homework/{id}/submissions/{no}: the homework, the work and the marks next to each other. A laptop shows one of the first two beside the marks, a phone one at a time; the others only hide, so nothing typed is lost. */
export function GradePage({ id, no }: { id: string; no: number }) {
  const path = `/v1/coursework/homework/${id}/submissions/${no}`;
  const loaded = useLoad<TutorSubmission>(path);
  const plans = useMyPlans("TUTOR");
  const { subjectLevel } = useCatalog();
  const [panel, setPanel] = useState<(typeof PANELS)[number][0]>("bai-lam");
  const back = <Link href={`/tutor/homework/${id}`} className="max-md:tap text-sm text-muted-foreground hover:text-primary">← Về bài tập</Link>;
  const d = loaded.data;
  if (!d) return <>{back}<PageTitle title="Chấm bài" />{loaded.error ? <ErrorBox error={loaded.error} onRetry={loaded.reload} /> : <Loading className="h-96" />}</>;
  const { homework: h, submission: s, content: c } = d;
  const plan = plans.data?.find((p) => p.id === h.planId);
  const last = d.results.at(-1);
  const left = panel === "de" ? "de" : "bai-lam";
  const box = "grid grid-cols-[minmax(0,1fr)] content-start gap-4 rounded-xl border bg-white p-4";
  const beside = (key: string) => cn(box, panel !== key && "max-lg:hidden", left !== key && "max-2xl:hidden");
  return (
    <>
      {back}
      <PageTitle title={h.title} description={`${plan ? `${learnerTag(plan)} · ${subjectLevel(plan)} · ` : ""}Lần nộp ${no}, ${fmtDateTime(s.submittedAt)}`}>
        <div className="flex flex-wrap gap-1.5"><StatusBadge value={SUBMISSION_STATE[s.state]} />{s.late && <StatusBadge value={["Nộp muộn", "warning"]} />}</div>
      </PageTitle>
      {d.latestNo !== no && <p className="mb-4 rounded-xl bg-warning-soft px-4 py-3 text-sm text-warning">Học sinh đã nộp lại. <Link href={`/tutor/homework/${id}/submissions/${d.latestNo}`} className="font-medium underline">Mở lần nộp {d.latestNo}</Link></p>}
      <div className="lg:hidden"><TabBar tabs={PANELS} value={panel} onChange={setPanel} /></div>
      <div className="hidden lg:block 2xl:hidden"><TabBar tabs={PANELS.filter(([key]) => key !== "cham")} value={left} onChange={setPanel} /></div>
      <div className="grid grid-cols-[minmax(0,1fr)] items-start gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,22rem)] 2xl:grid-cols-[minmax(0,1fr)_minmax(0,1fr)_minmax(0,22rem)]">
        <section aria-label="Đề và đáp án" className={beside("de")}><h2 className="font-semibold text-heading">Đề và đáp án</h2><HomeworkBody c={shownToTutor(c, d.contentFiles)} /></section>
        <section aria-label="Bài làm" className={beside("bai-lam")}>
          <h2 className="font-semibold text-heading">Bài làm</h2>
          {c.mode === "CONFIRM" && <p className="text-sm">Học sinh xác nhận đã làm xong.</p>}
          {s.text && <div className="text-sm"><MathText text={s.text} /></div>}
          <Pages files={s.files} />
          {c.questions.map((q, i) => <Answered key={q.id} q={{ ...q, explanation: null }} no={i + 1} answer={s.answers[q.id]} right={s.autoMarks?.right[q.id]} result={s.state === "RETURNED" ? last : undefined} />)}
        </section>
        <section aria-label="Chấm" className={cn(box, panel !== "cham" && "max-lg:hidden", "lg:sticky lg:top-4 lg:max-h-[calc(100dvh-2rem)] lg:overflow-y-auto")}><Marking key={`${no}:${s.state}`} d={d} path={path} reload={loaded.reload} /></section>
      </div>
    </>
  );
}

/** Photos at full width, one below the other, so they can be read while marking. */
function Pages({ files }: { files: UsedFile[] }) {
  const pictures = files.filter((f) => f.mime.startsWith("image/") && !f.purged);
  return (
    <>
      <FileList files={files} />
      {pictures.map((f) => (
        <figure key={f.id} className="grid gap-1">
          {/* eslint-disable-next-line @next/next/no-img-element -- behind the session cookie, so next/image cannot fetch it */}
          <img src={fileSrc(f.id)} alt={f.name} loading="lazy" className="w-full rounded-lg border" />
          {f.note && <figcaption className="text-sm text-muted-foreground wrap-anywhere">{f.note}</figcaption>}
        </figure>
      ))}
    </>
  );
}

function Marking({ d, path, reload }: { d: TutorSubmission; path: string; reload: () => Promise<void> }) {
  const { homework: h, submission: s, content: c } = d;
  const { pending, error, run } = useAction();
  const { toast, say } = useToast();
  const [dialog, setDialog] = useState<"redo" | "move" | "withdraw" | "regrade" | "return" | null>(null);
  const start: Form = { marks: markForm(d.draft?.marks), files: d.draft?.files ?? [] };
  const [form, setForm] = useDraft(start);
  const [busy, setBusy] = useState(false);
  const dirty = JSON.stringify(form) !== JSON.stringify(start);
  useLeaveGuard(dirty);
  const running = h.status === "OPEN" || h.status === "CLOSED";
  const latest = d.latestNo === s.no;
  const last = d.results.at(-1);
  const wrong = marksError(form.marks, c);
  const missing = missingMarks(form.marks, c, s.autoMarks, form.files.length);
  const close = () => setDialog(null);
  const call = async (what: string, method: string, body?: object) => {
    try {
      return await api<TutorSubmission>(`${path}/${what}`, { method, body });
    } catch (e) {
      if (e instanceof ApiError && e.status === 409) await reload(); // what was typed stays over what is there now
      throw e;
    }
  };
  /** Returns the revision the server has now. */
  const save = async () => (dirty ? (await call("grade", "PUT", { revision: d.draft?.revision ?? 0, marks: marksOf(form.marks, c), files: refsOf(form.files) })).draft!.revision : d.draft?.revision ?? 0);
  const act = (work: () => Promise<unknown>, words: string) => run(async () => { await work(); await reload(); close(); say(words); });
  const canRedo = running && latest && !h.solutionReleasedAt && c.mode !== "CONFIRM";
  const redoButton = <Button variant="outline" disabled={pending || busy} onClick={() => setDialog("redo")}><CornerUpLeft aria-hidden /> Yêu cầu sửa bài</Button>;
  return (
    <>
      {toast}
      <h2 className="font-semibold text-heading">{s.state === "RETURNED" ? "Kết quả đã trả" : "Chấm bài"}</h2>
      {s.state === "SUBMITTED" && latest && running && (
        <div className="grid gap-3 text-sm"><p>Khi bắt đầu chấm, học sinh không nộp đè được nữa cho tới khi bạn trả bài.</p>
          <Button className="w-fit" disabled={pending} onClick={() => void act(() => call("grading", "POST"), "Bạn có thể nhập điểm")}><ClipboardPen aria-hidden /> Bắt đầu chấm</Button></div>
      )}
      {!running && s.state !== "RETURNED" && <p className="text-sm text-muted-foreground">{h.status === "CANCELLED" ? "Bài đã hủy nên không chấm nữa." : "Bài đã lưu trữ."}</p>}
      {s.state === "REPLACED" && !last && <p className="text-sm text-muted-foreground">Lần nộp này đã được thay bằng lần nộp mới nên không cần chấm.</p>}
      {s.state === "GRADING" && latest && running && (
        <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
          <fieldset disabled={pending} className="contents"><MarkFields form={form} setForm={setForm} c={c} auto={s.autoMarks} onBusy={setBusy} /></fieldset>
          <div className="grid gap-2">
            {wrong && <p role="alert" className="text-sm text-destructive">{wrong}</p>}
            <div className="flex flex-wrap gap-2">
              <Button disabled={pending || busy || !!wrong || !!missing} onClick={() => setDialog("return")}>{busy ? "Đang gửi tệp…" : "Trả bài"}</Button>
              <Button variant="outline" disabled={pending || busy || !!wrong || !dirty} onClick={() => void act(save, "Đã lưu nháp")}>{pending ? "Đang lưu…" : "Lưu nháp"}</Button>
              {canRedo && redoButton}
              <Button variant="ghost" disabled={pending || dirty} onClick={() => void act(() => call("grading", "DELETE"), "Học sinh nộp lại được")}><Undo2 aria-hidden /> Thôi chấm</Button>
            </div>
            <p role="status" className="text-xs text-muted-foreground">{missing || (dirty ? "Có thay đổi chưa lưu. Học sinh chưa thấy gì." : d.draft ? `Đã lưu nháp ${fmtDateTime(d.draft.savedAt)}. Học sinh chưa thấy gì.` : "Học sinh chỉ thấy kết quả khi bạn trả bài.")}</p>
          </div>
        </div>
      )}
      {d.redo && s.state === "REDO" && (
        <div className="grid gap-3"><RedoNote redo={d.redo} questions={c.questions} /><p className="text-sm text-muted-foreground">Đang chờ học sinh nộp bài sửa.</p>
          {running && latest && !h.solutionReleasedAt && <div className="flex flex-wrap gap-2"><Button size="sm" variant="outline" onClick={() => setDialog("move")}>Đổi hạn bài sửa</Button><Button size="sm" variant="ghost" onClick={() => setDialog("withdraw")}>Rút yêu cầu</Button></div>}</div>
      )}
      {last && (
        <div className="grid grid-cols-[minmax(0,1fr)] gap-3">
          <ResultCard r={last} max={c.maxPoints} newest />
          {d.results.length > 1 && <details className="text-sm"><summary className="w-fit cursor-pointer text-muted-foreground">Xem {d.results.length - 1} kết quả trước khi sửa</summary><div className="mt-2 grid gap-2">{[...d.results].reverse().slice(1).map((r) => <ResultCard key={r.no} r={r} max={c.maxPoints} questions={c.questions} newest={false} />)}</div></details>}
          {c.mode !== "CONFIRM" && <div className="flex flex-wrap gap-2">{h.status !== "CANCELLED" && <Button variant="outline" disabled={pending} onClick={() => setDialog("regrade")}>Sửa kết quả</Button>}{s.state === "RETURNED" && canRedo && redoButton}</div>}
        </div>
      )}
      <ErrorBox error={dialog ? null : error} />

      <ConfirmModal title="Trả bài cho học sinh?" action="Trả bài" open={dialog === "return"} pending={pending} error={error} onClose={close} onConfirm={() => void act(async () => call("return", "POST", { revision: await save() }), "Đã trả bài")}>
        <p>{c.grading === "COMMENT" ? "Học sinh nhận nhận xét của bạn." : `Học sinh nhận ${scoreText(c.grading === "OVERALL" ? marksOf(form.marks, c).total : totalSoFar(form.marks, c, s.autoMarks), c.maxPoints)} và nhận xét của bạn.`} Sửa kết quả sau đó cần ghi lý do.</p>
        {c.questions.some((q) => !s.answers[q.id]) && <p className="text-muted-foreground">Học sinh bỏ trống {c.questions.filter((q) => !s.answers[q.id]).length} câu.</p>}
      </ConfirmModal>
      <ConfirmModal title="Rút yêu cầu sửa?" action="Rút yêu cầu" open={dialog === "withdraw"} pending={pending} error={error} onClose={close} onConfirm={() => void act(() => call("redo", "DELETE"), "Đã rút yêu cầu sửa")}><p>Học sinh không cần nộp bài sửa nữa và được báo.</p></ConfirmModal>
      <Modal title="Yêu cầu sửa bài" open={dialog === "redo"} onClose={() => { if (!pending) close(); }} wide>
        {dialog === "redo" && <RedoForm c={c} marks={form.marks} pending={pending} error={error} onSend={(body) => void act(async () => { if (s.state === "GRADING" && !wrong) await save(); await call("redo", "POST", body); }, "Đã gửi yêu cầu sửa")} />}
      </Modal>
      <EditDialog title="Đổi hạn bài sửa" open={dialog === "move"} onClose={close} start={{ at: d.redo?.dueAt ? toInputTime(d.redo.dueAt) : "" }} check={(f) => ({ at: !f.at || Date.parse(fromInputTime(f.at)!) > appNow() ? "" : "Hạn phải ở tương lai" })}
        save={async (f) => { await call("redo", "PATCH", { dueAt: fromInputTime(f.at) ?? null }); await reload(); say("Đã đổi hạn"); }}>{(editing) => <EditField editing={editing} name="at" label="Hạn nộp bài sửa" type="datetime-local" hint="Bỏ trống nếu không đặt hạn." />}</EditDialog>
      <Modal title="Sửa kết quả đã trả" open={dialog === "regrade"} onClose={() => { if (!pending) close(); }} wide>
        {dialog === "regrade" && last && <Regrade d={d} pending={pending} error={error} onSend={(body) => void act(() => call("regrade", "POST", body), "Đã sửa kết quả")} />}
      </Modal>
    </>
  );
}

function MarkFields({ form: f, setForm, c, auto, onBusy }: { form: Form; setForm: React.Dispatch<React.SetStateAction<Form>>; c: HomeworkContent; auto: { right: Record<string, boolean>; points: Record<string, number> } | null; onBusy: (busy: boolean) => void }) {
  const marks = (patch: Partial<MarkForm>) => setForm((x) => ({ ...x, marks: { ...x.marks, ...patch } }));
  const each = c.grading === "PER_QUESTION";
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm">
      {c.grading === "OVERALL" && <Field label={`Điểm (tối đa ${pointsText(c.maxPoints)})`}><Input inputMode="decimal" maxLength={6} className="w-28" value={f.marks.total} onChange={(e) => marks({ total: e.target.value })} /></Field>}
      {c.questions.length > 0 && (
        <ol className="grid gap-3">
          {c.questions.map((q, i) => {
            const own = auto?.points[q.id];
            return (
              <li key={q.id} className="grid gap-1.5 rounded-lg border p-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="font-medium">Câu {i + 1}{auto?.right[q.id] !== undefined && <span className={cn("ml-2 font-normal", auto.right[q.id] ? "text-success" : "text-destructive")}>{auto.right[q.id] ? "Đúng" : "Sai"}</span>}</span>
                  {each && <label className="flex items-center gap-1.5"><Input inputMode="decimal" maxLength={6} className="w-20" aria-label={`Điểm câu ${i + 1}`} placeholder={own === undefined ? "" : pointsText(own)} value={f.marks.points[q.id] ?? ""} onChange={(e) => marks({ points: { ...f.marks.points, [q.id]: e.target.value } })} />/ {pointsText(q.points)}</label>}
                </div>
                {each && own !== undefined && <p className="text-xs text-muted-foreground">Chấm tự động {pointsText(own)} điểm. Nhập số khác để thay.</p>}
                <Textarea aria-label={`Nhận xét câu ${i + 1}`} placeholder="Nhận xét (tùy chọn)" maxLength={2000} className="min-h-10" value={f.marks.notes[q.id] ?? ""} onChange={(e) => marks({ notes: { ...f.marks.notes, [q.id]: e.target.value } })} />
              </li>
            );
          })}
        </ol>
      )}
      {each && <p role="status" className="font-medium">Tổng {pointsText(totalSoFar(f.marks, c, auto))}/{pointsText(c.maxPoints)} điểm</p>}
      <Field label="Nhận xét chung" optional={c.grading !== "COMMENT"}><Textarea maxLength={5000} className="min-h-24" value={f.marks.comment} onChange={(e) => marks({ comment: e.target.value })} /></Field>
      <FilesField label="Bài chữa (tùy chọn)" files={f.files} onBusy={onBusy} onChange={(change) => setForm((x) => ({ ...x, files: change(x.files) }))} />
    </div>
  );
}

/** Starts from the remarks written so far. */
function RedoForm({ c, marks, pending, error, onSend }: { c: HomeworkContent; marks: MarkForm; pending: boolean; error: Error | null; onSend: (body: object) => void }) {
  const [ids, setIds] = useState(() => c.questions.filter((q) => marks.notes[q.id]?.trim()).map((q) => q.id));
  const [notes, setNotes] = useState(marks.notes);
  const [comment, setComment] = useState(marks.comment);
  const [at, setAt] = useState("");
  const late = !!at && Date.parse(fromInputTime(at)!) <= appNow();
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm">
      <p>Học sinh được nộp thêm một lần, không tính vào số lần nộp. Điểm nháp của bạn không hiện cho học sinh, chỉ phần viết ở đây hiện.</p>
      {c.questions.length > 0 && (
        <fieldset className="grid gap-2"><legend className="mb-2 font-medium">Câu cần sửa</legend>
          {c.questions.map((q, i) => (
            <div key={q.id} className="grid gap-1.5"><label className="flex items-center gap-2"><input type="checkbox" className="size-4 accent-primary" checked={ids.includes(q.id)} onChange={(e) => setIds(e.target.checked ? [...ids, q.id] : ids.filter((x) => x !== q.id))} />Câu {i + 1}</label>
              {ids.includes(q.id) && <Textarea aria-label={`Cần sửa gì ở câu ${i + 1}`} placeholder="Cần sửa gì" maxLength={2000} className="min-h-10" value={notes[q.id] ?? ""} onChange={(e) => setNotes({ ...notes, [q.id]: e.target.value })} />}</div>
          ))}
        </fieldset>
      )}
      <Field label="Điều cần sửa chung" optional={ids.length > 0}><Textarea maxLength={5000} className="min-h-20" value={comment} onChange={(e) => setComment(e.target.value)} /></Field>
      <Field label="Hạn nộp bài sửa" optional><Input type="datetime-local" className="w-auto" min={toInputTime(new Date(appNow()).toISOString())} value={at} onChange={(e) => setAt(e.target.value)} /></Field>
      {late && <p role="alert" className="text-destructive">Hạn phải ở tương lai</p>}
      <ErrorBox error={error} />
      <div className="sticky -bottom-1 -mb-1 flex justify-end border-t bg-white pt-3 pb-1">
        <Button disabled={pending || late || (!ids.length && !comment.trim())} onClick={() => onSend({ dueAt: fromInputTime(at) ?? null, questionIds: ids, notes: Object.fromEntries(ids.flatMap((id) => (notes[id]?.trim() ? [[id, notes[id].trim()]] : []))), comment: comment.trim() })}>{pending ? "Đang gửi…" : "Gửi yêu cầu"}</Button>
      </div>
    </div>
  );
}

function Regrade({ d, pending, error, onSend }: { d: TutorSubmission; pending: boolean; error: Error | null; onSend: (body: object) => void }) {
  const [last] = useState(d.results.at(-1)!); // stays the one this form started from, whatever another tab saves meanwhile
  const { content: c, submission: s } = d;
  const [start] = useState<Form>(() => ({ marks: markForm(last.marks), files: last.files }));
  const [form, setForm] = useState(start);
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const wrong = marksError(form.marks, c) || missingMarks(form.marks, c, s.autoMarks, form.files.length);
  const same = JSON.stringify(form) === JSON.stringify(start);
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm">
      <p>Học sinh thấy kết quả mới cùng lý do. Kết quả cũ vẫn được giữ để hai bên xem lại.</p>
      <fieldset disabled={pending} className="contents">
        <MarkFields form={form} setForm={setForm} c={c} auto={s.autoMarks} onBusy={setBusy} />
        <Field label="Lý do sửa" hint="Từ 5 tới 500 ký tự."><Textarea maxLength={500} className="min-h-16" value={reason} onChange={(e) => setReason(e.target.value)} /></Field>
      </fieldset>
      {wrong && <p role="alert" className="text-destructive">{wrong}</p>}
      <ErrorBox error={error} />
      <div className="sticky -bottom-1 -mb-1 flex justify-end border-t bg-white pt-3 pb-1"><Button disabled={pending || busy || !!wrong || same || reason.trim().length < 5} onClick={() => onSend({ resultNo: last.no, marks: marksOf(form.marks, c), files: refsOf(form.files), reason: reason.trim() })}>{pending ? "Đang lưu…" : "Lưu kết quả mới"}</Button></div>
    </div>
  );
}
