"use client";
import { useState } from "react";
import Link from "next/link";
import { Empty, ErrorBox, Loading, TabBar, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { RichText } from "@/components/rich-text";
import { Button } from "@/components/ui/button";
import { shortId } from "@/config/labels";
import { learnerTag } from "@/features/booking/courses";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDate, fmtDateTime } from "@/lib/api";
import { QuestionText } from "../composer/question-text";
import type { DraftUse, OwnQuestion, PlanCard, QuestionVersion } from "@/types/api";

/** The exams given with a question or from a draft. path: of that question or draft. */
export function Uses({ path }: { path: string }) {
  const { data, error, reload } = useLoad<(Omit<DraftUse, "versionNo"> & { versionNo?: number })[]>(`${path}/uses`);
  const plans = useLoad<PlanCard[]>("/v1/bookings/plans/me").data;
  if (error) return <ErrorBox error={error} onRetry={reload} />;
  if (!data) return <Loading />;
  if (!data.length) return <Empty>Chưa giao cho lớp nào.</Empty>;
  return (
    <ul className="grid gap-2 text-sm">
      {data.map((u) => {
        const plan = plans?.find((p) => p.id === u.planId);
        return (
          <li key={u.examId} className="grid gap-0.5 rounded-lg border p-3">
            <Link href={`/tutor/exams/${u.examId}`} className="font-medium wrap-anywhere text-primary hover:underline">{u.title}</Link>
            <span className="text-muted-foreground">{plan ? learnerTag(plan) : `Học sinh #${shortId(u.learnerId)}`}{plan && ` · kỳ ${fmtDate(plan.startDate)} → ${fmtDate(plan.endDate)}`} · giao {fmtDateTime(u.assignedAt)}{u.versionNo && ` · bản ${u.versionNo}`}</span>
          </li>
        );
      })}
    </ul>
  );
}

const TABS = [["versions", "Các bản trước"], ["uses", "Đã giao ở đâu"]] as const;

/** What a question said before each change, and where it was given. */
export function QuestionHistory({ question, onClose, onRestored }: { question: OwnQuestion | null; onClose: () => void; onRestored: () => Promise<void> }) {
  return <Modal title="Lịch sử câu hỏi" wide open={!!question} onClose={onClose}>{question && <History q={question} onClose={onClose} onRestored={onRestored} />}</Modal>;
}
function History({ q, onClose, onRestored }: { q: OwnQuestion; onClose: () => void; onRestored: () => Promise<void> }) {
  const [tab, setTab] = useState<(typeof TABS)[number][0]>("versions");
  const path = `/v1/assessments/questions/${q.id}`;
  const { data, error, reload } = useLoad<QuestionVersion[]>(`${path}/versions`);
  const act = useAction();
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] text-sm">
      <TabBar tabs={TABS} value={tab} onChange={setTab} />
      {tab === "uses" ? <Uses path={path} /> : error ? <ErrorBox error={error} onRetry={reload} /> : !data ? <Loading /> : (
        <div className="grid gap-3">
          <ErrorBox error={act.error} />
          {!data.length && <Empty>Câu này chưa sửa lần nào.</Empty>}
          <ul className="grid gap-3">
            {data.map((v) => (
              <li key={v.no} className="grid gap-2 rounded-lg border p-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="font-medium">Bản {v.no} <span className="font-normal text-muted-foreground">· đổi lúc {fmtDateTime(v.createdAt)}</span></span>
                  <Button size="sm" variant="outline" disabled={act.pending} aria-label={`Lấy lại bản ${v.no}`} onClick={async () => {
                    if (await act.run(async () => { await api(`${path}/versions/${v.no}/restore`, { method: "POST", body: { version: q.version } }); await onRestored(); })) onClose();
                  }}>Lấy lại bản này</Button>
                </div>
                {v.question.passage && <RichText text={v.question.passage} format={v.question.passageFormat} className="rounded-lg bg-muted px-3 py-2" />}
                <QuestionText q={v.question} answers />
              </li>
            ))}
          </ul>
          {data.length > 0 && <p className="text-muted-foreground">Giữ 30 bản gần nhất. Lấy lại một bản thì bản hiện tại cũng được giữ. Bài đã giao không đổi.</p>}
        </div>
      )}
    </div>
  );
}
