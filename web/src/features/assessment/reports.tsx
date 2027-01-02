"use client";
import { useEffect, useState } from "react";
import { LoaderCircle, Sparkles } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { Empty, ErrorBox, Skeleton, StatusBadge, useAction } from "@/components/common";
import { REPORT_SECTION, REPORT_STATUS, TREND } from "@/config/labels";
import { AiClosed } from "@/features/ai/ai-closed";
import { AiConsentDialog, useAiStatus } from "@/features/ai/ai-consent";
import { blocked } from "@/features/ai/uses";
import { filled, publishProblem, type ReportTexts } from "@/features/assessment/reporting";
import { useLoad } from "@/hooks/use-load";
import { api, ApiError, fmtDateTime, fmtScore } from "@/lib/api";
import type { LearningReport, ReportSection } from "@/types/api";

const POLL_MS = 2000;
const SECTIONS = Object.keys(REPORT_SECTION) as ReportSection[];
const titleOf = (r: LearningReport) => r.metrics.exams.map((e) => e.exam.title).join(" → ");

/** Reports of the period and its renewals. The tutor writes them about the chosen exams; the learner reads what is published. */
export function Reports({ planId, base, chosen }: { planId: string; base: "/learner" | "/tutor"; chosen: string[] }) {
  const { data, error, reload } = useLoad<LearningReport[]>(`/v1/assessments/plans/${planId}/reports`);
  return (
    <section aria-labelledby="reports" className="grid grid-cols-[minmax(0,1fr)] gap-4">
      <h2 id="reports" className="text-lg font-semibold text-heading">Báo cáo của gia sư</h2>
      {base === "/tutor" && <NewReport planId={planId} chosen={chosen} onCreated={reload} />}
      {error ? <ErrorBox error={error} onRetry={() => void reload()} />
        : !data ? <div role="status"><span className="sr-only">Đang tải báo cáo</span><Skeleton className="h-24 rounded-xl" /></div>
          : data.length === 0 ? <Empty>{base === "/tutor" ? "Chưa có báo cáo nào. Chọn bài ở trên rồi soạn báo cáo đầu tiên." : "Gia sư chưa gửi báo cáo nào. Số liệu ở trên có ngay sau mỗi bài nộp."}</Empty>
            : data.map((r) => (base === "/tutor" ? <Editor key={r.id} report={r} /> : <Published key={r.id} report={r} />))}
    </section>
  );
}

function NewReport({ planId, chosen, onCreated }: { planId: string; chosen: string[]; onCreated: () => Promise<void> }) {
  const { data: status, reload } = useAiStatus();
  const [consent, setConsent] = useState(false);
  const { pending, error, run } = useAction();
  const create = (useAi: boolean) => run(async () => {
    await api(`/v1/assessments/plans/${planId}/reports`, { method: "POST", body: { examIds: chosen, useAi } });
    await onCreated();
    void reload();
  });
  const many = chosen.length > 1 ? `so sánh ${chosen.length} bài đang chọn` : "phân tích bài đang chọn";
  return (
    <Card>
      <CardContent className="grid gap-3 text-sm">
        <p>{chosen.length === 0 ? "Chọn ít nhất một bài ở trên để soạn báo cáo." : `Báo cáo ${many}. Học sinh chỉ thấy sau khi bạn công bố.`}</p>
        <ErrorBox error={error} />
        <div className="flex flex-wrap gap-2">
          <Button disabled={pending || chosen.length === 0 || !status || blocked(status, "REPORT") !== null}
            onClick={() => { if (status?.consentRequired) setConsent(true); else void create(true); }}><Sparkles aria-hidden /> Nhờ AI viết nháp</Button>
          <Button variant="outline" disabled={pending || chosen.length === 0} onClick={() => void create(false)}>Tự viết</Button>
        </div>
        {status && <AiClosed status={status} feature="REPORT">Bạn vẫn tự viết và công bố báo cáo như thường.</AiClosed>}
      </CardContent>
      <AiConsentDialog role="TUTOR" open={consent} onClose={() => setConsent(false)} onAgreed={() => { setConsent(false); void reload(); void create(true); }} />
    </Card>
  );
}

/** Numbers as they were when the report was made. */
function Numbers({ report: { metrics } }: { report: LearningReport }) {
  return (
    <ul className="grid gap-1 text-sm sm:grid-cols-2">
      {metrics.topics.map((t) => (
        <li key={`${t.topic} ${t.grade}`} className="min-w-0 wrap-anywhere">
          <span className="font-medium">{t.topic}</span>{" "}
          <span className="tabular-nums">{t.cells.map((c) => (c ? `${fmtScore(c.percent)}%` : "—")).join(" → ")}</span>
          {t.trend !== "NOT_COMPARABLE" && <span className="text-muted-foreground"> · {TREND[t.trend]}</span>}
        </li>
      ))}
    </ul>
  );
}

