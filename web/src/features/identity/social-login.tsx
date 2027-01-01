"use client";
import Script from "next/script";
import { useRef, useState } from "react";
import { Button } from "@/components/ui/button";
import { googlePerson, person, type Person } from "./auth-flow";

type GoogleIdentity = {
  initialize(options: { client_id: string; callback: (result: { credential: string }) => void }): void;
  renderButton(container: HTMLElement, options: { theme: string; size: string; locale: string; width: number; text: "signin_with" | "signup_with" }): void;
};

type FacebookProfile = { name?: string; email?: string; picture?: { data?: { url?: string; is_silhouette?: boolean } } };
type Facebook = {
  init(options: { appId: string; version: string; xfbml: boolean }): void;
  login(callback: (response: { authResponse?: { accessToken: string } }) => void, options: { scope: string; auth_type?: "rerequest" }): void;
  api(path: string, params: { fields: string }, callback: (response: FacebookProfile) => void): void;
  __buffer?: unknown;
};

export type Provider = "google" | "facebook";
/** load: who this is, asked only when a step shows it. */
export type SocialAccount = { provider: Provider; token: string; load: () => Promise<Person> };

const PROFILE_WAIT = 5000;
const ZOOM = 1.25;
/** Facebook does not say when it fails to answer, so the step goes on without a name after a while. */
const facebookPerson = (sdk: Facebook) => new Promise<Person>((done) => {
  window.setTimeout(() => done({}), PROFILE_WAIT);
  sdk.api("/me", { fields: "name,picture,email" }, ({ name, email, picture }) =>
    done(person({ name, email, picture: picture?.data?.is_silhouette ? undefined : picture?.data?.url })));
});

/**
 * The Google and Facebook buttons. They only fetch a token; what happens with it is up to onAccount. Google keeps the first onAccount,
 * so mount again when it changes. */
export function SocialLogin({ clientId, appId, creating, needsEmail, onAccount }: {
  clientId?: string; appId?: string; creating: boolean;
  /** Facebook gave no email: offer to ask for that permission again. */
  needsEmail: boolean; onAccount: (account: SocialAccount) => void;
}) {
  const container = useRef<HTMLDivElement>(null);
  const [facebook, setFacebook] = useState<Facebook>();
  const [notice, setNotice] = useState("");

  function renderButton() {
    const google = (window as Window & { google?: { accounts: { id: GoogleIdentity } } }).google;
    if (!clientId || !google || !container.current) return;
    google.accounts.id.initialize({
      client_id: clientId,
      callback: ({ credential }) => onAccount({ provider: "google", token: credential, load: async () => googlePerson(credential) }),
    });
    // Not "large": Google would then show the name and email of the last account on the button, for anyone at this browser to read.
    // "medium" is 32px high, so the box around it is zoomed to 40px.
    google.accounts.id.renderButton(container.current, {
      theme: "outline", size: "medium", locale: "vi", width: Math.min(400, Math.floor(container.current.parentElement!.offsetWidth / ZOOM)), text: creating ? "signup_with" : "signin_with",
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

  function startFacebook(again = false) {
    if (!facebook) return;
    setNotice("");
    facebook.login(({ authResponse }) => {
      if (authResponse?.accessToken) onAccount({ provider: "facebook", token: authResponse.accessToken, load: () => facebookPerson(facebook) });
      else setNotice("Bạn đã hủy đăng nhập Facebook hoặc chưa cấp quyền. Hãy bấm lại nút Facebook, hoặc dùng email và mật khẩu.");
    }, { scope: "public_profile,email", ...(again && { auth_type: "rerequest" }) });
  }

  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-3">
      {needsEmail && <Button type="button" variant="outline" disabled={!facebook} onClick={() => startFacebook(true)}>Cấp quyền email</Button>}
      {clientId ? <>
        <Script src="https://accounts.google.com/gsi/client" onReady={renderButton} onError={() => setNotice("Không tải được Google. Hãy tải lại trang, hoặc dùng email và mật khẩu.")} />
        <div ref={container} className="flex min-h-8 justify-center" style={{ zoom: ZOOM }} />
      </> : <Button disabled variant="outline" className="h-11 w-full gap-3">
        <span aria-hidden className="text-xl font-bold text-[#3869bc]">G</span>{creating ? "Đăng ký" : "Đăng nhập"} với Google
      </Button>}
      {appId && <Script src="https://connect.facebook.net/vi_VN/sdk.js" onReady={initFacebook}
        onError={() => setNotice("Không tải được Facebook. Hãy tải lại trang, hoặc dùng email và mật khẩu.")} />}
      <Button type="button" disabled={!facebook} onClick={() => startFacebook()}
        className="h-11 w-full gap-3 bg-[#1664ce] text-white hover:bg-[#1256b3]">
        <span aria-hidden className="text-2xl font-bold">f</span>{creating ? "Đăng ký" : "Đăng nhập"} với Facebook
      </Button>
      {(!clientId || !appId) && <p className="text-center text-xs text-muted-foreground">
        {(!clientId && !appId) ? "Google và Facebook" : !clientId ? "Google" : "Facebook"} chưa được cấu hình.
      </p>}
      {notice && <p role="status" className="text-sm">{notice}</p>}
    </div>
  );
}
