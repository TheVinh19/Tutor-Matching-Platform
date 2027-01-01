import assert from "node:assert/strict";
import { test } from "node:test";
import { outcomeEffect } from "./outcome-effect.ts";

test("every conclusion says what happens to the lesson's money and to a penalty already paid", () => {
  const of = (kind: Parameters<typeof outcomeEffect>[0]["kind"], outcome: Parameters<typeof outcomeEffect>[1]) => outcomeEffect({ kind }, outcome);
  assert.match(of("DISPUTE", "TUTOR_FAULT"), /hoàn cả buổi.*Tiền phạt.*cũng được hoàn/);
  assert.match(of("SHORT", "TUTOR_SHORT"), /phần phút thiếu.*Tiền phạt.*không được hoàn/);
  assert.match(of("DISPUTE", "NO_FAULT"), /hoàn cả buổi.*lần vắng đó được hoàn/);
  for (const kind of ["DISPUTE", "TUTOR_ABSENT", "MAKEUP", "PLACE", "SHORT"] as const) assert.match(of(kind, "LEARNER_WRONG"), /[Kk]hông (được )?hoàn tiền.*Tiền phạt.*không được hoàn/);
  assert.match(of("PLACE", "LEARNER_WRONG"), /mất buổi/);
});
