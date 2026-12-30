"use client";
import Script from "next/script";
import { useRef, useState } from "react";
import { Input } from "@/components/ui/input";
import { Button } from "@/components/ui/button";
import { ErrorBox, useAction } from "@/components/common";
import { useResendWait } from "@/hooks/use-resend-wait";
import { ApiError } from "@/lib/api";
import { RoleChoice, type RegistrationRole as Role } from "./register-form";
import { postAuth } from "./auth-client";

type GoogleIdentity = {
  initialize(options: { client_id: string; callback: (result: { credential: string }) => void }): void;
  renderButton(container: HTMLElement, options: { theme: string; size: string; locale: string; width: number }): void;
};

type Facebook = {
  init(options: { appId: string; version: string; xfbml: boolean }): void;
  login(callback: (response: { authResponse?: { accessToken: string } }) => void, options: { scope: string }): void;
  __buffer?: unknown;
};

type Provider = "google" | "facebook";


export function SocialLogin({ clientId, appId, onLogin, role, onChange }: { role: Role; onChange?: (role: Role) => void; clientId?: string; appId?: string; onLogin: (home: string) => void }) {
  const container = useRef<HTMLDivElement>(null);
  const [facebook, setFacebook] = useState<Facebook>();
  const [challenge, setChallenge] = useState<{ provider: Provider; token: string; role?: Role; step: "role" | "code" }>();
  const [code, setCode] = useState("");
  const [notice, setNotice] = useState("");
  const [codeSentAt, setCodeSentAt] = useState(0);
  const resendWait = useResendWait(codeSentAt);
  const { pending, error, run } = useAction();

  function signIn(provider: Provider, token: string, role?: Role, otp?: string) {
    setNotice("");
    void run(async () => {
      try {
        const session = await postAuth<{ home: string }>(`/auth/${provider}`, { credential: token, role, ...(otp && { code: otp }) });
        onLogin(role === "TUTOR" && session.home === "/tutor" ? "/tutor/profile" : session.home);
      } catch (err) {
        if (err instanceof ApiError && (err.code === "ROLE_REQUIRED" || err.code === "FACEBOOK_CODE_REQUIRED")) {
          setChallenge({ provider, token, role, step: err.code === "ROLE_REQUIRED" ? "role" : "code" });
          setCode("");
          if (err.code === "FACEBOOK_CODE_REQUIRED") setCodeSentAt(Date.now());
          return;
        }
        if (!(err instanceof ApiError && err.code === "INVALID_CODE")) setChallenge(undefined);
        throw err;
      }
    });
  }

  function renderButton() {
    const google = (window as Window & { google?: { accounts: { id: GoogleIdentity } } }).google;
    if (!clientId || !google || !container.current) return;
    google.accounts.id.initialize({ client_id: clientId, callback: ({ credential }) => signIn("google", credential) });
    google.accounts.id.renderButton(container.current, {
      theme: "outline", size: "large", locale: "vi", width: Math.min(400, container.current.offsetWidth),
    });
  }

  function initFacebook() {
    const page = window as Window & { FB?: Facebook; fbAsyncInit?: () => void };
    const sdk = page.FB;
    if (!appId) return;
    // sdk.js first sets a stub FB (with __buffer) whose login() opens nothing, then replaces it and calls fbAsyncInit.
    if (!sdk?.login || sdk.__buffer) {
      page.fbAsyncInit = initFacebook;
      return;
    }
    sdk.init({ appId, version: "v24.0", xfbml: false });
    setFacebook(sdk);
  }

  function startFacebook() {
    if (!facebook) return;
    facebook.login(({ authResponse }) => {
      if (authResponse?.accessToken) signIn("facebook", authResponse.accessToken);
      else setNotice("Bạn đã hủy đăng nhập Facebook hoặc chưa cấp quyền.");
    }, { scope: "public_profile,email" });
  }

  return (
    <div className="mt-4 grid gap-3">
      <div className="flex items-center gap-3 text-xs text-muted-foreground">
        <span className="h-px flex-1 bg-border" />hoặc<span className="h-px flex-1 bg-border" />
      </div>
      <div hidden={!!challenge || pending}>
        {clientId ? <>
          <Script src="https://accounts.google.com/gsi/client" onReady={renderButton} onError={() => setNotice("Không tải được Google. Vui lòng tải lại trang.")} />
          <div ref={container} className="flex min-h-10 justify-center" />
        </> : <Button disabled variant="outline" className="h-11 w-full gap-3">
          <span aria-hidden className="text-xl font-bold text-[#3869bc]">G</span>Tiếp tục với Google
        </Button>}
        {appId && <Script src="https://connect.facebook.net/vi_VN/sdk.js" onReady={initFacebook}
          onError={() => setNotice("Không tải được Facebook. Vui lòng tải lại trang.")} />}
        <Button type="button" disabled={!facebook} onClick={startFacebook}
          className="mt-3 h-11 w-full gap-3 bg-[#1664ce] text-white hover:bg-[#1256b3]">
          <span aria-hidden className="text-2xl font-bold">f</span>Tiếp tục với Facebook
        </Button>
        {(!clientId || !appId) && <p className="mt-2 text-center text-xs text-muted-foreground">
          {(!clientId && !appId) ? "Google và Facebook" : !clientId ? "Google" : "Facebook"} chưa được cấu hình.
        </p>}
      </div>
      {pending && <p role="status">Đang xác thực…</p>}
      {challenge?.step === "role" && <>
        {onChange && <RoleChoice role={role} onChange={onChange} pending={pending} />}
        <Button className="h-auto min-h-10 whitespace-normal" disabled={pending} onClick={() => signIn(challenge.provider, challenge.token, role)}>
          {role === "TUTOR" ? "Tạo tài khoản gia sư" : "Tạo tài khoản học sinh"} với {challenge.provider === "google" ? "Google" : "Facebook"}
        </Button>
      </>}
      {challenge?.step === "code" && <form className="grid gap-3" onSubmit={(e) => {
        e.preventDefault();
        signIn(challenge.provider, challenge.token, challenge.role, code);
      }}>
        <label className="grid gap-2">Nhập mã 6 số gửi đến email Facebook để xác nhận liên kết với Lumi.
          <Input required inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" maxLength={6} value={code} onChange={(e) => setCode(e.target.value)} />
        </label>
        <Button type="submit" disabled={pending}>Xác nhận và đăng nhập</Button>
        <Button type="button" variant="outline" disabled={pending || resendWait > 0} onClick={() => signIn(challenge.provider, challenge.token, challenge.role)}>
          {resendWait > 0 ? `Gửi lại mã sau ${resendWait}s` : "Gửi lại mã"}
        </Button>
      </form>}
      {challenge && <Button variant="ghost" disabled={pending} onClick={() => {
        setChallenge(undefined);
        setCode("");
      }}>Quay lại</Button>}
      {notice && <p role="status" className="text-sm">{notice}</p>}
      <ErrorBox error={challenge || !(error instanceof ApiError && error.code === "INVALID_CODE") ? error : null} />
    </div>
  );
}
