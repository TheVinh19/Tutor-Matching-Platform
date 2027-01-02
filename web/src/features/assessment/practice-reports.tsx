"use client";
import { useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Empty, ErrorBox, Skeleton, TabBar, useAction } from "@/components/common";
import { DIFFICULTY_LABEL } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import { useCatalog } from "@/features/tutors/catalog";
import { QuestionText } from "@/features/assessment/composer/question-text";
import type { PracticeReport, PracticeSource } from "@/types/api";

const SOURCE: Record<PracticeSource, string> = { AI: "AI soạn", BANK: "Ngân hàng", EXAM: "Từ bài kiểm tra", HOMEWORK: "Từ bài tập" };

/** Questions learners reported while practising. Who reported them is not shown, and the API does not tell either. */
export function PracticeReports() {
  const [tab, setTab] = useState<"open" | "done">("open");
  const { subject, level } = useCatalog();
  const { data, error, reload } = useLoad<PracticeReport[]>(`/v1/assessments/admin/practice-reports?resolved=${tab === "done"}`);
  const act = useAction();
  const resolve = (r: PracticeReport, withdraw: boolean) => act.run(async () => {
    await api(`/v1/assessments/admin/practice-reports/${r.id}/resolve`, { method: "POST", body: { withdraw } });
    await reload();
  });
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-3 text-sm">
      <TabBar tabs={[["open", "Chờ xử lý"], ["done", "Đã xử lý"]]} value={tab} onChange={setTab} />
      <ErrorBox error={error ?? act.error} onRetry={error ? () => void reload() : undefined} />
      {!data && !error && <div role="status"><span className="sr-only">Đang tải</span><Skeleton className="h-24 rounded-xl" /></div>}
      {data?.length === 0 && <Empty>{tab === "open" ? "Không có câu nào đang bị báo sai." : "Chưa có câu nào được xử lý."}</Empty>}
      <ul className="grid gap-2">
        {data?.map((r) => (
          <li key={r.id} className="grid grid-cols-[minmax(0,1fr)] gap-2 rounded-lg border p-3">
            <div className="flex flex-wrap items-center gap-2 text-xs text-muted-foreground">
              <Badge variant={r.source === "AI" ? "info" : "outline"}>{SOURCE[r.source]}</Badge>
              <span>{subject(r.subjectCode)} {level(r.levelCode)} · {r.topic} · {DIFFICULTY_LABEL[r.difficulty]} · báo lúc {fmtDateTime(r.reportedAt)}</span>
            </div>
            <p className="wrap-anywhere"><span className="font-medium">Lý do:</span> {r.reason}</p>
            <QuestionText q={r} answers />
            {!r.resolvedAt && (
              <div className="flex flex-wrap gap-2">
                <Button size="sm" variant="outline" disabled={act.pending} onClick={() => void resolve(r, false)}>{r.source === "BANK" ? "Câu không sai" : "Đã xem"}</Button>
                {r.source === "BANK" && <Button size="sm" variant="destructive" disabled={act.pending} onClick={() => void resolve(r, true)}>Gỡ khỏi ngân hàng</Button>}
              </div>
            )}
          </li>
        ))}
      </ul>
    </div>
  );
}
