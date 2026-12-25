"use client";
import { useState } from "react";
import { Sparkles } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { ErrorBox, useAction } from "@/components/common";
import { MathText } from "@/components/math-text";
import { AiConsentDialog } from "@/features/ai/ai-consent";
import { api, ApiError } from "@/lib/api";
import type { AnswerExplanation } from "@/types/api";

/** AI explains one wrong answer when asked. The terms are shown first if the account has not agreed to them yet. */
export function Explain({ examId, position, role }: { examId: string; position: number; role: "LEARNER" | "TUTOR" }) {
  const [said, setSaid] = useState<AnswerExplanation | null>(null);
  const [consent, setConsent] = useState(false);
  const { pending, error, run } = useAction();
  const ask = () => run(async () => {
    try {
      setSaid(await api<AnswerExplanation>(`/v1/assessments/exams/${examId}/questions/${position}/explain`, { method: "POST" }));
    } catch (e) {
      if (!(e instanceof ApiError && e.code === "AI_CONSENT_REQUIRED")) throw e;
      setConsent(true);
    }
  });
  if (said) return <AiSaid {...said} />;
  return (
    <div className="grid gap-2">
      <ErrorBox error={error} />
      <Button size="sm" variant="outline" className="w-fit" disabled={pending} onClick={() => void ask()}><Sparkles aria-hidden /> {pending ? "AI đang giải thích…" : "Nhờ AI giải thích"}</Button>
      <AiConsentDialog role={role} open={consent} onClose={() => setConsent(false)} onAgreed={() => { setConsent(false); void ask(); }} />
    </div>
  );
}

/** Text of AI nobody has checked, always with that note. */
export function AiSaid({ text, simulated }: AnswerExplanation) {
  return (
    <div role="status" className="grid gap-1 rounded-md bg-accent px-2 py-1.5">
      <span className="flex flex-wrap items-center gap-1.5 text-xs text-muted-foreground"><Sparkles className="size-3.5" aria-hidden /> AI giải thích, có thể sai {simulated && <Badge variant="info">Mô phỏng</Badge>}</span>
      <MathText text={text} />
    </div>
  );
}
