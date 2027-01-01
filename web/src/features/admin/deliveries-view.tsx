"use client";
import { Empty, ErrorBox, PageTitle, ReasonAction, Skeleton, StatusBadge, TabBar, useAction } from "@/components/common";
import { Button } from "@/components/ui/button";
import { DELIVERY_ERROR, DELIVERY_STATUS } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { useUrlState } from "@/hooks/use-url-state";
import { api, fmtDateTime } from "@/lib/api";
import type { AdminAccount, Deliveries, DeliveryStatus } from "@/types/api";

const PAGE = 50; // of notification-service

/** /admin/notifications: emails that wait, that Lumi gave up on, and that the mail server took. A web notice needs no sending. */
export function DeliveriesView() {
  const [status, setStatus] = useUrlState<DeliveryStatus>("trang-thai", "FAILED", (v) => Object.hasOwn(DELIVERY_STATUS, v));
  const [pageText, setPageText] = useUrlState<string>("trang", "1", (v) => /^[1-9]\d{0,3}$/.test(v));
  const page = Number(pageText) - 1;
  const setPage = (n: number) => setPageText(String(n + 1));
  const { data, error, loading, reload } = useLoad<Deliveries>(`/v1/notifications/admin/deliveries?status=${status}&page=${page}`);
  const accounts = useLoad<AdminAccount[]>("/v1/identity/admin/accounts");
  const act = useAction();
  const who = (id: string) => {
    const a = accounts.data?.find((x) => x.id === id);
    return a ? a.username ?? a.email : null;
  };
  const show = (next: DeliveryStatus) => { setStatus(next); setPage(0); };
  return (
    <>
      <PageTitle title="Gửi thông báo" description="Email của các thông báo có hạn, liên quan lịch học hoặc tiền. Hạn 24 giờ và 72 giờ chỉ bắt đầu khi email đã gửi được." />
      {!!data?.retrying && <p role="status" className="mb-4 rounded-lg border border-warning/40 bg-warning/10 px-4 py-3 text-sm">{data.retrying} email gửi lỗi đang được thử lại. Kiểm tra máy chủ thư nếu số này tăng.</p>}
      <TabBar value={status} onChange={show} tabs={[["FAILED", data ? `Gửi lỗi (${data.failed})` : "Gửi lỗi"], ["PENDING", data ? `Đang chờ (${data.pending})` : "Đang chờ"], ["SENT", "Đã gửi"]]} />
      <div className="grid gap-3" aria-busy={loading}>
        <ErrorBox error={error} onRetry={reload} />
        <ErrorBox error={act.error} />
        {!data && !error && <><span role="status" className="sr-only">Đang tải…</span><Skeleton className="h-32 rounded-xl" /></>}
        {data?.items.length === 0 && <Empty>{status === "FAILED" ? "Không có email nào gửi lỗi." : status === "PENDING" ? "Không có email nào đang chờ." : "Chưa gửi email nào."}</Empty>}
        {!!data?.items.length && (
          <ul className="divide-y overflow-hidden rounded-xl border bg-card">
            {data.items.map((d) => (
              <li key={d.noticeId} className="flex flex-wrap items-start justify-between gap-3 px-4 py-3 text-sm">
                <div className="grid min-w-0 flex-1 basis-72 gap-1">
                  <p className="flex flex-wrap items-center gap-2 font-medium break-words">{d.title} <StatusBadge value={DELIVERY_STATUS[d.status]} /></p>
                  <p className="text-muted-foreground">
                    Gửi tới {who(d.recipientId) ?? <span className="font-mono break-all">{d.recipientId}</span>} · tạo lúc {fmtDateTime(d.createdAt)}
                  </p>
                  {d.error && <p className="text-destructive">{DELIVERY_ERROR[d.error] ?? d.error} {d.returnReason && `: ${d.returnReason}`} · đã thử {d.attempts} lần</p>}
                  {d.sentAt && <p className="text-muted-foreground">Máy chủ thư nhận lúc {fmtDateTime(d.sentAt)}, lần thử thứ {d.attempts}</p>}
                </div>
                {d.status === "SENT" && (
                  <ReasonAction label="Email bị trả lại" placeholder="Nội dung thư báo lỗi, VD: hộp thư không tồn tại" onSubmit={async (reason) => {
                    await api(`/v1/notifications/admin/deliveries/${d.noticeId}/returned`, { method: "POST", body: { reason } });
                    await reload();
                  }} />
                )}
                {d.status !== "SENT" && (
                  <Button size="sm" variant="outline" disabled={act.pending} aria-label={`Gửi lại: ${d.title}`} onClick={() => void act.run(async () => {
                    await api(`/v1/notifications/admin/deliveries/${d.noticeId}/retry`, { method: "POST" });
                    await reload();
                  })}>Gửi lại</Button>
                )}
              </li>
            ))}
          </ul>
        )}
        {(page > 0 || data?.items.length === PAGE) && (
          <div className="flex justify-center gap-2">
            <Button size="sm" variant="outline" disabled={page === 0 || loading} onClick={() => setPage(page - 1)}>Mới hơn</Button>
            <Button size="sm" variant="outline" disabled={data?.items.length !== PAGE || loading} onClick={() => setPage(page + 1)}>Cũ hơn</Button>
          </div>
        )}
      </div>
    </>
  );
}
