import { expect, test, type Page } from "@playwright/test";
import { call, exam, newTutor, newUser, pay, proposed, signIn } from "./helpers";

/** What the browser does when the learner turns to another window, which a test cannot do for real. */
const turnAway = (page: Page, away: boolean) => page.evaluate((state) => {
  Object.defineProperty(document, "visibilityState", { configurable: true, get: () => state });
  document.dispatchEvent(new Event("visibilitychange"));
}, away ? "hidden" : "visible");

test("the learner is told beforehand, the tutor sees when the page was left, and the score stays as it is", async ({ page, browser }) => {
  test.setTimeout(300_000);
  const tutor = await newTutor("Gia sư theo dõi"), learner = await newUser("LEARNER");
  const plan = await proposed(learner, tutor);
  await pay(learner, plan);
  const quiet = await exam(tutor, plan, "Bài không ghi");
  const { items: [{ id }] } = await call(tutor, "GET", "/assessments/drafts");

  await signIn(page, tutor.login);
  await page.goto(`/tutor/exams/drafts/${id}`);
  await page.getByRole("button", { name: "Giao bài" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel(/Ghi lúc học sinh rời trang/).check();
  await dialog.getByRole("button", { name: "Giao bài" }).click();
  await expect(dialog.getByText("Đã giao bài.")).toBeVisible();
  const given = (await call(learner, "GET", "/assessments/exams/me")).map((v: { exam: { id: string; watch: boolean } }) => v.exam).find((e: { watch: boolean }) => e.watch);

  const phone = await (await browser.newContext({ viewport: { width: 360, height: 760 } })).newPage();
  await signIn(phone, learner.login);
  const sent: string[] = [];
  phone.on("request", (r) => { if (r.url().endsWith("/events")) sent.push(r.postData()!); });

  await phone.goto(`/learner/exams/${quiet}`);
  await expect(phone.getByText(/Thời gian dừng ở từng câu được đo/)).toBeVisible();
  await expect(phone.getByText(/Bài này ghi lại lúc rời trang/)).toHaveCount(0);
  await phone.getByRole("button", { name: "Bắt đầu làm bài" }).click();
  await expect(phone.getByRole("timer")).toBeVisible();
  await turnAway(phone, true);
  await turnAway(phone, false);
  const times = phone.waitForRequest((r) => r.method() === "PUT" && r.url().endsWith("/answers"));
  await phone.waitForTimeout(2500);
  await phone.getByRole("radiogroup", { name: "câu 1", exact: true }).getByRole("radio", { name: /^B\./ }).click();
  const body = (await times).postDataJSON();
  expect(Object.values<number>(body.times.seconds).reduce((a, b) => a + b, 0)).toBeGreaterThanOrEqual(1);
  expect(sent).toEqual([]);

  await phone.goto(`/learner/exams/${given.id}`);
  await expect(phone.getByText(/Bài này ghi lại lúc rời trang.*không trừ điểm/)).toBeVisible();
  await phone.getByRole("button", { name: "Bắt đầu làm bài" }).click();
  await expect(phone.getByRole("button", { name: "Toàn màn hình" })).toBeVisible();
  await turnAway(phone, true);
  await turnAway(phone, false);
  await phone.context().setOffline(true);
  await phone.waitForTimeout(500);
  await phone.context().setOffline(false);
  await expect.poll(() => sent.length).toBeGreaterThanOrEqual(3);
  await expect(phone.getByText(/^Còn /).first()).toBeVisible();
  expect(await phone.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true);
  await phone.screenshot({ path: ".next/e2e/watch-phone.png" });
  await phone.getByRole("button", { name: "Nộp bài" }).click();
  await phone.getByRole("button", { name: "Nộp bài" }).click();
  await expect(phone.getByText("0/10 điểm")).toBeVisible();

  await page.goto(`/tutor/exams/${given.id}`);
  const marks = page.getByRole("list", { name: "Các mốc trong lúc làm bài" }).getByRole("listitem");
  await expect(marks).toHaveCount(4);
  await expect(marks).toContainText(["Rời trang làm bài", "Trở lại trang làm bài", "Mất kết nối", "Có kết nối lại"]);
  await expect(page.getByText("Chỉ để tham khảo, có thể do mất mạng hoặc thông báo trên máy.")).toBeVisible();
  await page.screenshot({ path: ".next/e2e/watch-tutor.png", fullPage: true });
});
