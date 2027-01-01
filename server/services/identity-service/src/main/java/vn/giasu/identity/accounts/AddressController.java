package vn.giasu.identity.accounts;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.web.ApiException;
import vn.giasu.common.web.Place;

/** The learner's own address book. No one else reads it, staff and other services included. Every call returns the whole book, default first. */
@RestController
@RequestMapping("/api/v1/identity/me/addresses")
@PreAuthorize("hasRole('LEARNER')")
class AddressController {
    static final int MAX = 10;

    /** makeDefault: false leaves the default where it is, since there always is one. */
    record AddressRequest(@NotBlank @Size(max = 50) String name, @NotNull @Valid Place place, boolean makeDefault) {}
    record SavedAddress(UUID id, String name, Place place, boolean isDefault) {}

    private final JdbcClient jdbc;

    AddressController(JdbcClient jdbc) { this.jdbc = jdbc; }

    @GetMapping
    List<SavedAddress> list(@AuthenticationPrincipal Jwt jwt) { return of(id(jwt)); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    List<SavedAddress> add(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AddressRequest request) {
        UUID account = lock(jwt);
        int count = jdbc.sql("SELECT count(*) FROM saved_addresses WHERE account_id = ?").param(account).query(Integer.class).single();
        if (count >= MAX) throw new ApiException(HttpStatus.CONFLICT, "TOO_MANY_ADDRESSES", "Bạn đã lưu tối đa " + MAX + " địa chỉ. Xóa bớt một địa chỉ rồi thêm lại");
        boolean isDefault = request.makeDefault() || count == 0;
        if (isDefault) clearDefault(account);
        write("""
                INSERT INTO saved_addresses (id, account_id, name, line, detail, ward, province, lat, lng, is_default)
                VALUES (:id, :account, :name, :line, :detail, :ward, :province, :lat, :lng, :default)""", UUID.randomUUID(), account, request, isDefault);
        return of(account);
    }

    @PutMapping("/{id}")
    @Transactional
    List<SavedAddress> change(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @Valid @RequestBody AddressRequest request) {
        UUID account = lock(jwt);
        if (request.makeDefault()) clearDefault(account);
        // A wrong id throws, which also undoes clearDefault.
        if (write("""
                UPDATE saved_addresses SET name = :name, line = :line, detail = :detail, ward = :ward, province = :province, lat = :lat, lng = :lng,
                    is_default = is_default OR :default, updated_at = now() WHERE id = :id AND account_id = :account""", id, account, request, request.makeDefault()) == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "ADDRESS_NOT_FOUND", "Không tìm thấy địa chỉ này trong sổ của bạn");
        }
        return of(account);
    }

    /** Removing one that is gone already is fine. The oldest one left becomes the default if this was it. */
    @DeleteMapping("/{id}")
    @Transactional
    List<SavedAddress> remove(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        UUID account = lock(jwt);
        jdbc.sql("DELETE FROM saved_addresses WHERE id = ? AND account_id = ?").params(id, account).update();
        jdbc.sql("""
                UPDATE saved_addresses SET is_default = true
                WHERE id = (SELECT id FROM saved_addresses WHERE account_id = :account ORDER BY created_at, id LIMIT 1)
                    AND NOT EXISTS (SELECT 1 FROM saved_addresses WHERE account_id = :account AND is_default)""").param("account", account).update();
        return of(account);
    }

    private List<SavedAddress> of(UUID account) {
        return jdbc.sql("SELECT * FROM saved_addresses WHERE account_id = ? ORDER BY is_default DESC, created_at, id").param(account)
                .query((rs, n) -> new SavedAddress(rs.getObject("id", UUID.class), rs.getString("name"),
                        new Place(rs.getString("line"), rs.getString("detail"), rs.getString("ward"), rs.getString("province"), rs.getDouble("lat"), rs.getDouble("lng")),
                        rs.getBoolean("is_default"))).list();
    }

    private int write(String sql, UUID id, UUID account, AddressRequest r, boolean isDefault) {
        Place p = r.place();
        return jdbc.sql(sql).param("id", id).param("account", account).param("name", r.name().strip()).param("line", p.line()).param("detail", p.detail())
                .param("ward", p.ward()).param("province", p.province()).param("lat", p.lat()).param("lng", p.lng()).param("default", isDefault).update();
    }

    private void clearDefault(UUID account) {
        jdbc.sql("UPDATE saved_addresses SET is_default = false WHERE account_id = ? AND is_default").param(account).update();
    }

    /** One change of a book at a time, so neither the limit nor the default can be passed by two at once. */
    private UUID lock(Jwt jwt) {
        return jdbc.sql("SELECT id FROM accounts WHERE id = ? FOR NO KEY UPDATE").param(id(jwt)).query(UUID.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND", "Không tìm thấy tài khoản"));
    }

    private static UUID id(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
}
