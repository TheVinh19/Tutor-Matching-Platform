"use client";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { ErrorBox, PageTitle } from "@/components/common";
import { TICKET_CATEGORY } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import type { CategoryStats } from "@/types/api";

/** /support: ticket response times (P18). */
export function SupportHome() {
  const { data: tickets, error } = useLoad<CategoryStats[]>("/v1/care/support/tickets/stats");
  return (
    <>
      <PageTitle title="Tổng quan CSKH" description="CSKH hỗ trợ người tìm đến; hệ thống tự nhắc lịch học, gia hạn và thanh toán." />
      <ErrorBox error={error} />
      <div className="grid gap-4">
        <Card className="self-start">
          <CardHeader><CardTitle>Phản hồi phiếu theo nhóm</CardTitle></CardHeader>
          <CardContent className="grid gap-3 text-sm">
            {tickets?.length === 0 && <p className="text-muted-foreground">Chưa có phiếu.</p>}
            {!!tickets?.length && (
              <table className="w-full text-left">
                <thead className="text-xs text-muted-foreground"><tr><th className="font-normal">Nhóm</th><th className="font-normal">Phiếu</th><th className="font-normal">Đã giải quyết</th><th className="font-normal">Phản hồi đầu (giờ)</th><th className="font-normal">Giải quyết (giờ)</th></tr></thead>
                <tbody className="tabular-nums">
                  {tickets.map((c) => (
                    <tr key={c.category} className="border-t">
                      <td className="py-1">{TICKET_CATEGORY[c.category]}</td><td>{c.tickets}</td><td>{c.resolved}</td>
                      <td>{c.avgFirstResponseHours == null ? "—" : c.avgFirstResponseHours.toFixed(1)}</td>
                      <td>{c.avgResolveHours == null ? "—" : c.avgResolveHours.toFixed(1)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </CardContent>
        </Card>
      </div>
    </>
  );
}
