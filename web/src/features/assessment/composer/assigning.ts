import { keep, kept } from "../../../lib/keep.ts";
import type { AnswerPolicy, OfficialRule } from "@/types/api";

/** The same for every class. variants: how many codes, 0 for the order of the draft. What is about another attempt only matters with more than one. */
export type ExamTerms = {
  maxAttempts: number; retakeBelow: number | null; retakeWaitMinutes: number; officialRule: OfficialRule; variants: number; watch: boolean;
  scorePolicy: AnswerPolicy; answerPolicy: AnswerPolicy; explanationPolicy: AnswerPolicy;
};
/** Without openAt the exam is open at once, without dueAt it has no due time. A request stored before an exam could be taken several times has the answerPolicy alone. */
export type AssignOptions = { planId: string; shuffleOptions: boolean; openAt?: string; dueAt?: string; acceptMock: boolean } & Partial<ExamTerms>;
export type AssignRequest = AssignOptions & { clientRequestId: string; revision: number };

/** The server has looked for an exam of this request, found none and refused to make one. Anything else leaves the outcome open. */
const isRefused = (e: unknown) => [400, 404, 409].includes((e as { status?: number }).status ?? 0);

const isRequest = (value: unknown): value is AssignRequest => {
  const r = value as Partial<AssignRequest> | null;
  return typeof r?.clientRequestId === "string" && typeof r.planId === "string" && typeof r.revision === "number";
};

/**
 * Gives a draft to classes, one request for each, so that a lost reply never makes two exams. A request is stored before it goes out and until
 * its outcome is known. Meanwhile it can only be sent again as it was, with the same id, or be dropped; also after a reload or in another tab.
 * It is no unsaved work in the sense of lib/keep: it holds no text, and signing out does not answer the question.
 */
export function assigning<R>(accountId: string, draftId: string, post: (request: AssignRequest) => Promise<R>) {
  const key = `assign:${accountId}:${draftId}`;
  let here: AssignRequest[] = []; // in a browser that stores nothing

  /** At most one for each class. */
  const waiting = (): AssignRequest[] => {
    const stored = kept(key);
    return [stored, ...Object.values(stored ?? {}), ...here].filter(isRequest); // one request stood there by itself before it could be several classes
  };
  const store = (requests: AssignRequest[]) => { here = keep(key, Object.fromEntries(requests.map((r) => [r.planId, r]))) ? [] : requests; };
  /** Only this request: another tab may have settled it and started the next one meanwhile. */
  const drop = (requestId: string) => {
    const all = waiting(), rest = all.filter((r) => r.clientRequestId !== requestId);
    if (rest.length < all.length) store(rest);
  };
  const send = async (request: AssignRequest) => {
    store([...waiting().filter((r) => r.planId !== request.planId), request]);
    let made: R;
    try {
      made = await post(request);
    } catch (e) {
      if (isRefused(e)) drop(request.clientRequestId);
      throw e;
    }
    drop(request.clientRequestId);
    return made;
  };
  return {
    waiting,
    drop,
    start(options: AssignOptions, revision: number): Promise<R> {
      if (waiting().some((r) => r.planId === options.planId)) return Promise.reject(new Error("Lần giao trước cho lớp này chưa có phản hồi"));
      return send({ clientRequestId: crypto.randomUUID(), revision, ...options });
    },
    again(requestId: string): Promise<R> {
      const request = waiting().find((r) => r.clientRequestId === requestId);
      return request ? send(request) : Promise.reject(new Error("Lần giao vừa gửi lại đã xong hoặc đã bỏ ở tab khác"));
    },
    /** Leaving the page would lose a request. */
    onlyHere: () => here.length > 0,
  };
}
