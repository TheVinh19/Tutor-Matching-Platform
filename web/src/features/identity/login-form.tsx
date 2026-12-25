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
import { GoogleLogin } from "./google-login";

const DEMO_ACCOUNTS = [
  { email: "admin@demo.giasu.vn", label: "Quản trị viên" },
  { email: "support@demo.giasu.vn", label: "Nhân viên CSKH" },
  { email: "tutor1@demo.giasu.vn", label: "Gia sư 1 · đã duyệt" },
  { email: "tutor2@demo.giasu.vn", label: "Gia sư 2 · chờ duyệt" },
  { email: "learner1@demo.giasu.vn", label: "Học sinh 1 · có lịch" },
  { email: "learner2@demo.giasu.vn", label: "Học sinh 2 · trống" },
];

/** Only same-site relative paths, so ?next= cannot redirect to another site. */
function safeNext(next: string | null) {
  return next && next.startsWith("/") && !next.startsWith("//") ? next : null;
}

/** inDialog: the header popup (h2, two columns); next overrides ?next, e.g. the page the popup was opened on. */
export function LoginForm({ demoPassword, googleClientId, inDialog, next: nextOverride }: {
  demoPassword: string | null; googleClientId?: string; inDialog?: boolean; next?: string;
}) {
  const params = useSearchParams();
  const next = safeNext(nextOverride ?? params.get("next"));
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
    <div className={inDialog ? "grid gap-4 md:grid-cols-2" : "grid gap-6"}>
      <Card>
        <CardHeader>
          <CardTitle><Heading className="text-2xl font-bold text-heading">Đăng nhập</Heading></CardTitle>
          <CardDescription>Dùng tên đăng nhập hoặc email và mật khẩu của bạn.</CardDescription>
        </CardHeader>
        <CardContent>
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
            <p className="text-center text-sm text-muted-foreground">
              Chưa có tài khoản? <Link href="/register" className="font-medium text-primary hover:underline">Đăng ký</Link>
            </p>
            <p className="text-center text-sm text-muted-foreground">
              {error instanceof ApiError && error.code === "ACCOUNT_RESTRICTED" ? "Tài khoản bị hạn chế?" : "Không đăng nhập được?"} <Link href="/help" className="font-medium text-primary hover:underline">Xem trợ giúp và cách liên hệ</Link>
            </p>
          </form>
          {googleClientId && <GoogleLogin clientId={googleClientId} onLogin={finishLogin} />}
        </CardContent>
      </Card>

      <Card className="border-primary/30 bg-accent/40">
        <CardHeader>
          <CardTitle className="text-xl">Tài khoản demo</CardTitle>
          <CardDescription>
            {demoPassword ? "Bấm để đăng nhập nhanh." : "Bấm để điền email, rồi nhập mật khẩu demo (DEMO_PASSWORD)."}
          </CardDescription>
        </CardHeader>
        <CardContent className="grid gap-2">
          {DEMO_ACCOUNTS.map((a) => (
            <Button key={a.email} variant="outline" className="h-auto justify-between bg-background py-2" disabled={pending}
              onClick={() => (demoPassword ? void login(a.email, demoPassword) : setEmail(a.email))}>
              <span className="font-medium">{a.label}</span>
              <span className="text-xs text-muted-foreground">{a.email}</span>
            </Button>
          ))}
        </CardContent>
      </Card>
    </div>
  );
}
