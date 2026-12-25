import assert from "node:assert/strict";
import { afterEach, mock, test } from "node:test";
import { api, ApiError } from "./api.ts";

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
