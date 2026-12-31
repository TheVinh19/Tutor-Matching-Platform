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
import { contentOf, contentRequest, photoSrc, sameContent } from "@/features/tutors/profile-parts";
import { useLoad } from "@/hooks/use-load";
import { api, upload } from "@/lib/api";
import type { MyTutorProfile } from "@/types/api";

/** /tutor/profile/edit: the part of the profile an admin approves. Before the first approval it is saved with the rest of the draft. */
export function EditTutorProfile() {
  const { data: p, error, reload } = useLoad<MyTutorProfile>("/v1/tutors/me/profile");
  return (
    <>
      <Link href="/tutor/profile" className="max-md:tap mb-3 inline-block text-sm font-medium text-primary hover:underline">← Hồ sơ cá nhân</Link>
      <PageTitle title="Chỉnh sửa hồ sơ" description={p?.status === "APPROVED" ? "Nội dung mới hiện công khai sau khi admin duyệt. Trong lúc chờ, người học vẫn thấy bản hiện tại." : undefined} />
      {error?.code === "PROFILE_NOT_FOUND" ? <Blocked>Bạn chưa có hồ sơ gia sư. Hãy khai môn dạy trước.</Blocked>
        : error ? <ErrorBox error={error} onRetry={() => void reload()} />
        : !p ? <div role="status"><span className="sr-only">Đang tải hồ sơ…</span><Skeleton className="h-96" /></div>
        : p.status === "PENDING" ? <Blocked>Hồ sơ đang chờ duyệt lần đầu nên chưa sửa được.</Blocked>
        : <Form profile={p} />}
    </>
  );
}

function Blocked({ children }: { children: React.ReactNode }) {
  return <div className="grid justify-items-start gap-3 rounded-xl border border-dashed bg-white p-5 text-sm"><p>{children}</p><Link href="/tutor/teaching-profile" className={buttonVariants()}>Mở hồ sơ giảng dạy</Link></div>;
}

function Form({ profile: p }: { profile: MyTutorProfile }) {
  const router = useRouter();
  const approved = p.status === "APPROVED";
  // Goes on from what was sent last, whether it still waits or came back.
  const start = contentOf(p.revision?.content ?? p);
  const [form, setForm] = useState(start);
  const [picker, setPicker] = useState<"avatar" | "cover" | null>(null);
  const { pending, error, run } = useAction();
  const set = (patch: Partial<typeof form>) => setForm((f) => ({ ...f, ...patch }));
  const text = (key: "fullName" | "bio" | "experience" | "education" | "teachingMethod") => ({ value: form[key], onChange: (e: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) => set({ [key]: e.target.value }) });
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

  const savePhoto = (kind: "AVATAR" | "COVER") => async (picture: Blob) => {
    const body = new FormData();
    body.append("file", picture, "photo.jpg");
    const { id } = await upload<{ id: string }>(`/v1/tutors/me/photos?kind=${kind}`, body);
    set(kind === "AVATAR" ? { avatarId: id } : { coverId: id });
  };
  const save = () => run(async () => {
    const { path, body } = contentRequest(p, form);
    await api(path, { method: "PUT", body });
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
            {cover && <img src={cover} alt="Ảnh bìa đang chọn" className="aspect-3/1 w-full rounded-lg object-cover" />}
            <Button type="button" variant="outline" className="w-fit" onClick={() => setPicker("cover")}>{form.coverId ? "Đổi ảnh bìa" : "Tải ảnh bìa riêng"}</Button>
          </div>
          <Field label="Họ tên"><Input required maxLength={100} autoComplete="name" {...text("fullName")} /></Field>
          <Field label="Giới thiệu" optional hint="Học sinh đọc phần này đầu tiên. Đừng ghi số điện thoại hay email."><Textarea maxLength={2000} rows={5} {...text("bio")} /></Field>
          <Field label="Học vấn" optional hint="Trường, ngành, năm học hoặc năm tốt nghiệp."><Textarea maxLength={1000} {...text("education")} /></Field>
          <Field label="Kinh nghiệm" optional hint="Tự khai. Giấy tờ chứng minh gửi ở Hồ sơ giảng dạy."><Textarea maxLength={2000} {...text("experience")} /></Field>
          <Field label="Phương pháp giảng dạy" optional hint="Một buổi học của bạn diễn ra thế nào."><Textarea maxLength={2000} {...text("teachingMethod")} /></Field>
        </CardContent>
      </Card>
      <ErrorBox error={error} />
      <div className="flex flex-wrap items-center gap-2">
        <Button type="submit" disabled={pending || !form.fullName.trim() || !(approved ? canSend : dirty)}>{pending ? "Đang gửi…" : approved ? "Gửi duyệt bản sửa" : "Lưu hồ sơ"}</Button>
        <Link href="/tutor/profile" className={buttonVariants({ variant: "ghost" })}>Hủy</Link>
        {approved && likePublic && <span role="status" className="text-sm text-muted-foreground">Nội dung đang giống bản hiện tại.</span>}
      </div>
      <PhotoPicker title="Ảnh đại diện" width={512} height={512} round open={picker === "avatar"} onClose={() => setPicker(null)}
        onSave={savePhoto("AVATAR")} onRemove={form.avatarId ? async () => set({ avatarId: null }) : undefined} />
      <PhotoPicker title="Ảnh bìa" width={1500} height={500} open={picker === "cover"} onClose={() => setPicker(null)}
        onSave={savePhoto("COVER")} onRemove={form.coverId ? async () => set({ coverId: null }) : undefined} />
    </form>
  );
}
