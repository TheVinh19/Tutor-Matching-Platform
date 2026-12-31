package vn.giasu.identity.authentication;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.giasu.common.security.JwtIssuer;
import vn.giasu.common.time.AppTime;
import vn.giasu.common.web.ApiException;
import vn.giasu.identity.accounts.Account;
import vn.giasu.identity.accounts.AccountRepository;
import vn.giasu.identity.accounts.LearnerProfiles;
import vn.giasu.identity.authentication.EmailCodes.Purpose;

@RestController
@RequestMapping("/api/v1/identity")
class AuthController {
    static final Duration TOKEN_TTL = Duration.ofHours(2);

    record LoginRequest(@NotBlank @Size(max = 254) String login, @NotBlank @Size(max = 128) String password, Boolean remember) {}
    record LoginResponse(String accessToken, String tokenType, long expiresIn, Account.Role role, UUID accountId) {}
    record MeResponse(UUID accountId, String username, String email, String phone, String fullName, Account.Role role, Account.Status status,
                      UUID avatarId, UUID coverId, String coverPreset, LocalDate birthDate, boolean emailVerified, boolean facebookLinked) {}
    /** The top of the personal profile, as a whole: a field left out becomes empty. fullName, headline and area: learners only. */
    record BasicsRequest(@Size(max = 100) String fullName, @Size(max = 120) String headline,
                         @Pattern(regexp = "0[0-9]{9}", message = "Số điện thoại gồm 10 chữ số, bắt đầu bằng 0") String phone,
                         LocalDate birthDate, @Size(max = 100) String area) {}
    record PhoneRequest(@NotBlank @Pattern(regexp = "0[0-9]{9}", message = "Số điện thoại gồm 10 chữ số, bắt đầu bằng 0") String phone) {}
    record FullNameRequest(@NotBlank @Size(max = 100) String fullName) {}
    /** For booking-service only: contact shown to the other party of a confirmed plan. */
    record ContactResponse(UUID accountId, String phone) {}
    record EmailContact(String email, Account.Role role) {}

    record SupportView(UUID accountId, String fullName, Account.Role role, Account.Status status, String email, boolean emailVerified, Instant createdAt) {}

