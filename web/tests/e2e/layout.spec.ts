import { randomUUID } from "node:crypto";
import { expect, test, type Page } from "@playwright/test";
import { advance, call, demo, exam, newTutor, newUser, now, pay, proposed, signIn, type User } from "./helpers";

const WIDTHS = [320, 360, 768, 1024, 1440];
/** 100 characters, with one word longer than a phone is wide. */
const LONG = `Nguyễn ${"Công Tằng Tôn Nữ ".repeat(3)}${"Thuhuyenkhanh".repeat(4)}`.slice(0, 100).trim();

/** What sticks out of the page to the right, unless it is inside something that scrolls by itself. */
const sticksOut = (page: Page) => page.evaluate(() => {
  const width = document.documentElement.clientWidth;
  const clipped = (e: Element | null): boolean => !!e && e !== document.body && (getComputedStyle(e).overflowX !== "visible" || clipped(e.parentElement));
  const out = [...document.querySelectorAll("body *")].filter((e) => e.getBoundingClientRect().right > width + 1 && e.getBoundingClientRect().width > 0 && !clipped(e.parentElement))
    .slice(0, 3).map((e) => `${e.tagName} "${(e.textContent ?? "").slice(0, 40)}"`);
  return document.documentElement.scrollWidth > width + 1 || out.length ? [`scrolls ${document.documentElement.scrollWidth - width}px`, ...out] : [];
});

async function everyWidth(page: Page, paths: string[]): Promise<string[]> {
  const wrong: string[] = [];
  for (const path of paths) {
    await page.setViewportSize({ width: WIDTHS[0], height: 900 });
    await page.goto(path);
    await page.waitForLoadState("networkidle");
    await expect(page.getByText("Đang tải", { exact: false })).toHaveCount(0);
    for (const width of WIDTHS) {
      await page.setViewportSize({ width, height: 900 });
      await page.waitForTimeout(150);
      const out = await sticksOut(page);
      if (out.length) wrong.push(`${path} at ${width}: ${out.join(", ")}`);
    }
  }
  return wrong;
}

test("every page fits phones, tablets and laptops with names of 100 characters", async ({ page }) => {
  test.setTimeout(1_200_000);
  const [tutor, learner, other, admin, support] = [await newTutor(LONG), await newUser("LEARNER"), await newUser("TUTOR"), await demo("admin"), await demo("support")];
  await call(learner, "PUT", "/identity/me/basics", { fullName: LONG, phone: "0912345678" });
  const plan = await proposed(learner, tutor, { note: LONG });
  await signIn(page, learner.login);
  const wrong = await everyWidth(page, [`/learner/plans/${plan}/payment`]); // no invoice yet
  await pay(learner, plan);
  const { sessions: [session] } = await call(learner, "GET", `/bookings/plans/${plan}`);
  const examId = await exam(tutor, plan, LONG);
  const { id: ticket } = await call(learner, "POST", "/care/tickets", { clientId: randomUUID(), source: "WEB", category: "OTHER", subject: LONG, body: LONG });
  const own = (base: string) => [
    ...["", "/courses", "/requests", "/schedule", "/exams", "/notifications", "/notifications?tab=can-xu-ly", "/support"].map((p) => base + p),
    ...["tong-quan", "lich", "bai-kiem-tra", "hoc-phi", "cac-ky"].map((t) => `${base}/plans/${plan}?tab=${t}`),
    `${base}/plans/${plan}/progress`, `${base}/sessions/${session.id}`,
  ];
  const visits: [User, string[]][] = [
    [learner, [...own("/learner"), ...["gioi-thieu", "hoc-tap", "tai-khoan", "thanh-toan"].map((t) => `/learner/profile?tab=${t}`), `/learner/exams/${examId}`, `/learner/support/${ticket}`,
      "/learner/practice", `/learner/plans/${plan}/payment`, "/", "/tutors", `/tutors/${tutor.id}`, "/help"]],
    [tutor, [...own("/tutor"), ...["gioi-thieu", "giang-day", "tai-khoan", "nhan-tien", "thanh-tich"].map((t) => `/tutor/profile?tab=${t}`), `/tutor/exams/${examId}`,
      "/tutor/availability", "/tutor/income", "/tutor/rank", "/tutor/reviews", "/tutor/teaching-profile"]],
    [other, ["/tutor", "/tutor/profile", "/tutor/teaching-profile"]],
    [support, ["/support", "/support/tickets", "/support/cases", "/support/faqs", "/support/reports"]],
    [admin, ["", "/profiles", `/profiles/${tutor.id}`, "/cases", "/ranks", "/reviews", "/questions", "/finance", "/payments", "/payouts", "/fee", "/notifications", "/support", "/ai-config", "/ai-logs", "/demo"].map((p) => `/admin${p}`)],
  ];
  for (const [user, paths] of visits) {
    await page.setViewportSize({ width: 1280, height: 900 });
    await signIn(page, user.login);
    wrong.push(...await everyWidth(page, paths));
  }
  expect(wrong).toEqual([]);
});

