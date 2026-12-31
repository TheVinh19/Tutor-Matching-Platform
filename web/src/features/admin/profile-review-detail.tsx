"use client";
import { useState } from "react";
import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { Dialog } from "@base-ui/react/dialog";
import { ChevronDown, ChevronLeft, ExternalLink, X } from "lucide-react";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Empty, ErrorBox, PageTitle, ReasonAction, Skeleton, StatusBadge, useAction } from "@/components/common";
import { EVIDENCE_LABEL, LANGUAGE_LABEL, MODE_LABEL, PROFILE_STATUS, REVIEW_STATUS } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import { useCatalog } from "@/features/tutors/catalog";
import { photoSrc } from "@/features/tutors/profile-parts";
import { groupSubjects, rank2Gaps, reviewBySubject } from "@/features/tutors/subject-groups";
import type { EvidenceKind, HistoryEntry, ItemDecision, ProfileContent, ProfileExtras, ProfileRevision, ReviewStatus, TutorProfile, TutorVideo } from "@/types/api";

type Names = ReturnType<typeof useCatalog>;
type Post = (path: string, body?: unknown) => Promise<void>;
type Review = ReturnType<typeof reviewBySubject>;
type Evidence = Review["other"]["evidence"][number];
/** Shared by every item: whose it is, whether decisions are possible now, and how to send one. */
type Context = { accountId: string; open: boolean; post: Post; names: Names };

const ACTION_LABEL: Record<string, string> = { SUBMIT: "Gửi duyệt", APPROVE: "Duyệt", REJECT: "Từ chối" };
const subjectId = (code: string) => `mon-${code}`;
const evidenceId = (id: number) => `minh-chung-${id}`;

/** Scrolls to an item, opening the subject it sits in. */
function jump(id: string) {
  const el = document.getElementById(id);
  el?.closest("details")?.setAttribute("open", "");
  el?.scrollIntoView({ block: "center" });
  el?.focus({ preventScroll: true });
}

