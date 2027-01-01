import { MapPin } from "lucide-react";
import { MODE_LABEL } from "@/config/labels";
import { teachesAt } from "@/features/places/place";
import type { useCatalog } from "@/features/tutors/catalog";
import { fmtMoney } from "@/lib/api";
import type { PublicTutor } from "@/types/api";
import { NoPrices, type Tuition } from "./fee";
import { Options } from "./options";
import { PlaceField } from "./place-field";
import { modesOf, type Draft, type RequestFlow } from "./request-flow";

/** Code-to-name helpers of the catalog, loaded once by the tutor page. */
export type Names = Pick<ReturnType<typeof useCatalog>, "subject" | "level">;

export function StepSubject({ tutor, names, tuition, draft, warned, choose }: { tutor: PublicTutor; names: Names; tuition: Tuition; draft: Draft; warned: boolean; choose: RequestFlow["choose"] }) {
  const modes = modesOf(tutor);
  const price = (mode: Draft["mode"]) => {
    const p = tuition.data?.find((x) => x.mode === mode);
    return p ? <span className="font-semibold text-heading tabular-nums">{fmtMoney(p.perSession)}/buổi</span> : tuition.loading ? "Đang tải học phí…" : "Chưa có học phí dự kiến";
  };
  const key = (s: PublicTutor["subjects"][number]) => `${s.subjectCode}:${s.levelCode}`;
  return (
    <div className="grid gap-6">
      <Options legend="Môn và cấp học" name="request-subject" className="sm:grid-cols-2" value={draft.subject && key(draft.subject)}
        options={tutor.subjects.map((s) => ({ value: key(s), label: names.subject(s.subjectCode), detail: names.level(s.levelCode) }))}
        onChange={(v) => choose({ subject: tutor.subjects.find((s) => key(s) === v) ?? null })} />
      <Options legend="Hình thức học" name="request-mode" className="sm:grid-cols-2" value={draft.mode} onChange={(mode) => choose({ mode })}
        options={modes.map((m) => ({ value: m, label: MODE_LABEL[m], detail: <>{price(m)}<br />{m === "ONLINE" ? "Học qua link phòng học của gia sư" : "Gia sư tới địa điểm bạn chọn"}</> }))} />
      {draft.mode === "OFFLINE" && <PlaceField tutorId={tutor.accountId} place={draft.place} missing={warned} choose={choose} />}
      <div className="grid gap-2 text-sm text-muted-foreground">
        {draft.mode === "OFFLINE" && teachesAt(tutor) && (
          <p className="flex gap-2">
            <MapPin className="mt-0.5 size-4 shrink-0" aria-hidden />
            <span>Khu vực gia sư nhận dạy trực tiếp: <span className="text-foreground">{teachesAt(tutor)}</span>.</span>
          </p>
        )}
        {tuition.data || tuition.loading ? <p>Học phí dự kiến theo Hạng hiện tại của gia sư (Hạng {tutor.rank}) và hình thức học.</p> : <NoPrices tuition={tuition} />}
      </div>
    </div>
  );
}
