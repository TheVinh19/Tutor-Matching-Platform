import { randomUUID } from "node:crypto";
import { expect, test, type Browser, type Page } from "@playwright/test";
import { advance, call, confirmLesson, dayIn, demo, newTutor, newUser, now, pay, proposed, signIn, until, type User } from "./helpers";

const API = process.env.E2E_API ?? "http://localhost:18090";
const [MINUTE, HOUR, DAY] = [60_000, 3_600_000, 86_400_000];
const HW = "/coursework/homework";
const SECRET = "LOI-GIAI-BI-MAT";

async function open(browser: Browser, user: User): Promise<Page> {
  const page = await (await browser.newContext({ locale: "vi-VN", timezoneId: "Asia/Ho_Chi_Minh", viewport: { width: 1280, height: 900 } })).newPage();
  await signIn(page, user.login);
  return page;
}
const code = async (user: User, path: string) => (await fetch(`${API}/api/v1${path}`, { headers: { Authorization: `Bearer ${user.token}` } })).status;
async function upload(user: User, data: Buffer, name = "trang.png"): Promise<string> {
  const form = new FormData();
  form.append("file", new Blob([new Uint8Array(data)], { type: "image/png" }), name);
  form.append("clientId", randomUUID());
  const res = await fetch(`${API}/api/v1/coursework/files`, { method: "POST", headers: { Authorization: `Bearer ${user.token}` }, body: form });
  if (!res.ok) throw new Error(`upload: ${res.status} ${await res.text()}`);
  return (await res.json()).id;
}
const iso = (at: number) => new Date(at).toISOString();
const local = (at: number) => iso(at + 7 * HOUR).slice(0, 16);
const told = async (user: User, type: string) => (await call<{ type: string }[]>(user, "GET", "/notifications/me")).filter((n) => n.type === type).length;
const lessons = async (user: User, plan: string) => (await call(user, "GET", `/bookings/plans/${plan}`)).sessions as { id: string; startAt: string; endAt: string; status: string }[];

const q = [randomUUID(), randomUUID(), randomUUID()];
const content = (files: string[] = []) => ({
  instructions: "Trình bày từng bước.", mode: "BOTH", grading: "PER_QUESTION", maxPoints: 10, files: files.map((fileId) => ({ fileId })), references: [], solution: SECRET, solutionFiles: [],
  questions: [
    { id: q[0], type: "OPEN", content: "Tính đạo hàm của $x^2$", options: [], explanation: SECRET, points: 4 },
    { id: q[1], type: "OPEN", content: "Tìm cực trị của $x^2 - 2x$", options: [], explanation: SECRET, points: 4 },
    { id: q[2], type: "MULTIPLE_CHOICE", content: "Đạo hàm của hằng số", options: ["1", "0"], correct: "B", explanation: SECRET, points: 2 },
  ],
});
const give = async (tutor: User, plan: string, due: object, more: object = {}) => {
  const [made] = await call(tutor, "POST", `${HW}/batches`, {
    batchId: randomUUID(), start: "NOW", targets: [{ planId: plan, title: "Bài về nhà", content: content(), settings: { due, maxSubmissions: 2, solution: "MANUAL", ...more } }],
  });
  if (made.code) throw new Error(made.message);
  return made.homeworkId as string;
};
/** A class that was paid for, and the class as the coursework service knows it. */
async function start(tutor: User, learner: User, more?: object): Promise<string> {
  const plan = await proposed(learner, tutor, more);
  await pay(learner, plan);
  return plan;
}
/** Every lesson of the period, held and confirmed. */
async function teach(tutor: User, learner: User, plan: string): Promise<void> {
  for (const s of await lessons(learner, plan)) {
    await advance(Date.parse(s.startAt) + 1000);
    await call(tutor, "POST", `/bookings/sessions/${s.id}/start`);
    await advance(Date.parse(s.endAt) + 1000);
    await call(tutor, "POST", `/bookings/sessions/${s.id}/complete`, { report: { content: "Theo kế hoạch", actualStart: s.startAt, actualEnd: s.endAt } });
    await confirmLesson(learner, s.id);
  }
}

