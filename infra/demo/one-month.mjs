// One month of lessons through the real APIs (spec 2026-12-10, mục 8): learner2 pays for 8 sessions with tutor1, the demo clock runs through 7 of them.
// The 8th is left for the audience. With --all the script also does the 8th, the closing on the 8th and payday on the 10th, and checks the money.
// Needs profile demo and a clean demo ("Đặt lại demo"). It moves the demo clock. Run: node --env-file=.env infra/demo/one-month.mjs [--all]
import assert from "node:assert/strict";
import { inflateRawSync } from "node:zlib";

const API = process.env.API_URL ?? "http://localhost:8090";
const PASSWORD = process.env.DEMO_PASSWORD || "Demo@12345";
const TUTOR1 = "00000000-0000-0000-0000-000000000002";
const HOUR = 3600_000;

async function call(token, method, path, body) {
  const res = await fetch(`${API}/api/v1${path}`, {
    method, headers: { "Content-Type": "application/json", ...(token && { Authorization: `Bearer ${token}` }) }, body: body && JSON.stringify(body),
  });
  const text = await res.text();
  if (!res.ok) throw new Error(`${method} ${path}: ${res.status} ${text}`);
  return text ? JSON.parse(text) : null;
}
/** The rows of the finance export, each a list of cells. */
async function excel(token, query) {
  const res = await fetch(`${API}/api/v1/payments/admin/transactions/export?${query}`, { headers: { Authorization: `Bearer ${token}` } });
  assert.equal(res.status, 200);
  const zip = Buffer.from(await res.arrayBuffer());
  let at = zip.readUInt32LE(zip.length - 6); // the list of files, at the end of a ZIP without a comment
  for (; zip.readUInt32LE(at) === 0x02014b50; at += 46 + zip.readUInt16LE(at + 28) + zip.readUInt16LE(at + 30) + zip.readUInt16LE(at + 32)) {
    if (zip.toString("utf8", at + 46, at + 46 + zip.readUInt16LE(at + 28)) !== "xl/worksheets/sheet1.xml") continue;
    const file = zip.readUInt32LE(at + 42);
    const data = file + 30 + zip.readUInt16LE(file + 26) + zip.readUInt16LE(file + 28);
    const xml = inflateRawSync(zip.subarray(data, data + zip.readUInt32LE(at + 20))).toString("utf8");
    return [...xml.matchAll(/<row .*?<\/row>/gs)].map(([row]) => [...row.matchAll(/<c\/>|<c>.*?<\/c>|<c .*?<\/c>/gs)].map(([c]) => c.replace(/<[^>]*>/g, "")));
  }
  throw new Error("Không có trang tính trong file Excel");
}
const login = async (name) => (await call(null, "POST", "/identity/auth/login", { login: `${name}@demo.giasu.vn`, password: PASSWORD })).accessToken;
async function until(what, check) {
  for (let i = 0; i < 60; i++) {
    const found = await check();
    if (found) return found;
    await new Promise((r) => setTimeout(r, 1000));
  }
  throw new Error(`Chờ quá 60 giây: ${what}`);
}
/** The date in Vietnam, "YYYY-MM-DD", of a moment. */
const vnDate = (ms) => new Date(ms + 7 * HOUR).toISOString().slice(0, 10);
/** A moment in Vietnam from "YYYY-MM" plus months, a day and a time. */
const vn = (month, plus, day, time) => {
  const [y, m] = month.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1 + plus, day, ...time.split(":").map(Number)) - 7 * HOUR);
};

const [admin, tutor, learner] = await Promise.all(["admin", "tutor1", "learner2"].map(login));
const clock = async () => Date.parse((await call(admin, "GET", "/identity/admin/demo/clock")).now);
async function jump(to) {
  if (to.getTime() <= await clock()) return;
  const { steps } = await call(admin, "POST", "/identity/admin/demo/clock", { to: to.toISOString() });
  console.log(`Tua tới ${to.toLocaleString("vi-VN", { timeZone: "Asia/Ho_Chi_Minh" })} (${steps} mốc)`);
}

const now = vnDate(await clock()).slice(0, 7);
await jump(new Date(vn(now, 1, 1, "09:00") - 72 * HOUR)); // three days before month M, so that all 8 sessions are in M
const month = vnDate(vn(now, 1, 1, "09:00").getTime()).slice(0, 7);
await call(tutor, "PUT", "/payments/tutor/payout-account", { bankCode: "VCB", accountNo: "0123456789", holder: "GIA SU DEMO" });

