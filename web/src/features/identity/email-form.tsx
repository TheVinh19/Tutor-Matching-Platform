"use client";
import Link from "next/link";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { ErrorBox, useAction } from "@/components/common";
import { useResendWait } from "@/hooks/use-resend-wait";
import { ApiError } from "@/lib/api";
import type { Role } from "@/lib/session";
import { postAuth } from "./auth-client";
import { authLink, landing } from "./auth-flow";

const copy = {
  verify: { title: "Xác minh email", hint: "Nhập mã 6 chữ số được gửi đến email của bạn. Mã có hiệu lực trong 10 phút; mã đã hết hạn thì bấm “Gửi lại mã”.", submit: "Xác minh và đăng nhập" },
  forgot: { title: "Quên mật khẩu", hint: "Nhập email bạn đã dùng khi tạo tài khoản.", submit: "Gửi mã đặt lại mật khẩu" },
  reset: { title: "Đặt lại mật khẩu", hint: "Nếu email này có tài khoản, bạn sẽ nhận được mã gồm 6 chữ số. Mã có hiệu lực trong 10 phút.", submit: "Đặt lại mật khẩu" },
};

export function EmailForm({ mode, initialEmail = "", sentAt = 0, next }: {
  mode: keyof typeof copy; initialEmail?: string; sentAt?: number; next?: string;
}) {
  const [email, setEmail] = useState(initialEmail);
  const [code, setCode] = useState("");
  const [newPassword, setNewPassword] = useState("");
  const [sent, setSent] = useState(false);
  const [lastSent, setLastSent] = useState(sentAt);
  const seconds = useResendWait(lastSent);
  const { pending, error, run } = useAction();
  const { title, hint, submit } = copy[mode];

  function submitForm() {
    return run(async () => {
      if (mode === "verify") {
        const session = await postAuth<{ role: Role }>("/auth/verify-email", { email, code });
        window.location.href = landing(session.role, next, true); // an email is only ever verified here once
      } else if (mode === "forgot") {
        await postAuth("/bff/v1/identity/auth/password/forgot", { email });
        window.location.href = authLink("/reset-password", { email, next });
      } else {
        await postAuth("/bff/v1/identity/auth/password/reset", { email, code, newPassword });
        window.location.href = authLink("/login", { reset: "success", next });
      }
    });
  }

  function resend() {
    return run(async () => {
      try {
        await postAuth("/bff/v1/identity/auth/verify-email/resend", { email });
        setSent(true);
      } catch (err) {
        if (err instanceof ApiError && err.code === "CODE_RESEND_TOO_SOON") setLastSent(Date.now());
        throw err;
      }
      setLastSent(Date.now());
    });
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle><h1 className="text-2xl font-bold text-heading">{title}</h1></CardTitle>
        <CardDescription>{hint}</CardDescription>
      </CardHeader>
      <CardContent>
        <form className="grid gap-4" onSubmit={(event) => { event.preventDefault(); void submitForm(); }}>
          <div className="grid gap-1.5">
            <Label htmlFor="email">Email</Label>
            <Input id="email" name="email" type="email" autoComplete="email" required value={email} onChange={(e) => { setEmail(e.target.value); setSent(false); }} />
          </div>
          {mode !== "forgot" && <div className="grid gap-1.5">
            <Label htmlFor="code">Mã xác minh</Label>
            <Input id="code" type="text" inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}"
              title="Nhập đủ 6 chữ số" required maxLength={6} value={code} onChange={(e) => setCode(e.target.value)} />
          </div>}
          {mode === "reset" && <div className="grid gap-1.5">
            <Label htmlFor="new-password">Mật khẩu mới</Label>
            <Input id="new-password" type="password" autoComplete="new-password" minLength={8} maxLength={128}
              required value={newPassword} onChange={(e) => setNewPassword(e.target.value)} />
            <p className="text-xs text-muted-foreground">Ít nhất 8 ký tự.</p>
          </div>}
          {sent && <p role="status" className="text-sm">Hãy kiểm tra hộp thư và thư rác để tìm mã mới.</p>}
          <ErrorBox error={error} />
          <Button type="submit" size="lg" disabled={pending}>{submit}</Button>
          {mode === "verify" && <Button type="button" variant="outline" disabled={pending || seconds > 0 || !email}
            onClick={(event) => {
              const input = event.currentTarget.form?.elements.namedItem("email") as HTMLInputElement | null;
              if (input?.reportValidity()) void resend();
            }}>{seconds > 0 ? `Gửi lại mã sau ${seconds}s` : "Gửi lại mã"}</Button>}
          {mode === "reset" && <Link href={authLink("/forgot-password", { next })} className="text-center text-sm font-medium text-primary hover:underline">Yêu cầu mã mới</Link>}
          <Link href={authLink("/login", { next })} className="text-center text-sm font-medium text-primary hover:underline">Quay lại đăng nhập</Link>
        </form>
      </CardContent>
    </Card>
  );
}
