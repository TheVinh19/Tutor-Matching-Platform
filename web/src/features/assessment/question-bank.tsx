"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Textarea } from "@/components/ui/textarea";
import { Empty, ErrorBox, Loading, NativeSelect, PageTitle, ReasonAction, StatusBadge, TabBar, useAction } from "@/components/common";
import { DIFFICULTY_LABEL, QUESTION_ORIGIN, QUESTION_STATUS } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { useUrlState } from "@/hooks/use-url-state";
import { api, fmtDate } from "@/lib/api";
import { useCatalog } from "@/features/tutors/catalog";
import { LETTERS, QuestionText } from "@/features/assessment/composer/question-text";
import { QuestionForm } from "@/features/assessment/question-form";
import { PracticeReports } from "@/features/assessment/practice-reports";
import { TopicManager } from "@/features/assessment/topic-manager";
import type { Question, QuestionStatus } from "@/types/api";

const CSV_HEADER = "subject,level,topic,difficulty,content,a,b,c,d,correct,explanation,source";

/** /admin/questions: the shared bank (P16) and the topic catalogue it is sorted by. */
export function QuestionBank() {
  const [tab, setTab] = useUrlState<"questions" | "topics" | "reports">("tab", "questions", (v) => v === "topics" || v === "reports");
  return (
    <>
      <PageTitle title="Ngân hàng câu hỏi" description="Nguồn câu đã duyệt để gia sư lấy vào đề và học sinh tự luyện. Câu riêng của gia sư không vào đây." />
      <TabBar tabs={[["questions", "Câu hỏi"], ["topics", "Chủ đề"], ["reports", "Câu bị báo sai"]]} value={tab} onChange={setTab} />
      {tab === "questions" ? <Questions /> : tab === "topics" ? <TopicManager /> : <PracticeReports />}
    </>
  );
}

/** Write, import CSV (all or nothing), review pending questions. */
function Questions() {
  const { catalog, subject, level } = useCatalog();
  const [status, setStatus] = useUrlState<QuestionStatus | "">("trang-thai", "", (v) => Object.hasOwn(QUESTION_STATUS, v));
  const [subjectCode, setSubjectCode] = useUrlState<string>("mon", "", (v) => !catalog || catalog.subjects.some((s) => s.code === v));
  const [levelCode, setLevelCode] = useUrlState<string>("cap", "", (v) => !catalog || catalog.levels.some((l) => l.code === v));
  const [panel, setPanel] = useState<"" | "new" | "import">("");
  const query = new URLSearchParams(Object.entries({ status, subject: subjectCode, level: levelCode }).filter(([, v]) => v)).toString();
  const { data, error, reload } = useLoad<Question[]>(`/v1/assessments/admin/questions${query ? `?${query}` : ""}`);
  const act = useAction();
  const review = (q: Question, verb: "approve" | "reject", note?: string) =>
    act.run(async () => { await api(`/v1/assessments/admin/questions/${q.id}/${verb}`, { method: "POST", body: { note: note ?? null } }); await reload(); });

  return (
    <>
      <div className="mb-4 flex gap-2">
        <Button aria-expanded={panel === "new"} variant="outline" onClick={() => setPanel(panel === "new" ? "" : "new")}>Soạn câu</Button>
        <Button aria-expanded={panel === "import"} variant="outline" onClick={() => setPanel(panel === "import" ? "" : "import")}>Nhập CSV</Button>
      </div>
      {panel === "new" && (
        <Card className="mb-4">
          <CardHeader><CardTitle>Soạn câu hỏi</CardTitle></CardHeader>
          <CardContent><QuestionForm endpoint="/v1/assessments/admin/questions" onSaved={() => void reload()} /></CardContent>
        </Card>
      )}
      {panel === "import" && <ImportCsv onDone={() => void reload()} />}

      <div className="mb-3 flex flex-wrap gap-2">
        <NativeSelect aria-label="Lọc trạng thái" className="w-40" value={status} onChange={(e) => setStatus(e.target.value as QuestionStatus | "")}>
          <option value="">Mọi trạng thái</option>
          {(Object.keys(QUESTION_STATUS) as QuestionStatus[]).map((s) => <option key={s} value={s}>{QUESTION_STATUS[s][0]}</option>)}
        </NativeSelect>
        <NativeSelect aria-label="Lọc môn" className="w-40" value={subjectCode} onChange={(e) => setSubjectCode(e.target.value)}>
          <option value="">Mọi môn</option>
          {catalog?.subjects.map((s) => <option key={s.code} value={s.code}>{s.name}</option>)}
        </NativeSelect>
        <NativeSelect aria-label="Lọc cấp" className="w-40" value={levelCode} onChange={(e) => setLevelCode(e.target.value)}>
          <option value="">Mọi cấp</option>
          {catalog?.levels.map((l) => <option key={l.code} value={l.code}>{l.name}</option>)}
        </NativeSelect>
        {data && <span className="self-center text-sm text-muted-foreground">{data.length}{data.length === 200 && "+"} câu</span>}
      </div>
      <ErrorBox error={error} onRetry={reload} />
      <ErrorBox error={act.error} />
      {!data && !error && <Loading className="h-40" />}
      {data?.length === 0 && <Empty>Không có câu hỏi nào khớp bộ lọc.</Empty>}
      <ul className="grid gap-2">
        {data?.map((q) => (
          <li key={q.id} className="grid gap-1.5 rounded-lg border p-3 text-sm">
            <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-muted-foreground">
              <span>{subject(q.subjectCode)} {level(q.levelCode)} · {q.topic} · {DIFFICULTY_LABEL[q.difficulty]} · {QUESTION_ORIGIN[q.origin] ?? q.origin} · {fmtDate(q.createdAt)}</span>
              <StatusBadge value={QUESTION_STATUS[q.status]} />
            </div>
            <QuestionText q={{ ...q, options: LETTERS.map((l) => q[`option${l}`]) }} answers />
            {q.source && <p className="text-xs text-muted-foreground">Nguồn: {q.source}</p>}
            {q.reviewNote && <p className="text-xs text-muted-foreground">Ghi chú duyệt: {q.reviewNote}</p>}
            {q.status === "PENDING" && (
              <div className="flex flex-wrap gap-2">
                <Button size="sm" disabled={act.pending} onClick={() => review(q, "approve")}>Duyệt</Button>
                <ReasonAction label="Từ chối" variant="destructive" placeholder="Lý do từ chối" onSubmit={(r) => review(q, "reject", r)} />
              </div>
            )}
          </li>
        ))}
      </ul>
    </>
  );
}

