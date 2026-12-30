"use client";
import { useState } from "react";
import Link from "next/link";
import { Camera, ImageIcon } from "lucide-react";
import { ErrorBox, Skeleton, useAction } from "@/components/common";
import { PhotoPicker } from "@/components/photo-picker";
import { COVERS, ProfileHeader } from "@/components/profile-header";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { UrlTabs } from "@/components/url-tabs";
import { AiConsentCard } from "@/features/ai/ai-consent";
import { AccountInfo } from "@/features/identity/account-info";
import { EditProfile, LearnerAbout } from "@/features/identity/learner-about";
import { LearnerStudy } from "@/features/identity/learner-study";
import { avatarOf, coverOf, reloadMe, useMe } from "@/features/identity/use-me";
import { RefundAccount } from "@/features/payments/refund-account";
import { useLoad } from "@/hooks/use-load";
import { api, upload } from "@/lib/api";
import { cn } from "@/lib/utils";
import type { CoverPreset, LearnerInfo, Me } from "@/types/api";

/** /learner/profile: the account holder, who may be a parent renting a tutor for a child. To read first; editing opens a dialog. */
export function LearnerProfile() {
  const { me, error } = useMe();
  const info = useLoad<LearnerInfo>("/v1/identity/me/learner-profile");
  const failed = error ?? info.error;
  const reload = async () => { await Promise.all([reloadMe(), info.reload()]); };
  if (me && info.data) return <Profile me={me} info={info.data} reload={reload} />;
  return failed ? <ErrorBox error={failed} onRetry={() => void reload()} />
    : <div className="grid gap-4"><span role="status" className="sr-only">Đang tải hồ sơ…</span><Skeleton className="h-72" /><Skeleton className="h-60" /></div>;
}

const savePhoto = (kind: "avatar" | "cover") => async (picture: Blob) => {
  const form = new FormData();
  form.append("file", picture, `${kind}.jpg`);
  await upload(`/v1/identity/me/photos/${kind}`, form, "PUT");
  await reloadMe();
};
const removePhoto = (kind: "avatar" | "cover") => async () => {
  await api(`/v1/identity/me/photos/${kind}`, { method: "DELETE" });
  await reloadMe();
};

function Profile({ me, info, reload }: { me: Me; info: LearnerInfo; reload: () => Promise<void> }) {
  const [open, setOpen] = useState<"edit" | "avatar" | "cover" | null>(null);
  const close = () => setOpen(null);
  const edit = () => setOpen("edit");
  const kind = info.learnerKind === "CHILD" ? "Phụ huynh" : info.learnerKind === "SELF" ? "Học sinh" : "Tài khoản học sinh";
  return (
    <div className="grid gap-4">
      <ProfileHeader name={me.fullName ?? me.username} title="Hồ sơ của bạn" description={[kind, info.area].filter(Boolean).join(" · ")}
        avatar={avatarOf(me)} cover={{ src: coverOf(me), preset: me.coverPreset }}
        avatarAction={
          <Button size="icon" variant="outline" aria-label="Đổi ảnh đại diện" className="absolute -right-1 -bottom-1 size-9 rounded-full bg-white" onClick={() => setOpen("avatar")}><Camera aria-hidden /></Button>
        }
        coverAction={<Button variant="outline" className="bg-white" onClick={() => setOpen("cover")}><ImageIcon aria-hidden /> Đổi ảnh bìa</Button>}
        action={<Button onClick={edit}>Chỉnh sửa hồ sơ</Button>} />
      <UrlTabs label="Hồ sơ cá nhân" tabs={[
        { id: "gioi-thieu", title: "Giới thiệu", content: <LearnerAbout me={me} info={info} onEdit={edit} /> },
        { id: "hoc-tap", title: "Học tập", content: <LearnerStudy /> },
        { id: "tai-khoan", title: "Tài khoản và bảo mật", content: <div className="grid gap-4"><AccountInfo me={me} reload={reloadMe} /><PasswordCard /><AiConsentCard role="LEARNER" /></div> },
        { id: "thanh-toan", title: "Nhận tiền hoàn", content: <RefundAccount /> },
      ]} />
      <EditProfile me={me} info={info} open={open === "edit"} onClose={close} onSaved={reload} />
      <PhotoPicker title="Ảnh đại diện" width={512} height={512} round open={open === "avatar"} onClose={close}
        onSave={savePhoto("avatar")} onRemove={me.avatarId ? removePhoto("avatar") : undefined} />
      <PhotoPicker title="Ảnh bìa" width={1500} height={500} open={open === "cover"} onClose={close} onSave={savePhoto("cover")} onRemove={me.coverId ? removePhoto("cover") : undefined}>
        <Covers me={me} choose={async (coverPreset) => {
          await api("/v1/identity/me/learner-profile", { method: "PUT", body: { ...info, coverPreset } });
          if (me.coverId) await removePhoto("cover")();
          await reload();
          close();
        }} />
      </PhotoPicker>
    </div>
  );
}

function Covers({ me, choose }: { me: Me; choose: (preset: CoverPreset) => Promise<void> }) {
  const { pending, error, run } = useAction();
  const current = me.coverId ? null : me.coverPreset ?? "cover-1";
  return (
    <div className="grid gap-2">
      <p className="text-sm font-medium">Hoặc chọn một mẫu có sẵn</p>
      <div className="grid grid-cols-2 gap-2">
        {(Object.keys(COVERS) as CoverPreset[]).map((id) => (
          <button key={id} type="button" disabled={pending} aria-label={`Mẫu ${COVERS[id][0]}`} aria-pressed={id === current} onClick={() => void run(() => choose(id))}
            className={cn("h-16 rounded-lg ring-1 ring-border outline-none hover:ring-primary/50 focus-visible:ring-3 focus-visible:ring-ring aria-pressed:ring-2 aria-pressed:ring-primary", COVERS[id][1])} />
        ))}
      </div>
      <ErrorBox error={error} />
    </div>
  );
}

/** There is no way to change it while signed in yet, so this leads to the code by email. */
function PasswordCard() {
  return (
    <Card>
      <CardHeader><CardTitle>Mật khẩu</CardTitle></CardHeader>
      <CardContent className="grid gap-3">
        <p className="text-sm text-muted-foreground">Lumi gửi mã đến email của bạn để đặt mật khẩu mới.</p>
        <Link href="/forgot-password" className={buttonVariants({ variant: "outline", className: "w-fit" })}>Đổi mật khẩu</Link>
      </CardContent>
    </Card>
  );
}
