import assert from "node:assert/strict";
import { afterEach, mock, test } from "node:test";
import { api, ApiError, setPageAccount, upload } from "./api.ts";

afterEach(() => mock.reset());
const answers = (response: Response) => mock.method(globalThis, "fetch", async () => response);
/** The headers have come, then the connection breaks. */
const broken = (status: number) => new Response(new ReadableStream({
  start(c) {
    c.enqueue(new TextEncoder().encode("{\"attempt\":"));
    c.error(new TypeError("network error"));
  },
}), { status });

test("a reply that breaks off on the way is a lost connection, not an empty answer", async () => {
  answers(broken(200));
  await assert.rejects(api("/v1/x"), (e: Error) => e instanceof TypeError && !(e instanceof ApiError));
});

test("success without content is fine", async () => {
  answers(new Response(null, { status: 204 }));
  assert.equal(await api("/v1/x"), undefined);
  answers(new Response("", { status: 200 }));
  assert.equal(await api("/v1/x"), null);
});

test("an error says what the server said, and keeps its status when the text is lost", async () => {
  answers(Response.json({ code: "TIME_OVER", message: "Đã hết giờ làm bài", details: { a: 1 } }, { status: 409 }));
  await assert.rejects(api("/v1/x"), (e: ApiError) => e.status === 409 && e.code === "TIME_OVER" && e.message === "Đã hết giờ làm bài" && (e.details as { a: number }).a === 1);
  answers(broken(500));
  await assert.rejects(api("/v1/x"), (e: ApiError) => e.status === 500 && e.code === "HTTP_500");
});

test("an expired session comes back to the same page with its filters", async () => {
  const location = { pathname: "/support/tickets", search: "?view=mine&id=7", href: "" };
  Object.defineProperty(globalThis, "window", { configurable: true, value: { location } });
  answers(Response.json({ code: "UNAUTHORIZED" }, { status: 401 }));
  await assert.rejects(api("/v1/x"));
  assert.equal(new URL(location.href, "http://x").searchParams.get("next"), "/support/tickets?view=mine&id=7");
  Object.assign(location, { pathname: "/login", href: "" });
  await assert.rejects(api("/v1/x"));
  assert.equal(location.href, "");
  Reflect.deleteProperty(globalThis, "window");
});

test("every request says whose page it comes from", async () => {
  const fetched = mock.method(globalThis, "fetch", async () => Response.json({}));
  setPageAccount("a-1");
  await api("/v1/x", { method: "PUT", body: { b: 1 } });
  await upload("/v1/y", new FormData());
  const headers = fetched.mock.calls.map((c) => (c.arguments as unknown as [string, RequestInit])[1].headers);
  assert.deepEqual(headers, [{ "X-Page-Account": "a-1", "Content-Type": "application/json" }, { "X-Page-Account": "a-1" }]);
});
