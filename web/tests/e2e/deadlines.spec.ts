import { expect, test } from "@playwright/test";
import { advance, call, container, demo, mailTo, newTutor, newUser, now, pay, proposed, signIn, until } from "./helpers";

const HOUR = 3_600_000;

test("the 24 hours to accept a lesson count from the delivered notice", async ({ page }) => {
  test.setTimeout(420_000);
  const [tutor, learner, admin] = [await newTutor("Gia sư đúng hạn"), await newUser("LEARNER"), await demo("admin")];
  const plan = await proposed(learner, tutor);
  await pay(learner, plan);
  const lesson = async (i: number) => (await call(learner, "GET", `/bookings/plans/${plan}`)).sessions[i];
  const teach = async (i: number) => {
    const s = await lesson(i);
    await advance(Date.parse(s.startAt) + 1000);
    await call(tutor, "POST", `/bookings/sessions/${s.id}/start`);
    await advance(Date.parse(s.endAt) + 1000);
    await call(tutor, "POST", `/bookings/sessions/${s.id}/complete`, { report: { content: "Ôn chương 1", actualStart: s.startAt, actualEnd: s.endAt } });
    return s.id as string;
  };

  // Delivered at once: the lesson is accepted by itself a day later.
  await teach(0);
  const { confirmDeadline } = await until("the deadline of the first lesson", async () => { const s = await lesson(0); return s.confirmDeadline && s; });
  expect(Date.parse(confirmDeadline) - await now()).toBeGreaterThan(23 * HOUR);
  await advance(Date.parse(confirmDeadline) - 60_000);
  expect((await lesson(0)).status).toBe("COMPLETED_PENDING_CONFIRM");
  await advance(Date.parse(confirmDeadline) + 60_000);
  expect(await lesson(0)).toMatchObject({ status: "CONFIRMED", autoConfirmed: true });

  // The mail server is down: three days pass and nobody loses anything.
  container("stop", "mailpit");
  try {
    const id = await teach(1);
    const { emailsWaiting } = await advance(await now() + 72 * HOUR);
    expect(emailsWaiting).toBeGreaterThan(0);
    expect(await lesson(1)).toMatchObject({ id, status: "COMPLETED_PENDING_CONFIRM", confirmDeadline: null });
    await signIn(page, learner.login);
    await page.goto(`/learner/sessions/${id}`);
    await expect(page.getByText(/bắt đầu khi thông báo được gửi tới bạn/).first()).toBeVisible();
  } finally { container("start", "mailpit"); }
  await until("the mail server", async () => (await fetch(`${process.env.E2E_MAIL ?? "http://localhost:18025"}/readyz`).catch(() => null))?.ok);
  // Again until it goes: Java remembers for 10 seconds that it did not find the mail server.
  await until("every email to the learner to go out", async () => {
    const waiting = (await call(admin, "GET", "/notifications/admin/deliveries?status=PENDING")).items.concat((await call(admin, "GET", "/notifications/admin/deliveries?status=FAILED")).items)
      .filter((d: any) => d.recipientId === learner.id);
    for (const d of waiting) await call(admin, "POST", `/notifications/admin/deliveries/${d.noticeId}/retry`).catch(() => {}); // sent meanwhile
    return waiting.length === 0;
  });
  await mailTo(learner.login, "Xác nhận buổi học");
  await until("the deadline of the second lesson", async () => (await lesson(1)).confirmDeadline);

  // That email comes back: an admin records it, looks at the lesson and accepts it.
  await signIn(page, admin.login);
  await page.goto("/admin/notifications");
  await page.getByRole("tab", { name: "Đã gửi" }).click();
  const row = page.getByRole("listitem").filter({ hasText: "Xác nhận buổi học" }).first();
  await row.getByRole("button", { name: "Email bị trả lại" }).click();
  await row.getByRole("textbox").fill("Hộp thư không tồn tại");
  await row.getByRole("button", { name: "Gửi" }).click();
  await until("the lesson to wait for the admin", async () => (await lesson(1)).checking);
  expect((await lesson(1)).confirmDeadline).toBeNull();
  await page.goto("/admin/cases?tab=checks");
  await expect(page.getByText("Email gửi học viên bị trả lại").first()).toBeVisible();
  const check = page.getByRole("listitem").filter({ hasText: "Email gửi học viên bị trả lại" }).filter({ hasText: `Học viên #${learner.id.slice(-8)}` });
  await check.getByRole("button", { name: "Nghiệm thu buổi" }).click();
  await check.getByRole("textbox").fill("Đã gọi, học viên xác nhận đã học");
  await check.getByRole("button", { name: "Gửi" }).click();
  await until("the lesson to be accepted", async () => { const s = await lesson(1); return s.status === "CONFIRMED" && !s.checking; });
});