const slots = [{ dayOfWeek: 1, startTime: "09:00" }, { dayOfWeek: 3, startTime: "09:00" }];
const plan = await call(learner, "POST", "/bookings/plans", {
  tutorId: TUTOR1, subjectCode: "TOAN", levelCode: "THPT", mode: "ONLINE", sessionsPerWeek: 2, startDate: `${month}-01`, weeks: 4, preferredSlots: slots,
});
const id = plan.id ?? plan.plan.id;
await call(tutor, "POST", `/bookings/plans/${id}/propose`, { slots });
const charge = await call(learner, "POST", `/payments/plans/${id}/charges`, { provider: "PARTNER_MOCK" });
await fetch(charge.payUrl, { method: "POST", body: new URLSearchParams({ action: "pay" }), redirect: "manual" });
const paid = await until("thanh toán và chốt lịch", async () => {
  const c = await call(learner, "GET", `/payments/plans/${id}/charge`);
  return c.planConfirmedAt && c;
});
console.log(`Hóa đơn ${paid.code}: ${paid.paidAmount.toLocaleString("vi-VN")}đ, kế hoạch ${id}`);

const { sessions } = await call(learner, "GET", `/bookings/plans/${id}`);
sessions.sort((a, b) => a.startAt.localeCompare(b.startAt));
assert.equal(sessions.length, 8);
async function teach(session) {
  await jump(new Date(session.startAt));
  await call(tutor, "POST", `/bookings/sessions/${session.id}/start`);
  await jump(new Date(session.endAt));
  await call(tutor, "POST", `/bookings/sessions/${session.id}/complete`, { report: { content: "Buổi học theo kế hoạch", actualStart: session.startAt, actualEnd: session.endAt } });
  await call(learner, "POST", `/bookings/sessions/${session.id}/confirm?reportVersion=1`);
}
for (const s of sessions.slice(0, 7)) await teach(s);
console.log("Đã nghiệm thu 7 buổi.");

if (!process.argv.includes("--all")) {
  console.log(`Buổi 8: ${new Date(sessions[7].startAt).toLocaleString("vi-VN", { timeZone: "Asia/Ho_Chi_Minh" })}. Tua tới giờ đó ở /admin/demo, gia sư bắt đầu và kết thúc buổi,
học viên xác nhận, rồi "Tới 23:59 ngày 8" và "Tới 00:00 ngày 10".`);
  process.exit();
}
await teach(sessions[7]);
await jump(vn(month, 1, 8, "23:59"));
const [batch] = await call(admin, "GET", "/payments/admin/payout-batches");
assert.deepEqual([batch.lines, batch.tutorAmount, batch.feeAmount], [8, 1_360_000, 240_000]);
await jump(vn(month, 1, 10, "00:00"));
const income = await until("đối tác xác nhận lệnh chi", async () => {
  const i = await call(tutor, "GET", "/payments/tutor/income");
  return i.totals.paid > 0 && i;
});
assert.equal(income.totals.paid, 1_360_000);
const summary = await call(admin, "GET", `/payments/admin/summary?from=${month}-01&to=${vnDate(await clock())}`);
assert.deepEqual([summary.period.paidOut, summary.period.fee], [1_360_000, 240_000]);
// Every transaction one by one: page, Excel and totals tell the same amounts.
const range = `from=${vnDate(Date.parse(paid.paidAt ?? paid.planConfirmedAt))}&to=${vnDate(await clock())}`;
const all = await call(admin, "GET", `/payments/admin/summary?${range}`);
for (const [type, total] of [["PAYMENT", all.period.received], ["REFUND", all.period.refunded], ["PAYOUT", all.period.paidOut]]) {
  const page = await call(admin, "GET", `/payments/admin/transactions?type=${type}&${range}&size=100`);
  const rows = await excel(admin, `type=${type}&${range}`);
  const cells = rows.slice(1, -1).map((r) => [r[2], r[3], Number(r[4])]);
  assert.deepEqual(cells, page.items.map((i) => [i.code ?? "", i.txn ?? "", i.amount]), `${type}: Excel khác trang`);
  assert.deepEqual([Number(rows.at(-1)[4]), page.amount], [page.items.reduce((n, i) => n + i.amount, 0), total], `${type}: tổng không khớp`);
}
assert.equal(all.period.received, all.period.refunded + all.period.paidOut + all.period.fee, "Tiền vào khác tiền ra cộng phí");
assert.equal(income.funds.filter((f) => f.status === "PAID_OUT").reduce((n, f) => n + f.tutorAmount, 0), 1_360_000);
console.log(`Gia sư nhận 1.360.000đ (${income.payouts[0].reference}), Lumi ghi nhận phí 240.000đ.`);
