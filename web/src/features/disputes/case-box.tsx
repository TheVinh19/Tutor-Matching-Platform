"use client";
import { useRef, useState } from "react";
import { Attachment } from "@/components/attachment";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { ErrorBox, Loading, NativeSelect, ReasonAction, StatusBadge, useAction } from "@/components/common";
import { CASE_KIND, CASE_STATUS, CHANNEL_LABEL, NOTICE_STATE, OUTCOME_LABEL, PARTY_LABEL, PROMISE_STATUS, shortId } from "@/config/labels";
import { FILE_TYPES } from "@/config/support";
import { refusal } from "@/features/care/conversation-view";
import { PlaceText } from "@/features/booking/plan/session-place";
import { useLoad } from "@/hooks/use-load";
import { api, fmtClock, fmtDate, fmtDateTime, upload } from "@/lib/api";
import { outcomeEffect } from "./outcome-effect";
import type { CaseDetail, CaseInfo, CaseOutcome, Channel, SessionContact, SessionReports, SessionRoom } from "@/types/api";
import { useNow } from "@/hooks/use-now";

/** Booking writes proposals as "TUTOR_FAULT: reason"; show the outcome label instead of the code. */
const eventNote = (note: string) => note.replace(/^(TUTOR_FAULT|TUTOR_SHORT|LEARNER_WRONG|NO_FAULT):/, (_, code: CaseOutcome) => `${OUTCOME_LABEL[code]}:`);

/** In these cases the learner complained about nothing: the question is whose fault it is that there was no lesson. */
const outcomeLabel = (kind: CaseInfo["kind"], o: CaseOutcome) => ((kind === "MAKEUP" || kind === "PLACE") && o === "LEARNER_WRONG" ? "Lỗi học viên (mất buổi)" : kind === "SHORT" && o === "LEARNER_WRONG" ? "Không hoàn (đã đủ hoặc không do gia sư)" : OUTCOME_LABEL[o]);

/** Minutes are only judged where a lesson was taught. */
const outcomesOf = (kind: CaseInfo["kind"]) => (Object.keys(OUTCOME_LABEL) as CaseOutcome[]).filter((o) => (o === "TUTOR_SHORT" ? kind === "SHORT" || kind === "DISPUTE" : o !== "NO_FAULT" || kind !== "SHORT"));

/** P11: at least two tries to reach a tutor reported missing, within 24 hours. Only a warning: nothing is decided by it. */
export const fewCalls = (c: CaseInfo, now: number) => (c.status !== "DECIDED" && c.contactUntil && (c.tutorContacts ?? 0) < 2
  ? `Mới liên hệ gia sư ${c.tutorContacts ?? 0}/2 lần, ${Date.parse(c.contactUntil) > now ? `cần đủ trước ${fmtDateTime(c.contactUntil)}` : `đã hết 24 giờ đầu lúc ${fmtDateTime(c.contactUntil)}`}` : null);

/** P07: a case still open 14 days after the period ended is looked at again. Only a reminder: the period never closes because of it. */
export const reviewDue = (c: CaseInfo, now: number) => (c.reviewOn && Date.parse(`${c.reviewOn}T00:00:00+07:00`) <= now
  ? `Cần rà soát: đã qua ${fmtDate(c.reviewOn)}, 14 ngày sau khi kỳ học kết thúc` : null);

type Viewer = "LEARNER" | "TUTOR" | "ADMIN" | "SUPPORT";
const EVENT_LABEL = { OPENED: "Mở vụ việc", DECIDED: "Kết luận", APPEALED: "Kháng nghị", PROPOSED: "CSKH đề xuất", TICKET: "CSKH gắn yêu cầu hỗ trợ",
  NOTICE_RETURNED: "Email gửi gia sư bị trả lại", NOTICE_REVIEWED: "Đã xem lỗi gửi thông báo" } as const;

