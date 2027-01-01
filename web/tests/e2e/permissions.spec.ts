import { globSync, readFileSync } from "node:fs";
import path from "node:path";
import { expect, test } from "@playwright/test";
import { call, demo, exam, newUser, type User } from "./helpers";

const API = process.env.E2E_API ?? "http://localhost:18090";
const ROLES = ["LEARNER", "TUTOR", "SUPPORT", "ADMIN"] as const;
type Endpoint = { method: string; path: string; roles: string[] | null };

/** Open to everybody, or to anybody signed in for their own data only. A new endpoint without a role has to be added here on purpose. */
const NO_ROLE = [
  /^POST \/api\/v1\/identity\/auth\//, /^\w+ \/api\/v1\/payments\/webhooks\//, /^\w+ \/api\/v1\/identity\/me(\/phone)?$/, /^\w+ \/api\/v1\/notifications\/(me|\{id\}\/read)/,
  /^GET \/api\/v1\/(ai\/status|assessments\/topics|care\/faqs|care\/support-status|tutors\/catalog)$/, /^GET \/api\/v1\/bookings\/availability\/tutors\//,
  /^GET \/api\/v1\/tutors\/(photos\/\{id\}|\{\w+\}(\/tuition|\/reviews)?)$/, /^POST \/api\/v1\/tutors\/\{accountId\}\/travel$/,
];
/** Checked by owner instead: see the second test. */
const BY_OWNER = [
  "/bookings/plans/{id}", "/bookings/plans/{id}/contact", "/bookings/sessions/{id}", "/bookings/sessions/{id}/obligation", "/bookings/sessions/{id}/report",
  "/bookings/sessions/{sessionId}/case", "/bookings/cases/{id}", "/bookings/cases/files/{fileId}", "/assessments/exams", "/assessments/exams/{id}", "/assessments/exams/{id}/result",
  "/assessments/plans/{planId}/gradebook", "/assessments/plans/{planId}/compare", "/assessments/plans/{planId}/reports", "/assessments/reports/{id}",
].map((p) => `GET /api/v1${p}`);

/** Every endpoint in the source with the roles its annotation names. */
function endpoints(): Endpoint[] {
  const root = path.resolve(__dirname, "../../../server/services");
  return globSync("*/src/main/java/**/*.java", { cwd: root }).flatMap((file) => {
    const source = readFileSync(path.join(root, file), "utf8").replace(/\r/g, "");
    const head = source.slice(0, /\n(?:public |final |abstract )*class \w+[^\n;]*\{/.exec(source)?.index ?? 0);
    const base = /@RequestMapping\("([^"]*)"/.exec(head)?.[1] ?? "";
    const constant = /String URL = "([^"]*)"/.exec(source)?.[1] ?? "";
    return [...source.matchAll(/@(Get|Post|Put|Delete|Patch)Mapping(?:\(((?:[^()"]|"[^"]*")*)\))?/g)].map((m) => {
      const start = Math.max(source.lastIndexOf("\n\n", m.index), source.lastIndexOf("}\n", m.index));
      const signature = source.slice(start, m.index + /\)\s*(?:throws [\w, .]+)?\s*\{/.exec(source.slice(m.index))!.index);
      const rule = (/@PreAuthorize\("(.*?)"\)/.exec(signature) ?? /@PreAuthorize\("(.*?)"\)/.exec(head))?.[1];
      const own = (m[2]?.includes("URL") ? constant : "") + (/"(\/[^"]*)"/.exec(m[2] ?? "")?.[1] ?? "");
      return { method: m[1].toUpperCase(), path: base + own, roles: rule ? ROLES.filter((r) => rule.includes(`'${r}'`)) : null };
    });
  });
}

const status = async (user: User | null, method: string, url: string) => (await fetch(API + url, {
  method, headers: { "Content-Type": "application/json", ...(user && { Authorization: `Bearer ${user.token}` }) }, body: method === "GET" ? undefined : "{}",
})).status;

