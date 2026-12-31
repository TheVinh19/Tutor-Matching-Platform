"use client";
import { useState } from "react";
import Link from "next/link";
import { CalendarDays, ExternalLink, Mail, MapPin, Pencil, Phone } from "lucide-react";
import { Avatar } from "@/components/avatar";
import { ErrorBox, Skeleton, useAction } from "@/components/common";
import { CoverChoice } from "@/components/cover-choice";
import { PhotoPicker } from "@/components/photo-picker";
import { TUTOR_COVER } from "@/components/profile-cover";
import { CameraButton, CoverButton, ProfileHeader, ProfileTag } from "@/components/profile-header";
import { AddPrompt, Locked, StaleNotice } from "@/components/profile-section";
import { useToast } from "@/components/toast";
import { Button, buttonVariants } from "@/components/ui/button";
import { UrlTabs } from "@/components/url-tabs";
import { PROFILE_STATUS } from "@/config/labels";
import { AiConsentCard } from "@/features/ai/ai-consent";
import { AccountInfo } from "@/features/identity/account-info";
import { reloadMe, useMe } from "@/features/identity/use-me";
import { PayoutAccount } from "@/features/payments/payout-account";
import { useCatalog } from "@/features/tutors/catalog";
import { uploadPhoto } from "@/features/tutors/photos";
import { editBase, photoSrc, revisionPath, settingsOf, settingsRequest, waitingParts, yearsTaught } from "@/features/tutors/profile-parts";
import { TeachingTab } from "@/features/tutors/teaching-settings";
import { TutorAbout, TutorResults } from "@/features/tutors/tutor-about";
import { EditLanguages, EditText, EditTutorTop, SENT, SAVED, sendContent, type TutorPart } from "@/features/tutors/tutor-edit";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDate } from "@/lib/api";
import { isoToday } from "@/lib/week";
import type { Income, Me, MyTutorProfile } from "@/types/api";

const link = "font-medium text-primary hover:underline";

/** /tutor/profile: who the tutor is, to read first. What has to be proven to teach lives on /tutor/teaching-profile. */
export function TutorProfilePage() {
  const { data: p, error, reload: reloadProfile } = useLoad<MyTutorProfile>("/v1/tutors/me/profile");
  const account = useMe();
  const [open, setOpen] = useState<TutorPart | "avatar" | "cover" | null>(null);
  const { toast, say } = useToast();
  const isNew = error?.code === "PROFILE_NOT_FOUND";
  if (!p && !error) return <div className="grid gap-4"><h1 className="sr-only">Hồ sơ cá nhân</h1><span role="status" className="sr-only">Đang tải hồ sơ…</span><Skeleton className="h-96" /><Skeleton className="h-60" /></div>;
  // The menu shows the name and the picture too.
  const reload = async () => { await Promise.all([reloadProfile(), reloadMe()]); };
  const dialog = (id: typeof open) => ({ open: open === id, onClose: () => setOpen(null), reload, onSaved: async (words: string) => { await reload(); say(words); } });
  const create = (
    <div className="grid justify-items-start gap-3 rounded-xl border border-dashed bg-white p-5 text-sm">
      <p>Bạn chưa có hồ sơ gia sư. Khai môn dạy và gửi duyệt để học sinh tìm thấy bạn.</p>
      <Link href="/tutor/teaching-profile" className={buttonVariants()}>Tạo hồ sơ giảng dạy</Link>
    </div>
  );
  // The account and the money do not depend on the profile: they stay within reach while there is none, or it does not load.
  const missing = isNew ? create : <ErrorBox error={error} onRetry={() => void reload()} />;
  const stale = !!(p && error) || !!(account.me && account.error);
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      {stale && <StaleNotice onRetry={() => void reload()} />}
      <Locked when={stale}>
        <Header p={p} me={account.me} open={setOpen} />
        {p && !p.publicVisible && <NotPublic p={p} />}
        {p?.revision && <RevisionNotice p={p} revision={p.revision} reload={reload} />}
      </Locked>
      <UrlTabs label="Hồ sơ cá nhân" tabs={[
        { id: "gioi-thieu", title: "Giới thiệu", content: p ? <Locked when={stale}><TutorAbout profile={p} edit={setOpen} /></Locked> : missing },
        { id: "giang-day", title: "Chuyên môn", content: p ? <Locked when={stale}><TeachingTab profile={p} reload={reload} /></Locked> : missing },
        { id: "thanh-tich", title: "Thành tích", content: p ? <TutorResults profile={p} /> : missing },
        { id: "tai-khoan", title: "Tài khoản & bảo mật", content: <AccountTab {...account} /> },
        { id: "nhan-tien", title: "Nhận tiền", content: <PayoutTab /> },
      ]} />
      {account.me && <EditTutorTop me={account.me} profile={p?.status === "PENDING" ? null : p} {...dialog("top")} />}
      {p && (
        <>
          <EditText part="bio" profile={p} {...dialog("bio")} />
          <EditText part="education" profile={p} {...dialog("education")} />
          <EditText part="experience" profile={p} {...dialog("experience")} />
          <EditText part="teachingMethod" profile={p} {...dialog("teachingMethod")} />
          <EditLanguages profile={p} {...dialog("languages")} />
          <Photo kind="avatar" p={p} {...dialog("avatar")} />
          <Photo kind="cover" p={p} {...dialog("cover")} />
        </>
      )}
      {toast}
    </div>
  );
}

