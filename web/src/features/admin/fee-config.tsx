"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Empty, ErrorBox, Field, PageTitle, Skeleton, useAction } from "@/components/common";
import { ConfirmModal } from "@/components/confirm-modal";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime, fmtMoney } from "@/lib/api";
import type { FeeConfig } from "@/types/api";

const EXAMPLE = 200_000;

/** /admin/fee: the share Lumi keeps of every session (TASK 6.9.2). It is copied into an invoice when that is made, so old ones keep theirs. */
export function FeeConfigView() {
  const { data, error, reload } = useLoad<FeeConfig>("/v1/payments/admin/fee");
  const [value, setValue] = useState<string | null>(null);
  const [asking, setAsking] = useState(false);
  const { pending, error: saveError, run } = useAction();
  const text = value ?? (data ? String(data.percent) : "");
  const percent = /^\d{1,3}$/.test(text) && Number(text) <= 100 ? Number(text) : null;
  const tutor = percent === null ? null : Math.round((EXAMPLE * (100 - percent)) / 100);
  return (
    <>
      <PageTitle title="Phí hệ thống" description="Phần trăm Lumi thu trên mỗi buổi học. Chỉ áp dụng cho hóa đơn tạo sau khi lưu; hóa đơn cũ giữ tỷ lệ lúc tạo." />
      <ErrorBox error={error} onRetry={reload} />
      {!data && !error && <><span role="status" className="sr-only">Đang tải…</span><Skeleton className="h-40 rounded-xl" /></>}
      {data && (
        <div className="grid gap-6 lg:grid-cols-2">
          <Card>
            <CardHeader><CardTitle>Tỷ lệ phí</CardTitle></CardHeader>
            <CardContent>
              <form className="grid gap-3 text-sm" onSubmit={(e) => {
                e.preventDefault();
                setAsking(true);
              }}>
                <Field label="Phí Lumi (%)" hint="Số nguyên từ 0 đến 100">
                  <Input required inputMode="numeric" className="w-32" value={text} aria-invalid={percent === null} onChange={(e) => setValue(e.target.value.trim())} />
                </Field>
                {percent !== null && (
                  <p>Gia sư nhận <b>{100 - percent}%</b>. Ví dụ buổi {fmtMoney(EXAMPLE)}: gia sư {fmtMoney(tutor)}, Lumi {fmtMoney(EXAMPLE - tutor!)}.</p>
                )}
                <Button type="submit" className="w-fit" disabled={percent === null || percent === data.percent}>Lưu tỷ lệ phí</Button>
              </form>
              <ConfirmModal title="Đổi tỷ lệ phí" action="Lưu tỷ lệ phí" open={asking} pending={pending} error={saveError} onClose={() => setAsking(false)}
                onConfirm={() => void run(async () => { await api("/v1/payments/admin/fee", { method: "PUT", body: { percent } }); setAsking(false); await reload(); setValue(null); })}>
                <p>Phí Lumi đổi từ <b>{data.percent}%</b> thành <b>{percent}%</b>. Với buổi {fmtMoney(EXAMPLE)}, gia sư nhận {fmtMoney((EXAMPLE * (100 - data.percent)) / 100)} thành {fmtMoney(tutor)}.</p>
                <p>Áp dụng cho mọi hóa đơn tạo sau khi lưu, của tất cả gia sư. Hóa đơn đã tạo giữ tỷ lệ cũ.</p>
              </ConfirmModal>
            </CardContent>
          </Card>
          <Card>
            <CardHeader><CardTitle>Lịch sử thay đổi</CardTitle></CardHeader>
            <CardContent>
              {data.history.length === 0 ? <Empty>Chưa đổi lần nào.</Empty> : (
                <ul className="grid gap-2 text-sm">
                  {data.history.map((h) => (
                    <li key={h.changedAt} className="border-t pt-2 first:border-t-0 first:pt-0">
                      <b>{h.oldPercent === null ? `${h.percent}%` : `${h.oldPercent}% thành ${h.percent}%`}</b>
                      <span className="block text-xs text-muted-foreground">{fmtDateTime(h.changedAt)} · {h.changedBy ? <>quản trị viên <span className="font-mono">{h.changedBy}</span></> : "mặc định của hệ thống"}</span>
                    </li>
                  ))}
                </ul>
              )}
            </CardContent>
          </Card>
        </div>
      )}
    </>
  );
}
