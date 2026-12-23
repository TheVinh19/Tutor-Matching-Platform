"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { ErrorBox, Field, NativeSelect, useAction } from "@/components/common";
import { api, fmtDateTime } from "@/lib/api";
import type { ReceivingAccount } from "@/types/api";

/** The account a tutor is paid to. */
export function PayoutAccount({ account, paypal, onSaved }: { account: ReceivingAccount | null; paypal: boolean; onSaved: () => Promise<void> }) {
  const [editing, setEditing] = useState(false);
  return (
    <Card className={account ? "" : "border-warning/50"}>
      <CardHeader><CardTitle>Tài khoản nhận tiền</CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        {account && <AccountLine account={account} />}
        {!account && <p className="text-warning">Chưa có tài khoản nhận. Tiền vẫn được giữ và chuyển sang kỳ chi sau khi bạn bổ sung.</p>}
        {account && !editing && <Button size="sm" variant="outline" className="w-fit" onClick={() => setEditing(true)}>Đổi tài khoản</Button>}
        {(editing || !account) && (
          <AccountForm path="/v1/payments/tutor/payout-account" paypal={paypal} onSaved={async () => { await onSaved(); setEditing(false); }}
            onCancel={account ? () => setEditing(false) : undefined} />
        )}
      </CardContent>
    </Card>
  );
}

export function AccountLine({ account }: { account: ReceivingAccount }) {
  return (
    <p>{account.bankCode === "PAYPAL" ? "PayPal" : account.bankCode} · <span className="font-mono break-all">{account.accountNo}</span> · {account.holder}
      <span className="block text-xs text-muted-foreground">Cập nhật {fmtDateTime(account.updatedAt)}</span></p>
  );
}

/** PayPal or a bank, saved with PUT path. A bank account is kept only once the bank confirmed it, a PayPal email as typed. Afterwards only a masked one comes back. */
export function AccountForm({ path, paypal, onSaved, onCancel }: { path: string; paypal: boolean; onSaved: () => Promise<void>; onCancel?: () => void }) {
  const [form, setForm] = useState({ bankCode: paypal ? "PAYPAL" : "", accountNo: "", holder: "" });
  const { pending, error, run } = useAction();
  const byPaypal = form.bankCode === "PAYPAL";
  return (
    <form className="grid max-w-xl gap-3" onSubmit={(e) => {
      e.preventDefault();
      void run(async () => { await api(path, { method: "PUT", body: form }); await onSaved(); });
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
        <Field label="Email PayPal" hint="Tài khoản Personal trong PayPal Sandbox. Tiền được đổi sang USD khi chuyển.">
          <Input required type="email" maxLength={127} autoComplete="off" value={form.accountNo} onChange={(e) => setForm({ ...form, accountNo: e.target.value })} />
        </Field>
      ) : (<>
        <Field label="Ngân hàng" hint="Chữ in hoa, ví dụ VCB, TCB, MBBANK">
          <Input required pattern="[A-Z]{2,16}" title="2 đến 16 chữ cái in hoa" autoComplete="off" value={form.bankCode} onChange={(e) => setForm({ ...form, bankCode: e.target.value.toUpperCase() })} />
        </Field>
        <Field label="Số tài khoản">
          <Input required inputMode="numeric" pattern="[0-9]{6,19}" title="6 đến 19 chữ số" autoComplete="off" value={form.accountNo} onChange={(e) => setForm({ ...form, accountNo: e.target.value })} />
        </Field>
      </>)}
      <Field label="Tên chủ tài khoản">
        <Input required maxLength={100} autoComplete="off" value={form.holder} onChange={(e) => setForm({ ...form, holder: e.target.value })} />
      </Field>
      <p className="text-xs text-muted-foreground">{byPaypal ? "Chỉ dùng tài khoản thử của PayPal Sandbox. Email sai thì lệnh chuyển tiền thất bại, quản trị viên chuyển lại được sau khi bạn sửa." : "Đây là bản mô phỏng. Đừng nhập số tài khoản thật."}</p>
      <ErrorBox error={error} />
      <div className="flex gap-2">
        <Button type="submit" disabled={pending}>{byPaypal ? (pending ? "Đang lưu…" : "Lưu") : pending ? "Đang xác minh…" : "Xác minh và lưu"}</Button>
        {onCancel && <Button type="button" variant="ghost" disabled={pending} onClick={onCancel}>Hủy</Button>}
      </div>
    </form>
  );
}
