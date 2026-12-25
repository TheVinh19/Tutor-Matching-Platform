"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { ErrorBox, StatusBadge } from "@/components/common";
import { CASE_STATUS, LOOKUP_SECTION, MODE_LABEL, PAYOUT_LINE, PAYOUT_STATUS, PLAN_STATUS, PROFILE_STATUS, SESSION_STATUS, type Tone } from "@/config/labels";
import { SupportInvoiceView } from "@/features/payments/support-invoice";
import { useCatalog } from "@/features/tutors/catalog";
import { useLoad } from "@/hooks/use-load";
import { fmtDate, fmtDateTime, fmtMoney, fmtMonth } from "@/lib/api";
import type { AccountLookup, LookupSection, PayoutLookup, PlanLookup, SupportInvoice, TutorLookup } from "@/types/api";

/** Attaches a plan, and a lesson of it, to the request; undefined when that may not change now. */
type OnLink = ((planId: string, sessionId?: string) => void) | undefined;

const INCIDENT: Record<string, string> = {
  LEARNER_EARLY: "Học sinh báo bận sớm", LEARNER_LATE: "Học sinh báo bận sát giờ", LEARNER_REPEAT: "Học sinh báo bận nhiều lần", LEARNER_ABSENT: "Học sinh vắng", TUTOR_CANCEL: "Gia sư hủy",
};
const PENALTY: Record<string, string> = { DUE: "chờ nộp phí", PAID: "đã nộp phí", FORFEITED: "mất buổi", WAIVED: "được miễn phí" };

/** Closed until staff need it: opening it asks care-service, which writes down who looked. It stays loaded when closed again. */
export function Lookup({ ticketId, section, planId, sessionId, onLink }: { ticketId: string; section: LookupSection; planId: string | null; sessionId: string | null; onLink: OnLink }) {
  const [opened, setOpened] = useState(false);
  return (
    <details className="border-t py-1" onToggle={(e) => { if (e.currentTarget.open) setOpened(true); }}>
      <summary className="cursor-pointer rounded-md py-2 text-sm font-medium text-heading outline-none focus-visible:ring-2 focus-visible:ring-ring">{LOOKUP_SECTION[section]}</summary>
      {opened && (
        <div className="grid gap-2 pb-2 text-sm">
          <p className="text-xs text-muted-foreground">Lượt xem được ghi lại.</p>
          {section === "ACCOUNT" && <Account ticketId={ticketId} />}
          {section === "TUTOR" && <Tutor ticketId={ticketId} />}
          {section === "PLANS" && <Plans key={planId} ticketId={ticketId} planId={planId} sessionId={sessionId} onLink={onLink} />}
          {section === "PAYMENTS" && <Payments key={planId} ticketId={ticketId} />}
          {section === "PAYOUTS" && <Payouts ticketId={ticketId} />}
        </div>
      )}
    </details>
  );
}

function useSection<T>(ticketId: string, section: LookupSection, code?: string) {
  const { data, error, loading, reload } = useLoad<T>(`/v1/care/support/tickets/${ticketId}/context?${new URLSearchParams({ section, ...(code && { code }) })}`);
  const state = error ? <ErrorBox error={error} onRetry={() => void reload()} /> : loading ? <p role="status" className="text-muted-foreground">Đang tra cứu…</p> : null;
  return { data: state ? null : data, state };
}

function Rows({ rows }: { rows: [string, React.ReactNode][] }) {
  return <dl className="grid grid-cols-[auto_minmax(0,1fr)] gap-x-3 gap-y-1">{rows.map(([k, v]) => <div key={k} className="contents"><dt className="text-muted-foreground">{k}</dt><dd className="wrap-anywhere">{v}</dd></div>)}</dl>;
}

function Account({ ticketId }: { ticketId: string }) {
  const { data: a, state } = useSection<AccountLookup>(ticketId, "ACCOUNT");
  if (!a) return state;
  return <Rows rows={[["Họ tên", a.fullName ?? "—"], ["Email", a.email ? `${a.email} (${a.emailVerified ? "đã xác nhận" : "chưa xác nhận"})` : "—"],
    ["Trạng thái", a.status === "RESTRICTED" ? "Đang bị hạn chế" : "Hoạt động"], ["Ngày tạo", fmtDate(a.createdAt)]]} />;
}

function Tutor({ ticketId }: { ticketId: string }) {
  const { data: t, state } = useSection<TutorLookup>(ticketId, "TUTOR");
  const { subjectLevel } = useCatalog();
  if (!t) return state;
  return <Rows rows={[["Hồ sơ", <StatusBadge key="s" value={PROFILE_STATUS[t.status]} />], ["Hình thức", t.teachingMode ? MODE_LABEL[t.teachingMode] : "—"],
    ["Hạng", `${t.rank}${t.rankUnderReview ? " (đang xét lại)" : ""}`], ["Môn dạy", t.subjects.map(subjectLevel).join(", ") || "—"]]} />;
}

