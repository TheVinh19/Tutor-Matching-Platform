"use client";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { api, ApiError } from "@/lib/api";
import { keep, kept } from "@/lib/keep";
import { assigning, type AssignOptions } from "./assigning";
import { blankBody } from "./body";
import { change, paired, patchOf, rebase, reopen, saved, sending, withEdit, without, type Edits, type QuestionFields } from "./edits";
import { changeOf, completeOrder, EMPTY_HISTORY, fieldsOf, named, push, remap, takeRedo, takeUndo, type History, type Op, type Step } from "./history";
import { placeOf, tidy, type Place } from "../questions/groups";
import type { Box } from "../importing/pages";
import type { AiDecision, Draft, DraftQuestion, DraftView, ExamLayout, FillCell, ImportProblem, QuestionType } from "@/types/api";

type State = {
  view: DraftView | null;
  edits: Edits;
  /** Questions changed elsewhere while I was changing them: the version saved there. They wait for the tutor to choose. */
  conflicts: Record<string, DraftQuestion>;
  history: History;
};
export type Saving = { kind: "saved"; at: number | null } | { kind: "saving" } | { kind: "offline" } | { kind: "refused"; message: string };
export type SheetRow = { title: string; type: QuestionType; count: number; options?: number; points: number; page: number; first?: number; topicId?: string };
type BulkAction = "DELETE" | "DUPLICATE" | "LOCK" | "UNLOCK" | "SET_DIFFICULTY" | "SET_TOPIC" | "SET_POINTS" | "MARK_READ";
const SET = { difficulty: "SET_DIFFICULTY", topicId: "SET_TOPIC", maxPoints: "SET_POINTS", reviewed: "MARK_READ" } as const;

const SAVE_AFTER_MS = 800;
const RETRY_AFTER_MS = 5000;

const idsOf = (view: DraftView) => view.questions.map((q) => q.id);
const only = <T,>(record: Record<string, T>, test: (id: string) => boolean) => Object.fromEntries(Object.entries(record).filter(([id]) => test(id)));

/**
 * A draft open in the composer. Typing is saved question by question; everything else is sent at once and answers with the whole draft.
 * All requests go one after another, so each one starts from the version the last one returned.
 */
