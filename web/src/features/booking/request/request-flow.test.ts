import assert from "node:assert/strict";
import { test } from "node:test";
import { ApiError } from "../../../lib/api.ts";
import { bookingKey, forget, keepBooking } from "../../../lib/keep.ts";
import type { Block } from "../../../lib/week.ts";
import { check, conflictText, oldSlots, placeIn, problem, requestFlow, sessionsOn, type Renewal, type RequestFlow } from "./request-flow.ts";

const TODAY = "2026-12-29";
const TOMORROW = "2026-12-30";
const zone = (dayOfWeek: number, startTime: string, endTime: string): Block => ({ dayOfWeek, startTime, endTime });
const WIDE = [zone(1, "08:00", "13:00"), zone(3, "08:00", "13:00"), zone(5, "17:00", "22:00")];
const TUTOR = {
  accountId: "t1", fullName: "Nguyễn Văn An", bio: "", headline: "", experience: "", teachingMode: "FLEX" as const, rank: 1, ward: "Cầu Giấy", province: "Hà Nội", avatarUrl: null,
  subjects: [{ subjectCode: "TOAN", levelCode: "THCS" }, { subjectCode: "TOAN", levelCode: "THPT" }],
};
const HOME = { line: "12 ngõ 5 Láng Hạ", detail: "", ward: "Phường Láng", province: "Hà Nội", lat: 21.01, lng: 105.81 };
const settle = () => new Promise((done) => setImmediate(done));

type Call = { path: string; body?: unknown };
/** free: the zones, or what answers each question about them. */
function start({ tutor = TUTOR, renew, draftKey, looked, day = TODAY, free = () => WIDE, post = () => ({ plan: { id: "p1" } }) }: {
  tutor?: Parameters<typeof requestFlow>[0]["tutor"]; renew?: Renewal; draftKey?: string; looked?: Parameters<typeof requestFlow>[0]["looked"]; day?: string; free?: (path: string) => Block[] | Promise<Block[]>; post?: () => unknown;
} = {}) {
  const calls: Call[] = [];
  let today = day;
  const flow = requestFlow({
    tutor, renew, draftKey, looked, today: () => today,
    call: async <T>(path: string, init?: { method: string; body: unknown }) => {
      calls.push({ path, body: init?.body });
      return await (init ? post() : free(path)) as T;
    },
  });
  return { flow, calls, posts: () => calls.filter((c) => c.body), setToday: (d: string) => { today = d; } };
}
/** To the review step with Monday 09:00 and Wednesday 08:00. */
async function toReview(flow: RequestFlow) {
  flow.open();
  flow.choose({ subject: TUTOR.subjects[1], mode: "ONLINE" });
  flow.next();
  await settle();
  flow.next();
  flow.toggle(zone(1, "09:00", "11:00"));
  flow.toggle(zone(3, "08:00", "10:00"));
  flow.next();
  assert.equal(flow.state().step, 4);
}

test("step 1 needs a subject and a mode, and picks them only when there is one choice", async () => {
  const { flow } = start();
  flow.open();
  assert.deepEqual([flow.state().draft.subject, flow.state().draft.mode], [null, null]);
  flow.next();
  assert.deepEqual([flow.state().step, flow.state().warned], [1, true]);
  flow.choose({ subject: TUTOR.subjects[0] });
  assert.match(problem(1, flow.state(), TOMORROW)!, /hình thức/);
  flow.next();
  assert.equal(flow.state().step, 1);
  flow.choose({ mode: "OFFLINE" });
  flow.next();
  assert.equal(flow.state().step, 1);
  assert.match(problem(1, flow.state(), TOMORROW)!, /địa điểm/);
  flow.choose({ place: HOME });
  flow.next();
  assert.equal(flow.state().step, 2);

  const only = start({ tutor: { ...TUTOR, teachingMode: "ONLINE", subjects: [TUTOR.subjects[0]] } }).flow;
  only.open();
  only.next();
  assert.equal(only.state().step, 2);
});

