import test from "node:test";
import assert from "node:assert/strict";
import { mathParts } from "./math.ts";

const plain = (text: string) => ({ math: false, text });
const math = (text: string) => ({ math: true, text });

test("formulas stand between two dollar signs", () => {
  assert.deepEqual(mathParts("Tính $x^2$ rồi cộng $1$"), [plain("Tính "), math("x^2"), plain(" rồi cộng "), math("1")]);
  assert.deepEqual(mathParts("$\\frac{1}{2}$"), [math("\\frac{1}{2}")]);
  assert.deepEqual(mathParts(""), []);
});
test("a backslash makes the next character plain", () => {
  assert.deepEqual(mathParts("Giá \\$5, tập \\{1; 2\\}"), [plain("Giá $5, tập {1; 2}")]);
  assert.deepEqual(mathParts("$a = \\$5$"), [math("a = \\$5")]);
});
test("other backslashes and a dollar sign without its pair stay as typed", () => {
  assert.deepEqual(mathParts("C:\\tmp giá 5$"), [plain("C:\\tmp giá 5$")]);
});
