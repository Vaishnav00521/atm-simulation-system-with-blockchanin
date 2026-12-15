package app.cashflow.auth;

import app.cashflow.common.ApiException;
import app.cashflow.common.Db;
import app.cashflow.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;

/** Sign-in by a code sent to the phone, and the sessions that follow. */
@Service
public class AuthService {

    public static final Duration ACCESS = Duration.ofMinutes(15);
    public static final Duration REFRESH = Duration.ofDays(30);
    private static final Duration CODE_LIFE = Duration.ofMinutes(5);
    private static final Duration ROTATION_GRACE = Duration.ofSeconds(10);
    private static final int MAX_ATTEMPTS = 5;
    private static final Duration RECOUNT_AFTER = Duration.ofSeconds(5);
    private static final Logger log = LoggerFactory.getLogger(AuthService.class);

    public record Tokens(String access, String refresh, long userId) {}

    private int sentInLastDay;
    private OffsetDateTime countedAt;
    private final Db db;
    private final Secrets secrets;
    private final AppProperties properties;

    public AuthService(Db db, Secrets secrets, AppProperties properties) {
        this.db = db;
        this.secrets = secrets;
        this.properties = properties;
    }

    /** A new code and the number it is for; the caller sends it once it is saved. */
    public record Issued(String phone, String code) {}

    @Transactional
    public Issued requestCode(String phoneInput, String ip) {
        String phone = Phones.normalise(phoneInput);
        OffsetDateTime now = db.now();
        if (count("phone", phone, now.minusMinutes(15)) >= 3 || count("phone", phone, now.minusDays(1)) >= 10
                || count("ip", ip, now.minusHours(1)) >= 20) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many codes requested. Try again later.");
        }
        // Stops a flood of requests from running up the SMS bill
        if (!takeFromDailyLimit(now)) {
            log.warn("The daily limit of sign-in codes has been reached");
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Sign-in is busy. Try again later.");
        }
        String code = Secrets.code();
        db.sql("insert into otp_codes (phone, code_hash, ip, created_at, expires_at) values (?, ?, ?, ?, ?)")
                .params(phone, secrets.codeHash(phone, code), ip, now, now.plus(CODE_LIFE)).update();
        return new Issued(phone, code);
    }

    /**
     * The limit for everyone together. Counting a day's codes for every request is the slowest
     * thing the database does once there are thousands of them, so the count is read every few
     * seconds and added to in between.
     */
    private synchronized boolean takeFromDailyLimit(OffsetDateTime now) {
        if (countedAt == null || now.isBefore(countedAt) || now.isAfter(countedAt.plus(RECOUNT_AFTER))) {
            sentInLastDay = db.sql("select count(*) from otp_codes where created_at > ?").params(now.minusDays(1))
                    .query(Integer.class).single();
            countedAt = now;
        }
        if (sentInLastDay >= properties.otp().dailyLimit()) {
            return false;
        }
        sentInLastDay++;
        return true;
    }

    private int count(String column, String value, OffsetDateTime since) {
        // column is one of the two literals above, never user input
        return db.sql("select count(*) from otp_codes where " + column + " = ? and created_at > ?")
                .params(value, since).query(Integer.class).single();
    }

    @Transactional(noRollbackFor = ApiException.class)
    public Tokens verify(String phoneInput, String code) {
        String phone = Phones.normalise(phoneInput);
        OffsetDateTime now = db.now();
        record Stored(long id, String hash) {}
        Stored stored = db.sql("select id, code_hash from otp_codes where phone = ? order by id desc limit 1")
                .params(phone).query((rs, i) -> new Stored(rs.getLong(1), rs.getString(2))).optional()
                .orElseThrow(AuthService::wrongCode);
        // Counting the attempt and checking it are one statement, so parallel guesses cannot exceed the limit
        int counted = db.sql("update otp_codes set attempts = attempts + 1 "
                        + "where id = ? and attempts < ? and used_at is null and expires_at > ?")
                .params(stored.id(), MAX_ATTEMPTS, now).update();
        if (counted != 1 || code == null || !MessageDigest.isEqual(
                stored.hash().getBytes(), secrets.codeHash(phone, code).getBytes())) {
            throw wrongCode();
        }
        if (db.sql("update otp_codes set used_at = ? where id = ? and used_at is null")
                .params(now, stored.id()).update() != 1) {
            throw wrongCode();
        }
        long userId = db.sql("select id from users where phone = ?").params(phone).query(Long.class).optional()
                .orElseGet(() -> db.insert("insert into users (phone, created_at) values (?, ?)", phone, now));
        return open(userId);
    }

    private static ApiException wrongCode() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "Wrong or expired code");
    }

    private Tokens open(long userId) {
        String access = Secrets.token();
        String refresh = Secrets.token();
        OffsetDateTime now = db.now();
        db.sql("insert into sessions (user_id, access_hash, access_expires_at, refresh_hash, rotated_at, expires_at) "
                        + "values (?, ?, ?, ?, ?, ?)")
                .params(userId, Secrets.hash(access), now.plus(ACCESS), Secrets.hash(refresh), now, now.plus(REFRESH))
                .update();
        return new Tokens(access, refresh, userId);
    }

    /**
     * Replaces both tokens. An already replaced refresh token ends the session, except
     * within a few seconds, when it is two tabs of the same browser asking together.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public Tokens refresh(String refreshToken) {
        String hash = Secrets.hash(refreshToken);
        OffsetDateTime now = db.now();
        record Row(long id, long userId, boolean current, OffsetDateTime rotatedAt) {}
        Row row = db.sql("select id, user_id, refresh_hash, rotated_at from sessions "
                        + "where (refresh_hash = ? or previous_hash = ?) and revoked_at is null and expires_at > ? "
                        + "for update")
                .params(hash, hash, now)
                .query((rs, i) -> new Row(rs.getLong(1), rs.getLong(2), hash.equals(rs.getString(3)),
                        rs.getObject(4, OffsetDateTime.class)))
                .optional()
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Sign in again"));
        if (!row.current()) {
            if (row.rotatedAt().plus(ROTATION_GRACE).isAfter(now)) {
                throw new ApiException(HttpStatus.CONFLICT, "The session was just renewed. Try again.");
            }
            db.sql("update sessions set revoked_at = ? where id = ?").params(now, row.id()).update();
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Sign in again");
        }
        String access = Secrets.token();
        String next = Secrets.token();
        db.sql("update sessions set access_hash = ?, access_expires_at = ?, refresh_hash = ?, previous_hash = ?, "
                        + "rotated_at = ?, expires_at = ? where id = ?")
                .params(Secrets.hash(access), now.plus(ACCESS), Secrets.hash(next), hash, now, now.plus(REFRESH), row.id())
                .update();
        return new Tokens(access, next, row.userId());
    }

    public Optional<Long> userOfAccessToken(String accessToken) {
        return db.sql("select user_id from sessions where access_hash = ? and access_expires_at > ? "
                        + "and revoked_at is null")
                .params(Secrets.hash(accessToken), db.now()).query(Long.class).optional();
    }

    public void logout(String refreshToken) {
        db.sql("update sessions set revoked_at = ? where refresh_hash = ? and revoked_at is null")
                .params(db.now(), Secrets.hash(refreshToken)).update();
    }
}
