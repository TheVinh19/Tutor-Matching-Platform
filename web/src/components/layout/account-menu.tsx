"use client";
import { useRef, useState } from "react";
import Link from "next/link";
import { Menu } from "@base-ui/react/menu";
import { ChevronDown, LayoutDashboard, LogOut } from "lucide-react";
import { Button } from "@/components/ui/button";
import { ErrorBox, useAction } from "@/components/common";
import { ROLE_LABEL } from "@/components/layout/nav-config";
import { Modal } from "@/components/modal";
import { unsaved } from "@/lib/keep";
import { logout } from "@/lib/logout";
import { HOME_BY_ROLE, type Session } from "@/lib/session";

const item = "flex cursor-default items-center gap-2 rounded-lg px-3 py-2 text-sm text-heading outline-none data-highlighted:bg-muted";

/** Signing out also removes work of this account that only this browser has, so it asks first when there is some. */
export function AccountMenu({ accountId, email, role }: Pick<Session, "accountId" | "email" | "role">) {
  const [asking, setAsking] = useState<"UNSAVED" | "FAILED" | null>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  const { run, pending, error } = useAction();
  const leave = () => run(() => logout(accountId));
  const stay = () => setAsking(null);
  return (
    <>
      <Menu.Root>
        <Menu.Trigger ref={trigger} aria-label={`Tài khoản ${email}`}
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
              <Menu.Item className={item} onClick={async () => { if (unsaved(accountId)) setAsking("UNSAVED"); else if (!(await leave())) setAsking("FAILED"); }}>
                <LogOut className="size-4" aria-hidden /> Đăng xuất
              </Menu.Item>
            </Menu.Popup>
          </Menu.Positioner>
        </Menu.Portal>
      </Menu.Root>
      <Modal title={asking === "FAILED" ? "Chưa đăng xuất được" : "Còn thay đổi chưa lưu"} open={asking !== null} onClose={stay} focusAfter={() => trigger.current}>
        <div className="grid gap-4 text-sm">
          {asking === "UNSAVED" && <p>Một số thay đổi trong đề hoặc bài làm chưa gửi được lên máy chủ. Đăng xuất bây giờ thì phần đó bị xóa khỏi trình duyệt này và không lấy lại được.</p>}
          <ErrorBox error={error} />
          <div className="flex flex-wrap gap-2">
            <Button autoFocus onClick={stay}>Ở lại</Button>
            {asking === "UNSAVED"
              ? <Button variant="destructive" disabled={pending} onClick={() => void leave()}>Đăng xuất và bỏ thay đổi</Button>
              : <Button variant="outline" disabled={pending} onClick={() => { if (unsaved(accountId)) setAsking("UNSAVED"); else void leave(); }}>Thử lại</Button>}
          </div>
        </div>
      </Modal>
    </>
  );
}
