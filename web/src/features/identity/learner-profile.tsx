"use client";
import { useState } from "react";
import { CalendarDays, GraduationCap, Mail, MapPin, Pencil, Phone } from "lucide-react";
import { Avatar } from "@/components/avatar";
import { ErrorBox, Skeleton } from "@/components/common";
import { CoverChoice } from "@/components/cover-choice";
import { PhotoPicker } from "@/components/photo-picker";
import { CameraButton, CoverButton, ProfileHeader, ProfileTag } from "@/components/profile-header";
import { AddPrompt, Facts, Locked, PrivacyNote, ProfilePanel, ProfileSection, Prose, StaleNotice } from "@/components/profile-section";
import { useToast } from "@/components/toast";
import { Button } from "@/components/ui/button";
import { UrlTabs } from "@/components/url-tabs";
import { AiConsentCard } from "@/features/ai/ai-consent";
import { AccountInfo } from "@/features/identity/account-info";
import { levelOfGrade } from "@/features/identity/basics";
import { EditAbout, EditNeeds, EditStudent, EditTop, putInfo } from "@/features/identity/learner-edit";
import { LearnerStudy } from "@/features/identity/learner-study";
import { avatarOf, coverOf, reloadMe, useMe } from "@/features/identity/use-me";
import { RefundAccount } from "@/features/payments/refund-account";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDate, upload } from "@/lib/api";
import type { LearnerInfo, Me } from "@/types/api";

/** /learner/profile: the account holder, who may be a parent renting a tutor for a child. To read first; each part is edited in a dialog. */
export function LearnerProfile() {
  const { me, error } = useMe();
  const info = useLoad<LearnerInfo>("/v1/identity/me/learner-profile");
  const failed = error ?? info.error;
  const reload = async () => { await Promise.all([reloadMe(), info.reload()]); };
  if (me && info.data) return <Profile me={me} info={info.data} reload={reload} stale={!!failed} />;
  const heading = <h1 className="sr-only">Hồ sơ cá nhân</h1>;
  return failed ? <>{heading}<ErrorBox error={failed} onRetry={() => void reload()} /></>
    : <div className="grid gap-4">{heading}<span role="status" className="sr-only">Đang tải hồ sơ…</span><Skeleton className="h-96" /><Skeleton className="h-60" /></div>;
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

type Dialog = "top" | "about" | "student" | "needs" | "avatar" | "cover";

function Profile({ me, info, reload, stale }: { me: Me; info: LearnerInfo; reload: () => Promise<void>; stale: boolean }) {
  const [open, setOpen] = useState<Dialog | null>(null);
  const { toast, say } = useToast();
  const close = () => setOpen(null);
  const parent = info.learnerKind === "CHILD";
  const dialog = (which: Dialog) => ({ open: open === which, onClose: close });
  const edit = (which: Dialog) => ({ me, info, ...dialog(which), onSaved: async () => { await reload(); say("Đã lưu thay đổi."); } });
  // Saving and removing a picture close the picker by themselves.
  const then = <A extends unknown[]>(action: (...a: A) => Promise<unknown>, words: string) => async (...a: A) => { await action(...a); say(words); };
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-4">
      {stale && <StaleNotice onRetry={() => void reload()} />}
      <Locked when={stale}>
        <ProfileHeader name={me.fullName} title={<button type="button" className="text-left text-primary hover:underline disabled:opacity-50" onClick={() => setOpen("top")}>Thêm họ tên của bạn</button>}
          headline={info.headline ?? <AddPrompt onClick={() => setOpen("top")}>Thêm tiêu đề hồ sơ</AddPrompt>}
          avatar={avatarOf(me)} cover={{ src: coverOf(me), preset: me.coverPreset ?? "cover-1" }}
          avatarAction={<CameraButton onClick={() => setOpen("avatar")} />}
          coverAction={<CoverButton onClick={() => setOpen("cover")} />}
          action={<Button onClick={() => setOpen("top")}><Pencil aria-hidden /> <span>Sửa<span className="max-md:sr-only"> thông tin</span></span></Button>}
          tags={
            <>
              <ProfileTag tone="role">{parent ? "Phụ huynh" : info.learnerKind ? "Học sinh" : "Tài khoản học sinh"}</ProfileTag>
              {/* The class and the school are the child's: next to a parent's name they would be read as the parent's. */}
              {!parent && info.grade && <ProfileTag>Lớp {info.grade}</ProfileTag>}
              {!parent && info.school && <ProfileTag>{info.school}</ProfileTag>}
            </>
          }
          facts={[
            { icon: Mail, label: "Email", value: me.email }, { icon: Phone, label: "Điện thoại", value: me.phone },
            { icon: CalendarDays, label: "Ngày sinh", value: me.birthDate && fmtDate(me.birthDate) }, { icon: MapPin, label: "Khu vực", value: info.area },
          ]}>
          {parent && (
            <p className="mt-3.5 flex items-start gap-2 wrap-anywhere">
              <GraduationCap className="mt-0.5 size-4.5 shrink-0 text-primary" aria-hidden />
              <span>Người học: <b>{info.studentName ?? "Con của bạn"}</b>{info.grade && ` · Lớp ${info.grade}`}{info.school && ` · ${info.school}`}</span>
            </p>
          )}
        </ProfileHeader>
      </Locked>
      <UrlTabs label="Hồ sơ cá nhân" tabs={[
        { id: "gioi-thieu", title: "Giới thiệu", content: <Locked when={stale}><About info={info} edit={setOpen} /></Locked> },
        { id: "hoc-tap", title: "Học tập", content: <Locked when={stale}><LearnerStudy info={info} onEdit={() => setOpen("needs")} /></Locked> },
        { id: "tai-khoan", title: "Tài khoản & bảo mật", content: <div className="grid gap-4"><AccountInfo me={me} /><AiConsentCard role="LEARNER" /></div> },
        { id: "thanh-toan", title: "Thanh toán", content: <RefundAccount /> },
      ]} />
      <EditTop {...edit("top")} />
      <EditAbout {...edit("about")} />
      <EditStudent {...edit("student")} />
      <EditNeeds {...edit("needs")} />
      <PhotoPicker kind="avatar" {...dialog("avatar")} onSave={then(savePhoto("avatar"), "Đã đổi ảnh đại diện.")} onRemove={me.avatarId ? then(removePhoto("avatar"), "Đã gỡ ảnh đại diện.") : undefined}>
        <Avatar name={me.fullName} src={avatarOf(me)} className="mx-auto size-40 text-5xl" />
      </PhotoPicker>
      <PhotoPicker kind="cover" {...dialog("cover")} removeLabel="Dùng lại mẫu có sẵn" onSave={then(savePhoto("cover"), "Đã đổi ảnh bìa.")} onRemove={me.coverId ? then(removePhoto("cover"), "Đã gỡ ảnh bìa.") : undefined}>
        <CoverChoice current={me.coverId ? null : me.coverPreset ?? "cover-1"} title="Mẫu có sẵn của Lumi" choose={async (coverPreset) => {
          await putInfo(info, { coverPreset });
          if (me.coverId) await removePhoto("cover")();
          await reload();
          close();
          say("Đã đổi ảnh bìa.");
        }} />
      </PhotoPicker>
      {toast}
    </div>
  );
}

