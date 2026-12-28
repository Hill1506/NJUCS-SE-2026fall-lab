package cn.edu.nju.hotel.account;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {
  private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9_]{3,40}$");
  private static final Pattern LETTER = Pattern.compile("[A-Za-z]");
  private static final Pattern DIGIT = Pattern.compile("[0-9]");
  private static final int MIN_PASSWORD = 8;

  private final AccountStore accounts;
  private final SessionService sessions;
  private final AuditLogRepository auditLog;
  private final Clock clock;
  private static final String PBKDF2 = "{pbkdf2}";
  private final Pbkdf2PasswordEncoder passwordEncoder =
      Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
  private final BCryptPasswordEncoder legacyEncoder = new BCryptPasswordEncoder();
  private final int maxFailures;
  private final Duration lockDuration;

  public AccountService(
      AccountStore accounts,
      SessionService sessions,
      AuditLogRepository auditLog,
      Clock clock,
      @Value("${hotel.auth.login-max-failures:5}") int maxFailures,
      @Value("${hotel.auth.login-lock-minutes:15}") long lockMinutes) {
    this.accounts = accounts;
    this.sessions = sessions;
    this.auditLog = auditLog;
    this.clock = clock;
    this.maxFailures = maxFailures;
    this.lockDuration = Duration.ofMinutes(lockMinutes);
  }

  @Transactional
  public Account register(String username, String password, String displayName) {
    if (!accounts.initialized()) {
      throw new AuthException(HttpStatus.CONFLICT, "NOT_INITIALIZED");
    }
    return create(username, password, Account.Role.CUSTOMER, null, displayName, HttpStatus.CONFLICT);
  }

  public List<Account> listAccounts() {
    return accounts.findAll().stream()
        .sorted(Comparator.comparing(account -> account.id().toString())).toList();
  }

  public void logout(String token) {
    if (!sessions.revoke(token)) {
      throw new AuthException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED");
    }
  }

  @Transactional
  public Account updateAccess(long callerId, long id, Account.Role role, String status) {
    if (id == callerId || accounts.isInitialAdmin(id)) {
      throw new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN");
    }
    Account target = accounts.findByIdForUpdate(id)
        .orElseThrow(() -> new AuthException(HttpStatus.NOT_FOUND, "NOT_FOUND"));
    if (target.role() == role && target.status().equals(status)) {
      return target;
    }
    accounts.setAccess(id, role, status);
    sessions.revokeAll(id);
    return accounts.findById(id).orElseThrow();
  }

  @Transactional
  public Account createStaff(String username, String password, Account.Role role, Long hotelId) {
    if (username == null || !USERNAME.matcher(username).matches()) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "INVALID_USERNAME");
    }
    if (!isStrongPassword(password)) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "WEAK_PASSWORD");
    }
    if (role == null) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "INVALID_ROLE");
    }
    if (role.requiresHotel() != (hotelId != null)) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "ROLE_HOTEL_MISMATCH");
    }
    if (hotelId != null && !accounts.hotelExists(hotelId)) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "HOTEL_NOT_FOUND");
    }
    return create(username, password, role, hotelId, username, HttpStatus.BAD_REQUEST);
  }

  private Account create(String username, String password, Account.Role role, Long hotelId,
      String displayName, HttpStatus duplicateStatus) {
    if (accounts.findByUsername(username).isPresent()) {
      throw new AuthException(duplicateStatus, "USERNAME_TAKEN");
    }
    long id;
    try {
      id = accounts.insert(username, encode(password), role, hotelId, displayName);
    } catch (DuplicateKeyException e) {
      throw new AuthException(duplicateStatus, "USERNAME_TAKEN");
    }
    return accounts.findById(id).orElseThrow();
  }

  @Transactional
  public Account bootstrap(String username, String password) {
    if (!accounts.claimBootstrap()) {
      throw new AuthException(HttpStatus.CONFLICT, "ALREADY_INITIALIZED");
    }
    long id = accounts.insert(username, encode(password), Account.Role.ADMIN, null, "课程业务管理员");
    accounts.markInitialized(id);
    return accounts.findById(id).orElseThrow();
  }

  private String encode(String password) {
    return PBKDF2 + passwordEncoder.encode(password);
  }

  private boolean matches(String password, String stored) {
    if (stored.startsWith(PBKDF2)) {
      return passwordEncoder.matches(password, stored.substring(PBKDF2.length()));
    }
    return legacyEncoder.matches(password, stored);
  }

  // Authentication rejection is an expected result: retain failure counters and lockout.
  // Unexpected persistence/runtime errors still roll back the transaction.
  @Transactional(noRollbackFor = AuthException.class)
  public LoginOutcome login(String username, String password) {
    Account account =
        accounts
            .findByUsernameForUpdate(username == null ? "" : username)
            .orElseThrow(() -> {
              auditLog.record(null, "LOGIN_FAILED", null, "reason=UNKNOWN_ACCOUNT");
              return new AuthException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS");
            });

    Instant now = clock.instant();
    if (!"active".equals(account.status())) {
      auditLog.record(null, "LOGIN_FAILED", account.id(), "reason=DISABLED");
      throw new AuthException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS");
    }
    if (maxFailures > 0 && account.isLocked(now)) {
      auditLog.record(null, "LOGIN_FAILED", account.id(), "reason=LOCKED");
      throw new AuthException(HttpStatus.LOCKED, "LOCKED");
    }
    if (password == null || !matches(password, account.passwordHash())) {
      int failures = account.failures() + 1;
      boolean lock = maxFailures > 0 && failures >= maxFailures;
      Instant lockedUntil =
          lock ? now.plus(lockDuration) : account.lockedUntil();
      int recordedFailures = lock ? 0 : failures;
      accounts.recordFailure(account.id(), recordedFailures, lockedUntil);
      auditLog.record(null, "LOGIN_FAILED", account.id(), "username=" + username);
      throw new AuthException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS");
    }
    if (account.failures() > 0 || account.lockedUntil() != null) {
      accounts.resetFailures(account.id());
    }
    auditLog.record(account.id(), "LOGIN_SUCCESS", account.id(), "username=" + username);
    SessionService.IssuedSession session = sessions.issue(account.id());
    return new LoginOutcome(session.token(), session.expiresAt(), account);
  }

  private boolean isStrongPassword(String password) {
    return password != null
        && password.length() >= MIN_PASSWORD
        && LETTER.matcher(password).find()
        && DIGIT.matcher(password).find();
  }

  public record LoginOutcome(String token, Instant expiresAt, Account account) {}
}
