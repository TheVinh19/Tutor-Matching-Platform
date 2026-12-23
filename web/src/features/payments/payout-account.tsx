"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { ErrorBox, Field, NativeSelect, useAction } from "@/components/common";
import { api, fmtDateTime } from "@/lib/api";
import type { Income } from "@/types/api";

/** A bank account is kept only once the bank confirmed it, a PayPal email as typed. Afterwards only a masked one comes back. */
export function PayoutAccount({ account, paypal, onSaved }: { account: Income["account"]; paypal: boolean; onSaved: () => Promise<void> }) {
  const [editing, setEditing] = useState(false);
  const empty = { bankCode: paypal ? "PAYPAL" : "", accountNo: "", holder: "" };
  const [form, setForm] = useState(empty);
  const { pending, error, run } = useAction();
  const open = editing || !account;
  const byPaypal = form.bankCode === "PAYPAL";
  return (
    <Card className={account ? "" : "border-warning/50"}>
      <CardHeader><CardTitle>Tài khoản nhận tiền</CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        {account && (
          <p>{account.bankCode} · <span className="font-mono">{account.accountNo}</span> · {account.holder}<span className="block text-xs text-muted-foreground">Cập nhật {fmtDateTime(account.updatedAt)}</span></p>
        )}
        {!account && <p className="text-warning">Chưa có tài khoản nhận. Tiền vẫn được giữ và chuyển sang kỳ chi sau khi bạn bổ sung.</p>}
        {!open && <Button size="sm" variant="outline" className="w-fit" onClick={() => setEditing(true)}>Đổi tài khoản</Button>}
        {open && (
          <form className="grid max-w-xl gap-3" onSubmit={async (e) => {
            e.preventDefault();
            const ok = await run(async () => { await api("/v1/payments/tutor/payout-account", { method: "PUT", body: form }); await onSaved(); });
            if (ok) { setEditing(false); setForm(empty); }
          }}>
            {paypal && (
              <Field label="Nhận tiền qua">
                <NativeSelect value={byPaypal ? "PAYPAL" : ""} onChange={(e) => setForm({ ...form, bankCode: e.target.value, accountNo: "" })}>
                  <option value="PAYPAL">PayPal Sandbox</option>
                  <option value="">Ngân hàng (mô phỏng)</option>
                </NativeSelect>
              </Field>
            )}
            {byPaypal ? (
              <Field label="Email PayPal" hint="Tài khoản Personal trong PayPal Sandbox. Tiền được đổi sang USD khi chi.">
                <Input required type="email" maxLength={127} autoComplete="off" value={form.accountNo} onChange={(e) => setForm({ ...form, accountNo: e.target.value })} />
              </Field>
            ) : (<>
            <Field label="Mã ngân hàng" hint="Chữ in hoa, ví dụ VCB, TCB, MBBANK">
              <Input required pattern="[A-Z]{2,16}" title="2 đến 16 chữ cái in hoa" autoComplete="off" value={form.bankCode} onChange={(e) => setForm({ ...form, bankCode: e.target.value.toUpperCase() })} />
            </Field>
            <Field label="Số tài khoản">
              <Input required inputMode="numeric" pattern="[0-9]{6,19}" title="6 đến 19 chữ số" autoComplete="off" value={form.accountNo} onChange={(e) => setForm({ ...form, accountNo: e.target.value })} />
            </Field>
            </>)}
            <Field label="Tên chủ tài khoản">
              <Input required maxLength={100} autoComplete="off" value={form.holder} onChange={(e) => setForm({ ...form, holder: e.target.value })} />
            </Field>
            <p className="text-xs text-muted-foreground">{byPaypal ? "Chỉ dùng tài khoản thử của PayPal Sandbox. Email sai thì lệnh chi thất bại, quản trị viên chi lại được sau khi bạn sửa." : "Đây là bản mô phỏng. Đừng nhập số tài khoản thật."}</p>
            <ErrorBox error={error} />
            <div className="flex gap-2">
              <Button type="submit" disabled={pending}>{byPaypal ? (pending ? "Đang lưu…" : "Lưu") : pending ? "Đang xác minh…" : "Xác minh và lưu"}</Button>
              {account && <Button type="button" variant="ghost" onClick={() => setEditing(false)}>Hủy</Button>}
            </div>
          </form>
        )}
      </CardContent>
    </Card>
  );
}
