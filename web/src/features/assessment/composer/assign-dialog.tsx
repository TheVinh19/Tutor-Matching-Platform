"use client";
import { useState } from "react";
import Link from "next/link";
import { Check, TriangleAlert } from "lucide-react";
import { Button, buttonVariants } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { ErrorBox, Field, NativeSelect, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { ANSWER_POLICY, OFFICIAL_RULE } from "@/config/labels";
import { learnerTag } from "@/features/booking/courses";
import { PartsTable } from "@/features/assessment/questions/sections";
import { numberOf } from "@/features/assessment/questions/groups";
import { useLoad } from "@/hooks/use-load";
import { api, ApiError, fmtDateTime } from "@/lib/api";
import { appNow, fromInputTime, toInputTime } from "@/lib/app-time";
import { periodLabel, usePeriods, type DialogProps } from "./dialogs";
import { whereOf, type Where } from "./where";
import type { AssignRequest, ExamTerms } from "./assigning";
import type { DraftStore } from "./use-draft";
import type { AnswerPolicy, DraftIssue, DraftQuestion, DraftUse, ExamPart, OfficialRule } from "@/types/api";

/** One round of giving the draft: every class of it gets the draft of the same revision. Kept while the dialog is closed, so the classes that failed can be tried again. */
type Round = {
  /** Of the draft the first class got; null before that. */ revision: number | null;
  terms: ExamTerms; acceptMock: boolean; rows: Record<string, { openAt: string; dueAt: string }>; done: Record<string, { openAt?: string; examId: string }>; failed: Record<string, Error>;
};
type Props = DialogProps & {
  issues: DraftIssue[]; questions: DraftQuestion[]; parts: ExamPart[]; /** issues and parts are of the draft before the last change. */ checking: boolean; unchecked: Error | null; onCheck: () => Promise<void>; shuffle: boolean; onShuffle: (on: boolean) => void;
  onAssign: DraftStore["assign"]; onRestore: DraftStore["restore"]; onShow: (where: Where) => void;
};
const TERMS: ExamTerms = { maxAttempts: 1, retakeBelow: null, retakeWaitMinutes: 0, officialRule: "BEST", variants: 0, watch: false, scorePolicy: "AFTER_SUBMIT", answerPolicy: "AFTER_SUBMIT", explanationPolicy: "AFTER_SUBMIT" };
const without = <T,>(record: Record<string, T>, ...ids: string[]) => Object.fromEntries(Object.entries(record).filter(([id]) => !ids.includes(id)));

export function AssignDialog({ open, onClose, draft, focusAfter, ...rest }: Props & { focusAfter: () => HTMLElement | null }) {
  const fresh = (): Round => ({ revision: null, terms: TERMS, acceptMock: false, rows: draft.planId ? { [draft.planId]: { openAt: "", dueAt: "" } } : {}, done: {}, failed: {} });
  const [round, setRound] = useState(fresh);
  return (
    <Modal title="Giao bài" open={open} onClose={() => { onClose(); if (Object.keys(round.rows).length === 0) setRound(fresh()); }} focusAfter={focusAfter}>
      <AssignForm draft={draft} onClose={onClose} round={round} setRound={setRound} onFresh={() => setRound(fresh())} {...rest} />
    </Modal>
  );
}

/** rows: the classes chosen and not done yet. */
function AssignForm({ draft, onClose, round, setRound, onFresh, issues, questions, parts, checking, unchecked, onCheck, shuffle, onShuffle, onAssign, onRestore, onShow }: Omit<Props, "open"> & {
  round: Round; setRound: React.Dispatch<React.SetStateAction<Round>>; onFresh: () => void;
}) {
  const known = !checking && !unchecked;
  const { periods, error } = usePeriods(draft);
  const open = periods?.filter((p) => p.status === "CONFIRMED" || draft.kind === "FINAL");
  const uses = useLoad<DraftUse[]>(`/v1/assessments/drafts/${draft.id}/uses`);
  const [waiting, setWaiting] = useState(onAssign.waiting);
  const { terms, acceptMock } = round;
  const set = (patch: Partial<ExamTerms>) => setRound((r) => ({ ...r, terms: { ...r.terms, ...patch } }));
  const act = useAction();
  const lost = draft.planId !== null && !open?.some((p) => p.id === draft.planId);
  const held = (planId: string) => waiting.some((w) => w.planId === planId);
  const chosen = (open ?? []).filter((p) => round.rows[p.id] && !held(p.id)); // never another class than the tutor chose
  const given = Object.keys(round.done);
  const nameOf = (planId: string) => { const p = periods?.find((x) => x.id === planId); return p ? learnerTag(p) : "lớp đã nhận bài"; };
  const now = toInputTime(new Date(appNow()).toISOString());
  const errors = issues.filter((i) => i.level === "ERROR");
  const samples = issues.filter((i) => i.code === "MOCK").length;
  /** Some class has the draft as it was before a change; which of the two the others get is for the tutor to say. */
  const changed = given.length > 0 && Object.values(round.failed).some((e) => e instanceof ApiError && e.code === "DRAFT_CHANGED");

  const give = (revision: number | null, before?: () => Promise<unknown>) => void act.run(async () => {
    await before?.();
    try {
      const classes = chosen.map((p) => ({ planId: p.id, shuffleOptions: shuffle, openAt: fromInputTime(round.rows[p.id].openAt), dueAt: fromInputTime(round.rows[p.id].dueAt), ...terms, acceptMock }));
      const { revision: sent, failed, made } = await onAssign.start(classes, revision ?? undefined);
      const done = classes.filter((c) => !failed[c.planId]);
      setRound((r) => ({ ...r, revision: done.length > 0 ? sent : r.revision, rows: without(r.rows, ...done.map((c) => c.planId)), failed, done: { ...r.done, ...Object.fromEntries(done.map((c) => [c.planId, { openAt: c.openAt, examId: made[c.planId] }])) } }));
    } finally {
      setWaiting(onAssign.waiting());
    }
  });
  const again = (w: AssignRequest) => void act.run(async () => {
    try {
      const { examId } = await onAssign.again(w.clientRequestId);
      setRound((r) => ({ ...r, revision: w.revision, rows: without(r.rows, w.planId), failed: without(r.failed, w.planId), done: { ...r.done, [w.planId]: { openAt: w.openAt, examId } } }));
    } finally {
      setWaiting(onAssign.waiting());
    }
  });
  const drop = (w: AssignRequest) => { onAssign.drop(w.clientRequestId); setRound((r) => ({ ...r, rows: without(r.rows, w.planId), failed: without(r.failed, w.planId) })); setWaiting(onAssign.waiting()); };
  /** The version the class got that is named, then the rest gets the same. */
  const asBefore = () => give(null, async () => {
    const version = (await api<DraftUse[]>(`/v1/assessments/drafts/${draft.id}/uses`)).find((u) => u.examId === round.done[given[0]].examId);
    if (!version) throw new Error("Không tìm thấy bản đã giao");
    await onRestore(version.versionNo);
  });
  const pick = (planId: string, on: boolean) => setRound((r) => ({ ...r, failed: without(r.failed, planId), rows: on ? { ...r.rows, [planId]: { openAt: "", dueAt: "" } } : without(r.rows, planId) }));
  const time = (planId: string, patch: Partial<Round["rows"][string]>) => setRound((r) => ({ ...r, rows: { ...r.rows, [planId]: { ...r.rows[planId], ...patch } } }));

  if (given.length > 0 && open && chosen.length === 0 && waiting.length === 0) {
    const later = given.length === 1 && round.done[given[0]].openAt;
    return (
      <div className="grid gap-4 text-sm">
        <p role="status">
          {given.length > 1 ? `Đã giao bài cho ${given.length} lớp. Học sinh nhận được thông báo.` : `Đã giao bài. Học sinh nhận được thông báo và làm được bài ${later && Date.parse(later) > appNow() ? `từ ${fmtDateTime(later)}` : "ngay"}.`} Sửa đề từ giờ không ảnh hưởng tới bài đã giao.
        </p>
        <div className="flex flex-wrap gap-2">
          <Link href="/tutor/exams" className={buttonVariants()}>Xem bài đã giao</Link>
          <Button variant="outline" onClick={onClose}>Ở lại trang soạn đề</Button>
          <Button variant="ghost" onClick={onFresh}>Giao cho lớp khác</Button>
        </div>
      </div>
    );
  }
  if (!open) return error ? <ErrorBox error={error} /> : <p role="status" className="text-sm text-muted-foreground">Đang tải kỳ học…</p>;
  const strangers = waiting.filter((w) => !open.some((p) => p.id === w.planId)); // the period has ended meanwhile
  if (open.length === 0 && strangers.length === 0) {
    return (
      <p className="text-sm">
        Chưa có kỳ học nào để giao đề này. Kỳ học phải cùng môn, cùng cấp với đề và đang diễn ra; kỳ đã kết thúc chỉ nhận bài cuối kỳ.
      </p>
    );
  }
  const unanswered = (w: AssignRequest) => (
    <div className="grid gap-2 rounded-lg border border-warning/40 bg-warning-soft p-3">
      <p><span className="font-medium text-heading">Lần giao trước chưa có phản hồi.</span> Chưa rõ học sinh đã nhận bài chưa. Gửi lại đúng lần giao đó thì học sinh vẫn chỉ có một bài{w.dueAt && `, hạn nộp ${fmtDateTime(w.dueAt)}`}.</p>
      <div className="flex flex-wrap gap-2">
        <Button disabled={act.pending} aria-label={`Gửi lại cho ${nameOf(w.planId)}`} onClick={() => again(w)}>{act.pending ? "Đang gửi…" : "Gửi lại"}</Button>
        <Button variant="outline" disabled={act.pending} aria-label={`Bỏ lần giao cho ${nameOf(w.planId)}`} onClick={() => drop(w)}>Bỏ lần giao này</Button>
      </div>
      <p>Trước khi bỏ, xem <Link href="/tutor/exams" className="text-primary hover:underline">Bài đã giao</Link> để biết học sinh có bài chưa.</p>
    </div>
  );
  const ready = known && errors.length === 0 && !act.pending && !(after(terms) && chosen.some((p) => !round.rows[p.id].dueAt));
  return (
    <form className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm" onSubmit={(e) => { e.preventDefault(); if (!changed) give(round.revision); }}>
      {strangers.map((w) => <div key={w.clientRequestId}>{unanswered(w)}</div>)}
      <fieldset className="grid gap-2">
        <legend className="mb-1.5 font-medium">Giao cho</legend>
        {lost && <p className="text-muted-foreground">Kỳ học của đề không còn nhận bài này. Chọn kỳ khác nếu vẫn muốn giao.</p>}
        <ul className="grid gap-2">
          {open.map((p) => {
            const row = round.rows[p.id], w = waiting.find((x) => x.planId === p.id), done = round.done[p.id], before = uses.data?.find((u) => u.planId === p.id), failed = round.failed[p.id];
            return (
              <li key={p.id} className="grid gap-2 rounded-lg border p-3 has-checked:border-primary/50">
                <label className="flex min-h-9 items-center gap-2">
                  {done ? <Check className="size-4 shrink-0 text-success" aria-hidden /> : <input type="checkbox" className="size-4 shrink-0" checked={!!row && !w} disabled={!!w || act.pending} onChange={(e) => pick(p.id, e.target.checked)} />}
                  <span className="min-w-0 wrap-anywhere">{periodLabel(p)}{done ? <span className="text-success"> · Đã giao</span> : before && <span className="text-muted-foreground"> · đã nhận đề này ngày {fmtDateTime(before.assignedAt)}</span>}</span>
                </label>
                {w ? unanswered(w) : row && !done && (
                  <div className="grid gap-3 sm:grid-cols-2">
                    <Field label="Mở lúc" optional hint="Để trống thì học sinh làm được ngay."><Input type="datetime-local" min={now} value={row.openAt} onChange={(e) => time(p.id, { openAt: e.target.value })} /></Field>
                    <Field label="Hạn nộp" optional hint="Quá hạn thì bài tự nộp hoặc đóng lại."><Input type="datetime-local" min={row.openAt || now} value={row.dueAt} onChange={(e) => time(p.id, { dueAt: e.target.value })} /></Field>
                  </div>
                )}
                {failed && !w && <p role="alert" className="text-destructive">Chưa giao được: {failed.message}</p>}
              </li>
            );
          })}
        </ul>
      </fieldset>
      <Terms terms={terms} set={set} paper={!!draft.paper} noDue={chosen.some((p) => !round.rows[p.id].dueAt)} />
      <label className="flex min-h-9 items-center gap-2">
        <input type="checkbox" className="size-4" checked={shuffle} disabled={!!draft.paper} onChange={(e) => onShuffle(e.target.checked)} />
        Đảo thứ tự phương án của mỗi câu
      </label>
      {draft.paper && <p className="text-muted-foreground">Không đảo được, vì thứ tự câu và phương án đã in trên trang đề.</p>}
      {known && issues.filter((i) => i.code === "REGION_MISSING").map((i) => <p key={i.code} className="rounded-lg bg-warning-soft px-3 py-2">{i.message}.</p>)}
      {known && issues.filter((i) => i.code === "SOURCE_SHARED").map((i) => <p key={i.message} className="rounded-lg bg-warning-soft px-3 py-2 wrap-anywhere">{i.message}. Muốn dừng chia sẻ, mở <Link href="/tutor/library" target="_blank" className="text-primary underline">Kho học liệu</Link>.</p>)}
      {unchecked ? <ErrorBox error={unchecked} onRetry={() => void onCheck()} /> : checking && <p role="status" className="text-muted-foreground">Đang kiểm tra lại đề…</p>}
      {known && parts.some((p) => p.groups.length > 0) && <PartsTable parts={parts} />}
      {known && errors.length > 0 && (
        <div className="grid gap-2 rounded-lg border border-destructive/30 bg-destructive/5 p-3">
          <p className="font-medium text-destructive">Còn {errors.length} lỗi cần sửa trước khi giao</p>
          <ul className="grid max-h-60 gap-1 overflow-y-auto">
            {errors.map((i, n) => { const where = whereOf(i, questions); return (
              <li key={n} className="flex items-start gap-1.5">
                <TriangleAlert className="mt-0.5 size-4 shrink-0 text-destructive" aria-hidden />
                {where
                  ? <button type="button" className="text-left text-primary underline-offset-4 hover:underline" onClick={() => onShow(where)}>{i.position && `Câu ${numberOf(i.position, questions.find((q) => q.id === i.questionId)?.body.paper)}: `}{i.message}</button>
                  : <span>{i.message}</span>}
              </li>
            ); })}
          </ul>
        </div>
      )}
      {samples > 0 && (
        <label className="flex items-start gap-2 rounded-lg border border-warning/40 bg-warning-soft p-3">
          <input type="checkbox" required className="mt-0.5 size-4 shrink-0" checked={acceptMock} onChange={(e) => setRound((r) => ({ ...r, acceptMock: e.target.checked }))} />
          Đề có {samples} câu mô phỏng, nội dung chỉ để thử. Tôi vẫn muốn giao cho học sinh.
        </label>
      )}
      <ErrorBox error={act.error} />
      {changed && chosen.length > 0 ? (
        <div role="alert" className="grid gap-2 rounded-lg border border-warning/40 bg-warning-soft p-3">
          <p><span className="font-medium text-heading">{given.map(nameOf).join(", ")} đã nhận bản trước khi sửa.</span> {chosen.length > 1 ? `${chosen.length} lớp còn lại` : nameOf(chosen[0].id)} nhận bản nào?</p>
          <div className="flex flex-wrap gap-2">
            <Button type="button" disabled={!ready} onClick={() => give(null)}>Giao bản mới</Button>
            <Button type="button" variant="outline" disabled={act.pending} onClick={asBefore}>Khôi phục bản đã giao rồi giao</Button>
          </div>
          <p className="text-muted-foreground">Khôi phục thì đề đang soạn trở về bản cũ. Bản vừa sửa được lưu trong Phiên bản.</p>
        </div>
      ) : <Button type="submit" className="w-fit" disabled={!ready || chosen.length === 0}>{act.pending ? "Đang giao…" : chosen.length > 1 ? `Giao bài cho ${chosen.length} lớp` : given.length > 0 ? "Giao lại lớp này" : "Giao bài"}</Button>}
    </form>
  );
}

const after = (t: ExamTerms) => [t.scorePolicy, t.answerPolicy, t.explanationPolicy].includes("AFTER_DUE");
const SHOWN = [["scorePolicy", "Xem điểm"], ["answerPolicy", "Xem đáp án"], ["explanationPolicy", "Xem lời giải"]] as const;

/** How often the exam may be taken, in which order, and what the learner sees when. noDue: a chosen class has no due time. */
function Terms({ terms: t, set, paper, noDue }: { terms: ExamTerms; set: (patch: Partial<ExamTerms>) => void; paper: boolean; noDue: boolean }) {
  const several = t.maxAttempts > 1;
  return (
    <>
      <div className="grid items-start gap-3 sm:grid-cols-2">
        <Field label="Số lượt thi">
          <NativeSelect value={t.maxAttempts} onChange={(e) => set({ maxAttempts: Number(e.target.value) })}>{Array.from({ length: 10 }, (_, i) => <option key={i} value={i + 1}>{i === 0 ? "1 lượt" : `Tối đa ${i + 1} lượt`}</option>)}</NativeSelect>
        </Field>
        <Field label="Mã đề" hint={paper ? "Đề làm trên trang đề không có mã đề." : t.variants ? "Mỗi mã trộn câu trong từng phần; câu ghim giữ vị trí, câu chung ngữ liệu đi cùng nhau." : undefined}>
          <NativeSelect disabled={paper} value={t.variants} onChange={(e) => set({ variants: Number(e.target.value) })}><option value={0}>Không, giữ thứ tự câu của đề</option>{[1, 2, 3, 4].map((n) => <option key={n} value={n}>{n} mã đề, trộn thứ tự câu</option>)}</NativeSelect>
        </Field>
      </div>
      {several && (
        <fieldset className="grid items-start gap-3 rounded-lg border p-3 sm:grid-cols-2">
          <legend className="px-1 font-medium">Thi lại</legend>
          <Field label="Được thi lại khi">
            <NativeSelect value={t.retakeBelow === null ? "ANY" : "BELOW"} onChange={(e) => set(e.target.value === "ANY" ? { retakeBelow: null } : { retakeBelow: 5, scorePolicy: "AFTER_SUBMIT" })}><option value="ANY">Còn lượt</option><option value="BELOW">Còn lượt và điểm chính thức thấp</option></NativeSelect>
          </Field>
          {t.retakeBelow !== null && <Field label="Điểm chính thức dưới"><Input type="number" required min={0} max={10} step={0.25} value={t.retakeBelow} onChange={(e) => set({ retakeBelow: e.target.valueAsNumber || 0 })} /></Field>}
          <Field label="Chờ giữa hai lượt (phút)"><Input type="number" required min={0} max={43200} value={t.retakeWaitMinutes} onChange={(e) => set({ retakeWaitMinutes: e.target.valueAsNumber || 0 })} /></Field>
          <Field label="Điểm chính thức"><NativeSelect value={t.officialRule} onChange={(e) => set({ officialRule: e.target.value as OfficialRule })}>{(Object.keys(OFFICIAL_RULE) as OfficialRule[]).map((r) => <option key={r} value={r}>{OFFICIAL_RULE[r]}</option>)}</NativeSelect></Field>
          <p className="text-muted-foreground sm:col-span-2">Đáp án chỉ mở khi học sinh không còn được thi lại. Những mục này không sửa được sau khi giao.</p>
        </fieldset>
      )}
      <div className="grid items-start gap-3 sm:grid-cols-3">
        {SHOWN.map(([key, label]) => (
          <Field key={key} label={label}>
            <NativeSelect disabled={key === "scorePolicy" && several && t.retakeBelow !== null} value={t[key]} onChange={(e) => set({ [key]: e.target.value as AnswerPolicy })}>{(Object.keys(ANSWER_POLICY) as AnswerPolicy[]).map((p) => <option key={p} value={p}>{ANSWER_POLICY[p]}</option>)}</NativeSelect>
          </Field>
        ))}
      </div>
      <label className="flex items-start gap-2">
        <input type="checkbox" className="mt-0.5 size-4 accent-primary" checked={t.watch} onChange={(e) => set({ watch: e.target.checked })} />
        <span>Ghi lúc học sinh rời trang, thoát toàn màn hình hoặc mất mạng <span className="block text-muted-foreground">Học sinh được báo trước khi làm. Chỉ để bạn tham khảo, không trừ điểm.</span></span>
      </label>
      {after(t) && noDue && <p role="alert" className="text-destructive">Chọn mở sau hạn nộp thì mỗi lớp cần có hạn nộp.</p>}
    </>
  );
}
