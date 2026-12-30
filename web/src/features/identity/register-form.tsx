"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { ErrorBox, useAction } from "@/components/common";
import { emailPage, postAuth } from "./auth-client";

const ROLES = [
  { value: "LEARNER", label: "Học sinh", hint: "Tìm gia sư và đặt lịch học" },
  { value: "TUTOR", label: "Gia sư", hint: "Tạo hồ sơ để nhận lớp" },
] as const;

export type RegistrationRole = typeof ROLES[number]["value"];
type RoleProps = { role: RegistrationRole; onChange: (role: RegistrationRole) => void };

export function RoleChoice({ role, onChange, pending }: RoleProps & { pending: boolean }) {
  return (
    <fieldset disabled={pending} className="grid gap-2">
      <legend className="mb-1 text-sm font-medium">Loại tài khoản mới</legend>
      <div className="grid grid-cols-2 gap-2">
        {ROLES.map((r) => (
          <label key={r.value} className="flex cursor-pointer items-start gap-2 rounded-lg border p-3 hover:border-primary has-checked:border-primary has-checked:bg-accent">
            <input type="radio" name="role" value={r.value} checked={role === r.value}
              onChange={() => onChange(r.value)} className="mt-0.5 size-4 shrink-0 accent-primary" />
            <span className="grid gap-1 text-sm font-semibold">
              {r.label}
              <span className="text-xs font-normal text-muted-foreground">{r.hint}</span>
            </span>
          </label>
        ))}
      </div>
    </fieldset>
  );
}

export function RegisterForm({ role, onChange }: RoleProps) {
  const [username, setUsername] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const { pending, error, run } = useAction();

  const submit = () => run(async () => {
    if (password !== confirm) throw new Error("Mật khẩu nhập lại không khớp");
    const data = await postAuth<{ email: string }>("/auth/register", { username, email, password, role });
    window.location.href = `${emailPage("/verify-email", data.email)}&sentAt=${Date.now()}`;
  });

  return (
    <form className="grid gap-4" onSubmit={(e) => { e.preventDefault(); void submit(); }}>
      <RoleChoice role={role} onChange={onChange} pending={pending} />
      <div className="grid gap-1.5">
        <Label htmlFor="email">Email</Label>
        <Input id="email" type="email" autoComplete="email" required value={email} onChange={(e) => setEmail(e.target.value)} />
      </div>
      <div className="grid gap-1.5">
        <Label htmlFor="username">Tên đăng nhập</Label>
        <Input id="username" autoComplete="username" required minLength={3} maxLength={50} pattern="[A-Za-z0-9._]{3,50}"
          title="3–50 ký tự: chữ không dấu, số, dấu chấm hoặc gạch dưới" value={username} onChange={(e) => setUsername(e.target.value)} />
        <p className="text-xs text-muted-foreground">3–50 ký tự: chữ không dấu, số, dấu chấm hoặc gạch dưới.</p>
      </div>
      <div className="grid gap-1.5">
        <Label htmlFor="password">Mật khẩu</Label>
        <Input id="password" type="password" autoComplete="new-password" required minLength={8} maxLength={128}
          value={password} onChange={(e) => setPassword(e.target.value)} />
        <p className="text-xs text-muted-foreground">Ít nhất 8 ký tự.</p>
      </div>
      <div className="grid gap-1.5">
        <Label htmlFor="confirm">Nhập lại mật khẩu</Label>
        <Input id="confirm" type="password" autoComplete="new-password" required value={confirm} onChange={(e) => setConfirm(e.target.value)} />
      </div>
      <ErrorBox error={error} />
      <Button type="submit" size="lg" disabled={pending}>{pending ? "Đang tạo…" : role === "TUTOR" ? "Tạo tài khoản gia sư" : "Tạo tài khoản học sinh"}</Button>
    </form>
  );
}
