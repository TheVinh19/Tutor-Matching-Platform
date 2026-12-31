// Counts and checks the sample question bank straight from its SQL files, no database needed:
//   node infra/demo/check-questions.mjs            exits 1 when a question is broken
// Whether a question may be used is still a person's decision: only APPROVED ones reach an exam.
import { readFileSync, readdirSync } from "node:fs";
import { createRequire } from "node:module";

const katex = createRequire(new URL("../../web/package.json", import.meta.url))("katex");
const DIR = new URL("../../server/services/assessment-service/src/main/resources/db/demo/", import.meta.url);
const GOAL = 60;
const files = readdirSync(DIR).filter((f) => /^R__demo_questions.*\.sql$/.test(f)).sort();
const catalogue = [...readFileSync(new URL("R__demo_questions.sql", DIR), "utf8").matchAll(/^ \('(\w+)',\s*'(\w+)',\s*(\d+|NULL),\s*'([^']+)'\)/gm)];

/** The rows of "INSERT INTO demo_questions VALUES": numbers and quoted texts. */
function rowsOf(sql) {
  const values = sql.slice(sql.indexOf("INSERT INTO demo_questions VALUES"), sql.indexOf("INSERT INTO questions"));
  return [...values.matchAll(/^ \(((?:'(?:[^']|'')*'|[^'()])*)\)[,;]$/gm)].map((m) =>
    [...m[1].matchAll(/'((?:[^']|'')*)'|(\d+)/g)].map((c) => (c[1] === undefined ? Number(c[2]) : c[1].replaceAll("''", "'"))));
}

const problems = [], groups = new Map(), seen = new Map();
const plain = (t) => t.toLowerCase().normalize("NFC").replace(/[\s.,:?!]+/g, " ").trim();
for (const file of files) {
  const sql = readFileSync(new URL(file, DIR), "utf8");
  const [, subject, level] = /'(\w+)', '(\w+)',(?: 9| t\.grade), t\.id/.exec(sql);
  const status = /'(PENDING|APPROVED)'/.exec(sql)[1];
  const ninth = catalogue[0][4].split("|"); // the first file names its topics by number
  const topics = catalogue.filter((c) => c[1] === subject && c[2] === level).flatMap((c) => c[4].split("|"));
  const rows = rowsOf(sql).map(([n, topic, ...rest]) => [n, typeof topic === "number" ? ninth[topic - 1] : topic, ...rest]);
  if (rows.length !== (sql.match(/^ \(\d+, /gm) ?? []).length) problems.push(`${file}: some rows could not be read`);
  const counts = groups.get(`${subject} ${level}`) ?? { status, topics: new Map(topics.map((t) => [t, [0, 0, 0]])) };
  groups.set(`${subject} ${level}`, counts);
  for (const [n, topic, difficulty, content, ok, w1, w2, w3, explanation] of rows) {
    const bad = (what) => problems.push(`${file} câu ${n}: ${what}`);
    if (!counts.topics.has(topic)) { bad(`chủ đề "${topic}" không có trong danh mục`); continue; }
    counts.topics.get(topic)[difficulty - 1]++;
    const options = [ok, w1, w2, w3];
    if (options.some((o) => !o)) bad("thiếu phương án");
    if (new Set(["SINH", "VAN"].includes(subject) ? options : options.map(plain)).size < 4) // AA and aa, or a name with and without capitals
      bad("hai phương án trùng nhau");
    if (!explanation || explanation.length < 15) bad("thiếu lời giải");
    if (/(đáp án|phương án|chọn) [ABCD](?!\p{L})/iu.test(explanation)) bad("lời giải nhắc chữ cái, mà đề thi xáo phương án");
    if (/(cả|tất cả)[^.]{0,20}(đều đúng|trên|đều sai)/iu.test(options.join(" "))) bad("phương án phụ thuộc thứ tự");
    const key = plain(`${content} ${[...options].sort().join(" ")}`);
    if (seen.has(key)) bad(`trùng ${seen.get(key)}`);
    seen.set(key, `${file} câu ${n}`);
    for (const text of [content, ...options, explanation]) {
      if ((text.match(/\$/g) ?? []).length % 2) { bad(`lẻ dấu $: ${text}`); continue; }
      for (const [, tex] of text.matchAll(/\$([^$]+)\$/g)) {
        try { katex.renderToString(tex, { throwOnError: true, strict: "ignore" }); } catch (e) { bad(`công thức lỗi: ${e.message}`); }
      }
    }
  }
}
for (const [, subject, level] of catalogue) if (!groups.has(`${subject} ${level}`)) groups.set(`${subject} ${level}`, { status: "-", topics: new Map() });

console.log("Nhóm                 Trạng thái   Dễ  Vừa  Khó  Tổng");
let written = 0;
for (const [name, { status, topics }] of groups) {
  const sum = [...topics.values()].reduce((a, c) => a.map((x, i) => x + c[i]), [0, 0, 0]);
  const total = sum.reduce((a, b) => a + b);
  written += total;
  console.log(`${name.padEnd(20)} ${status.padEnd(10)} ${sum.map((x) => String(x).padStart(4)).join(" ")} ${String(total).padStart(5)}${total >= GOAL ? "" : `  thiếu ${GOAL - total}`}`);
  if (process.argv.includes("--topics")) for (const [t, c] of topics) console.log(`   ${t}: ${c.join("/")}`);
  if (total && sum.some((x) => x < total * 0.1 || x > total * 0.65)) problems.push(`${name}: độ khó lệch ${sum.join("/")}`);
}
console.log(`\n${groups.size} nhóm, ${written} câu đã soạn, ${[...groups.values()].filter((g) => g.status === "APPROVED").length} nhóm đã duyệt.`);
if (problems.length) { console.error(`\n${problems.length} lỗi:\n${problems.join("\n")}`); process.exit(1); }
console.log("Không có câu nào lỗi.");
