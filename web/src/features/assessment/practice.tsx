"use client";
import { useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Empty, ErrorBox, Field, NativeSelect, PageTitle, Skeleton, StatusBadge, useAction } from "@/components/common";
import { DIFFICULTY_LABEL, GRADES, PRACTICE_MODE, PRACTICE_STATUS } from "@/config/labels";
import { AiClosed } from "@/features/ai/ai-closed";
import { AiConsentDialog, useAiStatus } from "@/features/ai/ai-consent";
import { useTopics } from "@/features/assessment/topics";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime, fmtScore } from "@/lib/api";
import type { PracticeMode, PracticeProgress, PracticeSession, PracticeView } from "@/types/api";

type Scope = { subject: string; level: string; grade: string };

/** /learner/practice: start a session, go on with an open one, look back. Open to every learner, with or without a tutor. */
export function PracticeHome() {
  const [scope, setScope] = useState<Scope>({ subject: "", level: "", grade: "" });
  const { data: sessions, error, reload } = useLoad<PracticeSession[]>("/v1/assessments/practice");
  const { catalog } = useCatalog();
  // The last session says what this learner practises; the form follows it until something is chosen.
  const last = sessions?.[0];
  const now: Scope = {
    subject: scope.subject || last?.subjectCode || catalog?.subjects[0]?.code || "",
    level: scope.level || last?.levelCode || catalog?.levels[0]?.code || "",
    grade: scope.level ? scope.grade : scope.grade || String(last?.grade ?? ""),
  };
  const open = sessions?.filter((s) => s.status === "IN_PROGRESS" || s.status === "GENERATING") ?? [];
  return (
    <>
      <PageTitle title="Tự luyện" description="Luyện theo chủ đề hoặc thi thử. Kết quả chỉ mình bạn thấy, không tính vào bảng điểm." />
      <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
        {open.length > 0 && <SessionList title="Đang làm dở" sessions={open} />}
        {sessions || error ? <NewSession scope={now} onScope={setScope} /> : <div role="status"><span className="sr-only">Đang tải</span><Skeleton className="h-64 rounded-xl" /></div>}
        <ErrorBox error={error} onRetry={() => void reload()} />
        {sessions && now.subject && now.level && <LookBack scope={now} sessions={sessions} />}
      </div>
    </>
  );
}

