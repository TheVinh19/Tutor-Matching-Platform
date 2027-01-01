import { expect, test } from "@playwright/test";
import { call, HOME, newTutor, newUser, pay, signIn, until } from "./helpers";

test("lessons in person: book with a saved address, keep it private until paid, move it, report it", async ({ page }) => {
  const [tutor, learner] = [await newTutor("Gia Sư Trực Tiếp"), await newUser("LEARNER")];
  await call(learner, "POST", "/identity/me/addresses", { name: "Nhà", place: HOME, makeDefault: true });

  await signIn(page, learner.login);
  await page.goto(`/tutors/${tutor.id}`);
  await page.getByRole("button", { name: "Đặt lịch học" }).first().click();
  const dialog = page.getByRole("dialog");
  await dialog.getByText("Trực tiếp", { exact: true }).click();
  await expect(dialog.getByText(/12 Lý Thái Tổ/)).toBeVisible();
  await expect(dialog.getByText(/gia sư nhận dạy tới đó/)).toBeVisible();
  await dialog.getByRole("button", { name: "Tiếp tục" }).click();
  await dialog.getByText("1 buổi", { exact: true }).click();
  await dialog.getByRole("button", { name: "Tiếp tục" }).click();
  await dialog.getByRole("button", { name: /Chủ nhật/ }).first().press("Enter");
  await dialog.getByRole("button", { name: "Tiếp tục" }).click();
  await dialog.getByRole("button", { name: "Gửi yêu cầu học" }).click();
  await expect(dialog.getByText("Đã gửi yêu cầu học")).toBeVisible();

  const [{ id }] = await call(tutor, "GET", "/bookings/plans/me");
  await signIn(page, tutor.login);
  await page.goto(`/tutor/plans/${id}`);
  await expect(page.getByText("Phường Hoàn Kiếm, Hà Nội")).toBeVisible();
  await expect(page.getByText("12 Lý Thái Tổ")).toHaveCount(0);
  expect(JSON.stringify(await call(tutor, "GET", `/bookings/plans/${id}`))).not.toContain("Lý Thái Tổ");
  await page.getByRole("button", { name: "Gửi kế hoạch cho học sinh" }).click();
  await expect(page.getByText("Chờ học sinh thanh toán")).toBeVisible();

  await pay(learner, id);
  await page.reload();
  await expect(page.getByText(/12 Lý Thái Tổ/).first()).toBeVisible();
  await expect(page.getByRole("link", { name: "Chỉ đường" }).first()).toHaveAttribute("href", /google\.com\/maps/);

  const [first] = (await call(learner, "GET", `/bookings/plans/${id}`)).sessions;
  await call(learner, "POST", `/bookings/plans/${id}/place-changes`, { place: { ...HOME, line: "25 Trần Nguyên Hãn" }, effectiveFrom: first.startAt.slice(0, 10) });
  await page.reload();
  await page.getByRole("button", { name: "Đồng ý đổi" }).click();
  await expect(page.getByRole("button", { name: "Đồng ý đổi" })).toHaveCount(0);
  await expect(page.getByText(/25 Trần Nguyên Hãn/).first()).toBeVisible();

  await page.getByRole("button", { name: /thao tác|thêm/i }).first().click();
  await page.getByRole("menuitem", { name: "Báo vấn đề địa điểm" }).click();
  await page.getByRole("dialog").getByRole("textbox").fill("Đường vào bị ngập, không an toàn");
  await page.getByRole("dialog").getByRole("button", { name: "Gửi báo cáo" }).click();
  await until("the case", async () => (await call(tutor, "GET", "/bookings/cases/me")).some((c: { kind: string }) => c.kind === "PLACE"));
  expect((await call(learner, "GET", "/bookings/me/restriction")).activeStrikes).toBe(0);
});
