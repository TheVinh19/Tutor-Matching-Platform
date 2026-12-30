"use client";
import { useId, useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { ErrorBox, useAction } from "@/components/common";
import { ApiError } from "@/lib/api";
import { postAuth } from "./auth-client";
import { authLink, type NewRole } from "./auth-flow";

/** loginLink: shown when the email already has an account. */
export function RegisterForm({ role, next, submitLabel, loginLink }: { role: NewRole; next: string | null; submitLabel: string; loginLink: React.ReactNode }) {
  const id = useId();
  const [username, setUsername] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const { pending, error, run } = useAction();

  const submit = () => run(async () => {
    if (password !== confirm) throw new Error("Mật khẩu nhập lại không khớp");
    const data = await postAuth<{ email: string }>("/auth/register", { username, email, password, role });
    window.location.href = authLink("/verify-email", { email: data.email, sentAt: Date.now(), next });
  });

  return (
    <form className="grid gap-4" onSubmit={(e) => { e.preventDefault(); void submit(); }}>
      <div className="grid gap-1.5">
        <Label htmlFor={`${id}-email`}>Email</Label>
        <Input id={`${id}-email`} type="email" autoComplete="email" required value={email} onChange={(e) => setEmail(e.target.value)} />
      </div>
      <div className="grid gap-1.5">
        <Label htmlFor={`${id}-username`}>Tên đăng nhập</Label>
        <Input id={`${id}-username`} autoComplete="username" required minLength={3} maxLength={50} pattern="[A-Za-z0-9._]{3,50}"
          title="3–50 ký tự: chữ không dấu, số, dấu chấm hoặc gạch dưới" value={username} onChange={(e) => setUsername(e.target.value)} />
        <p className="text-xs text-muted-foreground">3–50 ký tự: chữ không dấu, số, dấu chấm hoặc gạch dưới.</p>
      </div>
      <div className="grid gap-1.5">
        <Label htmlFor={`${id}-password`}>Mật khẩu</Label>
        <Input id={`${id}-password`} type="password" autoComplete="new-password" required minLength={8} maxLength={128}
          value={password} onChange={(e) => setPassword(e.target.value)} />
        <p className="text-xs text-muted-foreground">Ít nhất 8 ký tự.</p>
      </div>
      <div className="grid gap-1.5">
        <Label htmlFor={`${id}-confirm`}>Nhập lại mật khẩu</Label>
        <Input id={`${id}-confirm`} type="password" autoComplete="new-password" required value={confirm} onChange={(e) => setConfirm(e.target.value)} />
      </div>
      <ErrorBox error={error} />
      {error instanceof ApiError && error.code === "EMAIL_TAKEN" && <p className="text-sm">Đây là email của bạn? {loginLink}</p>}
      <Button type="submit" size="lg" disabled={pending}>{pending ? "Đang tạo…" : submitLabel}</Button>
    </form>
  );
}
