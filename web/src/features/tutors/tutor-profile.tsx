"use client";
import { useState } from "react";
import Link from "next/link";
import { ImageIcon } from "lucide-react";
import { ErrorBox, Skeleton, StatusBadge, useAction } from "@/components/common";
import { CoverChoice } from "@/components/cover-choice";
import { Modal } from "@/components/modal";
import { ProfileHeader, TUTOR_COVER } from "@/components/profile-header";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { UrlTabs } from "@/components/url-tabs";
import { MODE_LABEL, PROFILE_STATUS, RANK_LABEL } from "@/config/labels";
import { AiConsentCard } from "@/features/ai/ai-consent";
import { AccountInfo, PasswordCard } from "@/features/identity/account-info";
import { reloadMe, useMe } from "@/features/identity/use-me";
import { PayoutAccount } from "@/features/payments/payout-account";
import { photoSrc, settingsOf, settingsRequest } from "@/features/tutors/profile-parts";
import { TeachingTab } from "@/features/tutors/teaching-settings";
import { TutorAbout } from "@/features/tutors/tutor-about";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDate } from "@/lib/api";
import type { Income, MyTutorProfile } from "@/types/api";

const link = "font-medium text-primary hover:underline";

/** /tutor/profile: who the tutor is, to read first. What has to be proven to teach lives on /tutor/teaching-profile. */
export function TutorProfilePage() {
  const { data: p, error, reload } = useLoad<MyTutorProfile>("/v1/tutors/me/profile");
  const isNew = error?.code === "PROFILE_NOT_FOUND";
  if (!p && !error) return <div className="grid gap-4"><h1 className="sr-only">Hồ sơ cá nhân</h1><span role="status" className="sr-only">Đang tải hồ sơ…</span><Skeleton className="h-72" /><Skeleton className="h-60" /></div>;
  const create = (
    <div className="grid justify-items-start gap-3 rounded-xl border border-dashed bg-white p-5 text-sm">
      <p>Bạn chưa có hồ sơ gia sư. Khai môn dạy và gửi duyệt để học sinh tìm thấy bạn.</p>
      <Link href="/tutor/teaching-profile" className={buttonVariants()}>Tạo hồ sơ giảng dạy</Link>
    </div>
  );
  // The account and the money do not depend on the profile: they stay within reach while there is none, or it does not load.
  const missing = isNew ? create : <ErrorBox error={error} onRetry={() => void reload()} />;
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      {p ? <Header p={p} reload={reload} /> : <ProfileHeader title="Hồ sơ gia sư" description="Hồ sơ cá nhân" />}
      <UrlTabs label="Hồ sơ cá nhân" tabs={[
        { id: "gioi-thieu", title: "Giới thiệu", content: p ? <TutorAbout profile={p} editable={p.status !== "PENDING"} /> : missing },
        { id: "giang-day", title: "Giảng dạy", content: p ? <TeachingTab profile={p} reload={reload} /> : missing },
        { id: "tai-khoan", title: "Tài khoản và bảo mật", content: <AccountTab /> },
        { id: "nhan-tien", title: "Nhận tiền", content: <PayoutTab /> },
      ]} />
    </div>
  );
}

function Header({ p, reload }: { p: MyTutorProfile; reload: () => Promise<void> }) {
  const [covers, setCovers] = useState(false);
  const editable = p.status !== "PENDING";
  return (
    <>
      <ProfileHeader name={p.fullName} title="Hồ sơ gia sư" description={`Gia sư · ${MODE_LABEL[p.teachingMode]}`} avatar={photoSrc(p.avatarId)} cover={{ src: photoSrc(p.coverId), preset: p.coverPreset ?? TUTOR_COVER }}
        coverAction={editable && <Button variant="outline" className="bg-white" onClick={() => setCovers(true)}><ImageIcon aria-hidden /> Đổi ảnh bìa</Button>}
        action={
          <div className="flex flex-wrap gap-2">
            {p.publicVisible && <Link href={`/tutors/${p.accountId}`} className={buttonVariants({ variant: "outline" })}>Xem hồ sơ công khai</Link>}
            {editable && <Link href="/tutor/profile/edit" className={buttonVariants()}>Chỉnh sửa hồ sơ</Link>}
          </div>
        }>
        <StatusBadge value={PROFILE_STATUS[p.status]} />
        {p.status === "APPROVED" && <Badge variant="outline">{RANK_LABEL[p.rank]}</Badge>}
      </ProfileHeader>
      {!p.publicVisible && <NotPublic p={p} />}
      {p.revision && <RevisionNotice p={p} revision={p.revision} reload={reload} />}
      <Modal title="Ảnh bìa" open={covers} onClose={() => setCovers(false)}>
        <div className="grid gap-4">
          {p.coverId && <p className="text-sm text-muted-foreground">Bạn đang dùng ảnh tự tải. Mẫu có sẵn chỉ hiện khi gỡ ảnh đó ở trang chỉnh sửa hồ sơ.</p>}
          <CoverChoice title="Chọn một mẫu có sẵn, có hiệu lực ngay" current={p.coverId ? null : p.coverPreset ?? TUTOR_COVER} choose={async (coverPreset) => {
            const { path, body } = settingsRequest(p, { ...settingsOf(p), coverPreset });
            await api(path, { method: "PUT", body });
            await reload();
            setCovers(false);
          }} />
          <p className="text-sm">Muốn dùng ảnh của bạn? <Link href="/tutor/profile/edit" className={link}>Tải ảnh ở trang chỉnh sửa</Link>{p.status === "APPROVED" && ", admin duyệt rồi mới hiện"}.</p>
        </div>
      </Modal>
    </>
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
      {waits ? <p>Bản sửa gửi {fmtDate(r.createdAt)} đang chờ duyệt. {seen}</p>
        : <p><span className="font-medium">Bản sửa gửi {fmtDate(r.createdAt)} chưa được duyệt:</span> {r.rejectReason} <span className="block text-muted-foreground">{seen}</span></p>}
      <ErrorBox error={error} />
      {asking && <p>Thu hồi thì nội dung đã gửi sẽ mất. Bạn chắc chứ?</p>}
      <div className="flex flex-wrap gap-2">
        {asking ? (
          <>
            <Button size="sm" variant="destructive" autoFocus disabled={pending} onClick={() => void run(async () => {
              // Refused when an admin decided meanwhile: the page then shows what came of it.
              try { await api("/v1/tutors/me/profile/revision", { method: "DELETE" }); } finally { await reload(); }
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

function AccountTab() {
  const { me, error } = useMe();
  return (
    <div className="grid gap-4">
      <ErrorBox error={error} onRetry={() => void reloadMe()} />
      {me ? <><AccountInfo me={me} reload={reloadMe} /><PasswordCard /><AiConsentCard role="TUTOR" /></> : !error && <Skeleton className="h-60" />}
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
