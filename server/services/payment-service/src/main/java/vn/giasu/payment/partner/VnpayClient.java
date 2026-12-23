package vn.giasu.payment.partner;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;

/** VNPAY Sandbox (docs/mock-contract.md): the signed payment URL, the signature of its reports, and the lookup of one transaction. */
@Component
public class VnpayClient {
    private static final Logger log = LoggerFactory.getLogger(VnpayClient.class);
    /** How VNPAY writes a time, always Vietnamese. */
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("uuuuMMddHHmmss");
    // shortcut: the sandbox accepts any address; send the learner's and the server's own before using a live account.
    private static final String IP = "127.0.0.1";

    private final RestClient http;
    private final String payUrl;
    private final String tmnCode;
    private final byte[] secret;

    VnpayClient(@Value("${payment.vnpay.pay-url}") String payUrl, @Value("${payment.vnpay.api-url}") String apiUrl,
                @Value("${payment.vnpay.tmn-code}") String tmnCode, @Value("${payment.vnpay.hash-secret}") String secret) {
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory();
        requests.setReadTimeout(Duration.ofSeconds(10));
        this.http = RestClient.builder().baseUrl(apiUrl).requestFactory(requests).build();
        this.payUrl = payUrl;
        this.tmnCode = tmnCode;
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    public boolean configured() { return !tmnCode.isBlank() && secret.length > 0; }

    /** createdAt is part of what VNPAY later finds the transaction by, so query must be given the same one. */
    public String payUrl(String code, long amount, OffsetDateTime createdAt, OffsetDateTime expiresAt, String returnUrl) {
        String query = query(Map.ofEntries(Map.entry("vnp_Version", "2.1.0"), Map.entry("vnp_Command", "pay"), Map.entry("vnp_TmnCode", tmnCode),
                Map.entry("vnp_Amount", String.valueOf(amount * 100)), Map.entry("vnp_CurrCode", "VND"), Map.entry("vnp_TxnRef", code),
                Map.entry("vnp_OrderInfo", "Thanh toan hoa don " + code), Map.entry("vnp_OrderType", "other"), Map.entry("vnp_Locale", "vn"),
                Map.entry("vnp_ReturnUrl", returnUrl), Map.entry("vnp_IpAddr", IP), Map.entry("vnp_CreateDate", time(createdAt)),
                Map.entry("vnp_ExpireDate", time(expiresAt))));
        return payUrl + "?" + query + "&vnp_SecureHash=" + sign(query);
    }

    /** params: decoded, as received. The report must also be about our own merchant code. */
    public boolean verify(Map<String, String> params) {
        if (!configured() || !tmnCode.equals(params.get("vnp_TmnCode"))) return false;
        Map<String, String> signed = new TreeMap<>(params);
        signed.keySet().removeIf(k -> !k.startsWith("vnp_") || k.equals("vnp_SecureHash") || k.equals("vnp_SecureHashType"));
        return same(sign(query(signed)), params.get("vnp_SecureHash"));
    }

    /** What VNPAY knows of an invoice (querydr), empty when the learner never got as far as paying. */
    public Optional<Map<String, String>> query(String code, OffsetDateTime createdAt) {
        Map<String, String> body = new LinkedHashMap<>(); // signed in this order
        body.put("vnp_RequestId", UUID.randomUUID().toString().replace("-", ""));
        body.put("vnp_Version", "2.1.0");
        body.put("vnp_Command", "querydr");
        body.put("vnp_TmnCode", tmnCode);
        body.put("vnp_TxnRef", code);
        body.put("vnp_TransactionDate", time(createdAt));
        body.put("vnp_CreateDate", time(AppTime.now().minus(AppTime.shift()))); // real time: VNPAY does not follow the demo clock
        body.put("vnp_IpAddr", IP);
        body.put("vnp_OrderInfo", "Tra cuu hoa don " + code);
        body.put("vnp_SecureHash", sign(String.join("|", body.values())));
        Map<String, String> answer;
        try {
            answer = http.post().contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(new ParameterizedTypeReference<Map<String, String>>() {});
        } catch (RestClientException e) {
            log.warn("VNPAY lookup of {} failed: {}", code, e.getMessage());
            throw unavailable();
        }
        String result = answer == null ? null : answer.get("vnp_ResponseCode");
        if ("91".equals(result)) return Optional.empty();
        if (!"00".equals(result)) {
            log.warn("VNPAY lookup of {} answered {} {}", code, result, answer == null ? "" : answer.get("vnp_Message"));
            throw unavailable();
        }
        String data = Stream.of("ResponseId", "Command", "ResponseCode", "Message", "TmnCode", "TxnRef", "Amount", "BankCode", "PayDate", "TransactionNo",
                        "TransactionType", "TransactionStatus", "OrderInfo", "PromotionCode", "PromotionAmount")
                .map(k -> answer.get("vnp_" + k)).map(v -> v == null ? "" : v).collect(Collectors.joining("|"));
        if (!same(sign(data), answer.get("vnp_SecureHash")) || !code.equals(answer.get("vnp_TxnRef"))) {
            log.warn("VNPAY lookup of {} answered with a wrong signature or another invoice", code);
            throw unavailable();
        }
        return Optional.of(answer);
    }

    public static OffsetDateTime time(String text) { return LocalDateTime.parse(text, TIME).atZone(AppTime.VN).toOffsetDateTime(); }

    private static String time(OffsetDateTime at) { return TIME.format(at.atZoneSameInstant(AppTime.VN)); }

    /** Sorted by name and URL-encoded: both what is signed and what is sent. Empty values are not signed. */
    private static String query(Map<String, String> params) {
        return new TreeMap<>(params).entrySet().stream().filter(e -> !e.getValue().isEmpty())
                .map(e -> encode(e.getKey()) + "=" + encode(e.getValue())).collect(Collectors.joining("&"));
    }

    private static String encode(String text) { return URLEncoder.encode(text, StandardCharsets.UTF_8); }

    private String sign(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(secret, "HmacSHA512"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean same(String expected, String given) {
        return given != null && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), given.toLowerCase().getBytes(StandardCharsets.UTF_8));
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PARTNER_UNAVAILABLE", "VNPAY tạm thời không tra cứu được giao dịch, thử lại sau");
    }
}