test("one lesson plan and one homework for two classes, from the first release to the next period", async ({ page, browser }) => {
  test.setTimeout(900_000);
  const [tutor, an, binh, stranger, rival] = [await newTutor("Gia sư giao bài"), await newUser("LEARNER"), await newUser("LEARNER"), await newUser("LEARNER"), await newUser("TUTOR")];
  const date = await dayIn(3);
  const dayOfWeek = new Date(`${date}T00:00:00Z`).getUTCDay() || 7;
  const [planA, planB] = [await start(tutor, an), await start(tutor, binh, { preferredSlots: [{ dayOfWeek, startTime: "14:00" }] })];
  const [firstA, firstB] = [(await lessons(an, planA))[0], (await lessons(binh, planB))[0]];
  await signIn(page, tutor.login);
  const photo = await page.screenshot();

  // One plan, two lessons; what is changed in one stays there.
  const template = await call(tutor, "POST", "/coursework/library/items", {
    id: randomUUID(), kind: "LESSON", title: "Đạo hàm",
    content: { goals: ["Tính được đạo hàm"], activities: [{ id: randomUUID(), name: "Khởi động", minutes: 10, content: "Ôn giới hạn", method: "", itemIds: [] }], attachments: [] },
  });
  for (const s of [firstA, firstB]) await call(tutor, "POST", `/coursework/sessions/${s.id}/lesson/apply`, { itemId: template.id });
  const mine = await call(tutor, "GET", `/coursework/sessions/${firstA.id}/lesson?planId=${planA}`);
  await call(tutor, "PUT", `/coursework/sessions/${firstA.id}/lesson`, { revision: mine.lesson?.revision ?? mine.revision, content: { ...(mine.lesson?.content ?? mine.content), goals: ["Chỉ lớp này"] } });
  expect(JSON.stringify(await call(tutor, "GET", `/coursework/sessions/${firstB.id}/lesson?planId=${planB}`))).not.toContain("Chỉ lớp này");

  // Released an hour before each lesson. One lesson moves, and its release goes along.
  const doc = await call(tutor, "POST", "/coursework/library/items", { id: randomUUID(), kind: "DOC", title: "Phiếu chuẩn bị", fileId: await upload(tutor, photo) });
  const shared = await call(tutor, "POST", "/coursework/shares", {
    batchId: randomUUID(), itemIds: [doc.id], scope: "SESSION", mode: "BEFORE_SESSION", offsetMinutes: 60, canDownload: true, targets: [{ planId: planA, sessionId: firstA.id }, { planId: planB, sessionId: firstB.id }],
  });
  expect(shared.map((s: { code: string | null }) => s.code ?? null)).toEqual([null, null]);
  const seen = async (u: User) => (await call(u, "GET", "/coursework/materials")).length;
  await call(tutor, "POST", `/bookings/sessions/${firstB.id}/cancel`, { reason: "Bận đột xuất" });
  const from = await dayIn(5);
  const [free] = await call(binh, "GET", `/bookings/sessions/${firstB.id}/reschedule/free?fromDate=${from}`);
  let day = from;
  while ((new Date(`${day}T00:00:00Z`).getUTCDay() || 7) !== free.dayOfWeek) day = iso(Date.parse(`${day}T00:00:00Z`) + DAY).slice(0, 10);
  await call(binh, "POST", `/bookings/sessions/${firstB.id}/reschedule`, { startAt: `${day}T${free.startTime.slice(0, 5)}:00+07:00` });
  const movedTo = Date.parse((await lessons(binh, planB)).find((s) => s.id === firstB.id)!.startAt);
  await until("the release to follow the lesson", async () => {
    const all = await call(tutor, "GET", `/coursework/shares?sessionId=${firstB.id}`);
    return Date.parse(all[0].dueAt) === movedTo - HOUR;
  });
  await advance(Date.parse(firstA.startAt) - HOUR - MINUTE);
  expect([await seen(an), await seen(binh)]).toEqual([0, 0]);
  await advance(Date.parse(firstA.startAt) - HOUR + 1000);
  await until("the material of the first class", async () => (await seen(an)) === 1);
  expect(await seen(binh)).toBe(0);

  // Given to both on one page, the second class with its own deadline.
  const base = await call(tutor, "POST", "/coursework/library/items", { id: randomUUID(), kind: "HOMEWORK", title: "Bài tập đạo hàm", content: content() });
  await page.goto(`/tutor/homework/new?mau=${base.id}`);
  const boxes = page.getByRole("group", { name: "Chọn lớp, tối đa 30." }).getByRole("checkbox");
  await expect(boxes).toHaveCount(2);
  const due = await now() + 3 * DAY;
  await page.getByLabel(/^Hạn nộp/).first().selectOption("FIXED");
  await page.locator('input[type="datetime-local"]').first().fill(local(due));
  await boxes.nth(0).check();
  await boxes.nth(1).check();
  await page.getByRole("button", { name: "Chỉnh riêng" }).nth(1).click();
  await page.getByRole("dialog").locator('input[type="datetime-local"]').first().fill(local(due + DAY));
  await page.getByRole("dialog").getByRole("button", { name: "Dùng cho lớp này" }).click();
  await page.getByRole("button", { name: "Giao cho 2 lớp" }).click();
  await expect(page).toHaveURL(/muc=da-giao/);
  const given: { homework: { id: string; planId: string; dueAt: string } }[] = await call(tutor, "GET", HW);
  expect(given).toHaveLength(2);
  expect(Math.abs(Date.parse(given[0].homework.dueAt) - Date.parse(given[1].homework.dueAt))).toBe(DAY);
  const [one, two] = [planA, planB].map((p) => given.find((g) => g.homework.planId === p)!.homework.id);

  // The learner answers, adds a photo and hands it in, on a phone.
  const mobile = await open(browser, an);
  await mobile.setViewportSize({ width: 360, height: 740 });
  await mobile.goto(`/learner/homework/${one}`);
  await mobile.getByLabel("Trả lời câu 1").fill("2x");
  await mobile.getByLabel("Trả lời câu 2").fill("x = 1");
  await mobile.locator('input[type="file"][multiple]').setInputFiles({ name: "bai-lam.png", mimeType: "image/png", buffer: photo });
  await expect(mobile.getByRole("button", { name: /^Xem bai-lam/ })).toBeVisible();
  expect(await mobile.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true);
  expect(JSON.stringify(await call(an, "GET", `${HW}/${one}`))).not.toContain(SECRET);
  await mobile.getByRole("button", { name: "Nộp bài", exact: true }).click();
  await mobile.getByRole("dialog").getByRole("button", { name: "Nộp bài" }).click();
  await expect(mobile.getByText("Đã nộp bài")).toBeVisible();

  // Two questions come back, are corrected, marked and returned.
  await page.goto(`/tutor/homework/${one}/submissions/1`);
  await page.getByRole("button", { name: "Bắt đầu chấm" }).click();
  await page.getByRole("button", { name: "Yêu cầu sửa bài" }).click();
  const ask = page.getByRole("dialog");
  for (const n of [1, 2]) {
    await ask.getByLabel(`Câu ${n}`, { exact: true }).check();
    await ask.getByLabel(`Cần sửa gì ở câu ${n}`).fill(`Trình bày lại câu ${n}`);
  }
  await ask.getByRole("button", { name: "Gửi yêu cầu" }).click();
  await expect(page.getByText("Đang chờ học sinh nộp bài sửa.")).toBeVisible();
  await mobile.goto(`/learner/homework/${one}`);
  await expect(mobile.getByText("Cần sửa", { exact: true }).first()).toBeVisible();
  await mobile.getByLabel("Trả lời câu 1").fill("(x^2)' = 2x");
  await mobile.getByRole("button", { name: "Nộp bài sửa" }).click();
  await mobile.getByRole("dialog").getByRole("button", { name: "Nộp bài" }).click();
  await expect(mobile.getByText("Đã nộp bài sửa")).toBeVisible();
  const second = `${HW}/${one}/submissions/2`;
  await call(tutor, "POST", `${second}/grading`);
  const { draft } = await call(tutor, "PUT", `${second}/grade`, { revision: 0, marks: { points: { [q[0]]: 4, [q[1]]: 3.5 }, notes: {}, comment: "Tốt hơn nhiều" }, files: [] });
  expect(JSON.stringify(await call(an, "GET", second))).not.toContain("Tốt hơn nhiều");
  await call(tutor, "POST", `${second}/return`, { revision: draft.revision });
  await mobile.goto(`/learner/homework/${one}?tab=ket-qua`);
  await expect(mobile.getByText("7,5/10 điểm").first()).toBeVisible();

  // A mark that was returned changes only with a reason, which both sides read; on a wide screen the three panels stand together.
  await page.setViewportSize({ width: 1600, height: 900 });
  await page.goto(`/tutor/homework/${one}/submissions/2`);
  for (const name of ["Đề và đáp án", "Bài làm", "Chấm"]) await expect(page.getByRole("region", { name, exact: true })).toBeVisible();
  await page.getByRole("button", { name: "Sửa kết quả" }).click();
  const regrade = page.getByRole("dialog");
  await regrade.getByLabel("Điểm câu 2").fill("4");
  await expect(regrade.getByRole("button", { name: "Lưu kết quả mới" })).toBeDisabled();
  await regrade.getByLabel(/^Lý do sửa/).fill("Chấm sót một ý");
  await regrade.getByRole("button", { name: "Lưu kết quả mới" }).click();
  await expect(page.getByText("8/10 điểm").first()).toBeVisible();
  await page.getByText("Xem 1 kết quả trước khi sửa").click();
  await expect(page.getByText("Câu 2: 3,5/", { exact: false })).toBeVisible();
  await page.goto("/tutor/homework?trang-thai=RETURNED");
  await page.getByLabel("Học sinh", { exact: true }).selectOption(an.id);
  await page.getByLabel("Bài tập", { exact: true }).selectOption(one);
  await page.getByLabel("Lần nộp").fill("2");
  const found = page.locator('a[href*="/submissions/"]');
  await expect(found).toHaveCount(1);
  await expect(found).toHaveAttribute("href", `/tutor/homework/${one}/submissions/2`);
  await mobile.reload();
  await expect(mobile.getByText("8/10 điểm").first()).toBeVisible();
  await expect(mobile.getByText(/Chấm sót một ý/).first()).toBeVisible();
  await mobile.goto("/learner");
  await expect(mobile.getByRole("heading", { name: "Bài tập và tài liệu" })).toBeVisible();

  // Nobody else gets at any of it.
  const file = (await call(an, "GET", `${HW}/${one}/submissions/1`)).files[0].id;
  expect(await code(tutor, `/coursework/files/${file}`)).toBe(200);
  const [support, admin] = [await demo("support"), await demo("admin")];
  for (const path of [`${HW}/${one}`, `${HW}/${one}/submissions/1`, `${HW}/${one}/comments`, `/coursework/files/${file}`]) {
    for (const who of [binh, stranger, rival]) expect(await code(who, path), path).toBe(404);
    // Admins may ask for a file, because of the pictures in the shared bank; this one does not exist for them.
    for (const who of [support, admin]) expect(await code(who, path), path).toBe(who === admin && path.includes("/files/") ? 404 : 403);
  }
  expect(await code(rival, `/coursework/sessions/${firstA.id}/lesson`)).toBe(404);
  expect(await code(an, `${HW}/${two}`)).toBe(404);

  // The next period: what was done stays where it was.
  await teach(tutor, an, planA);
  const ends = (await call(an, "GET", `/bookings/plans/${planA}`)).plan.endDate;
  const startDate = iso(Date.parse(`${ends}T00:00:00Z`) + 3 * DAY).slice(0, 10);
  const slots = [{ dayOfWeek: new Date(`${startDate}T00:00:00Z`).getUTCDay() || 7, startTime: "16:00" }];
  const { plan: { id: next } } = await call(an, "POST", `/bookings/plans/${planA}/renew`, { sessionsPerWeek: 1, startDate, weeks: 4, preferredSlots: slots });
  await call(tutor, "POST", `/bookings/plans/${next}/propose`, { slots });
  await pay(an, next);
  await mobile.goto(`/learner/plans/${next}?tab=bai-tap`);
  await expect(mobile.getByRole("link", { name: /Bài tập đạo hàm/ })).toBeVisible();
  await mobile.goto(`/learner/plans/${next}?tab=tai-lieu`);
  await expect(mobile.getByText("Phiếu chuẩn bị").first()).toBeVisible();
});

