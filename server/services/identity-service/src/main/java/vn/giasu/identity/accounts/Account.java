package vn.giasu.identity.accounts;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "accounts")
public class Account {
    /** SUPPORT: customer care staff (P18), created by an admin, never through public sign-up. */
    public enum Role { LEARNER, TUTOR, ADMIN, SUPPORT }
    public enum Status { ACTIVE, RESTRICTED }

    @Id
    private UUID id;
    private String email;
    private Instant emailVerifiedAt;
    private String username;
    private String facebookSubject;
    public String getFacebookSubject() { return facebookSubject; }
    public void linkFacebook(String subject) { facebookSubject = subject; }

    private String phone;
    private String fullName;
    private LocalDate birthDate;
    private String passwordHash;
    @Enumerated(EnumType.STRING)
    private Role role;
    @Enumerated(EnumType.STRING)
    private Status status;
    @Column(insertable = false, updatable = false)
    private Instant createdAt;

    protected Account() {}

    public Account(UUID id, String email, String passwordHash, Role role) {
        this.id = id;
        this.email = email;
        this.passwordHash = passwordHash;
        this.role = role;
        this.status = Status.ACTIVE;
    }

    /** Staff accounts may use a username without an email address. */
    public static Account withUsername(UUID id, String username, String passwordHash, Role role) {
        return withUsernameAndEmail(id, username, null, passwordHash, role);
    }

    public static Account withUsernameAndEmail(UUID id, String username, String email, String passwordHash, Role role) {
        Account account = new Account(id, email, passwordHash, role);
        account.username = username;
        return account;
    }

    public UUID getId() { return id; }
    public String getEmail() { return email; }
    public boolean hasVerifiedEmail() { return emailVerifiedAt != null; }
    public void verifyEmail() { if (emailVerifiedAt == null) emailVerifiedAt = Instant.now(); }
    public void setPasswordHash(String hash) { passwordHash = hash; }
    public String getUsername() { return username; }
    /** What to show and put in the token: username if set, else email. */
    public String getLoginName() { return username != null ? username : email; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    /** Of the account holder, and for their eyes only. */
    public LocalDate getBirthDate() { return birthDate; }
    public void setBirthDate(LocalDate birthDate) { this.birthDate = birthDate; }
    public String getPasswordHash() { return passwordHash; }
    public Role getRole() { return role; }
    /** Signed up, but nobody has proven the email yet, so nobody has ever used this account. Staff accounts are not up for grabs. */
    public boolean isUnclaimed() { return emailVerifiedAt == null && (role == Role.LEARNER || role == Role.TUTOR); }
    /** The role is fixed from the moment the email is proven. */
    public void chooseRole(Role chosen) {
        if (!isUnclaimed()) throw new IllegalStateException("The role of an account in use never changes");
        role = chosen;
    }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }
}
