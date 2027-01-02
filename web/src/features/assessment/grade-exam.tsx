"use client";
import { useEffect, useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, Field, useAction } from "@/components/common";
import { ConfirmModal } from "@/components/confirm-modal";
import { FilesField } from "@/features/coursework/files/files-field";
import { api, ApiError, fmtScore } from "@/lib/api";
import { byCriteria, given, typedOf, sameMarks, type Typed } from "./grading";
import type { ResultItem, UsedFile } from "@/types/api";

export function PointsInput({ item, no, typed, onChange }: { item: ResultItem; no: number; typed: Typed; onChange: (t: Typed) => void }) {
  const number = { type: "number", required: true, min: 0, step: "0.01", className: "w-28" } as const;
  if (!byCriteria(item)) {
    return <Field label={`Điểm câu ${no} (0 đến ${fmtScore(item.maxPoints)})`}><Input {...number} max={item.maxPoints} value={typed.points} onChange={(e) => onChange({ ...typed, points: e.target.value })} /></Field>;
  }
  const { points } = given(item, typed);
  return (
    <fieldset className="grid gap-2">
      <legend className="mb-1 font-medium">Điểm câu {no} theo tiêu chí</legend>
      {item.rubric.map((c) => (
        <label key={c.id} className="flex flex-wrap items-center justify-between gap-2">
          <span className="min-w-0 flex-1 wrap-anywhere">{c.name} <span className="text-muted-foreground">(0 đến {fmtScore(c.points)})</span></span>
          <Input {...number} max={c.points} value={typed.criteria[c.id]} onChange={(e) => onChange({ ...typed, criteria: { ...typed.criteria, [c.id]: e.target.value } })} />
        </label>
      ))}
      <p className="font-medium" aria-live="polite">Tổng: {points === null ? "chưa đủ" : fmtScore(points)}/{fmtScore(item.maxPoints)}</p>
    </fieldset>
  );
}

