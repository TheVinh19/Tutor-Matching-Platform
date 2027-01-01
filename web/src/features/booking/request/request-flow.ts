import { DAY_LABEL } from "../../../config/labels.ts";
import { ApiError, fmtDate } from "../../../lib/api.ts";
import { keepBooking, keptBooking } from "../../../lib/keep.ts";
import { inBounds, whole } from "../../places/place.ts";
import { addDays, block, cellOf, DAY_END, DAY_START, inside, isoToday, norm, sameBlock, SESSION, STEP, toMin, toTime, type Block } from "../../../lib/week.ts";
import type { Place } from "@/features/places/place";
import type { Filters } from "@/features/tutors/filter-labels";
import type { Plan, PlanDetail, PublicTutor, SubjectLevel, WeekWindow } from "@/types/api";

export const PER_WEEK = [1, 2, 3, 4, 5, 6, 7];
export const WEEKS = [4, 8, 12];

export type Step = 1 | 2 | 3 | 4;
export type StudyMode = Plan["mode"];
export type Draft = { subject: SubjectLevel | null; mode: StudyMode | null; perWeek: number; startDate: string; weeks: number; picked: Block[]; /** In person only. */ place: Place | null };
/** The tutor's free time for exactly the date, weeks and mode of the draft. */
export type Free = { kind: "none" | "loading" | "failed" } | { kind: "ready"; zones: Block[] };
export type RequestState = {
  open: boolean; step: Step; reached: Step; draft: Draft; free: Free;
  /** The learner pressed "Tiếp tục" while something is missing: say what. */
  warned: boolean;
  /** What the last click on the calendar did, or why it did nothing. */
  note: { text: string; refused: boolean } | null;
  sending: boolean; error: string | null;
  /** seen: the dialog was closed on it, so the next opening starts a new request. */
  sent: { planId: string; draft: Draft; seen: boolean } | null;
};
/** The period to continue and its weekly sessions. */
export type Renewal = { plan: Plan; slots: Block[]; /** Where it is studied now. */ place?: Place | null };

export const freePath = (tutorId: string, startDate: string, weeks: number, mode: StudyMode) =>
  `/v1/bookings/availability/tutors/${tutorId}/free?fromDate=${startDate}&weeks=${weeks}&mode=${mode}`;
export const modesOf = (tutor: PublicTutor): StudyMode[] => (tutor.teachingMode === "FLEX" ? ["ONLINE", "OFFLINE"] : [tutor.teachingMode]);
export const firstStart = (today: string) => addDays(today, 1);
export const endOf = (d: Pick<Draft, "startDate" | "weeks">) => addDays(d.startDate, d.weeks * 7 - 1);
/** "Thứ 4 · 11:00 – 13:00" */
export const slotText = (b: Block) => `${DAY_LABEL[b.dayOfWeek]} · ${b.startTime} – ${b.endTime}`;
/** "thứ 4, 11:00 – 13:00", inside a sentence. */
const inWords = (b: Block) => `${DAY_LABEL[b.dayOfWeek].toLowerCase()}, ${b.startTime} – ${b.endTime}`;
export const byDay = (blocks: Block[]) => [...blocks].sort((a, b) => a.dayOfWeek - b.dayOfWeek);

/** A 2h session at that time, pulled up if it would run past the end of the free stretch; null outside free time. */
export function placeIn(zones: Block[], day: number, minute: number): Block | null {
  const zone = zones.find((z) => z.dayOfWeek === day && toMin(z.startTime) <= minute && minute < toMin(z.endTime));
  if (!zone) return null;
  const start = Math.max(toMin(zone.startTime), Math.min(minute, toMin(zone.endTime) - SESSION));
  return block(day, start, start + SESSION);
}

/** Every session a click on the calendar could give on that day, for the list on small screens. */
export function sessionsOn(zones: Block[], day: number): Block[] {
  const all: Block[] = [];
  for (let m = DAY_START; m < DAY_END; m += STEP) {
    const b = placeIn(zones, day, m);
    if (b && !all.some((x) => sameBlock(x, b))) all.push(b);
  }
  return all;
}

/** One session per day, so no more sessions a week than days with free time. */
export const maxPerWeek = (zones: Block[]) => new Set(zones.map((z) => z.dayOfWeek)).size;