test("what the tutor was found with is chosen already, and only when it settles one choice", () => {
  const draft = (looked: Parameters<typeof requestFlow>[0]["looked"]) => start({ looked }).flow.state().draft;
  const both = draft({ subjects: ["TOAN"], level: "THCS", mode: "OFFLINE" });
  assert.deepEqual([both.subject, both.mode], [TUTOR.subjects[0], "OFFLINE"]);
  assert.equal(draft({ subjects: ["VAN", "TOAN"], level: "THPT", mode: "" }).subject, TUTOR.subjects[1]);
  for (const looked of [undefined, { subjects: [], level: "", mode: "" }, { subjects: ["TOAN"], level: "", mode: "" }, { subjects: ["VAN"], level: "THCS", mode: "" }]) {
    assert.deepEqual([draft(looked).subject, draft(looked).mode], [null, null]);
  }
});

test("step 2 needs a day from tomorrow and no more sessions than free days", async () => {
  const { flow } = start();
  flow.open();
  flow.choose({ subject: TUTOR.subjects[0], mode: "ONLINE" });
  flow.next();
  await settle();
  for (const [startDate, why] of [["", /chọn ngày/], [TODAY, /30\/12\/2026/], ["20261-01-01", /trở đi/]] as const) {
    flow.choose({ startDate });
    flow.next();
    assert.equal(flow.state().step, 2);
    assert.match(problem(2, flow.state(), TOMORROW)!, why);
  }
  flow.choose({ startDate: "2026-12-30", perWeek: 4 });
  await settle();
  assert.match(problem(2, flow.state(), TOMORROW)!, /tối đa 3 buổi/);
  flow.choose({ perWeek: 3 });
  assert.equal(problem(2, flow.state(), TOMORROW), null);
});

test("dates follow the business day, not the clock of the device", () => {
  const { flow } = start({ day: "2030-02-28" });
  flow.open();
  assert.deepEqual([flow.earliest(), flow.state().draft.startDate], ["2030-03-01", "2030-03-01"]);
});

test("a tutor without free time is explained before the calendar", async () => {
  const { flow } = start({ free: () => [] });
  flow.open();
  flow.choose({ subject: TUTOR.subjects[0], mode: "ONLINE" });
  flow.next();
  await settle();
  flow.next();
  assert.equal(flow.state().step, 2);
  assert.match(problem(2, flow.state(), TOMORROW)!, /không còn giờ trống/);
});

test("the calendar takes exactly the wanted sessions, one a day", async () => {
  const { flow } = start();
  flow.open();
  flow.choose({ subject: TUTOR.subjects[0], mode: "ONLINE" });
  flow.next();
  await settle();
  flow.next();
  flow.next();
  assert.deepEqual([flow.state().step, flow.state().warned], [3, true]);
  assert.match(problem(3, flow.state(), TOMORROW)!, /thêm 2 buổi/);

  flow.toggle(zone(1, "08:00", "10:00"));
  assert.match(problem(3, flow.state(), TOMORROW)!, /thêm 1 buổi/);
  flow.toggle(zone(1, "10:00", "12:00"));
  assert.deepEqual(flow.state().draft.picked, [zone(1, "10:00", "12:00")]);
  assert.match(flow.state().note!.text, /Thứ 2 đã chuyển sang 10:00/);

  flow.toggle(zone(3, "08:00", "10:00"));
  assert.equal(problem(3, flow.state(), TOMORROW), null);
  assert.equal(flow.state().step, 3, "stays, so the learner can look again");
  flow.toggle(zone(5, "17:00", "19:00"));
  assert.equal(flow.state().draft.picked.length, 2);
  assert.equal(flow.state().note!.refused, true);

  flow.toggle(zone(3, "08:00", "10:00"));
  assert.equal(flow.state().draft.picked.length, 1, "a second click drops it");
  flow.miss(2, 9 * 60);
  assert.match(flow.state().note!.text, /09:00 Thứ 3/);
});

test("going back keeps everything, and visited steps open directly while valid", async () => {
  const { flow } = start();
  await toReview(flow);
  const { draft } = flow.state();
  flow.go(1);
  assert.deepEqual([flow.state().step, flow.state().draft], [1, draft]);
  flow.choose({ subject: TUTOR.subjects[0] });
  assert.deepEqual(flow.state().draft.picked, draft.picked, "another subject has the same free time");
  flow.go(4);
  assert.equal(flow.state().step, 4);

  const { flow: early } = start();
  early.open();
  early.go(3);
  assert.equal(early.state().step, 1, "not visited yet");
});

