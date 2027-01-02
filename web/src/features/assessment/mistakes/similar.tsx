"use client";
import { useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { Sparkles } from "lucide-react";
import { Button } from "@/components/ui/button";
import { ErrorBox, useAction } from "@/components/common";
import { AiClosed } from "@/features/ai/ai-closed";
import { AiConsentDialog, useAiStatus } from "@/features/ai/ai-consent";
import { blocked } from "@/features/ai/uses";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";
import { practiceNews } from "./news";
import { PractiseNews, type News } from "./practise-news";
import { usePractise } from "./practise";
import type { MistakeAnswer, MistakePractice, PracticeView, SimilarFor } from "@/types/api";

type Occurrence = Pick<MistakeAnswer, "source" | "ref" | "item">;

/** Five questions like this one, from AI or the bank. again: also this question itself, for a page that has no button for it. */
export function SimilarButtons({ mistake, occurrence: { source, ref, item }, ai = true, again }: { mistake: string; occurrence: Occurrence; ai?: boolean; again?: boolean }) {
  const router = useRouter();
  const [news, setNews] = useState<News | null>(null);
  const [consent, setConsent] = useState(false);
  const request = useRef<string | null>(null);
  const act = useAction();
  const practise = usePractise((text, href) => setNews({ text, href }));
  const { data: status, reload } = useAiStatus();
  const start = (from: "AI" | "BANK") => act.run(async () => {
    if (from === "AI") request.current ??= crypto.randomUUID();
    const made = await api<MistakePractice>(`/v1/assessments/mistakes/${mistake}/similar`, { method: "POST",
      body: { clientRequestId: from === "AI" ? request.current : crypto.randomUUID(), occurrence: { source, ref, item }, from } });
    request.current = null;
    const href = `/learner/practice/${made.sessionId}`, said = practiceNews(made);
    if (said) setNews({ text: said, href });
    else router.push(href);
  });
  const busy = act.pending || practise.pending;
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-2">
      <ErrorBox error={act.error ?? practise.error} />
      <PractiseNews news={news} />
      <div className="flex flex-wrap gap-2">
        {again && <Button disabled={busy} onClick={() => void practise.start([mistake])}>Luyện lại câu này</Button>}
        {ai && <Button variant="outline" disabled={busy || !status || blocked(status, "PRACTICE") !== null} onClick={() => { if (status?.consentRequired) setConsent(true); else void start("AI"); }}><Sparkles aria-hidden /> 5 câu tương tự</Button>}
        <Button variant="outline" disabled={busy} onClick={() => void start("BANK")}>Câu cùng chủ đề trong ngân hàng</Button>
      </div>
      {ai && status && <AiClosed status={status} feature="PRACTICE">Bạn vẫn lấy câu từ ngân hàng được.</AiClosed>}
      <AiConsentDialog role="LEARNER" open={consent} onClose={() => setConsent(false)} onAgreed={() => { setConsent(false); void reload(); void start("AI"); }} />
    </div>
  );
}

/** On the page of such a session: which question it is for and what it counts as. Nothing while the answers of that question are closed. */
export function SimilarBanner({ view: { session: s, questions } }: { view: PracticeView }) {
  const { data, reload } = useLoad<SimilarFor>(`/v1/assessments/mistakes/similar/${s.id}`);
  const reported = questions.filter((q) => !q.closed && q.reported).length;
  const first = useRef(true);
  useEffect(() => {
    if (first.current) first.current = false;
    else void reload();
  }, [s.status, reported, reload]);
  if (!data) return s.status === "FAILED" ? <Link href="/learner/mistakes" className="text-sm text-primary hover:underline">Về sổ tay lỗi sai</Link> : null;
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-2 rounded-lg border bg-white px-3 py-2 text-sm">
      <p>Câu tương tự <Link href={`/learner/mistakes/${data.key}`} className="text-primary hover:underline">câu trong sổ tay</Link>{data.title && <> của bài <span className="font-medium wrap-anywhere">{data.title}</span></>}.{" "}
        {s.status === "DONE" && (data.outcome === "RIGHT" ? `Đúng ${data.right}/${data.total} câu: tính là một lần làm đúng câu đó.` : data.outcome === "WRONG" ? `Đúng ${data.right}/${data.total} câu: tính là một lần làm sai câu đó. Cần đúng từ 80%.`
          : "Phiên này chưa tính cho câu đó: cần ít nhất 3 câu đã trả lời, không kể câu bị báo sai.")}</p>
      {s.status === "FAILED" && <SimilarButtons mistake={data.key} occurrence={data.occurrence} ai={false} again />}
    </div>
  );
}
