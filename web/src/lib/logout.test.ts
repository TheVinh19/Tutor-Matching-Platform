import assert from "node:assert/strict";
import { beforeEach, test } from "node:test";
import { keep, unsaved } from "./keep.ts";
import { logout } from "./logout.ts";

const store = new Map<string, string>();
let leave: (() => void)[] = [];
const page = { location: { href: "/tutor" }, addEventListener: (type: string, listener: () => void) => { if (type === "pagehide") leave.push(listener); } };
Object.defineProperty(globalThis, "window", { value: page });
Object.defineProperty(globalThis, "localStorage", { value: {
  get length() { return store.size; },
  key: (i: number) => [...store.keys()][i] ?? null,
  getItem: (k: string) => store.get(k) ?? null,
  setItem: (k: string, v: string) => void store.set(k, v),
  removeItem: (k: string) => void store.delete(k),
} });
const answers = (reply: () => Response) => { globalThis.fetch = async () => reply(); };

beforeEach(() => {
  store.clear();
  leave = [];
  page.location.href = "/tutor";
});

for (const work of [true, false]) {
  test(`a refused or lost sign-out changes nothing ${work ? "with" : "without"} unsaved work`, async () => {
    if (work) keep("draft-edits:me:1", { a: 1 });
    for (const reply of [() => new Response(null, { status: 403 }), () => new Response("x", { status: 502 }), () => { throw new TypeError("Failed to fetch"); }]) {
      answers(reply);
      await assert.rejects(logout("me"), /vẫn đang đăng nhập/);
      assert.equal(page.location.href, "/tutor");
      assert.equal(leave.length, 0); // so closing the tab later forgets nothing either
      assert.equal(unsaved("me"), work);
    }
  });
}

test("a confirmed one leaves the page and forgets the work on the way out", async () => {
  keep("draft-edits:me:1", { a: 1 });
  answers(() => Response.json({ ok: true }));
  await logout("me");
  assert.equal(page.location.href, "/");
  assert.equal(unsaved("me"), true);
  leave.forEach((listener) => listener());
  assert.equal(unsaved("me"), false);
  await logout("me", "/login?next=%2Ftutors%2Ft1");
  assert.equal(page.location.href, "/login?next=%2Ftutors%2Ft1");
});