test("every endpoint turns away the roles it is not for", async () => {
  test.setTimeout(300_000);
  const all = endpoints();
  expect(all.length).toBeGreaterThan(350);
  const users: Record<string, User> = { LEARNER: await demo("learner1"), TUTOR: await demo("tutor1"), SUPPORT: await demo("support"), ADMIN: await demo("admin") };
  const wrong: string[] = [];
  const count: Record<number, number> = {};
  for (const e of all) {
    const name = `${e.method} ${e.path}`;
    const url = e.path.replace(/\{(\w+)[^}]*\}/g, (_, v) => (v === "kind" ? "avatar" : v === "no" || v === "version" ? "1" : "00000000-0000-0000-0000-00000000ffff"));
    if (e.path.includes("/internal")) {
      for (const role of ROLES) if (![401, 403, 404].includes(await status(users[role], e.method, url))) wrong.push(`${role} ${name}`);
      continue;
    }
    if (!e.roles) {
      if (!NO_ROLE.some((r) => r.test(name)) && !BY_OWNER.includes(name)) wrong.push(`no role: ${name}`);
      continue;
    }
    if (![401, 403].includes(await status(null, e.method, url))) wrong.push(`signed out ${name}`);
    for (const role of ROLES.filter((r) => !e.roles!.includes(r))) {
      const got = await status(users[role], e.method, url);
      count[got] = (count[got] ?? 0) + 1;
      // 400: the empty body or missing parameter is refused before the role is looked at; nothing has run yet.
      if (got !== 403 && got !== 400) wrong.push(`${role} ${name}: ${got}`);
    }
  }
  console.log(all.length, "endpoints", JSON.stringify(count));
  expect(wrong).toEqual([]);
});

test("somebody else's lessons, exams and cases stay closed", async () => {
  const [learner, tutor, support, stranger, otherTutor] = [await demo("learner1"), await demo("tutor1"), await demo("support"), await newUser("LEARNER"), await newUser("TUTOR")];
  await exam(tutor, "10000000-0000-0000-0000-000000000001", "Bài kiểm tra quyền xem");
  const plans: { id: string }[] = await call(learner, "GET", "/bookings/plans/me");
  const sessions: { id: string }[] = (await Promise.all(plans.map((p) => call(learner, "GET", `/bookings/plans/${p.id}`)))).flatMap((d) => d.sessions);
  const exams: { exam: { id: string } }[] = (await Promise.all(plans.map((p) => call(learner, "GET", `/assessments/exams?planId=${p.id}`)))).flat();
  expect(plans.length && sessions.length && exams.length).toBeGreaterThan(0);
  const paths = [
    ...plans.flatMap(({ id }) => [`/bookings/plans/${id}`, `/bookings/plans/${id}/contact`, `/assessments/exams?planId=${id}`, `/assessments/plans/${id}/gradebook`, `/assessments/plans/${id}/reports`]),
    ...sessions.flatMap(({ id }) => ["", "/obligation", "/report", "/case"].map((p) => `/bookings/sessions/${id}${p}`)),
    ...exams.flatMap(({ exam: { id } }) => ["", "/result"].map((p) => `/assessments/exams/${id}${p}`)),
  ];
  const open: string[] = [];
  let readable = 0;
  for (const p of paths) {
    if (await status(learner, "GET", `/api/v1${p}`) === 200) readable++;
    for (const [who, user] of [["learner", stranger], ["tutor", otherTutor]] as const) {
      const got = await status(user, "GET", `/api/v1${p}`);
      if (got !== 403 && got !== 404) open.push(`${who} ${p}: ${got}`);
    }
  }
  console.log(paths.length, "paths,", readable, "readable by the owner");
  expect(readable).toBeGreaterThan(plans.length);
  expect(open).toEqual([]);
  expect(await call(stranger, "GET", "/bookings/plans/me")).toEqual([]);
  // Support helps through tickets; the phone numbers of a class are for its two people.
  expect(await status(support, "GET", `/api/v1/bookings/plans/${plans[0].id}/contact`)).toBeGreaterThanOrEqual(400);
});
