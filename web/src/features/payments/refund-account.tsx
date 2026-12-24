"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { ErrorBox, Skeleton, useAction } from "@/components/common";
import { AccountForm, AccountLine } from "@/features/payments/payout-account";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";
import type { RefundAccount as Account } from "@/types/api";

const PATH = "/v1/payments/learner/refund-account";

/** Where the learner's refunds go: their own PayPal or bank account, or back the way the money came. */
export function RefundAccount() {
  const { data, error, reload } = useLoad<Account>(PATH);
  const [editing, setEditing] = useState(false);
  const remove = useAction();
  return (
    <Card>
      <CardHeader><CardTitle>Nhận tiền hoàn <span className="text-sm font-normal text-muted-foreground">(tùy chọn)</span></CardTitle></CardHeader>
      <CardContent className="grid gap-3">
        <ErrorBox error={error} onRetry={() => void reload()} />
        {!data && !error && <div role="status"><span className="sr-only">Đang tải…</span><Skeleton className="h-16" /></div>}
        {data && (
          <>
            {data.account ? <AccountLine account={data.account} /> : <p>Tiền hoàn đang về đúng giao dịch đã thanh toán, tức là về người đã trả tiền.</p>}
            <p className="text-muted-foreground">
              {data.account ? "Mọi khoản hoàn mới về tài khoản này, kể cả khi người khác trả tiền giúp bạn." : "Nhờ người khác trả giúp? Thêm PayPal hoặc tài khoản ngân hàng của bạn để tiền hoàn về bạn."}
            </p>
            {data.account?.bankCode === "PAYPAL" && !data.paypal && <p className="text-warning">Lumi chưa bật PayPal nên tiền hoàn về giao dịch đã thanh toán.</p>}
            <ErrorBox error={remove.error} />
            {editing
              ? <AccountForm path={PATH} paypal={data.paypal} onSaved={async () => { await reload(); setEditing(false); }} onCancel={() => setEditing(false)} />
              : (
                <div className="flex flex-wrap gap-2">
                  <Button size="sm" variant="outline" onClick={() => setEditing(true)}>{data.account ? "Đổi tài khoản" : "Thêm tài khoản"}</Button>
                  {data.account && <Button size="sm" variant="ghost" disabled={remove.pending} onClick={() => void remove.run(async () => { await api(PATH, { method: "DELETE" }); await reload(); })}>Gỡ tài khoản</Button>}
                </div>
              )}
          </>
        )}
      </CardContent>
    </Card>
  );
}
