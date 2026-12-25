"use client";
import { useState } from "react";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Button } from "@/components/ui/button";
import { Badge } from "@/components/ui/badge";
import { ErrorBox, ReasonAction, Skeleton, useAction } from "@/components/common";
import { ROLE_LABEL } from "@/components/layout/nav-config";
import { AI_FEATURE, AI_STATUS, AI_TASK_KIND } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDate, fmtDateTime } from "@/lib/api";
import type { AdminAccount, AiAccountUsage, AiBlockedAccount, AiFailure, AiProposalStats } from "@/types/api";

const num = (n: number) => n.toLocaleString("vi-VN");
const BLOCKED = "/v1/ai/admin/blocked-accounts";

/** What needs an admin's eye in the days of the summary: calls that fail, proposals nobody keeps, accounts refused often. range: ?from=&to=. */
export function AiWatch({ range }: { range: string }) {
  return (
    <div className="mb-4 grid grid-cols-[minmax(0,1fr)] gap-4">
      <Failures range={range} />
      <Proposals range={range} />
      <Accounts range={range} />
    </div>
  );
}

function Panel({ title, hint, error, onRetry, loading, children }: {
  title: string; hint: string; error: Error | null; onRetry: () => void; loading: boolean; children: React.ReactNode;
}) {
  return (
    <Card>
      <CardHeader className="border-b"><CardTitle>{title}</CardTitle></CardHeader>
      <CardContent className="grid grid-cols-[minmax(0,1fr)] gap-3 text-sm">
        <p className="text-muted-foreground">{hint}</p>
        <ErrorBox error={error} onRetry={onRetry} />
        {loading && !error && <div role="status"><span className="sr-only">Đang tải</span><Skeleton className="h-24 w-full" /></div>}
        {children}
      </CardContent>
    </Card>
  );
}

function Table({ caption, heads, children }: { caption: string; heads: string[]; children: React.ReactNode }) {
  return (
    <div className="relative overflow-x-auto rounded-xl border">
      <table className="w-full min-w-[460px] text-left">
        <caption className="sr-only">{caption}</caption>
        <thead className="bg-muted text-xs text-muted-foreground"><tr>{heads.map((h) => <th key={h} scope="col" className="px-2 py-2 font-semibold first:pl-3">{h}</th>)}</tr></thead>
        <tbody>{children}</tbody>
      </table>
    </div>
  );
}

function Failures({ range }: { range: string }) {
  const { data, error, reload } = useLoad<AiFailure[]>(`/v1/ai/admin/usage/errors${range}`);
  return (
    <Panel title="Lỗi hay gặp" hint="Các lần gọi thất bại hoặc trả lời sai định dạng, nhiều nhất ở trên." error={error} onRetry={() => void reload()} loading={!data}>
      {data?.length === 0 && <p>Không có lỗi nào trong khoảng này.</p>}
      {!!data?.length && (
        <Table caption="Lỗi AI theo chức năng" heads={["Chức năng", "Trạng thái", "Số lần", "Lý do gần nhất"]}>
          {data.map((f) => (
            <tr key={`${f.feature} ${f.step} ${f.provider} ${f.status}`} className="border-t align-top">
              <td className="px-2 py-2 first:pl-3 whitespace-nowrap">{AI_FEATURE[f.feature]}<span className="block text-xs text-muted-foreground">{f.provider}</span></td>
              <td className="px-2 py-2 first:pl-3 whitespace-nowrap">{AI_STATUS[f.status]}</td>
              <td className="px-2 py-2 first:pl-3 tabular-nums">{num(f.total)}</td>
              <td className="px-2 py-2 first:pl-3"><span className="wrap-anywhere">{f.lastReason ?? "Không ghi lý do"}</span><span className="block text-xs text-muted-foreground">{fmtDateTime(f.lastAt)}</span></td>
            </tr>
          ))}
        </Table>
      )}
    </Panel>
  );
}

const percent = (n: number | null) => (n === null ? "Chưa có" : `${Math.round(n)}%`);

