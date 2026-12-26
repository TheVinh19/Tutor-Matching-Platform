"use client";
import { useCallback, useEffect, useRef, useState } from "react";
import { api, ApiError, upload } from "@/lib/api";
import { appNow } from "@/lib/app-time";
import { mergeMessages, pollDelay, stillPending, type Pending } from "@/features/care/conversation";
import type { TicketMessage } from "@/types/api";

const PAGE = 50;
const why = (e: unknown) => !(e instanceof ApiError) ? "Mất kết nối" : e.status === 413 ? "Mỗi tệp tối đa 10 MB" : e.message;

/**
 * One conversation, asked for again every few seconds (pollDelay). Messages come after the last one seen; the rest of the answer is the
 * state of the request now. What is sent stays in pending until the server lists it, so a lost answer can be sent again with the same clientId.
 */
export function useThread<V extends { messages: TicketMessage[] }>(id: string, { staff = false, reads }: { staff?: boolean; reads: (view: V) => boolean }) {
  const [view, setView] = useState<V | null>(null);
  const [messages, setMessages] = useState<TicketMessage[]>([]);
  const [pending, setPending] = useState<Pending[]>([]);
  const [error, setError] = useState<ApiError | null>(null);
  const [more, setMore] = useState(false);
  const cursor = useRef<number | null>(null);
  const latest = useRef(0);
  const errors = useRef(0);
  const active = useRef(0);
  const timer = useRef<ReturnType<typeof setTimeout>>(undefined);
  const queue = useRef(Promise.resolve());
  const marked = useRef(0);
  const gone = useRef(false);

  const poll = useCallback(async () => {
    clearTimeout(timer.current);
    if (gone.current) return; // a message sent before leaving the page may finish after it
    // Only the last look counts. The one it overtakes moved no cursor, so nothing is missed.
    const look = ++latest.current;
    let full = false;
    try {
      const next = await api<V>(`/v1/care/tickets/${id}/messages${cursor.current === null ? "" : `?after=${cursor.current}`}`);
      if (look !== latest.current) return;
      full = next.messages.length === PAGE;
      if (cursor.current === null) setMore(full);
      if (next.messages.length > 0) {
        active.current = Date.now();
        cursor.current = next.messages[next.messages.length - 1].id;
        setMessages((old) => mergeMessages(old, next.messages));
        setPending((old) => stillPending(old, next.messages));
      }
      setView(next);
      setError(null);
      errors.current = 0;
    } catch (e) {
      if (look !== latest.current) return;
      setError(e instanceof ApiError ? e : new ApiError(0, "OFFLINE", "Mất kết nối"));
      // 403 is not the end: the request may be handed to this staff member later.
      if (e instanceof ApiError && [401, 404].includes(e.status)) return;
      errors.current++;
    }
    const delay = full ? 0 : pollDelay({ hidden: document.hidden, staff, errors: errors.current, quietMs: Date.now() - active.current });
    if (delay !== null) timer.current = setTimeout(() => void poll(), delay);
  }, [id, staff]);

  useEffect(() => {
    gone.current = false;
    active.current = Date.now();
    void poll();
    const shown = () => { if (!document.hidden) void poll(); };
    document.addEventListener("visibilitychange", shown);
    return () => {
      document.removeEventListener("visibilitychange", shown);
      gone.current = true;
      latest.current++;
      clearTimeout(timer.current);
    };
  }, [poll]);

  const last = messages[messages.length - 1]?.id ?? 0;
  const mayRead = view !== null && reads(view);
  useEffect(() => {
    if (!mayRead || last <= marked.current || document.hidden) return;
    marked.current = last;
    // Only the unread count depends on it; the next message sends it again.
    api(`/v1/care/tickets/${id}/read`, { method: "POST", body: { lastId: last } }).catch(() => { marked.current = 0; });
  }, [id, last, mayRead, view]);

  /** One after another, so that messages arrive in the order they were written. */
  const deliver = (p: Pending) => {
    queue.current = queue.current.then(async () => {
      try {
        if (p.file) {
          const form = new FormData();
          form.append("clientId", p.clientId);
          form.append("file", p.file);
          await upload(`/v1/care/tickets/${id}/files`, form);
        } else {
          await api(`/v1/care/tickets/${id}/messages`, { method: "POST", body: { clientId: p.clientId, body: p.body, waitForUser: p.waitForUser ?? false } });
        }
        await poll();
      } catch (e) {
        setPending((all) => all.map((x) => (x.clientId === p.clientId ? { ...x, error: why(e) } : x)));
        void poll(); // the request may have changed: closed, or handed to somebody else
      }
    });
  };
  const add = (p: Omit<Pending, "clientId" | "at">) => {
    const made = { ...p, clientId: crypto.randomUUID(), at: new Date(appNow()).toISOString() };
    setPending((all) => [...all, made]);
    deliver(made);
  };

  return {
    view, messages, pending, error, more, poll,
    send: (body: string, waitForUser?: boolean) => add({ body, waitForUser }),
    sendFiles: (files: File[]) => files.forEach((file) => add({ body: file.name, file })),
    retry: (p: Pending) => {
      setPending((all) => all.map((x) => (x.clientId === p.clientId ? { ...x, error: undefined } : x)));
      deliver(p);
    },
    drop: (p: Pending) => setPending((all) => all.filter((x) => x.clientId !== p.clientId)),
    loadOlder: async () => {
      const page = (await api<V>(`/v1/care/tickets/${id}/messages?before=${messages[0].id}`)).messages;
      setMessages((old) => mergeMessages(old, page));
      setMore(page.length === PAGE);
    },
  };
}
