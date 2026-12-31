"use client";
import { useState } from "react";
import { BadgeCheck, CirclePlay } from "lucide-react";
import { ErrorBox, Field, Skeleton, useAction } from "@/components/common";
import { Chips, Facts, MoreLink, ProfilePanel, ProfileSection } from "@/components/profile-section";
import { Button } from "@/components/ui/button";
import { EVIDENCE_LABEL, MODE_LABEL } from "@/config/labels";
import { useCatalog } from "@/features/tutors/catalog";
import { classesDropped, settingsOf, settingsRequest } from "@/features/tutors/profile-parts";
import { groupSubjects } from "@/features/tutors/subject-groups";
import { AreaPicker, ModeSelect } from "@/features/tutors/teaching-fields";
import { useDraft } from "@/hooks/use-draft";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { api, fmtMoney } from "@/lib/api";
import type { MyTutorProfile, PlanCard, ProfileExtras } from "@/types/api";

/** What the tutor teaches and has proven (reviewed on the other page) and how they teach, which counts as soon as it is saved. */
export function TeachingTab({ profile: p, reload }: { profile: MyTutorProfile; reload: () => Promise<void> }) {
  const names = useCatalog();
  const [editing, setEditing] = useState(false);
  return (
    <ProfilePanel>
      <ProfileSection title="Môn và cấp học">
        {p.subjects.length === 0 ? <p className="text-muted-foreground">Chưa chọn môn nào.</p>
          : <Chips items={groupSubjects(p.subjects).map((g) => `${names.subject(g.subjectCode)} · ${names.levels(g.levelCodes)}`)} />}
        <MoreLink href="/tutor/teaching-profile?muc=mon-day">Thêm môn ở Hồ sơ giảng dạy</MoreLink>
      </ProfileSection>
      <ProfileSection title="Cách dạy" onEdit={p.status === "PENDING" || editing ? undefined : () => setEditing(true)}>
        {editing ? <SettingsForm profile={p} names={names} onClose={() => setEditing(false)} reload={reload} /> : (
          <>
            <Facts rows={[["Hình thức", MODE_LABEL[p.teachingMode]], ["Khu vực dạy trực tiếp", p.teachingMode !== "ONLINE" && (p.areaCodes.map(names.area).join("; ") || "Chưa chọn")]]} />
            {p.status === "PENDING" && <p className="text-muted-foreground">Sửa được sau khi hồ sơ được duyệt.</p>}
          </>
        )}
      </ProfileSection>
      <ProfileSection title="Học phí">
        <p>Theo Hạng do Lumi quy định, gia sư không tự đặt giá.</p>
        {p.publicVisible && <Tuition id={p.accountId} rank={p.rank} />}
      </ProfileSection>
      <Checked subject={names.subject} />
    </ProfilePanel>
  );
}

function Tuition({ id, rank }: { id: string; rank: number }) {
  const { data, error, reload } = useLoad<{ mode: "ONLINE" | "OFFLINE"; perSession: number }[]>(`/v1/tutors/${id}/tuition`);
  if (error) return <ErrorBox error={error} onRetry={() => void reload()} />;
  return data ? <Facts rows={data.map((t) => [`${MODE_LABEL[t.mode]}, Hạng ${rank}`, `${fmtMoney(t.perSession)} một buổi`])} /> : <Skeleton className="h-10" />;
}

