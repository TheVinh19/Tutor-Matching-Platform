"use client";
import Link from "next/link";
import { AlarmClock, CircleCheck, Inbox, MessageSquareReply, Scale } from "lucide-react";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { ErrorBox, PageTitle, StatCard, useAction } from "@/components/common";
import { useDuty } from "@/features/care/duty";
import { TicketLineView } from "@/features/care/ticket-line";
import { useLoad } from "@/hooks/use-load";
import type { TicketLine } from "@/types/api";

/** /support: what waits, for everybody and for me. */
export function SupportHome() {
  const { counts, cases, setAccepting } = useDuty();
  const act = useAction();
  const queue = useLoad<TicketLine[]>("/v1/care/support/tickets?view=QUEUE");
  const mine = useLoad<TicketLine[]>("/v1/care/support/tickets?view=MINE");
  return (
    <>
      <PageTitle title="Tổng quan" description="Yêu cầu đang chờ và việc bạn phụ trách.">
        <label className="flex min-h-9 items-center gap-2 text-sm font-medium">
          <input type="checkbox" role="switch" className="size-4 accent-primary" checked={counts?.accepting ?? false} disabled={!counts || act.pending}
            onChange={(e) => { const next = e.target.checked; void act.run(() => setAccepting(next)); }} />
          Sẵn sàng nhận yêu cầu
        </label>
      </PageTitle>
      <div className="grid gap-4">
        <ErrorBox error={act.error} />
        <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-5">
          <StatCard label="Chờ tiếp nhận" value={counts?.queue ?? "—"} icon={Inbox} tone={1} href="/support/tickets?view=QUEUE" />
          <StatCard label="Của tôi cần trả lời" value={counts?.mine ?? "—"} icon={MessageSquareReply} tone={2} href="/support/tickets?view=MINE" />
          <StatCard label="Quá hạn" value={counts?.overdue ?? "—"} icon={AlarmClock} tone={3} href="/support/tickets?view=OVERDUE" />
          <StatCard label="Đã giải quyết hôm nay" value={counts?.resolvedToday ?? "—"} icon={CircleCheck} tone={4} />
          {cases !== null && <StatCard label="Vụ việc chờ tiếp nhận" value={cases} icon={Scale} tone={1} href="/support/cases" />}
        </div>
        <div className="grid gap-4 lg:grid-cols-2">
          <Work title="Đang chờ và có mặt" empty="Không có ai đang trực tuyến chờ." list={{ ...queue, data: queue.data?.filter((t) => t.authorOnline) ?? null }} />
          <Work title="Việc của tôi" empty="Bạn chưa phụ trách yêu cầu nào." list={mine} />
        </div>
      </div>
    </>
  );
}

function Work({ title, empty, list }: { title: string; empty: string; list: Pick<ReturnType<typeof useLoad<TicketLine[]>>, "data" | "error" | "reload"> }) {
  return (
    <Card className="self-start">
      <CardHeader><CardTitle><h2>{title}</h2></CardTitle></CardHeader>
      <CardContent className="grid gap-1.5">
        <ErrorBox error={list.error} onRetry={() => void list.reload()} />
        {list.data?.length === 0 && <p className="text-sm text-muted-foreground">{empty}</p>}
        {list.data?.slice(0, 8).map((t) => (
          <Link key={t.id} href={`/support/tickets?view=${t.status === "NEW" ? "QUEUE" : "MINE"}&id=${t.id}`} className="rounded-lg border p-2.5 outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring"><TicketLineView line={t} /></Link>
        ))}
      </CardContent>
    </Card>
  );
}
