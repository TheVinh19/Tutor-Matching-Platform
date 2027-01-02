import assert from "node:assert/strict";
import { test } from "node:test";
import { fromNode, type PastedNode } from "./paste.ts";

type Child = PastedNode | string;
const text = (s: string): PastedNode => ({ nodeType: 3, nodeName: "#text", textContent: s, childNodes: [] });
/** el("p.font-weight:bold", ...): a tag and its style. */
function el(tag: string, ...children: Child[]): PastedNode {
  const [name, style] = tag.split(".", 2);
  return { nodeType: 1, nodeName: name.toUpperCase(), textContent: null, childNodes: children.map((c) => (typeof c === "string" ? text(c) : c)), getAttribute: (a) => (a === "style" ? style ?? null : null) };
}
const paste = (...children: Child[]) => fromNode(el("body", ...children));

test("keeps bold, italic, underlined, lists, tables and breaks", () => {
  assert.equal(paste(el("p", "Cho ", el("b", "tam giác "), "ABC"), el("p", el("i", "vuông"), el("br"), el("u", "tại A"))), "Cho **tam giác** ABC\n*vuông*\n__tại A__");
  assert.equal(paste(el("ol", el("li", "một"), el("li", el("strong", "hai"))), el("ul", el("li", "ba"))), "1. một\n2. **hai**\n- ba");
  assert.equal(paste(el("table", el("tbody", el("tr", el("th", "x"), el("th", "y")), el("tr", el("td", "a|b"), el("td", el("p", "1"), el("p", "2")))))), "| x | y |\n|---|---|\n| a\\|b | 1 2 |");
});

test("reads Word and Google Docs", () => {
  assert.equal(paste(el("p.mso-list:l0 level1 lfo1", el("span.mso-list:Ignore", "1.", el("span", "\u00a0\u00a0 ")), "Câu một"), el("p.mso-list:l1", el("span", "·  "), "ý")), "1. Câu một\n- ý");
  assert.equal(paste(el("b.font-weight:normal", el("span.font-weight:700", "Đậm"), el("span.font-style:italic", " nghiêng"))), "**Đậm** *nghiêng*");
});

test("nothing that runs or points elsewhere comes in", () => {
  assert.equal(paste(el("script", "alert(1)"), el("style", "p{}"), el("a", "bấm"), el("img"), el("p", "<script>x</script> [x](javascript:x)")), "bấm\n<script>x</script> [x](javascript:x)");
  assert.equal(paste("2 * 3 ____ ![a](file:x)"), "2 \\* 3 \\_\\_\\_\\_ \\![a](file:x)");
});
