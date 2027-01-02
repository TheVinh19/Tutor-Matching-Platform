"use client";
import { useEffect, useState } from "react";
import { api } from "@/lib/api";
import { appNow } from "@/lib/app-time";
import { keep, kept } from "@/lib/keep";
import { openSheet, wire } from "./answers";
import { attemptSync, type AttemptState } from "./attempt-sync";
import type { AttemptView, ExamResult } from "@/types/api";

/**
 * The attempt in this browser. What the server does not have yet is kept in localStorage. Whether the learner, the clock or the server ends
 * the attempt, onDone gets the result.
 */
// shortcut: answers given on another device show up here after a reload, refresh on focus if learners often switch devices mid-exam.
/** times: how long each question was looked at, which goes along with every answer. */
export function useAttempt(accountId: string, attempt: AttemptView, onDone: (result: ExamResult) => void, times: () => object) {
  /** Added to appNow(), gives the time of the server. */
  const [skew] = useState(() => Date.parse(attempt.now) - appNow());
  const [state, setState] = useState<AttemptState>(() => ({
    sheet: openSheet(attempt.items, kept(`exam:${accountId}:${attempt.attemptId}`)), saving: { kind: "saved", at: null }, over: false, overError: null,
  }));
  const [travel] = useState(() => wire(attempt.items));
  const path = `/v1/assessments/exams/${attempt.examId}/attempts/${attempt.attemptId}`;
  const [sync] = useState(() => attemptSync<ExamResult>({
    sheet: state.sheet,
    save: async (answers, signal) => travel.in(await api(`${path}/answers`, { method: "PUT", body: { answers: travel.out(answers), times: times() }, signal })),
    submit: (answers, signal) => api(`${path}/submit`, { method: "POST", body: { answers: travel.out(answers), times: times() }, signal }),
    now: () => appNow() + skew,
    deadline: Date.parse(attempt.deadlineAt),
    keep: (unsent) => keep(`exam:${accountId}:${attempt.attemptId}`, unsent),
    show: setState,
    done: onDone,
  }));

  useEffect(() => {
    const stop = sync.start();
    window.addEventListener("online", sync.online);
    return () => {
      stop();
      window.removeEventListener("online", sync.online);
    };
  }, [sync]);

  return { ...state, skew, pick: sync.pick, submit: sync.submit, timeUp: sync.timeUp };
}
