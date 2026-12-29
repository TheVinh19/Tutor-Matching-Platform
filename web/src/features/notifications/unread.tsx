"use client";
import { createContext, useCallback, useContext, useEffect, useState } from "react";
import { api } from "@/lib/api";

type Unread = { /** null until it is known. */ unread: number | null; setUnread: (count: number) => void; refresh: () => void };
const UnreadContext = createContext<Unread>({ unread: null, setUnread: () => {}, refresh: () => {} });
export const useUnread = () => useContext(UnreadContext);

/** One number of unread notices for the bell and the notices page, asked again once a minute and when the tab comes back. */
export function UnreadProvider({ on, children }: { on: boolean; children: React.ReactNode }) {
  const [unread, setUnread] = useState<number | null>(null);
  const refresh = useCallback(() => { api<number>("/v1/notifications/me/unread-count").then(setUnread, () => {}); }, []);
  useEffect(() => {
    if (!on) return;
    refresh();
    const timer = setInterval(refresh, 60_000);
    const back = () => { if (document.visibilityState === "visible") refresh(); };
    document.addEventListener("visibilitychange", back);
    return () => { clearInterval(timer); document.removeEventListener("visibilitychange", back); };
  }, [on, refresh]);
  return <UnreadContext value={{ unread, setUnread, refresh }}>{children}</UnreadContext>;
}
