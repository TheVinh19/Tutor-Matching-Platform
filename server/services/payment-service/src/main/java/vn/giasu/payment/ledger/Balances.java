package vn.giasu.payment.ledger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import vn.giasu.payment.refunds.Refunds;

/**
 * Whether every đồng is in exactly one place: the balance of each state in the ledger against the records of it. EXTERNAL is the sum of
 * all others with the opposite sign, so its line is the equation of the spec (mục 4.3): received + recovered − refunded − paid out =
 * still held + fee + waiting − receivable − loss.
 */
public final class Balances {
    private Balances() {}

    public record Difference(String state, long records, long ledger) {}

    private static final String STUCK = """
            SELECT sum(amount) FROM session_funds s WHERE status = 'REVIEW' OR returned_at IS NOT NULL AND 'FAILED' =
                (SELECT f.status FROM refunds f WHERE f.receipt_id = s.receipt_id AND f.session_id = s.session_id AND NOT f.partial ORDER BY created_at DESC, sent_at DESC LIMIT 1)""";
    private static final String STUCK_PARTS = "SELECT sum(amount) FROM (" + Refunds.STUCK_PARTS + ") p";
    private static final String SETTLED = "SELECT sum(recovered) FROM recoveries WHERE direction = 'TO_TUTOR'";
    /** The amount of each state as the records have it: the sum of the first list minus the sum of the second. */
    private static final Map<String, List<List<String>>> RECORDS = Map.ofEntries(
            Map.entry("EXTERNAL", List.of(List.of(), List.of("SELECT sum(amount) FROM receipts", "SELECT sum(recovered) FROM recoveries WHERE direction = 'FROM_TUTOR'"))),
            Map.entry("HELD", List.of(List.of(funds("HELD")), List.of())),
            Map.entry("LOCKED", List.of(List.of(funds("LOCKED")), List.of())),
            Map.entry("ELIGIBLE", List.of(List.of(funds("ELIGIBLE")), List.of())),
            Map.entry("PAYING", List.of(List.of(funds("PAYING")), List.of())),
            Map.entry("REFUNDING", List.of(List.of("SELECT sum(amount) FROM refunds WHERE status IN ('PENDING', 'SENT')"), List.of())),
            Map.entry("REFUNDED", List.of(List.of("SELECT sum(amount) FROM refunds WHERE status = 'DONE'"), List.of())),
            Map.entry("REVIEW", List.of(List.of("SELECT sum(amount) FROM receipts WHERE status = 'REVIEW'", STUCK, STUCK_PARTS), List.of())),
            Map.entry("PAID_OUT", List.of(List.of("SELECT sum(amount) FROM payouts WHERE status = 'DONE'", SETTLED), List.of())),
            Map.entry("FEE", List.of(List.of("""
                    SELECT sum(amount - (amount * (100 - fee_percent) + 50) / 100) FROM session_funds WHERE status = 'PAID_OUT' AND returned_at IS NULL"""),
                    List.of())),
            Map.entry("RECEIVABLE", List.of(List.of(), List.of(
                    "SELECT sum(amount - recovered) FROM recoveries WHERE direction = 'FROM_TUTOR' AND status = 'DUE'"))),
            Map.entry("LOSS", List.of(List.of(), List.of(
                    "SELECT sum(amount - recovered) FROM recoveries WHERE direction = 'FROM_TUTOR' AND status = 'HARD_TO_RECOVER'", SETTLED))));

    private static String funds(String status) { return "SELECT sum(amount) FROM session_funds WHERE status = '" + status + "'"; }

    /** States whose two sides differ; read in one snapshot or the answer is about two moments. */
    public static List<Difference> differences(JdbcClient jdbc) {
        List<Difference> found = new ArrayList<>();
        for (Ledger.State s : Ledger.State.values()) {
            List<List<String>> sql = RECORDS.get(s.name());
            long records = sql.get(0).stream().mapToLong(q -> sum(jdbc, q)).sum() - sql.get(1).stream().mapToLong(q -> sum(jdbc, q)).sum();
            long ledger = balance(jdbc, s);
            if (records != ledger) found.add(new Difference(s.name(), records, ledger));
        }
        return found;
    }

    public static long balance(JdbcClient jdbc, Ledger.State state) {
        return jdbc.sql("SELECT coalesce(sum(CASE WHEN to_state = :s THEN amount ELSE -amount END), 0) FROM ledger_entries WHERE :s IN (from_state, to_state)")
                .param("s", state.name()).query(Long.class).single();
    }

    private static long sum(JdbcClient jdbc, String sql) { return jdbc.sql("SELECT coalesce((" + sql + "), 0)").query(Long.class).single(); }
}
