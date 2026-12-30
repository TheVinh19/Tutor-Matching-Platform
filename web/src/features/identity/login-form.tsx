"use client";
import Link from "next/link";
import { useEffect, useId, useRef, useState } from "react";
import { useSearchParams } from "next/navigation";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { ROLE_WORD } from "@/components/layout/nav-config";
import { ErrorBox, useAction } from "@/components/common";
import { ApiError } from "@/lib/api";
import type { Role } from "@/lib/session";
import { ArrowLeft, Eye, EyeOff } from "lucide-react";
import { postAuth } from "./auth-client";
import { authLink, isBooking, landing, safeNext, type NewRole } from "./auth-flow";
import { RegisterForm } from "./register-form";
import { SocialLogin } from "./social-login";
import { CodeStep, ConfirmStep, OtherRoleStep } from "./social-steps";
import { useSocial } from "./use-social";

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

type Screen = "LOGIN" | NewRole;
const TITLE: Record<Screen, string> = { LOGIN: "Đăng nhập vào Lumi", LEARNER: "Tạo tài khoản học sinh", TUTOR: "Tạo tài khoản gia sư" };
const TUTOR_STEPS = ["Tạo tài khoản", "Khai hồ sơ: môn, cấp học, khu vực", "Lumi duyệt hồ sơ rồi bạn nhận lớp"];
const PROVIDER = { google: "Google", facebook: "Facebook" };

/** What the popup must know. locked: a click outside must not lose the step. leaveTo: signed in already, so closing goes there. */
export type LoginStep = { locked: boolean; leaveTo?: string };

/**
 * Signing in and signing up, in the header popup and on /login and /register. Shows exactly one step. register: the page is a sign-up page;
 * the popup starts with signing in and changes in place.
 */
