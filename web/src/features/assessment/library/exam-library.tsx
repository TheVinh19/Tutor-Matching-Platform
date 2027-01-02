"use client";
import { useState } from "react";
import Link from "next/link";
import { Archive, ArchiveRestore, ChartColumn, FileUp, History, Plus } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { ErrorBox, Field, NativeSelect, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { EXAM_KIND, STARTED_PLAN } from "@/config/labels";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDate, fmtDateTime } from "@/lib/api";
import { useCreateDraft } from "../composer/use-create-draft";
import { ImportDialog } from "@/features/assessment/importing/import-form";
import { learnerTag } from "@/features/booking/courses";
import { ExamStats } from "../exam-stats";
import { Uses } from "./question-history";
import { Shelf } from "./shelf";
import type { DraftSummary, ExamKind, PlanCard } from "@/types/api";

const PATH = "/v1/assessments/drafts";

/** Tab "Đề của tôi" of /tutor/exams. */
export function ExamLibrary() {
  const [creating, setCreating] = useState(false);
  const [importing, setImporting] = useState(false);
  const [uses, setUses] = useState<DraftSummary | null>(null);
  const [stats, setStats] = useState<DraftSummary | null>(null);
  const { subject, level } = useCatalog();
  const act = useAction();
  return (
    <>
      <Shelf<DraftSummary> path={PATH} what="đề" name={(d) => d.title} states={[["ARCHIVED", "Đã lưu trữ"]]} empty="Bạn chưa soạn đề nào. Bấm “Soạn đề mới” để bắt đầu." purged="Bài đã giao cho học sinh giữ nguyên."
        tools={() => (
          <>
            <Button aria-expanded={creating} onClick={() => setCreating(!creating)}><Plus aria-hidden /> Soạn đề mới</Button>
            <Button variant="outline" onClick={() => setImporting(true)}><FileUp aria-hidden /> Nhập đề từ tệp</Button>
            {creating && <div className="order-last w-full"><CreateForm /></div>}
            {act.error && <div className="order-last w-full"><ErrorBox error={act.error} /></div>}
          </>
        )}>
        {(d, { bin, menu, star, reload, say }) => {
          const mark = (status: DraftSummary["status"], words: string) => void act.run(async () => { await api(`${PATH}/${d.id}`, { method: "PATCH", body: { revision: d.revision, status } }); await reload(); say(words); });
          return (
            <div className="flex flex-wrap items-center gap-2">
              <span className="grid min-w-0 flex-1 basis-64 gap-0.5">
                {bin ? <span className="font-medium wrap-anywhere">{d.title}</span> : <Link href={`/tutor/exams/drafts/${d.id}`} className="font-medium wrap-anywhere text-primary hover:underline">{d.title}</Link>}
                <span className="text-muted-foreground">
                  {EXAM_KIND[d.kind]} · {subject(d.subjectCode)} {level(d.levelCode)} · {d.questionCount} câu · {d.durationMinutes} phút · sửa {fmtDateTime(d.updatedAt)}{d.exams > 0 && ` · đã giao ${d.exams} bài`}
                </span>
              </span>
              <span className="flex items-center">
                {star}
                {menu([
                  d.status === "ACTIVE" ? { label: "Lưu trữ", icon: Archive, run: () => mark("ARCHIVED", "Đã lưu trữ đề") } : { label: "Khôi phục", icon: ArchiveRestore, run: () => mark("ACTIVE", "Đã khôi phục đề") },
                  d.exams > 0 && { label: "Đã giao ở đâu", icon: History, run: () => setUses(d) },
                  d.exams > 0 && { label: "Thống kê", icon: ChartColumn, run: () => setStats(d) },
                ])}
              </span>
            </div>
          );
        }}
      </Shelf>
      <ImportDialog open={importing} onClose={() => setImporting(false)} />
      <Modal title="Đã giao ở đâu" open={!!uses} onClose={() => setUses(null)}>{uses && <Uses path={`${PATH}/${uses.id}`} />}</Modal>
      <Modal title={`Thống kê: ${stats?.title ?? ""}`} wide full open={!!stats} onClose={() => setStats(null)}>{stats && <ExamStats path={`${PATH}/${stats.id}`} />}</Modal>
    </>
  );
}

/** A draft belongs to a subject and level: taken from one of my periods, or chosen freely for an exam to give later. */
function CreateForm() {
  const { catalog, subject, level } = useCatalog();
  const { data: plans } = useLoad<PlanCard[]>("/v1/bookings/plans/me");
  const started = plans?.filter((p) => STARTED_PLAN.includes(p.status)) ?? [];
  const [kind, setKind] = useState<ExamKind>("PERIODIC");
  const [title, setTitle] = useState("");
  const [planId, setPlanId] = useState("");
  const [subjectCode, setSubjectCode] = useState("");
  const [levelCode, setLevelCode] = useState("");
  const { create, pending, error } = useCreateDraft();
  return (
    <Card>
      <CardHeader><CardTitle>Soạn đề mới</CardTitle></CardHeader>
      <CardContent>
        <form className="grid gap-4 sm:grid-cols-2" onSubmit={(e) => {
          e.preventDefault();
          void create({ kind, title, ...(planId ? { planId } : { subjectCode, levelCode }) });
        }}>
          <Field label="Tiêu đề"><Input required maxLength={200} placeholder="VD: Kiểm tra giữa kỳ Toán 9" value={title} onChange={(e) => setTitle(e.target.value)} /></Field>
          <Field label="Loại bài">
            <NativeSelect value={kind} onChange={(e) => setKind(e.target.value as ExamKind)}>
              {(Object.keys(EXAM_KIND) as ExamKind[]).map((k) => <option key={k} value={k}>{EXAM_KIND[k]}</option>)}
            </NativeSelect>
          </Field>
          <Field label="Soạn cho kỳ học" optional>
            <NativeSelect value={planId} onChange={(e) => setPlanId(e.target.value)}>
              <option value="">Chưa chọn kỳ, tự chọn môn và cấp</option>
              {started.map((p) => <option key={p.id} value={p.id}>{subject(p.subjectCode)} {level(p.levelCode)} · {fmtDate(p.startDate)} → {fmtDate(p.endDate)} · {learnerTag(p)}</option>)}
            </NativeSelect>
          </Field>
          {!planId && (
            <div className="grid grid-cols-2 gap-3">
              <Field label="Môn">
                <NativeSelect required value={subjectCode} onChange={(e) => setSubjectCode(e.target.value)}>
                  <option value="" disabled>Chọn môn</option>
                  {catalog?.subjects.map((s) => <option key={s.code} value={s.code}>{s.name}</option>)}
                </NativeSelect>
              </Field>
              <Field label="Cấp">
                <NativeSelect required value={levelCode} onChange={(e) => setLevelCode(e.target.value)}>
                  <option value="" disabled>Chọn cấp</option>
                  {catalog?.levels.map((l) => <option key={l.code} value={l.code}>{l.name}</option>)}
                </NativeSelect>
              </Field>
            </div>
          )}
          <div className="grid gap-3 sm:col-span-2">
            <ErrorBox error={error} />
            <Button type="submit" className="w-fit" disabled={pending}>{pending ? "Đang tạo…" : "Bắt đầu soạn"}</Button>
          </div>
        </form>
      </CardContent>
    </Card>
  );
}
