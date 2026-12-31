"use client";
import { NativeSelect } from "@/components/common";
import { EditDialog, EditField, type Editing } from "@/components/edit-dialog";
import { MODE_LABEL } from "@/config/labels";
import { basicsWrong } from "@/features/identity/basics";
import { useCatalog } from "@/features/tutors/catalog";
import { api, partlySaved } from "@/lib/api";
import { isoToday } from "@/lib/week";
import type { LearnerInfo, Me } from "@/types/api";

const GRADES = Array.from({ length: 12 }, (_, i) => i + 1);
const NO_CONTACT = "Đừng ghi số điện thoại, email hay số nhà.";
type Props = { me: Me; info: LearnerInfo; open: boolean; onClose: () => void; onSaved: () => Promise<unknown> };

/** "Nguyễn Văn An · lớp 8" */
export const studentLine = (me: Me, info: LearnerInfo) =>
  [info.learnerKind === "CHILD" ? info.studentName ?? "Con của bạn" : info.learnerKind === "SELF" ? me.fullName ?? "Bạn" : null, info.grade && `lớp ${info.grade}`].filter(Boolean).join(" · ");

const topOf = (me: Me, info: LearnerInfo) => ({ fullName: me.fullName ?? "", headline: info.headline ?? "", phone: me.phone ?? "", birthDate: me.birthDate ?? "", area: info.area ?? "" });
const studentOf = (info: LearnerInfo) => ({ learnerKind: info.learnerKind ?? "", studentName: info.studentName ?? "", grade: info.grade ? String(info.grade) : "", school: info.school ?? "" });

/** Both replace what is there as a whole, so what a dialog does not show goes along unchanged. */
const putTop = (top: ReturnType<typeof topOf>) => api("/v1/identity/me/basics", { method: "PUT", body: { ...top, phone: top.phone.trim() || null, birthDate: top.birthDate || null } });
export const putInfo = (info: LearnerInfo, change: object) => api("/v1/identity/me/learner-profile", { method: "PUT", body: { ...info, ...change } });
const studentBody = (f: ReturnType<typeof studentOf>) => ({ ...f, learnerKind: f.learnerKind || null, grade: f.grade ? Number(f.grade) : null });

/** The top of the profile: who the account holder is and how to reach them. */
export function EditTop({ me, info, open, onClose, onSaved }: Props) {
  return (
    <EditDialog title="Sửa thông tin" open={open} onClose={onClose} start={topOf(me, info)} check={(f) => basicsWrong(f, me, isoToday())} save={async (f) => { await putTop(f); await onSaved(); }}>
      {(e) => (
        <>
          <EditField editing={e} name="fullName" label="Họ và tên" required={!!me.fullName} max={100} autoComplete="name" hint="Tên của bạn, người đứng tên thuê gia sư." />
          <EditField editing={e} name="headline" label="Tiêu đề hồ sơ" max={120} hint="Một dòng nói về bạn. Chỉ bạn thấy." />
          <EditField editing={e} name="phone" label="Số điện thoại" required={!!me.phone} type="tel" inputMode="tel" autoComplete="tel-national" hint="Chỉ gia sư đã chốt kế hoạch với bạn, CSKH và quản trị viên khi hỗ trợ mới thấy." />
          <EditField editing={e} name="birthDate" label="Ngày sinh" type="date" min="1900-01-01" last={isoToday()} hint="Chỉ bạn thấy." />
          <EditField editing={e} name="area" label="Khu vực" max={100} placeholder="Cầu Giấy, Hà Nội" hint="Quận hoặc huyện và tỉnh, không ghi số nhà." />
        </>
      )}
    </EditDialog>
  );
}

export function EditAbout({ info, open, onClose, onSaved }: Props) {
  return (
    <EditDialog title="Về bạn" open={open} onClose={onClose} start={{ bio: info.bio ?? "", hobbies: info.hobbies ?? "" }} save={async (f) => { await putInfo(info, f); await onSaved(); }}>
      {(e) => (
        <>
          <EditField editing={e} name="bio" label="Giới thiệu" multiline max={500} hint="Chỉ bạn thấy." />
          <EditField editing={e} name="hobbies" label="Sở thích" max={200} hint="Chỉ bạn thấy." />
        </>
      )}
    </EditDialog>
  );
}

function StudentFields<T extends { learnerKind: string; studentName: string; grade: string }>({ editing: e }: { editing: Editing<T> }) {
  const choose = (key: "learnerKind" | "grade") => (event: React.ChangeEvent<HTMLSelectElement>) => e.set({ [key]: event.target.value } as Partial<T>);
  return (
    <>
      <div className="grid gap-4 sm:grid-cols-2">
        <EditField editing={e} name="learnerKind" label="Ai là người học">
          {(c) => <NativeSelect {...c} value={e.form.learnerKind} onChange={choose("learnerKind")}><option value="">Chưa chọn</option><option value="SELF">Tôi</option><option value="CHILD">Con tôi</option></NativeSelect>}
        </EditField>
        <EditField editing={e} name="grade" label="Lớp">
          {(c) => <NativeSelect {...c} value={e.form.grade} onChange={choose("grade")}><option value="">Chưa chọn</option>{GRADES.map((g) => <option key={g} value={g}>Lớp {g}</option>)}</NativeSelect>}
        </EditField>
      </div>
      {e.form.learnerKind === "CHILD" && <EditField editing={e} name="studentName" label="Tên gọi của con" max={100} hint="Chỉ cần tên để gia sư xưng hô." />}
    </>
  );
}

