import { keep, kept } from "../../../lib/keep.ts";
import type { AnswerPolicy } from "@/types/api";

/** Without openAt the exam is open at once, without dueAt it has no due time. */
export type AssignOptions = { planId: string; shuffleOptions: boolean; openAt?: string; dueAt?: string; answerPolicy: AnswerPolicy; acceptMock: boolean };
export type AssignRequest = AssignOptions & { clientRequestId: string; revision: number };

/** The server has looked for an exam of this request, found none and refused to make one. Anything else leaves the outcome open. */
const isRefused = (e: unknown) => [400, 404, 409].includes((e as { status?: number }).status ?? 0);

/**
 * Gives a draft to a learner so that a lost reply never makes two exams. The request is stored before it goes out and until its outcome is
 * known. Meanwhile it can only be sent again as it was, with the same id, or be dropped; also after a reload or in another tab. It is no
 * unsaved work in the sense of lib/keep: it holds no text, and signing out does not answer the question.
 */
export function assigning(accountId: string, draftId: string, post: (request: AssignRequest) => Promise<unknown>) {
  const key = `assign:${accountId}:${draftId}`;
  let here: AssignRequest | null = null; // in a browser that stores nothing

  const waiting = (): AssignRequest | null => {
    const stored = kept(key) as Partial<AssignRequest> | null;
    return typeof stored?.clientRequestId === "string" && typeof stored.planId === "string" && typeof stored.revision === "number" ? stored as AssignRequest : here;
  };
  /** Only this request: another tab may have settled it and started the next one meanwhile. */
  const drop = (requestId: string) => {
    if (waiting()?.clientRequestId !== requestId) return;
    here = null;
    keep(key, {});
  };
  const send = async (request: AssignRequest) => {
    here = keep(key, request) ? null : request;
    try {
      await post(request);
    } catch (e) {
      if (isRefused(e)) drop(request.clientRequestId);
      throw e;
    }
    drop(request.clientRequestId);
  };
  return {
    waiting,
    drop,
    start(options: AssignOptions, revision: number) {
      if (waiting()) return Promise.reject(new Error("Lần giao trước của đề này chưa có phản hồi"));
      return send({ clientRequestId: crypto.randomUUID(), revision, ...options });
    },
    again(requestId: string) {
      const request = waiting();
      return request?.clientRequestId === requestId ? send(request) : Promise.reject(new Error("Lần giao vừa gửi lại đã xong hoặc đã bỏ ở tab khác"));
    },
    /** Leaving the page would lose the request. */
    onlyHere: () => here !== null,
  };
}
