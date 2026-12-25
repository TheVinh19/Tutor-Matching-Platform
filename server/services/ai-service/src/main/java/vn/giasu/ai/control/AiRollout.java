package vn.giasu.ai.control;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import vn.giasu.ai.control.AiSettings.Config;
import vn.giasu.common.web.ApiException;

/**
 * Who reaches the real provider and under which conditions. The conditions are data an admin keeps (ai_provider_rules), because terms change;
 * the code knows no provider and no environment from another.
 */
@Component
class AiRollout {
    /** TEST_ACCOUNTS: the accounts an admin has named, all others get the mock provider. EVERYONE: whoever has agreed to the terms. */
    enum Scope { TEST_ACCOUNTS, EVERYONE }
    /** What a provider's terms say about users under 18. */
    enum MinorsRule { NOT_ALLOWED, GUARDIAN_CONSENT, SAFEGUARDS, NONE }
    /** Why a provider cannot be opened to everyone. */
    enum Missing {
        RULES_NOT_CONFIRMED("chưa xác nhận đã đáp ứng điều khoản của provider"),
        MINORS_NOT_ALLOWED("provider không cho người dưới 18 tuổi dùng, trong khi hệ thống có người dưới 18 tuổi");

        final String text;

        Missing(String text) { this.text = text; }
    }

    record ProviderRule(AiProvider provider, MinorsRule minorsRule, String termsUrl, LocalDate reviewedOn, String note, UUID confirmedBy,
                        OffsetDateTime confirmedAt) {}
    record TestAccount(UUID accountId, UUID addedBy, OffsetDateTime addedAt) {}

    private static final String RULES = "SELECT provider, minors_rule, terms_url, reviewed_on, note, confirmed_by, confirmed_at FROM ai_provider_rules";

    private final AiSettings settings;
    private final AiCosts costs;
    private final AiConsents consents;
    private final JdbcClient jdbc;

    AiRollout(AiSettings settings, AiCosts costs, AiConsents consents, JdbcClient jdbc) {
        this.settings = settings;
        this.costs = costs;
        this.consents = consents;
        this.jdbc = jdbc;
    }

    /** The settings a call of this account goes out with: the admin's, or the mock provider's. 403 AI_CONSENT_REQUIRED before the person has agreed. */
    Config pick(Config c, UUID account) {
        if (c.simulated() || isTestAccount(account)) return c;
        if (c.rollout() == Scope.TEST_ACCOUNTS) return c.with(AiProvider.MOCK, null, null, c.maxTokens());
        if (consents.find(account).isPresent()) return c;
        throw new ApiException(HttpStatus.FORBIDDEN, "AI_CONSENT_REQUIRED", "Bạn cần đọc và đồng ý điều khoản AI trước khi dùng chức năng này.");
    }

    /** The same for work on this person's results by somebody else, who cannot agree for them. */
    Config about(Config c, UUID person) {
        try {
            return pick(c, person);
        } catch (ApiException e) {
            throw new ApiException(HttpStatus.FORBIDDEN, "LEARNER_CONSENT_REQUIRED", "Người học chưa đồng ý điều khoản AI nên AI không đọc được kết quả này. Bạn vẫn tự viết được.");
        }
    }

    boolean needsConsent(Config c, UUID account) {
        return !c.simulated() && c.rollout() == Scope.EVERYONE && !isTestAccount(account) && consents.find(account).isEmpty();
    }

    /** 409 AI_KEY_MISSING, PRICE_MISSING or PROVIDER_NOT_ALLOWED leave everything as it was. Turning AI off is always possible. */
    @Transactional
    Config save(Config next, UUID by) {
        settings.lock();
        if (next.enabled()) requireAllowed(next);
        return settings.update(next, by);
    }

    List<ProviderRule> rules() { return jdbc.sql(RULES + " ORDER BY provider").query(ProviderRule.class).list(); }

    /** Every save is a new confirmation, or none. Terms that a provider now open to everyone rests on cannot be taken away. */
    @Transactional
    ProviderRule save(ProviderRule r) {
        Config now = settings.lock();
        jdbc.sql("UPDATE ai_provider_rules SET minors_rule = ?, terms_url = ?, reviewed_on = ?, note = ?, confirmed_by = ?, confirmed_at = ? WHERE provider = ?")
                .params(r.minorsRule().name(), r.termsUrl(), r.reviewedOn(), r.note(), r.confirmedBy(), r.confirmedAt(), r.provider().name()).update();
        if (now.enabled()) requireTerms(now);
        return rule(r.provider());
    }

    List<TestAccount> testAccounts() {
        return jdbc.sql("SELECT account_id, added_by, added_at FROM ai_test_accounts ORDER BY added_at").query(TestAccount.class).list();
    }

    void addTestAccount(UUID account, UUID by) {
        jdbc.sql("INSERT INTO ai_test_accounts (account_id, added_by) VALUES (?, ?) ON CONFLICT DO NOTHING").params(account, by).update();
    }

    void removeTestAccount(UUID account) { jdbc.sql("DELETE FROM ai_test_accounts WHERE account_id = ?").param(account).update(); }

    private void requireAllowed(Config c) {
        if (c.simulated()) return;
        settings.requireKey(c.provider());
        requireTerms(c);
        costs.requirePrice(c);
    }

    private void requireTerms(Config c) {
        if (c.simulated() || c.rollout() != Scope.EVERYONE) return;
        ProviderRule rule = rule(c.provider());
        List<Missing> missing = new ArrayList<>();
        if (rule.confirmedAt() == null) missing.add(Missing.RULES_NOT_CONFIRMED);
        if (rule.minorsRule() == MinorsRule.NOT_ALLOWED && c.hasMinors()) missing.add(Missing.MINORS_NOT_ALLOWED);
        if (missing.isEmpty()) return;
        throw new ApiException(HttpStatus.CONFLICT, "PROVIDER_NOT_ALLOWED", "Không mở " + c.provider() + " cho mọi tài khoản được: "
                + missing.stream().map(m -> m.text).collect(Collectors.joining("; ")) + ".", Map.of("missing", missing));
    }

    private ProviderRule rule(AiProvider provider) { return jdbc.sql(RULES + " WHERE provider = ?").param(provider.name()).query(ProviderRule.class).single(); }

    private boolean isTestAccount(UUID account) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM ai_test_accounts WHERE account_id = ?)").param(account).query(Boolean.class).single();
    }
}
