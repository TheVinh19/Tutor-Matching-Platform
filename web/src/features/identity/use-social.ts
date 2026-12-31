"use client";
import { useEffect, useRef, useState } from "react";
import { ApiError } from "@/lib/api";
import { signOut } from "@/lib/logout";
import type { Role } from "@/lib/session";
import { postAuth } from "./auth-client";
import type { NewRole, Person } from "./auth-flow";
import type { SocialAccount } from "./social-login";

/** role: only once the person has pressed "Tạo tài khoản", because the backend creates an account when it gets one. */
type Attempt = SocialAccount & { person?: Person; role?: NewRole; /** Take the picture over as the avatar of a new learner. */ usePicture?: boolean };
type Known = Attempt & { person: Person };
export type SocialStep =
  | { at: "form" }
  | { at: "waiting"; account: SocialAccount }
  | { at: "confirm"; account: Known; role: NewRole }
  | { at: "code"; account: Known; sentAt: number }
  /** Signed in already, with an account of another role than the one asked for. */
  | { at: "other-role"; account: Known; wanted: NewRole; role: Role };

/**
 * Signing in with Google or Facebook, one step at a time. register: the kind of account the page offers, none when it only signs in.
 * leave: go to the page of that role; isNew when the account was made just now.
 */
export function useSocial(register: NewRole | undefined, leave: (role: Role, isNew: boolean) => void) {
  const [step, setStep] = useState<SocialStep>({ at: "form" });
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<Error | null>(null);
  const gone = useRef(false);
  /** The form is on screen and nothing was sent: only then does an answer from Google or Facebook count. */
  const idle = useRef(true);
  useEffect(() => {
    gone.current = false;
    return () => { gone.current = true; };
  }, []);

  function show(next: SocialStep, problem: Error | null = null) {
    idle.current = next.at === "form";
    setStep(next);
    setError(problem);
    setBusy(false);
  }

  async function send(attempt: Attempt, code?: string) {
    const known = async (): Promise<Known> => ({ ...attempt, person: attempt.person ?? await attempt.load() });
    const first = !attempt.person;
    setBusy(true);
    setError(null);
    try {
      const { role } = await postAuth<{ role: Role }>(`/auth/${attempt.provider}`, { credential: attempt.token, role: attempt.role, code, usePicture: attempt.usePicture });
      // The popup was closed meanwhile, but the person is signed in now: let the page show it.
      if (gone.current) return window.location.reload();
      const wanted = attempt.role ?? register;
      if (wanted && role !== wanted) {
        // Signed in already, so say it at once; Facebook may take seconds to tell the email.
        show({ at: "other-role", account: { ...attempt, person: attempt.person ?? {} }, wanted, role });
        const account = await known();
        return setStep((now) => (now.at === "other-role" && now.account.token === attempt.token ? { ...now, account } : now));
      }
      leave(role, attempt.role === role);
    } catch (e) {
      const { code: reason, status } = e instanceof ApiError ? e : { code: "", status: 0 };
      if (reason === "ROLE_REQUIRED") return show({ at: "confirm", account: { ...await known(), role: undefined }, role: attempt.role ?? register ?? "LEARNER" });
      if (reason === "FACEBOOK_CODE_REQUIRED") return show({ at: "code", account: await known(), sentAt: Date.now() });
      if (first || status === 403) return show({ at: "form" }, e as Error);
      if (status === 401) return show({ at: "form" }, new Error("Phiên xác thực đã hết hạn. Hãy chọn lại tài khoản."));
      setError(e as Error);
      setBusy(false);
    }
  }

  return {
    step, busy, error,
    start(account: SocialAccount) {
      // Facebook's own window can answer after this popup was closed, or after another account was chosen.
      if (gone.current || !idle.current) return;
      idle.current = false;
      setStep({ at: "waiting", account });
      void send(account);
    },
    create: (usePicture: boolean) => { if (step.at === "confirm") void send({ ...step.account, role: step.role, usePicture }); },
    /** Another role in place: Google or Facebook need not be asked again. */
    choose: (role: NewRole) => { if (step.at === "confirm") show({ ...step, role }); },
    enterCode: (code: string) => { if (step.at === "code") void send(step.account, code); },
    resend: () => { if (step.at === "code") void send(step.account); },
    back: () => show(step.at === "code" && step.account.role ? { at: "confirm", account: { ...step.account, role: undefined }, role: step.account.role } : { at: "form" }),
    switchAccount: async () => {
      setBusy(true);
      try {
        await signOut();
        show({ at: "form" });
      } catch (e) {
        setError(e as Error);
        setBusy(false);
      }
    },
  };
}
export type Social = ReturnType<typeof useSocial>;
