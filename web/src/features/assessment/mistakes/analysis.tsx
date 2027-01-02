"use client";
import { useRef, useState } from "react";
import { LoaderCircle, Sparkles } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, Field, useAction } from "@/components/common";
import { MathText } from "@/components/math-text";
import { AiClosed } from "@/features/ai/ai-closed";
import { AiConsentDialog, useAiStatus } from "@/features/ai/ai-consent";
import { blocked } from "@/features/ai/uses";
import { api } from "@/lib/api";
import type { MistakeAnalysis, MistakeAnswer } from "@/types/api";

/** What AI says about one wrong answer, and the way to ask it. The page looks again while one is on its way. */
export function Analysis({ mistake, answer: a, onChange }: { mistake: string; answer: MistakeAnswer; onChange: () => Promise<void> }) {
  const [open, setOpen] = useState(false);
  const [working, setWorking] = useState("");
  const [message, setMessage] = useState("");
  const [consent, setConsent] = useState(false);
  const request = useRef<string | null>(null); // one id for every try to send the same words
  const act = useAction();
  const { data: status, reload } = useAiStatus();
  const running = a.analyses.some((x) => x.status === "RUNNING");
  const edit = (set: (v: string) => void) => (e: { target: { value: string } }) => { request.current = null; set(e.target.value); };
  const ask = () => act.run(async () => {
    request.current ??= crypto.randomUUID();
    await api(`/v1/assessments/mistakes/${mistake}/analyse`, { method: "POST", body: { clientRequestId: request.current, occurrence: { source: a.source, ref: a.ref, item: a.item }, working, message } });
    request.current = null;
    setMessage("");
    setOpen(false);
    await onChange();
    void reload();
  });
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-2">
      <div role="status" className="grid grid-cols-[minmax(0,1fr)] gap-2">{a.analyses.map((x) => <Said key={x.id} x={x} />)}</div>
      {running ? null : !open ? <Button size="sm" variant="outline" className="w-fit" onClick={() => setOpen(true)}><Sparkles aria-hidden /> {a.analyses.length ? "Hỏi AI lần nữa" : "Nhờ AI tìm chỗ sai"}</Button> : (
        <form className="grid gap-3 rounded-md border p-3" onSubmit={(e) => { e.preventDefault(); if (status?.consentRequired) setConsent(true); else void ask(); }}>
          <Field label="Bạn đã làm thế nào?" optional hint="Chép lại các bước, AI sẽ chỉ đúng chỗ sai. Để trống thì AI chỉ đoán được.">
            <Textarea rows={3} maxLength={4000} value={working} onChange={edit(setWorking)} />
          </Field>
          <Field label="Muốn hỏi thêm gì về câu này?" optional><Input maxLength={500} value={message} onChange={edit(setMessage)} /></Field>
          {status && <AiClosed status={status} feature="EXPLAIN">Bạn vẫn luyện lại câu này được.</AiClosed>}
          <ErrorBox error={act.error} />
          <div className="flex flex-wrap gap-2">
            <Button type="submit" size="sm" disabled={act.pending || !status || blocked(status, "EXPLAIN") !== null}>{act.pending ? "Đang gửi…" : "Nhờ AI phân tích"}</Button>
            <Button type="button" size="sm" variant="ghost" disabled={act.pending} onClick={() => setOpen(false)}>Đóng</Button>
          </div>
        </form>
      )}
      <AiConsentDialog role="LEARNER" open={consent} onClose={() => setConsent(false)} onAgreed={() => { setConsent(false); void reload(); void ask(); }} />
    </div>
  );
}

/** A guess is called one: without the learner's own work AI cannot know what they did. */
function Said({ x }: { x: MistakeAnalysis }) {
  if (x.status === "RUNNING") return <p className="flex items-center gap-2"><LoaderCircle className="size-4 animate-spin motion-reduce:animate-none" aria-hidden /> AI đang xem câu này, có thể mất một phút.</p>;
  const f = x.findings;
  if (!f) return <p className="rounded-md bg-warning-soft px-2 py-1.5 text-warning">AI chưa phân tích được. {x.message}</p>;
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-2 rounded-md bg-accent px-3 py-2">
      <p className="flex flex-wrap items-center gap-1.5 text-xs text-muted-foreground"><Sparkles className="size-3.5" aria-hidden /> AI phân tích, có thể sai {x.simulated && <Badge variant="info">Mô phỏng</Badge>}</p>
      <Lines title="Trong bài bạn viết" lines={f.observed} />
      <Lines title="Có thể bạn" lines={f.possible} />
      <Lines title="Cách làm" lines={f.steps} numbered />
      <Lines title="Nên ôn lại" lines={f.review} />
      {f.ask && <p><MathText text={f.ask} /></p>}
    </div>
  );
}

function Lines({ title, lines, numbered }: { title: string; lines: string[]; numbered?: boolean }) {
  if (!lines.length) return null;
  const List = numbered ? "ol" : "ul";
  return <div><p className="font-medium">{title}</p><List className={numbered ? "list-decimal pl-5" : "list-disc pl-5"}>{lines.map((l, i) => <li key={i} className="wrap-anywhere"><MathText text={l} /></li>)}</List></div>;
}