function Checked({ subject }: { subject: (code: string) => string }) {
  const { data, error, reload } = useLoad<ProfileExtras>("/v1/tutors/me/extras");
  const evidence = data?.evidence.filter((e) => e.status === "APPROVED") ?? [];
  const videos = data?.videos.filter((v) => v.status === "APPROVED") ?? [];
  return (
    <ProfileSection title="Bằng cấp và video đã duyệt">
      <ErrorBox error={error} onRetry={() => void reload()} />
      {!data && !error && <Skeleton className="h-16" />}
      {data && evidence.length + videos.length === 0 && <p className="text-muted-foreground">Chưa có bằng cấp, kinh nghiệm hay video nào được duyệt.</p>}
      <ul className="grid gap-3 empty:hidden">
        {evidence.map((e) => (
          <li key={e.id} className="flex gap-2.5">
            <BadgeCheck className="mt-0.5 size-4 shrink-0 text-success" aria-hidden />
            <span className="min-w-0 wrap-anywhere"><span className="font-medium">{e.title}</span><span className="block text-[13px] text-muted-foreground">{EVIDENCE_LABEL[e.kind]} · {e.subjectCodes.map(subject).join(", ")}</span></span>
          </li>
        ))}
        {videos.map((v) => (
          <li key={v.id} className="flex gap-2.5">
            <CirclePlay className="mt-0.5 size-4 shrink-0 text-primary" aria-hidden />
            <a href={v.url} target="_blank" rel="noreferrer" className="max-md:tap min-w-0 wrap-anywhere text-primary hover:underline">{v.title ?? "Video dạy minh họa"}</a>
          </li>
        ))}
      </ul>
      <MoreLink href="/tutor/teaching-profile?muc=minh-chung">Gửi thêm minh chứng hoặc video</MoreLink>
    </ProfileSection>
  );
}

function SettingsForm({ profile, names, reload, onClose }: { profile: MyTutorProfile; names: ReturnType<typeof useCatalog>; reload: () => Promise<void>; onClose: () => void }) {
  // Only what this form shows: the languages and the cover may be changed elsewhere on the page while it is open.
  const [form, setForm] = useDraft({ teachingMode: profile.teachingMode, areaCodes: profile.areaCodes });
  const { pending, error, run } = useAction();
  const now = useNow();
  const changesMode = form.teachingMode !== profile.teachingMode;
  // Only read when it matters: a tutor who teaches both ways drops nothing by adding one.
  const plans = useLoad<PlanCard[]>(changesMode && form.teachingMode !== "FLEX" ? "/v1/bookings/plans/me" : null);
  // Not known yet, or not to be had: the tutor must see the number before saving.
  const unknown = changesMode && form.teachingMode !== "FLEX" && !plans.data;
  const dropped = changesMode && plans.data ? classesDropped(plans.data, form.teachingMode, now) : 0;
  const dirty = JSON.stringify(form) !== JSON.stringify({ teachingMode: profile.teachingMode, areaCodes: profile.areaCodes });
  const save = () => run(async () => {
    const { path, body } = settingsRequest(profile, { ...settingsOf(profile), ...form });
    await api(path, { method: "PUT", body });
    await reload();
    onClose();
  });
  return (
    <form className="grid gap-5" onSubmit={(e) => { e.preventDefault(); void save(); }}>
      <Field label="Hình thức dạy" hint="Kế hoạch đã có giữ nguyên hình thức.">
        <ModeSelect value={form.teachingMode} onChange={(teachingMode) => setForm({ ...form, teachingMode })} />
      </Field>
      {unknown && !plans.error && <Skeleton className="h-10" />}
      {unknown && plans.error && <ErrorBox error={plans.error} onRetry={() => void plans.reload()} />}
      {dropped > 0 && (
        <p role="alert" className="rounded-lg bg-warning-soft px-3 py-2 text-sm text-warning">
          Bạn có {dropped} lớp đang học {MODE_LABEL[form.teachingMode === "ONLINE" ? "OFFLINE" : "ONLINE"].toLowerCase()}. Các lớp này vẫn học hết kỳ, nhưng học sinh không gia hạn được theo hình thức đó.
        </p>
      )}
      {form.teachingMode !== "ONLINE" && <AreaPicker catalog={names.catalog} value={form.areaCodes} onChange={(areaCodes) => setForm({ ...form, areaCodes })} />}
      <ErrorBox error={error} />
      <div className="flex flex-wrap gap-2">
        <Button type="submit" disabled={pending || unknown || !dirty}>{pending ? "Đang lưu…" : dropped > 0 ? "Vẫn lưu" : "Lưu thay đổi"}</Button>
        <Button variant="ghost" disabled={pending} onClick={onClose}>Hủy</Button>
      </div>
    </form>
  );
}
