package cn.edu.nju.hotel.account;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {
  private static final Pattern USERNAME = Pattern.compile("^[A-Za-z0-9_]{3,40}$");
  private static final Pattern LETTER = Pattern.compile("[A-Za-z]");
  private static final Pattern DIGIT = Pattern.compile("[0-9]");
  private static final int MIN_PASSWORD = 8;

  private final AccountRepository accounts;
  private final SessionService sessions;
  private final AuditLogRepository auditLog;
  private final Clock clock;
  private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
  private final int maxFailures;
  private final Duration lockDuration;

  public AccountService(
      AccountRepository accounts,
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
  public Account register(String username, String password, Account.Role role, Long hotelId) {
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
    if (accounts.findByUsername(username).isPresent()) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "USERNAME_TAKEN");
    }
    long id;
    try {
      id = accounts.insert(username, passwordEncoder.encode(password), role, hotelId);
    } catch (DuplicateKeyException e) {
      throw new AuthException(HttpStatus.BAD_REQUEST, "USERNAME_TAKEN");
    }
    return accounts.findById(id).orElseThrow();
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
              return new AuthException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS");
            });

    Instant now = clock.instant();
    if (account.isLocked(now)) {
      auditLog.record(null, "LOGIN_FAILED", account.id(), "reason=LOCKED");
      throw new AuthException(HttpStatus.LOCKED, "LOCKED");
    }
    if (password == null || !passwordEncoder.matches(password, account.passwordHash())) {
      int failures = account.failures() + 1;
      Instant lockedUntil =
          failures >= maxFailures ? now.plus(lockDuration) : account.lockedUntil();
      int recordedFailures = failures >= maxFailures ? 0 : failures;
      accounts.recordFailure(account.id(), recordedFailures, lockedUntil);
      auditLog.record(null, "LOGIN_FAILED", account.id(), "username=" + username);
      throw new AuthException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS");
    }
    if (account.failures() > 0 || account.lockedUntil() != null) {
      accounts.resetFailures(account.id());
    }
    auditLog.record(account.id(), "LOGIN_SUCCESS", account.id(), "username=" + username);
    SessionService.IssuedSession session = sessions.issue(account.id());
    return new LoginOutcome(session.token(), session.expiresAt(), account);
  }

  public Account requireAccount(long accountId) {
    return accounts
        .findById(accountId)
        .orElseThrow(() -> new AuthException(HttpStatus.UNAUTHORIZED, "BAD_CREDENTIALS"));
  }

  private boolean isStrongPassword(String password) {
    return password != null
        && password.length() >= MIN_PASSWORD
        && LETTER.matcher(password).find()
        && DIGIT.matcher(password).find();
  }

  public record LoginOutcome(String token, Instant expiresAt, Account account) {}
}
