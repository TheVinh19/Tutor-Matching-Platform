import { expect, test } from "@playwright/test";
import { call, demo, newTutor, signIn } from "./helpers";

test("filters stay in the address, what is typed does not", async ({ page }) => {
  const [admin, support] = [await demo("admin"), await demo("support")];
  await signIn(page, admin.login);
  await page.goto("/admin/cases");
  await page.getByLabel("Lọc trạng thái").selectOption("DECIDED");
  await expect(page).toHaveURL(/trang-thai=DECIDED/);
  await page.reload();
  await expect(page.getByLabel("Lọc trạng thái")).toHaveValue("DECIDED");
  await page.goto("/admin/cases?trang-thai=toString&case=x");
  await expect(page.getByLabel("Lọc trạng thái")).toHaveValue("OPEN");

  await signIn(page, support.login);
  await page.goto("/support/tickets?view=ALL&uu-tien=HIGH");
  const search = page.getByRole("searchbox");
  const asked: string[] = [];
  page.on("request", (r) => asked.push(decodeURIComponent(r.url())));
  await search.fill("Nguyễn Văn Tìm");
  await search.press("Enter");
  await page.reload();
  await expect(search).toHaveValue("Nguyễn Văn Tìm");
  expect(decodeURIComponent(page.url())).not.toContain("Tìm");
  expect(asked.some((url) => url.endsWith("/care/support/tickets/search"))).toBe(true);
  expect(asked.filter((url) => url.replaceAll("+", " ").includes("Văn Tìm"))).toEqual([]);
  await expect(page).toHaveURL(/uu-tien=HIGH/);
});

test("a new fee is asked about before it is saved", async ({ page }) => {
  const admin = await demo("admin");
  const { percent } = await call(admin, "GET", "/payments/admin/fee");
  const next = percent === 100 ? 99 : percent + 1;
  await signIn(page, admin.login);
  await page.goto("/admin/fee");
  await page.getByRole("textbox", { name: /Phí Lumi/ }).fill(String(next));
  await page.getByRole("button", { name: "Lưu tỷ lệ phí" }).click();
  await expect(page.getByRole("dialog")).toContainText(`${percent}% thành ${next}%`);
  await page.keyboard.press("Escape");
  await expect(page.getByRole("dialog")).toBeHidden();
  expect((await call(admin, "GET", "/payments/admin/fee")).percent).toBe(percent);
});

test("a tutor adds free time with the keyboard alone", async ({ page }) => {
  const tutor = await newTutor("Gia sư bàn phím");
  await call(tutor, "PUT", "/bookings/availability/me", { windows: [] });
  await signIn(page, tutor.login);
  await page.goto("/tutor/availability");
  const form = page.getByRole("group", { name: "Thêm khoảng giờ" });
  await form.getByLabel("Ngày").selectOption("7");
  await form.getByLabel("Từ").selectOption("08:00");
  await form.getByLabel("Đến").selectOption("10:30");
  await form.getByRole("button", { name: "Thêm khoảng" }).press("Enter");
  await page.getByRole("button", { name: "Lưu lịch rảnh" }).press("Enter");
  await expect(page.getByText("Đã lưu.")).toBeVisible();
  expect((await call(tutor, "GET", "/bookings/availability/me")).map((w: { dayOfWeek: number; startTime: string; endTime: string }) => `${w.dayOfWeek} ${w.startTime.slice(0, 5)} ${w.endTime.slice(0, 5)}`)).toEqual(["7 08:00 10:30"]);
});