/** /admin/profiles/[id]: one tutor, reviewed subject by subject; the decision on the whole profile comes last. */
export function ProfileReviewDetail({ id }: { id: string }) {
  const back = useSearchParams().toString();
  const detail = useLoad<{ profile: TutorProfile; history: HistoryEntry[]; revision: ProfileRevision | null }>(`/v1/tutors/admin/profiles/${id}`);
  const extras = useLoad<ProfileExtras>(`/v1/tutors/admin/profiles/${id}/extras`);
  const names = useCatalog();
  const approving = useAction();
  const reload = async () => { await Promise.all([detail.reload(), extras.reload()]); };
  // Reloads after a refusal too: it usually means someone changed the item meanwhile.
  const post: Post = async (path, body) => {
    try {
      await api(`/v1/tutors/admin/${path}`, { method: "POST", body });
    } finally {
      await reload();
    }
  };
  const p = detail.data?.profile;
  const context: Context = { accountId: id, open: p?.status === "PENDING" || p?.status === "APPROVED", post, names };
  const review = extras.data && reviewBySubject(extras.data);
  const error = detail.error ?? extras.error;

  return (
    <>
      <Link href={`/admin${back && `?${back}`}`} className="mb-3 inline-flex items-center gap-1 text-sm font-medium text-primary hover:underline"><ChevronLeft className="size-4" aria-hidden /> Quay lại hàng đợi</Link>
      {error && <div className="mb-4"><ErrorBox error={error} onRetry={() => void reload()} /></div>}
      {!error && !(p && extras.data) && <div role="status" className="grid gap-3"><span className="sr-only">Đang tải hồ sơ…</span><Skeleton className="h-12" /><Skeleton className="h-40" /><Skeleton className="h-60" /></div>}
      {p && extras.data && review && (
        <>
          <PageTitle title={p.fullName} description={`${MODE_LABEL[p.teachingMode]} · Hạng ${p.rank} · gửi hồ sơ ${fmtDateTime(p.submittedAt)}`}><StatusBadge value={PROFILE_STATUS[p.status]} /></PageTitle>
          <div className="grid gap-6">
            {detail.data!.revision && <RevisionReview now={p} revision={detail.data!.revision} post={post} approving={approving} />}
            {/* Outside the card: it goes away when the tutor has withdrawn the edit meanwhile. */}
            {approving.error && <ErrorBox error={approving.error} />}
            <Card>
              <CardHeader><CardTitle>Thông tin gia sư tự khai{p.status === "APPROVED" && " (đang công khai)"}</CardTitle></CardHeader>
              <CardContent className="grid gap-2">
                {(p.avatarId || p.coverId) && <Pictures content={p} />}
                {p.headline && <p><span className="text-muted-foreground">Tiêu đề:</span> {p.headline}</p>}
                <p className="whitespace-pre-line"><span className="text-muted-foreground">Giới thiệu:</span> {p.bio || "—"}</p>
                <p className="whitespace-pre-line"><span className="text-muted-foreground">Kinh nghiệm:</span> {p.experience || "—"}</p>
                {p.teachingSince && <p><span className="text-muted-foreground">Bắt đầu dạy từ năm:</span> {p.teachingSince}</p>}
                {p.education && <p className="whitespace-pre-line"><span className="text-muted-foreground">Học vấn:</span> {p.education}</p>}
                {p.teachingMethod && <p className="whitespace-pre-line"><span className="text-muted-foreground">Phương pháp giảng dạy:</span> {p.teachingMethod}</p>}
                {p.languages.length > 0 && <p><span className="text-muted-foreground">Ngôn ngữ:</span> {p.languages.map((l) => LANGUAGE_LABEL[l]).join(", ")}</p>}
                {p.teachingMode !== "ONLINE" && <p><span className="text-muted-foreground">Phạm vi dạy trực tiếp:</span> {p.reach ? `${p.reach.ward}, ${p.reach.province}, bán kính ${p.reach.radiusKm} km` : "Chưa khai"}</p>}
                {p.rejectReason && <p><span className="text-muted-foreground">Lý do từ chối:</span> {p.rejectReason}</p>}
                <ItemHistory accountId={p.accountId} type="REVISION" label="Lịch sử bản sửa" />
              </CardContent>
            </Card>

            <section aria-labelledby="nang-luc" className="grid gap-3">
              <div>
                <h2 id="nang-luc" className="text-xl font-semibold text-heading">Năng lực theo môn</h2>
                <p className="text-sm text-muted-foreground">Mỗi môn duyệt một lần ở cấp cao nhất; cấp thấp hơn được duyệt theo.</p>
              </div>
              {review.subjects.length === 0 && <Empty>Gia sư chưa chọn môn nào.</Empty>}
              {review.subjects.map((s) => <SubjectCard key={s.subjectCode} subject={s} context={context} />)}
              {review.other.evidence.length + review.other.videos.length > 0 && (
                <Card>
                  <CardHeader><CardTitle>Mục không thuộc môn nào trong hồ sơ</CardTitle></CardHeader>
                  <CardContent>
                    <ul>
                      {review.other.evidence.map((e) => <EvidenceItem key={e.id} evidence={e} context={context} />)}
                      {review.other.videos.map((v) => <VideoItem key={v.id} video={v} context={context} />)}
                    </ul>
                  </CardContent>
                </Card>
              )}
            </section>

            <ProfileDecision profile={p} history={detail.data!.history} extras={extras.data} context={context} />
          </div>
        </>
      )}
    </>
  );
}

const FIELDS = [["fullName", "Họ tên"], ["headline", "Tiêu đề"], ["bio", "Giới thiệu"], ["education", "Học vấn"], ["experience", "Kinh nghiệm"], ["teachingSince", "Bắt đầu dạy từ năm"], ["teachingMethod", "Phương pháp giảng dạy"]] as const;

function Pictures({ content: c }: { content: ProfileContent }) {
  return (
    <div className="flex flex-wrap items-center gap-3">
      {c.avatarId ? <img src={photoSrc(c.avatarId)!} alt="Ảnh đại diện" className="size-20 rounded-full object-cover" /> : <span className="text-sm text-muted-foreground">Không có ảnh đại diện</span>}
      {c.coverId ? <img src={photoSrc(c.coverId)!} alt="Ảnh bìa" className="aspect-4/1 w-60 max-w-full rounded-lg object-cover" /> : <span className="text-sm text-muted-foreground">Không có ảnh bìa riêng</span>}
    </div>
  );
}

