import { test } from "node:test";
import assert from "node:assert/strict";
import { withPicture, withText } from "./keep.ts";
import { plainBody } from "../composer/body.ts";

const q = { content: "Câu có $x$ và [hình] * ở đây", explanation: "", body: plainBody(["1", "[hình]", "3", "4"], "A") };

test("a picture takes the place that was kept for it, in the question first and then in an option", () => {
  const first = { ...q, ...withPicture(q, "f1", "Hình") };
  assert.equal(first.content, "Câu có $x$ và ![Hình](file:f1) \\* ở đây");
  assert.equal(first.body.format, "RICH");
  const second = { ...first, ...withPicture(first, "f2", "Hình") };
  assert.equal(second.body.options[1].text, "![Hình](file:f2)");
  const third = { ...second, ...withPicture(second, "f3", "Hình") };
  assert.equal(third.content, "Câu có $x$ và ![Hình](file:f1) \\* ở đây\n\n![Hình](file:f3)", "with no place left it goes to the end");
});

test("text read from a part of the page goes to the end of the question, in the format the question has", () => {
  assert.equal(withText(q, "a_b").content, "Câu có $x$ và [hình] * ở đây\na_b");
  const richer = { ...q, ...withPicture(q, "f1", "Hình") };
  assert.ok(withText(richer, "a_b").content.endsWith("\na\\_b"));
});
