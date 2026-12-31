"use client";
import { EditDialog, EditField } from "@/components/edit-dialog";
import { basicsWrong } from "@/features/identity/basics";
import { reloadMe } from "@/features/identity/use-me";
import { editBase, partRequest, settingsOf, settingsRequest } from "@/features/tutors/profile-parts";
import { LanguagePicker, SinceInput } from "@/features/tutors/teaching-fields";
import { api, ApiError, partlySaved } from "@/lib/api";
import { isoToday } from "@/lib/week";
import type { Me, MyTutorProfile, ProfileContent } from "@/types/api";

export type TutorPart = "top" | "bio" | "education" | "experience" | "teachingMethod" | "languages";
const NO_CONTACT = "Đừng ghi số điện thoại hay email.";

/** Sends what changed: to an admin once the profile is approved, else into the draft. reload: shows what is there now if this page was behind. */
export async function sendContent(p: MyTutorProfile, change: Partial<ProfileContent>, reload: () => Promise<unknown>) {
  const request = partRequest(p, change);
  if (!request) return;
  try {
    await api(request.path, request);
  } catch (e) {
    if (!(e instanceof ApiError) || e.code !== "REVISION_CHANGED") throw e;
    await reload();
    throw new ApiError(e.status, e.code, CHANGED);
  }
}
export const CHANGED = "Bản sửa trước vừa được xử lý hoặc thay ở nơi khác. Lumi đã tải lại nội dung mới nhất và giữ phần bạn vừa sửa. Hãy xem lại rồi gửi lần nữa.";

/** What an admin will look at first, said before it is sent. */
const Waits = ({ profile: p }: { profile: MyTutorProfile }) => p.status === "APPROVED"
  && <p className="rounded-lg bg-info-soft px-3 py-2">Phần này hiện công khai. Học sinh vẫn thấy bản hiện tại cho tới khi admin duyệt bản mới.</p>;

const sinceWrong = (year: number | null) => {
  const now = Number(isoToday().slice(0, 4));
  return year !== null && (year < 1970 || year > now) ? { teachingSince: `Nhập năm từ 1970 đến ${now}.` } : {};
};

type Dialog = { open: boolean; onClose: () => void; reload: () => Promise<unknown>; onSaved: (words: string) => Promise<unknown> };

const TEXTS = {
  bio: { title: "Giới thiệu", max: 2000, hint: `Học sinh đọc phần này đầu tiên: bạn dạy thế nào, hợp với ai. ${NO_CONTACT}` },
  education: { title: "Học vấn", max: 1000, hint: "Trường, ngành, năm học hoặc năm tốt nghiệp." },
  experience: { title: "Kinh nghiệm", max: 2000, hint: "Tự khai. Giấy tờ chứng minh gửi ở Hồ sơ giảng dạy." },
  teachingMethod: { title: "Phương pháp giảng dạy", max: 2000, hint: "Một buổi học của bạn diễn ra thế nào." },
} as const;

/** One dialog per text; the year goes with the experience. */
export function EditText({ part, profile: p, onSaved, reload, ...dialog }: Dialog & { part: keyof typeof TEXTS; profile: MyTutorProfile }) {
  const { title, max, hint } = TEXTS[part];
  const base = editBase(p);
  const approved = p.status === "APPROVED";
  return (
    <EditDialog title={title} {...dialog} submit={approved ? "Gửi duyệt" : undefined} start={{ [part]: base[part], teachingSince: base.teachingSince } as Pick<ProfileContent, "teachingSince"> & Partial<ProfileContent>}
      check={(f) => sinceWrong(f.teachingSince)} save={async (f) => { await sendContent(p, f, reload); await onSaved(approved ? SENT : SAVED); }}>
      {(e) => (
        <>
          <Waits profile={p} />
          <EditField editing={e} name={part} label={title} multiline max={max} hint={hint} />
          {part === "experience" && (
            <EditField editing={e} name="teachingSince" label="Bắt đầu dạy từ năm" hint="Hiện thành số năm kinh nghiệm.">
              {(c) => <SinceInput {...c} value={e.form.teachingSince} onChange={(teachingSince) => e.set({ teachingSince })} />}
            </EditField>
          )}
        </>
      )}
    </EditDialog>
  );
}
export const SAVED = "Đã lưu thay đổi.";
export const SENT = "Đã gửi duyệt. Học sinh vẫn thấy bản hiện tại.";

