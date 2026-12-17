package vn.giasu.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import vn.giasu.payment.ledger.Balances;
import vn.giasu.payment.ledger.Ledger;

/** After every test: every đồng received is in exactly one place, in the ledger and in the records (spec 2026-12-10, mục 4.3). */
final class Books {
    private Books() {}

    static void check(JdbcClient jdbc) { assertEquals(List.of(), Balances.differences(jdbc)); }

    static long balance(JdbcClient jdbc, String state) { return Balances.balance(jdbc, Ledger.State.valueOf(state)); }
}
