package vn.giasu.assessment.questions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RichTextTest {
    static final UUID A = UUID.randomUUID(), B = UUID.randomUUID();

    @Test
    void everyPictureIsFoundOnce() {
        assertEquals(List.of(A, B), RichText.files("Xem ![hình](file:" + A + ") và ![](file:" + B + "), lại ![hình](file:" + A + ")"));
        assertEquals(List.of(), RichText.files("![x](https://example.com/a.png) (file:khong-phai)"));
        assertTrue(RichText.pictureWithoutText("a ![ ](file:" + B + ")"));
        assertFalse(RichText.pictureWithoutText("![tam giác](file:" + B + ") \\![](file:" + B + ")"));
    }

    @Test
    void aBrokenFormulaIsToldWithItsPlace() {
        assertNull(RichText.problem("**Cho** $x^2$\n- một $\\frac{1}{2}$\n| a | b |\n|---|---|\n| $|x|$ | 2 \\| 3 |"));
        assertNull(RichText.problem("Công thức $x +\ny$ hai dòng"));
        assertEquals("bảng, hàng 2, cột 2: thiếu dấu $", RichText.problem("Bảng sau:\n| x | y |\n|---|---|\n| 1 | $x^2 |"));
        assertEquals("bảng, hàng 1, cột 1: ngoặc nhọn không khớp", RichText.problem("| $\\frac{1$ | 2 |"));
        assertEquals("dòng 2: thiếu dấu $", RichText.problem("a\n- $x"));
        assertEquals("thiếu dấu $", RichText.problem("a $x\n- b"));
    }

    @Test
    void aChartNeedsNumbers() {
        assertNull(RichText.problem("```chart bar\nLớp 6 | 12\nLớp 7 | 3,5\n```\nsau đó"));
        assertEquals("biểu đồ, dòng 2: cần viết nhãn | số", RichText.problem("```chart pie\nA | 12\nB | nhiều\n```"));
        assertEquals("biểu đồ tròn, dòng 1: cần số không âm", RichText.problem("```chart pie\nA | -1\n```"));
        assertEquals("biểu đồ tròn cần ít nhất một số lớn hơn 0", RichText.problem("```chart pie\nA | 0\n```"));
        assertEquals("biểu đồ chưa có số liệu", RichText.problem("```chart line\n```"));
        assertEquals("biểu đồ thiếu dòng ``` ở cuối", RichText.problem("```chart line\nA | 1"));
    }

    @Test
    void aBarInsideAFormulaDoesNotEndACell() {
        assertEquals(List.of("$|x|$", "2 \\| 3", ""), RichText.cells("| $|x|$ | 2 \\| 3 | |"));
        assertEquals(List.of("giá $5", "b"), RichText.cells("| giá $5 | b |"));
    }
}
