"use client";
import { useState } from "react";
import Link from "next/link";
import { TriangleAlert } from "lucide-react";
import { Button, buttonVariants } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, Field, NativeSelect, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { ANSWER_POLICY, EXAM_KIND, GRADES, PLAN_STATUS, STARTED_PLAN, VERSION_REASON } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { fmtDate, fmtDateTime } from "@/lib/api";
import { appNow, fromInputTime, toInputTime } from "@/lib/app-time";
import { PartsTable } from "@/features/assessment/questions/sections";
import { numberOf } from "@/features/assessment/questions/groups";
import { whereOf, type Where } from "./where";
import type { DraftStore } from "./use-draft";
import { learnerTag } from "@/features/booking/courses";
import type { AnswerPolicy, Draft, DraftIssue, DraftQuestion, DraftVersion, ExamKind, PlanCard, ExamPart } from "@/types/api";

type DialogProps = { open: boolean; onClose: () => void; draft: Draft };

const periodLabel = (p: PlanCard) => `${learnerTag(p)} · ${fmtDate(p.startDate)} → ${fmtDate(p.endDate)} · ${PLAN_STATUS[p.status][0]}`;

/** My started periods of the draft's subject and level. */
function usePeriods(draft: Draft) {
  const { data, error } = useLoad<PlanCard[]>("/v1/bookings/plans/me");
  return { error, periods: data?.filter((p) => STARTED_PLAN.includes(p.status) && p.subjectCode === draft.subjectCode && p.levelCode === draft.levelCode) };
}

export function SettingsDialog({ open, onClose, draft, onSave }: DialogProps & { onSave: DraftStore["settings"] }) {
  return <Modal title="Cấu hình đề" open={open} onClose={onClose}><SettingsForm draft={draft} onClose={onClose} onSave={onSave} /></Modal>;
}
function SettingsForm({ draft, onClose, onSave }: { draft: Draft; onClose: () => void; onSave: DraftStore["settings"] }) {
  const [title, setTitle] = useState(draft.title);
  const [kind, setKind] = useState(draft.kind);
  const [planId, setPlanId] = useState(draft.planId ?? "");
  const [grade, setGrade] = useState(draft.grade ? String(draft.grade) : "");
  const [minutes, setMinutes] = useState(String(draft.durationMinutes));
  const [instructions, setInstructions] = useState(draft.instructions);
  const { periods, error } = usePeriods(draft);
  const save = useAction();
  return (
    <form className="grid gap-4 text-sm" onSubmit={async (e) => {
      e.preventDefault();
      const ok = await save.run(() => onSave({
        title, kind, durationMinutes: Number(minutes), instructions, ...(planId && { planId }), ...(grade && { grade: Number(grade) }),
      }));
      if (ok) onClose();
    }}>
      <Field label="Tiêu đề"><Input required maxLength={200} value={title} onChange={(e) => setTitle(e.target.value)} /></Field>
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label="Loại bài">
          <NativeSelect value={kind} onChange={(e) => setKind(e.target.value as ExamKind)}>
            {(Object.keys(EXAM_KIND) as ExamKind[]).map((k) => <option key={k} value={k}>{EXAM_KIND[k]}</option>)}
          </NativeSelect>
        </Field>
        <Field label="Thời gian làm bài (phút)">
          <Input type="number" required min={5} max={180} value={minutes} onChange={(e) => setMinutes(e.target.value)} />
        </Field>
        <Field label="Lớp" optional>
          <NativeSelect value={grade} onChange={(e) => setGrade(e.target.value)}>
            <option value="" disabled={draft.grade !== null}>Không ghi lớp</option>
            {(GRADES[draft.levelCode] ?? []).map((g) => <option key={g} value={g}>Lớp {g}</option>)}
          </NativeSelect>
        </Field>
        <Field label="Soạn cho kỳ học" optional>
          <NativeSelect value={planId} onChange={(e) => setPlanId(e.target.value)}>
            <option value="" disabled={draft.planId !== null}>Chưa chọn</option>
            {periods?.map((p) => <option key={p.id} value={p.id}>{periodLabel(p)}</option>)}
          </NativeSelect>
        </Field>
      </div>
      <Field label="Hướng dẫn làm bài" optional hint="Học sinh đọc trước khi bấm bắt đầu.">
        <Textarea maxLength={2000} value={instructions} onChange={(e) => setInstructions(e.target.value)} />
      </Field>
      <p className="text-muted-foreground">Môn và cấp của đề không đổi được, vì chủ đề của câu hỏi phụ thuộc vào đó.</p>
      <ErrorBox error={save.error ?? error} />
      <Button type="submit" className="w-fit" disabled={save.pending}>{save.pending ? "Đang lưu…" : "Lưu cấu hình"}</Button>
    </form>
  );
}

