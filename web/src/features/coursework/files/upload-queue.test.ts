import assert from "node:assert/strict";
import { test } from "node:test";
import type { StoredFile } from "@/types/api";
import { uploadQueue, type Sending } from "./upload-queue.ts";

const settle = () => new Promise((r) => setTimeout(r, 5));
const files = (n: number) => Array.from({ length: n }, (_, i) => new File(["x"], `${i + 1}.pdf`));
const stored = (name: string): StoredFile => ({ id: `id-${name}`, name, mime: "application/pdf", size: 1 });

test("one failed file does not hold the others and is sent again under the same number", async () => {
  let list: Sending[] = [];
  const sent: [string, string][] = [];
  let busy = 0;
  let most = 0;
  let broken = true;
  const queue = uploadQueue({ show: (all) => { list = all; }, send: async (clientId, data) => {
    sent.push([data.name, clientId]);
    most = Math.max(most, ++busy);
    await settle();
    busy--;
    if (data.name === "3.pdf" && broken) throw new Error("Mất mạng");
    return stored(data.name);
  } });
  queue.add(files(5));
  await new Promise((r) => setTimeout(r, 60));
  assert.deepEqual(list.map((x) => x.state), ["done", "done", "failed", "done", "done"]);
  assert.equal(list[2].error, "Mất mạng");
  assert.equal(most, 3);
  broken = false;
  queue.retry(list[2].id);
  await new Promise((r) => setTimeout(r, 30));
  assert.equal(list[2].state, "done");
  assert.equal(sent.length, 6);
  const third = sent.filter(([name]) => name === "3.pdf");
  assert.equal(third[0][1], third[1][1]);
});

test("a file taken out while it is being sent is cancelled, and its place goes to the next one", async () => {
  let list: Sending[] = [];
  let cancelled = 0;
  const queue = uploadQueue({ atOnce: 1, show: (all) => { list = all; }, send: (_, data, progress, signal) => new Promise((resolve, reject) => {
    progress(40);
    signal.addEventListener("abort", () => { cancelled++; reject(new DOMException("x", "AbortError")); });
    if (data.name === "2.pdf") resolve(stored(data.name));
  }) });
  queue.add(files(2));
  assert.equal(list[0].percent, 40);
  queue.remove(list[0].id);
  await settle();
  assert.equal(cancelled, 1);
  assert.deepEqual(list.map((x) => [x.name, x.state]), [["2.pdf", "done"]]);
});

test("a file whose content was cleaned up gets a new number", async () => {
  let list: Sending[] = [];
  const numbers: string[] = [];
  const queue = uploadQueue({ show: (all) => { list = all; }, send: async (clientId, data) => {
    numbers.push(clientId);
    if (numbers.length === 1) throw Object.assign(new Error("Đã xóa"), { code: "FILE_PURGED" });
    return stored(data.name);
  } });
  queue.add(files(1));
  await settle();
  queue.retry(list[0].id);
  await settle();
  assert.equal(list[0].state, "done");
  assert.notEqual(numbers[0], numbers[1]);
});
