"use client";
import { useEffect, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { Avatar } from "@/components/avatar";
import { ErrorBox, Field, PageTitle, Skeleton, useAction } from "@/components/common";
import { PhotoPicker } from "@/components/photo-picker";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { uploadPhoto } from "@/features/tutors/photos";
import { contentOf, contentRequest, photoSrc, sameContent } from "@/features/tutors/profile-parts";
import { SinceInput } from "@/features/tutors/teaching-fields";
import { CHANGED } from "@/features/tutors/tutor-edit";
import { useDraft } from "@/hooks/use-draft";
import { useLoad } from "@/hooks/use-load";
import { api, ApiError } from "@/lib/api";
import type { MyTutorProfile } from "@/types/api";

/** /tutor/profile/edit: the part of the profile an admin approves. Before the first approval it is saved with the rest of the draft. */
export function EditTutorProfile() {
  const { data: p, error, reload } = useLoad<MyTutorProfile>("/v1/tutors/me/profile");
  return (
    <>
      <Link href="/tutor/profile" className="max-md:tap mb-3 inline-block text-sm font-medium text-primary hover:underline">← Hồ sơ cá nhân</Link>
      <PageTitle title="Chỉnh sửa hồ sơ" description={p?.status === "APPROVED" ? "Nội dung mới hiện công khai sau khi admin duyệt. Trong lúc chờ, người học vẫn thấy bản hiện tại." : undefined} />
      {error?.code === "PROFILE_NOT_FOUND" ? <Blocked>Bạn chưa có hồ sơ gia sư. Hãy khai môn dạy trước.</Blocked>
        : error && !p ? <ErrorBox error={error} onRetry={() => void reload()} />
        : !p ? <div role="status"><span className="sr-only">Đang tải hồ sơ…</span><Skeleton className="h-96" /></div>
        : p.status === "PENDING" ? <Blocked>Hồ sơ đang chờ duyệt lần đầu nên chưa sửa được.</Blocked>
        : <Form profile={p} reload={reload} />}
    </>
  );
}

function Blocked({ children }: { children: React.ReactNode }) {
  return <div className="grid justify-items-start gap-3 rounded-xl border border-dashed bg-white p-5 text-sm"><p>{children}</p><Link href="/tutor/teaching-profile" className={buttonVariants()}>Mở hồ sơ giảng dạy</Link></div>;
}

function Form({ profile: p, reload }: { profile: MyTutorProfile; reload: () => Promise<void> }) {
  const router = useRouter();
  const approved = p.status === "APPROVED";
  // Goes on from what was sent last, whether it still waits or came back.
  const start = contentOf(p.revision?.content ?? p);
  const [form, setForm] = useDraft(start);
  const [picker, setPicker] = useState<"avatar" | "cover" | null>(null);
  const { pending, error, run } = useAction();
  const set = (patch: Partial<typeof form>) => setForm((f) => ({ ...f, ...patch }));
  const text = (key: "fullName" | "bio" | "experience" | "education" | "teachingMethod" | "headline") => ({ value: form[key], onChange: (e: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) => set({ [key]: e.target.value }) });
  const dirty = !sameContent(form, start);
  const likePublic = sameContent(form, contentOf(p));
  // A sent-back edit may be sent again as it is, for example after adding the evidence the admin asked for.
  const canSend = !likePublic && (dirty || p.revision?.status === "REJECTED");

  // shortcut: warns on closing or reloading, not on links inside the app; keep a copy like the exam composer if people lose text that way.
  useEffect(() => {
    if (!dirty) return;
    const leaving = (e: BeforeUnloadEvent) => e.preventDefault();
    window.addEventListener("beforeunload", leaving);
    return () => window.removeEventListener("beforeunload", leaving);
  }, [dirty]);

  const savePhoto = (kind: "avatar" | "cover") => async (picture: Blob) => set({ [`${kind}Id`]: await uploadPhoto(kind, picture) });
  const save = () => run(async () => {
    const { path, body } = contentRequest(p, form);
    try {
      await api(path, { method: "PUT", body });
    } catch (e) {
      if (!(e instanceof ApiError) || e.code !== "REVISION_CHANGED") throw e;
      await reload();
      throw new Error(CHANGED);
    }
    router.push("/tutor/profile");
  });
  const cover = photoSrc(form.coverId);

  return (
    <form className="grid max-w-3xl gap-4" onSubmit={(e) => { e.preventDefault(); void save(); }}>
      {p.revision?.status === "REJECTED" && <p className="rounded-lg border border-destructive/30 bg-destructive/5 p-3 text-sm"><span className="font-medium">Admin yêu cầu sửa:</span> {p.revision.rejectReason}</p>}
      {p.revision?.status === "PENDING" && <p className="rounded-lg bg-info-soft p-3 text-sm">Đây là bản đang chờ duyệt. Gửi lại sẽ thay bản đó.</p>}
      <Card>
        <CardContent className="grid gap-5">
          <div className="flex flex-wrap items-center gap-4">
            <Avatar name={form.fullName} src={photoSrc(form.avatarId)} className="size-20 text-2xl" />
            <div className="grid gap-1">
              <span className="text-sm font-medium">Ảnh đại diện</span>
              <Button type="button" variant="outline" className="w-fit" onClick={() => setPicker("avatar")}>{form.avatarId ? "Đổi ảnh đại diện" : "Thêm ảnh đại diện"}</Button>
            </div>
          </div>
          <div className="grid gap-2">
            <span className="text-sm font-medium">Ảnh bìa</span>
            {cover && <img src={cover} alt="Ảnh bìa đang chọn" className="aspect-4/1 w-full rounded-lg object-cover" />}
            <Button type="button" variant="outline" className="w-fit" onClick={() => setPicker("cover")}>{form.coverId ? "Đổi ảnh bìa" : "Tải ảnh bìa riêng"}</Button>
          </div>
          <p className="text-xs text-muted-foreground">Gỡ hẳn ảnh đang dùng ở <Link href="/tutor/profile" className="font-medium text-primary hover:underline">Hồ sơ cá nhân</Link>, có hiệu lực ngay.</p>
          <Field label="Họ tên"><Input required maxLength={100} autoComplete="name" {...text("fullName")} /></Field>
          <Field label="Tiêu đề hồ sơ" optional hint="Một dòng hiện ngay dưới tên bạn. Đừng ghi số điện thoại hay email."><Input maxLength={120} {...text("headline")} /></Field>
          <Field label="Giới thiệu" optional hint="Học sinh đọc phần này đầu tiên. Đừng ghi số điện thoại hay email."><Textarea maxLength={2000} rows={5} {...text("bio")} /></Field>
          <Field label="Học vấn" optional hint="Trường, ngành, năm học hoặc năm tốt nghiệp."><Textarea maxLength={1000} {...text("education")} /></Field>
          <Field label="Kinh nghiệm" optional hint="Tự khai. Giấy tờ chứng minh gửi ở Hồ sơ giảng dạy."><Textarea maxLength={2000} {...text("experience")} /></Field>
          <Field label="Bắt đầu dạy từ năm" optional hint="Hiện thành số năm kinh nghiệm."><SinceInput value={form.teachingSince} onChange={(teachingSince) => set({ teachingSince })} /></Field>
          <Field label="Phương pháp giảng dạy" optional hint="Một buổi học của bạn diễn ra thế nào."><Textarea maxLength={2000} {...text("teachingMethod")} /></Field>
        </CardContent>
      </Card>
      <ErrorBox error={error} />
      <div className="flex flex-wrap items-center gap-2">
        <Button type="submit" disabled={pending || !form.fullName.trim() || !(approved ? canSend : dirty)}>{pending ? "Đang gửi…" : approved ? "Gửi duyệt bản sửa" : "Lưu hồ sơ"}</Button>
        <Link href="/tutor/profile" className={buttonVariants({ variant: "ghost" })}>Hủy</Link>
        {approved && likePublic && <span role="status" className="text-sm text-muted-foreground">Nội dung đang giống bản hiện tại.</span>}
      </div>
      <PhotoPicker kind="avatar" open={picker === "avatar"} onClose={() => setPicker(null)}
        onSave={savePhoto("avatar")} removeLabel="Bỏ ảnh mới" saveLabel="Dùng ảnh này" onRemove={form.avatarId && form.avatarId !== p.avatarId ? async () => set({ avatarId: p.avatarId }) : undefined} />
      <PhotoPicker kind="cover" open={picker === "cover"} onClose={() => setPicker(null)}
        onSave={savePhoto("cover")} removeLabel="Bỏ ảnh mới" saveLabel="Dùng ảnh này" onRemove={form.coverId && form.coverId !== p.coverId ? async () => set({ coverId: p.coverId }) : undefined} />
    </form>
  );
}
