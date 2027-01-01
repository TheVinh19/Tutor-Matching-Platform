import { randomUUID } from "node:crypto";
import { expect, test } from "@playwright/test";
import { advance, call, demo, newTutor, newUser, pay, proposed, signIn, until } from "./helpers";

test("a learner and support talk in two browsers, one of them drops out and comes back", async ({ page, browser }) => {
  test.setTimeout(240_000);
  const [learner, support] = [await newUser("LEARNER"), await demo("support")];
  await signIn(page, learner.login);
  await page.goto("/learner/support");
  await page.getByRole("button", { name: "Nhắn nhân viên" }).click();
  const first = `Nhờ xem giúp hóa đơn ${Date.now()}`;
  await page.getByRole("dialog").getByRole("textbox").fill(first);
  await page.getByRole("dialog").getByRole("button", { name: "Bắt đầu" }).click();
  await expect(page).toHaveURL(/\/learner\/support\/[0-9a-f-]{36}/);
  const id = page.url().split("/").pop()!;

  const desk = await (await browser.newContext({ locale: "vi-VN", timezoneId: "Asia/Ho_Chi_Minh", viewport: { width: 1440, height: 900 } })).newPage();
  await signIn(desk, support.login);
  await desk.goto(`/support/tickets?id=${id}`);
  await desk.getByRole("button", { name: "Nhận yêu cầu" }).click();
  await desk.getByLabel("Trả lời người dùng").fill("Mình đang xem hóa đơn của bạn");
  await desk.getByRole("button", { name: "Gửi", exact: true }).click();
  await expect(page.getByRole("log").getByText("Mình đang xem hóa đơn của bạn")).toBeVisible(); // without a reload

  // A note for colleagues never reaches the learner.
  await desk.getByRole("tab", { name: "Ghi chú nội bộ" }).or(desk.getByRole("button", { name: "Ghi chú nội bộ" })).first().click();
  await desk.getByLabel("Ghi chú nội bộ").last().fill("Khách này từng gửi hai lần");
  await desk.getByRole("button", { name: "Lưu ghi chú" }).click();
  await expect(desk.getByText("Khách này từng gửi hai lần").first()).toBeVisible();

  // The learner writes without a connection: nothing is lost and nothing arrives twice.
  await page.context().setOffline(true);
  await page.getByLabel("Tin nhắn").fill("Hóa đơn hôm qua ạ");
  await page.getByRole("button", { name: "Gửi", exact: true }).click();
  await expect(page.getByText("Mất kết nối, đang thử lại.", { exact: false })).toBeVisible();
  await page.context().setOffline(false);
  const retry = page.getByRole("button", { name: "Gửi lại" });
  await expect(async () => {
    if (await retry.count()) await retry.first().click();
    await expect(desk.getByRole("log").getByText("Hóa đơn hôm qua ạ")).toHaveCount(1, { timeout: 4_000 });
  }).toPass({ timeout: 40_000 });
  await page.reload();
  await expect(page.getByRole("log").getByText("Hóa đơn hôm qua ạ")).toHaveCount(1);
  await expect(page.getByText("Khách này từng gửi hai lần")).toHaveCount(0);

  // Away from the page: the answer is counted as unread, and reading it clears the count.
  const unread = async () => (await call(learner, "GET", "/care/tickets/me")).find((t: { id: string }) => t.id === id).unread;
  await page.goto("/learner");
  await desk.getByRole("tab", { name: "Trả lời" }).or(desk.getByRole("button", { name: "Trả lời", exact: true })).first().click();
  await desk.getByLabel("Trả lời người dùng").fill("Đã kiểm tra xong, hóa đơn đúng");
  await desk.getByRole("button", { name: "Gửi", exact: true }).click();
  await until("the answer to be unread", async () => await unread() === 1);
  await page.goto(`/learner/support/${id}`);
  await expect(page.getByRole("log").getByText("Đã kiểm tra xong, hóa đơn đúng")).toBeVisible();
  await until("the answer to be read", async () => await unread() === 0);

  // Support ends it, the learner sees the question and rates.
  await desk.getByRole("button", { name: "Đã giải quyết" }).click();
  await desk.getByRole("dialog").getByLabel("Nhóm vấn đề").selectOption("PAYMENT");
  await desk.getByRole("dialog").getByRole("button", { name: "Đã giải quyết" }).click();
  await expect(page.getByText("Vấn đề của bạn đã xong chưa?")).toBeVisible();
  await page.getByRole("button", { name: "Đã xong" }).click();
  await expect(page.getByText("Yêu cầu đã đóng.", { exact: false })).toBeVisible();
  await desk.context().close();
});

