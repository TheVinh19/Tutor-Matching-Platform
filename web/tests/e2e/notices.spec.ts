import { expect, test } from "@playwright/test";
import { advance, call, container, dayIn, demo, HOME, mailTo, newTutor, newUser, pay, proposed, signIn, until, type User } from "./helpers";

type Notice = { id: string; type: string; title: string };
const inbox = async (user: User, type: string): Promise<Notice[]> => (await call<Notice[]>(user, "GET", "/notifications/me")).filter((n) => n.type === type);

test("nothing is lost while notification-service or the mail server is down", async ({ page }) => {
  test.setTimeout(240_000);
  const [tutor, learner, admin] = [await newTutor("Gia sư thông báo"), await newUser("LEARNER"), await demo("admin")];

  const start = await dayIn(3);
  container("stop", "notification-service");
  let plan: string;
  try {
    plan = await proposed(learner, tutor, {}, start);
    await pay(learner, plan);
  } finally { container("start", "notification-service"); }
  await until("the notices asked for while it was down", async () => (await inbox(tutor, "PLAN_CONFIRMED").catch(() => [])).length === 1 && (await inbox(learner, "PAYMENT_RECEIVED")).length === 1);
  const mail = await mailTo(`${tutor.login}`, "Học sinh đã xác nhận kế hoạch");
  expect(mail.Text).toContain(`/tutor/plans/${plan}`);
  expect(await inbox(learner, "PLAN_CONFIRMED")).toHaveLength(1);
  // Somebody else's notice cannot be read, not even by the other side of the same plan.
  const [theirs] = await inbox(tutor, "PLAN_CONFIRMED");
  await call(learner, "PATCH", `/notifications/${theirs.id}/read`, undefined, "NOTIFICATION_NOT_FOUND");
  await call(learner, "GET", "/notifications/admin/deliveries?status=FAILED", undefined, "FORBIDDEN");

  container("stop", "mailpit");
  try {
    const { plan: { id }, sessions } = await call(learner, "GET", `/bookings/plans/${plan}`);
    expect(id).toBe(plan);
    await call(learner, "POST", `/bookings/sessions/${sessions[0].id}/cancel`, { reason: "Nhà ở 12 Lý Thái Tổ, gọi 0912345678" });
    await until("the email that failed", async () => (await call(admin, "GET", "/notifications/admin/deliveries?status=PENDING")).items.some((d: any) => d.recipientId === tutor.id && d.error === "SMTP_REFUSED"));
    await signIn(page, admin.login);
    await page.goto("/admin/notifications");
    await page.getByRole("tab", { name: /Đang chờ/ }).click();
    await expect(page.getByText("Máy chủ thư không nhận").first()).toBeVisible();
  } finally { container("start", "mailpit"); }
  await until("the mail server", async () => (await fetch(`${process.env.E2E_MAIL ?? "http://localhost:18025"}/readyz`).catch(() => null))?.ok);
  await page.getByRole("button", { name: "Gửi lại: Học viên báo hủy buổi học" }).first().click();
  const report = await mailTo(tutor.login, "Học viên báo hủy buổi học");
  expect(report.Text).not.toMatch(/0912345678|Lý Thái Tổ/);
});

test("the reminder leads into the room, and the address stays out of notices and mail", async ({ page }) => {
  test.setTimeout(240_000);
  const [tutor, online, home] = [await newTutor("Gia sư nhắc lịch"), await newUser("LEARNER"), await newUser("LEARNER")];
  const room = "https://meet.google.com/abc-defg-hij";
  const day = await dayIn(3);
  const lesson = async (learner: User, more: object, startTime: string) => {
    const preferredSlots = [{ dayOfWeek: new Date(`${day}T00:00:00Z`).getUTCDay() || 7, startTime }];
    const id = await proposed(learner, tutor, { preferredSlots, ...more }, day);
    await pay(learner, id);
    return (await call(learner, "GET", `/bookings/plans/${id}`)).sessions[0];
  };
  const first = await lesson(online, {}, "09:00");
  const second = await lesson(home, { mode: "OFFLINE", place: HOME }, "14:00");
  await call(tutor, "PUT", `/bookings/sessions/${first.id}/meet-link`, { meetLink: room });

  const reminder = (user: User) => until("the reminder", async () => (await call<{ type: string; body: string }[]>(user, "GET", "/notifications/me")).find((n) => n.type === "SESSION_REMINDER"));
  await advance(Date.parse(first.startAt) - 5 * 60_000);
  expect((await reminder(online)).body).toContain("09:00");
  await signIn(page, online.login);
  await page.goto("/learner/notifications");
  await expect(page.getByRole("link", { name: "Vào lớp học" }).first()).toHaveAttribute("href", room);
  await expect(page.getByRole("link", { name: "Liên hệ hỗ trợ" }).first()).toHaveAttribute("href", new RegExp(`session=${first.id}`));

  await advance(Date.parse(second.startAt) - 5 * 60_000);
  const { body } = await reminder(home);
  expect(body).toContain("Hoàn Kiếm");
  expect(body + (await mailTo(home.login, "phút tới buổi học")).Text).not.toContain("Lý Thái Tổ");
  await signIn(page, home.login);
  await page.goto(`/learner/sessions/${second.id}`);
  await expect(page.getByText(/12 Lý Thái Tổ/).first()).toBeVisible();
  // Someone else's lesson is not theirs to read.
  await call(online, "GET", `/bookings/sessions/${second.id}`, undefined, "FORBIDDEN");
});
