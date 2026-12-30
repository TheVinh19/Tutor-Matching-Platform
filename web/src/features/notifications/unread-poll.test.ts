import assert from "node:assert/strict";
import { afterEach, beforeEach, mock, test } from "node:test";
import { pollUnread } from "./unread-poll.ts";

const page = Object.assign(new EventTarget(), { visibilityState: "visible" });
Object.assign(globalThis, { document: page });
const turn = (state: "visible" | "hidden") => { page.visibilityState = state; page.dispatchEvent(new Event("visibilitychange")); };
const settle = async () => { for (let i = 0; i < 10; i++) await Promise.resolve(); };
const wait = async (ms: number) => { mock.timers.tick(ms); await settle(); };

let answers: { resolve: (count: number) => void; reject: () => void; signal: AbortSignal }[];
let shown: number[];
let poll: ReturnType<typeof pollUnread>;
const start = () => pollUnread((signal) => new Promise<number>((resolve, reject) => { answers.push({ resolve, reject, signal }); signal.addEventListener("abort", reject); }), (count) => shown.push(count));
const answer = async (i: number, count: number) => { answers[i].resolve(count); await settle(); };

beforeEach(() => { mock.timers.enable({ apis: ["setTimeout"] }); page.visibilityState = "visible"; answers = []; shown = []; poll = start(); });
afterEach(() => { poll.stop(); mock.timers.reset(); });

test("asks at once, then 30 seconds after each answer, and never twice at a time", async () => {
  assert.equal(answers.length, 1);
  await wait(19_999); // no answer yet
  turn("visible");
  assert.equal(answers.length, 1);
  await answer(0, 3);
  await wait(29_999);
  assert.equal(answers.length, 1);
  await wait(1);
  assert.equal(answers.length, 2);
  answers[1].reject(); // a failure keeps the number and the rhythm
  await settle();
  await wait(30_000);
  assert.equal(answers.length, 3);
  assert.deepEqual(shown, [3]);
});

test("rests while the tab is hidden and asks at once when it is back, with one timer", async () => {
  await answer(0, 3);
  turn("hidden");
  await wait(300_000);
  assert.equal(answers.length, 1);
  turn("visible");
  assert.equal(answers.length, 2);
  await answer(1, 4);
  for (let i = 0; i < 3; i++) { turn("hidden"); turn("visible"); await answer(2 + i, 4); }
  assert.equal(answers.length, 5);
  await wait(30_000);
  assert.equal(answers.length, 6);
});

test("hidden while an answer is on its way: no timer is left behind", async () => {
  turn("hidden");
  await answer(0, 3);
  await wait(300_000);
  assert.equal(answers.length, 1);
});

test("back while an old question is still open: asked again at once, the old answer is not looked at", async () => {
  turn("hidden");
  assert.equal(answers[0].signal.aborted, true);
  turn("visible");
  assert.equal(answers.length, 2);
  await answer(1, 7);
  await answer(0, 3);
  assert.deepEqual(shown, [7]);
  await wait(30_000);
  assert.equal(answers.length, 3);
});

test("a question without an answer is given up after 20 seconds", async () => {
  await wait(20_000);
  assert.equal(answers[0].signal.aborted, true);
  await wait(30_000);
  assert.equal(answers.length, 2);
});

test("a late answer does not replace the count of a mark", async () => {
  await answer(0, 5);
  await wait(30_000);
  poll.set(4); // marked while the second question is open
  await answer(1, 5);
  assert.deepEqual(shown, [5, 4]);
  await wait(30_000);
  await answer(2, 6);
  assert.deepEqual(shown, [5, 4, 6]);
});

test("stopped: nothing is asked or shown, whatever still arrives", async () => {
  poll.stop();
  assert.equal(answers[0].signal.aborted, true);
  await answer(0, 9);
  poll.set(8);
  turn("hidden");
  turn("visible");
  await wait(300_000);
  assert.deepEqual([shown, answers.length], [[], 1]);
});