test("fewer or more sessions a week keeps the picks and asks for the difference", async () => {
  const { flow } = start();
  await toReview(flow);
  flow.go(2);
  flow.choose({ perWeek: 1 });
  flow.go(4);
  assert.deepEqual([flow.state().step, flow.state().warned, flow.state().draft.picked.length], [3, true, 2]);
  assert.match(problem(3, flow.state(), TOMORROW)!, /thừa 1 buổi/);
  flow.go(2);
  flow.choose({ perWeek: 3 });
  flow.go(4);
  assert.match(problem(3, flow.state(), TOMORROW)!, /thêm 1 buổi/);
});

test("a new date, length or mode drops only the picks that no longer fit", async () => {
  const cases: [Parameters<RequestFlow["choose"]>[0], RegExp][] = [
    [{ startDate: "2027-01-11" }, /fromDate=2027-01-11/], [{ weeks: 12 }, /weeks=12/], [{ mode: "OFFLINE", place: HOME }, /mode=OFFLINE/],
  ];
  for (const [patch, asked] of cases) {
    const { flow } = start({ free: (path) => (asked.test(path) ? [WIDE[0], WIDE[2]] : WIDE) });
    await toReview(flow);
    flow.go(patch.mode ? 1 : 2);
    flow.choose(patch);
    assert.equal(flow.state().free.kind, "loading", "never the free time of the plan before");
    await settle();
    assert.deepEqual(check(flow.state().draft.picked, flow.state().free), { valid: [zone(1, "09:00", "11:00")], lost: [zone(3, "08:00", "10:00")] });
    flow.go(4);
    assert.equal(flow.state().step, 3);
    flow.toggle(zone(5, "17:00", "19:00"));
    assert.deepEqual(flow.state().draft.picked, [zone(1, "09:00", "11:00"), zone(5, "17:00", "19:00")]);
  }
});

test("an answer about an earlier plan that comes late is thrown away", async () => {
  const answers: Record<string, (zones: Block[]) => void> = {};
  const { flow } = start({ free: (path) => new Promise((done) => { answers[/weeks=(\d+)/.exec(path)![1]] = done; }) });
  flow.open();
  flow.choose({ mode: "ONLINE" });
  flow.choose({ weeks: 8 });
  answers["8"]([WIDE[0]]);
  await settle();
  answers["4"](WIDE);
  await settle();
  assert.deepEqual(flow.state().free, { kind: "ready", zones: [WIDE[0]] });
});

test("free time that does not load can be asked for again", async () => {
  let down = true;
  const { flow } = start({ free: () => { if (down) throw new Error("offline"); return WIDE; } });
  flow.open();
  flow.choose({ subject: TUTOR.subjects[0], mode: "ONLINE" });
  flow.next();
  await settle();
  flow.next();
  assert.match(problem(3, flow.state(), TOMORROW)!, /Thử lại/);
  down = false;
  await flow.reload();
  assert.equal(flow.state().free.kind, "ready");
});

test("closing keeps the draft; another tutor starts empty", async () => {
  const { flow } = start();
  await toReview(flow);
  const { draft } = flow.state();
  flow.close();
  flow.open();
  await settle();
  assert.deepEqual([flow.state().step, flow.state().draft], [4, draft]);
  assert.deepEqual(start().flow.state().draft.picked, []);
});

test("sends the same request as before, once, and starts over after it", async () => {
  const { flow, posts } = start();
  await toReview(flow);
  assert.equal(posts().length, 0);
  await Promise.all([flow.submit(), flow.submit()]);
  assert.deepEqual(posts(), [{
    path: "/v1/bookings/plans",
    body: {
      tutorId: "t1", subjectCode: "TOAN", levelCode: "THPT", mode: "ONLINE", sessionsPerWeek: 2, startDate: "2026-12-30", weeks: 4,
      preferredSlots: [{ dayOfWeek: 1, startTime: "09:00" }, { dayOfWeek: 3, startTime: "08:00" }],
    },
  }]);
  assert.equal(flow.state().sent!.planId, "p1");
  assert.deepEqual([flow.state().step, flow.state().draft.picked, flow.state().sending], [1, [], false]);
  flow.close();
  assert.ok(flow.state().sent, "still shown while the dialog fades out");
  flow.open();
  assert.equal(flow.state().sent, null);
});

