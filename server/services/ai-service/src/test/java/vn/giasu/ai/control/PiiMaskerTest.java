package vn.giasu.ai.control;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PiiMaskerTest {
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            a@b.com, 0912345678                           | [EMAIL], [PHONE]
            Liên hệ phu.huynh+be@truong.edu.vn nhé        | Liên hệ [EMAIL] nhé
            SĐT: 0912 345 678                             | SĐT: [PHONE]
            SĐT: 0912.345.678 hoặc 0987-654-321           | SĐT: [PHONE] hoặc [PHONE]
            SĐT: 0912 - 345 - 678                         | SĐT: [PHONE]
            Gọi +84912345678                              | Gọi [PHONE]
            Gọi +84 912 345 678 sau giờ học               | Gọi [PHONE] sau giờ học
            Số 84912345678                                | Số [PHONE]
            Bàn: 02438123456                              | Bàn: [PHONE]
            CCCD 001203004567                             | CCCD [ID]
            CCCD:079099001234, email AN@GMAIL.COM         | CCCD:[ID], email [EMAIL]
            0912345678@gmail.com                          | [EMAIL]
            Gọi 0901234567 12 buổi                        | Gọi [PHONE] 12 buổi
            """)
    void hidesPersonalDetails(String text, String kept) { assertEquals(kept, PiiMasker.mask(text)); }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Điểm đầu kỳ 78/100, Đại số 82%
            Học phí 2.000.000 đồng, cả kỳ 100.000.000 đồng
            Ca 120 phút lúc 08:00 ngày 07/12/2026
            Số 1234567890123 có 13 chữ số
            Email chưa đủ: an@localhost
            """)
    void keepsOrdinaryText(String text) { assertEquals(text, PiiMasker.mask(text)); }

    /** Numbers in a question are part of the exercise; only what cannot be one is hidden. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Tính 001203004567 + 1                      | Tính 001203004567 + 1
            Phân tích số 0912345678 ra thừa số nguyên tố | Phân tích số 0912345678 ra thừa số nguyên tố
            $84912345678 : 2$ bằng bao nhiêu?          | $84912345678 : 2$ bằng bao nhiêu?
            Gửi về an@gmail.com hoặc +84 912 345 678   | Gửi về [EMAIL] hoặc [PHONE]
            """)
    void questionsKeepTheirNumbers(String text, String kept) { assertEquals(kept, PiiMasker.maskQuestion(text)); }

    @Test
    void nullStaysNull() { assertNull(PiiMasker.mask(null)); }
}
