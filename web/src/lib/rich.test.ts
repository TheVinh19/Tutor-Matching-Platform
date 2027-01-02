import assert from "node:assert/strict";
import { test } from "node:test";
import { mathParts } from "./math.ts";
import { chartPoints, enrich, insert, isFormatted, plainToRich, rich, toggleList, toggleMark, type Inline } from "./rich.ts";

const ID = "11111111-2222-3333-4444-555555555555";
const t = (text: string): Inline => ({ kind: "text", text });
const line = (source: string) => { const [n, ...more] = rich(source); assert.equal(more.length, 0); assert.ok(n.kind === "text"); return n.children; };

test("marks, formulas and pictures in a line", () => {
  assert.deepEqual(line(`a **b** *c* __d__ $x*y$ ![tam giác](file:${ID})`), [
    t("a "), { kind: "bold", children: [t("b")] }, t(" "), { kind: "italic", children: [t("c")] }, t(" "), { kind: "underline", children: [t("d")] }, t(" "),
    { kind: "math", text: "x*y" }, t(" "), { kind: "image", id: ID, alt: "tam giác" }]);
  assert.deepEqual(line("***x***"), [{ kind: "bold", children: [{ kind: "italic", children: [t("x")] }] }]);
  assert.deepEqual(line("**a *b***"), [{ kind: "bold", children: [t("a "), { kind: "italic", children: [t("b")] }] }]);
  assert.deepEqual(line("***b* a**"), [{ kind: "bold", children: [{ kind: "italic", children: [t("b")] }, t(" a")] }]);
});

test("signs that mark nothing stay as they are", () => {
  for (const s of ["2 * 3 * 4", "Điền vào ____ và ______", "**chưa đóng", "a ** b **", "![x](https://e.vn/a.png)", "[x](javascript:alert(1))", "<script>alert(1)</script>", '<img src=x onerror="x">', "giá $5", "**", "***"]) {
    assert.deepEqual(line(s), [t(s)], s);
  }
  assert.deepEqual(line("\\*a\\* \\$5 \\frac \\![x]"), [t("*a* $5 \\frac ![x]")]);
});

test("lists, tables and charts are blocks of their own", () => {
  assert.deepEqual(rich("Cho:\n- a\n- b\n3. c\n\nHết"), [
    { kind: "text", children: [t("Cho:")] }, { kind: "list", start: null, items: [[t("a")], [t("b")]] }, { kind: "list", start: 3, items: [[t("c")]] }, { kind: "text", children: [t("Hết")] }]);
  assert.deepEqual(rich("| x | $|y|$ |\n|---|---|\n| 1 | 2 \\| 3 |"), [
    { kind: "table", head: [[t("x")], [{ kind: "math", text: "|y|" }]], rows: [[[t("1")], [t("2 | 3")]]] }]);
  assert.deepEqual(rich("| 1 | |"), [{ kind: "table", head: null, rows: [[[t("1")], []]] }]);
  assert.deepEqual(rich("```chart pie\nA | 12\nB | 3,5\n```"), [{ kind: "chart", form: "pie", points: [{ label: "A", value: 12 }, { label: "B", value: 3.5 }] }]);
  assert.equal(rich("```chart pie\nA | nhiều\n```")[0].kind, "text");
  assert.equal(chartPoints(""), null);
});

test("plain text made rich says the same", () => {
  for (const s of ["a * b * c *d* **e** __f__ ____", "- a\n1. b\n12. c\n| d | e\n```chart bar\nx | 1\n```", "Giá \\$5, tập \\{1\\} và $x_1 * y_1$\n\n  \\* \\frac \\\\", "$a\n- b$ c", "![x](file:" + ID + ")", "2. ", "$5 _a_", ""]) {
    const nodes = rich(plainToRich(s));
    assert.ok(nodes.length <= 1, s);
    const shown = nodes.flatMap((n) => (n.kind === "text" ? n.children : [])).map((c) => ({ math: c.kind === "math", text: "text" in c ? c.text : "?" }));
    assert.deepEqual(shown, mathParts(s).map((p) => (p.math ? { ...p, text: p.text.replace(/\n/g, " ") } : p)), s);
    assert.equal(isFormatted(plainToRich(s)), false, s);
  }
  assert.ok(isFormatted("**a**") && isFormatted("- a"));
});

test("marking, listing and putting in", () => {
  assert.deepEqual(toggleMark({ text: "một hai ba", start: 4, end: 8 }, "**"), { text: "một **hai** ba", start: 6, end: 9 });
  assert.deepEqual(toggleMark({ text: "một **hai** ba", start: 6, end: 9 }, "**"), { text: "một hai ba", start: 4, end: 7 });
  assert.equal(toggleMark({ text: "**hai**", start: 2, end: 5 }, "*").text, "***hai***");
  assert.equal(toggleMark({ text: "***hai***", start: 3, end: 6 }, "**").text, "*hai*");
  assert.deepEqual(toggleList({ text: "a\nb\nc", start: 2, end: 5 }, true), { text: "a\n1. b\n2. c", start: 2, end: 11 });
  assert.equal(toggleList({ text: "a\n1. b\n2. c", start: 2, end: 11 }, true).text, "a\nb\nc");
  assert.equal(toggleList({ text: "1. b", start: 0, end: 0 }, false).text, "- b");
  assert.deepEqual(insert({ text: "ab", start: 1, end: 1 }, "| x |", true), { text: "a\n| x |\nb", start: 8, end: 8 });
  assert.deepEqual(enrich({ text: "a*b c", start: 4, end: 5 }, "PLAIN"), { text: "a\\*b c", start: 5, end: 6 });
});
