"use client";
import Link from "next/link";
import { usePathname, useSearchParams } from "next/navigation";
import { useState } from "react";
import { Menu, X } from "lucide-react";
import { buttonVariants } from "@/components/ui/button";
import { AccountMenu } from "@/components/layout/account-menu";
import { LoginDialog } from "@/components/layout/login-dialog";
import { activeHref } from "@/components/layout/active-href";
import { Logo } from "@/components/layout/logo";
import { authLink } from "@/features/identity/auth-flow";
import { HOME_BY_ROLE, type Session } from "@/lib/session";
import { cn } from "@/lib/utils";

type Account = Pick<Session, "accountId" | "email" | "role"> | null;

/** loginLink: plain /login link instead of the popup (on /login and /register the popup would sit on top of the same form). */
export function PublicHeader({ account, demoPassword = null, facebookAppId, googleClientId, loginLink }: { account: Account; demoPassword?: string | null; facebookAppId?: string; googleClientId?: string; loginLink?: boolean }) {
  const pathname = usePathname();
  const params = useSearchParams();
  // Where to come back to: this page with its filters, or what a sign-in page was opened for. From the front page people go to their own area.
  const next = loginLink ? params.get("next") : pathname === "/" ? null : params.size ? `${pathname}?${params}` : pathname;
  const [open, setOpen] = useState(false);
  // Signed-in users get redirected away from /register, so the link is only for guests.
  const links: [string, string][] = [["/", "Trang chủ"], ["/tutors", "Tìm gia sư"], ...(account ? [] : [["/register?role=TUTOR", "Trở thành gia sư"] as [string, string]])];
  const active = activeHref(pathname, links.map(([href]) => href));
  const close = () => setOpen(false);

  const navLinks = (mobile: boolean) => links.map(([href, label]) => (
    <Link key={href} href={href} onClick={close} aria-current={href === active ? "page" : undefined}
      className={cn("rounded-lg px-3 py-2 text-sm font-medium hover:text-primary", href === active ? "text-primary" : "text-heading", mobile && "hover:bg-muted")}>
      {label}
    </Link>
  ));
  const actions = account ? (
    <>
      <Link href={HOME_BY_ROLE[account.role]} onClick={close} className={buttonVariants()}>Vào trang của tôi</Link>
      <AccountMenu {...account} />
    </>
  ) : (
    <>
      {/* No close() here: closing the mobile panel would unmount the popup it opens. */}
      {loginLink ? <Link href={authLink("/login", { next })} onClick={close} className={buttonVariants({ variant: "outline" })}>Đăng nhập</Link> : <LoginDialog demoPassword={demoPassword} facebookAppId={facebookAppId} googleClientId={googleClientId} next={next} />}
      <Link href={authLink("/register", { next })} onClick={close} className={buttonVariants()}>Đăng ký</Link>
    </>
  );

  return (
    <header className="sticky top-0 z-30 border-b bg-white/95 backdrop-blur">
      <div className="mx-auto flex h-16 max-w-6xl items-center gap-6 px-4">
        <Logo />
        <nav aria-label="Điều hướng chính" className="hidden gap-1 md:flex">{navLinks(false)}</nav>
        <div className="ml-auto hidden items-center gap-2 md:flex">{actions}</div>
        <button type="button" className="ml-auto flex size-10 items-center justify-center rounded-lg text-heading hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none md:hidden"
          aria-label={open ? "Đóng menu" : "Mở menu"} aria-expanded={open} aria-controls="public-menu" onClick={() => setOpen(!open)}>
          {open ? <X aria-hidden /> : <Menu aria-hidden />}
        </button>
      </div>
      {open && (
        <div id="public-menu" className="grid gap-1 border-t px-4 py-3 md:hidden">
          <nav aria-label="Điều hướng chính (di động)" className="grid gap-1">{navLinks(true)}</nav>
          <div className="mt-2 flex flex-wrap items-center gap-2">{actions}</div>
        </div>
      )}
    </header>
  );
}
