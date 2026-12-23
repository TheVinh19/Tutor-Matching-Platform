"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { ErrorBox, Field, useAction } from "@/components/common";
import { api } from "@/lib/api";
import type { Me } from "@/types/api";

/** The account holder's own details. Learners also have their name here; a tutor's name is in the reviewed profile. */
export function AccountInfo({ me, reload }: { me: Me; reload: () => Promise<void> }) {
  const learner = me.role === "LEARNER";
  return (
    <Card>
      <CardHeader><CardTitle>{learner ? "Thông tin cá nhân" : "Liên hệ"}</CardTitle></CardHeader>
      <CardContent className="grid gap-5">
        {learner && (
          <SavedField label="Họ tên chủ tài khoản" hint="Người đứng tên thuê gia sư, có thể là phụ huynh. Hiện chỉ bạn thấy tên này."
            value={me.fullName} maxLength={100} autoComplete="name"
            save={async (fullName) => { await api("/v1/identity/me/full-name", { method: "PUT", body: { fullName } }); await reload(); }} />
        )}
        <SavedField label="Số điện thoại"
          hint={`${learner ? "Gia sư" : "Học sinh"} thấy số này khi kế hoạch đã chốt. CSKH và quản trị viên xem được khi cần hỗ trợ. Số không hiện trên trang công khai.`}
          value={me.phone} type="tel" inputMode="tel" autoComplete="tel-national" pattern="0[0-9]{9}" title="10 chữ số, bắt đầu bằng 0"
          save={async (phone) => { await api("/v1/identity/me/phone", { method: "PUT", body: { phone } }); await reload(); }} />
        <dl className="grid gap-1.5">
          <dt className="font-medium">Email</dt>
          <dd className="break-all">{me.email ?? "Chưa có"}</dd>
          <dd className="text-xs text-muted-foreground">Dùng để đăng nhập và nhận mã xác minh nên chưa đổi được.</dd>
        </dl>
      </CardContent>
    </Card>
  );
}

/** One value with its own save button, enabled once it differs from what is stored. */
function SavedField({ label, hint, value, save, ...input }: {
  label: string; hint: string; value: string | null; save: (value: string) => Promise<void>;
} & Omit<React.ComponentProps<typeof Input>, "value" | "onChange">) {
  const [text, setText] = useState(value ?? "");
  const { pending, error, run } = useAction();
  const changed = text.trim() !== (value ?? "");
  return (
    <form className="grid max-w-xl gap-1.5" onSubmit={(e) => { e.preventDefault(); void run(() => save(text.trim())); }}>
      {/* The button stays outside Field: inside its label it would become part of the input's name. */}
      <div className="flex items-end gap-2">
        <div className="min-w-0 flex-1">
          <Field label={label}><Input required value={text} onChange={(e) => setText(e.target.value)} {...input} /></Field>
        </div>
        <Button type="submit" variant="outline" disabled={pending || !changed || !text.trim()} aria-label={`Lưu ${label.toLowerCase()}`}>
          {pending ? "Đang lưu…" : changed || !value ? "Lưu" : "Đã lưu"}
        </Button>
      </div>
      <p className="text-xs text-muted-foreground">{hint}</p>
      <ErrorBox error={error} />
    </form>
  );
}