export function EditLanguages({ profile: p, onSaved, reload: _, ...dialog }: Dialog & { profile: MyTutorProfile }) {
  return (
    <EditDialog title="Ngôn ngữ dạy" {...dialog} start={{ languages: p.languages }} save={async ({ languages }) => {
      const { path, body } = settingsRequest(p, { ...settingsOf(p), languages });
      await api(path, { method: "PUT", body });
      await onSaved(SAVED);
    }}>
      {(e) => <LanguagePicker value={e.form.languages} onChange={(languages) => e.set({ languages })} />}
    </EditDialog>
  );
}

/**
 * The top of the page. The name and the headline belong to the reviewed profile, the rest to the account, in another service: so they are two
 * requests, and pressing save again after the second one failed sends only that one, because the first is no difference any more.
 * profile: null while there is none, or while the first review locks it.
 */
export function EditTutorTop({ me, profile: p, onSaved, reload, ...dialog }: Dialog & { me: Me; profile: MyTutorProfile | null }) {
  const base = p && editBase(p);
  const start = { fullName: base?.fullName ?? "", headline: base?.headline ?? "", phone: me.phone ?? "", birthDate: me.birthDate ?? "" };
  const save = async (f: typeof start) => {
    const own = f.phone.trim() !== start.phone || f.birthDate !== start.birthDate;
    const shown = f.fullName.trim() !== start.fullName || f.headline.trim() !== start.headline;
    if (own) {
      await api("/v1/identity/me/basics", { method: "PUT", body: { phone: f.phone.trim() || null, birthDate: f.birthDate || null } });
      await reloadMe();
    }
    if (p && shown) {
      try {
        await sendContent(p, { fullName: f.fullName, headline: f.headline }, reload);
      } catch (e) {
        throw own ? partlySaved("Đã lưu thông tin riêng. Phần hiện công khai chưa gửi được: ", e) : e;
      }
    }
    const waits = shown && p?.status === "APPROVED";
    await onSaved(waits && own ? "Đã lưu thông tin riêng. Phần công khai đang chờ duyệt." : waits ? SENT : SAVED);
  };
  return (
    <EditDialog title="Sửa thông tin" {...dialog} start={start} save={save}
      check={(f) => ({ ...basicsWrong(p ? f : { phone: f.phone, birthDate: f.birthDate }, { fullName: p && "x", phone: me.phone }, isoToday()) })}>
      {(e) => (
        <>
          {p && (
            <Group title="Hiện công khai" text={p.status === "APPROVED" ? "Admin duyệt xong mới đổi trên trang công khai." : "Lưu vào bản nháp hồ sơ."}>
              <EditField editing={e} name="fullName" label="Họ và tên" required max={100} autoComplete="name" hint="Khớp với tên trên bằng cấp." />
              <EditField editing={e} name="headline" label="Tiêu đề hồ sơ" max={120} placeholder="Gia sư Toán THPT, chuyên luyện thi đại học" hint={`Một dòng hiện ngay dưới tên. ${NO_CONTACT}`} />
            </Group>
          )}
          <Group title="Thông tin riêng" text="Có hiệu lực ngay khi lưu.">
            <EditField editing={e} name="phone" label="Số điện thoại" required={!!me.phone} type="tel" inputMode="tel" autoComplete="tel-national" hint="Chỉ học sinh đã chốt kế hoạch với bạn, CSKH và quản trị viên khi hỗ trợ mới thấy." />
            <EditField editing={e} name="birthDate" label="Ngày sinh" type="date" min="1900-01-01" last={isoToday()} hint="Chỉ bạn thấy." />
          </Group>
        </>
      )}
    </EditDialog>
  );
}

function Group({ title, text, children }: { title: string; text: string; children: React.ReactNode }) {
  return (
    <fieldset className="grid gap-4 border-t pt-4 first:border-0 first:pt-0">
      <legend className="sr-only">{title}</legend>
      <div aria-hidden><p className="font-bold text-heading">{title}</p><p className="text-xs text-muted-foreground">{text}</p></div>
      {children}
    </fieldset>
  );
}
