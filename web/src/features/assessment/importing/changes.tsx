"use client";
import { useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { ErrorBox, Loading, useAction } from "@/components/common";
import { plainBody } from "@/features/assessment/composer/body";
import { QuestionText } from "@/features/assessment/composer/question-text";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";
import type { ExamImport, ImportChange, ImportChanges, ImportedQuestion } from "@/types/api";

const WHAT: Record<ImportChange["change"], [string, string]> = {
  ADDED: ["Câu mới", "Thêm câu này vào đề"], CHANGED: ["Đọc khác lần trước", "Thay câu trong đề bằng bản mới"],
  REMOVED: ["Không còn trong lần đọc này", "Xóa câu khỏi đề"], DELETED: ["Bạn đã xóa câu này", "Đưa câu trở lại đề"],
};

/** What a new reading would change in a draft the tutor has worked on. */
export function Changes({ view, onDone }: { view: ExamImport; onDone: (now: ExamImport) => void }) {
  const { data, error, reload } = useLoad<ImportChanges>(`/v1/assessments/imports/${view.id}/changes?no=${view.read.no}`);
  const [turned, setTurned] = useState<string[]>([]); // where the tutor wants something else than proposed
  const act = useAction();
  if (error) return <ErrorBox error={error} onRetry={reload} />;
  if (!data) return <Loading className="h-64" />;
  const on = (c: ImportChange) => c.chosen !== turned.includes(c.key);
  const accept = data.items.filter(on).map((c) => c.key);
  const save = () => act.run(async () => {
    try {
      onDone(await api<ExamImport>(`/v1/assessments/imports/${view.id}/apply`, { method: "POST", body: { revision: data.revision, readNo: data.readNo, accept } }));
    } catch (e) {
      void reload(); // the draft or the file is not as shown
      throw e;
    }
  });
  return (
    <section aria-labelledby="changes" className="grid grid-cols-[minmax(0,1fr)] gap-4">
      <div>
        <h2 id="changes" className="text-lg font-semibold text-heading">Thay đổi sau khi đọc lại ({data.items.length})</h2>
        <p className="text-sm text-muted-foreground">Câu bạn đã sửa hoặc đã xóa được giữ như bạn để, trừ khi bạn chọn khác. Bản hiện tại được lưu vào Phiên bản trước khi thay.</p>
      </div>
      <ul className="grid grid-cols-[minmax(0,1fr)] gap-3">
        {data.items.map((c) => (
          <li key={c.key} className="grid grid-cols-[minmax(0,1fr)] gap-3 rounded-xl border bg-white p-4 text-sm">
            <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
              <span className="font-semibold text-heading">{c.position ? `Câu ${c.position}` : `Câu ${(c.after ?? c.before)!.no} trong tệp`}</span>
              <span className="text-muted-foreground">{WHAT[c.change][0]}</span>
              {c.edited && c.change !== "DELETED" && <Badge variant="warning">Bạn đã sửa</Badge>}
              <label className="ml-auto flex min-h-9 items-center gap-2">
                <input type="checkbox" className="size-4" checked={on(c)} onChange={() => setTurned((now) => (now.includes(c.key) ? now.filter((k) => k !== c.key) : [...now, c.key]))} />
                {WHAT[c.change][1]}
              </label>
            </div>
            <div className={c.change === "CHANGED" ? "grid gap-3 sm:grid-cols-2" : "grid"}>
              {c.change !== "ADDED" && c.change !== "DELETED" && <Side title="Lần đọc trước" q={c.before!} />}
              {c.after && <Side title="Lần đọc này" q={c.after} />}
            </div>
          </li>
        ))}
      </ul>
      <ErrorBox error={act.error} />
      <Button className="w-fit" disabled={act.pending} onClick={() => void save()}>{act.pending ? "Đang lưu…" : accept.length > 0 ? `Nhận ${accept.length} thay đổi` : "Giữ đề như hiện tại"}</Button>
    </section>
  );
}

function Side({ title, q }: { title: string; q: ImportedQuestion }) {
  const short = q.type === "SHORT_ANSWER";
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] content-start gap-2 rounded-lg bg-muted/50 p-3">
      <span className="text-xs text-muted-foreground">{title}</span>
      <QuestionText answers q={{ type: q.type, content: q.content, explanation: q.explanation, body: {
        ...plainBody(q.options, short ? null : q.correct), format: "RICH", accepted: short && q.correct ? [{ kind: "TEXT", value: q.correct, tolerance: null, matchCase: false, spaces: null }] : [],
      } }} />
    </div>
  );
}
