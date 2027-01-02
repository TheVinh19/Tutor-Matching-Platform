import assert from "node:assert/strict";
import { afterEach, beforeEach, mock, test } from "node:test";
import { draftSync, idPer, keeper, LONGEST_MS, readKept, type DraftState, type KeptWork, type Work } from "./draft-sync.ts";
import type { HomeworkDraft } from "@/types/api";

beforeEach(() => mock.timers.enable({ apis: ["setTimeout", "Date"] }));
afterEach(() => mock.timers.reset());
const settle = () => new Promise((done) => setImmediate(done));
async function pass(ms: number) {
  for (let i = 0; i < ms; i += 500) { mock.timers.tick(500); await settle(); }
}
const draft = (revision: number, text = ""): HomeworkDraft => ({ revision, answers: {}, text, files: [], savedAt: revision ? "2027-01-10T08:00:00Z" : null });
const offline = () => { throw new Error("lost"); };

/** The rules of Submissions.save, and what the browser kept. */
function open(server: HomeworkDraft, kept: KeptWork | null = null) {
  const here = { server, kept, state: null as unknown as DraftState, calls: 0, before: (() => {}) as () => unknown };
  const sync = draftSync({
    draft: server, kept, keep: (k) => { here.kept = k; }, show: (s) => { here.state = s; },
    save: async (revision: number, work: Work) => {
      here.calls++;
      await here.before();
      if (revision !== here.server.revision) {
        if (work.text === here.server.text) return here.server;
        throw Object.assign(new Error("changed"), { status: 409, code: "DRAFT_CHANGED", details: here.server });
      }
      return (here.server = { ...draft(revision + 1, work.text) });
    },
  });
  sync.start();
  return { here, sync, type: (text: string) => sync.edit((w) => ({ ...w, text })) };
}

test("saved at the next pause, and while writing on and on", async () => {
  const { here, type } = open(draft(0));
  type("a");
  type("ab");
  assert.equal(here.calls, 0);
  assert.equal(here.kept?.text, "ab");
  await pass(1000);
  assert.deepEqual([here.calls, here.server.text, here.kept, here.state.saving.kind], [1, "ab", null, "saved"]);
  for (let i = 0; i < LONGEST_MS / 500 + 1; i++) { type(`c${i}`); await pass(500); }
  assert.equal(here.calls, 2);
});

test("a lost connection keeps the work and sends it when it is back", async () => {
  const { here, type } = open(draft(0));
  here.before = offline;
  type("quan trọng");
  await pass(1000);
  assert.equal(here.state.saving.kind, "offline");
  assert.equal(here.kept?.text, "quan trọng");
  here.before = () => {};
  await pass(5000);
  assert.deepEqual([here.server.text, here.kept], ["quan trọng", null]);
});

test("what is typed during a request is not lost", async () => {
  const { here, type, sync } = open(draft(0));
  let reply = () => {};
  here.before = () => new Promise<void>((done) => { reply = done; });
  type("một");
  await pass(1000);
  type("một hai");
  here.before = () => {};
  reply();
  assert.equal(await sync.flush(), true);
  assert.deepEqual([here.server.text, here.state.work.text, here.kept], ["một hai", "một hai", null]);
});

test("a change in another tab lets the learner choose", async () => {
  for (const whose of ["mine", "theirs"] as const) {
    const { here, type, sync } = open(draft(3, "cũ"));
    here.server = draft(4, "tab kia");
    type("tab này");
    await pass(1000);
    assert.equal(here.state.theirs?.text, "tab kia");
    assert.equal(here.state.work.text, "tab này");
    assert.equal(await sync.flush(), false);
    sync.choose(whose);
    await settle();
    assert.equal(here.state.theirs, null);
    assert.equal(here.state.work.text, whose === "mine" ? "tab này" : "tab kia");
    assert.equal(here.server.text, whose === "mine" ? "tab này" : "tab kia");
    assert.equal(here.kept, null);
  }
});

test("a reload brings back what the server never got", async () => {
  const same = open(draft(2, "cũ"), { ...draft(2), revision: 2, text: "mới" });
  await settle();
  assert.equal(same.here.server.text, "mới");
  const elsewhere = open(draft(5, "máy khác"), { ...draft(2), revision: 2, text: "máy này" });
  await settle();
  assert.equal(elsewhere.here.calls, 0);
  assert.equal(elsewhere.sync.state().theirs?.text, "máy khác");
  const sent = open(draft(5, "xong"), { ...draft(4), revision: 4, text: "xong" }); // only the answer got lost
  assert.deepEqual([sent.here.kept, sent.sync.state().theirs], [null, null]);
  assert.equal(readKept({ text: 1 }), null);
});

test("a tab never removes what another tab still has to send", () => {
  let stored: KeptWork | null = null;
  const tab = () => keeper(() => stored, (w) => { stored = w; });
  const work = (text: string): KeptWork => ({ revision: 1, answers: {}, text, files: [] });
  const a = tab(), b = tab();
  a(work("của A"));
  b(work("của B"));
  a(null);
  assert.equal((stored as KeptWork | null)?.text, "của B");
  tab()(null); // found there when it opened, and sent
  assert.equal(stored, null);
});

test("the same work is one submission, changed work another", () => {
  let n = 0;
  const idOf = idPer(() => `id${++n}`);
  assert.deepEqual([idOf("1:1"), idOf("1:1"), idOf("3:1"), idOf("3:2")], ["id1", "id1", "id2", "id3"]);
});