/** An edit of an approved profile, next to what is public now: only what differs. The decision names this very edit, so one sent meanwhile is not approved unseen. */
function RevisionReview({ now, revision: { id, createdAt, content }, post, approving: { pending, run } }: { now: TutorProfile; revision: ProfileRevision; post: Post; approving: ReturnType<typeof useAction> }) {
  const changed = FIELDS.filter(([key]) => now[key] !== content[key]);
  const pictures = now.avatarId !== content.avatarId || now.coverId !== content.coverId;
  const side = (title: string, body: React.ReactNode, isNew?: boolean) => (
    <div className={isNew ? "grid min-w-0 content-start gap-1 rounded-lg bg-success-soft p-3" : "grid min-w-0 content-start gap-1 rounded-lg bg-muted p-3"}>
      <p className="text-xs font-semibold text-muted-foreground">{title}</p>
      <div className="wrap-anywhere whitespace-pre-line">{body}</div>
    </div>
  );
  const row = (label: string, before: React.ReactNode, after: React.ReactNode) => (
    <section key={label} className="grid gap-1.5">
      <h3 className="font-medium text-heading">{label}</h3>
      <div className="grid gap-2 md:grid-cols-2">{side("Đang công khai", before)}{side("Bản sửa", after, true)}</div>
    </section>
  );
  return (
    <Card className="ring-warning/50">
      <CardHeader><CardTitle><h2 className="text-xl font-semibold text-heading">Bản sửa hồ sơ chờ duyệt</h2></CardTitle></CardHeader>
      <CardContent className="grid gap-4 text-sm">
        <p className="text-muted-foreground">Gửi {fmtDateTime(createdAt)}. Chỉ hiện các phần thay đổi. Trang công khai giữ bản cũ tới khi duyệt.</p>
        {pictures && row("Ảnh", <Pictures content={now} />, <Pictures content={content} />)}
        {changed.map(([key, label]) => row(label, now[key] || "Để trống", content[key] || "Để trống"))}
        <div className="flex flex-wrap items-center gap-2">
          <Button disabled={pending} onClick={() => void run(() => post(`revisions/${id}/approve`))}>{pending ? "Đang duyệt…" : "Duyệt bản sửa"}</Button>
          <ReasonAction label="Từ chối bản sửa" variant="destructive" placeholder="Cần sửa gì (gia sư sẽ thấy)" onSubmit={(reason) => post(`revisions/${id}/reject`, { reason })} />
        </div>
      </CardContent>
    </Card>
  );
}

/** One subject with everything that proves it, then the decision on the subject itself. */
function SubjectCard({ subject: { subjectCode, groups, evidence, videos }, context }: { subject: Review["subjects"][number]; context: Context }) {
  const { names } = context;
  const waiting = [...groups.map((g) => g.first), ...evidence, ...videos].filter((i) => i.status === "PENDING").length;
  // Starts open when something waits; stays as the admin left it after a decision.
  const [open, setOpen] = useState(waiting > 0);
  const kinds = Object.keys(EVIDENCE_LABEL) as EvidenceKind[];
  return (
    <Card className="py-0">
      <details open={open} onToggle={(e) => setOpen(e.currentTarget.open)} className="group">
        <summary className="flex cursor-pointer list-none flex-wrap items-center gap-2 px-4 py-3 outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-inset [&::-webkit-details-marker]:hidden">
          <ChevronDown className="size-4 shrink-0 -rotate-90 transition-transform group-open:rotate-0" aria-hidden />
          <div className="grid min-w-0 flex-1 gap-1">
            <h3 className="text-base font-semibold text-heading">{names.subject(subjectCode)}</h3>
            <div className="flex flex-wrap gap-x-4 gap-y-1">
              {groups.map((g) => <span key={g.key} className="flex flex-wrap items-center gap-1.5">{names.levels(g.levelCodes)} <StatusBadge value={REVIEW_STATUS[g.first.status]} /></span>)}
            </div>
          </div>
          {waiting > 0 && <span className="ml-auto text-xs text-muted-foreground">{waiting} mục chờ duyệt</span>}
        </summary>
        <div className="grid gap-4 border-t px-4 py-4">
          {kinds.map((kind) => {
            const items = evidence.filter((e) => e.kind === kind);
            return (
              <Block key={kind} title={EVIDENCE_LABEL[kind]} empty={items.length === 0}>
                {items.map((e) => e.decidedUnder === subjectCode
                  ? <EvidenceItem key={e.id} evidence={e} context={context} />
                  : <SharedEvidence key={e.id} evidence={e} names={names} />)}
              </Block>
            );
          })}
          <Block title="Video dạy minh họa" empty={videos.length === 0}>
            {videos.map((v) => <VideoItem key={v.id} video={v} context={context} />)}
          </Block>
          <section className="rounded-lg bg-muted px-3 pt-3">
            <h4 className="font-semibold text-heading">Quyết định môn {names.subject(subjectCode)}</h4>
            <ul>
              {groups.map(({ key, levelCodes, first }) => {
                const body = { accountId: context.accountId, subjectCode, levelCodes };
                return (
                  <ReviewItem key={key} id={first.status === "PENDING" ? subjectId(subjectCode) : undefined} context={context} type="SUBJECT" itemId={subjectCode} what={`môn ${names.subject(subjectCode)}`} status={first.status} reason={first.rejectReason}
                    approve={() => context.post("subjects/approve", body)} reject={(reason) => context.post("subjects/reject", { ...body, reason })}>
                    <p className="font-medium">{names.subject(subjectCode)} · {names.levels(levelCodes)}</p>
                  </ReviewItem>
                );
              })}
            </ul>
          </section>
        </div>
      </details>
    </Card>
  );
}

