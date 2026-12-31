"use client";
import { useState } from "react";
import Link from "next/link";
import { ErrorBox, Field, NativeSelect, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { MODE_LABEL } from "@/config/labels";
import { useCatalog } from "@/features/tutors/catalog";
import { NO_FILTERS, searchQuery, DEFAULT_SORT } from "@/features/tutors/search-params";
import { api } from "@/lib/api";
import type { LearnerInfo, Me } from "@/types/api";

const GRADES = Array.from({ length: 12 }, (_, i) => i + 1);
const NO_CONTACT = "Đừng ghi số điện thoại, email hay số nhà: gia sư đọc được trước khi hai bên chốt lịch.";

/** "Nguyễn Văn An · lớp 8" */
export const studentLine = (me: Me, info: LearnerInfo) =>
  [info.learnerKind === "CHILD" ? info.studentName ?? "Con của bạn" : info.learnerKind === "SELF" ? me.fullName ?? "Bạn" : null, info.grade && `lớp ${info.grade}`].filter(Boolean).join(" · ");

/** What the learner told about the lessons they look for, to read; editing happens in EditProfile. */
export function LearnerAbout({ me, info, onEdit }: { me: Me; info: LearnerInfo; onEdit: () => void }) {
  const { subject } = useCatalog();
  const wants = [info.interests.map(subject).join(", "), info.preferredMode && MODE_LABEL[info.preferredMode]].filter(Boolean).join(" · ");
  const query = searchQuery({ filters: { ...NO_FILTERS, subjects: info.interests, mode: info.preferredMode ?? "" }, sort: DEFAULT_SORT, page: 0 });
  return (
    <Card>
      <CardHeader><CardTitle>Giới thiệu</CardTitle></CardHeader>
      <CardContent className="grid gap-5">
        <dl className="grid gap-4 md:grid-cols-2">
          <Fact label="Người học" value={studentLine(me, info)} ask="Ai sẽ học, lớp mấy?" onEdit={onEdit} />
          <Fact label="Mục tiêu học" value={info.goal} ask="Bạn muốn đạt điều gì?" onEdit={onEdit} />
          <Fact label="Môn quan tâm" value={wants} ask="Chọn môn bạn muốn học" onEdit={onEdit} />
          <Fact label="Về bạn" value={info.bio} ask="Viết vài dòng giới thiệu" onEdit={onEdit} />
        </dl>
        {(info.interests.length > 0 || info.preferredMode) && <Link href={`/tutors?${query}`} className={buttonVariants({ variant: "outline", className: "w-fit" })}>Tìm gia sư phù hợp</Link>}
        <p className="rounded-lg bg-muted px-3 py-2 text-sm text-muted-foreground">
          <span className="font-medium text-heading">Gia sư thấy gì?</span> Khi bạn gửi yêu cầu học, gia sư đó thấy họ tên, người học, lớp, mục tiêu và khu vực. Ảnh đại diện và số điện thoại chỉ hiện sau khi kế hoạch đã chốt. Đổi ảnh thì gia sư của các kỳ cũ không thấy ảnh mới. Môn quan tâm, phần về bạn và ảnh bìa chỉ mình bạn thấy.
        </p>
      </CardContent>
    </Card>
  );
}

function Fact({ label, value, ask, onEdit }: { label: string; value: string | null; ask: string; onEdit: () => void }) {
  return (
    <div className="grid content-start gap-1">
      <dt className="text-xs font-semibold text-muted-foreground">{label}</dt>
      <dd className="wrap-anywhere whitespace-pre-line">{value || <button type="button" className="max-md:tap text-left text-primary hover:underline" onClick={onEdit}>{ask}</button>}</dd>
    </div>
  );
}

const toForm = (me: Me, info: LearnerInfo) => ({
  fullName: me.fullName ?? "", learnerKind: info.learnerKind ?? "", studentName: info.studentName ?? "", grade: info.grade ? String(info.grade) : "", goal: info.goal ?? "",
  area: info.area ?? "", interests: info.interests, preferredMode: info.preferredMode ?? "", bio: info.bio ?? "",
});

/** The whole profile in one dialog. Closing it with changes asks first. */
export function EditProfile({ me, info, open, onClose, onSaved }: { me: Me; info: LearnerInfo; open: boolean; onClose: () => void; onSaved: () => Promise<unknown> }) {
  const [dirty, setDirty] = useState(false);
  const [leaving, setLeaving] = useState(false);
  const close = () => { setDirty(false); setLeaving(false); onClose(); };
  return (
    <Modal title="Chỉnh sửa hồ sơ" open={open} onClose={() => (dirty ? setLeaving(true) : close())}>
      {leaving && (
        <div role="alert" className="mb-4 grid gap-2 rounded-lg bg-warning-soft px-3 py-2 text-sm text-warning">
          Bạn có thay đổi chưa lưu.
          <div className="flex flex-wrap gap-2">
            <Button size="sm" autoFocus onClick={() => setLeaving(false)}>Sửa tiếp</Button>
            <Button size="sm" variant="outline" onClick={close}>Bỏ thay đổi</Button>
          </div>
        </div>
      )}
      <EditForm me={me} info={info} onDirty={setDirty} onSaved={async () => { await onSaved(); close(); }} />
    </Modal>
  );
}

function EditForm({ me, info, onDirty, onSaved }: { me: Me; info: LearnerInfo; onDirty: (dirty: boolean) => void; onSaved: () => Promise<unknown> }) {
  const { catalog } = useCatalog();
  const [form, setForm] = useState(() => toForm(me, info));
  const { pending, error, run } = useAction();
  const set = (patch: Partial<typeof form>) => {
    const next = { ...form, ...patch };
    setForm(next);
    onDirty(JSON.stringify(next) !== JSON.stringify(toForm(me, info)));
  };
  const text = (key: "fullName" | "studentName" | "area" | "goal" | "bio") => ({ value: form[key], onChange: (e: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) => set({ [key]: e.target.value }) });

  const save = () => run(async () => {
    const { fullName, grade, ...rest } = form;
    if (fullName.trim() && fullName.trim() !== me.fullName) await api("/v1/identity/me/full-name", { method: "PUT", body: { fullName: fullName.trim() } });
    await api("/v1/identity/me/learner-profile", {
      method: "PUT",
      body: { ...rest, learnerKind: rest.learnerKind || null, preferredMode: rest.preferredMode || null, grade: grade ? Number(grade) : null, coverPreset: info.coverPreset },
    });
    await onSaved();
  });

  return (
    <form className="grid gap-4" onSubmit={(e) => { e.preventDefault(); void save(); }}>
      <Field label="Họ và tên của bạn" optional={!me.fullName} hint="Người đứng tên thuê gia sư. Gia sư nhận yêu cầu học mới của bạn sẽ thấy tên này.">
        <Input required={!!me.fullName} maxLength={100} autoComplete="name" {...text("fullName")} />
      </Field>
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label="Ai là người học" optional>
          <NativeSelect value={form.learnerKind} onChange={(e) => set({ learnerKind: e.target.value as typeof form.learnerKind })}>
            <option value="">Chưa chọn</option><option value="SELF">Tôi</option><option value="CHILD">Con tôi</option>
          </NativeSelect>
        </Field>
        <Field label="Lớp" optional>
          <NativeSelect value={form.grade} onChange={(e) => set({ grade: e.target.value })}>
            <option value="">Chưa chọn</option>{GRADES.map((g) => <option key={g} value={g}>Lớp {g}</option>)}
          </NativeSelect>
        </Field>
      </div>
      {form.learnerKind === "CHILD" && <Field label="Tên gọi của con" optional hint="Chỉ cần tên để gia sư xưng hô."><Input maxLength={100} {...text("studentName")} /></Field>}
      <Field label="Mục tiêu học" optional hint={NO_CONTACT}><Textarea maxLength={500} placeholder="Ví dụ: lấy lại gốc phân số trước kỳ thi giữa kỳ" {...text("goal")} /></Field>
      <Field label="Khu vực" optional hint="Quận hoặc huyện và tỉnh, không ghi số nhà."><Input maxLength={100} placeholder="Cầu Giấy, Hà Nội" {...text("area")} /></Field>
      <fieldset className="grid gap-1.5">
        <legend className="mb-1.5 text-sm font-medium">Môn quan tâm <span className="font-normal text-muted-foreground">(tùy chọn)</span></legend>
        <div className="flex flex-wrap gap-2">
          {catalog?.subjects.map((s) => (
            <label key={s.code} className="flex min-h-9 cursor-pointer items-center gap-2 rounded-lg border border-input px-3 text-sm has-checked:border-primary has-checked:bg-accent has-checked:text-primary has-focus-visible:ring-3 has-focus-visible:ring-ring/50">
              <input type="checkbox" className="size-4 accent-primary" checked={form.interests.includes(s.code)} disabled={!form.interests.includes(s.code) && form.interests.length >= 10}
                onChange={(e) => set({ interests: e.target.checked ? [...form.interests, s.code] : form.interests.filter((c) => c !== s.code) })} />
              {s.name}
            </label>
          ))}
        </div>
      </fieldset>
      <Field label="Hình thức mong muốn" optional>
        <NativeSelect value={form.preferredMode} onChange={(e) => set({ preferredMode: e.target.value as typeof form.preferredMode })}>
          <option value="">Online hoặc trực tiếp</option><option value="ONLINE">{MODE_LABEL.ONLINE}</option><option value="OFFLINE">{MODE_LABEL.OFFLINE}</option>
        </NativeSelect>
      </Field>
      <Field label="Về bạn" optional hint="Chỉ bạn thấy phần này."><Textarea maxLength={500} {...text("bio")} /></Field>
      <ErrorBox error={error} />
      <Button type="submit" className="w-fit" disabled={pending}>{pending ? "Đang lưu…" : "Lưu hồ sơ"}</Button>
    </form>
  );
}
