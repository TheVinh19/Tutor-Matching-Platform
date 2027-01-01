"use client";
import { Suspense, useState } from "react";
import { Dialog } from "@base-ui/react/dialog";
import { X } from "lucide-react";
import { buttonVariants } from "@/components/ui/button";
import { LoginForm, type LoginStep } from "@/features/identity/login-form";

/** "Đăng nhập" button that opens the login form in a popup; /login stays for redirects from protected pages. */
export function LoginDialog({ demoPassword, facebookAppId, googleClientId, next }: { demoPassword: string | null; facebookAppId?: string; googleClientId?: string; next?: string | null }) {
  const [open, setOpen] = useState(false);
  const [step, setStep] = useState<LoginStep>({ locked: false });
  return (
    <Dialog.Root open={open} disablePointerDismissal={step.locked} onOpenChange={(wanted) => {
      if (!wanted && step.leaveTo) window.location.href = step.leaveTo;
      else setOpen(wanted);
    }}>
      <Dialog.Trigger className={buttonVariants({ variant: "outline" })}>Đăng nhập</Dialog.Trigger>
      <Dialog.Portal>
        <Dialog.Backdrop className="fixed inset-0 z-40 bg-navy/60 backdrop-blur-sm transition-opacity duration-200 data-ending-style:opacity-0 data-starting-style:opacity-0" />
        <Dialog.Popup className="fixed top-1/2 left-1/2 z-50 max-h-[90vh] w-[calc(100%-2rem)] max-w-[460px] -translate-x-1/2 -translate-y-1/2 overflow-y-auto [scrollbar-gutter:stable_both-edges] rounded-2xl bg-card p-5 pt-11 shadow-[0_12px_40px_rgb(29_59_83/0.25)] outline-none transition-all duration-200 data-ending-style:scale-95 data-ending-style:opacity-0 data-starting-style:scale-95 data-starting-style:opacity-0 sm:p-8 sm:pt-11">
          <Dialog.Title className="sr-only">Đăng nhập hoặc đăng ký</Dialog.Title>
          <Dialog.Close aria-label="Đóng"
            className="absolute top-3 right-3 flex size-9 items-center justify-center rounded-full text-heading hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none">
            <X className="size-5" aria-hidden />
          </Dialog.Close>
          <Suspense><LoginForm demoPassword={demoPassword} facebookAppId={facebookAppId} googleClientId={googleClientId} inDialog next={next} onStep={setStep} /></Suspense>
        </Dialog.Popup>
      </Dialog.Portal>
    </Dialog.Root>
  );
}