export function VersionsDialog({ open, onClose, draft, onSave, onRestore }: DialogProps & { onSave: DraftStore["saveVersion"]; onRestore: DraftStore["restore"] }) {
  return <Modal title="Phiên bản của đề" open={open} onClose={onClose}><Versions draft={draft} onClose={onClose} onSave={onSave} onRestore={onRestore} /></Modal>;
}
function Versions({ draft, onClose, onSave, onRestore }: { draft: Draft; onClose: () => void; onSave: DraftStore["saveVersion"]; onRestore: DraftStore["restore"] }) {
  const { data, error, reload } = useLoad<DraftVersion[]>(`/v1/assessments/drafts/${draft.id}/versions`);
  const [note, setNote] = useState("");
  const [asking, setAsking] = useState<number | null>(null);
  const act = useAction();
  return (
    <div className="grid gap-4 text-sm">
      <form className="grid gap-2 sm:grid-cols-[1fr_auto] sm:items-end" onSubmit={async (e) => {
        e.preventDefault();
        if (await act.run(async () => { await onSave(note); await reload(); })) setNote("");
      }}>
        <Field label="Ghi chú" optional><Input maxLength={200} placeholder="VD: Trước khi đổi phần hình học" value={note} onChange={(e) => setNote(e.target.value)} /></Field>
        <Button type="submit" className="w-fit" disabled={act.pending}>Lưu phiên bản</Button>
      </form>
      <ErrorBox error={act.error ?? error} />
      {data?.length === 0 && <p className="text-muted-foreground">Chưa có phiên bản nào. Hệ thống tự lưu một bản mỗi lần giao bài, trước khi thêm nhiều câu của AI và trước khi quay lại bản cũ.</p>}
      <ul className="grid gap-2">
        {data?.map((v) => (
          <li key={v.no} className="grid gap-2 rounded-lg border p-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="grid min-w-0 gap-0.5">
                <span className="font-medium wrap-anywhere">Bản {v.no} · {v.note ?? VERSION_REASON[v.reason]}</span>
                <span className="text-muted-foreground">{v.questionCount} câu · {fmtDateTime(v.createdAt)}{v.note && ` · ${VERSION_REASON[v.reason]}`}</span>
              </span>
              {asking !== v.no && <Button variant="outline" onClick={() => setAsking(v.no)}>Quay lại bản này</Button>}
            </div>
            {asking === v.no && (
              <div className="flex flex-wrap items-center gap-2 rounded-lg bg-muted p-3">
                <span className="w-full">Câu hỏi và cấu hình sẽ trở về bản {v.no}. Đề đang soạn được lưu thành một phiên bản trước khi đổi.</span>
                <Button autoFocus disabled={act.pending} onClick={async () => { if (await act.run(() => onRestore(v.no))) onClose(); }}>Quay lại bản {v.no}</Button>
                <Button variant="ghost" onClick={() => setAsking(null)}>Hủy</Button>
              </div>
            )}
          </li>
        ))}
      </ul>
    </div>
  );
}

