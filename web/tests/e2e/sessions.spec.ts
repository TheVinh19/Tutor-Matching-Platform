import { expect, test } from "@playwright/test";
import { call, demo, signIn } from "./helpers";

test("signing out ends the session in this browser", async ({ page }) => {
  await signIn(page, "learner1@demo.giasu.vn");
  await page.goto("/learner/courses");
  await page.getByRole("button", { name: /Tài khoản/ }).first().click();
  await page.getByRole("menuitem", { name: "Đăng xuất" }).click();
  await expect(page).not.toHaveURL(/\/learner/);
  expect((await page.context().cookies()).filter((c) => c.name === "giasu_token" && c.value)).toEqual([]);
  await page.goto("/learner/courses");
  await expect(page).toHaveURL(/login/);
});

test("a token that is no longer good leads to the login page and back", async ({ page }) => {
  await signIn(page, "learner1@demo.giasu.vn");
  const cookie = (await page.context().cookies()).find((c) => c.value.split(".").length === 3)!;
  await page.goto("/learner/courses");
  await expect(page.getByRole("tab").first()).toBeVisible();
  // The signature does not fit any more: to the services the same as one that has expired.
  await page.context().addCookies([{ ...cookie, value: `${cookie.value.slice(0, -6)}AAAAAA` }]);
  await page.goto("/learner/requests");
  await expect(page).toHaveURL(/login/, { timeout: 15_000 });
  expect(new URL(page.url()).searchParams.get("next")).toContain("/learner/requests");
});

test("a locked staff account is out within half a minute", async ({ page }) => {
  const [admin, support] = [await demo("admin"), await demo("support")];
  await signIn(page, "support@demo.giasu.vn");
  await page.goto("/support");
  await call(admin, "PUT", `/identity/admin/accounts/${support.id}/status`, { status: "RESTRICTED" });
  try {
    await expect(async () => { await call(support, "GET", "/care/support/tickets?view=ALL", undefined, "UNAUTHORIZED"); }).toPass({ timeout: 40_000 });
    await page.goto("/support");
    await expect(page).toHaveURL(/login/, { timeout: 15_000 });
    await call(null, "POST", "/identity/auth/login", { login: "support@demo.giasu.vn", password: "Demo@12345" }, "ACCOUNT_RESTRICTED");
  } finally {
    await call(admin, "PUT", `/identity/admin/accounts/${support.id}/status`, { status: "ACTIVE" });
  }
  await call(support, "GET", "/care/support/tickets?view=ALL");
});
