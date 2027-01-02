import assert from "node:assert/strict";
import { test } from "node:test";
import { omml } from "./mathml-to-omml.ts";

/** Without the settings of the runs, which say only how letters look. */
const bare = (latex: string) => omml(latex)?.replace(/<m:rPr>.*?<\/m:rPr>|<w:rPr>.*?<\/w:rPr>/g, "").replaceAll("<m:r><m:t xml:space=\"preserve\">", "‹").replaceAll("</m:t></m:r>", "›");

test("the formulas of school exams become formulas of Word", () => {
  assert.equal(bare("\\frac{x^2}{x+1}"), "<m:oMath><m:f><m:num><m:sSup><m:e>‹x›</m:e><m:sup>‹2›</m:sup></m:sSup></m:num><m:den>‹x›‹+›‹1›</m:den></m:f></m:oMath>");
  assert.equal(bare("\\sqrt{x}"), '<m:oMath><m:rad><m:radPr><m:degHide m:val="1"/></m:radPr><m:deg/><m:e>‹x›</m:e></m:rad></m:oMath>');
  assert.equal(bare("\\sqrt[3]{x}"), "<m:oMath><m:rad><m:deg>‹3›</m:deg><m:e>‹x›</m:e></m:rad></m:oMath>");
  assert.match(bare("\\int_0^1 x^2\\,dx")!, /<m:nary><m:naryPr><m:chr m:val="∫"\/><\/m:naryPr><m:sub>‹0›<\/m:sub><m:sup>‹1›<\/m:sup><m:e><m:sSup>.*‹d›‹x›<\/m:e><\/m:nary>/);
  assert.match(bare("\\int f")!, /<m:subHide m:val="1"\/><m:supHide m:val="1"\/><\/m:naryPr><m:sub\/><m:sup\/><m:e>‹f›/);
  assert.match(bare("\\begin{cases}x=1\\\\y=2\\end{cases}")!, /<m:d><m:dPr><m:begChr m:val="{"\/><m:endChr m:val=""\/><\/m:dPr><m:e><m:m>.*<m:mr><m:e>‹x›‹=›‹1›<\/m:e><\/m:mr>/);
  assert.match(bare("\\left.x\\right|_0")!, /<m:begChr m:val=""\/><m:endChr m:val="\|"\/>/);
  assert.match(bare("\\binom{n}{k}")!, /<m:begChr m:val="\("\/>.*<m:type m:val="noBar"\/>/);
  for (const [latex, sign] of [["\\vec{a}", "\u20d7"], ["\\overrightarrow{AB}", "\u20d7"], ["\\overline{z}", "\u0305"], ["\\widehat{ABC}", "\u0302"]]) assert.match(bare(latex)!, new RegExp(`<m:acc><m:accPr><m:chr m:val="${sign}"/>`), latex);
  assert.equal(bare("\\overset{\\frown}{AB}"), "<m:oMath><m:limUpp><m:e>‹A›‹B›</m:e><m:lim>‹⌢›</m:lim></m:limUpp></m:oMath>");
  assert.match(omml("\\mathbb{R}")!, /<m:scr m:val="double-struck"\/>/);
  assert.match(omml("5\\text{ cm}")!, /<m:nor\/>.*\scm</);
  assert.match(omml("a<b")!, />&lt;</);
});

test("a formula Word cannot hold is left to the caller, whole", () => {
  assert.equal(omml("x+\\cancel{y}"), null);
  assert.equal(omml("\\khongco{x}"), null);
});