function ImportCsv({ onDone }: { onDone: () => void }) {
  const [csv, setCsv] = useState("");
  const [imported, setImported] = useState<number | null>(null);
  const act = useAction();
  return (
    <Card className="mb-4">
      <CardHeader><CardTitle>Nhập câu hỏi từ CSV</CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <p className="text-muted-foreground">
          Dòng đầu là tiêu đề <code className="rounded bg-muted px-1">{CSV_HEADER}</code>. Mã môn/cấp và tên chủ đề theo danh mục, độ khó 1–3, đáp án đúng A–D.
          Có dòng lỗi thì không nhập dòng nào. Tối đa 1000 câu mỗi lần; câu nhập vào được duyệt luôn.
        </p>
        <input type="file" accept=".csv,text/csv" aria-label="Chọn tệp CSV" className="text-sm"
          onChange={async (e) => { const file = e.target.files?.[0]; if (file) setCsv(await file.text()); }} />
        <Textarea aria-label="Nội dung CSV" className="min-h-40 font-mono text-xs" placeholder={`${CSV_HEADER}\nTOAN,THCS,Hệ phương trình bậc nhất hai ẩn,1,"Nghiệm của x+y=2, x-y=0?","(1;1)","(2;0)","(0;2)","(1;-1)",A,Cộng hai phương trình,Tự soạn`}
          value={csv} onChange={(e) => { setCsv(e.target.value); setImported(null); }} />
        <ErrorBox error={act.error} />
        {imported !== null && <p className="text-primary">Đã nhập {imported} câu.</p>}
        <Button className="w-fit" disabled={act.pending || !csv.trim()} onClick={() => act.run(async () => {
          const r = await api<{ imported: number }>("/v1/assessments/admin/questions/import", { method: "POST", body: { csv } });
          setImported(r.imported);
          setCsv("");
          onDone();
        })}>Nhập</Button>
      </CardContent>
    </Card>
  );
}