test("lost connections, second presses, two tabs, an ended session and a withdrawn material", async ({ page, browser }) => {
  test.setTimeout(600_000);
  const [tutor, learner, other] = [await newTutor("Gia sư mạng yếu"), await newUser("LEARNER"), await newUser("LEARNER")];
  const plan = await start(tutor, learner);
  const id = await give(tutor, plan, { mode: "NONE" });
  await signIn(page, learner.login);
  const photo = await page.screenshot();
  const context = page.context();
  await page.goto(`/learner/homework/${id}`);

  // Offline while typing and while a photo goes up: kept here, sent once when it is back.
  await expect(page.getByLabel("Trả lời câu 1")).toBeVisible();
  await context.setOffline(true);
  await page.getByLabel("Trả lời câu 1").fill("Viết lúc mất mạng");
  await expect(page.getByText("Mất kết nối, bài đang giữ trên máy này")).toBeVisible();
  await page.locator('input[type="file"][multiple]').setInputFiles({ name: "mat-mang.png", mimeType: "image/png", buffer: photo });
  await expect(page.getByRole("button", { name: "Thử lại" })).toBeVisible();
  await context.setOffline(false);
  await page.getByRole("button", { name: "Thử lại" }).click();
  await expect(page.getByRole("button", { name: /^Xem mat-mang/ })).toBeVisible();
  const draft = () => call(learner, "GET", `${HW}/${id}/draft`);
  await until("the draft to arrive", async () => (await draft()).files.length === 1 && Object.values((await draft()).answers).includes("Viết lúc mất mạng"));

  // Another tab writes something else: the learner is asked, nothing is lost.
  const tab = await context.newPage();
  await tab.goto(`/learner/homework/${id}`);
  await tab.getByLabel("Trả lời câu 2").fill("Từ tab thứ hai");
  await until("the second tab to save", async () => Object.values((await draft()).answers).includes("Từ tab thứ hai"));
  await page.getByLabel("Trả lời câu 2").fill("Từ tab thứ nhất");
  await expect(page.getByText("Bài này đã được sửa ở một tab hoặc thiết bị khác.", { exact: false })).toBeVisible();
  await page.getByRole("button", { name: "Giữ bản này" }).first().click();
  await until("the chosen one to be saved", async () => Object.values((await draft()).answers).includes("Từ tab thứ nhất"));

  // The answer to the submission never arrives; pressed again it is still one submission.
  await page.getByRole("button", { name: "Nộp bài", exact: true }).click();
  const dialog = page.getByRole("dialog");
  let lost = 0;
  await page.route("**/submissions", async (route) => { if (lost++) return route.continue(); await route.fetch(); await route.abort("connectionreset"); });
  await dialog.getByRole("button", { name: "Nộp bài" }).click();
  await expect.poll(() => lost).toBe(1);
  await expect(dialog.getByRole("button", { name: "Nộp bài" })).toBeEnabled();
  await dialog.getByRole("button", { name: "Nộp bài" }).dblclick();
  await expect(page.getByText("Đã nộp bài")).toBeVisible();
  expect((await call(learner, "GET", `${HW}/${id}`)).submissions).toHaveLength(1);
  await page.unroute("**/submissions");

  // Signed out, then somebody else signs in on the same browser: the work of the first is not shown or sent.
  const next = await give(tutor, plan, { mode: "NONE" });
  await page.goto(`/learner/homework/${next}`);
  await expect(page.getByLabel("Trả lời câu 1")).toBeVisible();
  await context.clearCookies();
  await page.getByLabel("Trả lời câu 1").fill("Viết khi đã hết phiên");
  await page.waitForTimeout(4000);
  expect((await call(learner, "GET", `${HW}/${next}/draft`)).revision).toBe(0);
  await signIn(tab, other.login);
  await tab.goto(`/learner/homework/${next}`);
  await expect(tab.getByText("Viết khi đã hết phiên")).toHaveCount(0);
  await expect(tab.getByLabel("Trả lời câu 1")).toHaveCount(0);
  await signIn(tab, learner.login);
  await tab.goto(`/learner/homework/${next}`);
  await expect(tab.getByLabel("Trả lời câu 1")).toHaveValue("Viết khi đã hết phiên");

  // Withdrawn: the old address answers like one that never was.
  const item = await call(tutor, "POST", "/coursework/library/items", { id: randomUUID(), kind: "DOC", title: "Sẽ thu hồi", fileId: await upload(tutor, photo) });
  const [{ shareIds: [share] }] = await call(tutor, "POST", "/coursework/shares", { batchId: randomUUID(), itemIds: [item.id], scope: "PLAN", mode: "NOW", canDownload: true, targets: [{ planId: plan }] });
  const file = item.version.file.id;
  expect(await code(learner, `/coursework/files/${file}`)).toBe(200);
  await call(tutor, "DELETE", `/coursework/shares/${share}`);
  expect(await code(learner, `/coursework/files/${file}`)).toBe(404);
});

