"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { ErrorBox, Field, Skeleton, useAction } from "@/components/common";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDateTime } from "@/lib/api";
import type { RefundAccount as Account } from "@/types/api";

const PATH = "/v1/payments/learner/refund-account";

/** Where the learner's refunds go: their own PayPal account, or back the way the money came. Only a masked email comes back. */
export function RefundAccount() {
  const { data, error, reload } = useLoad<Account>(PATH);
  const [editing, setEditing] = useState(false);
  const [email, setEmail] = useState("");
  const action = useAction();
  const save = async (method: "PUT" | "DELETE") => {
    if (await action.run(async () => { await api(PATH, { method, body: method === "PUT" ? { email } : undefined }); await reload(); })) {
      setEditing(false);
      setEmail("");
    }
  };
  return (
    <Card>
      <CardHeader><CardTitle>Nhận tiền hoàn <span className="text-sm font-normal text-muted-foreground">(tùy chọn)</span></CardTitle></CardHeader>
      <CardContent className="grid gap-3">
        <ErrorBox error={error} onRetry={() => void reload()} />
        {!data && !error && <div role="status"><span className="sr-only">Đang tải…</span><Skeleton className="h-16" /></div>}
        {data && (
          <>
            {data.email
              ? <p>PayPal · <span className="font-mono break-all">{data.email}</span><span className="block text-xs text-muted-foreground">Cập nhật {fmtDateTime(data.updatedAt)}</span></p>
              : <p>Tiền hoàn đang về đúng giao dịch đã thanh toán, tức là về người đã trả tiền.</p>}
            <p className="text-muted-foreground">
              {data.email ? "Mọi khoản hoàn mới về tài khoản này, kể cả khi người khác trả tiền giúp bạn." : "Nhờ người khác trả giúp? Thêm PayPal của bạn để tiền hoàn về bạn."}
            </p>
            {!data.paypal && <p className="text-warning">Lumi chưa bật PayPal nên tiền hoàn về giao dịch đã thanh toán.</p>}
            {data.paypal && editing && (
              <form className="grid max-w-xl gap-3" onSubmit={(e) => { e.preventDefault(); void save("PUT"); }}>
                <Field label="Email PayPal" hint="Chỉ dùng tài khoản Personal trong PayPal Sandbox, không có tiền thật. Tiền được đổi sang USD khi hoàn. Email sai thì khoản hoàn phải chờ quản trị viên.">
                  <Input required type="email" maxLength={127} autoComplete="off" value={email} onChange={(e) => setEmail(e.target.value)} />
                </Field>
                <div className="flex gap-2">
                  <Button type="submit" disabled={action.pending}>{action.pending ? "Đang lưu…" : "Lưu"}</Button>
                  <Button type="button" variant="ghost" disabled={action.pending} onClick={() => setEditing(false)}>Hủy</Button>
                </div>
              </form>
            )}
            <ErrorBox error={action.error} />
            {!editing && (
              <div className="flex flex-wrap gap-2">
                {data.paypal && <Button size="sm" variant="outline" onClick={() => setEditing(true)}>{data.email ? "Đổi tài khoản" : "Thêm PayPal"}</Button>}
                {data.email && <Button size="sm" variant="ghost" disabled={action.pending} onClick={() => void save("DELETE")}>Gỡ tài khoản</Button>}
              </div>
            )}
          </>
        )}
      </CardContent>
    </Card>
  );
}
