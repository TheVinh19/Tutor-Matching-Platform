"use client";
import { useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { ErrorBox, useAction } from "@/components/common";
import { ConfirmModal } from "@/components/confirm-modal";
import { OFFICIAL_RULE } from "@/config/labels";
import { useUrlState } from "@/hooks/use-url-state";
import { api, fmtDateTime, fmtScore } from "@/lib/api";
import { cn } from "@/lib/utils";
import type { AnswerPolicy, AttemptList, Exam, ExamView } from "@/types/api";

/** The attempt whose result is shown: the one in the address, else the latest. id is empty until it is known. */
export function useAttemptChoice(view: ExamView | null, list: AttemptList | null) {
  const [no, setNo] = useUrlState<string>("luot", "", (v) => /^([1-9]|10)$/.test(v), true);
  const latest = view?.attempt ?? null;
  const chosen = view && view.exam.maxAttempts > 1 && no ? Number(no) : null;
  const id = chosen === null || chosen === latest?.no ? latest?.id : list ? (list.attempts.find((a) => a.no === chosen) ?? latest)?.id : null;
  return { id: id ?? null, chosen, choose: (next: number | null) => setNo(next === null ? "" : String(next)) };
}

const opens = (policy: AnswerPolicy, e: Exam, done: string) => (policy === "AFTER_SUBMIT" ? done : policy === "AFTER_DUE" ? `sau hạn nộp ${fmtDateTime(e.dueAt)}` : "khi gia sư mở");

/** What the learner should know before starting: how often, which score counts, what shows when. */
export function attemptTerms(e: Exam): string[] {
  const several = e.maxAttempts > 1, over = several ? "khi hết lượt thi" : "ngay sau khi nộp";
  return [
    several ? [`Làm tối đa ${e.maxAttempts} lượt`, e.retakeBelow !== null && `chỉ thi lại khi điểm chính thức dưới ${fmtScore(e.retakeBelow)}`, e.retakeWaitMinutes > 0 && `chờ ${e.retakeWaitMinutes} phút giữa hai lượt`].filter(Boolean).join(", ") + "." : "Chỉ làm một lượt.",
    ...(several ? [`Điểm chính thức: ${OFFICIAL_RULE[e.officialRule].toLowerCase()}.`] : []),
    `Xem điểm ${opens(e.scorePolicy, e, "ngay khi bài chấm xong")}; đáp án ${opens(e.answerPolicy, e, over)}; lời giải ${opens(e.explanationPolicy, e, over)}.`,
    ...(e.watch ? ["Bài này ghi lại lúc rời trang, thoát toàn màn hình hoặc mất mạng. Chỉ gia sư của bài xem được, để tham khảo; không trừ điểm."] : []),
    "Thời gian dừng ở từng câu được đo để gia sư xem thống kê ước tính.",
  ];
}

/** Every attempt with its score; pressing one shows its result. */
export function AttemptHistory({ list, shown, onShow }: { list: AttemptList; shown: number | null; onShow: (no: number) => void }) {
  return (
    <ul className="grid gap-2" aria-label="Các lượt thi">
      {list.attempts.map((a) => (
        <li key={a.id}>
          <button type="button" disabled={!a.submittedAt} aria-current={shown === a.no || undefined} onClick={() => onShow(a.no)}
            className={cn("flex w-full flex-wrap items-center justify-between gap-2 rounded-lg border px-3 py-2 text-left text-sm focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none enabled:hover:border-primary/50", shown === a.no && "border-primary bg-accent/40")}>
            <span>
              <span className="font-medium">Lượt {a.no}</span>
              <span className="text-muted-foreground">{a.variantCode && ` · mã đề ${a.variantCode}`} · {a.submittedAt ? `nộp ${fmtDateTime(a.submittedAt)}` : `đang làm, hết giờ ${fmtDateTime(a.deadlineAt)}`}</span>
            </span>
            <span className="flex flex-wrap items-center gap-2">
              {list.officialId === a.id && <Badge variant="success">Điểm chính thức</Badge>}
              {a.submittedAt && (a.score !== null ? <span className="font-medium tabular-nums">{fmtScore(a.score)} điểm</span> : <Badge variant={a.waiting ? "warning" : "outline"}>{a.waiting ? "Chờ chấm" : "Chưa mở điểm"}</Badge>)}
            </span>
          </button>
        </li>
      ))}
    </ul>
  );
}

/** What the learner can still do with an exam that may be taken several times. */
export function Retakes({ view, pending, error, onStart, onEnded, onReload, children }: {
  view: ExamView; pending: boolean; error: Error | null; onStart: () => void; onEnded: () => Promise<void>; onReload: () => void; children: React.ReactNode;
}) {
  const { exam: e, right, used } = view;
  const [asking, setAsking] = useState(false);
  const act = useAction();
  const left = right.kind === "AGAIN" || right.kind === "WAIT" || right.kind === "WAIT_GRADING";
  return (
    <Card>
      <CardHeader><CardTitle>Lượt thi</CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        {children}
        <p>
          {right.kind === "AGAIN" ? `Bạn còn ${right.left} lượt.` : right.kind === "WAIT" ? `Bạn còn ${right.left} lượt. Thi lại được từ ${fmtDateTime(right.at)}.`
            : right.kind === "WAIT_GRADING" ? "Gia sư chấm xong lượt vừa rồi thì mới biết bạn có được thi lại không." : "Bài này không thi lại được nữa."}
          {left && e.dueAt && ` Hạn nộp ${fmtDateTime(e.dueAt)}.`}
        </p>
        <details>
          <summary className="w-fit cursor-pointer text-muted-foreground hover:text-foreground">Quy định của bài</summary>
          <ul className="mt-1 list-disc pl-5 text-muted-foreground">{attemptTerms(e).map((t) => <li key={t}>{t}</li>)}</ul>
        </details>
        <ErrorBox error={error} />
        {left && (
          <div className="flex flex-wrap gap-2">
            {right.kind === "AGAIN" ? <Button disabled={pending} onClick={onStart}>Thi lượt {used + 1}</Button> : <Button variant="outline" onClick={onReload}>Tải lại</Button>}
            <Button variant="ghost" onClick={() => setAsking(true)}>Không thi lại</Button>
          </div>
        )}
        <ConfirmModal title="Không thi lại bài này?" action="Không thi lại" open={asking} pending={act.pending} error={act.error} onClose={() => setAsking(false)}
          onConfirm={async () => { if (await act.run(async () => { await api(`/v1/assessments/exams/${e.id}/no-retake`, { method: "POST" }); await onEnded(); })) setAsking(false); }}>
          <p>Bạn bỏ {right.left} lượt còn lại và không lấy lại được. Điểm chính thức giữ như hiện tại.{e.answerPolicy === "AFTER_SUBMIT" && " Đáp án mở ngay."}</p>
        </ConfirmModal>
      </CardContent>
    </Card>
  );
}