function NewSession({ scope, onScope }: { scope: Scope; onScope: (s: Scope) => void }) {
  const router = useRouter();
  const { catalog, error: catalogError } = useCatalog();
  const { data: all, error } = useTopics(scope.subject, scope.level);
  const { data: status, reload: reloadStatus } = useAiStatus();
  const [mode, setMode] = useState<PracticeMode>("PRACTICE");
  const [picked, setPicked] = useState<string[]>([]);
  const [difficulty, setDifficulty] = useState("");
  const [count, setCount] = useState("10");
  const [minutes, setMinutes] = useState("");
  const [consent, setConsent] = useState(false);
  const act = useAction();
  const topics = all?.filter((t) => !scope.grade || !t.grade || t.grade === Number(scope.grade)) ?? [];
  const change = (s: Partial<Scope>) => { setPicked([]); onScope({ ...scope, ...s }); };
  const start = () => act.run(async () => {
    const { session } = await api<PracticeView>("/v1/assessments/practice", { method: "POST", body: {
      mode, subjectCode: scope.subject, levelCode: scope.level, grade: scope.grade ? Number(scope.grade) : null, topicIds: picked,
      difficulty: difficulty ? Number(difficulty) : null, questionCount: Number(count), minutes: mode === "MOCK_EXAM" && minutes ? Number(minutes) : null,
    } });
    router.push(`/learner/practice/${session.id}`);
  });
  return (
    <Card>
      <CardHeader><CardTitle>Đề mới</CardTitle></CardHeader>
      <CardContent>
        <form className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm" onSubmit={(e) => { e.preventDefault(); if (status?.consentRequired) setConsent(true); else void start(); }}>
          <fieldset className="grid gap-2 sm:grid-cols-2">
            <legend className="mb-2 font-medium">Cách làm</legend>
            {([["PRACTICE", "Làm từng câu, biết đúng sai và lời giải ngay."], ["MOCK_EXAM", "Có giờ như bài thật, nộp xong mới thấy đáp án."]] as const).map(([m, hint]) => (
              <label key={m} className="flex cursor-pointer items-start gap-2.5 rounded-lg border p-3 has-checked:border-primary has-checked:bg-accent">
                <input type="radio" name="practice-mode" className="mt-0.5 size-4 shrink-0 accent-primary" checked={mode === m} onChange={() => setMode(m)} />
                <span className="grid gap-0.5"><span className="font-medium">{PRACTICE_MODE[m]}</span><span className="text-muted-foreground">{hint}</span></span>
              </label>
            ))}
          </fieldset>
          <div className="grid gap-3 sm:grid-cols-3">
            <Field label="Môn"><NativeSelect value={scope.subject} onChange={(e) => change({ subject: e.target.value })}>
              {catalog?.subjects.map((s) => <option key={s.code} value={s.code}>{s.name}</option>)}
            </NativeSelect></Field>
            <Field label="Cấp"><NativeSelect value={scope.level} onChange={(e) => change({ level: e.target.value, grade: "" })}>
              {catalog?.levels.map((l) => <option key={l.code} value={l.code}>{l.name}</option>)}
            </NativeSelect></Field>
            <Field label="Lớp"><NativeSelect value={scope.grade} onChange={(e) => change({ level: scope.level, grade: e.target.value })}>
              <option value="">Mọi lớp</option>
              {(GRADES[scope.level] ?? []).map((g) => <option key={g} value={g}>Lớp {g}</option>)}
            </NativeSelect></Field>
          </div>
          <fieldset className="grid gap-2">
            <legend className="mb-2 font-medium">Chủ đề <span className="font-normal text-muted-foreground">(không chọn thì lấy mọi chủ đề)</span></legend>
            {all && topics.length === 0 && <p className="text-muted-foreground">Môn, cấp và lớp này chưa có chủ đề để luyện.</p>}
            <div className="flex flex-wrap gap-2">
              {topics.map((t) => (
                <label key={t.id} className="flex min-h-9 cursor-pointer items-center gap-2 rounded-lg border px-3 py-1.5 has-checked:border-primary has-checked:bg-accent">
                  <input type="checkbox" className="size-4 accent-primary" checked={picked.includes(t.id)} disabled={!picked.includes(t.id) && picked.length >= 20}
                    onChange={(e) => setPicked(e.target.checked ? [...picked, t.id] : picked.filter((x) => x !== t.id))} />
                  <span className="wrap-anywhere">{t.name}</span>
                </label>
              ))}
            </div>
          </fieldset>
          <div className="grid gap-3 sm:grid-cols-3">
            <Field label="Độ khó"><NativeSelect value={difficulty} onChange={(e) => setDifficulty(e.target.value)}>
              <option value="">Trộn dễ, trung bình, khó</option>
              {[1, 2, 3].map((d) => <option key={d} value={d}>{DIFFICULTY_LABEL[d]}</option>)}
            </NativeSelect></Field>
            <Field label="Số câu"><Input type="number" required min={3} max={20} value={count} onChange={(e) => setCount(e.target.value)} /></Field>
            {mode === "MOCK_EXAM" && <Field label="Số phút" optional><Input type="number" min={5} max={180} placeholder={String(Math.max(5, 2 * Number(count)))} value={minutes} onChange={(e) => setMinutes(e.target.value)} /></Field>}
          </div>
          <p className="text-muted-foreground">Lấy câu đã duyệt trong ngân hàng trước, thiếu thì AI soạn thêm.</p>
          {status && <AiClosed status={status} feature="PRACTICE">Đề vẫn tạo được bằng câu có sẵn trong ngân hàng.</AiClosed>}
          <ErrorBox error={act.error ?? error ?? catalogError} />
          <Button type="submit" className="w-fit" disabled={act.pending || topics.length === 0}>{act.pending ? "Đang tạo…" : "Bắt đầu"}</Button>
        </form>
      </CardContent>
      <AiConsentDialog role="LEARNER" open={consent} onClose={() => { setConsent(false); void start(); }} onAgreed={() => { setConsent(false); void reloadStatus(); void start(); }} />
    </Card>
  );
}

