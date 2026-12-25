"use client";
import { useEffect, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { ErrorBox, NativeSelect, useAction } from "@/components/common";
import { TICKET_CATEGORY, TICKET_PRIORITY, TICKET_STATUS } from "@/config/labels";
import { PRIORITIES } from "@/config/support";
import { useDuty } from "@/features/care/duty";
import { TicketLineView } from "@/features/care/ticket-line";
import { TicketPanel } from "@/features/care/ticket-panel";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";
import { cn } from "@/lib/utils";
import type { TicketCategory, TicketLine, TicketStatus } from "@/types/api";

const VIEWS = [["QUEUE", "Hàng chờ"], ["MINE", "Của tôi"], ["OVERDUE", "Quá hạn"], ["ADMIN", "Chờ Admin"], ["ALL", "Tất cả"]] as const;
const PAGE = 50;

/** /support/tickets: the list, the conversation, and what belongs to it. ?view= and ?id= say what is open, so a link or the back button works. */
export function SupportDesk({ me }: { me: string }) {
  const params = useSearchParams();
  const router = useRouter();
  const { counts, refresh } = useDuty();
  const view = VIEWS.find(([v]) => v === params.get("view"))?.[0] ?? "QUEUE";
  const id = params.get("id");
  const [filter, setFilter] = useState({ q: "", status: "", category: "", priority: "" });
  const [q, setQ] = useState("");
  const query = new URLSearchParams({ view, ...Object.fromEntries(Object.entries(filter).filter(([, v]) => v)) }).toString();
  const { data, error, loading, reload } = useLoad<TicketLine[]>(`/v1/care/support/tickets?${query}`);
  const go = (nextView: string, nextId?: string | null) => router.push(`/support/tickets?${new URLSearchParams({ view: nextView, ...(nextId && { id: nextId }) })}`, { scroll: false });
  useEffect(() => {
    const timer = setInterval(() => { if (!document.hidden) void reload(); }, 15_000);
    return () => clearInterval(timer);
  }, [reload]);
  const count: Partial<Record<string, number>> = { QUEUE: counts?.queue, MINE: counts?.mine, OVERDUE: counts?.overdue };
  const set = (part: Partial<typeof filter>) => setFilter({ ...filter, ...part });
  return (
    <>
      <h1 className="mb-4 text-2xl font-bold tracking-tight text-heading">Yêu cầu hỗ trợ</h1>
      <div className="grid items-start gap-3 lg:grid-cols-[20rem_minmax(0,1fr)]">
        <section aria-label="Danh sách yêu cầu" className={cn("content-start gap-3 rounded-xl border bg-white p-3 lg:max-h-[calc(100dvh-8rem)] lg:overflow-y-auto", id ? "hidden lg:grid" : "grid")}>
          <div className="flex flex-wrap gap-1.5" role="group" aria-label="Danh sách">
            {VIEWS.map(([v, label]) => (
              <Button key={v} size="sm" className="h-9" variant={view === v ? "default" : "outline"} aria-pressed={view === v} onClick={() => go(v, id)}>{label}{count[v] ? ` ${count[v]}` : ""}</Button>
            ))}
          </div>
          <form onSubmit={(e) => { e.preventDefault(); set({ q: q.trim() }); }}>
            <Input type="search" aria-label="Tìm theo mã, tiêu đề hoặc tên người gửi" placeholder="Mã, tiêu đề, người gửi" maxLength={200} value={q} onChange={(e) => { setQ(e.target.value); if (!e.target.value) set({ q: "" }); }} />
          </form>
          <details>
            <summary className="cursor-pointer rounded-md py-1 text-sm text-muted-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring">Lọc</summary>
            <div className="grid gap-2 pt-2">
              <NativeSelect aria-label="Trạng thái" value={filter.status} onChange={(e) => set({ status: e.target.value })}>
                <option value="">Mọi trạng thái</option>{(Object.keys(TICKET_STATUS) as TicketStatus[]).map((s) => <option key={s} value={s}>{TICKET_STATUS[s][0]}</option>)}
              </NativeSelect>
              <NativeSelect aria-label="Nhóm vấn đề" value={filter.category} onChange={(e) => set({ category: e.target.value })}>
                <option value="">Mọi nhóm vấn đề</option>{(Object.keys(TICKET_CATEGORY) as TicketCategory[]).map((c) => <option key={c} value={c}>{TICKET_CATEGORY[c]}</option>)}
              </NativeSelect>
              <NativeSelect aria-label="Mức ưu tiên" value={filter.priority} onChange={(e) => set({ priority: e.target.value })}>
                <option value="">Mọi mức ưu tiên</option>{PRIORITIES.map((p) => <option key={p} value={p}>{TICKET_PRIORITY[p][0]}</option>)}
              </NativeSelect>
            </div>
          </details>
          <ErrorBox error={error} onRetry={() => void reload()} />
          {data?.length === 0 && <p className="py-6 text-center text-sm text-muted-foreground">Không có yêu cầu nào.</p>}
          {!data && loading && <p role="status" className="text-sm text-muted-foreground">Đang tải…</p>}
          <TicketList key={query} first={data ?? []} query={query} paged={view === "ALL"} selected={id} onOpen={(next) => go(view, next)} />
        </section>
        <div className={cn("min-w-0", !id && "hidden lg:block")}>
          {id && <Button size="sm" variant="outline" className="mb-3 lg:hidden" onClick={() => go(view)}>← Danh sách</Button>}
          {id ? <TicketPanel key={id} id={id} me={me} onOpen={(next) => go(view, next)} onChanged={() => { void reload(); refresh(); }} />
            : <p className="rounded-xl border border-dashed bg-white p-8 text-center text-sm text-muted-foreground">Chọn một yêu cầu để xem.</p>}
        </div>
      </div>
    </>
  );
}

/** paged: only the view of every request has more pages; the lists of work are short. */
export function TicketList({ first, query, paged, selected, onOpen }: { first: TicketLine[]; query: string; paged: boolean; selected: string | null; onOpen: (id: string) => void }) {
  const [rest, setRest] = useState<TicketLine[]>([]);
  const [done, setDone] = useState(false);
  const act = useAction();
  // The first page is asked for again and may have grown at the top.
  const shown = [...first, ...rest.filter((r) => !first.some((f) => f.id === r.id))];
  return (
    <>
      <ul className="grid gap-1.5">
        {shown.map((t) => (
          <li key={t.id}>
            <button type="button" aria-current={selected === t.id ? "true" : undefined} onClick={() => onOpen(t.id)}
              className={cn("w-full rounded-lg border p-2.5 outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring", selected === t.id && "border-primary bg-accent/40")}><TicketLineView line={t} /></button>
          </li>
        ))}
      </ul>
      <ErrorBox error={act.error} />
      {paged && !done && first.length === PAGE && (
        <Button variant="outline" disabled={act.pending} onClick={() => void act.run(async () => {
          const page = await api<TicketLine[]>(`/v1/care/support/tickets?${query}&before=${shown[shown.length - 1].no}`);
          setRest((all) => [...all, ...page]);
          setDone(page.length < PAGE);
        })}>Xem thêm</Button>
      )}
    </>
  );
}
