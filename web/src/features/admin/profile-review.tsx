"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, ErrorBox, NativeSelect, PageTitle, ReasonAction, StatusBadge, useAction } from "@/components/common";
import { EVIDENCE_LABEL, MODE_LABEL, PROFILE_STATUS, REVIEW_STATUS } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import { useCatalog } from "@/features/tutors/catalog";
import { subjectKey } from "@/features/tutors/subject-groups";
import type { HistoryEntry, ItemDecision, ProfileExtras, ProfileStatus, ReviewStatus, TutorProfile } from "@/types/api";

const ACTION_LABEL: Record<string, string> = { SUBMIT: "Gửi duyệt", APPROVE: "Duyệt", REJECT: "Từ chối" };

export function ProfileReview() {
  const [status, setStatus] = useState<ProfileStatus>("PENDING");
  const { data, error, reload } = useLoad<TutorProfile[]>(`/v1/tutors/admin/profiles?status=${status}`);
  const queue = useLoad<TutorProfile[]>("/v1/tutors/admin/review-queue");
  const onChange = () => { void reload(); void queue.reload(); };
  // Approved tutors with new items are listed once, in their own section.
  const profiles = data?.filter((p) => !queue.data?.some((q) => q.accountId === p.accountId));
  return (
    <>
      <PageTitle title="Duyệt hồ sơ gia sư" description="Duyệt từng môn, minh chứng và video. Lưu lý do, người duyệt và thời điểm.">
        <NativeSelect aria-label="Lọc trạng thái" className="w-44" value={status} onChange={(e) => setStatus(e.target.value as ProfileStatus)}>
          {(Object.keys(PROFILE_STATUS) as ProfileStatus[]).map((s) => <option key={s} value={s}>{PROFILE_STATUS[s][0]}</option>)}
        </NativeSelect>
      </PageTitle>
      <ErrorBox error={error ?? queue.error} />
      {queue.data && queue.data.length > 0 && (
        <section className="mb-8 grid gap-4">
          <h2 className="text-xl font-semibold text-heading">Gia sư đã duyệt có mục mới ({queue.data.length})</h2>
          <div className="grid items-start gap-4 lg:grid-cols-2">
            {queue.data.map((p) => <ProfileCard key={p.accountId} profile={p} onChange={onChange} />)}
          </div>
        </section>
      )}
      {profiles?.length === 0 && <Empty>Không có hồ sơ nào ở trạng thái này.</Empty>}
      <div className="grid items-start gap-4 lg:grid-cols-2">
        {profiles?.map((p) => <ProfileCard key={p.accountId} profile={p} onChange={onChange} />)}
      </div>
    </>
  );
}

/** One item with its own decision. A reason on a waiting item is the previous decision. */
function ReviewItem({ accountId, type, id, status, reason, open, pending, blocked, onApprove, onReject, children }: {
  accountId: string; type: ItemDecision["itemType"]; id: string;
  status: ReviewStatus; reason: string | null; open: boolean; pending: boolean;
  /** Why this item cannot be approved as it is; it can still be sent back. */
  blocked?: string;
  onApprove: () => Promise<unknown>; onReject: (reason: string) => Promise<unknown>; children: React.ReactNode;
}) {
  return (
    <li className="grid gap-1.5 border-t py-2">
      <div className="flex items-start justify-between gap-2">
        <span className="min-w-0">{children}</span>
        <StatusBadge value={REVIEW_STATUS[status]} />
      </div>
      {reason && <p className="text-xs text-muted-foreground">{status === "PENDING" ? "Lần trước yêu cầu sửa" : "Lý do"}: {reason}</p>}
      {open && status === "PENDING" && (
        <div className="flex flex-wrap gap-2">
          <Button size="sm" variant="outline" disabled={pending || !!blocked} onClick={onApprove}>Duyệt</Button>
          <ReasonAction label="Cần sửa" variant="destructive" placeholder="Cần sửa gì ở mục này (gia sư sẽ thấy)" onSubmit={onReject} />
          {blocked && <span className="w-full text-xs text-muted-foreground">{blocked}</span>}
        </div>
      )}
      {/* Remounted after each decision, so an open history is never stale. */}
      <ItemHistory key={status} accountId={accountId} type={type} id={id} />
    </li>
  );
}

