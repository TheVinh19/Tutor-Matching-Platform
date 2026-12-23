package vn.giasu.payment.partner;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;
import vn.giasu.common.web.ApiException;

/** SePay Sandbox (docs/mock-contract.md): the test account learners transfer to, its signed webhooks and its transaction list. */
@Component
public class SepayClient {
    private static final Logger log = LoggerFactory.getLogger(SepayClient.class);
    private static final long MAX_SKEW_SECONDS = 300;
    private static final int PAGE = 100;
    /** How SePay writes a time, always Vietnamese. */
    public static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss");

    /** What the learner transfers. content is the invoice code and must stay unchanged. */
    public record Transfer(String bank, String accountNumber, String accountName, String content, String qrUrl) {}
    /** A transaction as the API lists it: its id is a UUID, not the number the webhook carries. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Listed(String id, String transactionDate, String accountNumber, String transferType, long amountIn, String transactionContent,
                         String referenceNumber) {}
    record Page(List<Listed> data) {}

    private final RestClient http;
    private final byte[] secret;
    private final String token;
    private final String bank;
    private final String accountNumber;
    private final String accountName;

    SepayClient(@Value("${payment.sepay.api-url}") String url, @Value("${payment.sepay.api-token}") String token,
                @Value("${payment.sepay.webhook-secret}") String secret, @Value("${payment.sepay.bank}") String bank,
                @Value("${payment.sepay.account-number}") String accountNumber, @Value("${payment.sepay.account-name}") String accountName) {
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory();
        requests.setReadTimeout(Duration.ofSeconds(10));
        this.http = RestClient.builder().baseUrl(url).requestFactory(requests).defaultHeader("Authorization", "Bearer " + token).build();
        this.token = token;
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.bank = bank;
        this.accountNumber = accountNumber;
        this.accountName = accountName;
    }

    public boolean configured() { return secret.length > 0 && !bank.isBlank() && !accountNumber.isBlank(); }

    public boolean isOurAccount(String number) { return accountNumber.equals(number); }

    public Transfer transfer(String code, long amount) {
        String qr = UriComponentsBuilder.fromUriString("https://vietqr.app/img").queryParam("acc", accountNumber).queryParam("bank", bank)
                .queryParam("amount", amount).queryParam("des", code).queryParam("template", "compact").encode().toUriString();
        return new Transfer(bank, accountNumber, accountName, code, qr);
    }

    /** HMAC-SHA256 of "{timestamp}.{raw body}". The timestamp is compared with the real clock, never with the demo clock. */
    public boolean verify(String body, String signature, String timestamp) {
        if (!configured() || signature == null || timestamp == null || !timestamp.matches("\\d{1,12}")) return false;
        if (Math.abs(System.currentTimeMillis() / 1000 - Long.parseLong(timestamp)) > MAX_SKEW_SECONDS) return false;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            String expected = "sha256=" + HexFormat.of().formatHex(mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8)));
            return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), signature.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Incoming transfers that mention the invoice code; none when no API token is set. */
    public List<Listed> find(String code) {
        return token.isBlank() ? List.of() : list("/transactions?q={code}&transfer_type=in&per_page=" + PAGE, code);
    }

    /** Whether transactions can be listed: needs the API token, not only the webhook secret. */
    public boolean canList() { return !token.isBlank() && !accountNumber.isBlank(); }

    /** Every transfer into our account between two moments, both included. Times are SePay's own, Vietnamese. */
    public List<Listed> between(LocalDateTime from, LocalDateTime to) {
        List<Listed> all = new ArrayList<>();
        List<Listed> page;
        int number = 1;
        do {
            page = list("/transactions?transaction_date_from={from}&transaction_date_to={to}&transfer_type=in&transaction_date_sort=asc&per_page=" + PAGE
                    + "&page={page}", TIME.format(from), TIME.format(to), number++);
            all.addAll(page);
        } while (page.size() == PAGE);
        return all.stream().filter(t -> "in".equals(t.transferType()) && isOurAccount(t.accountNumber()) && t.amountIn() > 0).toList();
    }

    private List<Listed> list(String uri, Object... values) {
        try {
            return http.get().uri(uri, values).retrieve().body(Page.class).data();
        } catch (RestClientException e) {
            log.warn("SePay lookup failed: {}", e.getMessage());
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PARTNER_UNAVAILABLE", "SePay tạm thời không phản hồi, thử lại sau");
        }
    }
}
