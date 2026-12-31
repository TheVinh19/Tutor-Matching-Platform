import { execFileSync } from "node:child_process";
import { expect, test } from "@playwright/test";
import { call, demo, mailTo, newTutor, newUser, pay, proposed, signIn, until, type User } from "./helpers";

/** Only containers of the throwaway stack (project lumi-e2e). */
const container = (action: "stop" | "start", service: string) => execFileSync("docker", [action, `lumi-e2e-${service}-1`], { stdio: "ignore" });
type Notice = { id: string; type: string; title: string };
const inbox = async (user: User, type: string): Promise<Notice[]> => (await call<Notice[]>(user, "GET", "/notifications/me")).filter((n) => n.type === type);

test("nothing is lost while notification-service or the mail server is down", async ({ page }) => {
  test.setTimeout(240_000);
  const [tutor, learner, admin] = [await newTutor("Gia sư thông báo"), await newUser("LEARNER"), await demo("admin")];

  container("stop", "notification-service");
  let plan: string;
  try {
    plan = await proposed(learner, tutor);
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