function Block({ title, empty, children }: { title: string; empty: boolean; children: React.ReactNode }) {
  return (
    <section>
      <h4 className="font-semibold text-heading">{title}</h4>
      {empty ? <p className="mt-1 text-muted-foreground">Chưa có.</p> : <ul>{children}</ul>}
    </section>
  );
}

function EvidenceItem({ evidence: e, context }: { evidence: Evidence; context: Context }) {
  const { post, names } = context;
  return (
    <ReviewItem id={evidenceId(e.id)} context={context} type="EVIDENCE" itemId={String(e.id)} what="minh chứng" status={e.status} reason={e.rejectReason}
      link={<DocLink href={e.url}>Xem giấy tờ</DocLink>} preview={{ label: "Xem giấy tờ", title: e.title || EVIDENCE_LABEL[e.kind], url: e.url }}
      blocked={!e.title || e.subjectCodes.length === 0 ? "Thiếu tiêu đề hoặc môn: chọn Yêu cầu sửa để gia sư bổ sung." : undefined}
      approve={() => post(`evidence/${e.id}/approve`)} reject={(reason) => post(`evidence/${e.id}/reject`, { reason })}>
      <p className="font-medium">{e.title || EVIDENCE_LABEL[e.kind]}</p>
      {!e.decidedUnder && <p className="text-muted-foreground">{EVIDENCE_LABEL[e.kind]} · {e.subjectCodes.map(names.subject).join(", ") || "chưa gắn môn"}</p>}
      {e.note && <p className="text-muted-foreground">Ghi chú: {e.note}</p>}
      {e.subjectCodes.length > 1 && <p className="text-info">Dùng chung cho {e.subjectCodes.map(names.subject).join(", ")}. Chỉ duyệt một lần, áp dụng cho tất cả.</p>}
    </ReviewItem>
  );
}

/** The same evidence under another subject: shown for reference, decided once at its first subject. */
function SharedEvidence({ evidence: e, names }: { evidence: Evidence; names: Names }) {
  const owner = names.subject(e.decidedUnder!);
  return (
    <li className="grid gap-2 border-t py-3 first:border-t-0">
      <div className="flex items-start justify-between gap-2">
        <div className="grid min-w-0 gap-0.5">
          <p className="font-medium">{e.title || EVIDENCE_LABEL[e.kind]}</p>
          <p className="text-info">Cùng một minh chứng với môn {owner}, duyệt một lần ở đó.</p>
        </div>
        <StatusBadge value={REVIEW_STATUS[e.status]} />
      </div>
      <div className="flex flex-wrap gap-2">
        <DocLink href={e.url}>Xem giấy tờ</DocLink>
        <Button size="sm" variant="link" onClick={() => jump(evidenceId(e.id))}>Đến mục ở môn {owner}</Button>
      </div>
    </li>
  );
}

