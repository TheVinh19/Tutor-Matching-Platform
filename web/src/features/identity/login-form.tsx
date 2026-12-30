"use client";
import Link from "next/link";
import { useId, useState } from "react";
import { useSearchParams } from "next/navigation";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { ErrorBox, useAction } from "@/components/common";
import { ApiError } from "@/lib/api";
import { Eye, EyeOff } from "lucide-react";
import { emailPage, postAuth } from "./auth-client";
import { SocialLogin } from "./social-login";
import { RegisterForm, type RegistrationRole } from "./register-form";

const DEMO_ACCOUNTS = {
  "Học sinh": [
    { email: "learner1@demo.giasu.vn", label: "Học sinh 1 · có lịch" },
    { email: "learner2@demo.giasu.vn", label: "Học sinh 2 · trống" },
  ],
  "Gia sư": [
    { email: "tutor1@demo.giasu.vn", label: "Gia sư 1 · đã duyệt" },
    { email: "tutor2@demo.giasu.vn", label: "Gia sư 2 · chờ duyệt" },
  ],
  "Nội bộ": [
    { email: "support@demo.giasu.vn", label: "Nhân viên CSKH" },
    { email: "admin@demo.giasu.vn", label: "Quản trị viên" },
  ],
};

/** Only same-site relative paths, so ?next= cannot redirect to another site. */
function safeNext(next: string | null) {
  return next && next.startsWith("/") && !next.startsWith("//") ? next : null;
}

