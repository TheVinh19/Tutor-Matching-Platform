import { expect, test } from "@playwright/test";
import { signIn } from "./helpers";

for (const [name, home] of [["learner1", "/learner"], ["tutor1", "/tutor"], ["support", "/support"], ["admin", "/admin"]]) {
  test(`${name} signs in, sees only their own area and signs out`, async ({ page }) => {
    await signIn(page, `${name}@demo.giasu.vn`);
    await page.goto(home);
    await expect(page).toHaveURL(new RegExp(`${home}(/|$)`));
    await page.goto(home === "/admin" ? "/learner" : "/admin");
    await expect(page).not.toHaveURL(home === "/admin" ? /\/learner/ : /\/admin/);
    await page.context().clearCookies();
    // The page above may still be on its way somewhere, which cancels the first try.
    await expect(async () => {
      await page.goto(home);
      await expect(page).toHaveURL(/login/);
    }).toPass();
  });
}
