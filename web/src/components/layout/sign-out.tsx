"use client";
import { useState } from "react";
import { ErrorBox, useAction } from "@/components/common";
import { Modal } from "@/components/modal";
import { Button } from "@/components/ui/button";
import { unsaved } from "@/lib/keep";
import { logout } from "@/lib/logout";

/**
 * Signing out also removes work of this account that only this browser has, so it asks first when there is some. to: the page to go to.
 * Render dialog somewhere on the page; focusAfter: what gets the focus back when the person stays.
 */
export function useSignOut(accountId: string, { to, focusAfter }: { to?: string; focusAfter: () => HTMLElement | null }) {
  const [asking, setAsking] = useState<"UNSAVED" | "FAILED" | null>(null);
  const { run, pending, error } = useAction();
  const leave = () => run(() => logout(accountId, to));
  const stay = () => setAsking(null);
  return {
    pending,
    signOut: async () => { if (unsaved(accountId)) setAsking("UNSAVED"); else if (!(await leave())) setAsking("FAILED"); },
    dialog: (
      <Modal title={asking === "FAILED" ? "Chưa đăng xuất được" : "Còn thay đổi chưa lưu"} open={asking !== null} onClose={stay} focusAfter={focusAfter}>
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
    ),
  };
}
