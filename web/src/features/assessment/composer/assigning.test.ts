import assert from "node:assert/strict";
import { beforeEach, test } from "node:test";
import { forget, unsaved } from "../../../lib/keep.ts";
import { assigning, type AssignOptions, type AssignRequest } from "./assigning.ts";

const store = new Map<string, string>();
let denied = false;
const use = <T,>(value: T) => { if (denied) throw new Error("denied"); return value; };
Object.defineProperty(globalThis, "localStorage", { value: {
  get length() { return use(store.size); },
  key: (i: number) => use([...store.keys()][i] ?? null),
  getItem: (k: string) => use(store.get(k) ?? null),
  setItem: (k: string, v: string) => use(void store.set(k, v)),
  removeItem: (k: string) => use(void store.delete(k)),
} });
beforeEach(() => {
  store.clear();
  denied = false;
});

const options: AssignOptions = { planId: "plan", shuffleOptions: true, dueAt: "2026-12-26T10:00:00.000Z", answerPolicy: "AFTER_SUBMIT", acceptMock: false };
const lost = () => { throw new TypeError("Failed to fetch"); };
const status = (code: number) => () => { throw Object.assign(new Error("x"), { status: code }); };
/** One exam for each id, as on the server. reply: what the browser gets to see. */
function server() {
  const exams: AssignRequest[] = [];
  let reply: () => void = () => {};
  return {
    exams,
    replies: (how: () => void) => { reply = how; },
    post: async (r: AssignRequest) => {
      if (!exams.some((e) => e.clientRequestId === r.clientRequestId)) exams.push(r);
      reply();
    },
  };
}

test("a lost reply and a reload send the same request again", async () => {
  const s = server();
  s.replies(() => {
    assert.equal(store.size, 1, "stored before it is sent");
    lost();
  });
  await assert.rejects(assigning("me", "draft", s.post).start(options, 7));

  const reloaded = assigning("me", "draft", s.post);
  assert.deepEqual(reloaded.waiting(), [{ ...options, revision: 7, clientRequestId: s.exams[0].clientRequestId }]);
  s.replies(status(503));
  const { clientRequestId } = s.exams[0];
  await assert.rejects(reloaded.again(clientRequestId)); // no answer about the exam either
  assert.equal(reloaded.waiting().length, 1);
  s.replies(() => {});
  await reloaded.again(clientRequestId);
  assert.equal(s.exams.length, 1);
  assert.deepEqual(reloaded.waiting(), []);
  assert.equal(store.size, 0);
});

test("while the outcome is open nothing else goes out, also from another tab", async () => {
  const s = server();
  s.replies(lost);
  const one = assigning("me", "draft", s.post), other = assigning("me", "draft", s.post);
  await assert.rejects(one.start(options, 7));
  await assert.rejects(other.start({ ...options, shuffleOptions: false }, 7), /chưa có phản hồi/);
  assert.equal(s.exams.length, 1);
  s.replies(() => {});
  const { clientRequestId } = one.waiting()[0];
  await other.again(clientRequestId);
  await assert.rejects(one.again(clientRequestId), /tab khác/);
  assert.equal(s.exams.length, 1);
});

test("a tab that still shows an older request leaves the newer one alone", async () => {
  const s = server();
  s.replies(lost);
  const one = assigning("me", "draft", s.post), other = assigning("me", "draft", s.post);
  await assert.rejects(one.start(options, 7));
  const shown = one.waiting()[0].clientRequestId;
  other.drop(shown);
  await assert.rejects(other.start({ ...options, shuffleOptions: false }, 7));
  const newer = other.waiting()[0];

  one.drop(shown);
  assert.deepEqual(one.waiting(), [newer]);
  await assert.rejects(one.again(shown), /tab khác/);
  assert.equal(s.exams.length, 2, "nothing was sent");
  assert.deepEqual(one.waiting(), [newer]);
});

