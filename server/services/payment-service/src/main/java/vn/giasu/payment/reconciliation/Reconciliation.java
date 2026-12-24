package vn.giasu.payment.reconciliation;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.time.DemoJob;
import vn.giasu.common.web.ApiException;
import vn.giasu.payment.charges.Receipts;
import vn.giasu.payment.charges.SepayPayments;
import vn.giasu.payment.charges.VnpayPayments;
import vn.giasu.payment.ledger.Balances;
import vn.giasu.payment.ledger.Ledger;
import vn.giasu.payment.partner.PartnerClient;
import vn.giasu.payment.partner.PartnerClient.Line;
import vn.giasu.payment.partner.SepayClient;
import vn.giasu.payment.partner.VnpayClient;
import vn.giasu.payment.payouts.Payouts;
import vn.giasu.payment.refunds.Refunds;
import vn.giasu.payment.settlement.Settlement;

/**
 * Every day after 01:00 (Vietnam) the day before is compared with the partner's statement, SePay's list and VNPAY's lookup, and the ledger with the
 * records. A report that merely got lost is taken in the same way as its webhook; whatever still differs stays open for an admin.
 * Days missed while the service was down, or jumped over by the demo clock, are compared together at the next run.
 */
@Component
public class Reconciliation implements DemoJob {
    private static final Logger log = LoggerFactory.getLogger(Reconciliation.class);
    private static final LocalTime START = LocalTime.of(1, 0);
    private static final long QUIET_NANOS = Duration.ofMinutes(1).toNanos();

    enum Source { PARTNER, SEPAY, VNPAY, LEDGER }
    enum Kind { MISSING_HERE, MISSING_THERE, AMOUNT, STATUS, BALANCE }
    /** ours and theirs in đồng; empty when that side has nothing. */
    record Issue(LocalDate day, Kind kind, String ref, Long ours, Long theirs, String detail) {}
    /** checked: transactions looked at per day. */
    private record Found(List<Issue> issues, Map<LocalDate, Integer> checked) {
        Found() { this(new ArrayList<>(), new HashMap<>()); }
        void saw(LocalDate day) { checked.merge(day, 1, Integer::sum); }
    }
    /** One of our transactions: the id the other side knows it by. */
    private record Ours(String id, UUID chargeId, long amount, OffsetDateTime at, String status, String reference) {}
    private record Open(String kind, String ref) {}

    private final JdbcClient jdbc;
    private final PartnerClient partner;
    private final SepayClient sepay;
    private final SepayPayments sepayPayments;
    private final VnpayClient vnpay;
    private final VnpayPayments vnpayPayments;
    private final Receipts receipts;
    private final Refunds refunds;
    private final Payouts payouts;
    private final Settlement settlement;
    private final TransactionTemplate tx;
    private final TransactionTemplate snapshot;
    /** The last day a run had nothing left to do for; asks the database again after a restart. */
    private volatile LocalDate done;
    private volatile long failedAt = System.nanoTime() - QUIET_NANOS;

    Reconciliation(JdbcClient jdbc, PartnerClient partner, SepayClient sepay, SepayPayments sepayPayments, VnpayClient vnpay,
                   VnpayPayments vnpayPayments, Receipts receipts, Refunds refunds, Payouts payouts, Settlement settlement, PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.partner = partner;
        this.sepay = sepay;
        this.sepayPayments = sepayPayments;
        this.vnpay = vnpay;
        this.vnpayPayments = vnpayPayments;
        this.receipts = receipts;
        this.refunds = refunds;
        this.payouts = payouts;
        this.settlement = settlement;
        this.tx = new TransactionTemplate(transactions);
        this.snapshot = new TransactionTemplate(transactions);
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        snapshot.setReadOnly(true);
    }

    @Scheduled(fixedDelayString = "${payment.jobs.delay:1000}")
    void tick() { if (System.nanoTime() - failedAt >= QUIET_NANOS) catchUp(); }

    /** Nothing at each step of a jump: a day compared late gives the same answer. */
    @Override
    public void runDue() {}

    @Override
    public void afterJump() { catchUp(); }

    @Override
    public void reset() { done = null; }

