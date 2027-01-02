"use client";
import { useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { Archive, ArchiveRestore, Copy, FileUp, Plus } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Empty, ErrorBox, Field, NativeSelect, Skeleton, useAction } from "@/components/common";
import { EXAM_KIND, STARTED_PLAN } from "@/config/labels";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDate, fmtDateTime } from "@/lib/api";
import { ImportDialog } from "@/features/assessment/importing/import-form";
import { learnerTag } from "@/features/booking/courses";
import type { DraftStatus, DraftSummary, DraftView, ExamKind, Page, PlanCard } from "@/types/api";

/** Creates a draft and opens it. */
export function useCreateDraft() {
  const router = useRouter();
  const act = useAction();
  return {
    ...act,
    create: (body: { planId?: string; subjectCode?: string; levelCode?: string; title?: string; kind?: ExamKind; fromDraftId?: string; fromExamId?: string }) =>
      act.run(async () => {
        const { draft } = await api<DraftView>("/v1/assessments/drafts", { method: "POST", body });
        router.push(`/tutor/exams/drafts/${draft.id}`);
      }),
  };
}

/** Tab "Đề của tôi" of /tutor/exams. */
export function DraftList() {
  const [status, setStatus] = useState<DraftStatus>("ACTIVE");
  const [page, setPage] = useState(0);
  const [creating, setCreating] = useState(false);
  const [importing, setImporting] = useState(false);
  const { data, error, reload } = useLoad<Page<DraftSummary>>(`/v1/assessments/drafts?status=${status}&page=${page}`);
  const { subject, level } = useCatalog();
  const act = useAction();
  const { create, pending, error: createError } = useCreateDraft();
  const pages = data ? Math.ceil(data.total / data.size) : 0;
  const mark = (d: DraftSummary, to: DraftStatus) => act.run(async () => {
    await api(`/v1/assessments/drafts/${d.id}`, { method: "PATCH", body: { revision: d.revision, status: to } });
    await reload();
  });
  return (
    <div className="grid gap-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap gap-2">
          <Button aria-expanded={creating} onClick={() => setCreating(!creating)}><Plus aria-hidden /> Soạn đề mới</Button>
          <Button variant="outline" onClick={() => setImporting(true)}><FileUp aria-hidden /> Nhập đề từ tệp</Button>
        </div>
        <NativeSelect aria-label="Lọc đề" className="w-auto" value={status} onChange={(e) => { setStatus(e.target.value as DraftStatus); setPage(0); }}>
          <option value="ACTIVE">Đề đang dùng</option>
          <option value="ARCHIVED">Đề đã lưu trữ</option>
        </NativeSelect>
      </div>
      {creating && <CreateForm />}
      <ImportDialog open={importing} onClose={() => setImporting(false)} />
      <ErrorBox error={act.error ?? createError} />
      {error && <ErrorBox error={error} onRetry={() => void reload()} />}
      {!data && !error && <><span role="status" className="sr-only">Đang tải đề…</span><Skeleton className="h-16" /><Skeleton className="h-16" /></>}
      {data?.total === 0 && <Empty>{status === "ACTIVE" ? "Bạn chưa soạn đề nào. Bấm “Soạn đề mới” để bắt đầu." : "Chưa có đề nào được lưu trữ."}</Empty>}
      <ul className="grid gap-2">
        {data?.items.map((d) => (
          <li key={d.id} className="flex flex-wrap items-center justify-between gap-3 rounded-xl border bg-white p-3 text-sm">
            <span className="grid min-w-0 gap-0.5">
              <Link href={`/tutor/exams/drafts/${d.id}`} className="font-medium wrap-anywhere text-primary hover:underline">{d.title}</Link>
              <span className="text-muted-foreground">
                {EXAM_KIND[d.kind]} · {subject(d.subjectCode)} {level(d.levelCode)} · {d.questionCount} câu · {d.durationMinutes} phút · sửa {fmtDateTime(d.updatedAt)}
              </span>
            </span>
            <span className="flex flex-wrap gap-2">
              <Button variant="outline" disabled={pending} aria-label={`Nhân bản ${d.title}`} onClick={() => void create({ fromDraftId: d.id })}><Copy aria-hidden /> Nhân bản</Button>
              {status === "ACTIVE"
                ? <Button variant="ghost" disabled={act.pending} aria-label={`Lưu trữ ${d.title}`} onClick={() => void mark(d, "ARCHIVED")}><Archive aria-hidden /> Lưu trữ</Button>
                : <Button variant="ghost" disabled={act.pending} aria-label={`Khôi phục ${d.title}`} onClick={() => void mark(d, "ACTIVE")}><ArchiveRestore aria-hidden /> Khôi phục</Button>}
            </span>
          </li>
        ))}
      </ul>
      {pages > 1 && (
        <div className="flex items-center justify-center gap-2 text-sm">
          <Button variant="outline" disabled={page === 0} onClick={() => setPage(page - 1)}>Trước</Button>
          <span className="tabular-nums">{page + 1}/{pages}</span>
          <Button variant="outline" disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>Sau</Button>
        </div>
      )}
    </div>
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