function VideoItem({ video: v, context }: { video: TutorVideo; context: Context }) {
  const { post, names } = context;
  return (
    <ReviewItem context={context} type="VIDEO" itemId={v.id} what="video" status={v.status} reason={v.rejectReason} link={<DocLink href={v.url}>Xem video</DocLink>}
      preview={{ label: "Xem video", title: v.title ?? v.url, url: v.url, video: true }}
      approve={() => post(`videos/${v.id}/approve`)} reject={(reason) => post(`videos/${v.id}/reject`, { reason })}>
      <p className="font-medium break-words">{v.title ?? v.url}</p>
      {v.subjectCode && v.levelCode && <p className="text-muted-foreground">{names.subjectLevel({ subjectCode: v.subjectCode, levelCode: v.levelCode })}</p>}
    </ReviewItem>
  );
}

/** One item with its own decision. A reason on a waiting item is the previous decision. */
function ReviewItem({ id, context, type, itemId, what, status, reason, link, preview, blocked, approve, reject, children }: {
  id?: string; context: Context; type: ItemDecision["itemType"]; itemId: string;
  /** "môn Toán", "minh chứng", "video": names the buttons. */
  what: string;
  status: ReviewStatus; reason: string | null; link?: React.ReactNode;
  /** The document itself: when given, a waiting item is decided only in the popup that shows it, so nothing is approved unseen. */
  preview?: Preview;
  /** Why this item cannot be approved as it is; it can still be sent back. */
  blocked?: string;
  approve: () => Promise<void>; reject: (reason: string) => Promise<void>; children: React.ReactNode;
}) {
  const { pending, error, run } = useAction();
  return (
    <li id={id} tabIndex={-1} className="grid gap-2 border-t py-3 outline-none first:border-t-0 focus:bg-accent">
      <div className="flex items-start justify-between gap-2">
        <div className="grid min-w-0 gap-0.5">{children}</div>
        <StatusBadge value={REVIEW_STATUS[status]} />
      </div>
      {reason && <p className="text-muted-foreground">{status === "PENDING" ? "Lần trước yêu cầu sửa" : "Lý do"}: {reason}</p>}
      <div className="flex flex-wrap gap-2">
        {context.open && status === "PENDING" && preview
          ? <PreviewDialog preview={preview} what={what} blocked={blocked} approve={approve} reject={reject} />
          : link}
        {context.open && status === "PENDING" && !preview && (
          <>
            <Button size="sm" variant="outline" disabled={pending || !!blocked} onClick={() => run(approve)}>{pending ? "Đang duyệt…" : `Duyệt ${what}`}</Button>
            <ReasonAction label={`Yêu cầu sửa ${what}`} variant="destructive" placeholder="Cần sửa gì ở mục này (gia sư sẽ thấy)" onSubmit={reject} />
            {blocked && <span className="w-full text-xs text-muted-foreground">{blocked}</span>}
          </>
        )}
      </div>
      <ErrorBox error={error} />
      {/* Remounted after each decision, so an open history is never stale. */}
      <ItemHistory key={status} accountId={context.accountId} type={type} id={itemId} />
    </li>
  );
}

type Preview = { label: string; title: string; url: string; video?: boolean };