function Proposals({ range }: { range: string }) {
  const { data, error, reload } = useLoad<AiProposalStats>(`/v1/assessments/admin/ai-stats${range}`);
  return (
    <Panel title="Gia sư chấp nhận đề xuất" hint="Tỷ lệ trên số đề xuất đã quyết định khi sửa đề. Đề xuất bị thay bằng yêu cầu mới tính là từ chối."
      error={error} onRetry={() => void reload()} loading={!data}>
      {data && data.byKind.length === 0 && <p>Chưa có yêu cầu nào trong khoảng này.</p>}
      {data && data.byKind.length > 0 && (
        <Table caption="Tỷ lệ chấp nhận đề xuất" heads={["Việc", "Yêu cầu", "Chấp nhận", "Từ chối", "Đang chờ", "Tỷ lệ"]}>
          {[...data.byKind, data.total].map((k) => (
            <tr key={k.kind} className="border-t tabular-nums last:font-semibold">
              <td className="px-2 py-2 first:pl-3 whitespace-nowrap">{AI_TASK_KIND[k.kind]}</td>
              <td className="px-2 py-2 first:pl-3">{num(k.tasks)}{k.failedTasks > 0 && <span className="text-xs font-normal text-muted-foreground"> ({num(k.failedTasks)} lỗi)</span>}</td>
              <td className="px-2 py-2 first:pl-3">{num(k.accepted)}</td><td className="px-2 py-2 first:pl-3">{num(k.rejected)}</td><td className="px-2 py-2 first:pl-3">{num(k.pending)}</td>
              <td className="px-2 py-2 first:pl-3 whitespace-nowrap">{percent(k.acceptedPercent)}</td>
            </tr>
          ))}
        </Table>
      )}
    </Panel>
  );
}

function Accounts({ range }: { range: string }) {
  const usage = useLoad<AiAccountUsage[]>(`/v1/ai/admin/usage/accounts${range}`);
  const blocked = useLoad<AiBlockedAccount[]>(BLOCKED);
  const accounts = useLoad<AdminAccount[]>("/v1/identity/admin/accounts");
  const [message, setMessage] = useState("");
  const act = useAction();
  const label = (id: string) => {
    const a = accounts.data?.find((x) => x.id === id);
    return a ? `${a.email ?? a.username} · ${ROLE_LABEL[a.role]}` : `…${id.slice(-8)}`;
  };
  const refresh = () => Promise.all([usage.reload(), blocked.reload()]);
  const block = async (id: string, reason: string) => {
    await api(BLOCKED, { method: "POST", body: { accountId: id, reason } });
    setMessage(`Đã khóa AI của ${label(id)}.`);
    await refresh();
  };
  const unblock = (id: string) => void act.run(async () => {
    await api(`${BLOCKED}/${id}`, { method: "DELETE" });
    setMessage(`Đã mở lại AI cho ${label(id)}.`);
    await refresh();
  });

  return (
    <Panel title="Tài khoản bị từ chối nhiều" hint="Đếm lần gọi bị chặn và yêu cầu ngoài phạm vi. Khóa AI chỉ dừng các chức năng AI: tài khoản vẫn đăng nhập, học và nhận câu trả lời soạn sẵn từ trợ lý."
      error={usage.error ?? blocked.error} onRetry={() => void refresh()} loading={!usage.data || !blocked.data}>
      {usage.data?.length === 0 && <p>Không có tài khoản nào bị từ chối trong khoảng này.</p>}
      {!!usage.data?.length && (
        <Table caption="Tài khoản bị từ chối nhiều" heads={["Tài khoản", "Lần gọi", "Bị chặn", "Ngoài phạm vi", "Khóa AI"]}>
          {usage.data.map((a) => (
            <tr key={a.accountId} className="border-t align-top tabular-nums">
              <td className="px-2 py-2 first:pl-3 break-all">{label(a.accountId)}</td>
              <td className="px-2 py-2 first:pl-3">{num(a.total)}</td><td className="px-2 py-2 first:pl-3">{num(a.blocked)}</td><td className="px-2 py-2 first:pl-3">{num(a.outOfScope)}</td>
              <td className="px-2 py-2 first:pl-3">{a.blockedByAdmin ? <Badge variant="destructive">Đang khóa AI</Badge>
                : <ReasonAction label="Khóa AI" variant="destructive" placeholder="Lý do khóa (chỉ quản trị viên xem)" maxLength={500} onSubmit={(r) => block(a.accountId, r)} />}</td>
            </tr>
          ))}
        </Table>
      )}
      <ErrorBox error={act.error} />
      <p role="status" className={message ? "font-medium text-success" : "sr-only"}>{message}</p>
      {!!blocked.data?.length && (
        <div className="grid gap-2">
          <h3 className="font-medium text-heading">Đang khóa AI</h3>
          <ul className="grid divide-y rounded-lg border">
            {blocked.data.map((b) => (
              <li key={b.accountId} className="flex flex-wrap items-center justify-between gap-2 px-3 py-2">
                <span className="min-w-0 break-words"><span className="font-medium text-heading">{label(b.accountId)}</span><span className="block text-xs text-muted-foreground">{b.reason} · từ {fmtDate(b.blockedAt)}</span></span>
                <Button size="sm" variant="outline" disabled={act.pending} aria-label={`Mở khóa AI cho ${label(b.accountId)}`} onClick={() => unblock(b.accountId)}>Mở khóa</Button>
              </li>
            ))}
          </ul>
        </div>
      )}
    </Panel>
  );
}