/** Picks that are still free, and those lost to a new date, length or mode or to another learner. All count while the free time is unknown. */
export function check(picked: Block[], free: Free): { valid: Block[]; lost: Block[] } {
  if (free.kind !== "ready") return { valid: picked, lost: [] };
  const fits = (p: Block) => free.zones.some((z) => inside(z, p));
  return { valid: picked.filter(fits), lost: picked.filter((p) => !fits(p)) };
}

/** What is left of the weekly sessions of the old period in the new one; null while the free time is unknown. */
export function oldSlots({ draft, free }: Pick<RequestState, "draft" | "free">, old: Block[]): { text: string; lost: boolean } | null {
  if (free.kind !== "ready" || old.length === 0) return null;
  const { valid, lost } = check(old, free);
  if (lost.length === 0) return { text: `${old.length === 1 ? "Ca" : `Cả ${old.length} ca`} học cũ vẫn còn khả dụng trong kỳ mới.`, lost: false };
  const missing = draft.perWeek - check(draft.picked, free).valid.length;
  return {
    text: (old.length === 1 ? "" : valid.length ? `${valid.length} trong ${old.length} ca học cũ vẫn còn khả dụng. ` : "Không ca học cũ nào còn khả dụng. ")
      + `Ca ${byDay(lost).map(inWords).join("; ca ")} không còn trống trong kỳ mới.${missing > 0 && maxPerWeek(free.zones) >= draft.perWeek ? ` Vui lòng chọn thêm ${missing} ca.` : ""}`,
    lost: true,
  };
}

const validDate = (iso: string, earliest: string) => /^\d{4}-\d\d-\d\d$/.test(iso) && iso >= earliest;

/** Why the learner cannot leave this step yet, or null. earliest: the first start date allowed. */
export function problem(step: Step, { draft, free }: Pick<RequestState, "draft" | "free">, earliest: string): string | null {
  if (step === 1) {
    if (!draft.subject) return "Hãy chọn môn và cấp học bạn muốn học.";
    if (!draft.mode) return "Hãy chọn hình thức học.";
  }
  // On the first step there is: a renewal starts with the second.
  if (step <= 2 && draft.mode === "OFFLINE" && !draft.place) return "Hãy chọn địa điểm học trực tiếp.";
  if (step === 2) {
    if (!draft.startDate) return "Hãy chọn ngày bắt đầu.";
    if (!validDate(draft.startDate, earliest)) return `Ngày bắt đầu phải từ ${fmtDate(earliest)} trở đi.`;
    if (free.kind !== "ready") return null;
    const max = maxPerWeek(free.zones);
    if (max === 0) return "Gia sư không còn giờ trống trong khoảng thời gian này. Hãy đổi ngày bắt đầu, số tuần hoặc hình thức học.";
    if (draft.perWeek > max) return `Gia sư chỉ còn trống ${max} ngày mỗi tuần trong khoảng thời gian này. Hãy chọn tối đa ${max} buổi, hoặc đổi ngày bắt đầu, số tuần.`;
  }
  if (step === 3) {
    if (free.kind === "failed") return "Chưa tải được lịch trống của gia sư. Hãy bấm “Thử lại”.";
    if (free.kind !== "ready") return "Đang tải lịch trống của gia sư, bạn chờ một chút.";
    const missing = draft.perWeek - check(draft.picked, free).valid.length;
    if (missing > 0) return `Bạn cần chọn thêm ${missing} buổi.`;
    if (missing < 0) return `Bạn đang chọn thừa ${-missing} buổi. Hãy bỏ bớt.`;
  }
  return null;
}

/** Refusals the learner can do something about, and the step where. The backend message is written for people. */
const FIX_AT: Record<string, Step> = {
  PLACE_REQUIRED: 1, OUT_OF_TRAVEL_RANGE: 1, TRAVEL_RANGE_NOT_SET: 1, SUBJECT_NOT_OFFERED: 1, MODE_NOT_OFFERED: 1, INVALID_DATE_RANGE: 2, INCOMPLETE_PREFERENCES: 2,
  WRONG_SLOT_COUNT: 3, ONE_SLOT_PER_DAY: 3, OUTSIDE_AVAILABILITY: 3, SCHEDULE_CONFLICT: 3,
  LEARNER_RESTRICTED: 4, RENEWAL_EXISTS: 4, INVALID_STATUS: 4, TUTOR_NOT_APPROVED: 4, RANK_UNDER_REVIEW: 4, TUTOR_SERVICE_UNAVAILABLE: 4,
};
/** The steps of a renewal ask for the place too, so these are never the end of it. */
const ABOUT_PLACE = ["PLACE_REQUIRED", "OUT_OF_TRAVEL_RANGE", "TRAVEL_RANGE_NOT_SET"];
const SLOT_GONE = "Gia sư không còn trống một số giờ bạn đã chọn. Hãy chọn giờ khác.";