function Published({ report }: { report: LearningReport }) {
  return (
    <Card>
      <CardHeader>
        <CardTitle className="wrap-anywhere">{titleOf(report)}</CardTitle>
        <p className="text-sm text-muted-foreground">Gửi lúc {fmtDateTime(report.publishedAt)}</p>
      </CardHeader>
      <CardContent className="grid gap-4 text-sm">
        <Numbers report={report} />
        <Texts texts={report.content ?? {}} />
      </CardContent>
    </Card>
  );
}

function Texts({ texts }: { texts: ReportTexts }) {
  return SECTIONS.filter((s) => texts[s]).map((s) => (
    <div key={s} className="grid gap-1"><h3 className="font-medium text-heading">{REPORT_SECTION[s]}</h3><p className="whitespace-pre-line wrap-anywhere">{texts[s]}</p></div>
  ));
}

/** One report of the tutor: numbers, the text of AI, and beside it the tutor's own, which is the only one that can be published. */
function Editor({ report: first }: { report: LearningReport }) {
  const [report, setReport] = useState(first);
  const [loaded, setLoaded] = useState(first);
  if (first !== loaded) { // the list was loaded again: new numbers and task, but what the tutor is typing stays
    setLoaded(first);
    setReport(first);
  }
  const [texts, setTexts] = useState<ReportTexts>(first.tutorContent ?? {});
  const [sections, setSections] = useState<ReportSection[]>(first.sections ?? []);
  const [mock, setMock] = useState(false); // the server asks whether sample text may go out
  const [saved, setSaved] = useState(false);
  const { pending, error, run } = useAction();
  const path = `/v1/assessments/reports/${report.id}`;
  const running = report.task?.status === "RUNNING";
  useEffect(() => {
    if (!running) return;
    const timer = setInterval(() => void api<LearningReport>(path).then(setReport).catch(() => {}), POLL_MS); // a lost look is made up by the next
    return () => clearInterval(timer);
  }, [running, path]);

  const save = async () => setReport(await api<LearningReport>(path, { method: "PATCH", body: { tutorContent: Object.fromEntries(SECTIONS.map((s) => [s, texts[s] ?? ""])), sections } }));
  const publish = (acceptMock: boolean) => run(async () => {
    const problem = publishProblem(texts, sections);
    if (problem) throw new Error(problem);
    await save();
    try {
      setReport(await api<LearningReport>(`${path}/publish`, { method: "POST", body: { acceptMock } }));
      setMock(false);
    } catch (e) {
      if (!(e instanceof ApiError && e.code === "MOCK_CONTENT")) throw e;
      setMock(true);
    }
  });
  const change = (section: ReportSection, text: string) => { setSaved(false); setTexts((t) => ({ ...t, [section]: text })); };

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex flex-wrap items-center gap-2 wrap-anywhere">{titleOf(report)} <StatusBadge value={REPORT_STATUS[report.status]} /></CardTitle>
        {report.publishedAt && <p className="text-sm text-muted-foreground">Công bố lúc {fmtDateTime(report.publishedAt)}</p>}
      </CardHeader>
      <CardContent className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm">
        <Numbers report={report} />
        {report.scoresChanged && (
          <div className="flex flex-wrap items-center justify-between gap-2 rounded-lg bg-warning-soft px-3 py-2">
            <span>{report.status === "PUBLISHED" ? "Điểm đã thay đổi sau khi công bố. Học sinh vẫn thấy số liệu cũ." : "Điểm đã thay đổi sau khi soạn báo cáo."}</span>
            <Button size="sm" variant="outline" disabled={pending} onClick={() => void run(async () => setReport(await api<LearningReport>(`${path}/refresh`, { method: "POST" })))}>Cập nhật số liệu</Button>
          </div>
        )}
        {report.status === "PUBLISHED" ? (
          <>
            <Texts texts={report.content ?? {}} />
            <ErrorBox error={error} />
            <Button variant="outline" className="w-fit" disabled={pending} onClick={() => void run(async () => setReport(await api<LearningReport>(`${path}/unpublish`, { method: "POST" })))}>
              Thu hồi để sửa
            </Button>
          </>
        ) : (
          <div className="grid grid-cols-[minmax(0,1fr)] gap-4 lg:grid-cols-2">
            <AiSide report={report} onReport={setReport} onUse={(ai) => { setSaved(false); setTexts((t) => filled(t, ai)); }} />
            <form className="grid content-start gap-3" onSubmit={(e) => { e.preventDefault(); void run(save).then(setSaved); }}>
              <h3 className="font-semibold text-heading">Nhận xét của bạn</h3>
              {SECTIONS.map((s) => (
                <div key={s} className="grid gap-1.5">
                  <div className="flex items-center justify-between gap-2">
                    <label htmlFor={`${report.id}-${s}`} className="font-medium">{REPORT_SECTION[s]}</label>
                    <label className="flex min-h-9 items-center gap-2">
                      <input type="checkbox" className="size-4 accent-primary" checked={sections.includes(s)}
                        onChange={(e) => { setSaved(false); setSections(e.target.checked ? [...sections, s] : sections.filter((x) => x !== s)); }} />
                      Chia sẻ
                    </label>
                  </div>
                  <Textarea id={`${report.id}-${s}`} maxLength={4000} rows={3} value={texts[s] ?? ""} onChange={(e) => change(s, e.target.value)} />
                </div>
              ))}
              <ErrorBox error={error} />
              {!!report.closedExamIds?.length && (
                <p className="rounded-lg bg-warning-soft px-3 py-2">
                  Bạn đang đóng đáp án của {report.metrics.exams.filter((e) => report.closedExamIds!.includes(e.exam.id)).map((e) => `"${e.exam.title}"`).join(", ")}.
                  Học sinh không thấy điểm theo chủ đề của bài đó. Nhận xét bạn viết vẫn hiện.
                </p>
              )}
              {mock && (
                <div role="alert" className="grid gap-2 rounded-lg bg-warning-soft px-3 py-2 text-warning">
                  Nhận xét còn chữ mẫu [Mock] của AI mô phỏng.
                  <Button type="button" size="sm" variant="outline" className="w-fit" disabled={pending} onClick={() => void publish(true)}>Vẫn công bố</Button>
                </div>
              )}
              <div className="flex flex-wrap items-center gap-2">
                <Button type="button" disabled={pending} onClick={() => void publish(false)}>Công bố</Button>
                <Button type="submit" variant="outline" disabled={pending}>Lưu nháp</Button>
                {saved && <span role="status" className="text-success">Đã lưu</span>}
              </div>
            </form>
          </div>
        )}
      </CardContent>
    </Card>
  );
}

