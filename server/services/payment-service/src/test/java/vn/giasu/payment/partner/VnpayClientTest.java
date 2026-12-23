package vn.giasu.payment.partner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The expected signatures were computed apart from this code, with Python's hmac and urlencode. */
class VnpayClientTest {
    private final VnpayClient vnpay = new VnpayClient("https://pay", "https://api", "TESTCODE", "vnpay-secret");

    @Test
    void paymentUrlIsSortedEncodedAndSigned() {
        assertEquals("https://pay?vnp_Amount=40000000&vnp_Command=pay&vnp_CreateDate=20300220080000&vnp_CurrCode=VND&vnp_ExpireDate=20300220081000"
                        + "&vnp_IpAddr=127.0.0.1&vnp_Locale=vn&vnp_OrderInfo=Thanh+toan+hoa+don+LUMI0123456789&vnp_OrderType=other"
                        + "&vnp_ReturnUrl=http%3A%2F%2Flocalhost%3A3000%2Flearner%2Fplans%2F1%2Fpayment&vnp_TmnCode=TESTCODE&vnp_TxnRef=LUMI0123456789&vnp_Version=2.1.0"
                        + "&vnp_SecureHash=ce43e17bb593d0f7a26682be4db5faa2a973d0c8f931a001cc4e431afa1bfd34d39744e6fbd64ca3bfb008accd9668c072c1d86c0d6eb93936a2b9030585fe21",
                vnpay.payUrl("LUMI0123456789", 400000, OffsetDateTime.parse("2030-02-20T01:00:00Z"), OffsetDateTime.parse("2030-02-20T01:10:00Z"),
                        "http://localhost:3000/learner/plans/1/payment"));
    }

    @Test
    void reportIsAcceptedOnlyUnchangedAndForOurMerchant() {
        Map<String, String> report = new HashMap<>(Map.of("vnp_Amount", "40000000", "vnp_BankCode", "NCB", "vnp_BankTranNo", "VNP14226112", "vnp_CardType", "ATM",
                "vnp_OrderInfo", "Thanh toan hoa don LUMI0123456789", "vnp_PayDate", "20300220080500", "vnp_ResponseCode", "00", "vnp_TmnCode", "TESTCODE",
                "vnp_TransactionNo", "14226112", "vnp_TransactionStatus", "00"));
        report.put("vnp_TxnRef", "LUMI0123456789");
        assertFalse(vnpay.verify(report));
        report.put("vnp_SecureHash", "e98b0cb547f13eac80542e50950c1de03d405121a7c9deb4dda27e84160f5f7b74044cf317bd9c7228b9c554fe94e2d8385e8f5c3dea13b1d75b33dae3f97241");
        assertTrue(vnpay.verify(report));
        report.put("vnp_Amount", "10000000");
        assertFalse(vnpay.verify(report));
        report.put("vnp_Amount", "40000000");
        assertFalse(new VnpayClient("https://pay", "https://api", "OTHER123", "vnpay-secret").verify(report));
        assertFalse(new VnpayClient("https://pay", "https://api", "", "").verify(report));
    }
}