/**
 * One case (P07/P14): reason, evidence links from both sides, history. Parties add evidence and appeal; the admin decides.
 * Support staff (P18, option B) log contacts, look up phones and propose an outcome; they never decide.
 * children: what else belongs to the case, under it.
 * path: `/v1/bookings/sessions/{id}/case` from a session card, or `/v1/bookings/cases/{id}` everywhere else.
 */
export function CaseBox({ path, viewer, onChange, children }: { path: string; viewer: Viewer; onChange?: () => void; children?: (c: CaseInfo) => React.ReactNode }) {
  const { data, error, reload } = useLoad<CaseDetail>(path);
  const now = useNow();
  const [urls, setUrls] = useState("");
  const [files, setFiles] = useState<{ id: string; file: File }[]>([]);
  const [refused, setRefused] = useState<string | null>(null);
  const batch = useRef("");
  const picker = useRef<HTMLInputElement>(null);
  const [note, setNote] = useState("");
  const [outcome, setOutcome] = useState<CaseOutcome | null>(null);
  const [reason, setReason] = useState("");
  const [reviewed, setReviewed] = useState(false);
  const [minutes, setMinutes] = useState("");
  const act = useAction();
  if (error?.status === 404) return <p className="text-sm text-muted-foreground">Không tìm thấy vụ việc.</p>;
  if (error && !data) return <ErrorBox error={error} onRetry={reload} />;
  if (!data) return <Loading className="h-64" />;
  const c = data.caseInfo;
  const done = async () => { setUrls(""); setNote(""); setReason(""); await reload(); onChange?.(); };
  const post = (sub: string, body: unknown, admin = false) => act.run(async () => {
    await api(`/v1/bookings/${admin ? "admin/" : ""}cases/${c.id}/${sub}`, { method: "POST", body });
    await done();
  });
  const submitEvidence = () => act.run(async () => {
    const links = urls.split(/\s+/).filter(Boolean);
    if (links.length) { await api(`/v1/bookings/cases/${c.id}/evidence`, { method: "POST", body: { urls: links, note: note || null } }); setUrls(""); }
    batch.current ||= crypto.randomUUID();
    // One at a time; what went through is dropped from the list, so trying again sends only the rest.
    for (let rest = files; rest.length; rest = rest.slice(1)) {
      const form = new FormData();
      form.append("batchId", batch.current);
      form.append("clientId", rest[0].id);
      if (note) form.append("note", note);
      form.append("file", rest[0].file);
      await upload(`/v1/bookings/cases/${c.id}/files`, form);
      setFiles(rest.slice(1));
    }
    batch.current = "";
    if (picker.current) picker.current.value = "";
    await done();
  });
  const pastDeadline = c.evidenceDeadline !== null && new Date(c.evidenceDeadline).getTime() < now;
  const party = viewer === "LEARNER" || viewer === "TUTOR";
  const canAddEvidence = party && c.status !== "DECIDED" && !(viewer === "TUTOR" && c.status === "OPEN" && pastDeadline);
  const place = data.places?.find((p) => p.id === data.session.placeId);
  const chosen = outcome ?? data.suggestedOutcome;
  // P14: a tutor who was never told does not lose for saying nothing, unless the admin has looked into it.
  const untold = (chosen === "TUTOR_FAULT" || chosen === "TUTOR_SHORT") && !data.evidence.some((e) => e.party === "TUTOR") && (data.tutorNotice ? data.tutorNotice !== "DELIVERED" : !c.evidenceDeadline);

  const box = (
    <div className="grid gap-2 rounded-md border p-3 text-sm">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="font-medium">{CASE_KIND[c.kind]}</span>
        <StatusBadge value={CASE_STATUS[c.status]} />
      </div>
      {!party && <p className="text-muted-foreground">Học sinh #{shortId(c.learnerId)} · Gia sư #{shortId(c.tutorId)}</p>}
      <p><span className="font-medium">Nội dung:</span> {c.reason}</p>
      {!party && data.session.reportedMinutes !== null && <ReportSummary id={data.session.id} />}
      {!party && <AttendanceSummary id={data.session.id} />}
      {!party && place && <div className="grid gap-0.5"><span className="font-medium">Địa điểm buổi học</span><PlaceText place={place} /></div>}
      {c.status === "OPEN" && <p className="text-muted-foreground">Hạn gia sư nộp bằng chứng: {c.evidenceDeadline ? fmtDateTime(c.evidenceDeadline) : `72 giờ từ khi nhận được thông báo${data.tutorNotice && !party ? ` (${NOTICE_STATE[data.tutorNotice]})` : ""}`}{pastDeadline && " (đã quá hạn)"}</p>}
      {c.outcome && <p><span className="font-medium">Kết luận:</span> {outcomeLabel(c.kind, c.outcome)} · {c.decisionReason}</p>}
      {!party && c.proposedOutcome && c.status !== "DECIDED" && (
        <p className="rounded-md bg-muted px-2 py-1.5"><span className="font-medium">CSKH đề xuất:</span> {outcomeLabel(c.kind, c.proposedOutcome)} · {c.proposalReason}{c.proposedAt && <span className="text-muted-foreground"> · {fmtDateTime(c.proposedAt)}</span>}</p>
      )}

      <div className="grid gap-1">
        <span className="font-medium">Bằng chứng ({data.evidence.length})</span>
        {data.evidence.map((e) => (
          <div key={e.id} className="grid gap-1 py-1">
            <span className="text-xs text-muted-foreground">{PARTY_LABEL[e.party]} · {fmtDateTime(e.createdAt)}{e.note && ` · ${e.note}`}</span>
            {e.fileId ? <Attachment file={{ name: e.fileName!, mime: e.mime!, size: e.size!, purgedAt: e.purgedAt }} src={`/bff/v1/bookings/cases/files/${e.fileId}`} />
              : <a href={e.url!} target="_blank" rel="noreferrer" className="w-fit break-all text-primary hover:underline">{e.url}</a>}
          </div>
        ))}
      </div>
      {canAddEvidence && (
        <form className="grid gap-1.5" onSubmit={(e) => {
          e.preventDefault();
          void submitEvidence();
        }}>
          <label className="grid gap-1.5 font-medium">Tệp ảnh hoặc PDF
            <input ref={picker} type="file" multiple accept={FILE_TYPES.join(",")} className="text-sm font-normal file:mr-3 file:min-h-9 file:rounded-lg file:border file:bg-card file:px-3" onChange={(e) => {
              const picked = [...(e.target.files ?? [])];
              const problem = refusal(picked);
              setRefused(problem);
              setFiles(problem ? [] : picked.map((file) => ({ id: crypto.randomUUID(), file })));
              batch.current = "";
            }} />
            <span className="font-normal text-muted-foreground">PDF, JPG hoặc PNG, tối đa 5 tệp mỗi lần, mỗi tệp 10 MB. Video thì gửi liên kết. Chỉ hai bên và Lumi xem được.</span>
          </label>
          {refused && <p role="alert" className="text-destructive">{refused}</p>}
          <Textarea aria-label="Link bằng chứng" placeholder="Hoặc link https, mỗi dòng một link (tối đa 5)" value={urls} onChange={(e) => setUrls(e.target.value)} />
          <Textarea aria-label="Ghi chú bằng chứng" maxLength={1000} placeholder="Ghi chú (tùy chọn)" value={note} onChange={(e) => setNote(e.target.value)} />
          <Button size="sm" type="submit" className="w-fit" disabled={act.pending || !urls.trim() && !files.length}>{act.pending ? "Đang gửi…" : "Nộp bằng chứng"}</Button>
        </form>
      )}

      <ul className="grid gap-0.5 text-xs text-muted-foreground">
        {data.events.map((e, i) => <li key={i}>{fmtDateTime(e.createdAt)} · {EVENT_LABEL[e.action]}{e.note && ` · ${eventNote(e.note)}`}</li>)}
      </ul>
      <ErrorBox error={act.error ?? error} />

      {!party && <ContactLog data={data} />}
      {viewer === "SUPPORT" && <SupportTools data={data} onDone={done} />}
      {party && c.status === "DECIDED" && (
        <ReasonAction label="Kháng nghị" placeholder="Căn cứ kháng nghị, có thể nộp thêm bằng chứng sau khi gửi" onSubmit={(r) => post("appeal", { reason: r })} />
      )}
      {viewer === "ADMIN" && c.status !== "DECIDED" && (
        <form className="grid gap-1.5 border-t pt-2" onSubmit={(e) => { e.preventDefault(); if (chosen) void post("decide", { outcome: chosen, reason, noticeReviewed: untold && reviewed, ...(chosen === "TUTOR_SHORT" && { missingMinutes: Number(minutes) }) }, true); }}>
          {data.suggestedOutcome && <p className="text-xs font-medium text-primary">Gia sư không nộp bằng chứng trong 72 giờ: gợi ý xử theo người thuê.</p>}
          <div className="flex flex-wrap gap-1.5" role="group" aria-label="Kết luận">
            {outcomesOf(c.kind).map((o) => (
              <Button key={o} type="button" size="sm" variant={o === chosen ? "default" : "outline"} aria-pressed={o === chosen} onClick={() => setOutcome(o)}>
                {outcomeLabel(c.kind, o)}
              </Button>
            ))}
          </div>
          {chosen === "TUTOR_SHORT" && (
            <label className="grid gap-1.5 font-medium">Số phút thiếu được hoàn
              <Input type="number" className="w-28" required min={1} max={119} value={minutes} onChange={(e) => setMinutes(e.target.value)} />
              <span className="font-normal text-muted-foreground">Hoàn giá buổi × số phút / 120. Không tính phút học viên đã xác nhận được bù.</span>
            </label>
          )}
          <Textarea aria-label="Căn cứ kết luận" required maxLength={2000} placeholder="Căn cứ: đối chiếu bằng chứng hai bên, nhật ký buổi học…" value={reason} onChange={(e) => setReason(e.target.value)} />
          {chosen && <p className="rounded-md bg-accent px-2 py-1.5"><span className="font-medium">Khi lưu:</span> {outcomeEffect(c, chosen)} Hai bên nhận thông báo kèm căn cứ.</p>}
          {untold && (
            <label className="flex items-start gap-2 rounded-md bg-warning-soft p-2 text-warning">
              <input type="checkbox" className="mt-1" checked={reviewed} onChange={(e) => setReviewed(e.target.checked)} />
              Gia sư chưa nộp bằng chứng và có thể chưa biết về vụ việc{data.tutorNotice && `: ${NOTICE_STATE[data.tutorNotice]}`}. Tôi đã xem lỗi gửi và vẫn kết luận lỗi gia sư.
            </label>
          )}
          <Button size="sm" type="submit" className="w-fit" disabled={act.pending || !chosen || !reason.trim() || (untold && !reviewed)}>Lưu kết luận</Button>
        </form>
      )}
    </div>
  );
  return children ? <>{box}{children(c)}</> : box;
}

export function ContactNotes({ contacts }: { contacts: SessionContact[] }) {
  return <ul className="grid gap-1">{contacts.map((c) => <li key={c.party + c.at} className="wrap-anywhere">{fmtDateTime(c.at)} · {PARTY_LABEL[c.party]} · {CHANNEL_LABEL[c.channel]}{c.note && ` · ${c.note}`}</li>)}</ul>;
}

/** What each side said about being there, and whom it says it called. Their own words, not proof. */
function AttendanceSummary({ id }: { id: string }) {
  const { data, error } = useLoad<SessionRoom>(`/v1/bookings/sessions/${id}/attendance`);
  if (error) return <ErrorBox error={error} />;
  if (!data) return null;
  return (
    <div className="grid gap-0.5">
      <span className="font-medium">Điểm danh và liên hệ (hai bên tự khai)</span>
      {data.marks.length ? data.marks.map((m) => (
        <p key={m.party + m.kind}>{PARTY_LABEL[m.party]} báo {m.kind === "READY" ? "sẵn sàng" : "có mặt"} lúc {fmtDateTime(m.at)}{m.onBehalfOf && `, phụ huynh báo cho ${m.onBehalfOf}`}</p>
      )) : <p className="text-muted-foreground">Không bên nào điểm danh.</p>}
      {data.contacts.length > 0 && <ContactNotes contacts={data.contacts} />}
    </div>
  );
}

/** What the tutor reported and what the two agreed about missing minutes, for the people who judge. */
function ReportSummary({ id }: { id: string }) {
  const { data, error } = useLoad<SessionReports>(`/v1/bookings/sessions/${id}/report`);
  if (error) return <ErrorBox error={error} />;
  return (
    <div className="grid gap-0.5">
      <span className="font-medium">Báo cáo của gia sư</span>
      <ul className="grid gap-0.5 text-muted-foreground">
        {data?.reports.map((r) => (
          <li key={r.version}>Bản {r.version}: {fmtClock(r.actualStart)} – {fmtClock(r.actualEnd)}, {r.minutes} phút · {r.content}{[r.lengthNote, r.timeNote, r.editReason].filter(Boolean).map((n) => ` · ${n}`)}</li>
        ))}
        {data?.promises.map((p) => <li key={p.id}>Hẹn bù {p.minutes} phút vào {fmtDateTime(p.toStart)}: {PROMISE_STATUS[p.status][0].toLowerCase()}{p.doneMinutes && ` ${p.doneMinutes} phút`}</li>)}
      </ul>
    </div>
  );
}

/** Every try to reach a party. The 24 hours of a missing tutor are apart from the 72 hours for evidence. */
function ContactLog({ data }: { data: CaseDetail }) {
  const c = data.caseInfo;
  const now = useNow();
  return (
    <div className="grid gap-1 border-t pt-2">
      <span className="font-medium">Nhật ký liên hệ ({data.contacts?.length ?? 0})</span>
      {reviewDue(c, now) && <p className="rounded-md bg-warning-soft px-2 py-1.5 text-warning">{reviewDue(c, now)}. Kỳ học không tự đóng khi vụ việc chưa xong.</p>}
      {fewCalls(c, now) ? <p className="rounded-md bg-warning-soft px-2 py-1.5 text-warning">{fewCalls(c, now)}. Hết 24 giờ không tự kết luận lỗi gia sư.</p>
        : c.contactUntil && <p className="text-muted-foreground">Đã liên hệ gia sư {c.tutorContacts} lần trong 24 giờ đầu.</p>}
      <ul className="grid gap-0.5 text-xs text-muted-foreground">
        {data.contacts?.map((x) => (
          <li key={x.id}>{fmtDateTime(x.createdAt)} · {PARTY_LABEL[x.party]} · {CHANNEL_LABEL[x.channel]} · {x.reached ? "liên lạc được" : "không liên lạc được"} · {x.note}</li>
        ))}
      </ul>
    </div>
  );
}

/** P18: new entries of the contact log, logged phone lookups and an outcome proposal for the admin. */
function SupportTools({ data, onDone }: { data: CaseDetail; onDone: () => Promise<void> }) {
  const c = data.caseInfo;
  const [contactParty, setContactParty] = useState<"LEARNER" | "TUTOR">("TUTOR");
  const [channel, setChannel] = useState<Channel>("PHONE");
  const [reached, setReached] = useState(true);
  const [note, setNote] = useState("");
  const [phones, setPhones] = useState<Partial<Record<"LEARNER" | "TUTOR", string>>>({});
  const [outcome, setOutcome] = useState<CaseOutcome | null>(c.proposedOutcome ?? null);
  const [reason, setReason] = useState("");
  const act = useAction();
  const open = c.status !== "DECIDED";
  const post = (sub: string, body: unknown) => act.run(async () => {
    await api(`/v1/bookings/support/cases/${c.id}/${sub}`, { method: "POST", body });
    setNote(""); setReason("");
    await onDone();
  });
  const phone = (p: "LEARNER" | "TUTOR") => act.run(async () => {
    const r = await api<{ phone: string | null }>(`/v1/bookings/support/cases/${c.id}/phone?party=${p}`);
    setPhones({ ...phones, [p]: r.phone ?? "chưa có số" });
  });

  return (
    <div className="grid gap-2 border-t pt-2">
      {open && (
        <>
          <div className="flex flex-wrap items-center gap-2">
            {(["LEARNER", "TUTOR"] as const).map((p) => (
              phones[p]
                ? <span key={p} className="text-xs">SĐT {PARTY_LABEL[p]}: <span className="font-medium">{phones[p]}</span></span>
                : <Button key={p} type="button" size="sm" variant="outline" disabled={act.pending} onClick={() => phone(p)}>Xem SĐT {PARTY_LABEL[p].toLowerCase()}</Button>
            ))}
            <span className="text-xs text-muted-foreground">Mỗi lần xem số được ghi nhật ký.</span>
          </div>
          <form className="grid gap-1.5" onSubmit={(e) => { e.preventDefault(); void post("contacts", { party: contactParty, channel, reached, note }); }}>
            <div className="flex flex-wrap gap-2">
              <NativeSelect aria-label="Liên hệ với" className="w-32" value={contactParty} onChange={(e) => setContactParty(e.target.value as "LEARNER" | "TUTOR")}>
                <option value="TUTOR">Gia sư</option><option value="LEARNER">Học sinh</option>
              </NativeSelect>
              <NativeSelect aria-label="Kênh" className="w-32" value={channel} onChange={(e) => setChannel(e.target.value as Channel)}>
                {(Object.keys(CHANNEL_LABEL) as Channel[]).map((k) => <option key={k} value={k}>{CHANNEL_LABEL[k]}</option>)}
              </NativeSelect>
              <label className="flex items-center gap-1.5 text-sm"><input type="checkbox" checked={reached} onChange={(e) => setReached(e.target.checked)} /> Liên lạc được</label>
            </div>
            <Textarea aria-label="Nội dung liên hệ" required maxLength={2000} placeholder="Nội dung trao đổi, nhắc nộp bằng chứng…" value={note} onChange={(e) => setNote(e.target.value)} />
            <Button size="sm" type="submit" className="w-fit" disabled={act.pending || !note.trim()}>Ghi liên hệ</Button>
          </form>
          <form className="grid gap-1.5 border-t pt-2" onSubmit={(e) => { e.preventDefault(); if (outcome) void post("proposal", { outcome, reason }); }}>
            <span className="font-medium">Đề xuất kết luận cho admin</span>
            <div className="flex flex-wrap gap-1.5" role="group" aria-label="Đề xuất kết luận">
              {outcomesOf(c.kind).map((o) => (
                <Button key={o} type="button" size="sm" variant={o === outcome ? "default" : "outline"} aria-pressed={o === outcome} onClick={() => setOutcome(o)}>
                  {outcomeLabel(c.kind, o)}
                </Button>
              ))}
            </div>
            <Textarea aria-label="Căn cứ đề xuất" required maxLength={2000} placeholder="Căn cứ: nội dung liên hệ hai bên, bằng chứng đã nộp…" value={reason} onChange={(e) => setReason(e.target.value)} />
            <Button size="sm" type="submit" className="w-fit" disabled={act.pending || !outcome || !reason.trim()}>Gửi đề xuất</Button>
          </form>
        </>
      )}
      <ErrorBox error={act.error} />
    </div>
  );
}