test("nothing changes while the request is on its way, and closing does not hide the result", async () => {
  let answer = (_: unknown) => {};
  const { flow } = start({ post: () => new Promise((done) => { answer = done; }) });
  await toReview(flow);
  const sending = flow.submit();
  await settle();
  flow.choose({ perWeek: 5 });
  flow.go(1);
  assert.deepEqual([flow.state().step, flow.state().draft.perWeek], [4, 2]);
  flow.close();
  answer({ plan: { id: "p9" } });
  await sending;
  flow.open();
  assert.equal(flow.state().sent!.planId, "p9");
});

test("a lost session is not sent along when fewer a week are wanted instead of another one", async () => {
  let zones = WIDE;
  for (const back of ["next", "go"] as const) {
    zones = WIDE;
    const { flow, posts } = start({ free: () => zones });
    await toReview(flow);
    zones = [WIDE[0], WIDE[2]];
    await flow.reload();
    flow.go(2);
    flow.choose({ perWeek: 1 });
    if (back === "go") flow.go(4); else { flow.next(); flow.next(); }
    assert.deepEqual([flow.state().step, flow.state().draft.picked], [4, [zone(1, "09:00", "11:00")]]);
    await flow.submit();
    assert.deepEqual((posts()[0].body as { preferredSlots: unknown }).preferredSlots, [{ dayOfWeek: 1, startTime: "09:00" }]);
  }
});

/** The backend's instants: Wednesday 06/01/2027 and 13/01/2027 at 08:00 in Vietnam, Monday 04/01/2027 at 09:00. */
const WED = { startAt: "2027-01-06T01:00:00Z", endAt: "2027-01-06T03:00:00Z", side: "TUTOR" };
const WED_AFTER = { startAt: "2027-01-13T08:00:00+07:00", endAt: "2027-01-13T10:00:00+07:00", side: "TUTOR" };
const MON = { startAt: "2027-01-04T02:00:00Z", endAt: "2027-01-04T04:00:00Z", side: "LEARNER" };

test("a session taken meanwhile: back to the calendar, the date named, the rest kept", async () => {
  let zones = WIDE;
  const { flow, calls } = start({ free: () => zones, post: () => { throw new ApiError(409, "SCHEDULE_CONFLICT", "Trùng lịch hoặc không đủ 60 phút giữa hai ca", [WED, WED_AFTER]); } });
  await toReview(flow);
  const { draft } = flow.state();
  zones = [WIDE[0], WIDE[2]];
  await flow.submit();
  await settle();
  assert.deepEqual([flow.state().step, flow.state().sending, flow.state().sent], [3, false, null]);
  assert.equal(flow.state().error, "Ca học thứ 4, 08:00 – 10:00 ngày 06/01/2027 vừa không còn khả dụng. Vui lòng chọn ca khác.");
  assert.equal(calls.at(-1)!.body, undefined, "the free time is read again");
  assert.deepEqual(flow.state().draft, draft);
  assert.deepEqual(check(flow.state().draft.picked, flow.state().free), { valid: [zone(1, "09:00", "11:00")], lost: [zone(3, "08:00", "10:00")] });
});

test("a conflict says whose schedule it is, once per weekly session", () => {
  assert.equal(conflictText([MON]), "Bạn đã có lịch học trùng với ca thứ 2, 09:00 – 11:00 ngày 04/01/2027. Vui lòng chọn ca khác.");
  assert.equal(conflictText([MON, { ...MON, side: "TUTOR" }, WED]),
    "Bạn đã có lịch học trùng với ca thứ 2, 09:00 – 11:00 ngày 04/01/2027. Ca học thứ 4, 08:00 – 10:00 ngày 06/01/2027 vừa không còn khả dụng. Vui lòng chọn ca khác.");
  for (const none of [undefined, null, [], "x"]) assert.match(conflictText(none), /không còn trống/);
});

test("a start date that has passed since is caught before sending", async () => {
  const { flow, posts, setToday } = start();
  await toReview(flow);
  setToday("2026-12-30");
  await flow.submit();
  assert.deepEqual([posts().length, flow.state().sending, flow.state().step, flow.state().warned], [0, false, 2, true]);
});