test("the profile: reading first, wrong values, closing with changes, a failed save and old links", async ({ page }) => {
  test.setTimeout(300_000);
  const [tutor, learner] = [await newTutor("Gia sư xem hồ sơ"), await newUser("LEARNER")];
  await signIn(page, learner.login);
  await page.goto("/learner/profile");
  await expect(page.getByText("Thêm họ tên")).toBeVisible();
  await expect(page.locator("main").getByRole("textbox")).toHaveCount(0);

  const dialog = page.getByRole("dialog", { name: "Sửa thông tin" });
  const open = async () => { await page.getByRole("button", { name: "Sửa thông tin" }).first().click(); await expect(dialog).toBeVisible(); };
  let saves = 0; // of the private part
  page.on("request", (r) => { if (r.method() === "PUT" && r.url().endsWith("/identity/me/basics")) saves++; });
  await open();
  await page.keyboard.press("Escape"); // nothing typed: closes at once
  await expect(dialog).toBeHidden();
  await open();
  await dialog.getByLabel(/^Họ và tên/).fill("Trần Minh Anh");
  await dialog.getByLabel(/^Số điện thoại/).fill("123");
  await dialog.getByRole("button", { name: "Lưu thay đổi" }).click();
  await expect(dialog.getByLabel(/^Số điện thoại/)).toBeFocused();
  await expect(dialog.getByLabel(/^Số điện thoại/)).toHaveAttribute("aria-invalid", "true");
  expect(saves).toBe(0);
  await page.keyboard.press("Escape");
  await page.getByRole("button", { name: "Sửa tiếp" }).click();
  await expect(dialog.getByLabel(/^Họ và tên/)).toHaveValue("Trần Minh Anh");

  await dialog.getByLabel(/^Số điện thoại/).fill("0912345678");
  await page.route("**/identity/me/basics", (r) => r.fulfill({ status: 503, contentType: "application/json", body: JSON.stringify({ code: "UNAVAILABLE", message: "Dịch vụ đang bận" }) }));
  await dialog.getByRole("button", { name: "Lưu thay đổi" }).click();
  await expect(dialog.getByRole("alert")).toBeVisible();
  await expect(dialog.getByLabel(/^Họ và tên/)).toHaveValue("Trần Minh Anh");
  expect((await call(learner, "GET", "/identity/me")).fullName ?? null).toBeNull();
  await page.unroute("**/identity/me/basics");
  await dialog.getByRole("button", { name: "Lưu thay đổi" }).click();
  await expect(dialog).toBeHidden();
  await expect(page.getByRole("banner").or(page.getByRole("complementary")).getByText("Trần Minh Anh").first()).toBeVisible(); // the account menu, without loading the page again

  await signIn(page, tutor.login);
  for (const [from, to] of [["?tab=day-hoc", "/tutor/teaching-profile"], ["?muc=minh-chung", "/tutor/teaching-profile?muc=minh-chung"], ["?tab=lien-he", "/tutor/profile?tab=tai-khoan"]]) {
    await page.goto(`/tutor/profile${from}`);
    await expect(page).toHaveURL(new RegExp(`${to.replace("?", "\\?")}$`));
  }
  await page.goto("/tutor/profile?tab=nhan-tien");
  await expect(page.getByRole("tab", { name: /nhận tiền/i })).toHaveAttribute("aria-selected", "true");

  // A tutor's phone is kept although the reviewed part could not be sent; pressing again sends only that part.
  await page.goto("/tutor/profile");
  await open();
  await dialog.getByLabel(/^Số điện thoại/).fill("0987654321");
  await dialog.getByLabel(/^Tiêu đề hồ sơ/).fill("Dạy Toán lớp 10 đến 12");
  await page.route("**/tutors/me/**", (r) => (r.request().method() === "GET" ? r.continue() : r.fulfill({ status: 503, contentType: "application/json", body: JSON.stringify({ code: "UNAVAILABLE", message: "Dịch vụ đang bận" }) })));
  await dialog.getByRole("button", { name: /Lưu thay đổi|Gửi duyệt/ }).click();
  await expect(dialog.getByText(/Đã lưu thông tin riêng/)).toBeVisible();
  expect((await call(tutor, "GET", "/identity/me")).phone).toBe("0987654321");
  await page.unroute("**/tutors/me/**");
  const before = saves;
  await dialog.getByRole("button", { name: /Lưu thay đổi|Gửi duyệt/ }).click();
  await expect(dialog).toBeHidden();
  expect(saves - before).toBe(0); // the phone is not sent a second time
  expect((await call(tutor, "GET", "/tutors/me/profile")).revision.content.headline).toBe("Dạy Toán lớp 10 đến 12");
});

test("the years of teaching follow the demo clock into the next year", async ({ page }) => {
  test.setTimeout(600_000);
  const tutor = await newTutor("Gia sư nhiều năm");
  const year = new Date(await now() + 7 * 3_600_000).getUTCFullYear(); // the stack keeps the demo clock of earlier runs
  const { fullName, bio, experience, education, teachingMethod, avatarId, coverId, headline, contentVersion } = await call(tutor, "GET", "/tutors/me/profile");
  await call(tutor, "PUT", `/tutors/me/profile/revision?version=${contentVersion}`,
    { fullName, bio, experience, education: education ?? "", teachingMethod: teachingMethod ?? "", avatarId, coverId, headline: headline ?? "", teachingSince: 2023 });
  await call(await demo("admin"), "POST", `/tutors/admin/revisions/${(await call(tutor, "GET", "/tutors/me/profile")).revision.id}/approve`);
  // Signed in: a guest is not told of the demo clock.
  await signIn(page, tutor.login);
  await page.goto("/tutor/profile");
  await expect(page.getByText(`${year - 2023} năm kinh nghiệm`, { exact: true })).toBeVisible();
  await advance(Date.parse(`${year + 1}-01-01T00:00:05+07:00`));
  await signIn(page, tutor.login); // learns of the shift
  await page.goto("/tutor/profile");
  await expect(page.getByText(`${year + 1 - 2023} năm kinh nghiệm`, { exact: true })).toBeVisible();
  await page.goto(`/tutors/${tutor.id}`);
  await expect(page.getByText(`${year + 1 - 2023} năm kinh nghiệm (gia sư tự khai)`)).toBeVisible();
});