export function AssignDialog({ open, onClose, draft, focusAfter, ...rest }: DialogProps & {
  issues: DraftIssue[]; questions: DraftQuestion[]; parts: ExamPart[]; /** issues and parts are of the draft before the last change. */ checking: boolean; unchecked: Error | null; onCheck: () => Promise<void>; shuffle: boolean; onShuffle: (on: boolean) => void; onAssign: DraftStore["assign"]; onShow: (where: Where) => void;
  focusAfter: () => HTMLElement | null;
}) {
  return <Modal title="Giao bài" open={open} onClose={onClose} focusAfter={focusAfter}><AssignForm draft={draft} onClose={onClose} {...rest} /></Modal>;
}
function AssignForm({ draft, onClose, issues, questions, parts, checking, unchecked, onCheck, shuffle, onShuffle, onAssign, onShow }: {
  draft: Draft; onClose: () => void; issues: DraftIssue[]; questions: DraftQuestion[]; parts: ExamPart[]; /** issues and parts are of the draft before the last change. */ checking: boolean; unchecked: Error | null; onCheck: () => Promise<void>; shuffle: boolean; onShuffle: (on: boolean) => void; onAssign: DraftStore["assign"];
  onShow: (where: Where) => void;
}) {
  const known = !checking && !unchecked;
  const { periods, error } = usePeriods(draft);
  const open = periods?.filter((p) => p.status === "CONFIRMED" || draft.kind === "FINAL");
  const [chosen, setChosen] = useState(draft.planId ?? "");
  const plan = open?.find((p) => p.id === chosen); // never another one than the tutor chose: it decides who gets the exam
  const lost = draft.planId !== null && !open?.some((p) => p.id === draft.planId);
  const [openAt, setOpenAt] = useState("");
  const [dueAt, setDueAt] = useState("");
  const [policy, setPolicy] = useState<AnswerPolicy>("AFTER_SUBMIT");
  const [acceptMock, setAcceptMock] = useState(false);
  const [done, setDone] = useState<{ openAt?: string } | null>(null);
  const [waiting, setWaiting] = useState(onAssign.waiting);
  const assign = useAction();
  const give = (send: () => Promise<void>, openAt?: string) => void assign.run(async () => {
    try {
      await send();
      setDone({ openAt });
    } finally {
      setWaiting(onAssign.waiting());
    }
  });
  const now = toInputTime(new Date(appNow()).toISOString());
  const errors = issues.filter((i) => i.level === "ERROR");
  const samples = issues.filter((i) => i.code === "MOCK").length;

  if (done) {
    return (
      <div className="grid gap-4 text-sm">
        <p role="status">
          Đã giao bài. Học sinh nhận được thông báo và làm được bài {done.openAt && Date.parse(done.openAt) > appNow() ? `từ ${fmtDateTime(done.openAt)}` : "ngay"}. Sửa đề từ giờ không ảnh hưởng tới bài đã giao.
        </p>
        <div className="flex flex-wrap gap-2">
          <Link href="/tutor/exams" className={buttonVariants()}>Xem bài đã giao</Link>
          <Button variant="outline" onClick={onClose}>Ở lại trang soạn đề</Button>
        </div>
      </div>
    );
  }
  if (waiting) {
    const to = periods?.find((p) => p.id === waiting.planId);
    return (
      <div className="grid gap-4 text-sm">
        <div className="grid gap-1 rounded-lg border border-warning/40 bg-warning-soft p-3">
          <p className="font-medium text-heading">Lần giao trước chưa có phản hồi</p>
          <p>Chưa rõ học sinh đã nhận bài chưa. Gửi lại đúng lần giao đó thì học sinh vẫn chỉ có một bài.</p>
          {to && <p>{periodLabel(to)}{waiting.dueAt && ` · Hạn nộp ${fmtDateTime(waiting.dueAt)}`}</p>}
        </div>
        <ErrorBox error={assign.error} />
        <div className="flex flex-wrap gap-2">
          <Button autoFocus disabled={assign.pending} onClick={() => give(() => onAssign.again(waiting.clientRequestId), waiting.openAt)}>{assign.pending ? "Đang gửi…" : "Gửi lại"}</Button>
          <Button variant="outline" disabled={assign.pending} onClick={() => { onAssign.drop(waiting.clientRequestId); setWaiting(onAssign.waiting()); }}>Bỏ lần giao này</Button>
        </div>
        <p className="text-muted-foreground">Trước khi bỏ, xem <Link href="/tutor/exams" className="text-primary hover:underline">Bài đã giao</Link> để biết học sinh có bài chưa.</p>
      </div>
    );
  }
  if (!open) return error ? <ErrorBox error={error} /> : <p role="status" className="text-sm text-muted-foreground">Đang tải kỳ học…</p>;
  if (open.length === 0) {
    return (
      <p className="text-sm">
        Chưa có kỳ học nào để giao đề này. Kỳ học phải cùng môn, cùng cấp với đề và đang diễn ra; kỳ đã kết thúc chỉ nhận bài cuối kỳ.
      </p>
    );
  }
  return (
    <form className="grid gap-4 text-sm" onSubmit={(e) => {
      e.preventDefault();
      const opens = fromInputTime(openAt);
      if (plan) give(() => onAssign.start({ planId: plan.id, shuffleOptions: shuffle, openAt: opens, dueAt: fromInputTime(dueAt), answerPolicy: policy, acceptMock }), opens);
    }}>
      <Field label="Kỳ học" hint={lost ? "Kỳ học của đề không còn nhận bài này. Chọn kỳ khác nếu vẫn muốn giao." : undefined}>
        <NativeSelect required value={plan?.id ?? ""} onChange={(e) => setChosen(e.target.value)}>
          <option value="" disabled>Chọn kỳ học</option>
          {open.map((p) => <option key={p.id} value={p.id}>{periodLabel(p)}</option>)}
        </NativeSelect>
      </Field>
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label="Mở lúc" optional hint="Để trống thì học sinh làm được ngay.">
          <Input type="datetime-local" min={now} value={openAt} onChange={(e) => setOpenAt(e.target.value)} />
        </Field>
        <Field label="Hạn nộp" optional hint="Quá hạn thì bài tự nộp hoặc đóng lại.">
          <Input type="datetime-local" min={openAt || now} value={dueAt} onChange={(e) => setDueAt(e.target.value)} />
        </Field>
      </div>
      <Field label="Học sinh xem đáp án và lời giải">
        <NativeSelect value={policy} onChange={(e) => setPolicy(e.target.value as AnswerPolicy)}>
          {(Object.keys(ANSWER_POLICY) as AnswerPolicy[]).map((p) => <option key={p} value={p}>{ANSWER_POLICY[p]}</option>)}
        </NativeSelect>
      </Field>
      <label className="flex min-h-9 items-center gap-2">
        <input type="checkbox" className="size-4" checked={shuffle} disabled={!!draft.paper} onChange={(e) => onShuffle(e.target.checked)} />
        Đảo thứ tự phương án của mỗi câu
      </label>
      {draft.paper && <p className="text-muted-foreground">Không đảo được, vì thứ tự câu và phương án đã in trên trang đề.</p>}
      {known && issues.filter((i) => i.code === "REGION_MISSING").map((i) => <p key={i.code} className="rounded-lg bg-warning-soft px-3 py-2">{i.message}.</p>)}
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
          <input type="checkbox" required className="mt-0.5 size-4 shrink-0" checked={acceptMock} onChange={(e) => setAcceptMock(e.target.checked)} />
          Đề có {samples} câu mô phỏng, nội dung chỉ để thử. Tôi vẫn muốn giao cho học sinh.
        </label>
      )}
      <ErrorBox error={assign.error} />
      <Button type="submit" className="w-fit" disabled={assign.pending || !known || errors.length > 0}>{assign.pending ? "Đang giao…" : "Giao bài"}</Button>
    </form>
  );
}
