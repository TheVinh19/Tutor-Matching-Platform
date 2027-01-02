"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, Field, NativeSelect, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { EXAM_KIND, GRADES, PLAN_STATUS, STARTED_PLAN, VERSION_REASON } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { fmtDate, fmtDateTime } from "@/lib/api";
import type { DraftStore } from "./use-draft";
import { learnerTag } from "@/features/booking/courses";
import type { Draft, DraftVersion, ExamKind, PlanCard } from "@/types/api";

export type DialogProps = { open: boolean; onClose: () => void; draft: Draft };

export const periodLabel = (p: PlanCard) => `${learnerTag(p)} · ${fmtDate(p.startDate)} → ${fmtDate(p.endDate)} · ${PLAN_STATUS[p.status][0]}`;

/** My started periods of the draft's subject and level. */
export function usePeriods(draft: Draft) {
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