function About({ info, edit }: { info: LearnerInfo; edit: (which: Dialog) => void }) {
  return (
    <ProfilePanel>
      <ProfileSection title="Về bạn" onEdit={() => edit("about")}>
        {info.bio ? <Prose>{info.bio}</Prose> : <AddPrompt onClick={() => edit("about")}>Viết vài dòng về bạn</AddPrompt>}
        <Facts rows={[["Sở thích", info.hobbies]]} />
      </ProfileSection>
      <ProfileSection title="Người học" onEdit={() => edit("student")}>
        {info.learnerKind || info.grade || info.school ? (
          <Facts rows={[
            ["Ai là người học", info.learnerKind && (info.learnerKind === "CHILD" ? "Con của tôi" : "Tôi")], ["Tên gọi", info.studentName],
            ["Lớp", info.grade && `Lớp ${info.grade} · ${levelOfGrade(info.grade)}`], ["Trường", info.school],
          ]} />
        ) : <AddPrompt onClick={() => edit("student")}>Cho biết ai sẽ học và học lớp mấy</AddPrompt>}
      </ProfileSection>
      <PrivacyNote>
        Hồ sơ này không công khai. Khi bạn gửi yêu cầu học, gia sư đó thấy họ tên, người học, lớp, mục tiêu và khu vực. Ảnh đại diện và số điện thoại chỉ hiện sau khi kế hoạch đã chốt; đổi ảnh thì gia sư của các kỳ cũ không thấy ảnh mới. Ngày sinh, trường, tiêu đề, giới thiệu, sở thích, môn quan tâm và ảnh bìa chỉ mình bạn thấy.
      </PrivacyNote>
    </ProfilePanel>
  );
}