/** Past decisions on one item: who, when and why. Loaded when opened. */
function ItemHistory({ accountId, type, id }: { accountId: string; type: ItemDecision["itemType"]; id: string }) {
  const [show, setShow] = useState(false);
  const { data, error } = useLoad<ItemDecision[]>(show ? `/v1/tutors/admin/profiles/${accountId}/decisions` : null);
  const own = data?.filter((d) => d.itemType === type && d.itemId === id);
  return (
    <div className="grid gap-1 text-xs text-muted-foreground">
      <button type="button" aria-expanded={show} className="w-fit hover:text-primary hover:underline" onClick={() => setShow(!show)}>{show ? "Ẩn lịch sử mục" : "Lịch sử mục này"}</button>
      {show && (
        <>
          <ErrorBox error={error} />
          {own?.length === 0 && <p>Chưa có quyết định nào.</p>}
          <ul className="grid gap-1">
            {own?.map((d, i) => (
              <li key={i}>{fmtDateTime(d.createdAt)} · {d.actorEmail ?? "Admin"} · {REVIEW_STATUS[d.status][0]}{d.reason && `: ${d.reason}`}</li>
            ))}
          </ul>
        </>
      )}
    </div>
  );
}

function ProfileCard({ profile: p, onChange }: { profile: TutorProfile; onChange: () => void }) {
  const { subjectLevel, area } = useCatalog();
  const [showHistory, setShowHistory] = useState(false);
  const [entryRank2, setEntryRank2] = useState(false);
  const { data: detail } = useLoad<{ history: HistoryEntry[] }>(showHistory ? `/v1/tutors/admin/profiles/${p.accountId}` : null);
  const { data: extras, error: extrasError, reload: reloadExtras } = useLoad<ProfileExtras>(`/v1/tutors/admin/profiles/${p.accountId}/extras`);
  const { pending, error, run } = useAction();
  const decide = (path: string, body?: unknown) => run(async () => {
    await api(`/v1/tutors/admin/profiles/${p.accountId}/${path}`, { method: "POST", body });
    onChange();
  });
  const decideItem = (path: string, body?: unknown) => run(async () => {
    await api(`/v1/tutors/admin/${path}`, { method: "POST", body });
    await reloadExtras();
    onChange();
  });
  const open = p.status === "PENDING" || p.status === "APPROVED";
  const undecided = !extras || extras.subjects.some((s) => s.status === "PENDING");

  return (
    <Card>
      <CardHeader>
        <CardTitle className="flex flex-wrap items-center justify-between gap-2">{p.fullName} <StatusBadge value={PROFILE_STATUS[p.status]} /></CardTitle>
        <CardDescription>{MODE_LABEL[p.teachingMode]} · Hạng {p.rank} · gửi {fmtDateTime(p.submittedAt)}</CardDescription>
      </CardHeader>
      <CardContent className="grid gap-2 text-sm">
        <p className="whitespace-pre-line">{p.bio || "—"}</p>
        <p><span className="font-medium">Kinh nghiệm (tự khai):</span> {p.experience || "—"}</p>
        {p.areaCodes.length > 0 && <p><span className="font-medium">Địa bàn:</span> {p.areaCodes.map(area).join("; ")}</p>}
        {p.rejectReason && <p><span className="font-medium">Lý do từ chối:</span> {p.rejectReason}</p>}
        {extras && (
          <>
            <h3 className="mt-2 font-semibold text-heading">Môn và cấp học</h3>
            <ul>
              {extras.subjects.map((s) => {
                const body = { accountId: p.accountId, subjectCode: s.subjectCode, levelCode: s.levelCode };
                const proof = extras.evidence.filter((e) => e.subjects.some((x) => subjectKey(x) === subjectKey(s)));
                return (
                  <ReviewItem key={subjectKey(s)} accountId={p.accountId} type="SUBJECT" id={subjectKey(s)} status={s.status} reason={s.rejectReason} open={open} pending={pending}
                    onApprove={() => decideItem("subjects/approve", body)} onReject={(reason) => decideItem("subjects/reject", { ...body, reason })}>
                    <span className="font-medium">{subjectLevel(s)}</span>
                    <span className="text-muted-foreground"> · {proof.map((e) => `${e.title} (${REVIEW_STATUS[e.status][0].toLowerCase()})`).join(", ") || "chưa có minh chứng"}</span>
                  </ReviewItem>
                );
              })}
            </ul>
            {extras.evidence.length > 0 && <h3 className="mt-2 font-semibold text-heading">Bằng cấp và kinh nghiệm</h3>}
            <ul>
              {extras.evidence.map((e) => (
                <ReviewItem key={e.id} accountId={p.accountId} type="EVIDENCE" id={String(e.id)} status={e.status} reason={e.rejectReason} open={open} pending={pending}
                  blocked={!e.title || e.subjects.length === 0 ? "Thiếu tiêu đề hoặc môn/cấp: chọn Cần sửa để gia sư bổ sung." : undefined}
                  onApprove={() => decideItem(`evidence/${e.id}/approve`)} onReject={(reason) => decideItem(`evidence/${e.id}/reject`, { reason })}>
                  <span className="font-medium">{e.title || EVIDENCE_LABEL[e.kind]}</span>
                  <span className="text-muted-foreground"> · {EVIDENCE_LABEL[e.kind]} · {e.subjects.map(subjectLevel).join(", ") || "chưa gắn môn"} · </span>
                  <a href={e.url} target="_blank" rel="noreferrer" className="text-primary hover:underline">Xem giấy tờ</a>
                  {e.note && <span className="block text-muted-foreground">Ghi chú: {e.note}</span>}
                </ReviewItem>
              ))}
            </ul>
            {extras.videos.length > 0 && <h3 className="mt-2 font-semibold text-heading">Video</h3>}
            <ul>
              {extras.videos.map((v) => (
                <ReviewItem key={v.id} accountId={p.accountId} type="VIDEO" id={v.id} status={v.status} reason={v.rejectReason} open={open} pending={pending}
                  onApprove={() => decideItem(`videos/${v.id}/approve`)} onReject={(reason) => decideItem(`videos/${v.id}/reject`, { reason })}>
                  <a href={v.url} target="_blank" rel="noreferrer" className="break-all text-primary hover:underline">{v.title ?? v.url}</a>
                  {v.subjectCode && v.levelCode && <span className="text-muted-foreground"> · {subjectLevel({ subjectCode: v.subjectCode, levelCode: v.levelCode })}</span>}
                </ReviewItem>
              ))}
            </ul>
          </>
        )}
        <ErrorBox error={error ?? extrasError} />
        {p.status === "PENDING" && (
          <div className="flex flex-wrap items-center gap-2 pt-1">
            <label className="flex w-full items-center gap-2 text-sm">
              <input type="checkbox" checked={entryRank2} onChange={(e) => setEntryRank2(e.target.checked)} />
              Xếp Hạng 2 đầu vào (mỗi môn được duyệt phải có bằng cấp và ≥ 1 năm kinh nghiệm đã duyệt; khởi tạo 1.200 EXP)
            </label>
            <Button size="sm" disabled={pending || undecided} onClick={() => decide("approve", { entryRank2 })}>Duyệt hồ sơ</Button>
            <ReasonAction label="Từ chối hồ sơ" variant="destructive" placeholder="Lý do từ chối (gia sư sẽ thấy)" onSubmit={(reason) => decide("reject", { reason })} />
            {undecided && <span className="text-xs text-muted-foreground">Quyết định từng môn trước khi duyệt hồ sơ.</span>}
          </div>
        )}
        <Button size="sm" variant="link" className="w-fit px-0" onClick={() => setShowHistory(!showHistory)}>
          {showHistory ? "Ẩn lịch sử" : "Xem lịch sử hồ sơ"}
        </Button>
        {showHistory && (
          <ul className="grid gap-1 text-xs text-muted-foreground">
            {detail?.history.map((h, i) => (
              <li key={i}>{fmtDateTime(h.createdAt)} · {ACTION_LABEL[h.action] ?? h.action}{h.reason ? ` · ${h.reason}` : ""}</li>
            ))}
          </ul>
        )}
      </CardContent>
    </Card>
  );
}