test("a refusal goes to the step that can fix it, without technical text", async () => {
  const cases: [Error, number, RegExp][] = [
    [new ApiError(400, "SUBJECT_NOT_OFFERED", "Gia sư chưa được duyệt dạy môn/cấp học này"), 1, /chưa được duyệt/],
    [new ApiError(400, "INVALID_DATE_RANGE", "Ngày bắt đầu phải từ ngày mai"), 2, /ngày mai/],
    [new ApiError(400, "OUTSIDE_AVAILABILITY", "Ca nằm ngoài khoảng nhận dạy"), 3, /chọn giờ khác/],
    [new ApiError(409, "LEARNER_RESTRICTED", "Tài khoản bị tạm khóa đặt đơn mới"), 4, /tạm khóa/],
    [new ApiError(400, "VALIDATION_FAILED", "preferredSlots[0].startTime must not be null"), 4, /^Chưa gửi được yêu cầu/],
    [new ApiError(502, "HTTP_502", "Có lỗi xảy ra"), 4, /Tổng quan/],
    [new TypeError("Failed to fetch"), 4, /Tổng quan/],
  ];
  for (const [error, step, text] of cases) {
    let fail = true;
    const { flow } = start({ post: () => { if (fail) throw error; return { plan: { id: "p1" } }; } });
    await toReview(flow);
    const { draft } = flow.state();
    await flow.submit();
    assert.deepEqual([flow.state().step, flow.state().sending, flow.state().draft], [step, false, draft]);
    assert.match(flow.state().error!, text);
    fail = false;
    await settle();
    flow.go(4);
    await flow.submit();
    assert.ok(flow.state().sent, "works on the second try");
  }
});

const PLAN = {
  id: "old", tutorId: "t1", subjectCode: "TOAN", levelCode: "THCS", mode: "ONLINE", weeks: 8, startDate: "2026-11-23", endDate: "2027-01-17",
} as Renewal["plan"];
const OLD = [zone(1, "09:00", "11:00"), zone(3, "08:00", "10:00"), zone(5, "19:00", "21:00")];

test("a renewal has three steps, prefilled, and starts after the old period", async () => {
  const { flow, calls, posts } = start({ renew: { plan: PLAN, slots: OLD } });
  flow.open();
  await settle();
  assert.deepEqual([flow.first, flow.state().step], [2, 2]);
  assert.deepEqual(flow.state().draft, { subject: { subjectCode: "TOAN", levelCode: "THCS" }, mode: "ONLINE", perWeek: 3, startDate: "2027-01-18", weeks: 8, picked: OLD, place: null });
  assert.match(calls[0].path, /fromDate=2027-01-18&weeks=8&mode=ONLINE/);
  assert.equal(oldSlots(flow.state(), OLD)!.text, "Cả 3 ca học cũ vẫn còn khả dụng trong kỳ mới.");
  flow.go(1);
  assert.equal(flow.state().step, 2, "the subject and mode are those of the old period");
  flow.choose({ startDate: "2027-01-17" });
  flow.next();
  assert.match(problem(2, flow.state(), flow.earliest())!, /18\/01\/2027/);
  flow.choose({ startDate: "2027-01-18" });
  await settle();
  flow.next();
  flow.next();
  await Promise.all([flow.submit(), flow.submit()]);
  assert.deepEqual(posts(), [{
    path: "/v1/bookings/plans/old/renew",
    body: { sessionsPerWeek: 3, startDate: "2027-01-18", weeks: 8, preferredSlots: OLD.map(({ dayOfWeek, startTime }) => ({ dayOfWeek, startTime })) },
  }]);
  flow.close();
  flow.open();
  assert.ok(flow.state().sent, "a period is renewed once");
});

test("a renewal of a period that is over starts from tomorrow", () => {
  assert.equal(start({ renew: { plan: { ...PLAN, endDate: "2026-12-01", weeks: 6 }, slots: OLD } }).flow.state().draft.startDate, TOMORROW);
  assert.equal(start({ renew: { plan: { ...PLAN, endDate: TODAY }, slots: OLD } }).flow.state().draft.startDate, TOMORROW);
});