/** Names the refused weekly sessions, each at the first date it clashes on. details: what comes with SCHEDULE_CONFLICT. */
export function conflictText(details: unknown): string {
  const clashes = Array.isArray(details) ? details as { startAt: string; side: string }[] : [];
  if (clashes.length === 0) return SLOT_GONE;
  const own = new Map<string, string>();
  const taken = new Map<string, string>();
  for (const c of clashes) {
    const cell = inWords(cellOf(c.startAt));
    const to = c.side === "LEARNER" ? own : taken;
    if (!to.has(cell)) to.set(cell, `${cell} ngày ${fmtDate(c.startAt)}`);
  }
  for (const cell of own.keys()) taken.delete(cell);
  return [
    own.size > 0 && `Bạn đã có lịch học trùng với ca ${[...own.values()].join("; ca ")}.`,
    taken.size > 0 && `Ca học ${[...taken.values()].join("; ca ")} vừa không còn khả dụng.`,
    "Vui lòng chọn ca khác.",
  ].filter(Boolean).join(" ");
}

type Position = Pick<RequestState, "step" | "reached" | "draft">;
/** What an expired session interrupted, or null when nothing usable is stored. Whether the times are still free is checked when the dialog opens. */
function restored(stored: unknown, fresh: Position, tutor: PublicTutor, earliest: string, renew: boolean): Position & Pick<RequestState, "error"> | null {
  const { draft: old, reached } = (stored ?? {}) as Partial<Position>;
  if (!old || !PER_WEEK.includes(old.perWeek) || !WEEKS.includes(old.weeks) || typeof old.startDate !== "string" || !Array.isArray(old.picked)) return null;
  const clock = /^\d\d:\d\d$/;
  if (!old.picked.every((b) => DAY_LABEL[b?.dayOfWeek] && clock.test(b.startTime) && clock.test(b.endTime))) return null;
  const subject = tutor.subjects.find((s) => s.subjectCode === old.subject?.subjectCode && s.levelCode === old.subject?.levelCode) ?? null;
  const mode = modesOf(tutor).find((m) => m === old.mode) ?? null;
  // A choice the tutor has dropped is asked again, never swapped for the one that is left.
  const dropped = renew ? [] : [old.subject && !subject && "môn và cấp học", old.mode && !mode && "hình thức học"].filter(Boolean);
  const draft: Draft = {
    perWeek: old.perWeek, weeks: old.weeks, startDate: old.startDate, picked: old.picked, place: old.place && inBounds(old.place) && whole(old.place) ? old.place : null,
    ...(renew ? { subject: fresh.draft.subject, mode: fresh.draft.mode }
      : { subject: old.subject ? subject : fresh.draft.subject, mode: old.mode ? mode : fresh.draft.mode }),
  };
  // Not straight to the review: it shows the picks as they are, so the calendar has to check them first.
  const upTo = Math.min(3, Math.max(fresh.step, Number(reached) || 1)) as Step;
  const step = ([1, 2] as const).find((n) => n >= fresh.step && n < upTo && problem(n, { draft, free: { kind: "none" } }, earliest)) ?? upTo;
  return { step, reached: step, draft, error: dropped.length ? `Gia sư không còn nhận ${dropped.join(", ")} bạn đã chọn. Hãy chọn lại.` : null };
}

/**
 * The booking dialog of one tutor and one account: one draft through the steps, kept while the page is open. The free time always belongs to
 * the draft shown; an answer for an earlier date, length or mode is thrown away. renew: continue that period with the same tutor, subject
 * and mode, so step 1 is left out and the new period starts after the old one. draftKey: where to keep the draft in this tab until it is sent.
 * looked: the filters this tutor was found with; what they settle is chosen already.
 */
