import { DatePicker } from "@/components/date-picker";
import { Button } from "@/components/ui/button";
import { DAY_LABEL, MODE_LABEL } from "@/config/labels";
import { fmtDate } from "@/lib/api";
import { weekday } from "@/lib/calendar";
import { SESSION } from "@/lib/week";
import type { PublicTutor } from "@/types/api";
import { FeeEstimate, type Tuition } from "./fee";
import { Lost } from "./lost";
import { Options } from "./options";
import { PlaceField } from "./place-field";
import { endOf, maxPerWeek, PER_WEEK, problem, WEEKS, type RequestFlow, type RequestState } from "./request-flow";
import type { Names } from "./step-subject";

export function StepPlan({ tutor, names, tuition, state, flow }: { tutor: PublicTutor; names: Names; tuition: Tuition; state: RequestState; flow: RequestFlow }) {
  const { draft, free } = state;
  const earliest = flow.earliest();
  const renewed = flow.renew?.plan;
  const max = free.kind === "ready" ? maxPerWeek(free.zones) : PER_WEEK.length;
  const crowded = free.kind === "ready" && draft.perWeek > max;
  const dated = draft.startDate >= earliest;
  return (
    <div className="grid gap-6">
      {renewed && (
        <p className="text-sm">
          Học tiếp <span className="font-semibold text-heading">{names.subject(renewed.subjectCode)} · {names.level(renewed.levelCode)}</span>, {MODE_LABEL[renewed.mode]}, với gia sư {tutor.fullName}.
          {renewed.endDate && <> Kỳ hiện tại kết thúc ngày {fmtDate(renewed.endDate)}, kỳ mới bắt đầu sau đó.</>}
        </p>
      )}
      {renewed && draft.mode === "OFFLINE" && <PlaceField tutorId={tutor.accountId} place={draft.place} before={flow.renew?.place} missing={state.warned} choose={flow.choose} />}
      <div className="grid gap-2">
        <Options legend="Số buổi mỗi tuần" name="request-per-week" className="grid-cols-4 sm:grid-cols-7" value={draft.perWeek} onChange={(perWeek) => flow.choose({ perWeek })}
          options={PER_WEEK.map((n) => ({ value: n, label: `${n} buổi`, disabled: n > max }))} />
        <div role="status" className="text-sm text-muted-foreground">
          {free.kind === "loading" && "Đang kiểm tra lịch trống của gia sư…"}
          {free.kind === "ready" && !crowded && (max < PER_WEEK.length ? `Mỗi ngày học một buổi. Gia sư còn trống ${max} ngày mỗi tuần trong khoảng thời gian này.` : "Mỗi ngày học một buổi.")}
          {crowded && !state.warned && <span className="font-medium text-warning">{problem(2, state, earliest)}</span>}
          {free.kind === "failed" && (
            <span className="flex flex-wrap items-center gap-2">Chưa kiểm tra được lịch trống của gia sư. <Button size="sm" variant="outline" onClick={() => void flow.reload()}>Thử lại</Button></span>
          )}
        </div>
      </div>
      <div className="grid gap-6 sm:grid-cols-2">
        <div>
          <DatePicker id="request-start" label="Ngày bắt đầu" value={draft.startDate} min={earliest} invalid={!dated} onChange={(startDate) => flow.choose({ startDate })} />
          <p className={dated ? "mt-1.5 text-sm text-muted-foreground" : "mt-1.5 text-sm font-medium text-destructive"}>
            {dated ? `${DAY_LABEL[weekday(draft.startDate)]}. Sớm nhất là ${fmtDate(earliest)}.` : `Ngày bắt đầu phải từ ${fmtDate(earliest)} trở đi.`}
          </p>
        </div>
        <Options legend="Học trong" name="request-weeks" className="grid-cols-3" value={draft.weeks} onChange={(weeks) => flow.choose({ weeks })}
          options={WEEKS.map((n) => ({ value: n, label: `${n} tuần` }))} />
      </div>
      <Lost state={state} flow={flow} />
      <section aria-label="Tóm tắt kế hoạch" className="rounded-xl bg-muted p-4 text-sm">
        <p className="font-semibold text-heading">{draft.perWeek} buổi mỗi tuần, dự kiến {draft.perWeek * draft.weeks} buổi</p>
        {dated && <p className="mt-1">Từ {fmtDate(draft.startDate)} đến {fmtDate(endOf(draft))}. Mỗi buổi {SESSION / 60} tiếng.</p>}
        <FeeEstimate tuition={tuition} draft={draft} className="mt-3 border-t pt-3" />
      </section>
    </div>
  );
}