test("a renewal says which old sessions are gone and how many to choose", async () => {
  const { flow, posts } = start({ renew: { plan: PLAN, slots: OLD }, free: () => [WIDE[0], WIDE[1], zone(5, "17:00", "20:00"), zone(6, "08:00", "12:00")] });
  flow.open();
  await settle();
  assert.equal(oldSlots(flow.state(), OLD)!.text, "2 trong 3 ca học cũ vẫn còn khả dụng. Ca thứ 6, 19:00 – 21:00 không còn trống trong kỳ mới. Vui lòng chọn thêm 1 ca.");
  flow.next();
  flow.next();
  assert.equal(flow.state().step, 3);
  flow.toggle(zone(6, "08:00", "10:00"));
  assert.equal(oldSlots(flow.state(), OLD)!.text, "2 trong 3 ca học cũ vẫn còn khả dụng. Ca thứ 6, 19:00 – 21:00 không còn trống trong kỳ mới.");
  flow.next();
  await flow.submit();
  assert.deepEqual((posts()[0].body as { preferredSlots: unknown }).preferredSlots,
    [{ dayOfWeek: 1, startTime: "09:00" }, { dayOfWeek: 3, startTime: "08:00" }, { dayOfWeek: 6, startTime: "08:00" }]);

  const none = start({ renew: { plan: PLAN, slots: [OLD[2]] }, free: () => WIDE.slice(0, 2) }).flow;
  none.open();
  await settle();
  assert.equal(oldSlots(none.state(), [OLD[2]])!.text, "Ca thứ 6, 19:00 – 21:00 không còn trống trong kỳ mới. Vui lòng chọn thêm 1 ca.");
  assert.match(oldSlots({ ...none.state(), draft: { ...none.state().draft, perWeek: 2 } }, [OLD[2], zone(6, "08:00", "10:00")])!.text, /^Không ca học cũ nào còn khả dụng\. .*thêm 2 ca\.$/);
  // Nothing to choose from: the step itself says to change the plan.
  assert.equal(oldSlots({ ...none.state(), free: { kind: "ready", zones: [] } }, [OLD[2]])!.text, "Ca thứ 6, 19:00 – 21:00 không còn trống trong kỳ mới.");
});

test("two old sessions on one day keep the first, and a refusal of a renewal keeps the draft", async () => {
  const { flow } = start({
    renew: { plan: PLAN, slots: [OLD[0], zone(1, "18:00", "20:00"), OLD[1]] },
    post: () => { throw new ApiError(409, "RENEWAL_EXISTS", "Kỳ này đã có yêu cầu gia hạn"); },
  });
  flow.open();
  await settle();
  assert.deepEqual([flow.state().draft.perWeek, flow.state().draft.picked], [2, [OLD[0], OLD[1]]]);
  flow.next();
  flow.next();
  const { draft } = flow.state();
  await flow.submit();
  assert.deepEqual([flow.state().step, flow.state().error, flow.state().draft], [4, "Kỳ này đã có yêu cầu gia hạn", draft]);
});

test("the list on small screens has the sessions the calendar can give", () => {
  const zones = [zone(1, "08:15", "11:00")];
  assert.deepEqual(sessionsOn(zones, 1).map((b) => b.startTime), ["08:30", "09:00"]);
  assert.deepEqual(placeIn(zones, 1, 10 * 60 + 30), zone(1, "09:00", "11:00"));
  assert.equal(placeIn(zones, 2, 9 * 60), null);
});

const store = new Map<string, string>();
const tab = {
  get length() { return store.size; },
  key: (i: number) => [...store.keys()][i] ?? null,
  getItem: (k: string) => store.get(k) ?? null,
  setItem: (k: string, v: string) => void store.set(k, v),
  removeItem: (k: string) => void store.delete(k),
};
const useTab = (value: object) => Object.defineProperty(globalThis, "sessionStorage", { configurable: true, value });

test("a draft survives the page, for the same account, tutor and operation only, until it is sent", async () => {
  useTab(tab);
  const mine = bookingKey("me", "t1", "new");
  await toReview(start({ draftKey: mine }).flow);
  for (const other of [bookingKey("you", "t1", "new"), bookingKey("me", "t2", "new"), bookingKey("me", "t1", "renew-p1")]) {
    assert.equal(start({ draftKey: other }).flow.state().reached, 1);
  }

  // Monday is taken by now: the calendar checks the picks before the review shows them.
  const back = start({ draftKey: mine, free: () => [WIDE[1]] });
  assert.deepEqual([back.flow.state().open, back.flow.state().step, back.flow.state().draft.subject?.levelCode], [false, 3, "THPT"]);
  back.flow.open();
  await settle();
  assert.deepEqual(check(back.flow.state().draft.picked, back.flow.state().free).lost, [zone(1, "09:00", "11:00")]);

  const late = start({ draftKey: mine, day: "2027-02-01" }).flow;
  assert.equal(late.state().step, 2); // the start date has passed

  const again = start({ draftKey: mine });
  again.flow.open();
  await settle();
  again.flow.next();
  await again.flow.submit();
  assert.equal(again.flow.state().sent?.planId, "p1");
  assert.equal(store.size, 0);
});

