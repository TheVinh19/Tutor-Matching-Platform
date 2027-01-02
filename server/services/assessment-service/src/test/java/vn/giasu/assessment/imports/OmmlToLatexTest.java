package vn.giasu.assessment.imports;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vn.giasu.common.text.Formulas;

class OmmlToLatexTest {
    /** Elements without their prefix, "x" for a run. */
    private static Optional<String> read(String xml) {
        String full = xml.replaceAll("<(/?)([a-zA-Z])", "<$1m:$2").replaceAll("(?<=[ ])(val)=", "m:$1=");
        return OmmlToLatex.latex(Ooxml.tree(("<m:oMath xmlns:m='http://schemas.openxmlformats.org/officeDocument/2006/math' xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'>" + full
                + "</m:oMath>").getBytes(StandardCharsets.UTF_8)));
    }

    private static String r(String text) { return "<r><t>" + text + "</t></r>"; }

    private static void says(String latex, String xml) {
        String read = read(xml).orElse(null);
        assertEquals(latex, read);
        assertNull(Formulas.problem("$" + read + "$"), read);
    }

    @Test
    void everyPartOfAFormula() {
        says("\\frac{1}{2}", "<f><num>" + r("1") + "</num><den>" + r("2") + "</den></f>");
        says("{a}/{b}", "<f><fPr><type val='lin'/></fPr><num>" + r("a") + "</num><den>" + r("b") + "</den></f>");
        says("\\genfrac{}{}{0pt}{}{n}{k}", "<f><fPr><type val='noBar'/></fPr><num>" + r("n") + "</num><den>" + r("k") + "</den></f>");
        says("\\sqrt{x}", "<rad><radPr><degHide val='1'/></radPr><deg/><e>" + r("x") + "</e></rad>");
        says("\\sqrt[{3}]{x}", "<rad><deg>" + r("3") + "</deg><e>" + r("x") + "</e></rad>");
        says("{x}^{2}", "<sSup><e>" + r("x") + "</e><sup>" + r("2") + "</sup></sSup>");
        says("{x}_{1}", "<sSub><e>" + r("x") + "</e><sub>" + r("1") + "</sub></sSub>");
        says("{x}_{1}^{2}", "<sSubSup><e>" + r("x") + "</e><sub>" + r("1") + "</sub><sup>" + r("2") + "</sup></sSubSup>");
        says("{}_{1}^{2}{H}", "<sPre><sub>" + r("1") + "</sub><sup>" + r("2") + "</sup><e>" + r("H") + "</e></sPre>");
        says("\\int_{0}^{1}{x}", "<nary><sub>" + r("0") + "</sub><sup>" + r("1") + "</sup><e>" + r("x") + "</e></nary>");
        says("\\sum\\limits_{i=1}^{n}{i}", "<nary><naryPr><chr val='∑'/><limLoc val='undOvr'/></naryPr><sub>" + r("i=1") + "</sub><sup>" + r("n") + "</sup><e>" + r("i") + "</e></nary>");
        says("\\int{x}", "<nary><naryPr><subHide val='1'/><supHide/></naryPr><sub/><sup/><e>" + r("x") + "</e></nary>");
        says("\\left( x \\right)", "<d><e>" + r("x") + "</e></d>");
        says("\\left[ a;b \\right)", "<d><dPr><begChr val='['/><sepChr val=';'/></dPr><e>" + r("a") + "</e><e>" + r("b") + "</e></d>");
        says("\\left\\{ \\begin{array}{l}x+y=3 \\\\ x=1\\end{array} \\right.", "<d><dPr><begChr val='{'/><endChr val=''/></dPr><e><eqArr><e>" + r("x+y&amp;=3") + "</e><e>" + r("x=1") + "</e></eqArr></e></d>");
        says("\\begin{matrix}1 & 2 \\\\ 3 & 4\\end{matrix}", "<m><mr><e>" + r("1") + "</e><e>" + r("2") + "</e></mr><mr><e>" + r("3") + "</e><e>" + r("4") + "</e></mr></m>");
        says("\\sin{x}", "<func><fName>" + r("sin") + "</fName><e>" + r("x") + "</e></func>");
        says("\\operatorname{rank}{A}", "<func><fName>" + r("rank") + "</fName><e>" + r("A") + "</e></func>");
        says("\\lim_{x→0}{f}", "<func><fName><limLow><e>" + r("lim") + "</e><lim>" + r("x→0") + "</lim></limLow></fName><e>" + r("f") + "</e></func>");
        says("\\overset{t°}{→}", "<limUpp><e>" + r("→") + "</e><lim>" + r("t°") + "</lim></limUpp>");
        says("\\overrightarrow{AB}", "<acc><accPr><chr val='&#8407;'/></accPr><e>" + r("AB") + "</e></acc>");
        says("\\widehat{ABC}", "<acc><e>" + r("ABC") + "</e></acc>");
        says("\\overline{ab}", "<bar><barPr><pos val='top'/></barPr><e>" + r("ab") + "</e></bar>");
        says("\\overgroup{AB}", "<groupChr><groupChrPr><chr val='⏜'/><pos val='top'/></groupChrPr><e>" + r("AB") + "</e></groupChr>");
        says("\\boxed{x}", "<borderBox><e>" + r("x") + "</e></borderBox>");
    }

    @Test
    void textInAFormula() {
        says("x=2\\text{ nếu }y>0", r("x=2") + "<r><rPr><nor/></rPr><t> nếu </t></r>" + r("y&gt;0"));
        says("\\text{ với mọi } x", r("với mọi ") + r("x"));
        says("\\sin x+\\cos y", r("sin x+cos y"));
        says("x∈\\{1\\}", r("x∈{1}"));
        says("5\\%", r("5%"));
        says("x+y", r("𝑥+𝑦"));
    }

    /** Half a formula would be a wrong one. */
    @ParameterizedTest
    @ValueSource(strings = {"<unheardOf><e><r><t>x</t></r></e></unheardOf>", "<acc><accPr><chr val='☂'/></accPr><e><r><t>x</t></r></e></acc>", "<nary><naryPr><chr val='☂'/></naryPr><e/></nary>",
            "<r><t>x</t><picture/></r>", "<r><t> </t></r>"})
    void whatIsUnknownGivesNothing(String xml) { assertTrue(read(xml).isEmpty()); }
}
