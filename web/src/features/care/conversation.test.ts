import assert from "node:assert/strict";
import { test } from "node:test";
import type { TicketMessage } from "@/types/api";
import { addText, dueLevel, dueText, hasHidden, matches, mergeMessages, pollDelay, putDraft, stillPending, ticketNo } from "./conversation.ts";

const message = (id: number, clientId: string | null = null): TicketMessage => ({ id, clientId, authorRole: "LEARNER", body: `${id}`, createdAt: "", file: null });

test("messages are kept once and in order", () => {
  const old = [message(1), message(3)];
  assert.deepEqual(mergeMessages(old, [message(3), message(2), message(4)]).map((m) => m.id), [1, 2, 3, 4]);
  assert.equal(mergeMessages(old, []), old);
});

test("a pending message is done when the server has its clientId", () => {
  const pending = [{ clientId: "a", body: "", at: "" }, { clientId: "b", body: "", at: "", error: "mất mạng" }];
  assert.deepEqual(stillPending(pending, [message(1, "a")]).map((p) => p.clientId), ["b"]);
  assert.equal(stillPending(pending, [message(1)]), pending);
});

test("looks every 3 seconds, less when nothing happens, the tab is hidden or the network fails", () => {
  const now = { hidden: false, staff: false, errors: 0, quietMs: 0 };
  assert.equal(pollDelay(now), 3000);
  assert.equal(pollDelay({ ...now, quietMs: 120_000 }), 10_000);
  assert.equal(pollDelay({ ...now, hidden: true }), null);
  assert.equal(pollDelay({ ...now, hidden: true, staff: true }), 60_000);
  assert.equal(pollDelay({ ...now, errors: 1 }), 6000);
  assert.equal(pollDelay({ ...now, errors: 9 }), 30_000);
});

test("a draft never takes the place of words it was not made from", () => {
  assert.equal(addText(" ", "Chào bạn"), "Chào bạn");
  assert.equal(putDraft("", { text: "Chào bạn", from: "" }), "Chào bạn");
  assert.equal(putDraft("gửi hóa đơn", { text: "Bạn gửi giúp mình hóa đơn nhé.", from: "gửi hóa đơn" }), "Bạn gửi giúp mình hóa đơn nhé.");
  assert.equal(putDraft("gửi hóa đơn tháng này", { text: "Bạn gửi giúp mình hóa đơn nhé.", from: "gửi hóa đơn" }), "gửi hóa đơn tháng này\nBạn gửi giúp mình hóa đơn nhé.");
  assert.ok(hasHidden("Bạn gọi [PHONE] nhé") && !hasHidden("Mục [1] trong hướng dẫn"));
});

test("small texts", () => {
  assert.equal(ticketNo("HT-000123"), 123);
  assert.ok(matches("hoan tien", "Khi nào tôi được hoàn tiền?"));
  assert.ok(matches("doi lich", "Đổi lịch"));
  assert.ok(!matches("hoàn thuế", "Hoàn tiền"));
  const now = Date.parse("2026-12-26T03:00:00Z");
  assert.equal(dueText("2026-12-26T05:00:00Z", now), "còn 2 giờ");
  assert.equal(dueText("2026-12-26T02:30:00Z", now), "quá hạn 30 phút");
  assert.equal(dueText("2026-12-26T03:20:00Z", now), "sắp quá hạn, còn 20 phút");
  assert.deepEqual(["02:59:50", "03:00:00", "03:59:59", "04:00:00"].map((t) => dueLevel(`2026-12-26T${t}Z`, now)), ["late", "soon", "soon", "later"]);
});