/** Shows the document, then offers the decision under it: the only way to decide an item that has one. */
function PreviewDialog({ preview: { label, title, url, video }, what, blocked, approve, reject }: {
  preview: Preview; what: string; blocked?: string; approve: () => Promise<void>; reject: (reason: string) => Promise<void>;
}) {
  const [open, setOpen] = useState(false);
  const { pending, error, run } = useAction();
  const youtube = video ? /(?:v=|youtu\.be\/)([\w-]{11})/.exec(url)?.[1] : undefined;
  const image = /\.(png|jpe?g|gif|webp)(\?|$)/i.test(url);
  const decide = async (action: () => Promise<void>) => { if (await run(action)) setOpen(false); };
  return (
    <Dialog.Root open={open} onOpenChange={setOpen}>
      <Dialog.Trigger className={buttonVariants({ size: "sm", variant: "outline", className: "text-primary" })}>{label} để duyệt</Dialog.Trigger>
      <Dialog.Portal>
        <Dialog.Backdrop className="fixed inset-0 z-40 bg-navy/60 backdrop-blur-sm transition-opacity duration-200 data-ending-style:opacity-0 data-starting-style:opacity-0" />
        <Dialog.Popup className="fixed top-1/2 left-1/2 z-50 grid max-h-[90vh] w-[calc(100%-2rem)] max-w-4xl -translate-x-1/2 -translate-y-1/2 gap-3 overflow-y-auto rounded-2xl bg-page p-4 shadow-[0_12px_40px_rgb(29_59_83/0.25)] outline-none transition-all duration-200 data-ending-style:scale-95 data-ending-style:opacity-0 data-starting-style:scale-95 data-starting-style:opacity-0 sm:p-6">
          <div className="flex items-start justify-between gap-2 pr-10">
            <Dialog.Title className="text-lg font-semibold text-heading break-words">{title}</Dialog.Title>
          </div>
          <Dialog.Close aria-label="Đóng"
            className="absolute top-3 right-3 flex size-9 items-center justify-center rounded-full text-heading hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none">
            <X className="size-5" aria-hidden />
          </Dialog.Close>
          {youtube
            ? <iframe className="aspect-video w-full rounded-md" src={`https://www.youtube-nocookie.com/embed/${youtube}`} title={title} allowFullScreen allow="accelerometer; encrypted-media; gyroscope; picture-in-picture" />
            : image
              ? <img src={url} alt={title} className="max-h-[60vh] w-full rounded-md object-contain" />
              : <iframe className="h-[60vh] w-full rounded-md border bg-white" src={url} title={title} />}
          {/* Many sites refuse to be framed; the tab is the fallback. */}
          <p className="text-xs text-muted-foreground">Không hiện nội dung? <a href={url} target="_blank" rel="noreferrer" className="font-medium text-primary hover:underline">Mở trong tab mới <ExternalLink className="inline size-3" aria-hidden /></a></p>
          <ErrorBox error={error} />
          <div className="flex flex-wrap gap-2 border-t pt-3">
            <Button size="sm" disabled={pending || !!blocked} onClick={() => decide(approve)}>{pending ? "Đang duyệt…" : `Duyệt ${what}`}</Button>
            <ReasonAction label={`Yêu cầu sửa ${what}`} variant="destructive" placeholder="Cần sửa gì ở mục này (gia sư sẽ thấy)" onSubmit={async (reason) => { await reject(reason); setOpen(false); }} />
            {blocked && <span className="w-full text-xs text-muted-foreground">{blocked}</span>}
          </div>
        </Dialog.Popup>
      </Dialog.Portal>
    </Dialog.Root>
  );
}

