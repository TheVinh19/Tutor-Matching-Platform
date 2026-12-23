package vn.giasu.payment.charges;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.partner.SepayClient;

/** Turns SePay's transactions, from its webhook or its API, into receipts of the invoice named in the transfer content. */
@Service
public class SepayPayments {
    private static final Logger log = LoggerFactory.getLogger(SepayPayments.class);
    private static final Pattern CODE = Pattern.compile("LUMI[0-9A-F]{10}");

    record Report(Long id, String transactionDate, String accountNumber, String code, String content, String transferType, Long transferAmount,
                  String referenceCode) {}

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final SepayClient sepay;
    private final Receipts receipts;

    SepayPayments(JdbcClient jdbc, JsonMapper json, SepayClient sepay, Receipts receipts) {
        this.jdbc = jdbc;
        this.json = json;
        this.sepay = sepay;
        this.receipts = receipts;
    }

    /** body: already verified. Money out and other accounts of the same company are none of our business. */
    void onWebhook(String body) {
        Report r;
        OffsetDateTime paidAt;
        try {
            r = json.readValue(body, Report.class);
            paidAt = time(r.transactionDate());
        } catch (JacksonException | DateTimeException | NullPointerException e) {
            throw invalid();
        }
        if (r.id() == null || r.transferAmount() == null || r.transferAmount() <= 0) throw invalid();
        if (!"in".equals(r.transferType())) return;
        if (!sepay.isOurAccount(r.accountNumber())) {
            log.warn("SePay transaction {} is for another account, ignored", r.id());
            return;
        }
        String content = r.content() == null ? "" : r.content();
        receipts.record(new Receipts.Incoming(Charges.SEPAY_SANDBOX, r.id().toString(), invoice(r.code() + " " + content), r.transferAmount(), paidAt,
                content, r.referenceCode() == null ? "" : r.referenceCode(), body));
    }

    /**
     * "Kiểm tra trạng thái" when the webhook got lost. A transfer without a bank reference is left to the webhook: nothing else would
     * tell later that both reports are about the same money.
     */
    void recover(Charges.Charge c) {
        for (SepayClient.Listed t : sepay.find(c.code())) {
            if (!"in".equals(t.transferType()) || !sepay.isOurAccount(t.accountNumber()) || t.amountIn() <= 0
                    || !c.id().equals(invoice(t.transactionContent()))) continue;
            record(t);
        }
    }

    /** A transaction found in SePay's list instead of its webhook. One without a bank reference is left alone, see recover. */
    public void record(SepayClient.Listed t) {
        if (t.referenceNumber() == null || t.referenceNumber().isBlank()) return;
        receipts.record(new Receipts.Incoming(Charges.SEPAY_SANDBOX, t.id(), invoice(t.transactionContent()), t.amountIn(), time(t.transactionDate()),
                t.transactionContent(), t.referenceNumber(), json.writeValueAsString(t)));
    }

    /** The invoice whose code is in the text; null when there is none or more than one, so that nobody's money is guessed. */
    private UUID invoice(String text) {
        List<String> codes = CODE.matcher(text.toUpperCase(Locale.ROOT)).results().map(MatchResult::group).distinct().toList();
        if (codes.size() != 1) return null;
        return jdbc.sql("SELECT id FROM charges WHERE code = ?").param(codes.get(0)).query(UUID.class).optional().orElse(null);
    }

    public static OffsetDateTime time(String text) { return LocalDateTime.parse(text, SepayClient.TIME).atZone(AppTime.VN).toOffsetDateTime(); }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_WEBHOOK", "Nội dung webhook không hợp lệ");
    }
}