test("a subject or mode the tutor has dropped is asked again, not swapped for the one left", async () => {
  useTab(tab);
  await toReview(start({ draftKey: "k" }).flow); // TOAN THPT, ONLINE
  const back = (tutor: Partial<typeof TUTOR>) => start({ draftKey: "k", tutor: { ...TUTOR, ...tutor } }).flow.state();

  const subject = back({ subjects: [TUTOR.subjects[0]] });
  assert.deepEqual([subject.step, subject.reached, subject.draft.subject, subject.draft.mode], [1, 1, null, "ONLINE"]);
  assert.match(subject.error ?? "", /môn và cấp học bạn đã chọn/);

  const mode = start({ draftKey: "k", tutor: { ...TUTOR, teachingMode: "OFFLINE" } }).flow.state();
  assert.deepEqual([mode.step, mode.draft.subject?.levelCode, mode.draft.mode], [1, "THPT", null]);
  assert.match(mode.error ?? "", /hình thức học bạn đã chọn/);

  assert.equal(back({}).error, null);
  store.clear();
});

test("a stored draft that makes no sense, or a tab that stores nothing, starts empty", async () => {
  useTab(tab);
  for (const bad of ["{", "7", "{}", JSON.stringify({ draft: { perWeek: 99, weeks: 4, startDate: "x", picked: [] } }), JSON.stringify({ reached: 3, draft: { perWeek: 2, weeks: 4, startDate: TOMORROW, picked: [null] } })]) {
    store.set("k", bad);
    assert.deepEqual([start({ draftKey: "k" }).flow.state().step, start({ draftKey: "k" }).flow.state().draft.picked], [1, []], bad);
  }
  Object.defineProperty(globalThis, "sessionStorage", { configurable: true, get() { throw new Error("denied"); } });
  await toReview(start({ draftKey: "k" }).flow);
});

test("signing out removes the drafts of this account", () => {
  useTab(tab);
  store.clear();
  keepBooking(bookingKey("me", "t1", "new"), { a: 1 });
  keepBooking(bookingKey("you", "t1", "new"), { a: 1 });
  forget("me");
  assert.deepEqual([...store.keys()], [bookingKey("you", "t1", "new")]);
});

test("the place is sent only in person, and a refused one brings the learner back to where it is chosen", async () => {
  const online = start();
  await toReview(online.flow);
  online.flow.choose({ place: HOME });
  await online.flow.submit();
  assert.ok(!("place" in (online.posts()[0].body as object)));

  const { flow, posts } = start({ post: () => { throw new ApiError(409, "OUT_OF_TRAVEL_RANGE", "Ngoài phạm vi"); } });
  await toReview(flow);
  flow.choose({ mode: "OFFLINE", place: HOME });
  await settle();
  await flow.submit();
  assert.deepEqual((posts()[0].body as { place: unknown }).place, HOME);
  assert.deepEqual([flow.state().step, flow.state().error, flow.state().draft.picked.length], [1, "Ngoài phạm vi", 2]);
});

test("a renewal in person asks for the place on its first step", async () => {
  const { flow } = start({ renew: { plan: { ...PLAN, mode: "OFFLINE" }, slots: OLD }, post: () => { throw new ApiError(409, "TRAVEL_RANGE_NOT_SET", "Chưa khai"); } });
  flow.open();
  await settle();
  flow.next();
  assert.equal(flow.state().step, 2);
  assert.match(problem(2, flow.state(), TOMORROW)!, /địa điểm/);
  flow.choose({ place: HOME });
  flow.next();
  flow.next();
  await flow.submit();
  assert.deepEqual([flow.state().step, flow.state().error], [2, "Chưa khai"]);
});