test("the report of a lesson goes out while coursework is down", async ({ page }) => {
  test.setTimeout(300_000);
  const [tutor, learner] = [await newTutor("Gia sư vẫn báo cáo"), await newUser("LEARNER")];
  const plan = await start(tutor, learner);
  const [s] = await lessons(tutor, plan);
  await advance(Date.parse(s.startAt) + 1000);
  await call(tutor, "POST", `/bookings/sessions/${s.id}/start`);
  await advance(Date.parse(s.endAt) + 1000);
  await signIn(page, tutor.login);
  await page.route(/\/v1\/coursework\//, (route) => route.fulfill({ status: 503, contentType: "application/json", body: JSON.stringify({ code: "SERVICE_UNAVAILABLE", message: "Dịch vụ tạm gián đoạn" }) }));
  await page.goto("/tutor");
  await expect(page.getByRole("heading", { name: "Lịch dạy hôm nay" })).toBeVisible();
  await page.goto(`/tutor/sessions/${s.id}`);
  await expect(page.getByText("Dịch vụ tạm gián đoạn").first()).toBeVisible();
  await page.getByRole("button", { name: "Kết thúc buổi học" }).first().click();
  await page.getByRole("dialog").getByLabel("Nội dung đã dạy").fill("Dạy khi phần bài tập hỏng");
  await page.getByRole("dialog").getByRole("button", { name: "Kết thúc buổi học" }).click();
  await until("the report", async () => (await call(tutor, "GET", `/bookings/sessions/${s.id}`)).status === "COMPLETED_PENDING_CONFIRM");
});

test("reminders, the deadline, the trash and the year after a class come at their time, and money and marks stay as they were", async () => {
  test.setTimeout(900_000);
  const [tutor, learner] = [await newTutor("Gia sư đúng giờ"), await newUser("LEARNER")];
  const plan = await start(tutor, learner);
  const before = async () => JSON.stringify([await call(learner, "GET", `/payments/plans/${plan}/funds`), await call(learner, "GET", `/assessments/plans/${plan}/gradebook`), await lessons(learner, plan)]);
  const exp = async () => (await call(tutor, "GET", "/tutors/me/exp")).view;
  const standing = async () => { const { stats: { syncedAt: _, ...stats }, ...rest } = await exp(); return { ...rest, stats }; };
  const untouched = await before();
  const png = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==", "base64");

  // 24 hours and 2 hours before, at the deadline, and after it.
  const due = Math.ceil((await now() + 30 * HOUR) / MINUTE) * MINUTE;
  const id = await give(tutor, plan, { mode: "FIXED", at: iso(due) });
  const right = async () => (await call(learner, "GET", `${HW}/${id}`)).homework.right;
  const soon = () => told(learner, "HOMEWORK_DUE_SOON");
  expect(await soon()).toBe(0);
  await advance(due - DAY + 2000);
  await until("the first reminder", async () => (await soon()) === 1);
  await advance(due - 2 * HOUR + 2000);
  await until("the second reminder", async () => (await soon()) === 2);
  await advance(due - MINUTE);
  expect(await right()).toBe("NORMAL");
  await advance(due + 2000);
  expect(await right()).toBe("NONE");
  // Several moments in one jump: one reminder each at most.
  const far = await give(tutor, plan, { mode: "FIXED", at: iso(due + 3 * DAY) });
  await advance(due + 4 * DAY);
  await until("the reminders of the jump", async () => (await soon()) >= 3);
  expect(await soon()).toBeLessThanOrEqual(4);
  expect((await call(learner, "GET", `${HW}/${far}`)).homework.right).toBe("NONE");

  // Thirty days in the trash.
  const item = await call(tutor, "POST", "/coursework/library/items", { id: randomUUID(), kind: "DOC", title: "Bỏ đi", fileId: await upload(tutor, png) });
  await call(tutor, "DELETE", `/coursework/library/items/${item.id}`);
  const bin = await now();
  await advance(bin + 30 * DAY - MINUTE);
  expect(await code(tutor, `/coursework/library/items/${item.id}`)).toBe(200);
  await advance(bin + 30 * DAY + MINUTE);
  await until("the trash to be emptied", async () => (await code(tutor, `/coursework/library/items/${item.id}`)) === 404);

  // The year after the class: its files go, what was written and marked stays.
  const last = await start(tutor, learner);
  const earned = await standing();
  const keeps = await give(tutor, last, { mode: "NONE" }, { maxSubmissions: 1 });
  const mine = await upload(learner, png);
  await call(learner, "PUT", `${HW}/${keeps}/draft`, { revision: 0, answers: { [q[0]]: "2x" }, text: "", files: [{ fileId: mine, note: "" }] });
  await call(learner, "POST", `${HW}/${keeps}/submissions`, { clientId: randomUUID(), draftRevision: 1, homeworkVersion: 1 });
  const one = `${HW}/${keeps}/submissions/1`;
  await call(tutor, "POST", `${one}/grading`);
  await call(tutor, "PUT", `${one}/grade`, { revision: 0, marks: { points: { [q[0]]: 4, [q[1]]: 0 }, notes: {}, comment: "" }, files: [] });
  await call(tutor, "POST", `${one}/return`, { revision: 1 });
  expect(await standing()).toEqual(earned);
  const after = JSON.parse(await before());
  expect(JSON.stringify(after[1])).toBe(JSON.stringify(JSON.parse(untouched)[1]));
  expect(after[0].map((f: { amount: number }) => f.amount)).toEqual(JSON.parse(untouched)[0].map((f: { amount: number }) => f.amount));
  await teach(tutor, learner, last);
  const closed = async () => (await call(learner, "GET", `/bookings/plans/${last}`)).plan;
  for (let i = 0; i < 5 && !(await closed()).closedAt; i++) await advance(await now() + DAY);
  const { closedAt } = await closed();
  expect(closedAt).toBeTruthy();
  const year = new Date(Date.parse(closedAt) + 7 * HOUR);
  year.setUTCFullYear(year.getUTCFullYear() + 1);
  await advance(year.getTime() - 7 * HOUR - HOUR);
  expect(await code(learner, `/coursework/files/${mine}`)).toBe(200);
  await advance(year.getTime() - 7 * HOUR + HOUR);
  await until("the files to go", async () => (await code(learner, `/coursework/files/${mine}`)) === 410);
  expect((await call(learner, "GET", one)).results[0].score).toBe(4);
});

test("the assistant writes drafts only: what fails or is written again leaves the tutor's own text alone", async ({ page }) => {
  const tutor = await newTutor("Gia sư dùng AI");
  const item = await call(tutor, "POST", "/coursework/library/items", {
    id: randomUUID(), kind: "LESSON", title: "Hằng đẳng thức", subjectCode: "TOAN", levelCode: "THPT",
    content: { goals: ["Mục tiêu tôi tự viết"], activities: [], attachments: [] },
  });
  const stored = async () => JSON.stringify((await call(tutor, "GET", `/coursework/library/items/${item.id}`)).content);
  await signIn(page, tutor.login);
  await page.goto(`/tutor/library/lessons/${item.id}`);
  await page.getByText("Soạn nháp với AI").click();
  const write = page.getByRole("button", { name: "Viết nháp" });
  await page.getByLabel(/^Chủ đề/).last().fill("Hằng đẳng thức");
  await page.getByLabel(/^Yêu cầu thêm/).fill("#mock-sai-dinh-dang");
  await write.click();
  await expect(page.getByText(/Nội dung bạn đang soạn không bị ảnh hưởng/)).toBeVisible({ timeout: 60_000 });
  await page.getByLabel(/^Yêu cầu thêm/).fill("");
  await write.click();
  const draft = page.getByRole("region", { name: "Bản nháp của AI" });
  await expect(draft).toBeVisible({ timeout: 60_000 });
  const before = await stored();
  expect(before).toContain("Mục tiêu tôi tự viết");
  await draft.getByRole("button", { name: "Viết lại" }).first().click();
  await expect(page.getByLabel("Nội dung nguồn")).not.toHaveValue("");
  await page.getByLabel(/^Yêu cầu thêm/).fill("Dễ hơn");
  await write.click();
  await expect(draft.getByRole("heading", { name: /Bản nháp viết lại/ })).toBeVisible({ timeout: 60_000 });
  await draft.getByRole("button", { name: "Chèn", exact: true }).first().click();
  await expect(draft.getByRole("button", { name: "Chèn lần nữa" })).toBeVisible();
  expect(await stored()).toBe(before);
});