export function LoginForm({ demoPassword, facebookAppId, googleClientId, inDialog, register, next: nextOverride }: {
  demoPassword: string | null; facebookAppId?: string; googleClientId?: string; inDialog?: boolean; register?: RegistrationRole; next?: string;
}) {
  const params = useSearchParams();
  const next = safeNext(nextOverride ?? params.get("next"));
  const [dialogRegister, setDialogRegister] = useState(false);
  const creating = inDialog ? dialogRegister : !!register;
  const [role, setRole] = useState<RegistrationRole>(register ?? "LEARNER");
  const [demoGroup, setDemoGroup] = useState<keyof typeof DEMO_ACCOUNTS>("Học sinh");
  const Heading = inDialog ? "h2" : "h1";
  // Unique ids: the header popup and the /login page form can be on screen together.
  const id = useId();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [remember, setRemember] = useState(false);
  const { pending, error, run } = useAction();

  function finishLogin(home: string) {
    window.location.href = next && (next.startsWith(home) || next.startsWith("/tutors")) ? next : home;
  }
  const login = (loginName: string, password: string) => run(async () => {
    try {
      const data = await postAuth<{ home: string }>("/auth/login", { login: loginName, password, remember });
      finishLogin(data.home);
    } catch (err) {
      if (err instanceof ApiError && err.code === "EMAIL_NOT_VERIFIED") {
        const details = err.details as { email?: string } | null;
        window.location.href = emailPage("/verify-email", details?.email ?? "");
        return;
      }
      throw err;
    }
  });

  return (
    <div className="grid gap-4">
      <Card className={inDialog ? "rounded-none py-0 ring-0" : undefined}>
        <CardHeader className={inDialog ? "px-0" : undefined}>
          <div className="mb-3 flex border-b text-center text-sm font-semibold">
            {[false, true].map((create) => {
              const label = create ? "Đăng ký" : "Đăng nhập";
              const selected = creating === create;
              const style = selected
                ? "flex-1 border-b-2 border-primary py-3 text-primary"
                : "flex-1 border-b-2 border-transparent py-3 text-muted-foreground hover:text-primary";
              return inDialog ? (
                <button key={label} type="button" aria-pressed={selected} className={style}
                  onClick={() => setDialogRegister(create)}>{label}</button>
              ) : (
                <Link key={label} href={create ? "/register" : "/login"} aria-current={selected ? "page" : undefined}
                  className={style}>{label}</Link>
              );
            })}
          </div>
          <CardTitle><Heading className="text-center text-xl font-bold text-heading">
            {creating ? "Tạo tài khoản Lumi" : "Đăng nhập vào Lumi"}
          </Heading></CardTitle>
        </CardHeader>
        <CardContent className={inDialog ? "px-0" : undefined}>
          {creating ? <RegisterForm role={role} onChange={setRole} /> : (
            <form className="grid gap-4" onSubmit={(ev) => { ev.preventDefault(); void login(email, password); }}>
              <div className="grid gap-1.5">
                <Label htmlFor={`${id}-login`}>Tên đăng nhập hoặc email</Label>
                <Input id={`${id}-login`} autoComplete="username" required value={email} onChange={(ev) => setEmail(ev.target.value)} />
              </div>
              <div className="grid gap-1.5">
                <Label htmlFor={`${id}-password`}>Mật khẩu</Label>
                <div className="relative">
                  <Input id={`${id}-password`} className="pr-11" type={showPassword ? "text" : "password"} autoComplete="current-password" required value={password} onChange={(ev) => setPassword(ev.target.value)} />
                  <button type="button" className="absolute inset-y-0 right-0 flex w-10 items-center justify-center rounded-md text-muted-foreground"
                    aria-label={showPassword ? "Ẩn mật khẩu" : "Hiện mật khẩu"} onClick={() => setShowPassword(!showPassword)}>
                    {showPassword ? <EyeOff aria-hidden className="size-4" /> : <Eye aria-hidden className="size-4" />}
                  </button>
                </div>
              </div>
              <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
                <label className="flex items-center gap-2"><input type="checkbox" checked={remember} onChange={(ev) => setRemember(ev.target.checked)} />Ghi nhớ đăng nhập</label>
                <Link href="/forgot-password" className="font-medium text-primary hover:underline">Quên mật khẩu?</Link>
              </div>
              {!inDialog && params.get("reset") === "success" && <p role="status" className="text-sm text-heading">Đã đặt lại mật khẩu. Bạn có thể đăng nhập bằng mật khẩu mới.</p>}
              <ErrorBox error={error} />
              <Button type="submit" size="lg" disabled={pending}>{pending ? "Đang đăng nhập…" : "Đăng nhập"}</Button>
              {error && <Link href="/help" className="text-center text-sm font-medium text-primary hover:underline">Xem trợ giúp và cách liên hệ</Link>}
            </form>
          )}
          <SocialLogin role={role} onChange={creating ? undefined : setRole} key={String(creating)} clientId={googleClientId} appId={facebookAppId} onLogin={finishLogin} />
        </CardContent>
      </Card>
      {!creating && <details className="border-t pt-3">
        <summary className="cursor-pointer text-center text-sm font-medium text-primary">Tài khoản demo</summary>
        <Card className="mt-3 gap-3 bg-page">
          <CardHeader>
            <div role="group" aria-label="Nhóm tài khoản demo" className="flex gap-1">
              {Object.keys(DEMO_ACCOUNTS).map((group) => (
                <Button key={group} type="button" size="sm" className="flex-1 px-1"
                  variant={demoGroup === group ? "default" : "outline"} aria-pressed={demoGroup === group}
                  onClick={() => setDemoGroup(group as keyof typeof DEMO_ACCOUNTS)}>{group}</Button>
              ))}
            </div>
            <CardDescription>
              {demoPassword ? "Bấm để đăng nhập nhanh." : "Bấm để điền email, rồi nhập mật khẩu demo (DEMO_PASSWORD)."}
            </CardDescription>
          </CardHeader>
          <CardContent className="grid gap-2">
            {DEMO_ACCOUNTS[demoGroup].map((a) => (
              <Button key={a.email} variant="outline" className="h-auto flex-wrap justify-between bg-background py-2" disabled={pending}
                onClick={() => (demoPassword ? void login(a.email, demoPassword) : setEmail(a.email))}>
                <span className="font-medium">{a.label}</span>
                <span className="text-xs text-muted-foreground">{a.email}</span>
              </Button>
            ))}
          </CardContent>
        </Card>
      </details>}
    </div>
  );
}
