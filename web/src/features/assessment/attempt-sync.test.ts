import assert from "node:assert/strict";
import { afterEach, beforeEach, mock, test } from "node:test";
import { openSheet, type Answer, type AnswerAt, type LastAnswer, type SaveReply, type Sheet } from "./answers.ts";
import { attemptSync, type AttemptState } from "./attempt-sync.ts";

const DEADLINE = 1_000_000;
/** The server takes answers for a minute after the deadline. */
const CUT_OFF = DEADLINE + 60_000;
let time = 0;

beforeEach(() => {
  time = DEADLINE - 30_000;
  mock.timers.enable({ apis: ["setTimeout"] });
});
afterEach(() => mock.timers.reset());

/** Lets everything that waits for a reply go on. */
const settle = () => new Promise((done) => setImmediate(done));
async function pass(seconds: number) {
  for (let i = 0; i < seconds; i++) {
    time += 1000;
    mock.timers.tick(1000);
    await settle();
  }
}

/** The rules of Attempts.java for one attempt with two questions. */
function server() {
  const answers: Record<number, Answer & { answerId: string | null }> = { 1: { choice: null, version: 0, answerId: null }, 2: { choice: null, version: 0, answerId: null } };
  let closed = false;
  const refuse = (code: string) => { throw Object.assign(new Error(code), { status: 409, code }); };
  const apply = (given: (AnswerAt & { sent?: LastAnswer["sent"] })[]) => {
    const { saved, conflicts }: SaveReply = { saved: [], conflicts: [] };
    for (const { position, choice, version, answerId, sent } of given) {
      const here = answers[position];
      if (here.version === version || (here.choice !== choice && sent?.includes(here.answerId!))) answers[position] = { choice, version: here.version + 1, answerId };
      else if (here.choice !== choice) {
        conflicts.push({ position, ...here });
        continue;
      }
      saved.push({ position, version: answers[position].version });
    }
    return { saved, conflicts };
  };
  return {
    answers,
    closed: () => closed,
    save(given: AnswerAt[]) {
      if (closed) refuse("ALREADY_SUBMITTED");
      if (time >= CUT_OFF) refuse("TIME_OVER");
      return apply(given);
    },
    submit(given: LastAnswer[]) {
      if (!closed && time < CUT_OFF) apply(given);
      closed = true;
      return { 1: answers[1].choice, 2: answers[2].choice };
    },
  };
}

type Way = "ok" | "reply lost" | "never sent" | "no reply" | "arrives late" | "stuck on the way";
/** A browser with the attempt open. save and submit say how the next requests travel; the last entry holds for the rest. */
async function browser(s: ReturnType<typeof server>, { save, submit }: { save: Way[]; submit: Way[] }, sheet?: Sheet) {
  let state: AttemptState | undefined;
  let stored: Sheet["unsent"] = {};
  const results: unknown[] = [], sent: string[] = [];
  const travel = async <T>(name: string, ways: Way[], signal: AbortSignal, act: () => T): Promise<T> => {
    sent.push(name);
    const way = ways.length > 1 ? ways.shift()! : ways[0];
    if (way === "never sent") throw new TypeError("Failed to fetch");
    if (way === "stuck on the way") { // the browser has given up long before it arrives
      setTimeout(() => { try { act(); } catch { /* refused, and nobody hears of it */ } }, 18_000);
      return new Promise((_, lost) => signal.addEventListener("abort", () => lost(signal.reason)));
    }
    if (way === "arrives late") await new Promise((done) => setTimeout(done, 3000));
    const reply = act();
    if (way === "reply lost") throw new TypeError("Failed to fetch");
    if (way === "no reply") return new Promise((_, lost) => signal.addEventListener("abort", () => lost(signal.reason)));
    return reply;
  };
  const items = [1, 2].map((position) => ({ position, type: "ESSAY" as const, chosen: null, text: s.answers[position].choice, version: s.answers[position].version, answerId: s.answers[position].answerId }));
  const sync = attemptSync({
    sheet: sheet ?? openSheet(items, null), now: () => time, deadline: DEADLINE,
    save: (given, signal) => travel("save", save, signal, () => s.save(given)),
    submit: (given, signal) => travel("submit", submit, signal, () => s.submit(given)),
    keep: (unsent) => { stored = unsent; }, show: (next) => { state = next; }, done: (result) => results.push(result),
  });
  const stop = sync.start();
  await settle();
  return { ...sync, stop, results, sent, state: () => state!, stored: () => stored };
}
/** The learner chooses A, corrects it to B, and the time runs out before any reply. */
async function correctedAtTheEnd(b: Awaited<ReturnType<typeof browser>>) {
  b.pick(1, "A");
  await settle();
  b.pick(1, "B");
  await settle();
  time = DEADLINE;
  b.timeUp();
  await settle();
}

test("the last answer counts while the reply to the one before is still on its way", async () => {
  const s = server();
  const b = await browser(s, { save: ["no reply"], submit: ["ok"] });
  await correctedAtTheEnd(b);
  assert.deepEqual(b.results, [{ 1: "B", 2: null }]);
  await pass(20); // the old request gives up
  assert.deepEqual(b.sent, ["save", "submit"]);
  assert.deepEqual(b.stored(), {}, "nothing is left for signing out to ask about");
});

test("the last answer counts when the reply to the one before was lost", async () => {
  const s = server();
  const b = await browser(s, { save: ["reply lost"], submit: ["ok"] });
  await correctedAtTheEnd(b);
  assert.deepEqual(b.results, [{ 1: "B", 2: null }]);
});

