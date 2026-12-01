"use client";
import Link from "next/link";
import { Menu } from "@base-ui/react/menu";
import { ChevronDown, LayoutDashboard, LogOut } from "lucide-react";
import { ROLE_LABEL } from "@/components/layout/nav-config";
import { HOME_BY_ROLE, type Session } from "@/lib/session";

async function logout() {
  await fetch("/auth/logout", { method: "POST" });
  window.location.href = "/login";
}

const item = "flex cursor-default items-center gap-2 rounded-lg px-3 py-2 text-sm text-heading outline-none data-highlighted:bg-muted";

export function AccountMenu({ email, role }: Pick<Session, "email" | "role">) {
  return (
    <Menu.Root>
      <Menu.Trigger aria-label={`Tài khoản ${email}`}
        className="flex items-center gap-2 rounded-full p-0.5 pr-1 outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring md:pr-2">
        <span className="flex size-9 items-center justify-center rounded-full bg-accent font-semibold text-primary">
          {email?.charAt(0).toUpperCase() || "?"}
        </span>
        <span className="hidden max-w-40 truncate text-sm font-medium text-heading md:inline">{email}</span>
        <ChevronDown className="hidden size-4 text-muted-foreground md:block" aria-hidden />
      </Menu.Trigger>
      <Menu.Portal>
        <Menu.Positioner sideOffset={8} align="end" className="z-50">
          <Menu.Popup className="min-w-56 rounded-xl border bg-popover p-1 shadow-[0_12px_40px_rgb(29_59_83/0.12)] outline-none">
            <div className="px-3 py-2">
              <p className="truncate text-sm font-semibold text-heading">{email}</p>
              <p className="text-xs text-muted-foreground">{ROLE_LABEL[role]}</p>
            </div>
            <Menu.LinkItem className={item} render={<Link href={HOME_BY_ROLE[role]} />}>
              <LayoutDashboard className="size-4" aria-hidden /> Trang của tôi
            </Menu.LinkItem>
            <Menu.Item className={item} onClick={() => void logout()}>
              <LogOut className="size-4" aria-hidden /> Đăng xuất
            </Menu.Item>
          </Menu.Popup>
        </Menu.Positioner>
      </Menu.Portal>
    </Menu.Root>
  );
}
