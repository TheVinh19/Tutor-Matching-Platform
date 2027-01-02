import assert from "node:assert/strict";
import { test } from "node:test";
import { eventQueue, nearest, stopwatch, type WatchEvent } from "./watch.ts";

const settle = () => new Promise((done) => setImmediate(done));

test("the question in the middle counts, else the one closest to it", () => {
  const boxes = [{ position: 1, top: -200, bottom: 90 }, { position: 2, top: 100, bottom: 300 }, { position: 3, top: 320, bottom: 900 }];
  assert.equal(nearest(boxes, 400, 800), 3);
  assert.equal(nearest(boxes, 305, 610), 2);
  assert.equal(nearest([{ position: 1, top: 10, bottom: 50 }], 400, 800), 1); // a short first question at the top of the page
  assert.equal(nearest([{ position: 1, top: -90, bottom: -10 }, { position: 2, top: 900, bottom: 950 }], 400, 800), null); // none can be seen
  assert.equal(nearest([{ position: 1, top: 0, bottom: 0 }], 400, 800), null); // hidden behind the pages of the exam
});

test("a stopwatch goes on from what was counted before a reload, without the time in between", () => {
  const first = stopwatch({});
  first.tick(1, 1000);
  first.tick(1, 2000);
  first.tick(2, 3000); // the second belongs to what was seen until now
  first.tick(2, 4500);
  assert.deepEqual(first.seconds(), { 1: 2, 2: 1 });
  const again = stopwatch(first.counted());
  again.tick(2, 60_000);
  again.tick(2, 60_500);
  assert.deepEqual(again.seconds(), { 1: 2, 2: 2 });
});

test("time away from the page is not counted, time without a connection is", () => {
  const watch = stopwatch({});
  for (let at = 0; at <= 300_000; at += 1000) watch.tick(1, at); // five minutes offline look like any other
  watch.tick(null, 301_000);
  watch.tick(null, 400_000);
  watch.tick(1, 401_000);
  assert.deepEqual(watch.seconds(), { 1: 301 });
  watch.tick(1, 900_000); // the device slept
  assert.deepEqual(watch.seconds(), { 1: 301 });
});

test("events wait for the connection and go out once, in order", async () => {
  let online = false;
  const arrived: WatchEvent[] = [];
  const queue = eventQueue(async (events) => {
    if (!online) throw Object.assign(new Error("offline"), { status: 0 });
    arrived.push(...events);
  }, () => 1000);
  queue.add("OFFLINE");
  await settle();
  queue.add("HIDDEN");
  await settle();
  assert.equal(arrived.length, 0);
  online = true;
  queue.add("ONLINE");
  await settle();
  await settle();
  assert.deepEqual(arrived.map((e) => e.kind), ["OFFLINE", "HIDDEN", "ONLINE"]);
  assert.equal(new Set(arrived.map((e) => e.clientId)).size, 3);
});

test("events the server refuses are dropped", async () => {
  let calls = 0;
  const queue = eventQueue(async () => { calls++; throw Object.assign(new Error("closed"), { status: 409 }); }, () => 0);
  queue.add("HIDDEN");
  await settle();
  await queue.flush();
  assert.equal(calls, 1);
});