export function EditStudent({ info, open, onClose, onSaved }: Props) {
  return (
    <EditDialog title="Người học" open={open} onClose={onClose} start={studentOf(info)} save={async (f) => { await putInfo(info, studentBody(f)); await onSaved(); }}>
      {(e) => (
        <>
          <StudentFields editing={e} />
          <EditField editing={e} name="school" label="Trường của người học" max={120} hint="Chỉ bạn thấy, không gửi cho gia sư." />
        </>
      )}
    </EditDialog>
  );
}

const Goal = <T extends { goal: string }>({ editing }: { editing: Editing<T> }) => (
  <EditField editing={editing} name="goal" label="Mục tiêu học" multiline max={500} placeholder="Ví dụ: lấy lại gốc phân số trước kỳ thi giữa kỳ" hint={`Gia sư đọc được khi bạn gửi yêu cầu. ${NO_CONTACT}`} />
);

export function EditNeeds({ info, open, onClose, onSaved }: Props) {
  const { catalog } = useCatalog();
  return (
    <EditDialog title="Nhu cầu học" open={open} onClose={onClose} start={{ interests: info.interests, goal: info.goal ?? "", preferredMode: info.preferredMode ?? "" }}
      save={async (f) => { await putInfo(info, { ...f, preferredMode: f.preferredMode || null }); await onSaved(); }}>
      {(e) => {
        const { interests, preferredMode } = e.form;
        return (
          <>
            <fieldset className="grid gap-1.5">
              <legend className="mb-1.5 font-medium">Môn quan tâm <span className="font-normal text-muted-foreground">(tùy chọn)</span></legend>
              <div className="flex flex-wrap gap-2">
                {catalog?.subjects.map((s) => (
                  <label key={s.code} className="flex min-h-9 cursor-pointer items-center gap-2 rounded-lg border border-input px-3 has-checked:border-primary has-checked:bg-accent has-checked:text-primary has-focus-visible:ring-3 has-focus-visible:ring-ring/50">
                    <input type="checkbox" className="size-4 accent-primary" checked={interests.includes(s.code)} disabled={!interests.includes(s.code) && interests.length >= 10}
                      onChange={(event) => e.set({ interests: event.target.checked ? [...interests, s.code] : interests.filter((c) => c !== s.code) })} />
                    {s.name}
                  </label>
                ))}
              </div>
            </fieldset>
            <Goal editing={e} />
            <EditField editing={e} name="preferredMode" label="Hình thức mong muốn">
              {(c) => (
                <NativeSelect {...c} value={preferredMode} onChange={(event) => e.set({ preferredMode: event.target.value as typeof preferredMode })}>
                  <option value="">Online hoặc trực tiếp</option><option value="ONLINE">{MODE_LABEL.ONLINE}</option><option value="OFFLINE">{MODE_LABEL.OFFLINE}</option>
                </NativeSelect>
              )}
            </EditField>
          </>
        );
      }}
    </EditDialog>
  );
}

/** While sending a request: exactly what the tutor will see, whichever part of the profile it belongs to. */
export function EditForRequest({ me, info, open, onClose, onSaved }: Props) {
  const top = topOf(me, info);
  const { school, ...student } = studentOf(info);
  return (
    <EditDialog title="Gia sư sẽ thấy về bạn" open={open} onClose={onClose} start={{ fullName: top.fullName, area: top.area, goal: info.goal ?? "", ...student }}
      check={(f) => basicsWrong({ ...top, ...f }, me, isoToday())}
      save={async ({ fullName, area, goal, ...f }) => {
        const moved = fullName.trim() !== top.fullName || area.trim() !== top.area;
        if (moved) await putTop({ ...top, fullName, area });
        try {
          await putInfo(info, { area, goal, ...studentBody({ ...f, school }) });
        } catch (e) {
          if (!moved) throw e;
          await onSaved(); // the step behind shows what the tutor gets now, and the next try sends only the rest
          throw partlySaved("Đã lưu họ tên và khu vực. Phần còn lại chưa lưu được: ", e);
        }
        await onSaved();
      }}>
      {(e) => (
        <>
          <EditField editing={e} name="fullName" label="Họ và tên của bạn" required={!!me.fullName} max={100} autoComplete="name" hint="Người đứng tên thuê gia sư." />
          <StudentFields editing={e} />
          <Goal editing={e} />
          <EditField editing={e} name="area" label="Khu vực" max={100} placeholder="Cầu Giấy, Hà Nội" hint="Quận hoặc huyện và tỉnh, không ghi số nhà." />
        </>
      )}
    </EditDialog>
  );
}