test("the older answer changes nothing when it arrives after the submission", async () => {
  const s = server();
  const b = await browser(s, { save: ["arrives late"], submit: ["ok"] });
  await correctedAtTheEnd(b);
  await pass(10);
  assert.equal(s.answers[1].choice, "B");
  assert.deepEqual(b.results, [{ 1: "B", 2: null }]);
  assert.deepEqual(b.sent, ["save", "submit"]);
  assert.deepEqual(b.stored(), {});
});

test("a connection that comes back within the minute is enough", async () => {
  const s = server();
  const b = await browser(s, { save: ["reply lost", "never sent"], submit: ["never sent", "never sent", "ok"] });
  await correctedAtTheEnd(b);
  assert.deepEqual(b.results, []);
  assert.equal(b.state().overError?.message, "Failed to fetch");
  assert.equal(b.stored()[1].choice, "B", "kept in case the tab is closed now");
  await pass(11);
  assert.deepEqual(b.results, [{ 1: "B", 2: null }]);
});

test("a submission without a reply is sent again, not waited for", async () => {
  const s = server();
  const b = await browser(s, { save: ["no reply"], submit: ["no reply", "ok"] });
  await correctedAtTheEnd(b);
  await pass(16);
  assert.deepEqual(b.results, [{ 1: "B", 2: null }]);
  assert.ok(time < CUT_OFF);
});

test("at the online event the submission goes at once", async () => {
  const s = server();
  const b = await browser(s, { save: ["never sent"], submit: ["never sent", "ok"] });
  await correctedAtTheEnd(b);
  b.online();
  await settle();
  assert.deepEqual(b.results, [{ 1: "B", 2: null }]);
});

test("an answer of another device stays", async () => {
  const s = server();
  const b = await browser(s, { save: ["never sent"], submit: ["ok"] });
  s.save([{ position: 1, choice: "C", version: 0, answerId: "theirs" }]); // while this page is open
  await correctedAtTheEnd(b);
  assert.deepEqual(b.results, [{ 1: "C", 2: null }]);
});

test("an answer of another device stays, also when it is the letter that never got through from here", async () => {
  const s = server();
  const b = await browser(s, { save: ["never sent"], submit: ["ok"] });
  s.save([{ position: 1, choice: "A", version: 0, answerId: "theirs" }]);
  await correctedAtTheEnd(b);
  assert.deepEqual(b.results, [{ 1: "A", 2: null }]);
});

test("an answer that was taken back does not return when its request arrives at last", async () => {
  const s = server();
  s.save([{ position: 1, choice: "A", version: 0, answerId: "earlier" }]);
  time = DEADLINE - 60_000;
  const b = await browser(s, { save: ["stuck on the way", "ok"], submit: ["ok"] });
  b.pick(1, "B");
  await settle();
  b.pick(1, "A");
  await pass(16); // given up after 10 s, A goes out 5 s later
  assert.equal(b.state().saving.kind, "saved");
  assert.deepEqual(b.stored(), {});
  await pass(5); // B arrives
  await b.submit();
  assert.deepEqual(b.results, [{ 1: "A", 2: null }]);
});

test("after the end nothing can be chosen, also before the page has noticed", async () => {
  const s = server();
  const b = await browser(s, { save: ["ok"], submit: ["never sent", "ok"] });
  b.pick(1, "A");
  await settle();
  time = DEADLINE;
  b.pick(1, "B"); // the clock of the page has not ticked yet
  b.pick(2, "B");
  await pass(6);
  assert.deepEqual(b.results, [{ 1: "A", 2: null }]);
});

test("during the exam a save without a reply is sent again and does not hold up the others", async () => {
  const s = server();
  const b = await browser(s, { save: ["no reply", "reply lost", "ok"], submit: ["ok"] });
  b.pick(1, "A");
  await settle();
  b.pick(1, "B");
  b.pick(2, "C");
  await pass(21); // the first gives up after 10 s, the next two follow 5 s apart
  assert.deepEqual([s.answers[1].choice, s.answers[2].choice], ["B", "C"]);
  assert.deepEqual(b.state().sheet.conflicts, {}, "my own answers are not another device");
  assert.equal(b.state().saving.kind, "saved");
  await b.submit();
  assert.deepEqual(b.results, [{ 1: "B", 2: "C" }]);
});

test("a page that was left sends nothing any more", async () => {
  const s = server();
  const b = await browser(s, { save: ["never sent"], submit: ["no reply"] });
  await correctedAtTheEnd(b);
  b.stop();
  const before = b.sent.length;
  await pass(30);
  assert.equal(b.sent.length, before);
});

test("an essay is saved when the writer pauses, or after ten seconds of writing", async () => {
  const s = server();
  const b = await browser(s, { save: ["ok"], submit: ["ok"] });
  b.pick(1, "M", true);
  b.pick(1, "Mùa", true);
  await settle();
  assert.deepEqual(b.sent, []);
  await pass(1);
  assert.equal(s.answers[1].choice, "Mùa");
  for (let i = 0; i < 24; i++) { // two letters a second, never a pause
    b.pick(1, "Mùa thu " + "x".repeat(i), true);
    time += 500;
    mock.timers.tick(500);
    await settle();
  }
  assert.deepEqual(b.sent, ["save", "save"]);
});

test("what was written last goes with the submission, also when the time runs out", async () => {
  for (const end of ["button", "clock"]) {
    const s = server();
    const b = await browser(s, { save: ["ok"], submit: ["ok"] });
    b.pick(1, "Kết bài", true);
    if (end === "button") await b.submit();
    else b.timeUp();
    await settle();
    assert.deepEqual(b.results, [{ 1: "Kết bài", 2: null }]);
  }
});
