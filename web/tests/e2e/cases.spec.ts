import { expect, test } from "@playwright/test";
import { advance, call, demo, newTutor, newUser, pay, proposed, signIn, until } from "./helpers";

const MINUTE = 60_000;

test("a missing tutor: private evidence, two calls, a block and a refund of the listed lessons", async ({ page }) => {
  test.setTimeout(300_000);
  const [tutor, learner, stranger, admin, support] = [await newTutor("Gia sư mất liên lạc"), await newUser("LEARNER"), await newUser("LEARNER"), await demo("admin"), await demo("support")];
  const plan = await proposed(learner, tutor);
  await pay(learner, plan);
  const sessions = async () => (await call(learner, "GET", `/bookings/plans/${plan}`)).sessions;
  const [first] = await sessions();
  await advance(Date.parse(first.startAt) + 16 * MINUTE);
  await call(learner, "POST", `/bookings/sessions/${first.id}/tutor-absent`, { reason: "Gia sư không vào lớp" });
  const { caseInfo } = await call(learner, "GET", `/bookings/sessions/${first.id}/case`);

  // The learner hands in a picture and a PDF at once.
  await signIn(page, learner.login);
  await page.goto(`/learner/cases/${caseInfo.id}`);
  const picture = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==", "base64");
  const choose = page.getByLabel(/Tệp ảnh hoặc PDF/);
  await choose.setInputFiles({ name: "ghi chu.txt", mimeType: "text/plain", buffer: Buffer.from("x") });
  await expect(page.getByText("ghi chu.txt: chỉ nhận PDF, JPG hoặc PNG")).toBeVisible();
  await choose.setInputFiles([{ name: "tin nhan.png", mimeType: "image/png", buffer: picture }, { name: "bien lai.pdf", mimeType: "application/pdf", buffer: Buffer.from("%PDF-1.7 x") }]);
  await page.getByLabel("Ghi chú bằng chứng").fill("Gia sư không trả lời tin nhắn");
  await page.getByRole("button", { name: "Nộp bằng chứng" }).click();
  await expect(page.getByText("Bằng chứng (2)")).toBeVisible();
  await expect.poll(() => page.getByRole("img", { name: "tin nhan.png" }).evaluate((i: HTMLImageElement) => i.naturalWidth)).toBe(1);
  const { evidence } = await call(learner, "GET", `/bookings/cases/${caseInfo.id}`);
  await call(stranger, "GET", `/bookings/cases/files/${evidence[0].fileId}`, undefined, "FILE_NOT_FOUND");

  // Staff see that the tutor was not called often enough.
  await signIn(page, support.login);
  await page.goto(`/support/cases?case=${caseInfo.id}`);
  await expect(page.getByText(/Mới liên hệ gia sư 0\/2 lần/).first()).toBeVisible();
  for (const note of ["Không nghe máy", "Gọi lại vẫn không nghe"]) {
    await page.getByLabel("Nội dung liên hệ").fill(note);
    await page.getByLabel("Liên lạc được").uncheck();
    await page.getByRole("button", { name: "Ghi liên hệ" }).click();
    await expect(page.getByRole("listitem").filter({ hasText: note })).toBeVisible();
  }
  await expect(page.getByText("Đã liên hệ gia sư 2 lần trong 24 giờ đầu.")).toBeVisible();

  // The admin reads the log, blocks new periods and cancels two of the lessons that are left.
  await signIn(page, admin.login);
  await page.goto("/admin/cases");
  await page.getByRole("button", { name: /Gia sư không dạy/ }).filter({ hasText: "Gia sư không vào lớp" }).first().click();
  await expect(page.getByText("Gọi lại vẫn không nghe")).toBeVisible();
  await page.getByRole("button", { name: "Tạm chặn đơn mới" }).click();
  await page.getByLabel("Rủi ro gì, đã liên hệ gia sư thế nào?").fill("Mất liên lạc, đã gọi hai lần");
  await page.getByRole("button", { name: "Gửi", exact: true }).click();
  await expect(page.getByText(/Đang chặn từ/)).toBeVisible();
  await call(stranger, "POST", "/bookings/plans", { tutorId: tutor.id, subjectCode: "TOAN", levelCode: "THPT", mode: "ONLINE" }, "TUTOR_BLOCKED");
  await page.getByRole("button", { name: "Xem buổi chưa dạy" }).click();
  const boxes = page.getByRole("listitem").getByRole("checkbox");
  await boxes.nth(0).check();
  await boxes.nth(1).check();
  await page.getByRole("button", { name: "Hủy 2 buổi và hoàn tiền" }).click();
  await page.getByLabel("Lý do (học viên và gia sư đều thấy)").fill("Gia sư mất liên lạc");
  await page.getByRole("button", { name: "Gửi", exact: true }).click();
  await until("two lessons to be cancelled", async () => (await sessions()).filter((s: any) => s.status === "CANCELLED").length === 2);
  await until("their refunds", async () => (await call(learner, "GET", `/payments/plans/${plan}/charge`)).refunds?.filter((r: any) => r.reason === "SESSION").length === 2);
  expect((await sessions()).filter((s: any) => s.status === "SCHEDULED").length).toBe(1);
});
