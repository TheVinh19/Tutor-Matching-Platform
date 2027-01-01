"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { ErrorBox, useAction } from "@/components/common";
import { addDays, block, clashes, countSessions, GAP, inside, isoToday, norm, SESSION, TimeGrid, toMin, type Block } from "@/components/time-grid";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDate } from "@/lib/api";
import type { PlanDetail, WeekWindow } from "@/types/api";
import { TravelNote, useTravel } from "./travel";

/**
 * Tutor ticks the weekly cells to teach. Grid-flow plans: exactly sessionsPerWeek of the learner's cells, period fixed by the learner.
 * Older free-text plans: any cells inside the tutor's availability, tutor picks the start date (4 weeks).
 */
export function ProposeForm({ detail, onDone }: { detail: PlanDetail; onDone: () => void }) {
  const { plan, preferredSlots } = detail;
  const need = plan.sessionsPerWeek;
  const [startDate, setStartDate] = useState(plan.startDate ?? addDays(isoToday(), 1));
  const weeks = plan.weeks ?? 4;
  const { data } = useLoad<WeekWindow[]>(startDate ? `/v1/bookings/availability/tutors/${plan.tutorId}/free?fromDate=${startDate}&weeks=${weeks}&mode=${plan.mode}` : null);
  const [picked, setPicked] = useState<Block[]>([]);
  const [meetLink, setMeetLink] = useState("");
  const { pending, error, run } = useAction();

  const free = data?.map(norm) ?? [];
  // Options: the learner's sessions still inside free time; older plans without them: any 2h inside free time.
  const options = need !== null ? preferredSlots.map(norm).filter((p) => free.some((z) => inside(z, p))) : free;
  // Grid plans: the learner's sessions are the plan, the tutor does not pick.
  const valid = need !== null ? options : picked.filter((p) => options.some((o) => inside(o, p)));
  const place = (day: number, minute: number) => {
    if (need !== null) return null;
    const zone = options.find((o) => o.dayOfWeek === day && toMin(o.startTime) <= minute && minute < toMin(o.endTime));
    if (!zone) return null;
    const start = Math.max(toMin(zone.startTime), Math.min(minute, toMin(zone.endTime) - SESSION));
    const b = block(day, start, start + SESSION);
    // Two sessions of the tutor on one day need the 60-minute gap.
    return valid.some((p) => clashes(p, b, GAP)) ? null : b;
  };
  const ready = need !== null ? valid.length === need : valid.length > 0;
  const travel = useTravel(ready ? `/v1/bookings/plans/${plan.id}/travel` : null,
    JSON.stringify(need !== null ? {} : { startDate, slots: valid.map((p) => ({ dayOfWeek: p.dayOfWeek, startTime: p.startTime })) }));
  const from = startDate > isoToday() ? startDate : isoToday();
  const shortest = addDays(from, 27); // answered late: the server keeps the end date, but never under 28 days
  const endDate = need !== null && plan.endDate ? (plan.endDate > shortest ? plan.endDate : shortest) : addDays(startDate, weeks * 7 - 1);

  return (
    <Card className="border-primary/40">
      <CardHeader><CardTitle>Chốt lịch học</CardTitle></CardHeader>
      <CardContent>
        <form className="grid gap-3" onSubmit={(e) => {
          e.preventDefault();
          void run(async () => {
            await api(`/v1/bookings/plans/${plan.id}/propose`, {
              method: "POST",
              body: { startDate: need !== null ? null : startDate, slots: valid.map((p) => ({ dayOfWeek: p.dayOfWeek, startTime: p.startTime })), meetLink: meetLink || null },
            });
            onDone();
          });
        }}>
          {need !== null ? (
            <p className="text-sm">Học sinh muốn <span className="font-semibold">{need} buổi/tuần</span>, {weeks} tuần, vào các buổi dưới đây. Gửi kế hoạch để nhận, hoặc từ chối kèm lý do.</p>
          ) : (
            <div className="grid gap-1.5">
              <Label htmlFor="p-start">Ngày bắt đầu (4 tuần)</Label>
              <Input id="p-start" type="date" required min={addDays(isoToday(), 1)} value={startDate} onChange={(e) => setStartDate(e.target.value)} />
            </div>
          )}
          {need !== null && options.length < need && <p className="text-sm text-destructive">Có buổi học sinh chọn đã kín. Hãy từ chối kèm lý do để học sinh chọn lại.</p>}
          <TimeGrid label="Buổi dạy hằng tuần" zones={options} blocks={valid} place={place}
            onPlace={(b) => setPicked([...valid, b])}
            onBlockClick={(b) => { if (need === null) setPicked(valid.filter((p) => p !== b)); }} blockHint={need === null ? "bấm để bỏ" : undefined} />
          <p className={ready ? "text-xs text-muted-foreground" : "text-xs font-medium text-primary"}>
            Đã chọn {valid.length}{need !== null ? `/${need}` : ""} buổi · ≈ {countSessions(valid, from, endDate)} buổi, {fmtDate(from)} → {fmtDate(endDate)}
          </p>
          {plan.mode === "ONLINE" && (
            <div className="grid gap-1.5">
              <Label htmlFor="p-link">Link học online (tùy chọn)</Label>
              <Input id="p-link" type="url" pattern="https://.*" placeholder="https://meet.google.com/..." value={meetLink} onChange={(e) => setMeetLink(e.target.value)} />
            </div>
          )}
          <TravelNote legs={travel} />
          <ErrorBox error={error} />
          <Button type="submit" disabled={!ready || pending}>{pending ? "Đang gửi…" : "Gửi kế hoạch cho học sinh"}</Button>
          <p className="text-xs text-muted-foreground">Các buổi được giữ tối đa 24 giờ chờ học sinh xác nhận.</p>
        </form>
      </CardContent>
    </Card>
  );
}
