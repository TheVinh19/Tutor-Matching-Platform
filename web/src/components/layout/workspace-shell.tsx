"use client";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { Bell, Menu, X } from "lucide-react";
import { Badge } from "@/components/ui/badge";
import { AccountMenu } from "@/components/layout/account-menu";
import { DemoClockBar } from "@/components/layout/demo-clock-bar";
import { activeHref } from "@/components/layout/active-href";
import { Logo } from "@/components/layout/logo";
import { NAV, NOTIFICATIONS_HREF, ROLE_LABEL } from "@/components/layout/nav-config";
import type { Role, Session } from "@/lib/session";
import { DutyProvider, useDuty } from "@/features/care/duty";
import { UnreadProvider, useUnread } from "@/features/notifications/unread";
import { pollUnread } from "@/features/notifications/unread-poll";
import { AssistantChat } from "@/features/ai/assistant-chat";
import { api } from "@/lib/api";
import { cn } from "@/lib/utils";

/** Requests to answer or to pay for: asked again every half minute, and at once on another page, where one may just have been answered. */
function useWaitingRequests(on: boolean, pathname: string) {
  const [waiting, setWaiting] = useState(0);
  useEffect(() => {
    if (!on) return;
    const poll = pollUnread(async (signal) => (await api<{ waiting: number }>("/v1/bookings/plans/me/waiting-count", { signal })).waiting, setWaiting);
    return () => poll.stop();
  }, [on, pathname]);
  return waiting;
}

function SideNav({ role, label, onNavigate }: { role: Role; label: string; onNavigate?: () => void }) {
  const groups = NAV[role];
  const { counts, cases } = useDuty();
  const pathname = usePathname();
  const requests = useWaitingRequests(role === "LEARNER" || role === "TUTOR", pathname);
  const waiting: Record<string, number> = {
    "/support/tickets": counts ? counts.queue + counts.mine : 0, "/support/cases": cases ?? 0, "/learner/requests": requests, "/tutor/requests": requests,
  };
  const active = activeHref(pathname, groups.flatMap((g) => g.items.map((i) => i.href)));
  return (
    <nav aria-label={label} className="grid content-start gap-0.5 p-3">
      {groups.map((g) => (
        <div key={g.title} className="grid gap-0.5">
          <p className="px-3 pt-4 pb-1 text-[11px] font-semibold tracking-wider text-muted-foreground uppercase">{g.title}</p>
          {g.items.map(({ href, label: text, icon: Icon }) => (
            <Link key={href} href={href} onClick={onNavigate} aria-current={href === active ? "page" : undefined}
              className={cn("flex items-center gap-3 rounded-lg px-3 py-2 text-sm font-medium outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring",
                href === active ? "bg-accent text-primary hover:bg-accent" : "text-heading")}>
              <Icon className="size-4.5 shrink-0" aria-hidden /> <span className="min-w-0 flex-1">{text}</span>
              {waiting[href] > 0 && <Badge aria-label={`${waiting[href]} việc đang chờ`}>{waiting[href]}</Badge>}
            </Link>
          ))}
        </div>
      ))}
    </nav>
  );
}

function BellLink({ href }: { href: string }) {
  const { unread } = useUnread();
  return (
    <Link href={href} aria-label={unread ? `Thông báo, ${unread} chưa đọc` : "Thông báo"}
      className="relative flex size-10 items-center justify-center rounded-full text-heading hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none">
      <Bell className="size-5" aria-hidden />
      {!!unread && <span aria-hidden className="absolute top-0.5 right-0 flex h-4.5 min-w-4.5 items-center justify-center rounded-full bg-primary px-1 text-[11px] font-semibold text-primary-foreground tabular-nums">{unread > 99 ? "99+" : unread}</span>}
    </Link>
  );
}

export function WorkspaceShell({ accountId, email, role, children }: Pick<Session, "accountId" | "email" | "role"> & { children: React.ReactNode }) {
  const [open, setOpen] = useState(false);
  const toggle = useRef<HTMLButtonElement>(null);
  /** Not for a key pressed in the account menu, which React also sends through here. */
  const onKeyDown = (e: React.KeyboardEvent) => {
    if (e.key !== "Escape" || !open || !e.currentTarget.contains(e.target as Node)) return;
    setOpen(false);
    toggle.current?.focus();
  };
  const notifications = NOTIFICATIONS_HREF[role];
  const asks = role === "LEARNER" || role === "TUTOR";
  const wide = /^\/support\/tickets$|^\/tutor\/homework\/[^/]+\/submissions\//.test(usePathname()); // three columns
  return (
    <DutyProvider on={role === "SUPPORT"}>
    <UnreadProvider key={accountId} on={asks}>
    <div className="min-h-screen bg-page lg:grid lg:grid-cols-[240px_1fr]">
      <aside className="sticky top-0 hidden h-screen flex-col border-r bg-white lg:flex">
        <div className="flex h-14 shrink-0 items-center border-b px-4"><Logo /></div>
        <div className="flex-1 overflow-y-auto"><SideNav role={role} label="Điều hướng chính" /></div>
        <p className="m-3 rounded-lg bg-muted px-3 py-2 text-xs text-muted-foreground">Vai trò: <span className="font-semibold text-heading">{ROLE_LABEL[role]}</span></p>
      </aside>
      <div className="flex min-w-0 flex-col">
        <header onKeyDown={onKeyDown} className="sticky top-0 z-30 flex h-14 items-center gap-3 border-b bg-white px-4 md:px-6">
          <button ref={toggle} type="button" className="flex size-10 shrink-0 items-center justify-center rounded-lg text-heading hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring focus-visible:outline-none lg:hidden"
            aria-label={open ? "Đóng menu" : "Mở menu"} aria-expanded={open} aria-controls="workspace-nav-mobile" onClick={() => setOpen(!open)}>
            {open ? <X aria-hidden /> : <Menu aria-hidden />}
          </button>
          <div className="-m-1 min-w-0 overflow-hidden p-1 lg:hidden"><Logo /></div>
          <div className="ml-auto flex shrink-0 items-center gap-2">
            {notifications && (
              <BellLink href={notifications} />
            )}
            <AccountMenu accountId={accountId} email={email} role={role} />
          </div>
          {/* Hangs from the header, so it is in view however far the page was scrolled. */}
          {open && (
            <div id="workspace-nav-mobile" className="absolute inset-x-0 top-full max-h-[calc(100dvh-3.5rem)] overflow-y-auto border-b bg-white shadow-[0_12px_24px_rgb(29_59_83/0.12)] lg:hidden">
              <SideNav role={role} label="Điều hướng chính (di động)" onNavigate={() => setOpen(false)} />
            </div>
          )}
        </header>
        <DemoClockBar />
        <main className={cn("min-w-0 flex-1 px-4 py-6 md:px-6 lg:px-8", asks && "pb-24")}><div className={cn(!wide && "mx-auto max-w-6xl")}>{children}</div></main>
      </div>
      {asks && <AssistantChat role={role} />}
    </div>
    </UnreadProvider>
    </DutyProvider>
  );
}