test("a request about a lesson becomes a case, support proposes, the admin decides and the request follows", async ({ page, browser }) => {
  test.setTimeout(300_000);
  const [tutor, learner, support, admin] = [await newTutor("Gia sư bị khiếu nại"), await newUser("LEARNER"), await demo("support"), await demo("admin")];
  const plan = await proposed(learner, tutor);
  await pay(learner, plan);
  const { sessions: [lesson] } = await call(learner, "GET", `/bookings/plans/${plan}`);
  await advance(Date.parse(lesson.startAt) + 1000);
  await call(tutor, "POST", `/bookings/sessions/${lesson.id}/start`);
  await advance(Date.parse(lesson.endAt) + 1000);
  await call(tutor, "POST", `/bookings/sessions/${lesson.id}/complete`, { report: { content: "Ôn hàm số", actualStart: lesson.startAt, actualEnd: lesson.endAt } });
  const { id } = await call(learner, "POST", "/care/tickets", {
    clientId: randomUUID(), source: "WEB", category: "ABSENCE", subject: "Gia sư không dạy", body: "Gia sư vào lớp rồi tắt máy", planId: plan, sessionId: lesson.id,
  });
  const ticket = () => call(learner, "GET", `/care/tickets/${id}`);

  const desk = await (await browser.newContext({ locale: "vi-VN", timezoneId: "Asia/Ho_Chi_Minh", viewport: { width: 1440, height: 900 } })).newPage();
  await signIn(desk, support.login);
  await desk.goto(`/support/tickets?id=${id}`);
  await desk.getByRole("button", { name: "Nhận yêu cầu" }).click();
  await desk.getByRole("button", { name: "Đề nghị mở vụ việc" }).click();
  await desk.getByPlaceholder(/Nội dung khiếu nại/).fill("Gia sư vào lớp rồi tắt máy, không dạy");
  await desk.getByRole("button", { name: "Gửi", exact: true }).last().click();

  // Nothing is opened before the learner agrees to this text.
  await signIn(page, learner.login);
  await page.goto(`/learner/support/${id}`);
  await expect(page.getByText("Gia sư vào lớp rồi tắt máy, không dạy")).toBeVisible();
  expect((await call(learner, "GET", `/bookings/sessions/${lesson.id}`)).status).toBe("COMPLETED_PENDING_CONFIRM");
  await page.getByRole("button", { name: "Đồng ý mở vụ việc" }).click();
  await until("the case", async () => (await ticket()).caseId);
  const { caseId } = await ticket();
  expect((await ticket()).status).toBe("WAITING_ADMIN");
  await page.getByRole("link", { name: "Xem vụ việc" }).click();
  await expect(page).toHaveURL(new RegExp(`/learner/cases/${caseId}`));

  // Support contacts both sides and proposes; deciding is not for them.
  for (const party of ["LEARNER", "TUTOR"]) await call(support, "POST", `/bookings/support/cases/${caseId}/contacts`, { party, channel: "PHONE", reached: true, note: "Đã nghe hai bên" });
  const verdict = { outcome: "TUTOR_FAULT", reason: "Gia sư thừa nhận không dạy" };
  await call(support, "POST", `/bookings/support/cases/${caseId}/proposal`, verdict);
  await call(support, "POST", `/bookings/admin/cases/${caseId}/decide`, verdict, "FORBIDDEN");
  expect(JSON.stringify(await call(learner, "GET", `/bookings/cases/${caseId}`))).not.toMatch(/Đã nghe hai bên|thừa nhận/);
  await call(admin, "POST", `/bookings/admin/cases/${caseId}/decide`, { ...verdict, noticeReviewed: true });
  await until("the request to go on", async () => (await ticket()).status === "IN_PROGRESS");
  const refund = await until("the refund", async () => (await call(learner, "GET", `/payments/plans/${plan}/charge`)).refunds?.[0]);
  expect(refund.amount).toBe(lesson.price);

  await call(tutor, "POST", `/bookings/cases/${caseId}/appeal`, { reason: "Tôi có dạy, xin xem lại" });
  await until("the request to wait for the admin again", async () => (await ticket()).status === "WAITING_ADMIN");
  await desk.goto(`/support/cases?case=${caseId}`);
  await expect(desk.getByText("Tôi có dạy, xin xem lại").first()).toBeVisible();
  await desk.context().close();
});