function Plans({ ticketId, planId, sessionId, onLink }: { ticketId: string; planId: string | null; sessionId: string | null; onLink: OnLink }) {
  const { data, state } = useSection<PlanLookup[]>(ticketId, "PLANS");
  const { subject, level } = useCatalog();
  if (!data) return state;
  if (data.length === 0) return <p className="text-muted-foreground">Chưa có kế hoạch học nào.</p>;
  return (
    <>
      {!planId && <p className="text-muted-foreground">Yêu cầu chưa gắn kế hoạch. Gắn một kế hoạch để xem từng buổi.</p>}
      <ul className="grid gap-2">
        {data.map(({ plan: p, sessions, incidents }) => (
          <li key={p.id} className="grid gap-1.5 rounded-lg border p-2.5">
            <span className="flex flex-wrap items-center justify-between gap-1.5 font-medium">{subject(p.subjectCode)} {level(p.levelCode)} <StatusBadge value={PLAN_STATUS[p.status]} /></span>
            <span className="text-xs text-muted-foreground">{MODE_LABEL[p.mode]} · {p.sessions} buổi{p.startDate && ` · ${fmtDate(p.startDate)} – ${fmtDate(p.endDate)}`}</span>
            {onLink && p.id !== planId && <Button size="sm" variant="outline" className="w-fit" onClick={() => onLink(p.id)}>Gắn kế hoạch này</Button>}
            {sessions.map((s) => (
              <span key={s.id} className="flex flex-wrap items-center gap-1.5 border-t pt-1.5 text-xs">
                <span className="flex-1">{fmtDateTime(s.startAt)}</span>
                <StatusBadge value={SESSION_STATUS[s.status]} />
                {s.caseStatus && <StatusBadge value={[`Vụ việc: ${CASE_STATUS[s.caseStatus][0]}`, CASE_STATUS[s.caseStatus][1]]} />}
                {s.id === sessionId ? <span className="font-semibold text-primary">Đang gắn</span>
                  : onLink && <Button size="sm" variant="ghost" aria-label={`Gắn buổi ${fmtDateTime(s.startAt)}`} onClick={() => onLink(p.id, s.id)}>Gắn</Button>}
              </span>
            ))}
            {incidents.length > 0 && (
              <ul className="grid gap-1 border-t pt-1.5 text-xs">
                {incidents.map((i, n) => <li key={n}>{fmtDate(i.createdAt)} · {INCIDENT[i.kind] ?? i.kind}{i.penalty && PENALTY[i.penalty] && ` · ${PENALTY[i.penalty]}`}{i.reason && <span className="text-muted-foreground"> · {i.reason}</span>}</li>)}
              </ul>
            )}
          </li>
        ))}
      </ul>
    </>
  );
}

function Payments({ ticketId }: { ticketId: string }) {
  const [code, setCode] = useState("");
  const { data, state } = useSection<SupportInvoice[]>(ticketId, "PAYMENTS", code);
  return (
    <>
      <form className="flex gap-2" onSubmit={(e) => { e.preventDefault(); setCode(String(new FormData(e.currentTarget).get("code")).trim()); }}>
        <Input name="code" aria-label="Mã hóa đơn hoặc mã giao dịch" placeholder="Mã hóa đơn, giao dịch" maxLength={64} autoComplete="off" className="h-9 min-w-0 flex-1" />
        <Button type="submit" variant="outline" className="h-9">Tìm</Button>
      </form>
      {state}
      {data?.length === 0 && <p className="text-muted-foreground">Không có hóa đơn của người này.</p>}
      {data?.map((c) => <SupportInvoiceView key={c.id} invoice={c} />)}
    </>
  );
}

const PAYOUT: Record<string, [string, Tone]> = { ...PAYOUT_LINE, ...PAYOUT_STATUS };

function Payouts({ ticketId }: { ticketId: string }) {
  const { data, state } = useSection<PayoutLookup[]>(ticketId, "PAYOUTS");
  if (!data) return state;
  if (data.length === 0) return <p className="text-muted-foreground">Chưa có đợt chi trả nào.</p>;
  return (
    <ul className="grid gap-1.5">
      {data.map((p, i) => (
        <li key={i} className="flex flex-wrap items-center justify-between gap-1.5 rounded-lg border p-2">
          <span>Tháng {fmtMonth(p.month)} · {fmtMoney(p.amount)}{p.reference && <span className="block font-mono text-xs break-all text-muted-foreground">{p.reference}</span>}</span>
          <StatusBadge value={PAYOUT[p.status] ?? [p.status, "outline"]} />
        </li>
      ))}
    </ul>
  );
}