export function useDraft(id: string, accountId: string) {
  const base = `/v1/assessments/drafts/${id}`;
  const key = `draft-edits:${accountId}:${id}`;
  const [state, setState] = useState<State>({ view: null, edits: {}, conflicts: {}, history: EMPTY_HISTORY });
  const now = useRef(state); // what the next request starts from; React may render later
  const [saving, setSaving] = useState<Saving>({ kind: "saved", at: null });
  const [loadError, setLoadError] = useState<Error | null>(null);
  const [busy, setBusy] = useState(false);
  const queue = useRef<Promise<unknown>>(Promise.resolve());
  const timer = useRef<ReturnType<typeof setTimeout>>(undefined);
  const stored = useRef(true);
  const [exams] = useState(() => assigning(accountId, id, (body) => api<{ examId: string }>(`${base}/assign`, { method: "POST", body })));

  const update = useCallback((patch: Partial<State>) => {
    now.current = { ...now.current, ...patch };
    if (patch.edits) stored.current = keep(key, patch.edits);
    setState(now.current);
  }, [key]);

  const enqueue = useCallback(<T,>(task: () => Promise<T>): Promise<T> => {
    const next = queue.current.then(task);
    queue.current = next.catch(() => undefined);
    return next;
  }, []);

  /** The draft as the server has it now. mine: I made the last change and nobody else changed anything before it. */
  const accept = useCallback((view: DraftView, mine: boolean) => {
    const { edits, conflicts } = now.current;
    const here = idsOf(view);
    const waiting = only(conflicts, (q) => here.includes(q));
    const free = only(edits, (q) => here.includes(q) && !waiting[q]);
    update({ view, conflicts: waiting, edits: { ...(mine ? rebase(free, view.questions) : free), ...only(edits, (q) => q in waiting) } });
  }, [update]);

  const load = useCallback(async () => {
    const view = await api<DraftView>(base);
    if (now.current.view) accept(view, false);
    else update({ view, ...reopen(kept(key), view.questions) });
  }, [accept, base, key, update]);

  /** Sends unsaved changes one question at a time. False if one of them could not be sent. */
  const send = useCallback(async (): Promise<boolean> => {
    for (;;) {
      const { view, edits, conflicts } = now.current;
      const qid = Object.keys(edits).find((q) => !conflicts[q]);
      if (!view || !qid) return true;
      const sent = edits[qid];
      update({ edits: sending(edits, qid) });
      setSaving({ kind: "saving" });
      try {
        const answer = await api<{ question: DraftQuestion; revision: number }>(`${base}/questions/${qid}`, { method: "PATCH", body: patchOf(sent) });
        const { draft, questions } = now.current.view!;
        update({
          view: { draft: { ...draft, revision: answer.revision }, questions: questions.map((q) => (q.id === qid ? answer.question : q)) },
          edits: saved(now.current.edits, sent, answer.question),
        });
        if (answer.revision > draft.revision + 1) await load(); // somebody else changed the draft too
        setSaving({ kind: "saved", at: Date.now() });
      } catch (e) {
        if (e instanceof ApiError && e.code === "QUESTION_CHANGED") {
          const theirs = e.details as DraftQuestion;
          const { draft, questions } = now.current.view!;
          update({ view: { draft, questions: questions.map((q) => (q.id === qid ? theirs : q)) }, conflicts: { ...now.current.conflicts, [qid]: theirs } });
          setSaving({ kind: "saved", at: null });
        } else if (e instanceof ApiError && e.code === "QUESTION_NOT_FOUND") {
          update({ edits: without(now.current.edits, qid) });
          await load();
        } else if (e instanceof ApiError && e.status < 500) {
          setSaving({ kind: "refused", message: e.message });
          return false;
        } else {
          setSaving({ kind: "offline" });
          clearTimeout(timer.current);
          timer.current = setTimeout(() => void enqueue(send), RETRY_AFTER_MS);
          return false;
        }
      }
    }
  }, [base, enqueue, load, update]);

  const soon = useCallback(() => {
    clearTimeout(timer.current);
    timer.current = setTimeout(() => void enqueue(send), SAVE_AFTER_MS);
  }, [enqueue, send]);

  useEffect(() => {
    enqueue(load).then(soon, setLoadError);
    const online = () => soon();
    const leaving = (e: BeforeUnloadEvent) => { if ((!stored.current && Object.keys(now.current.edits).length > 0) || exams.onlyHere()) e.preventDefault(); };
    window.addEventListener("online", online);
    window.addEventListener("beforeunload", leaving);
    return () => {
      clearTimeout(timer.current);
      if (Object.keys(now.current.edits).length > 0) void enqueue(send); // leaving for another page of the app
      window.removeEventListener("online", online);
      window.removeEventListener("beforeunload", leaving);
    };
  }, [enqueue, exams, load, send, soon]);
  const reload = useCallback(() => enqueue(load).then(() => setLoadError(null), setLoadError), [enqueue, load]);

  /** Changes fields of one question now and saves them soon. typing names the field, so one burst of typing is one step to undo. */
  const edit = useCallback((qid: string, changed: QuestionFields, typing?: string) => {
    const { view, edits, history } = now.current;
    const q = view?.questions.find((x) => x.id === qid);
    if (!q) return;
    const before = withEdit(q, edits[qid]), fields = paired(before, changed);
    const old = Object.fromEntries(Object.keys(fields).map((f) => [f, before[f as keyof DraftQuestion]])) as QuestionFields;
    update({
      edits: change(edits, q, fields),
      history: push(history, {
        key: typing && `${typing}:${qid}`, at: Date.now(), undo: { type: "edit", changes: [{ id: qid, fields: old }] }, redo: { type: "edit", changes: [{ id: qid, fields }] },
      }),
    });
    soon();
  }, [soon, update]);

  /** The same from the question as it is now, for what took a while to make. */
  const editWith = useCallback((qid: string, make: (q: DraftQuestion) => QuestionFields) => {
    const q = now.current.view?.questions.find((x) => x.id === qid);
    if (q) edit(qid, make(withEdit(q, now.current.edits[qid])));
  }, [edit]);

  /**
   * Any other request about the draft; unsaved text goes first. strict: refuse to go on while something is still unsaved, because
   * the request copies the draft as the server has it.
   */
  const request = useCallback(async <T,>(call: (draft: Draft) => Promise<T>, strict = false): Promise<T> => {
    setBusy(true);
    clearTimeout(timer.current);
    try {
      return await enqueue(async () => {
        await send();
        if (strict && Object.keys(now.current.edits).length > 0) {
          throw new Error(Object.keys(now.current.conflicts).length > 0 ? "Có câu vừa được sửa ở nơi khác. Chọn bản muốn giữ rồi làm lại" : "Còn thay đổi chưa lưu được. Kiểm tra kết nối rồi làm lại");
        }
        try {
          return await call(now.current.view!.draft);
        } catch (e) {
          if (e instanceof ApiError && ["DRAFT_CHANGED", "QUESTION_NOT_FOUND", "QUESTION_LOCKED"].includes(e.code)) await load();
          throw e;
        }
      });
    } finally {
      setBusy(false);
      soon(); // what was typed while the request was on its way
    }
  }, [enqueue, load, send, soon]);

  /** A change that answers with the whole draft. */
  const act = useCallback((call: (draft: Draft) => Promise<DraftView>, strict = false) => request(async (draft) => {
    setSaving({ kind: "saving" });
    try {
      const view = await call(draft);
      accept(view, view.draft.revision === draft.revision + 1);
      return view;
    } finally {
      setSaving({ kind: "saved", at: Date.now() });
    }
  }, strict), [accept, request]);

  const remember = useCallback((step: Omit<Step, "at">) => update({ history: push(now.current.history, { ...step, at: Date.now() }) }), [update]);
  const bulk = useCallback((action: BulkAction, ids: string[], value?: string) =>
    act((draft) => api(`${base}/questions/bulk`, { method: "POST", body: { revision: draft.revision, action, ids, value } })), [act, base]);

  /** Runs a change that adds questions or takes over what AI wrote, and remembers how to take it back; returns the ids of the new questions. */
  const adding = useCallback(async (call: (draft: Draft) => Promise<DraftView>) => {
    let before: DraftQuestion[] = [];
    const view = await act((draft) => { before = now.current.view!.questions; return call(draft); });
    const step = changeOf(before, view.questions);
    if (step) remember(step);
    return view.questions.filter((q) => !before.some((old) => old.id === q.id)).map((q) => q.id);
  }, [act, remember]);

  /** at: the section and the shared text it goes to; else the end of the draft. */
  const addBlank = useCallback((type: QuestionType, at?: Omit<Place, "id">) => adding(() => api(`${base}/questions`, { method: "POST", body: { question: { type, body: blankBody(type) }, ...at } })), [adding, base]);
  /** Sends the question, as it is saved, to the admins for the bank every tutor uses. */
  const suggest = useCallback((qid: string) => request(() => api(`${base}/questions/${qid}/suggest-to-bank`, { method: "POST" }), true), [base, request]);
  const copyFrom = useCallback((ids: string[]) => adding(() => api(`${base}/questions`, { method: "POST", body: { fromQuestionIds: ids } })), [adding, base]);
  const pick = useCallback((count: number, topicIds: string[]) =>
    adding(() => api(`${base}/pick-from-bank`, { method: "POST", body: { count, topicIds } })), [adding, base]);
  /**
   * What AI proposed in this task: accepted questions come at the end of the draft, accepted changes in their question. overwrite: the version of a
   * question changed since that the tutor gives up. Returns what became of each.
   */
  const decide = useCallback(async (task: string, accept: string[], reject: string[], overwrite?: Record<string, number>) => {
    let results: AiDecision[] = [];
    await adding(async () => {
      const answer = await api<DraftView & { results: AiDecision[] }>(`/v1/assessments/ai-tasks/${task}/proposals/decide`, { method: "POST", body: { accept, reject, overwrite } });
      results = answer.results;
      return answer;
    });
    return results;
  }, [adding]);
  const duplicate = useCallback((ids: string[]) => adding((draft) =>
    api(`${base}/questions/bulk`, { method: "POST", body: { revision: draft.revision, action: "DUPLICATE", ids } })), [adding, base]);

  const remove = useCallback(async (ids: string[]) => {
    const { view, edits } = now.current;
    const gone = view!.questions.filter((q) => ids.includes(q.id)).map((q) => ({ question: withEdit(q, edits[q.id]), position: q.position }));
    await bulk("DELETE", ids);
    remember({ undo: { type: "add", questions: gone }, redo: { type: "delete", ids } });
  }, [bulk, remember]);

  const order = useCallback((draft: Draft, items: Place[]): Promise<DraftView> => api(`${base}/order`, { method: "PUT", body: { revision: draft.revision, items } }), [base]);
  /** change: from the places the questions have by then to new ones; null for none. Returns the draft after it, or null if nothing moved. */
  const move = useCallback(async (change: (layout: ExamLayout, places: Place[]) => Place[] | null) => {
    let before: Place[] = [], after: Place[] | null = null;
    const view = await act(async (draft) => {
      before = now.current.view!.questions.map(placeOf);
      after = change(draft.layout, before);
      return after ? order(draft, after) : now.current.view!;
    });
    if (!after) return null;
    remember({ undo: { type: "order", places: before }, redo: { type: "order", places: after } });
    return view;
  }, [act, order, remember]);

  const putLayout = useCallback((draft: Draft, { sections, stimuli }: ExamLayout): Promise<DraftView> =>
    api(`${base}/layout`, { method: "PUT", body: { revision: draft.revision, sections, stimuli } }), [base]);
  /** Changes sections and shared texts. Questions of a section that goes move to the first one. */
  const layout = useCallback(async (change: (layout: ExamLayout) => ExamLayout) => {
    let before: ExamLayout, places: Place[] = [], after: ExamLayout;
    const view = await act((draft) => {
      before = named(draft.layout);
      places = now.current.view!.questions.map(placeOf);
      after = change(before);
      return putLayout(draft, after);
    });
    remember({ undo: { type: "layout", layout: before!, places }, redo: { type: "layout", layout: after!, places: view.questions.map(placeOf) } });
  }, [act, putLayout, remember]);

  const lock = useCallback((ids: string[], on: boolean) => bulk(on ? "LOCK" : "UNLOCK", ids), [bulk]);

  const setAll = useCallback(async (ids: string[], field: keyof typeof SET, value: number | string | boolean | null) => {
    const { view, edits } = now.current;
    const old = view!.questions.filter((q) => ids.includes(q.id)).map((q) => ({ id: q.id, fields: { [field]: withEdit(q, edits[q.id])[field] } as QuestionFields }));
    await bulk(SET[field], ids, value === null || typeof value === "boolean" ? undefined : String(value));
    remember({ undo: { type: "edit", changes: old }, redo: { type: "edit", changes: ids.map((q) => ({ id: q, fields: { [field]: value } as QuestionFields })) } });
  }, [bulk, remember]);

  const play = useCallback(async (op: Op) => {
    const here = () => idsOf(now.current.view!);
    switch (op.type) {
      case "edit": {
        let { edits } = now.current;
        for (const c of op.changes) {
          const q = now.current.view!.questions.find((x) => x.id === c.id);
          if (q) edits = change(edits, q, c.fields);
        }
        update({ edits });
        soon();
        return;
      }
      case "add":
        for (const { question: q, position } of op.questions) {
          const before = here();
          const view = await act(() => api(`${base}/questions`, { method: "POST", body: { question: { ...fieldsOf(q), reviewed: q.reviewed && q.problems.length === 0, pinned: q.pinned, problems: q.problems }, insteadOf: q.id, position, sourceQuestionId: q.sourceQuestionId, sectionId: q.sectionId, stimulusId: q.stimulusId } }));
          const added = view.questions.find((x) => !before.includes(x.id))!.id;
          update({ history: remap(now.current.history, q.id, added) });
          if (q.locked) await lock([added], true);
        }
        return;
      case "delete": {
        const ids = op.ids.filter((x) => here().includes(x));
        if (ids.length > 0) await bulk("DELETE", ids);
        return;
      }
      case "order":
      case "layout":
        if (op.type === "layout") await act((draft) => putLayout(draft, op.layout));
        await act((draft) => order(draft, tidy(draft.layout, completeOrder(op.places, now.current.view!.questions.map(placeOf)))));
    }
  }, [act, base, bulk, lock, order, putLayout, soon, update]);

  const step = useCallback(async (taken: [Step, History] | null, side: "undo" | "redo") => {
    if (!taken) return;
    const before = now.current.history;
    update({ history: taken[1] });
    try {
      await play(taken[0][side]);
    } catch (e) {
      update({ history: before });
      throw e;
    }
  }, [play, update]);
  const undo = useCallback(() => step(takeUndo(now.current.history), "undo"), [step]);
  const redo = useCallback(() => step(takeRedo(now.current.history), "redo"), [step]);

  /** Ends a conflict: my text goes on top of the version saved elsewhere, or is dropped. */
  const resolve = useCallback((qid: string, mine: boolean) => {
    const { edits, conflicts } = now.current;
    const theirs = conflicts[qid];
    if (!theirs) return;
    const rest = without(edits, qid);
    update({ conflicts: only(conflicts, (q) => q !== qid), edits: mine ? change(rest, theirs, edits[qid]?.fields ?? {}) : rest });
    soon();
  }, [soon, update]);

  /** The tutor looked at what an import could not settle. */
  const settle = useCallback((qid: string, resolved: ImportProblem[]) => act(async () => {
    await api(`${base}/questions/${qid}`, { method: "PATCH", body: { version: now.current.view!.questions.find((q) => q.id === qid)?.version, resolved } });
    return api<DraftView>(base);
  }), [act, base]);
  /** The exam on its pages. What could be undone before the pages changed names places that are gone. */
  const paper = useMemo(() => {
    const onPages = async (path: string, method: string, body: object) => {
      await act((draft) => api(`${base}${path}`, { method, body: { revision: draft.revision, ...body } }));
      update({ history: EMPTY_HISTORY });
    };
    return {
      /** replaces: the file the page had before it was drawn again. */
      pages: (pages: { fileId: string; replaces?: string }[]) => onPages("/paper", "PUT", { pages }),
      check: () => onPages("/paper/check", "POST", {}),
      rows: (row: SheetRow) => adding((draft) => api(`${base}/answer-sheet`, { method: "POST", body: { revision: draft.revision, rows: [row] } })),
      /** One more question like this one, the last of its part. */
      more: (q: DraftQuestion) => adding(() => api(`${base}/questions`, { method: "POST", body: {
        question: { type: q.type, maxPoints: q.maxPoints, topicId: q.topicId, body: { ...q.body, correct: null, accepted: [], rubric: [], paper: { ...q.body.paper!, no: q.body.paper!.no + 1, box: null } } }, sectionId: q.sectionId } })),
      /** fileId: the picture of the question alone; null takes it away. */
      region: async (qid: string, fileId: string | null, box: Box | null) => {
        await act(async (draft) => {
          await api(`${base}/questions/${qid}/region`, { method: "PUT", body: { revision: draft.revision, fileId, box } });
          return api<DraftView>(base);
        });
        update({ history: EMPTY_HISTORY });
      },
    };
  }, [act, adding, base, update]);
  const settings = useCallback((fields: Partial<Draft>) =>
    act((draft) => api(base, { method: "PATCH", body: { revision: draft.revision, ...fields } })), [act, base]);
  const saveVersion = useCallback((note: string) => request(() => api(`${base}/versions`, { method: "POST", body: { note } }), true), [base, request]);
  const restore = useCallback(async (no: number) => {
    await act((draft) => api(`${base}/versions/${no}/restore`, { method: "POST", body: { revision: draft.revision } }), true);
    update({ history: EMPTY_HISTORY });
  }, [act, base, update]);
  /**
   * waiting: requests while nobody knows whether the class got the exam; each is sent again or dropped before another one for that class can start.
   * start: to one class after another, all of them the draft of the same revision, by default the present one. A class that fails stops no other.
   */
  const assign = useMemo(() => ({
    waiting: exams.waiting, drop: exams.drop,
    start: (classes: AssignOptions[], revision?: number) => request(async (draft) => {
      const from = revision ?? draft.revision;
      const failed: Record<string, Error> = {}, made: Record<string, string> = {};
      for (const c of classes) await exams.start(c, from).then((e) => { made[c.planId] = e.examId; }, (e: Error) => { failed[c.planId] = e; });
      if (Object.values(failed).some((e) => e instanceof ApiError && e.code === "DRAFT_CHANGED")) await load();
      return { revision: from, failed, made };
    }, true),
    again: (requestId: string) => request(() => exams.again(requestId)),
  }), [exams, load, request]);
  const fill = useCallback((from: { folderId?: string; tag?: string; cells: FillCell[] }) =>
    adding((draft) => api(`${base}/fill`, { method: "POST", body: { revision: draft.revision, ...from } })), [adding, base]);
  const takeBack = useCallback(() => act(() => api(`${base}/restore`, { method: "POST" })), [act, base]);

  const { view, edits, conflicts, history } = state;
  return useMemo(() => ({
    draft: view?.draft ?? null,
    questions: view?.questions.map((q) => withEdit(q, edits[q.id])) ?? null,
    edits, conflicts, saving, loadError, busy,
    unsaved: Object.keys(edits).length > 0,
    canUndo: history.past.length > 0 && !busy, canRedo: history.future.length > 0 && !busy,
    reload, request, edit, editWith, addBlank, suggest, copyFrom, pick, fill, decide, duplicate, remove, move, layout, lock, setAll, undo, redo, resolve, settle, paper, settings, saveVersion, restore, takeBack, assign,
  }), [view, edits, conflicts, saving, loadError, busy, history, reload, request, edit, editWith, addBlank, suggest, copyFrom, pick, fill, decide, duplicate, remove, move, layout, lock, setAll,
    undo, redo, resolve, settle, paper, settings, saveVersion, restore, takeBack, assign]);
}
export type DraftStore = ReturnType<typeof useDraft>;