/** Points, comment and corrected pages for one question. A draft until the attempt is handed back; afterwards other points need a reason. */
export function GradeForm({ path, item, no, returned, onSaved, onDirty }: {
  /** Of the attempt. */ path: string; item: ResultItem; no: number; returned: boolean; onSaved: () => Promise<void>; onDirty: (no: number, dirty: boolean) => void;
}) {
  const essay = item.type === "ESSAY";
  const [open, setOpen] = useState(essay);
  const [typed, setTyped] = useState(() => typedOf(item));
  const [comment, setComment] = useState(item.comment ?? "");
  const [files, setFiles] = useState<UsedFile[]>(item.marked);
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [saved, setSaved] = useState(false);
  const [base, setBase] = useState(item.gradeVersion); // what this form was filled from
  const { run, pending, error } = useAction();
  const { points, criteria } = given(item, typed);
  const newer = item.gradeVersion > base;
  const ids = (list: UsedFile[]) => list.map((f) => f.id).join();
  const changed = !sameMarks(item, typed) || comment.trim() !== (item.comment ?? "") || ids(files) !== ids(item.marked);
  const dirty = open && (changed || busy); // also while it is being saved
  useEffect(() => { onDirty(no, dirty); return () => onDirty(no, false); }, [no, dirty, onDirty]);
  const asksReason = returned && points !== null && points !== item.points;
  const take = () => { setTyped(typedOf(item)); setComment(item.comment ?? ""); setFiles(item.marked); setBase(item.gradeVersion); };
  const save = () => run(async () => {
    try {
      const { version } = await api<{ version: number }>(`${path}/questions/${item.position}/grade`, { method: "PUT", body: { version: base, points, criteria, comment, fileIds: files.map((f) => f.id), ...(asksReason && { reason }) } });
      setBase(version);
      setReason("");
    } catch (e) {
      if (e instanceof ApiError && e.code === "GRADE_CHANGED") await onSaved();
      throw e;
    }
    await onSaved();
  });
  if (!open) return <Button size="sm" variant="ghost" className="w-fit text-primary" onClick={() => setOpen(true)} aria-label={`Sửa điểm hoặc nhận xét câu ${no}`}>Sửa điểm, nhận xét</Button>;
  return (
    <form className="grid grid-cols-[minmax(0,1fr)] gap-3 rounded-lg border border-primary/40 p-3" aria-label={`Chấm câu ${no}`} onSubmit={async (e) => { e.preventDefault(); setSaved(await save()); }} onChange={() => setSaved(false)}>
      {newer && (
        <div role="alert" className="grid gap-2 rounded-lg bg-warning-soft px-3 py-2">
          <p className="wrap-anywhere">Câu này vừa được chấm ở nơi khác: {fmtScore(item.points)} điểm{item.comment && `, nhận xét “${item.comment}”`}. Phần bạn đang gõ vẫn còn bên dưới.</p>
          <div className="flex flex-wrap gap-2"><Button size="sm" variant="outline" onClick={take}>Dùng bản đang lưu</Button><Button size="sm" variant="outline" onClick={() => setBase(item.gradeVersion)}>Giữ bản tôi gõ</Button></div>
        </div>
      )}
      <PointsInput item={item} no={no} typed={typed} onChange={setTyped} />
      <Field label="Nhận xét" optional><Textarea maxLength={2000} value={comment} onChange={(e) => setComment(e.target.value)} /></Field>
      {essay && <FilesField label="Bài đã chữa (tùy chọn)" files={files} onChange={(change) => { setFiles(change); setSaved(false); }} onBusy={setBusy} pages />}
      {asksReason && <Field label="Lý do đổi điểm"><Input required maxLength={1000} value={reason} onChange={(e) => setReason(e.target.value)} placeholder="Học sinh đọc được lý do này" /></Field>}
      {!newer && <ErrorBox error={error} />}
      <div className="flex flex-wrap items-center gap-3">
        <Button type="submit" disabled={pending || busy || newer || points === null || (!changed && item.points !== null)}>{pending ? "Đang lưu…" : returned ? "Sửa điểm" : "Lưu nháp"}</Button>
        {!essay && <Button variant="ghost" disabled={pending} onClick={() => { take(); setOpen(false); }}>Đóng</Button>}
        <span role="status" className="text-muted-foreground">{saved ? (returned ? "Đã lưu. Học sinh thấy ngay." : "Đã lưu nháp. Học sinh chưa thấy.") : ""}</span>
      </div>
    </form>
  );
}

/** Ends the marking of an attempt with essays. waiting, unsaved: numbers of questions. */
export function HandBack({ path, waiting, unsaved, onDone }: { path: string; waiting: number[]; unsaved: number[]; onDone: () => Promise<void> }) {
  const [asking, setAsking] = useState(false);
  const { run, pending, error } = useAction();
  return (
    <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg bg-warning-soft px-3 py-2">
      <p>{waiting.length > 0 ? `Còn ${waiting.length} câu chờ bạn chấm: ${waiting.join(", ")}.` : unsaved.length > 0 ? `Câu ${unsaved.join(", ")} có phần chưa lưu. Lưu lại rồi trả bài.` : "Đã chấm đủ."} Học sinh chỉ thấy điểm và nhận xét sau khi bạn trả bài.</p>
      <Button disabled={waiting.length > 0 || unsaved.length > 0} onClick={() => setAsking(true)}>Trả bài</Button>
      <ConfirmModal title="Trả bài cho học sinh?" action="Trả bài" open={asking} pending={pending} error={error} onClose={() => setAsking(false)}
        onConfirm={async () => { if (await run(async () => { await api(`${path}/return`, { method: "POST" }); await onDone(); })) setAsking(false); }}>
        <p>Học sinh nhận thông báo và xem được điểm, nhận xét theo thời điểm bạn đã đặt cho bài. Sau đó mỗi lần đổi điểm phải ghi lý do.</p>
      </ConfirmModal>
    </div>
  );
}
