"use client";
import { useState } from "react";
import { CalendarClock, FastForward, Play, RotateCcw } from "lucide-react";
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
  const [unsent, setUnsent] = useState(0);
  const act = useAction();
  const current = clock ?? data;

  const apply = (c: DemoClock) => {
    setClock(c);
    setAppShift(c.shiftSeconds * 1000);
  };
  const jump = (body: { advanceMinutes?: number; to?: string }) => act.run(async () => {
    const r = await api<DemoJump>("/v1/identity/admin/demo/clock", { method: "POST", body });
    setSteps(r.steps);
    setUnsent(r.emailsWaiting);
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
      <PageTitle title="Đồng hồ demo" description="Tua thời gian của toàn hệ thống để xem các luồng theo giờ: tự nghiệm thu sau 24 giờ, hết hạn giữ lịch, nhắc lịch, đối soát và chi trả." />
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
              {steps !== null && unsent > 0 && <p role="status" className="text-warning">{unsent} email chưa gửi được. Hạn 24 giờ và 72 giờ của các thông báo đó chưa bắt đầu.</p>}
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
              <p className="text-xs text-muted-foreground">Chỉ tua tới: quay lùi sẽ để lại dữ liệu mang giờ tương lai. Muốn về giờ thật, dùng “Đặt lại demo” bên dưới.</p>
            </CardContent>
          </Card>
          <ResetCard onDone={(c) => { setSteps(null); apply(c); }} />
        </div>
      )}
    </>
  );
}

/** Back to the demo seed and real time, after a confirmation that says what is deleted. */
function ResetCard({ onDone }: { onDone: (c: DemoClock) => void }) {
  const [confirming, setConfirming] = useState(false);
  const [done, setDone] = useState(false);
  const act = useAction();
  return (
    <Card className="lg:col-span-2">
      <CardHeader className="border-b"><CardTitle className="flex items-center gap-2"><RotateCcw className="size-4 text-destructive" aria-hidden />Đặt lại demo</CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <p>Đưa hệ thống về dữ liệu demo ban đầu và về giờ thật.</p>
        {!confirming ? (
          <div className="flex flex-wrap items-center gap-3">
            <Button variant="destructive" onClick={() => { setDone(false); setConfirming(true); }}><RotateCcw aria-hidden />Đặt lại demo</Button>
            {done && <p role="status" className="text-success">Đã đặt lại: dữ liệu demo ban đầu, giờ thật.</p>}
          </div>
        ) : (
          <div role="alertdialog" aria-labelledby="reset-title" className="grid gap-3 rounded-xl border border-destructive/30 bg-destructive/5 p-4">
            <p id="reset-title" className="font-semibold text-heading">Xóa vĩnh viễn, không hoàn tác được:</p>
            <ul className="list-disc space-y-1 pl-5">
              <li>Mọi tài khoản ngoài các tài khoản demo, kèm hồ sơ và lịch rảnh của họ.</li>
              <li>Mọi kế hoạch, buổi học, vụ việc, nhận xét, đổi ca phát sinh (giữ kế hoạch mẫu).</li>
              <li>Bài kiểm tra, câu hỏi, yêu cầu hỗ trợ, thông báo phát sinh.</li>
              <li>Mọi hóa đơn, giao dịch, hoàn tiền, đợt chi, đối soát, tài khoản nhận tiền của gia sư và sổ của đối tác giả lập. Phí Lumi về 15%.</li>
            </ul>
            <p>Giữ lại: tài khoản demo, hồ sơ và lịch rảnh mẫu, FAQ mẫu. Ai đang đăng nhập bằng tài khoản bị xóa sẽ bị đăng xuất.</p>
            <ErrorBox error={act.error} />
            <div className="flex flex-wrap gap-2">
              <Button variant="destructive" disabled={act.pending} onClick={() => void act.run(async () => {
                onDone(await api<DemoClock>("/v1/identity/admin/demo/clock/reset", { method: "POST" }));
                setConfirming(false);
                setDone(true);
              })}>{act.pending ? "Đang đặt lại…" : "Xóa và về giờ thật"}</Button>
              <Button variant="outline" disabled={act.pending} onClick={() => setConfirming(false)}>Hủy</Button>
            </div>
          </div>
        )}
      </CardContent>
    </Card>
  );
}
