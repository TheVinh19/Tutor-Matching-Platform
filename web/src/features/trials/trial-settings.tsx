"use client";
import { ErrorBox, useAction } from "@/components/common";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";

const PATH = "/v1/bookings/trials/settings";

/** The tutor says whether learners may ask for a free hour. Saved at once. */
export function TrialSettings() {
  const { data, error, reload } = useLoad<{ open: boolean }>(PATH);
  const save = useAction();
  return (
    <Card>
      <CardHeader><CardTitle><h2>Học thử miễn phí</h2></CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <ErrorBox error={error} onRetry={() => void reload()} />
        {data && (
          <label className="flex min-h-9 w-fit items-center gap-2 font-medium">
            <input type="checkbox" role="switch" className="size-4 accent-primary" checked={data.open} disabled={save.pending}
              onChange={(e) => { const open = e.target.checked; void save.run(async () => { await api(PATH, { method: "PUT", body: { open } }); await reload(); }); }} />
            Nhận yêu cầu học thử 60 phút
          </label>
        )}
        <ErrorBox error={save.error} />
        <p className="text-muted-foreground">Học sinh chọn một giờ trong lịch rảnh của bạn. Bạn nhận từng yêu cầu thì giờ đó mới được giữ. Buổi học thử không có tiền, không tính EXP và không có nhận xét công khai.</p>
      </CardContent>
    </Card>
  );
}
