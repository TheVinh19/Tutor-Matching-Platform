"use client";
import { useState } from "react";
import { CalendarClock, FastForward, Play } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { ErrorBox, PageTitle, Skeleton, useAction } from "@/components/common";
import { fmtShift, nextMonthly } from "@/lib/demo-time";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import { setAppShift } from "@/lib/app-time";
import type { DemoClock, DemoJump } from "@/types/api";

const STEPS = [
  { label: "+15 phút", minutes: 15 },
  { label: "+1 giờ", minutes: 60 },
  { label: "+2 giờ", minutes: 120 },
  { label: "+24 giờ", minutes: 1440 },
];

/** /admin/demo: moves the demo time forward for the whole system (profile demo only). */
export function DemoClockPage() {
  const { data, error, reload } = useLoad<DemoClock>("/v1/identity/admin/demo/clock");
  const [clock, setClock] = useState<DemoClock | null>(null);
  const [steps, setSteps] = useState<number | null>(null);
  const act = useAction();
  const current = clock ?? data;

  const apply = (c: DemoClock) => {
    setClock(c);
    setAppShift(c.shiftSeconds * 1000);
  };
  const jump = (body: { advanceMinutes?: number; to?: string }) => act.run(async () => {
    const r = await api<DemoJump>("/v1/identity/admin/demo/clock", { method: "POST", body });
    setSteps(r.steps);
    apply(await api<DemoClock>("/v1/identity/admin/demo/clock"));
  });

  if (error?.status === 404) {
    return (
      <>
        <PageTitle title="Đồng hồ demo" />
        <Card><CardContent className="text-sm text-muted-foreground">Đồng hồ demo chỉ bật khi chạy với profile <code>demo</code> (<code>SPRING_PROFILES_ACTIVE=demo</code>).</CardContent></Card>
      </>
    );
  }
  return (
    <>
      <PageTitle title="Đồng hồ demo" description="Tua thời gian của toàn hệ thống để xem các luồng theo giờ: tự nghiệm thu sau 24 giờ, hết hạn giữ lịch, chăm sóc 06:00 hằng ngày." />
      <ErrorBox error={error} onRetry={() => void reload()} />
      {!current && !error && <div role="status"><span className="sr-only">Đang tải</span><Skeleton className="h-60 w-full" /></div>}
      {current && (
        <div className="grid items-start gap-4 lg:grid-cols-2">
          <Card>
            <CardHeader className="border-b"><CardTitle className="flex items-center gap-2"><CalendarClock className="size-4 text-primary" aria-hidden />Giờ hệ thống</CardTitle></CardHeader>
            <CardContent className="grid gap-2 text-sm">
              <p className="text-2xl font-semibold text-heading">{fmtDateTime(current.now)}</p>
              <p>{current.shiftSeconds > 0 ? <>Đi trước giờ thật <strong>{fmtShift(current.shiftSeconds)}</strong>.</> : "Đang theo giờ thật."}</p>
              <p className="text-muted-foreground">Mốc kế tiếp: {current.nextDue ? fmtDateTime(current.nextDue) : "không có hạn nào đang chờ"}</p>
              {steps !== null && <p role="status" className="text-success">Đã tua xong, dừng qua {steps} mốc.</p>}
            </CardContent>
          </Card>
          <Card>
            <CardHeader className="border-b"><CardTitle className="flex items-center gap-2"><FastForward className="size-4 text-primary" aria-hidden />Tua tới</CardTitle></CardHeader>
            <CardContent className="grid gap-3 text-sm">
              <div className="flex flex-wrap gap-2">
                {STEPS.map((s) => (
                  <Button key={s.minutes} variant="outline" disabled={act.pending} onClick={() => void jump({ advanceMinutes: s.minutes })}>{s.label}</Button>
                ))}
              </div>
              <div className="flex flex-wrap gap-2">
                <Button variant="outline" disabled={act.pending} onClick={() => void jump({ to: new Date(nextMonthly(current.now, 8, 23, 59)).toISOString() })}>Tới 23:59 ngày 8</Button>
                <Button variant="outline" disabled={act.pending} onClick={() => void jump({ to: new Date(nextMonthly(current.now, 10, 0, 0)).toISOString() })}>Tới 00:00 ngày 10</Button>
                <Button disabled={act.pending} onClick={() => void act.run(async () => {
                  setSteps(null);
                  apply(await api<DemoClock>("/v1/identity/admin/demo/clock/run-jobs", { method: "POST" }));
                })}><Play aria-hidden />Chạy job ngay</Button>
              </div>
              {act.pending && <p role="status" className="text-muted-foreground">Đang tua, hệ thống dừng ở từng mốc để chạy job đúng thứ tự…</p>}
              <ErrorBox error={act.error} />
              <p className="text-xs text-muted-foreground">Chỉ tua tới. Muốn về giờ thật: chạy <code>infra/postgres/clean-non-demo.ps1</code> (xóa dữ liệu mới, giữ dữ liệu demo).</p>
            </CardContent>
          </Card>
        </div>
      )}
    </>
  );
}
