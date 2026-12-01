"use client";
import Script from "next/script";
import { useRef, useState } from "react";
import { Button } from "@/components/ui/button";
import { ErrorBox, useAction } from "@/components/common";
import { ApiError } from "@/lib/api";
import { postAuth } from "./auth-client";

type GoogleIdentity = {
  initialize(options: { client_id: string; callback: (result: { credential: string }) => void }): void;
  renderButton(container: HTMLElement, options: { theme: string; size: string; locale: string }): void;
};

export function GoogleLogin({ clientId, onLogin }: { clientId: string; onLogin: (home: string) => void }) {
  const container = useRef<HTMLDivElement>(null);
  const [credential, setCredential] = useState("");
  const [loadFailed, setLoadFailed] = useState(false);
  const { pending, error, run } = useAction();

  function signIn(token: string, role?: "TUTOR" | "LEARNER") {
    void run(async () => {
      try {
        const session = await postAuth<{home: string}>("/auth/google", { credential: token, role });
        onLogin(role === "TUTOR" && session.home === "/tutor" ? "/tutor/profile" : session.home);
      } catch (err) {
        if (err instanceof ApiError && err.code === "ROLE_REQUIRED") {
          setCredential(token);
          return;
        }
        setCredential("");
        throw err;
      }
    });
  }

  function renderButton() {
    const google = (window as Window & { google?: { accounts: { id: GoogleIdentity } } }).google;
    if (!google || !container.current) {
      setLoadFailed(true);
      return;
    }
    google.accounts.id.initialize({ client_id: clientId, callback: ({ credential }) => signIn(credential) });
    google.accounts.id.renderButton(container.current, { theme: "outline", size: "large", locale: "vi" });
  }

  return (
    <div className="mt-4 grid gap-2 border-t pt-4">
      <Script src="https://accounts.google.com/gsi/client" onReady={renderButton} onError={() => setLoadFailed(true)} />
      <div ref={container} hidden={!!credential || pending} />
      {pending && <p role="status" className="text-sm">Đang đăng nhập với Google…</p>}
      {loadFailed && <p role="status" className="text-sm">Không tải được nút Google. Bạn có thể tải lại trang để thử lại.</p>}
      {credential && <fieldset disabled={pending} className="flex gap-2">
        <legend className="mb-2 text-sm font-medium">Chọn vai trò để tạo tài khoản Google</legend>
        <Button type="button" variant="outline" onClick={() => signIn(credential, "LEARNER")}>Học sinh</Button>
        <Button type="button" variant="outline" onClick={() => signIn(credential, "TUTOR")}>Gia sư</Button>
      </fieldset>}
      <ErrorBox error={error} />
    </div>
  );
}