function AiSide({ report, onReport, onUse }: { report: LearningReport; onReport: (r: LearningReport) => void; onUse: (ai: NonNullable<LearningReport["aiContent"]>) => void }) {
  const [instruction, setInstruction] = useState("");
  const { pending, error, run } = useAction();
  const { task, aiContent: ai } = report;
  const running = task?.status === "RUNNING";
  return (
    <div className="grid content-start gap-3 rounded-lg bg-accent p-3">
      <h3 className="flex flex-wrap items-center gap-2 font-semibold text-heading"><Sparkles className="size-4" aria-hidden /> Phân tích của AI {ai?.simulated && <Badge variant="info">Mô phỏng</Badge>}</h3>
      {report.enoughData === false ? <p>Chưa đủ dữ liệu để AI nhận xét: cần ít nhất một chủ đề có từ 4 câu trong mỗi bài. Bạn vẫn tự viết được.</p> : (
        <>
          {running && <p role="status" className="flex items-center gap-2"><LoaderCircle className="size-4 animate-spin motion-reduce:animate-none" aria-hidden /> AI đang viết, có thể mất tới 3 phút…</p>}
          {task?.status === "FAILED" && <p role="alert" className="text-destructive">{task.message}</p>}
          {ai && (
            <>
              <Findings title={REPORT_SECTION.STRENGTHS} items={ai.strengths} />
              <Findings title={REPORT_SECTION.WEAKNESSES} items={ai.weaknesses} />
              {ai.advice.length > 0 && <div><p className="font-medium">{REPORT_SECTION.ADVICE}</p><ul className="list-disc pl-5">{ai.advice.map((a) => <li key={a}>{a}</li>)}</ul></div>}
              <div><p className="font-medium">{REPORT_SECTION.SUMMARY}</p><p className="wrap-anywhere">{ai.summary}</p></div>
              <Button variant="outline" className="w-fit" disabled={running} onClick={() => onUse(ai)}>Chép vào mục còn trống</Button>
            </>
          )}
          <form className="grid gap-2" onSubmit={(e) => {
            e.preventDefault();
            void run(async () => {
              await api(`/v1/assessments/reports/${report.id}/ai-rewrite`, { method: "POST", body: { clientRequestId: crypto.randomUUID(), instruction } });
              onReport(await api<LearningReport>(`/v1/assessments/reports/${report.id}`));
              setInstruction("");
            });
          }}>
            <Input aria-label="Yêu cầu cho AI, không bắt buộc" maxLength={500} placeholder="VD: Viết ngắn hơn, tập trung vào Hình học" value={instruction} onChange={(e) => setInstruction(e.target.value)} />
            <ErrorBox error={error} />
            <Button type="submit" variant="outline" className="w-fit" disabled={pending || running}>{ai ? "AI viết lại" : "Nhờ AI viết"}</Button>
          </form>
        </>
      )}
    </div>
  );
}

function Findings({ title, items }: { title: string; items: NonNullable<LearningReport["aiContent"]>["strengths"] }) {
  if (items.length === 0) return null;
  return (
    <div>
      <p className="font-medium">{title}</p>
      <ul className="list-disc pl-5">
        {items.map((f, i) => <li key={i} className="wrap-anywhere"><b className="font-medium">{f.topic}.</b> {f.text} <span className="text-xs text-muted-foreground">Căn cứ: {f.evidence.join("; ")}</span></li>)}
      </ul>
    </div>
  );
}
