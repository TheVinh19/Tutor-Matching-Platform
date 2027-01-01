"use client";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useState } from "react";
import { Modal } from "@/components/modal";
import { DatePicker } from "@/components/date-picker";
import { Empty, ErrorBox, Loading, NativeSelect, useAction } from "@/components/common";
import { Button, buttonVariants } from "@/components/ui/button";
import { Textarea } from "@/components/ui/textarea";
import { MODE_LABEL, TRIAL_BARRED } from "@/config/labels";
import { PlaceField } from "@/features/booking/request/place-field";
import { modesOf } from "@/features/booking/request/request-flow";
import type { Names } from "@/features/booking/request/step-subject";
import { authLink } from "@/features/identity/auth-flow";
import type { Place } from "@/features/places/place";
import { useLoad } from "@/hooks/use-load";
import { api, fmtClock } from "@/lib/api";
import { addDays, dayOf, dayText, isoToday } from "@/lib/week";
import type { PublicTutor, Trial, TrialOffer as Offer } from "@/types/api";

/** On the tutor's profile, only when that tutor takes trials. role: null for a guest. Failing leaves it out: booking does not need it. */
export function TrialOffer({ tutor, names, role }: { tutor: PublicTutor; names: Names; role: string | null }) {
  const { data } = useLoad<Offer>(`/v1/bookings/trials/tutors/${tutor.accountId}`);
  const [open, setOpen] = useState(false);
  if (!data?.open || role !== null && role !== "LEARNER") return null;
  if (data.barredBy) return <p className="text-center text-xs text-muted-foreground">{TRIAL_BARRED[data.barredBy]}</p>;
  const label = `Học thử miễn phí ${data.minutes} phút`;
  if (!role) return <Link href={authLink("/login", { next: `/tutors/${tutor.accountId}` })} className={buttonVariants({ variant: "outline", size: "lg" })}>{label}</Link>;
  return (
    <>
      <Button size="lg" variant="outline" onClick={() => setOpen(true)}>{label}</Button>
      <Modal title={`Học thử với ${tutor.fullName}`} open={open} onClose={() => setOpen(false)} full><TrialForm tutor={tutor} names={names} /></Modal>
    </>
  );
}

function TrialForm({ tutor, names }: { tutor: PublicTutor; names: Names }) {
  const router = useRouter();
  const modes = modesOf(tutor);
  const [subject, setSubject] = useState(0);
  const [mode, setMode] = useState(modes[0]);
  const [from, setFrom] = useState(addDays(isoToday(), 1));
  const [startAt, setStartAt] = useState<string | null>(null);
  const [place, setPlace] = useState<Place | null>(null);
  const [note, setNote] = useState("");
  const [tried, setTried] = useState(false);
  const free = useLoad<string[]>(`/v1/bookings/trials/tutors/${tutor.accountId}/free?mode=${mode}&fromDate=${from}`);
  const { pending, error, run } = useAction();
  const choosePlace = useCallback((d: { place?: Place | null }) => { if (d.place !== undefined) setPlace(d.place); }, []);
  const days = [...new Set(free.data?.map(dayOf))];
  const chosen = startAt && free.data?.includes(startAt) ? startAt : null;
  const missing = !chosen ? "Chọn một giờ học thử." : mode === "OFFLINE" && !place ? "Chọn địa điểm học." : null;
  return (
    <form className="grid grid-cols-[minmax(0,1fr)] gap-4 text-sm" onSubmit={(e) => {
      e.preventDefault();
      setTried(true);
      if (missing) return;
      const { subjectCode, levelCode } = tutor.subjects[subject];
      void run(async () => {
        const made = await api<Trial>("/v1/bookings/trials", { method: "POST", body: { tutorId: tutor.accountId, subjectCode, levelCode, mode, startAt: chosen, note: note.trim() || null, place: mode === "OFFLINE" ? place : null } });
        router.push(`/learner/trials/${made.id}`);
      });
    }}>
      <p>Một buổi 60 phút, không mất tiền. Gia sư nhận thì giờ học mới được giữ. Mỗi gia sư chỉ học thử một lần, tối đa 3 buổi trong 30 ngày.</p>
      <label className="grid gap-1.5 font-medium">Môn và cấp học
        <NativeSelect value={subject} onChange={(e) => setSubject(Number(e.target.value))}>
          {tutor.subjects.map((s, i) => <option key={s.subjectCode + s.levelCode} value={i}>{names.subject(s.subjectCode)} {names.level(s.levelCode)}</option>)}
        </NativeSelect>
      </label>
      {modes.length > 1 && (
        <div className="flex flex-wrap gap-2" role="group" aria-label="Hình thức học">
          {modes.map((m) => <Button key={m} size="sm" variant={m === mode ? "default" : "outline"} aria-pressed={m === mode} onClick={() => { setMode(m); setStartAt(null); }}>{MODE_LABEL[m]}</Button>)}
        </div>
      )}
      {mode === "OFFLINE" && <PlaceField tutorId={tutor.accountId} place={place} missing={tried} choose={choosePlace} privacy="Gia sư chỉ thấy phường và khoảng cách. Địa chỉ đầy đủ hiện với gia sư sau khi họ nhận buổi học thử." />}
      <div className="grid gap-3">
        <DatePicker id="trial-from" label="Xem giờ trống từ ngày" value={from} min={addDays(isoToday(), 1)} onChange={(d) => { setFrom(d); setStartAt(null); }} />
        <ErrorBox error={free.error} onRetry={() => void free.reload()} />
        {free.loading ? <Loading className="h-24" /> : free.data && !days.length && <Empty>Không có giờ trống trong 7 ngày từ ngày này.</Empty>}
        {!free.loading && days.map((day) => (
          <div key={day} className="grid gap-1.5" role="group" aria-label={dayText(`${day}T05:00:00Z`)}>
            <span className="font-medium">{dayText(`${day}T05:00:00Z`)}</span>
            <div className="flex flex-wrap gap-1.5">
              {free.data!.filter((t) => dayOf(t) === day).map((t) => (
                <Button key={t} size="sm" variant={t === chosen ? "default" : "outline"} aria-pressed={t === chosen} className="tabular-nums" onClick={() => setStartAt(t)}>{fmtClock(t)}</Button>
              ))}
            </div>
          </div>
        ))}
      </div>
      <label className="grid gap-1.5 font-medium">Lời nhắn (tùy chọn)
        <Textarea maxLength={1000} placeholder="VD: con yếu hình học, muốn xem cách cô giảng" value={note} onChange={(e) => setNote(e.target.value)} />
      </label>
      {tried && missing && <p role="alert" className="text-destructive">{missing}</p>}
      <ErrorBox error={error} />
      <Button type="submit" size="lg" disabled={pending}>{pending ? "Đang gửi…" : "Gửi yêu cầu học thử"}</Button>
    </form>
  );
}
