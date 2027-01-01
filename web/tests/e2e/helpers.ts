import { execFileSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import { expect, type Page } from "@playwright/test";

const API = process.env.E2E_API ?? "http://localhost:18090";
const MAIL = process.env.E2E_MAIL ?? "http://localhost:18025";
/** Of infra/e2e.env. */
const PASSWORD = "Demo@12345";
/** Hoàn Kiếm, Hà Nội. */
export const HOME = { line: "12 Lý Thái Tổ", detail: "Tầng 3", ward: "Phường Hoàn Kiếm", province: "Hà Nội", lat: 21.0285, lng: 105.8542 };

/** Only containers of the throwaway stack (project lumi-e2e). */
export const container = (action: "stop" | "start", service: string) => execFileSync("docker", [action, `lumi-e2e-${service}-1`], { stdio: "ignore" });

export type User = { login: string; token: string; id: string };

/** Any answer that is not 2xx throws with its body; code: the refusal that is expected instead. */
export async function call<T = any>(user: User | null, method: string, path: string, body?: unknown, code?: string): Promise<T> {
  const res = await fetch(`${API}/api/v1${path}`, {
    method, headers: { "Content-Type": "application/json", ...(user && { Authorization: `Bearer ${user.token}` }) }, body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await res.text();
  const answer = text ? JSON.parse(text) : null;
  if (code ? answer?.code !== code : !res.ok) throw new Error(`${method} ${path}: ${res.status} ${text}`);
  return answer;
}

export async function until<T>(what: string, check: () => Promise<T | null | undefined | false>): Promise<T> {
  for (let i = 0; i < 60; i++) {
    const found = await check();
    if (found) return found;
    await new Promise((r) => setTimeout(r, 1000));
  }
  throw new Error(`Waited 60 seconds: ${what}`);
}

export async function loginAs(login: string): Promise<User> {
  const { accessToken } = await call(null, "POST", "/identity/auth/login", { login, password: PASSWORD });
  return { login, token: accessToken, id: JSON.parse(Buffer.from(accessToken.split(".")[1], "base64url").toString()).sub };
}
export const demo = (name: string) => loginAs(`${name}@demo.giasu.vn`);

/** The newest mail to this address, or the newest with this subject. */
export const mailTo = (address: string, subject?: string) => until(`mail to ${address}`, async () => {
  const { messages } = await (await fetch(`${MAIL}/api/v1/search?query=${encodeURIComponent(`to:${address}${subject ? ` subject:"${subject}"` : ""}`)}`)).json();
  return messages[0] && await (await fetch(`${MAIL}/api/v1/message/${messages[0].ID}`)).json() as { Subject: string; Text: string };
});

let made = 0;
/** Registers with an email code, like a person does. */
export async function newUser(role: "LEARNER" | "TUTOR", phone = `09${String(Date.now()).slice(-8)}`): Promise<User> {
  const username = `e2e${Date.now().toString(36)}${made++}`;
  const email = `${username}@example.test`;
  await call(null, "POST", "/identity/auth/register", { username, email, password: PASSWORD, role });
  const code = /\b\d{6}\b/.exec((await mailTo(email)).Text)![0];
  await call(null, "POST", "/identity/auth/verify-email", { email, code });
  const user = await loginAs(email);
  await call(user, "PUT", "/identity/me/phone", { phone });
  return user;
}

/** A tutor of maths for grades 10 to 12 with a full profile and video, not sent for review yet. */
export async function draftTutor(name: string): Promise<User> {
  const tutor = await newUser("TUTOR");
  const subject = { subjectCode: "TOAN", levelCode: "THPT" };
  await call(tutor, "PUT", "/tutors/me/profile", {
    fullName: name, bio: "Dạy Toán cho học sinh cấp 3.", experience: "5 năm dạy kèm.", teachingMode: "FLEX", subjects: [subject],
    travelRange: { lat: 21.03, lng: 105.85, ward: "Phường Hoàn Kiếm", province: "Hà Nội", radiusKm: 10 },
  });
  await call(tutor, "POST", "/tutors/me/videos", { url: "https://www.youtube.com/watch?v=dQw4w9WgXcQ", title: "Bài giảng mẫu", ...subject });
  return tutor;
}

/** An approved tutor of maths for grades 10 to 12 who is free every day and travels 10 km from the centre of Hanoi. */
export async function newTutor(name: string): Promise<User> {
  const [tutor, admin] = [await draftTutor(name), await demo("admin")];
  await call(tutor, "POST", "/tutors/me/profile/submit");
  await call(admin, "POST", "/tutors/admin/subjects/approve", { accountId: tutor.id, subjectCode: "TOAN", levelCodes: ["THPT"] });
  const { videos } = await call(admin, "GET", `/tutors/admin/profiles/${tutor.id}/extras`);
  await call(admin, "POST", `/tutors/admin/videos/${videos[0].id}/approve`);
  await call(admin, "POST", `/tutors/admin/profiles/${tutor.id}/approve`, {});
  await call(tutor, "PUT", "/bookings/availability/me", { windows: [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, startTime: "08:00", endTime: "22:00" })) });
  return tutor;
}

/** Four questions of the tutor's own; B is right in all of them. */
export async function exam(tutor: User, planId: string, title: string): Promise<string> {
  const [topic] = await call(tutor, "GET", "/assessments/topics?subject=TOAN&level=THPT");
  const { draft: { id } } = await call(tutor, "POST", "/assessments/drafts", { planId, title, kind: "PERIODIC", grade: 10 });
  for (const n of [1, 2, 3, 4]) {
    await call(tutor, "POST", `/assessments/drafts/${id}/questions`, {
      question: { topicId: topic.id, difficulty: 1, content: `Số nào bằng ${n} + 1?`, options: [`${n}`, `${n + 1}`, `${n + 2}`, `${n + 3}`], correct: "B", explanation: `${n} + 1 = ${n + 1}.` },
    });
  }
  const { draft: { revision } } = await call(tutor, "PATCH", `/assessments/drafts/${id}`, { revision: (await call(tutor, "GET", `/assessments/drafts/${id}`)).draft.revision, durationMinutes: 10 });
  const { examId } = await call(tutor, "POST", `/assessments/drafts/${id}/assign`, { clientRequestId: randomUUID(), planId, revision, shuffleOptions: false });
  return examId;
}

export const now = async () => Date.parse((await call(await demo("admin"), "GET", "/identity/admin/demo/clock")).now);
/** Moves the demo clock of the whole stack forward, stopping at every deadline on the way. */
export const advance = async (to: number) => call<{ steps: number; emailsWaiting: number }>(await demo("admin"), "POST", "/identity/admin/demo/clock", { to: new Date(to).toISOString() });
/** The date in Vietnam, some days from the demo's today. */
export const dayIn = async (days: number) => new Date(await now() + days * 86_400_000 + 7 * 3_600_000).toISOString().slice(0, 10);

/** A period the tutor has accepted, not paid yet. startDate: needed when a service is down, because the demo clock asks all of them. */
export async function proposed(learner: User, tutor: User, more: object = {}, startDate?: string): Promise<string> {
  startDate ??= await dayIn(3);
  const preferredSlots = "preferredSlots" in more ? more.preferredSlots : [{ dayOfWeek: new Date(`${startDate}T00:00:00Z`).getUTCDay() || 7, startTime: "09:00" }];
  const { plan: { id } } = await call(learner, "POST", "/bookings/plans", {
    tutorId: tutor.id, subjectCode: "TOAN", levelCode: "THPT", mode: "ONLINE", sessionsPerWeek: 1, startDate, weeks: 4, preferredSlots, ...more,
  });
  await call(tutor, "POST", `/bookings/plans/${id}/propose`, { slots: preferredSlots });
  return id;
}

/** The learner accepts a lesson with the report they have read. */
export async function confirmLesson(learner: User, id: string): Promise<void> {
  const { reports } = await call(learner, "GET", `/bookings/sessions/${id}/report`);
  await call(learner, "POST", `/bookings/sessions/${id}/confirm?reportVersion=${reports[0]?.version ?? 0}`);
}

/** Through the partner that only pretends to move money. */
export async function pay(learner: User, planId: string): Promise<void> {
  const { payUrl } = await call(learner, "POST", `/payments/plans/${planId}/charges`, { provider: "PARTNER_MOCK" });
  await fetch(payUrl, { method: "POST", body: new URLSearchParams({ action: "pay" }), redirect: "manual" });
  await until("the plan to be confirmed", async () => (await call(learner, "GET", `/bookings/plans/${planId}`)).plan.status === "CONFIRMED");
}

export async function signIn(page: Page, login: string): Promise<void> {
  await page.context().clearCookies();
  await page.goto("/login");
  await page.getByLabel("Tên đăng nhập hoặc email").fill(login);
  await page.getByRole("textbox", { name: "Mật khẩu" }).fill(PASSWORD);
  await page.getByRole("button", { name: "Đăng nhập", exact: true }).click();
  await expect(page).not.toHaveURL(/login/);
  // The clock bar reloads the page once when it learns of a shift; a navigation before that would be lost.
  await page.waitForLoadState("networkidle");
}