/** Past decisions on one item, or without an id on all of a type: who, when and why. Loaded when opened. */
function ItemHistory({ accountId, type, id, label = "Lịch sử mục này" }: { accountId: string; type: ItemDecision["itemType"]; id?: string; label?: string }) {
  const [show, setShow] = useState(false);
  const { data, error } = useLoad<ItemDecision[]>(show ? `/v1/tutors/admin/profiles/${accountId}/decisions` : null);
  const own = data?.filter((d) => d.itemType === type && (id === undefined || d.itemId === id));
  return (
    <div className="grid gap-1 text-xs text-muted-foreground">
      <button type="button" aria-expanded={show} className="w-fit hover:text-primary hover:underline" onClick={() => setShow(!show)}>{show ? "Ẩn lịch sử" : label}</button>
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

/** The last word on the whole profile, with whatever still prevents it. */
function ProfileDecision({ profile: p, history, extras, context: { post, names } }: {
  profile: TutorProfile; history: HistoryEntry[]; extras: ProfileExtras; context: Context;
}) {
  const [entryRank2, setEntryRank2] = useState(false);
  const { pending, error, run } = useAction();
  const undecided = groupSubjects(extras.subjects).filter((g) => g.first.status === "PENDING");
  const approved = extras.subjects.filter((s) => s.status === "APPROVED");
  const gaps = entryRank2 ? rank2Gaps(extras) : [];
  const blocked = undecided.length > 0 || approved.length === 0 || gaps.length > 0;
  const waiting = [...extras.evidence, ...extras.videos].filter((i) => i.status === "PENDING").length;
  const publicVideo = extras.videos.some((v) => v.status === "APPROVED"
    && (!v.subjectCode || approved.some((s) => s.subjectCode === v.subjectCode && s.levelCode === v.levelCode)));

  return (
    <Card>
      <CardHeader><CardTitle><h2 className="text-xl font-semibold text-heading">Quyết định toàn hồ sơ</h2></CardTitle></CardHeader>
      <CardContent className="grid gap-3">
        {p.status === "PENDING" && (
          <>
            {blocked && (
              <div className="rounded-lg border border-warning/30 bg-warning-soft p-3">
                <p className="font-medium text-warning">Chưa duyệt được hồ sơ:</p>
                <ul className="mt-1 list-disc pl-5">
                  {undecided.map((g) => (
                    <li key={g.key}>
                      Chưa quyết định môn {names.subject(g.subjectCode)} · {names.levels(g.levelCodes)}. <button type="button" className="font-medium text-primary hover:underline" onClick={() => jump(subjectId(g.subjectCode))}>Đến môn này</button>
                    </li>
                  ))}
                  {undecided.length === 0 && approved.length === 0 && <li>Không có môn nào được duyệt. Cần ít nhất một môn, nếu không hãy từ chối hồ sơ.</li>}
                  {gaps.map((g) => <li key={g.subjectCode}>Hạng 2: môn {names.subject(g.subjectCode)} thiếu {g.missing.map((k) => EVIDENCE_LABEL[k].toLowerCase()).join(" và ")} đã duyệt.</li>)}
                </ul>
              </div>
            )}
            {!blocked && (waiting > 0 || !publicVideo) && (
              <div className="rounded-lg bg-info-soft p-3">
                {waiting > 0 && <p>Còn {waiting} minh chứng hoặc video chờ duyệt. Vẫn duyệt hồ sơ được và quay lại xử lý sau.</p>}
                {!publicVideo && <p>Hồ sơ chưa hiện công khai sau khi duyệt, vì chưa có video được duyệt cho môn đã duyệt.</p>}
              </div>
            )}
            <label className="flex items-start gap-2">
              <input type="checkbox" className="mt-0.5 size-4 shrink-0 accent-primary" checked={entryRank2} onChange={(e) => setEntryRank2(e.target.checked)} />
              Xếp Hạng 2 đầu vào (mỗi môn được duyệt phải có bằng cấp và ≥ 1 năm kinh nghiệm đã duyệt; khởi tạo 1.200 EXP)
            </label>
            <ErrorBox error={error} />
            <div className="flex flex-wrap items-center gap-2">
              <Button disabled={pending || blocked} onClick={() => run(() => post(`profiles/${p.accountId}/approve`, { entryRank2 }))}>{pending ? "Đang duyệt…" : "Duyệt hồ sơ"}</Button>
              <ReasonAction label="Từ chối hồ sơ" variant="destructive" placeholder="Lý do từ chối (gia sư sẽ thấy)" onSubmit={(reason) => post(`profiles/${p.accountId}/reject`, { reason })} />
            </div>
          </>
        )}
        {p.status === "APPROVED" && <p>Hồ sơ đã duyệt {fmtDateTime(p.reviewedAt)}. Mục mới của gia sư được duyệt ngay tại từng môn ở trên.</p>}
        {p.status === "REJECTED" && <p>Hồ sơ đã bị từ chối {fmtDateTime(p.reviewedAt)}. Chờ gia sư sửa và gửi lại.</p>}
        {p.status === "DRAFT" && <p>Gia sư đang soạn hồ sơ và chưa gửi duyệt.</p>}
        {history.length > 0 && (
          <details className="text-xs text-muted-foreground">
            <summary className="w-fit cursor-pointer text-sm text-primary hover:underline">Lịch sử hồ sơ</summary>
            <ul className="mt-2 grid gap-1">
              {history.map((h, i) => <li key={i}>{fmtDateTime(h.createdAt)} · {ACTION_LABEL[h.action] ?? h.action}{h.reason ? ` · ${h.reason}` : ""}</li>)}
            </ul>
          </details>
        )}
      </CardContent>
    </Card>
  );
}

function DocLink({ href, children }: { href: string; children: React.ReactNode }) {
  return <a href={href} target="_blank" rel="noreferrer" className={buttonVariants({ size: "sm", variant: "outline", className: "text-primary" })}>{children} <ExternalLink aria-hidden /></a>;
}
