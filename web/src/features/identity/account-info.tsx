"use client";
import { useState } from "react";
import Link from "next/link";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { ErrorBox, Field, useAction } from "@/components/common";
import { api } from "@/lib/api";
import type { Me } from "@/types/api";

/** How to reach the account holder; the name is part of the profile. */
export function AccountInfo({ me, reload }: { me: Me; reload: () => Promise<void> }) {
  const [phone, setPhone] = useState(me.phone ?? "");
  const { pending, error, run } = useAction();
  const changed = phone.trim() !== (me.phone ?? "");
  return (
    <Card>
      <CardHeader><CardTitle>Liên hệ</CardTitle></CardHeader>
      <CardContent className="grid gap-5">
        <form className="grid max-w-xl gap-1.5" onSubmit={(e) => {
          e.preventDefault();
          void run(async () => { await api("/v1/identity/me/phone", { method: "PUT", body: { phone: phone.trim() } }); await reload(); });
        }}>
          {/* The button stays outside Field: inside its label it would become part of the input's name. */}
          <div className="flex items-end gap-2">
            <div className="min-w-0 flex-1">
              <Field label="Số điện thoại">
                <Input required type="tel" inputMode="tel" autoComplete="tel-national" pattern="0[0-9]{9}" title="10 chữ số, bắt đầu bằng 0" value={phone} onChange={(e) => setPhone(e.target.value)} />
              </Field>
            </div>
            <Button type="submit" variant="outline" disabled={pending || !changed || !phone.trim()} aria-label="Lưu số điện thoại">
              {pending ? "Đang lưu…" : changed || !me.phone ? "Lưu" : "Đã lưu"}
            </Button>
          </div>
          <p className="text-xs text-muted-foreground">
            {me.role === "LEARNER" ? "Gia sư" : "Học sinh"} thấy số này khi kế hoạch đã chốt. CSKH và quản trị viên xem được khi cần hỗ trợ. Số không hiện trên trang công khai.
          </p>
          <ErrorBox error={error} />
        </form>
        <dl className="grid gap-1.5">
          <dt className="font-medium">Email</dt>
          <dd className="break-all">{me.email ?? "Chưa có"}</dd>
          <dd className="text-xs text-muted-foreground">Dùng để đăng nhập và nhận mã xác minh nên chưa đổi được.</dd>
        </dl>
      </CardContent>
    </Card>
  );
}

/** There is no way to change it while signed in yet, so this leads to the code by email. */
export function PasswordCard() {
  return (
    <Card>
      <CardHeader><CardTitle>Mật khẩu</CardTitle></CardHeader>
      <CardContent className="grid gap-3">
        <p className="text-sm text-muted-foreground">Lumi gửi mã đến email của bạn để đặt mật khẩu mới.</p>
        <Link href="/forgot-password" className={buttonVariants({ variant: "outline", className: "w-fit" })}>Đổi mật khẩu</Link>
      </CardContent>
    </Card>
  );
}