function LookBack({ scope, sessions }: { scope: Scope; sessions: PracticeSession[] }) {
  const { subject, level } = useCatalog();
  const query = new URLSearchParams({ subject: scope.subject, level: scope.level, ...(scope.grade && { grade: scope.grade }) });
  const { data, error, reload } = useLoad<PracticeProgress>(`/v1/assessments/practice/progress?${query}`);
  const over = sessions.filter((s) => (s.status === "DONE" || s.status === "FAILED") && s.subjectCode === scope.subject && s.levelCode === scope.level && String(s.grade ?? "") === scope.grade);
  return (
    <section aria-labelledby="look-back" className="grid grid-cols-[minmax(0,1fr)] gap-4">
      <h2 id="look-back" className="text-lg font-semibold text-heading">{subject(scope.subject)} {level(scope.level)}{scope.grade && ` lớp ${scope.grade}`} của bạn</h2>
      <ErrorBox error={error} onRetry={() => void reload()} />
      {data && data.topics.length > 0 && (
        <Card>
          <CardHeader><CardTitle>Theo chủ đề</CardTitle></CardHeader>
          <CardContent className="grid gap-2 text-sm">
            {data.topics.map((t) => (
              <div key={t.topicId} className="grid grid-cols-[minmax(0,1fr)_auto] items-center gap-x-3 gap-y-1 sm:grid-cols-[minmax(0,14rem)_1fr_auto]">
                <span className="wrap-anywhere">{t.topic} {t.weak && <Badge variant="warning">Cần luyện</Badge>}</span>
                <div aria-hidden className="order-last col-span-2 h-2 overflow-hidden rounded-full bg-muted sm:order-none sm:col-span-1"><div className="h-full rounded-full bg-primary" style={{ width: `${t.percent}%` }} /></div>
                <span className="text-right text-muted-foreground tabular-nums">{t.correct}/{t.total} · {fmtScore(t.percent)}%</span>
              </div>
            ))}
            <p className="text-xs text-muted-foreground">Tính từ {data.sessions.length} phiên gần nhất. Câu làm lại thì lấy lần cuối.</p>
          </CardContent>
        </Card>
      )}
      {over.length === 0 ? <Empty>Chưa có phiên nào của môn này. Tạo đề ở trên để bắt đầu.</Empty> : <SessionList title="Đã làm" sessions={over} />}
    </section>
  );
}

function SessionList({ title, sessions }: { title: string; sessions: PracticeSession[] }) {
  const { subject, level } = useCatalog();
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-2">
      <h3 className="font-semibold text-heading">{title}</h3>
      <ul className="grid gap-2">
        {sessions.map((s) => (
          <li key={s.id}>
            <Link href={`/learner/practice/${s.id}`} className="flex flex-wrap items-center justify-between gap-2 rounded-lg border bg-white p-3 text-sm hover:border-primary/50 hover:bg-accent/30">
              <span className="grid min-w-0 gap-0.5">
                <span className="font-medium">{PRACTICE_MODE[s.mode]} · {subject(s.subjectCode)} {level(s.levelCode)}{s.grade && ` lớp ${s.grade}`}</span>
                <span className="text-muted-foreground">{fmtDateTime(s.createdAt)}{s.total > 0 && ` · đã làm ${s.answered}/${s.total} câu`}</span>
              </span>
              {s.status === "DONE" ? <StatusBadge value={s.total > 0 ? [`${s.correctCount}/${s.total} câu đúng`, "success"] : ["Đang đóng đáp án", "secondary"]} /> : <StatusBadge value={PRACTICE_STATUS[s.status]} />}
            </Link>
          </li>
        ))}
      </ul>
    </div>
  );
}
