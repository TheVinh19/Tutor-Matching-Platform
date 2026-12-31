"use client";
import { useState } from "react";
import Link from "next/link";
import { ErrorBox, Field, Skeleton, useAction } from "@/components/common";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { LANGUAGE_LABEL, MODE_LABEL } from "@/config/labels";
import { useCatalog } from "@/features/tutors/catalog";
import { classesDropped, settingsOf, settingsRequest } from "@/features/tutors/profile-parts";
import { groupSubjects } from "@/features/tutors/subject-groups";
import { AreaPicker, LanguagePicker, ModeSelect } from "@/features/tutors/teaching-fields";
import { useLoad } from "@/hooks/use-load";
import { useNow } from "@/hooks/use-now";
import { api } from "@/lib/api";
import type { MyTutorProfile, PlanCard } from "@/types/api";

/** What the tutor teaches (reviewed on the other page) and how, which counts as soon as it is saved. */
export function TeachingTab({ profile: p, reload }: { profile: MyTutorProfile; reload: () => Promise<void> }) {
  const names = useCatalog();
  return (
    <div className="grid gap-4">
      <Card>
        <CardHeader><CardTitle>Môn và cấp học</CardTitle></CardHeader>
        <CardContent className="grid gap-3">
          {p.subjects.length === 0 ? <p className="text-muted-foreground">Chưa chọn môn nào.</p>
            : <ul className="flex flex-wrap gap-2">{groupSubjects(p.subjects).map((g) => <li key={g.key} className="rounded-lg bg-muted px-3 py-1.5 text-sm font-medium text-heading">{names.subject(g.subjectCode)} · {names.levels(g.levelCodes)}</li>)}</ul>}
          <Link href="/tutor/teaching-profile?muc=mon-day" className="max-md:tap w-fit text-sm font-medium text-primary hover:underline">Thêm môn, gửi minh chứng và video</Link>
        </CardContent>
      </Card>
      {p.status === "PENDING" ? <Settings profile={p} names={names} /> : <SettingsForm key={JSON.stringify(settingsOf(p))} profile={p} names={names} reload={reload} />}
    </div>
  );
}

function Settings({ profile: p, names }: { profile: MyTutorProfile; names: ReturnType<typeof useCatalog> }) {
  return (
    <Card>
      <CardHeader><CardTitle>Cách dạy</CardTitle></CardHeader>
      <CardContent className="grid gap-1.5 text-sm">
        <p>Hình thức: {MODE_LABEL[p.teachingMode]}</p>
        {p.teachingMode !== "ONLINE" && <p>Địa bàn: {p.areaCodes.map(names.area).join("; ") || "Chưa chọn"}</p>}
        <p>Ngôn ngữ: {p.languages.map((l) => LANGUAGE_LABEL[l]).join(", ") || "Chưa chọn"}</p>
        <p className="text-muted-foreground">Sửa được sau khi hồ sơ được duyệt.</p>
      </CardContent>
    </Card>
  );
}

function SettingsForm({ profile, names, reload }: { profile: MyTutorProfile; names: ReturnType<typeof useCatalog>; reload: () => Promise<void> }) {
  const [form, setForm] = useState(() => settingsOf(profile));
  const { pending, error, run } = useAction();
  const now = useNow();
  const changesMode = form.teachingMode !== profile.teachingMode;
  // Only read when it matters: a tutor who teaches both ways drops nothing by adding one.
  const plans = useLoad<PlanCard[]>(changesMode && form.teachingMode !== "FLEX" ? "/v1/bookings/plans/me" : null);
  // Not known yet, or not to be had: the tutor must see the number before saving.
  const unknown = changesMode && form.teachingMode !== "FLEX" && !plans.data;
  const dropped = changesMode && plans.data ? classesDropped(plans.data, form.teachingMode, now) : 0;
  const dirty = JSON.stringify(form) !== JSON.stringify(settingsOf(profile));
  const save = () => run(async () => {
    const { path, body } = settingsRequest(profile, form);
    await api(path, { method: "PUT", body });
    await reload();
  });
  return (
    <Card>
      <CardHeader><CardTitle>Cách dạy</CardTitle></CardHeader>
      <CardContent>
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
          <LanguagePicker value={form.languages} onChange={(languages) => setForm({ ...form, languages })} />
          <ErrorBox error={error} />
          <Button type="submit" className="w-fit" disabled={pending || unknown || !dirty}>{pending ? "Đang lưu…" : dropped > 0 ? "Vẫn lưu" : dirty ? "Lưu thay đổi" : "Đã lưu"}</Button>
        </form>
      </CardContent>
    </Card>
  );
}
