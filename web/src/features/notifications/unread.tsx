"use client";
import { createContext, useCallback, useContext, useEffect, useRef, useState } from "react";
import { api } from "@/lib/api";
import { pollUnread } from "./unread-poll";

type Unread = { /** null until it is known. */ unread: number | null; setUnread: (count: number) => void };
const UnreadContext = createContext<Unread>({ unread: null, setUnread: () => {} });
export const useUnread = () => useContext(UnreadContext);

/** One number of unread notices for the bell and the notices page. Give it the account as key: another one starts from nothing. */
export function UnreadProvider({ on, children }: { on: boolean; children: React.ReactNode }) {
  const [unread, show] = useState<number | null>(null);
  const poll = useRef<ReturnType<typeof pollUnread> | null>(null);
  useEffect(() => {
    if (!on) return;
    const own = poll.current = pollUnread((signal) => api<number>("/v1/notifications/me/unread-count", { signal }), show);
    return () => own.stop();
  }, [on]);
  const setUnread = useCallback((count: number) => poll.current?.set(count), []);
  return <UnreadContext value={{ unread, setUnread }}>{children}</UnreadContext>;
}
