package cn.edu.nju.hotel.account;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Account operations used inside the service's transactions. */
public interface AccountStore {
  boolean initialized();
  boolean claimBootstrap();
  void markInitialized(long adminId);
  Optional<Account> findByUsername(String username);
  Optional<Account> findByUsernameForUpdate(String username);
  Optional<Account> findById(long id);
  long insert(String username, String passwordHash, Account.Role role, Long hotelId, String displayName);
  Optional<Account> findBySession(String tokenHash, Instant now);
  List<Account> findAll();
  Optional<Account> findByIdForUpdate(long id);
  boolean isInitialAdmin(long id);
  void setAccess(long id, Account.Role role, String status);
  boolean hotelExists(long hotelId);
  void resetFailures(long id);
  void recordFailure(long id, int newFailures, Instant lockedUntil);
}