export function requestFlow({ tutor, call, today = isoToday, renew, draftKey, looked }: {
  tutor: PublicTutor;
  call: <T>(path: string, init?: { method: string; body: unknown }) => Promise<T>;
  today?: () => string;
  renew?: Renewal;
  draftKey?: string;
  looked?: Pick<Filters, "subjects" | "level" | "mode">;
}) {
  const modes = modesOf(tutor);
  const fits = tutor.subjects.filter((s) => (!looked?.subjects.length || looked.subjects.includes(s.subjectCode)) && (!looked?.level || s.levelCode === looked.level));
  const mode = modes.length === 1 ? modes[0] : modes.find((m) => m === looked?.mode) ?? null;
  const first: Step = renew ? 2 : 1;
  const earliest = () => (renew?.plan.endDate && renew.plan.endDate >= today() ? addDays(renew.plan.endDate, 1) : firstStart(today()));
  // One session a day; a makeup may have put a second one on a day of the last week.
  const old = renew?.slots.filter((s, i, all) => all.findIndex((x) => x.dayOfWeek === s.dayOfWeek) === i) ?? [];
  const fresh = (): Pick<RequestState, "step" | "reached" | "draft" | "free" | "warned" | "note" | "error"> => ({
    step: first, reached: first, free: { kind: "none" }, warned: false, note: null, error: null,
    draft: renew ? {
      subject: { subjectCode: renew.plan.subjectCode, levelCode: renew.plan.levelCode }, mode: renew.plan.mode, perWeek: old.length || 2,
      startDate: earliest(), weeks: WEEKS.find((n) => n === renew.plan.weeks) ?? WEEKS[0], picked: old, place: null,
    } : {
      subject: tutor.subjects.length === 1 ? tutor.subjects[0] : fits.length === 1 ? fits[0] : null, mode,
      perWeek: 2, startDate: firstStart(today()), weeks: WEEKS[0], picked: [], place: null,
    },
  });
  const start = fresh();
  let state: RequestState = { ...start, ...(draftKey && restored(keptBooking(draftKey), start, tutor, earliest(), !!renew)), open: false, sending: false, sent: null };
  let latest = 0;
  const listeners = new Set<() => void>();

  const set = (patch: Partial<RequestState>) => {
    state = { ...state, ...patch };
    if (draftKey && (patch.draft || patch.step)) keepBooking(draftKey, patch.sent ? null : { reached: state.reached, draft: state.draft });
    listeners.forEach((l) => l());
  };
  const pathOf = (d: Draft) => (d.mode && validDate(d.startDate, earliest()) ? freePath(tutor.accountId, d.startDate, d.weeks, d.mode) : null);

  /** Asks for the free time of the draft. What is on screen stays while the same question is asked again. */
  async function load() {
    const request = ++latest;
    const path = pathOf(state.draft);
    if (!path) return set({ free: { kind: "none" } });
    if (state.free.kind !== "ready") set({ free: { kind: "loading" } });
    let free: Free;
    try {
      free = { kind: "ready", zones: (await call<WeekWindow[]>(path)).map(norm) };
    } catch {
      free = { kind: "failed" };
    }
    if (request === latest) set({ free });
  }

  function choose(patch: Partial<Omit<Draft, "picked">>) {
    if (state.sending) return;
    const draft = { ...state.draft, ...patch };
    const moved = pathOf(draft) !== pathOf(state.draft);
    set({ draft, warned: false, error: null, note: null, ...(moved && { free: { kind: "none" } }) });
    if (moved) void load();
  }

  const pick = (picked: Block[], note: RequestState["note"] = null) =>
    set({ draft: { ...state.draft, picked }, note, warned: false, error: null });
  const refuse = (text: string) => set({ note: { text, refused: true } });

  /** Click on a session: picks it, or drops it when it was picked. A second one on the same day moves the first. */
  function toggle(b: Block) {
    if (state.sending) return;
    const { valid } = check(state.draft.picked, state.free);
    if (valid.some((p) => sameBlock(p, b))) return pick(valid.filter((p) => !sameBlock(p, b)));
    const others = valid.filter((p) => p.dayOfWeek !== b.dayOfWeek);
    if (others.length < valid.length) {
      return pick([...others, b], { text: `Mỗi ngày học một buổi, nên buổi ${DAY_LABEL[b.dayOfWeek]} đã chuyển sang ${b.startTime} – ${b.endTime}.`, refused: false });
    }
    if (valid.length >= state.draft.perWeek) {
      return refuse(`Bạn đã chọn đủ ${state.draft.perWeek} buổi. Hãy bỏ một buổi trước khi chọn giờ khác, hoặc tăng số buổi mỗi tuần ở bước Kế hoạch học.`);
    }
    pick([...valid, b]);
  }

  /** The review shows and sends the picks as they are, so those no longer free are really dropped on the way there. */
  const enter = (step: Step) => (step === 4 ? { step, draft: { ...state.draft, picked: check(state.draft.picked, state.free).valid } } : { step });

  /** Any earlier step, or a later one already visited; stops at the first step in between that needs attention. */
  function go(to: Step) {
    if (state.sending || to > state.reached || to < first) return;
    const stop = ([1, 2, 3] as const).find((n) => n < to && problem(n, state, earliest()));
    set({ ...enter(stop ?? to), warned: stop !== undefined, note: null, error: null });
  }

  function next() {
    if (state.sending || state.step === 4) return;
    if (problem(state.step, state, earliest())) return set({ warned: true });
    const step = (state.step + 1) as Step;
    set({ ...enter(step), reached: Math.max(step, state.reached) as Step, warned: false, note: null, error: null });
  }

  async function submit() {
    if (state.sending || state.step !== 4) return;
    const before = ([1, 2, 3] as const).find((n) => problem(n, state, earliest()));
    if (before) return set({ step: before, warned: true, error: null });
    set({ sending: true, error: null });
    const { draft } = state;
    const wanted = {
      sessionsPerWeek: draft.perWeek, startDate: draft.startDate, weeks: draft.weeks,
      preferredSlots: draft.picked.map((p) => ({ dayOfWeek: p.dayOfWeek, startTime: p.startTime })),
      ...(draft.mode === "OFFLINE" && { place: draft.place }),
    };
    try {
      const { plan } = await (renew
        ? call<PlanDetail>(`/v1/bookings/plans/${renew.plan.id}/renew`, { method: "POST", body: wanted })
        : call<PlanDetail>("/v1/bookings/plans", {
          method: "POST",
          body: { tutorId: tutor.accountId, subjectCode: draft.subject!.subjectCode, levelCode: draft.subject!.levelCode, mode: draft.mode, ...wanted },
        }));
      latest++;
      set({ ...fresh(), sending: false, sent: { planId: plan.id, draft, seen: false } });
    } catch (e) {
      const fix = e instanceof ApiError ? FIX_AT[e.code] : undefined;
      if (fix) {
        const { code, message, details } = e as ApiError;
        const step = fix >= first ? fix : ABOUT_PLACE.includes(code) ? first : 4;
        set({ sending: false, step, error: code === "SCHEDULE_CONFLICT" ? conflictText(details) : step === 3 ? SLOT_GONE : message });
        // The backend has the last word on the time; the calendar shows what is left, and the picks that still fit stay.
        if (step === 3) void load();
      } else if (e instanceof ApiError && e.status < 500) {
        set({ sending: false, error: "Chưa gửi được yêu cầu. Hãy thử lại, thông tin bạn chọn vẫn còn." });
      } else {
        // No answer: the request may have arrived, and sending twice would make two.
        set({ sending: false, error: "Chưa nhận được phản hồi khi gửi. Hãy xem trang Tổng quan đã có yêu cầu này chưa trước khi gửi lại, thông tin bạn chọn vẫn còn." });
      }
    }
  }

  return {
    first, renew: renew && { ...renew, slots: old }, earliest,
    state: () => state,
    subscribe: (listener: () => void) => { listeners.add(listener); return () => { listeners.delete(listener); }; },
    open() {
      set({ open: true, sent: state.sent?.seen && !renew ? null : state.sent }); // a period is renewed once
      if (!state.sending && !state.sent) void load();
    },
    close: () => set({ open: false, sent: state.sent && { ...state.sent, seen: true } }),
    choose, toggle, go, next, submit, reload: load,
    /** Click on time that is not free. */
    miss: (day: number, minute: number) => refuse(`${toTime(minute)} ${DAY_LABEL[day]} không còn trống: gia sư bận, không nhận dạy, hoặc bạn đã có lịch học. Hãy chọn trong vùng còn trống.`),
  };
}
export type RequestFlow = ReturnType<typeof requestFlow>;
