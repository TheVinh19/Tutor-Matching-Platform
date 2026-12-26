import assert from "node:assert/strict";
import { test } from "node:test";
import { turnsToSend, type Sendable } from "./handover.ts";

const time = (minute: number) => Date.UTC(2026, 11, 26, 8, minute);
const turn = (id: string, minute: number, scope: Sendable["scope"] = "ANSWERED"): Sendable =>
  ({ id, question: id, answer: "", scope, createdAt: new Date(time(minute)).toISOString() });
const ids = (turns: Sendable[], at: Sendable, minute: number) => turnsToSend(turns, at, time(minute)).map((t) => t.id).join(" ");

test("the last 30 minutes, without questions about something else", () => {
  const old = turn("old", 9), poem = turn("poem", 20, "OUT_OF_SCOPE"), a = turn("a", 10), b = turn("b", 38, "NO_DATA");
  assert.equal(ids([old, a, poem, b], b, 40), "a b");
  assert.equal(ids([old, a, poem, b], old, 40), "old a b"); // the one asked at is always there
});

test("a conversation opened again hours later offers only the question asked at", () => {
  const a = turn("a", 0), b = turn("b", 1);
  assert.equal(ids([a, b], a, 7 * 60), "a");
});

test("ten at most, and the one asked at is one of them", () => {
  const many = Array.from({ length: 14 }, (_, i) => turn(`t${i}`, i));
  assert.equal(ids(many, many[13], 14), "t4 t5 t6 t7 t8 t9 t10 t11 t12 t13");
  assert.equal(ids(many, many[0], 14), "t0 t5 t6 t7 t8 t9 t10 t11 t12 t13");
});