test("a late reply to an older request leaves the newer one alone", async () => {
  for (const late of [() => {}, status(409)]) {
    store.clear();
    let answer = () => {};
    const first = assigning("me", "draft", async () => { await new Promise<void>((done) => { answer = done; }); late(); });
    const sent = first.start(options, 7).catch(() => {});
    const other = assigning("me", "draft", async () => lost());
    other.drop(other.waiting()[0].clientRequestId);
    await assert.rejects(other.start(options, 8));
    const newer = other.waiting()[0];
    answer();
    await sent;
    assert.deepEqual(other.waiting(), [newer]);
  }
});

test("whoever gives the draft learns which exam it became", async () => {
  const a = assigning("me", "exam-id", async () => "exam 1");
  assert.equal(await a.start(options, 7), "exam 1");
});

test("the same draft can be given again on purpose: after success and after dropping the request", async () => {
  const s = server();
  const a = assigning("me", "draft", s.post);
  await a.start(options, 7);
  await a.start(options, 7);
  assert.equal(s.exams.length, 2);
  s.replies(lost);
  await assert.rejects(a.start(options, 7));
  a.drop(a.waiting()[0].clientRequestId);
  s.replies(() => {});
  await a.start(options, 7);
  assert.equal(new Set(s.exams.map((e) => e.clientRequestId)).size, 4);
});

test("a refusal is an outcome, a login page or an error on the way is not", async () => {
  for (const [code, open] of [[400, false], [404, false], [409, false], [401, true], [429, true], [500, true], [502, true]] as const) {
    const a = assigning("me", `draft${code}`, async () => status(code)());
    await assert.rejects(a.start(options, 1));
    assert.equal(a.waiting().length === 1, open, String(code));
  }
});

test("accounts and drafts do not see each other's requests, and signing out keeps them", async () => {
  await assert.rejects(assigning("me", "draft", async () => lost()).start(options, 1));
  assert.equal(assigning("you", "draft", async () => {}).waiting().length, 0);
  assert.equal(assigning("me", "other", async () => {}).waiting().length, 0);
  assert.equal(unsaved("me"), false);
  forget("me");
  assert.equal(assigning("me", "draft", async () => {}).waiting().length, 1);
});

test("without localStorage the page itself remembers, and says that leaving would lose it", async () => {
  denied = true;
  const s = server();
  s.replies(lost);
  const a = assigning("me", "draft", s.post);
  await assert.rejects(a.start(options, 7));
  assert.equal(a.onlyHere(), true);
  await assert.rejects(a.start(options, 7), /chưa có phản hồi/);
  s.replies(() => {});
  await a.again(a.waiting()[0].clientRequestId);
  assert.equal(s.exams.length, 1);
  assert.equal(a.onlyHere(), false);
  assert.deepEqual(a.waiting(), []);
});

test("something else under the key is no request", () => {
  for (const junk of ["{", "[]", "1", "{\"clientRequestId\":\"x\"}"]) {
    store.set("assign:me:draft", junk);
    assert.equal(assigning("me", "draft", async () => {}).waiting().length, 0);
  }
});

test("each class has a request of its own: one that is open does not hold up the others", async () => {
  const s = server();
  const a = assigning("me", "draft", async (r) => { await s.post(r); if (r.planId === "B") lost(); if (r.planId === "C") status(409)(); });
  await a.start({ ...options, planId: "A" }, 7);
  await assert.rejects(a.start({ ...options, planId: "B" }, 7));
  await assert.rejects(a.start({ ...options, planId: "C" }, 7));
  await a.start({ ...options, planId: "A" }, 7);
  assert.deepEqual(a.waiting().map((r) => r.planId), ["B"]);
  await assert.rejects(a.start({ ...options, planId: "B" }, 7), /chưa có phản hồi/);
  s.replies(() => {});
  await assigning("me", "draft", s.post).again(a.waiting()[0].clientRequestId);
  assert.equal(s.exams.filter((e) => e.planId === "B").length, 1);
  assert.deepEqual(a.waiting(), []);
});

test("a request stored before there could be several classes is still sent again", async () => {
  const old = { ...options, clientRequestId: "old", revision: 3 };
  store.set("assign:me:draft", JSON.stringify(old));
  const s = server(), a = assigning("me", "draft", s.post);
  assert.deepEqual(a.waiting(), [old]);
  await a.again("old");
  assert.deepEqual(s.exams, [old]);
  assert.equal(store.size, 0);
});
