"use client";
import { useCallback, useEffect, useRef, useState } from "react";
import { api, ApiError } from "@/lib/api";
import { appNow } from "@/lib/app-time";
import { keep, kept } from "@/lib/keep";
import { choose, openSheet, received, sending, unsentAnswers, type AnswerAt, type Sheet } from "./answers";
import type { Saving } from "./composer/use-draft";
import type { AttemptView, Choice, ExamResult } from "@/types/api";

const RETRY_AFTER_MS = 5000;
/** How long the last answers may take before the attempt is closed without them; the server waits a minute after the end. */
const LAST_ANSWERS_MS = 10_000;

/** The attempt is closed on the server. Submitting again then returns its result. */
export const isOver = (e: unknown) => e instanceof ApiError && ["TIME_OVER", "ALREADY_SUBMITTED"].includes(e.code);
const isRefused = (e: unknown) => e instanceof ApiError && e.status < 500;

/**
 * The attempt in this browser. Every answer is sent as soon as it is chosen, one request at a time; what the server does not have yet is
 * kept in localStorage. Whether the learner, the clock or the server ends the attempt, onDone gets the result.
 */
// shortcut: answers given on another device show up here after a reload, refresh on focus if learners often switch devices mid-exam.
export function useAttempt(accountId: string, attempt: AttemptView, onDone: (result: ExamResult) => void) {
  const base = `/v1/assessments/exams/${attempt.examId}`;
  const key = `exam:${accountId}:${attempt.attemptId}`;
  /** Added to appNow(), gives the time of the server. */
  const [skew] = useState(() => Date.parse(attempt.now) - appNow());
  const [sheet, setSheet] = useState(() => openSheet(attempt.items, kept(key)));
  const now = useRef(sheet); // what the next request starts from; React may render later
  const [saving, setSaving] = useState<Saving>({ kind: "saved", at: null });
  const [over, setOver] = useState(false);
  const [overError, setOverError] = useState<Error | null>(null);
  const sendingNow = useRef<Promise<boolean> | null>(null);
  const submitting = useRef<Promise<void> | null>(null);
  const retry = useRef<ReturnType<typeof setTimeout>>(undefined);

  const update = useCallback((next: Sheet) => {
    now.current = next;
    keep(key, next.unsent);
    setSheet(next);
  }, [key]);

  /** Sends until nothing is left. False when something could not be sent. */
  const send = useCallback((): Promise<boolean> => {
    const run = async () => {
      for (;;) {
        const batch = unsentAnswers(now.current);
        if (batch.length === 0) return true;
        update(sending(now.current, batch));
        setSaving({ kind: "saving" });
        try {
          const reply = await api<{ saved: { position: number; version: number }[]; conflicts: AnswerAt[] }>(`${base}/answers`, { method: "PUT", body: { answers: batch } });
          update(received(now.current, batch, reply));
          setSaving({ kind: "saved", at: appNow() + skew });
        } catch (e) {
          if (isOver(e)) {
            setOver(true);
            return true;
          }
          if (isRefused(e)) setSaving({ kind: "refused", message: (e as Error).message });
          else {
            setSaving({ kind: "offline" });
            retry.current = setTimeout(() => void send(), RETRY_AFTER_MS);
          }
          return false;
        }
      }
    };
    clearTimeout(retry.current);
    return (sendingNow.current ??= run().finally(() => { sendingNow.current = null; }));
  }, [base, skew, update]);

  /** The clock and the button must not both submit: whoever comes second waits for the same request. */
  const finish = useCallback((): Promise<void> => {
    const run = async () => {
      const result = await api<ExamResult>(`${base}/submit`, { method: "POST", body: { answers: unsentAnswers(now.current) } });
      keep(key, {});
      onDone(result);
    };
    return (submitting.current ??= run().finally(() => { submitting.current = null; }));
  }, [base, key, onDone]);

  useEffect(() => {
    const online = () => void send();
    online(); // answers kept from before a reload
    window.addEventListener("online", online);
    return () => {
      clearTimeout(retry.current);
      window.removeEventListener("online", online);
    };
  }, [send]);

  useEffect(() => {
    if (!over) return;
    let again: ReturnType<typeof setTimeout>;
    let left = false;
    const go = async () => {
      clearTimeout(again);
      // An answer on its way reaches the server before or after the newer one in the submission; only one after the other keeps the newer.
      await Promise.race([send(), new Promise((done) => setTimeout(done, LAST_ANSWERS_MS))]);
      await finish().catch((e: Error) => {
        setOverError(e);
        if (!isRefused(e) && !left) again = setTimeout(go, RETRY_AFTER_MS);
      });
    };
    void go();
    window.addEventListener("online", go);
    return () => {
      left = true;
      clearTimeout(again);
      window.removeEventListener("online", go);
    };
  }, [over, finish, send]);

  const pick = useCallback((position: number, choice: Choice | null) => {
    update(choose(now.current, position, choice));
    void send();
  }, [send, update]);

  /** The learner's button. Only what the server has counts, so everything must be there first. */
  const submit = useCallback(async () => {
    if (!(await send())) throw new Error("Còn câu trả lời chưa lưu được. Kiểm tra kết nối rồi nộp lại");
    if (Object.keys(now.current.conflicts).length > 0) throw new Error("Có câu được trả lời khác nhau trên hai thiết bị. Chọn câu trả lời muốn giữ rồi nộp lại");
    await finish();
  }, [finish, send]);

  const timeUp = useCallback(() => setOver(true), []);
  return { sheet, saving, skew, over, overError, pick, submit, timeUp };
}
