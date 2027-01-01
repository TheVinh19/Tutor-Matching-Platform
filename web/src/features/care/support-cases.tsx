"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Textarea } from "@/components/ui/textarea";
import { Empty, ErrorBox, NativeSelect, PageTitle, StatusBadge, useAction } from "@/components/common";
import { CASE_KIND, CASE_STATUS, PROPOSAL_STATUS, STRIKE_LABEL, shortId } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDate, fmtDateTime } from "@/lib/api";
import { useNow } from "@/hooks/use-now";
import { CaseBox, fewCalls, reviewDue } from "@/features/disputes/case-box";
import type { CaseInfo, StrikeProposal } from "@/types/api";

/** /support/cases: staff take in cases, contact both sides and propose; the admin concludes (P18, option B). caseId: opened from a request. */
export function SupportCases({ caseId }: { caseId?: string }) {
  const [status, setStatus] = useState<CaseInfo["status"] | "">("OPEN");
  const [selected, setSelected] = useState<CaseInfo | null>(null);
  const now = useNow();
  const [proposals, setProposals] = useState(0);
  const { data, error, reload } = useLoad<CaseInfo[]>(`/v1/bookings/admin/cases${status ? `?status=${status}` : ""}`);
  return (
    <>
      <PageTitle title="Khiếu nại và tranh chấp" description="Liên hệ hai bên, nhắc gia sư nộp bằng chứng trong 72 giờ, ghi nhật ký và đề xuất kết luận. Admin kết luận và ghi vi phạm.">
        <NativeSelect aria-label="Lọc trạng thái" className="w-48" value={status} onChange={(e) => setStatus(e.target.value as CaseInfo["status"] | "")}>
          <option value="">Tất cả</option>
          {(Object.keys(CASE_STATUS) as CaseInfo["status"][]).map((s) => <option key={s} value={s}>{CASE_STATUS[s][0]}</option>)}
        </NativeSelect>
      </PageTitle>
      <ErrorBox error={error} />
      <div className="grid gap-4 lg:grid-cols-[minmax(0,1fr)_minmax(0,1.3fr)]">
        <div className="grid content-start gap-4">
          <Card>
            <CardContent className="pt-6">
              {data?.length === 0 ? <Empty>Không có vụ việc.</Empty> : (
                <ul className="grid gap-1.5">
                  {data?.map((c) => (
                    <li key={c.id}>
                      <button type="button" onClick={() => setSelected(c)}
                        className={`grid w-full gap-1 rounded-md border p-2 text-left text-sm hover:bg-accent ${selected?.id === c.id ? "border-primary" : ""}`}>
                        <span className="flex items-center justify-between gap-2 font-medium">{CASE_KIND[c.kind]} <StatusBadge value={CASE_STATUS[c.status]} /></span>
                        <span className="line-clamp-1 text-xs text-muted-foreground">
                          {fmtDate(c.createdAt)}{c.status === "OPEN" && (c.evidenceDeadline ? ` · hạn bằng chứng ${fmtDateTime(c.evidenceDeadline)}` : " · chưa báo được gia sư")}{c.proposedOutcome && " · đã đề xuất"} · {c.reason}
                        </span>
                        {fewCalls(c, now) && <span className="text-xs text-warning">{fewCalls(c, now)}</span>}
                        {reviewDue(c, now) && <span className="text-xs text-warning">{reviewDue(c, now)}</span>}
                      </button>
                    </li>
                  ))}
                </ul>
              )}
            </CardContent>
          </Card>
          <MyProposals key={proposals} />
        </div>
        {selected ? (
          <div className="grid content-start gap-4">
            <Card>
              <CardHeader><CardTitle>Học sinh #{shortId(selected.learnerId)} · Gia sư #{shortId(selected.tutorId)}</CardTitle></CardHeader>
              <CardContent><CaseBox key={selected.id} path={`/v1/bookings/cases/${selected.id}`} viewer="SUPPORT" onChange={reload} /></CardContent>
            </Card>
            <Card>
              <CardHeader><CardTitle>Đề xuất vi phạm người thuê</CardTitle></CardHeader>
              <CardContent><StrikeProposalForm key={selected.id} learnerId={selected.learnerId} sessionId={selected.sessionId} onSent={() => setProposals(proposals + 1)} /></CardContent>
            </Card>
          </div>
        ) : caseId ? <CaseBox path={`/v1/bookings/cases/${caseId}`} viewer="SUPPORT" onChange={reload} />
          : <p className="text-sm text-muted-foreground">Chọn một vụ việc.</p>}
      </div>
    </>
  );
}

/** P18: staff propose a learner strike (self-cancel, no-show) with their contact log; the admin approves it. */
function StrikeProposalForm({ learnerId, sessionId, onSent }: { learnerId: string; sessionId: string | null; onSent: () => void }) {
  const [kind, setKind] = useState<StrikeProposal["kind"]>("NO_SHOW");
  const [reason, setReason] = useState("");
  const [sent, setSent] = useState(false);
  const act = useAction();
  if (sent) return <p className="text-sm text-primary">Đã gửi đề xuất, chờ admin duyệt.</p>;
  return (
    <form className="grid gap-2 text-sm" onSubmit={async (e) => {
      e.preventDefault();
      if (await act.run(() => api("/v1/bookings/support/strike-proposals", { method: "POST", body: { learnerId, kind, sessionId, reason } }))) { setSent(true); onSent(); }
    }}>
      <div className="flex flex-wrap gap-1.5" role="group" aria-label="Loại vi phạm">
        {(["NO_SHOW", "SELF_CANCEL"] as const).map((k) => (
          <Button key={k} type="button" size="sm" variant={kind === k ? "default" : "outline"} aria-pressed={kind === k} onClick={() => setKind(k)}>{STRIKE_LABEL[k]}</Button>
        ))}
      </div>
      <Textarea aria-label="Căn cứ đề xuất vi phạm" required maxLength={2000} placeholder="Căn cứ, kèm tóm tắt nhật ký liên hệ" value={reason} onChange={(e) => setReason(e.target.value)} />
      <ErrorBox error={act.error} />
      <Button size="sm" type="submit" className="w-fit" disabled={act.pending || !reason.trim()}>Gửi đề xuất</Button>
    </form>
  );
}

function MyProposals() {
  const [status, setStatus] = useState<StrikeProposal["status"]>("PENDING");
  const { data } = useLoad<StrikeProposal[]>(`/v1/bookings/admin/strike-proposals?status=${status}`);
  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex flex-wrap items-center justify-between gap-2">
          Đề xuất vi phạm
          <NativeSelect aria-label="Lọc đề xuất" className="w-40 text-sm font-normal" value={status} onChange={(e) => setStatus(e.target.value as StrikeProposal["status"])}>
            {(Object.keys(PROPOSAL_STATUS) as StrikeProposal["status"][]).map((s) => <option key={s} value={s}>{PROPOSAL_STATUS[s][0]}</option>)}
          </NativeSelect>
        </CardTitle>
      </CardHeader>
      <CardContent className="grid gap-1.5 text-sm">
        {data?.length === 0 && <p className="text-muted-foreground">Không có đề xuất.</p>}
        {data?.map((p) => (
          <div key={p.id} className="grid gap-0.5 rounded-md border p-2">
            <span className="font-medium">{STRIKE_LABEL[p.kind]} · học sinh #{shortId(p.learnerId)}</span>
            <span className="text-xs text-muted-foreground">{fmtDateTime(p.createdAt)} · {p.reason}{p.decisionNote && ` · admin: ${p.decisionNote}`}</span>
          </div>
        ))}
      </CardContent>
    </Card>
  );
}