export function LoginForm({ demoPassword, facebookAppId, googleClientId, inDialog, register, next: nextOverride, onStep }: {
  demoPassword: string | null; facebookAppId?: string; googleClientId?: string; inDialog?: boolean; register?: NewRole; next?: string | null;
  onStep?: (step: LoginStep) => void;
}) {
  const params = useSearchParams();
  const next = safeNext(inDialog ? nextOverride : params.get("next"));
  const booking = isBooking(next);
  const [screen, setScreen] = useState<Screen>(register ?? "LOGIN");
  const creating = screen === "LOGIN" ? undefined : screen;
  const leave = (role: Role, isNew: boolean) => { window.location.href = landing(role, next, isNew); };
  const social = useSocial(creating, leave);
  const { step } = social;
  const [demoGroup, setDemoGroup] = useState<keyof typeof DEMO_ACCOUNTS>("Học sinh");
  const Heading = inDialog ? "h2" : "h1";
  // Unique ids: the header popup and the /login page form can be on screen together.
  const id = useId();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [remember, setRemember] = useState(false);
  const { pending, error, run } = useAction();

  const locked = step.at === "confirm" || step.at === "code" || step.at === "other-role";
  const leaveTo = step.at === "other-role" ? landing(step.role, next) : undefined;
  useEffect(() => onStep?.({ locked, leaveTo }), [onStep, locked, leaveTo]);

  // A screen reader hears the new step; the first one leaves the focus where the page or the popup puts it.
  const heading = useRef<HTMLHeadingElement>(null);
  const shown = useRef(`${screen} ${step.at}`);
  useEffect(() => {
    if (shown.current === `${screen} ${step.at}`) return;
    shown.current = `${screen} ${step.at}`;
    heading.current?.focus();
  }, [screen, step.at]);

  /** To another screen, keeping next: in place in the popup, a link on the pages. */
  const swap = (to: Screen, label: string) => {
    const style = "font-medium text-primary hover:underline";
    return inDialog ? <button type="button" className={style} onClick={() => setScreen(to)}>{label}</button>
      : <Link className={style} href={to === "LOGIN" ? authLink("/login", { next }) : authLink("/register", { next, role: to === "TUTOR" ? to : undefined })}>{label}</Link>;
  };

  const login = (loginName: string, password: string) => run(async () => {
    try {
      const data = await postAuth<{ role: Role }>("/auth/login", { login: loginName, password, remember });
      leave(data.role, false);
    } catch (err) {
      if (err instanceof ApiError && err.code === "EMAIL_NOT_VERIFIED") {
        const details = err.details as { email?: string } | null;
        window.location.href = authLink("/verify-email", { email: details?.email, next });
        return;
      }
      throw err;
    }
  });

  return (
    <div className="grid gap-4">
      <Card className={inDialog ? "rounded-none py-0 ring-0" : undefined}>
        <CardHeader className={inDialog ? "px-0" : undefined}>
          {(step.at === "confirm" || step.at === "code") && (
            <Button type="button" variant="ghost" size="sm" className="-ml-2 w-fit" disabled={social.busy} onClick={social.back}><ArrowLeft aria-hidden /> Quay lại</Button>
          )}
          <CardTitle><Heading ref={heading} tabIndex={-1} className="text-center text-xl font-bold text-heading outline-none">
            {step.at === "confirm" ? "Chào mừng bạn đến với Lumi" : step.at === "code" ? "Xác nhận email của bạn"
              : step.at === "other-role" ? `Bạn đã có tài khoản ${ROLE_WORD[step.role]}` : TITLE[screen]}
          </Heading></CardTitle>
          {step.at === "form" && screen === "LOGIN" && booking && <CardDescription className="text-center">Đăng nhập bằng tài khoản học sinh để đặt lịch. Bạn sẽ quay lại đúng gia sư đang xem.</CardDescription>}
          {step.at === "form" && screen === "LEARNER" && <CardDescription className="text-center">Dành cho học sinh và phụ huynh tìm gia sư cho con.</CardDescription>}
          {step.at === "form" && screen === "TUTOR" && (
            <ol className="mx-auto mt-1 grid list-decimal gap-1 pl-5 text-sm text-muted-foreground">{TUTOR_STEPS.map((text) => <li key={text}>{text}</li>)}</ol>
          )}
        </CardHeader>
        <CardContent className={inDialog ? "px-0" : undefined}>
          {step.at === "waiting" && <p role="status" className="py-8 text-center text-sm">Đang xác thực với {PROVIDER[step.account.provider]}…</p>}
          {step.at === "confirm" && <ConfirmStep step={step} social={social} booking={booking} />}
          {step.at === "code" && <CodeStep step={step} social={social} />}
          {step.at === "other-role" && <OtherRoleStep step={step} social={social} onContinue={() => leave(step.role, false)} />}
          {step.at === "form" && <>
            {creating ? <RegisterForm role={creating} next={next} submitLabel={TITLE[creating]} loginLink={swap("LOGIN", "Đăng nhập")} /> : (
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
                  <Link href={authLink("/forgot-password", { next })} className="font-medium text-primary hover:underline">Quên mật khẩu?</Link>
                </div>
                {!inDialog && params.get("reset") === "success" && <p role="status" className="text-sm text-heading">Đã đặt lại mật khẩu. Bạn có thể đăng nhập bằng mật khẩu mới.</p>}
                <ErrorBox error={error} />
                <Button type="submit" size="lg" disabled={pending}>{pending ? "Đang đăng nhập…" : "Đăng nhập"}</Button>
                {error && <Link href="/help" className="text-center text-sm font-medium text-primary hover:underline">Xem trợ giúp và cách liên hệ</Link>}
              </form>
            )}
            <div className="my-4 flex items-center gap-3 text-xs text-muted-foreground">
              <span className="h-px flex-1 bg-border" />hoặc<span className="h-px flex-1 bg-border" />
            </div>
            {social.error && <div className="mb-3"><ErrorBox error={social.error} /></div>}
            <SocialLogin key={screen} creating={!!creating} clientId={googleClientId} appId={facebookAppId} onAccount={social.start}
              needsEmail={social.error instanceof ApiError && social.error.code === "FACEBOOK_EMAIL_REQUIRED"} />
            <div className="mt-5 grid gap-2 text-center text-sm">
              {creating ? <>
                <p>Đã có tài khoản? {swap("LOGIN", "Đăng nhập")}</p>
                {creating === "LEARNER" ? <p>Bạn muốn trở thành gia sư? {swap("TUTOR", "Đăng ký gia sư")}</p>
                  : <p>Bạn tìm gia sư? {swap("LEARNER", "Đăng ký tài khoản học sinh")}</p>}
              </> : <p>Chưa có tài khoản? {swap("LEARNER", "Đăng ký")}</p>}
            </div>
          </>}
        </CardContent>
      </Card>
      {screen === "LOGIN" && step.at === "form" && <details className="border-t pt-3">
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