function Header({ p, me, open }: { p: MyTutorProfile | null; me: Me | null; open: (id: "top" | "avatar" | "cover") => void }) {
  const names = useCatalog();
  const editable = p !== null && p.status !== "PENDING";
  const approved = p?.status === "APPROVED";
  const years = yearsTaught(p?.teachingSince, isoToday());
  // A long list belongs to the tab below.
  const areas = p?.areaCodes.slice(0, 2).map(names.area).join("; ");
  const area = !p ? null : p.teachingMode === "ONLINE" ? "Dạy online" : areas ? areas + (p.areaCodes.length > 2 ? ` và ${p.areaCodes.length - 2} nơi khác` : "") : null;
  return (
    <ProfileHeader name={p?.fullName ?? null} title="Hồ sơ gia sư" verified={approved ? "Hồ sơ đã được Lumi duyệt" : undefined}
      headline={p?.headline || (editable && <AddPrompt onClick={() => open("top")}>Thêm tiêu đề hồ sơ</AddPrompt>)}
      avatar={photoSrc(p?.avatarId ?? null)} cover={{ src: photoSrc(p?.coverId ?? null), preset: p?.coverPreset ?? TUTOR_COVER }}
      avatarAction={editable && <CameraButton onClick={() => open("avatar")} />}
      coverAction={editable && <CoverButton onClick={() => open("cover")} />}
      action={
        <>
          {p?.publicVisible && <Link href={`/tutors/${p.accountId}`} className={buttonVariants({ variant: "outline" })}><ExternalLink aria-hidden /><span className="max-md:sr-only">Xem hồ sơ công khai</span></Link>}
          {me && <Button onClick={() => open("top")}><Pencil aria-hidden /> <span>Sửa<span className="max-md:sr-only"> thông tin</span></span></Button>}
        </>
      }
      tags={
        <>
          <ProfileTag tone="role">Gia sư</ProfileTag>
          {p && (approved ? <ProfileTag tone="success">Hồ sơ đã duyệt</ProfileTag> : <ProfileTag tone={p.status === "DRAFT" ? "plain" : "warning"}>{p.status === "DRAFT" ? "Chưa gửi duyệt" : PROFILE_STATUS[p.status][0]}</ProfileTag>)}
          {years && <ProfileTag>{years} năm kinh nghiệm</ProfileTag>}
        </>
      }
      facts={[
        { icon: Mail, label: "Email", value: me?.email ?? null }, { icon: Phone, label: "Điện thoại", value: me?.phone ?? null },
        { icon: CalendarDays, label: "Ngày sinh", value: me?.birthDate ? fmtDate(me.birthDate) : null }, { icon: MapPin, label: "Khu vực dạy", value: area },
      ]}>
      {approved && (
        <p className="mt-3.5 flex flex-wrap gap-x-6 gap-y-1 text-muted-foreground">
          {([[p.stats.reviewCount, "nhận xét"], [p.stats.taughtSessions, "buổi đã dạy"], [p.stats.distinctLearners, "học sinh"]] as const).map(([n, unit]) => (
            <span key={unit}><b className="text-base text-heading tabular-nums">{n}</b> {unit}</span>
          ))}
        </p>
      )}
    </ProfileHeader>
  );
}

/** A new picture waits for an admin like the texts; a ready-made cover counts at once, and so does taking a picture away. */
function Photo({ kind, p, open, onClose, reload, onSaved }: { kind: "avatar" | "cover"; p: MyTutorProfile; open: boolean; onClose: () => void; reload: () => Promise<unknown>; onSaved: (words: string) => Promise<unknown> }) {
  const key = `${kind}Id` as const;
  const waiting = editBase(p)[key];
  const approved = p.status === "APPROVED";
  const remove = async () => {
    if (p[key]) await api(`/v1/tutors/me/profile/photos/${kind}`, { method: "DELETE" });
    else await sendContent(p, { [key]: null }, reload);
  };
  return (
    <PhotoPicker kind={kind} open={open} onClose={onClose} saveLabel={approved ? "Gửi duyệt" : undefined}
      removeLabel={p[key] ? "Gỡ ảnh đang dùng" : "Bỏ ảnh đang chờ duyệt"}
      note={approved ? "Ảnh mới hiện công khai sau khi admin duyệt. Gỡ ảnh thì có hiệu lực ngay." : undefined}
      onSave={async (picture) => { await sendContent(p, { [key]: await uploadPhoto(kind, picture) }, reload); await onSaved(approved ? SENT : SAVED); }}
      onRemove={p[key] || waiting ? async () => { await remove(); await onSaved("Đã gỡ ảnh."); } : undefined}>
      {kind === "avatar" ? <Avatar name={p.fullName} src={photoSrc(p.avatarId)} className="mx-auto size-40 text-5xl" /> : (
        <CoverChoice title="Mẫu có sẵn của Lumi, có hiệu lực ngay" current={p.coverId ? null : p.coverPreset ?? TUTOR_COVER} choose={async (coverPreset) => {
          const { path, body } = settingsRequest(p, { ...settingsOf(p), coverPreset });
          await api(path, { method: "PUT", body });
          if (p.coverId) await remove();
          await onSaved("Đã đổi ảnh bìa.");
          onClose();
        }} />
      )}
    </PhotoPicker>
  );
}