    enum SignUpRole { LEARNER, TUTOR }
    record RegisterRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9._]{3,50}", message = "3-50 ký tự: chữ, số, dấu chấm hoặc gạch dưới") String username,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 8, max = 128) String password,
            @NotNull SignUpRole role) {}
    record EmailRequest(@NotBlank @Email @Size(max = 254) String email) {}
    record VerifyRequest(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Pattern(regexp = "[0-9]{6}") String code) {}
    record ResetRequest(@NotBlank @Email @Size(max = 254) String email, @NotBlank @Pattern(regexp = "[0-9]{6}") String code,
                        @NotBlank @Size(min = 8, max = 128) String newPassword) {}
    /** usePicture: a new learner wants the picture they have there as their avatar. */
    record GoogleRequest(@NotBlank @Size(max = 8192) String credential, SignUpRole role, Boolean usePicture) {}

    private final AccountRepository accounts;
    private final LearnerProfiles profiles;
    private final PasswordEncoder encoder;
    private final JwtIssuer issuer;
    private final EmailCodes codes;
    record FacebookRequest(@NotBlank @Size(max = 8192) @Pattern(regexp = "[!-~]+") String credential,
                           SignUpRole role, @Pattern(regexp = "[0-9]{6}") String code, Boolean usePicture) {}
    private final FacebookCredentials facebook;
    private final GoogleCredentials google;
    private final ProviderPictures pictures;
    private final String dummyHash;

    AuthController(AccountRepository accounts, LearnerProfiles profiles, PasswordEncoder encoder, JwtIssuer issuer, EmailCodes codes, GoogleCredentials google, FacebookCredentials facebook,
                   ProviderPictures pictures) {
        this.facebook = facebook;
        this.accounts = accounts;
        this.profiles = profiles;
        this.encoder = encoder;
        this.issuer = issuer;
        this.codes = codes;
        this.google = google;
        this.pictures = pictures;
        this.dummyHash = encoder.encode(UUID.randomUUID().toString());
    }

    @PostMapping("/auth/login")
    LoginResponse login(@Valid @RequestBody LoginRequest request) {
        String login = request.login().strip().toLowerCase(Locale.ROOT);
        Optional<Account> found = login.contains("@") ? accounts.findByEmail(login) : accounts.findByUsername(login);
        Account account = found.orElse(null);
        // Hash even for unknown logins so response time does not reveal which accounts exist.
        boolean matches = encoder.matches(request.password(), account != null ? account.getPasswordHash() : dummyHash);
        if (account == null || !matches) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Tên đăng nhập hoặc mật khẩu không đúng");
        }
        requireActive(account);
        if (account.getEmail() != null && !account.hasVerifiedEmail()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "EMAIL_NOT_VERIFIED", "Vui lòng xác minh email",
                    Map.of("email", account.getEmail()));
        }
        return tokenFor(account, Boolean.TRUE.equals(request.remember()) ? Duration.ofDays(30) : TOKEN_TTL);
    }

    @PostMapping("/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    EmailRequest register(@Valid @RequestBody RegisterRequest request) {
        String username = request.username().toLowerCase(Locale.ROOT);
        String email = normalizeEmail(request.email());
        if (accounts.findByUsername(username).isPresent()) throw usernameTaken();
        if (accounts.findByEmail(email).isPresent()) throw emailTaken();
        UUID id = UUID.randomUUID();
        String hash = encodePassword(request.password());
        if (accounts.insertIfAvailable(id, username, email, hash, request.role().name()) == 0) {
            if (accounts.findByUsername(username).isPresent()) throw usernameTaken();
            throw emailTaken();
        }
        codes.issue(Account.withUsernameAndEmail(id, username, email, hash, Account.Role.valueOf(request.role().name())), Purpose.VERIFY);
        return new EmailRequest(email);
    }

    @PostMapping("/auth/verify-email")
    @Transactional(noRollbackFor = EmailCodes.InvalidCode.class)
    LoginResponse verify(@Valid @RequestBody VerifyRequest request) {
        Account account = lockActiveAccount(request.email());
        codes.consume(account.getId(), Purpose.VERIFY, request.code());
        account.verifyEmail();
        return tokenFor(account, TOKEN_TTL);
    }

    @PostMapping("/auth/verify-email/resend")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Transactional
    void resend(@Valid @RequestBody EmailRequest request) {
        accounts.lockByEmail(normalizeEmail(request.email()))
                .filter(account -> account.getStatus() == Account.Status.ACTIVE && !account.hasVerifiedEmail())
                .ifPresent(account -> codes.issue(account, Purpose.VERIFY));
    }

    @PostMapping("/auth/password/forgot")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Transactional
    void forgot(@Valid @RequestBody EmailRequest request) {
        Account account = accounts.lockByEmail(normalizeEmail(request.email()))
                .filter(candidate -> candidate.getStatus() == Account.Status.ACTIVE).orElse(null);
        codes.issue(account, Purpose.RESET);
    }

    @PostMapping("/auth/password/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional(noRollbackFor = EmailCodes.InvalidCode.class)
    void reset(@Valid @RequestBody ResetRequest request) {
        Account account = lockActiveAccount(request.email());
        validatePasswordLength(request.newPassword());
        codes.consume(account.getId(), Purpose.RESET, request.code());
        account.setPasswordHash(encoder.encode(request.newPassword()));
        account.verifyEmail();
        codes.clear(account.getId());
    }

    private static final class FacebookCodeRequired extends ApiException {
        FacebookCodeRequired() {
            super(HttpStatus.CONFLICT, "FACEBOOK_CODE_REQUIRED", "Nhập mã đã gửi đến email Facebook để xác nhận liên kết.");
        }
    }

    @PostMapping("/auth/facebook")
    @Transactional(noRollbackFor = {FacebookCodeRequired.class, EmailCodes.InvalidCode.class})
    LoginResponse facebookLogin(@Valid @RequestBody FacebookRequest request) {
        var profile = facebook.verify(request.credential());
        Account linked = accounts.findByFacebookSubject(profile.subject()).orElse(null);
        if (linked != null) {
            requireActive(linked);
            return tokenFor(linked, TOKEN_TTL);
        }
        if (profile.email() == null || profile.email().isBlank() || profile.email().length() > 254) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "FACEBOOK_EMAIL_REQUIRED", "Hãy cấp quyền chia sẻ email Facebook hoặc đăng nhập bằng email.");
        }
        String email = normalizeEmail(profile.email());
        Account account = lockOrCreate(email, request.role());
        if (account.getFacebookSubject() != null || account.getRole() == Account.Role.ADMIN || account.getRole() == Account.Role.SUPPORT) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FACEBOOK_LINK_DENIED", "Không thể liên kết tài khoản này. Hãy đăng nhập bằng email.");
        }
        if (request.code() == null) {
            codes.issue(account, Purpose.FACEBOOK);
            throw new FacebookCodeRequired();
        }
        codes.consume(account.getId(), Purpose.FACEBOOK, request.code());
        if (!account.hasVerifiedEmail()) claim(account, request.role(), request.usePicture(), profile.picture());
        codes.clear(account.getId());
        account.linkFacebook(profile.subject());
        return tokenFor(account, TOKEN_TTL);
    }

    @PostMapping("/auth/google")
    @Transactional
    LoginResponse googleLogin(@Valid @RequestBody GoogleRequest request) {
        var person = google.verify(request.credential());
        Account account = lockOrCreate(person.email(), request.role());
        if (!account.hasVerifiedEmail()) {
            claim(account, request.role(), request.usePicture(), person.picture());
            codes.clear(account.getId());
        }
        return tokenFor(account, TOKEN_TTL);
    }

    /**
     * For Google and Facebook. An account whose email nobody has proven yet counts as new, so whoever left it behind does not decide the role.
     * A role means the person has confirmed that an account may be created.
     */
    private Account lockOrCreate(String email, SignUpRole role) {
        Account account = accounts.lockByEmail(email).orElse(null);
        if (account == null) {
            requireRole(role);
            accounts.insertIfAvailable(UUID.randomUUID(), null, email, randomPasswordHash(), role.name());
            account = accounts.lockByEmail(email).orElseThrow();
        }
        requireActive(account);
        if (account.isUnclaimed()) requireRole(role);
        return account;
    }

    /** Only now is the inbox theirs: the role they confirmed counts, and a password someone else may have set does not. */
    private void claim(Account account, SignUpRole role, Boolean usePicture, String picture) {
        if (account.isUnclaimed()) account.chooseRole(Account.Role.valueOf(role.name()));
        account.setPasswordHash(randomPasswordHash());
        account.verifyEmail();
        // A tutor's picture is part of what an admin approves, so it is never taken over.
        if (Boolean.TRUE.equals(usePicture) && account.getRole() == Account.Role.LEARNER) pictures.copyAfterCommit(account.getId(), picture);
    }

    private static void requireRole(SignUpRole role) {
        if (role == null) throw new ApiException(HttpStatus.CONFLICT, "ROLE_REQUIRED", "Vui lòng chọn vai trò");
    }

    @GetMapping("/me")
    MeResponse me(@AuthenticationPrincipal Jwt jwt) {
        Account account = current(jwt);
        var look = profiles.look(account.getId());
        return new MeResponse(account.getId(), account.getUsername(), account.getEmail(), account.getPhone(), account.getFullName(), account.getRole(), account.getStatus(),
                look.avatarId(), look.coverId(), look.coverPreset(), account.getBirthDate(), account.hasVerifiedEmail(), account.getFacebookSubject() != null);
    }

    /** One transaction, so the dialog never saves half of what it shows. A name or phone that was given can be changed but not taken away. */
    @PutMapping("/me/basics")
    @PreAuthorize("hasAnyRole('LEARNER', 'TUTOR')")
    @Transactional
    MeResponse setBasics(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody BasicsRequest request) {
        Account account = current(jwt);
        String fullName = text(request.fullName()), headline = text(request.headline()), area = text(request.area());
        if (request.phone() == null && account.getPhone() != null) throw invalid("phone", "Hãy nhập số điện thoại");
        if (request.birthDate() != null && (request.birthDate().getYear() < 1900 || request.birthDate().isAfter(AppTime.today()))) {
            throw invalid("birthDate", "Ngày sinh không hợp lệ");
        }
        if (account.getRole() == Account.Role.LEARNER) {
            if (fullName == null && account.getFullName() != null) throw invalid("fullName", "Hãy nhập họ và tên");
            account.setFullName(fullName);
            profiles.saveTop(account.getId(), headline, area);
        } else if (request.fullName() != null || request.headline() != null || request.area() != null) { // as sent: blank is refused too
            throw invalid(request.fullName() != null ? "fullName" : request.headline() != null ? "headline" : "area", "Phần này của gia sư nằm trong hồ sơ được duyệt");
        }
        account.setPhone(request.phone());
        account.setBirthDate(request.birthDate());
        return me(jwt);
    }

    private static String text(String value) { return value == null || value.isBlank() ? null : value.strip(); }

    private static ApiException invalid(String field, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", message, List.of(Map.of("field", field, "message", message)));
    }

    @PutMapping("/me/phone")
    @Transactional
    MeResponse setPhone(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PhoneRequest request) {
        current(jwt).setPhone(request.phone());
        return me(jwt);
    }

    /** Learners only: a tutor's name is part of the profile an admin approves. */
    @PutMapping("/me/full-name")
    @PreAuthorize("hasRole('LEARNER')")
    @Transactional
    MeResponse setFullName(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody FullNameRequest request) {
        current(jwt).setFullName(request.fullName().strip());
        return me(jwt);
    }

    /** For care-service: the author of a support request. The email is masked and the phone is left out on purpose (P18). */
    @GetMapping("/internal/accounts/{id}/support-view")
    SupportView supportView(@PathVariable UUID id) {
        Account a = accounts.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND", "Không tìm thấy tài khoản"));
        return new SupportView(a.getId(), a.getFullName(), a.getRole(), a.getStatus(), mask(a.getEmail()), a.hasVerifiedEmail(), a.getCreatedAt());
    }

    private static String mask(String email) {
        return email == null ? null : email.charAt(0) + "***" + email.substring(email.indexOf('@'));
    }

    @GetMapping("/internal/accounts/{id}/contact")
    ContactResponse contact(@PathVariable UUID id) {
        Account account = accounts.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND", "Không tìm thấy tài khoản"));
        return new ContactResponse(account.getId(), account.getPhone());
    }

    /** For notification-service only, when it sends an email: the address is never stored there or put in an event. */
    @GetMapping("/internal/accounts/{id}/email")
    EmailContact email(@PathVariable UUID id) {
        Account account = accounts.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND", "Không tìm thấy tài khoản"));
        return new EmailContact(account.getEmail(), account.getRole());
    }

    private Account current(Jwt jwt) {
        return accounts.findById(UUID.fromString(jwt.getSubject()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Tài khoản không còn tồn tại"));
    }

    private static ApiException usernameTaken() {
        return new ApiException(HttpStatus.CONFLICT, "USERNAME_TAKEN", "Tên đăng nhập đã có người dùng");
    }

    private static ApiException emailTaken() {
        return new ApiException(HttpStatus.CONFLICT, "EMAIL_TAKEN", "Email đã có người dùng");
    }

    private Account lockActiveAccount(String email) {
        Account account = accounts.lockByEmail(normalizeEmail(email)).orElseThrow(EmailCodes.InvalidCode::new);
        requireActive(account);
        return account;
    }

    private static void requireActive(Account account) {
        if (account.getStatus() != Account.Status.ACTIVE) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_RESTRICTED", "Tài khoản đang bị hạn chế");
        }
    }

    private static String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private String randomPasswordHash() {
        return encoder.encode(UUID.randomUUID().toString());
    }

    private String encodePassword(String password) {
        validatePasswordLength(password);
        return encoder.encode(password);
    }

    private static void validatePasswordLength(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Mật khẩu tối đa 72 byte");
        }
    }

    private LoginResponse tokenFor(Account account, Duration ttl) {
        Jwt token = issuer.issue(account.getId(), account.getRole().name(), account.getLoginName(), ttl);
        return new LoginResponse(token.getTokenValue(), "Bearer", ttl.toSeconds(), account.getRole(), account.getId());
    }
}
