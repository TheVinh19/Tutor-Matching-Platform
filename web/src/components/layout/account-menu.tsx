"use client";
import { useEffect, useRef } from "react";
import Link from "next/link";
import { Menu } from "@base-ui/react/menu";
import { ChevronDown, LayoutDashboard, LogOut } from "lucide-react";
import { ROLE_LABEL } from "@/components/layout/nav-config";
import { Avatar } from "@/components/avatar";
import { useSignOut } from "@/components/layout/sign-out";
import { avatarOf, useMe } from "@/features/identity/use-me";
import { claimStudyPlace } from "@/features/places/study-place";
import { setPageAccount } from "@/lib/api";
import { HOME_BY_ROLE, type Session } from "@/lib/session";

const item = "flex cursor-default items-center gap-2 rounded-lg px-3 py-2 text-sm text-heading outline-none data-highlighted:bg-muted";

export function AccountMenu({ accountId, email: login, role }: Pick<Session, "accountId" | "email" | "role">) {
  useEffect(() => { setPageAccount(accountId); claimStudyPlace(accountId); }, [accountId]); // before useMe, whose first request already says it
  const { me } = useMe();
  const email = me?.email ?? login; // the session carries the login name, which is the username when there is one
  const name = me?.fullName ?? email;
  const trigger = useRef<HTMLButtonElement>(null);
  const { signOut, dialog } = useSignOut(accountId, { focusAfter: () => trigger.current });
  return (
    <>
      <Menu.Root>
        <Menu.Trigger ref={trigger} aria-label={`Tài khoản ${name}`}
          className="flex items-center gap-2 rounded-full p-0.5 pr-1 outline-none hover:bg-muted focus-visible:ring-2 focus-visible:ring-ring md:pr-2">
          <Avatar name={name} src={avatarOf(me)} className="size-9" />
          <span className="hidden max-w-40 truncate text-sm font-medium text-heading md:inline">{name}</span>
          <ChevronDown className="hidden size-4 text-muted-foreground md:block" aria-hidden />
        </Menu.Trigger>
        <Menu.Portal>
          <Menu.Positioner sideOffset={8} align="end" className="z-50">
            <Menu.Popup className="min-w-56 rounded-xl border bg-popover p-1 shadow-[0_12px_40px_rgb(29_59_83/0.12)] outline-none">
              <div className="px-3 py-2">
                <p className="truncate text-sm font-semibold text-heading">{name}</p>
                {name !== email && <p className="truncate text-xs text-muted-foreground">{email}</p>}
                <p className="text-xs text-muted-foreground">{ROLE_LABEL[role]}</p>
              </div>
              <Menu.LinkItem className={item} render={<Link href={HOME_BY_ROLE[role]} />}>
                <LayoutDashboard className="size-4" aria-hidden /> Trang của tôi
              </Menu.LinkItem>
              <Menu.Item className={item} onClick={() => void signOut()}>
                <LogOut className="size-4" aria-hidden /> Đăng xuất
              </Menu.Item>
            </Menu.Popup>
          </Menu.Positioner>
        </Menu.Portal>
      </Menu.Root>
      {dialog}
    </>
  );
}