function NotPublic({ p }: { p: MyTutorProfile }) {
  const [text, to, muc] = p.status === "APPROVED" ? ["Trang công khai chưa mở vì chưa có video dạy nào được duyệt.", "Gửi video", "?muc=minh-chung"]
    : p.status === "PENDING" ? ["Hồ sơ đang chờ duyệt nên học sinh chưa thấy, và nội dung tạm khóa.", "Xem phần đã gửi", ""]
    : p.status === "REJECTED" ? ["Hồ sơ bị trả lại nên học sinh chưa thấy.", "Xem lý do và gửi lại", ""]
    : ["Hồ sơ chưa gửi duyệt nên học sinh chưa thấy.", "Khai tiếp và gửi duyệt", ""];
  return <p className="rounded-lg bg-warning-soft px-3 py-2 text-sm text-warning">{text} <Link href={`/tutor/teaching-profile${muc}`} className={link}>{to}</Link></p>;
}

function RevisionNotice({ p, revision: r, reload }: { p: MyTutorProfile; revision: NonNullable<MyTutorProfile["revision"]>; reload: () => Promise<void> }) {
  const [asking, setAsking] = useState(false);
  const { pending, error, run } = useAction();
  const waits = r.status === "PENDING";
  const seen = p.publicVisible ? "Người học vẫn thấy bản hiện tại." : "Hồ sơ vẫn giữ bản hiện tại.";
  return (
    <div className={waits ? "grid gap-2 rounded-lg bg-info-soft px-3 py-2 text-sm" : "grid gap-2 rounded-lg border border-destructive/30 bg-destructive/5 px-3 py-2 text-sm"}>
      {waits ? <p>Bản sửa gửi {fmtDate(r.createdAt)} đang chờ duyệt: {waitingParts(p).words}. {seen}</p>
        : <p><span className="font-medium">Bản sửa gửi {fmtDate(r.createdAt)} chưa được duyệt:</span> {r.rejectReason} <span className="block text-muted-foreground">{seen}</span></p>}
      <ErrorBox error={error} />
      {asking && <p>Thu hồi thì nội dung đã gửi sẽ mất. Bạn chắc chứ?</p>}
      <div className="flex flex-wrap gap-2">
        {asking ? (
          <>
            <Button size="sm" variant="destructive" autoFocus disabled={pending} onClick={() => void run(async () => {
              // Refused when an admin decided meanwhile: the page then shows what came of it.
              try { await api(revisionPath(p), { method: "DELETE" }); } finally { await reload(); }
            })}>{pending ? "Đang thu hồi…" : "Thu hồi bản sửa"}</Button>
            <Button size="sm" variant="outline" onClick={() => setAsking(false)}>Giữ lại</Button>
          </>
        ) : (
          <>
            <Link href="/tutor/profile/edit" className={buttonVariants({ size: "sm", variant: "outline" })}>{waits ? "Xem bản sửa" : "Sửa và gửi lại"}</Link>
            {waits && <Button size="sm" variant="ghost" onClick={() => setAsking(true)}>Thu hồi</Button>}
          </>
        )}
      </div>
    </div>
  );
}

function AccountTab({ me, error }: ReturnType<typeof useMe>) {
  return (
    <div className="grid gap-4">
      <ErrorBox error={error} onRetry={() => void reloadMe()} />
      {me ? <><AccountInfo me={me} /><AiConsentCard role="TUTOR" /></> : !error && <Skeleton className="h-60" />}
    </div>
  );
}

function PayoutTab() {
  const { data, error, reload } = useLoad<Income>("/v1/payments/tutor/income");
  return (
    <div className="grid gap-4">
      <ErrorBox error={error} onRetry={() => void reload()} />
      {data ? <PayoutAccount account={data.account} paypal={data.paypal} onSaved={reload} /> : !error && <Skeleton className="h-60" />}
    </div>
  );
}