    /** Every finished day not compared yet, per source. */
    public synchronized void catchUp() {
        LocalDate last = AppTime.now().atZoneSameInstant(AppTime.VN).toLocalTime().isBefore(START) ? AppTime.today().minusDays(2) : AppTime.today().minusDays(1);
        if (last.equals(done)) return;
        // From the first invoice, not the first receipt: money always follows an invoice, and the first receipt may be the one that got lost.
        Optional<LocalDate> start = jdbc.sql("SELECT min(created_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date FROM charges").query(LocalDate.class).optional();
        if (start.isEmpty()) return; // nobody could have paid yet
        boolean ok = true;
        for (Source s : Source.values()) {
            LocalDate first = jdbc.sql("SELECT coalesce(min(day) FILTER (WHERE status = 'FAILED'), max(day) + 1) FROM reconciliations WHERE source = ?").param(s.name())
                    .query(LocalDate.class).optional().orElse(start.get());
            if (!first.isAfter(last)) ok &= run(s, first, last);
        }
        if (ok) done = last;
    }

    /** One day again, on an admin's request. */
    synchronized void again(LocalDate day) {
        for (Source s : Source.values()) if (!run(s, day, day)) done = null; // tried again by itself
    }

    private boolean run(Source s, LocalDate first, LocalDate last) {
        try {
            if (s == Source.SEPAY && !sepay.canList() || s == Source.VNPAY && !vnpay.configured()) {
                for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) save(d, s, "SKIPPED", 0);
                return true;
            }
            Found found = switch (s) {
                case PARTNER -> partner(first, last);
                case SEPAY -> sepay(first, last);
                case VNPAY -> vnpay(first, last);
                case LEDGER -> ledger(last);
            };
            tx.executeWithoutResult(t -> store(s, first, last, found));
            return true;
        } catch (ApiException | RestClientException e) {
            failedAt = System.nanoTime();
            log.warn("Reconciliation with {} for {}..{} postponed: {}", s, first, last, e.getMessage());
            for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) save(d, s, "FAILED", 0);
            return false;
        }
    }

    // ---- the partner: payments on its page, refunds, payouts

    private Found partner(LocalDate first, LocalDate last) {
        // shortcut: PayPal payouts and refunds are left out, their result already comes from asking PayPal; compare its reports here if amounts can be edited there.
        // One day more on both sides: an order is dated by us when it is sent and by them when it arrives.
        List<Line> theirs = partner.statement(start(first.minusDays(1)), start(last.plusDays(2)));
        for (Line l : theirs) {
            switch (l.type()) {
                case "PAYMENT" -> {
                    UUID charge = UUID.fromString(l.order());
                    if (receipt("PARTNER_MOCK", l.id()).isEmpty() && invoiceOf(charge)) receipts.onPartnerReport(partner.query(charge), "reconciliation");
                }
                case "REFUND" -> refunds.answered(UUID.fromString(l.id()), l.status());
                default -> payouts.answered(UUID.fromString(l.id()), l.status(), l.order());
            }
        }
        Found found = new Found();
        for (Line l : theirs) {
            LocalDate day = day(l.at());
            if (day.isBefore(first) || day.isAfter(last)) continue;
            found.saw(day);
            Optional<Ours> ours = "PAYMENT".equals(l.type()) ? receipt("PARTNER_MOCK", l.id()) : order(l.type(), UUID.fromString(l.id()));
            String what = l.type() + " " + l.order();
            if (ours.isEmpty()) found.issues().add(new Issue(day, Kind.MISSING_HERE, l.id(), null, l.amount(), what));
            else if (ours.get().amount() != l.amount()) found.issues().add(new Issue(day, Kind.AMOUNT, l.id(), ours.get().amount(), l.amount(), what));
            else if (!"PAYMENT".equals(l.type()) && !ours.get().status().equals("OK".equals(l.status()) ? "DONE" : "FAILED")) {
                found.issues().add(new Issue(day, Kind.STATUS, l.id(), l.amount(), l.amount(), what + ": " + ours.get().status() + " / " + l.status()));
            }
        }
        Set<String> known = theirs.stream().map(Line::id).collect(Collectors.toCollection(HashSet::new));
        for (Ours o : between("SELECT provider_txn AS id, charge_id, amount, paid_at AS at, status, reference FROM receipts WHERE provider = 'PARTNER_MOCK' AND",
                "paid_at", first, last)) {
            if (!known.contains(o.id()) && (o.chargeId() == null || !o.id().equals(partner.query(o.chargeId()).providerRef()))) found.issues().add(missing(o, "PAYMENT"));
        }
        for (String[] t : new String[][] {{"(SELECT * FROM refunds WHERE bank_code IS DISTINCT FROM 'PAYPAL') f", "REFUND"}, {"(SELECT * FROM payouts WHERE bank_code <> 'PAYPAL') p", "PAYOUT"}}) {
            for (Ours o : between("SELECT id::text, NULL::uuid AS charge_id, amount, sent_at AS at, status, '' AS reference FROM " + t[0]
                    + " WHERE status IN ('DONE', 'FAILED') AND", "sent_at", first, last)) {
                // Asked by its id before it counts as missing: their date may be another one, say after a demo clock jump.
                if (!known.contains(o.id()) && "NOT_FOUND".equals(partner.lookup(UUID.fromString(o.id())))) found.issues().add(missing(o, t[1]));
            }
        }
        return found;
    }

    // ---- SePay: money in

    private Found sepay(LocalDate first, LocalDate last) {
        List<SepayClient.Listed> theirs = sepay.between(first.atStartOfDay(), last.plusDays(1).atStartOfDay().minusSeconds(1));
        theirs.stream().filter(t -> match(t).isEmpty()).forEach(sepayPayments::record);
        Found found = new Found();
        Set<String> known = new HashSet<>();
        for (SepayClient.Listed t : theirs) {
            LocalDate day = day(SepayPayments.time(t.transactionDate()));
            found.saw(day);
            Optional<Ours> ours = match(t);
            ours.ifPresent(o -> known.add(o.id()));
            if (ours.isEmpty()) found.issues().add(new Issue(day, Kind.MISSING_HERE, t.id(), null, t.amountIn(), Objects.toString(t.transactionContent(), "")));
            else if (ours.get().amount() != t.amountIn()) found.issues().add(new Issue(day, Kind.AMOUNT, t.id(), ours.get().amount(), t.amountIn(), ours.get().id()));
        }
        for (Ours o : between("SELECT provider_txn AS id, charge_id, amount, paid_at AS at, status, reference FROM receipts WHERE provider = 'SEPAY_SANDBOX' AND",
                "paid_at", first, last)) {
            if (!known.contains(o.id())) found.issues().add(missing(o, "PAYMENT"));
        }
        return found;
    }

    /** Our receipt of a listed transaction. The webhook gives it another id, so then the bank's reference, the second and the amount decide. */
    private Optional<Ours> match(SepayClient.Listed t) {
        Optional<Ours> same = receipt("SEPAY_SANDBOX", t.id());
        return same.isPresent() ? same : jdbc.sql("""
                SELECT provider_txn AS id, charge_id, amount, paid_at AS at, status, reference FROM receipts
                WHERE provider = 'SEPAY_SANDBOX' AND reference = ? AND paid_at = ? AND amount = ? ORDER BY provider_txn LIMIT 1""")
                .params(Objects.toString(t.referenceNumber(), ""), SepayPayments.time(t.transactionDate()), t.amountIn()).query(Ours.class).optional();
    }

    // ---- VNPAY: money in

    /** VNPAY has no list, so every invoice made on these days is looked up, unpaid ones too: that is how a lost IPN is found. */
    private Found vnpay(LocalDate first, LocalDate last) {
        Found found = new Found();
        for (Ours invoice : between("SELECT code AS id, id AS charge_id, amount, created_at AS at, status, '' AS reference FROM charges WHERE provider = 'VNPAY_SANDBOX' AND",
                "created_at", first, last)) {
            Optional<VnpayPayments.Paid> theirs = vnpayPayments.recover(invoice.chargeId());
            theirs.ifPresent(p -> {
                found.saw(day(invoice.at()));
                Optional<Ours> ours = receipt("VNPAY_SANDBOX", p.transactionNo());
                if (ours.isEmpty()) found.issues().add(new Issue(day(invoice.at()), Kind.MISSING_HERE, p.transactionNo(), null, p.amount(), invoice.id()));
                else if (ours.get().amount() != p.amount()) {
                    found.issues().add(new Issue(day(invoice.at()), Kind.AMOUNT, p.transactionNo(), ours.get().amount(), p.amount(), invoice.id()));
                }
            });
            jdbc.sql("SELECT provider_txn AS id, charge_id, amount, paid_at AS at, status, reference FROM receipts WHERE charge_id = ?").param(invoice.chargeId())
                    .query(Ours.class).list().stream().filter(o -> theirs.filter(p -> p.transactionNo().equals(o.id())).isEmpty())
                    .forEach(o -> found.issues().add(new Issue(day(invoice.at()), Kind.MISSING_THERE, o.id(), o.amount(), null, "PAYMENT " + invoice.id())));
        }
        return found;
    }

    // ---- our own book

    /** The sessions behind open money are asked for once a day too, in case an event of booking never came. */
    private Found ledger(LocalDate day) {
        settlement.pullOpen();
        Found found = new Found();
        List<Balances.Difference> differences = snapshot.execute(t -> Balances.differences(jdbc));
        differences.forEach(d -> found.issues().add(new Issue(day, Kind.BALANCE, d.state(), d.ledger(), d.records(), "")));
        found.checked().put(day, Ledger.State.values().length);
        return found;
    }

    // ---- storing

    /** Issues of these days that were not found again are over; the ledger is always compared as a whole. */
    private void store(Source s, LocalDate first, LocalDate last, Found found) {
        Map<Open, Issue> now = found.issues().stream().collect(Collectors.toMap(i -> new Open(i.kind().name(), i.ref()), Function.identity(), (a, b) -> a));
        jdbc.sql("SELECT kind, ref FROM reconciliation_issues WHERE source = :s AND resolved_at IS NULL AND (:s = 'LEDGER' OR day BETWEEN :first AND :last)")
                .param("s", s.name()).param("first", first).param("last", last).query(Open.class).list().stream().filter(o -> !now.containsKey(o))
                .forEach(o -> jdbc.sql("UPDATE reconciliation_issues SET resolved_at = app_now() WHERE source = ? AND kind = ? AND ref = ? AND resolved_at IS NULL")
                        .params(s.name(), o.kind(), o.ref()).update());
        now.values().forEach(i -> {
            log.warn("Reconciliation {} {}: {} {} ours={} theirs={} {}", s, i.day(), i.kind(), i.ref(), i.ours(), i.theirs(), i.detail());
            jdbc.sql("""
                    INSERT INTO reconciliation_issues (day, source, kind, ref, ours, theirs, detail) VALUES (?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (source, kind, ref) WHERE resolved_at IS NULL DO UPDATE SET ours = excluded.ours, theirs = excluded.theirs, detail = excluded.detail""")
                    .params(i.day(), s.name(), i.kind().name(), i.ref(), i.ours(), i.theirs(), i.detail()).update();
        });
        Set<LocalDate> bad = now.values().stream().map(Issue::day).collect(Collectors.toSet());
        for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) save(d, s, bad.contains(d) ? "MISMATCH" : "OK", found.checked().getOrDefault(d, 0));
    }

    private void save(LocalDate day, Source s, String status, int checked) {
        jdbc.sql("""
                INSERT INTO reconciliations (day, source, status, checked) VALUES (?, ?, ?, ?)
                ON CONFLICT (day, source) DO UPDATE SET status = excluded.status, checked = excluded.checked, ran_at = app_now()""")
                .params(day, s.name(), status, checked).update();
    }

    private static Issue missing(Ours o, String what) {
        return new Issue(day(o.at()), Kind.MISSING_THERE, o.id(), o.amount(), null, what + (o.chargeId() == null ? "" : " " + o.chargeId()));
    }

    private Optional<Ours> receipt(String provider, String txn) {
        return jdbc.sql("SELECT provider_txn AS id, charge_id, amount, paid_at AS at, status, reference FROM receipts WHERE provider = ? AND provider_txn = ?")
                .params(provider, txn).query(Ours.class).optional();
    }

    private Optional<Ours> order(String type, UUID id) {
        return jdbc.sql("SELECT id::text, NULL::uuid AS charge_id, amount, created_at AS at, status, '' AS reference FROM " + ("REFUND".equals(type) ? "refunds" : "payouts")
                + " WHERE id = ?").param(id).query(Ours.class).optional();
    }

    private boolean invoiceOf(UUID charge) { return jdbc.sql("SELECT EXISTS (SELECT 1 FROM charges WHERE id = ?)").param(charge).query(Boolean.class).single(); }

    private List<Ours> between(String select, String column, LocalDate first, LocalDate last) {
        return jdbc.sql(select + " " + column + " >= ? AND " + column + " < ?").params(start(first), start(last.plusDays(1))).query(Ours.class).list();
    }

    private static OffsetDateTime start(LocalDate day) { return day.atStartOfDay(AppTime.VN).toOffsetDateTime(); }
    private static LocalDate day(OffsetDateTime at) { return at.atZoneSameInstant(AppTime.VN).toLocalDate(); }
}
