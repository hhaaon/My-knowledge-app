package com.knowledge.app.account;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.sql.Types;
import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.Semaphore;

import com.knowledge.app.account.CurrentAccount.Account;
import com.knowledge.app.common.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** People who use the app, their passwords and their keys. A key is a long random text, of which only the hash is stored. */
@Service
public class Accounts {
    enum Kind { LOGIN, APP }
    /** @param seen when one of their devices last used the app, to the day; null if never */
    record Member(long id, String name, boolean owner, Instant createdAt, Instant seen) {}
    record AppKey(long id, String name, Instant createdAt) {}
    /** @param refresh whether the browser should be told to keep it for longer */
    record Entry(Account account, boolean refresh) {}
    private record Stored(long id, String name, boolean owner, String password) {}

    static final String AT_THE_PC = "PC";
    /** Browsers keep nothing for longer than 400 days. */
    static final Duration LOGIN_LASTS = Duration.ofDays(180);
    private static final Duration LINK_LASTS = Duration.ofDays(7);
    private static final Logger log = LoggerFactory.getLogger(Accounts.class);

    private final JdbcClient db;
    private final String host;
    private final int port;
    private final boolean resetOwner;
    private final SecureRandom random = new SecureRandom();
    private final Pbkdf2PasswordEncoder passwords = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    /** Compared when nobody has the name, so that the time taken does not tell. */
    private final String nobody = passwords.encode("nobody");
    private final Tries tries = new Tries();
    /** Checking a password is slow on purpose, so only a few at once, or strangers could keep the PC busy. */
    private final Semaphore checking = new Semaphore(2);

    Accounts(JdbcClient db, @Value("${knowledge.allowed-host}") String host, @Value("${server.port}") int port,
             @Value("${knowledge.reset-owner-password}") boolean resetOwner) {
        this.db = db;
        this.host = host;
        this.port = port;
        this.resetOwner = resetOwner;
    }

    /** For background work, which goes through the libraries one after another. */
    public List<Account> all() {
        return db.sql("select id, name, owner from account order by id").query(Account.class).list();
    }

    /** Whether the owner has not chosen a name and password yet. */
    boolean isNew() {
        return db.sql("select exists (select from account where owner and password is null)").query(Boolean.class).single();
    }

    @Transactional
    public String setUp(String name, String password) {
        int changed = db.sql("update account set name = :name, login = :login, password = :password where owner and password is null")
                .param("name", cleanName(name)).param("login", login(name)).param("password", hashPassword(password)).update();
        if (changed == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "The app is already set up. Log in instead.");
        return newKey(db.sql("select id from account where owner").query(Long.class).single(), Kind.LOGIN, "");
    }

    /**
     * @param place where the request comes from
     * @return the key for this device
     */
    String logIn(String name, String password, String place) {
        Optional<Stored> found = db.sql("select id, name, owner, password from account where login = :login and password is not null")
                .param("login", login(name)).query(Stored.class).optional();
        // At the PC itself strangers cannot lock anyone out.
        Long account = place.equals(AT_THE_PC) ? null : found.map(Stored::id).orElse(null);
        if (tries.blocked(place, account, Instant.now()) || !checking.tryAcquire()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many tries. Wait a few minutes, then try again.");
        }
        boolean right;
        try {
            right = passwords.matches(normal(password), found.map(Stored::password).orElse(nobody));
        } finally {
            checking.release();
        }
        if (found.isEmpty() || !right) {
            tries.wrong(place, account, Instant.now());
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "The name or the password is wrong");
        }
        tries.right(place);
        db.sql("delete from account_key where kind = 'LOGIN' and used_at < :old").param("old", old(LOGIN_LASTS)).update();
        return newKey(found.get().id(), Kind.LOGIN, "");
    }

    Optional<Entry> enter(String key, Kind kind) {
        record Used(long id, String name, boolean owner, boolean stale) {}
        return db.sql("""
                select a.id, a.name, a.owner, k.used_at < now() - interval '1 day' as stale
                from account_key k join account a on a.id = k.account_id
                where k.hash = :hash and k.kind = :kind and (k.kind = 'APP' or k.used_at > :old)""")
                .param("hash", hash(key)).param("kind", kind.name()).param("old", old(LOGIN_LASTS)).query(Used.class).optional()
                .map(used -> {
                    if (used.stale()) db.sql("update account_key set used_at = now() where hash = :hash").param("hash", hash(key)).update();
                    return new Entry(new Account(used.id(), used.name(), used.owner()), used.stale());
                });
    }

    void logOut(String key) {
        db.sql("delete from account_key where hash = :hash and kind = 'LOGIN'").param("hash", hash(key)).update();
    }

    /** Logs out all other devices. */
    @Transactional
    public void changePassword(long id, String present, String next, String key) {
        check(id, present, "The present password is wrong");
        db.sql("update account set password = :password where id = :id").param("password", hashPassword(next)).param("id", id).update();
        db.sql("delete from account_key where account_id = :id and kind = 'LOGIN' and hash <> :hash")
                .param("id", id).param("hash", hash(key)).update();
    }

    List<AppKey> appKeys(long id) {
        return db.sql("select id, name, created_at from account_key where account_id = :id and kind = 'APP' order by id")
                .param("id", id).query(AppKey.class).list();
    }

    String newAppKey(long id, String name) {
        return newKey(id, Kind.APP, name.strip());
    }

    void deleteAppKey(long id, long key) {
        db.sql("delete from account_key where id = :key and account_id = :id and kind = 'APP'").param("key", key).param("id", id).update();
    }

    List<Member> members() {
        return db.sql("""
                select a.id, a.name, a.owner, a.created_at,
                       (select max(used_at) from account_key k where k.account_id = a.id and k.kind = 'LOGIN') as seen
                from account a order by a.id""").query(Member.class).list();
    }

    /** For somebody who wants to leave. The password shows that it is not just anyone who picked up their phone. */
    @Transactional
    public void leave(long id, String password) {
        check(id, password, "The password is wrong");
        remove(id);
    }

    private void check(long id, String password, String wrong) {
        String stored = db.sql("select password from account where id = :id").param("id", id).query(String.class).single();
        if (!passwords.matches(normal(password), stored)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, wrong);
    }

    /** With everything they stored. */
    void remove(long id) {
        if (db.sql("delete from account where id = :id and not owner").param("id", id).update() == 0) {
            throw new NotFoundException("Account", id);
        }
    }

    /**
     * An address that works once.
     * @param id whose password it changes, or null to invite somebody new
     */
    String link(Long id) {
        if (id != null && members().stream().noneMatch(m -> m.id() == id)) throw new NotFoundException("Account", id);
        db.sql("delete from account_link where expires_at < now() or account_id = :id").param("id", id, Types.BIGINT).update();
        String token = randomText();
        db.sql("insert into account_link (hash, account_id, expires_at) values (:hash, :id, :until)")
                .param("hash", hash(token)).param("id", id, Types.BIGINT)
                .param("until", Timestamp.from(Instant.now().plus(LINK_LASTS))).update();
        // After the #, where browsers keep it to themselves.
        return (host.isEmpty() ? "http://localhost:" + port : "https://" + host) + "/join#" + token;
    }

    /** @return whose password the link changes, or empty text for a new account */
    String linkedName(String token) {
        return db.sql("select coalesce(a.name, '') from account_link l left join account a on a.id = l.account_id "
                        + "where l.hash = :hash and l.expires_at > now()")
                .param("hash", hash(token)).query(String.class).optional().orElseThrow(Accounts::linkUsed);
    }

    /** Creates the account or changes its password, and logs this device in. */
    @Transactional
    public String join(String token, String name, String password) {
        record Link(Long accountId) {}
        // Deleted first, so that two at the same moment cannot both use it.
        Link link = db.sql("delete from account_link where hash = :hash and expires_at > now() returning account_id")
                .param("hash", hash(token)).query((row, n) -> new Link(row.getObject(1, Long.class))).optional()
                .orElseThrow(Accounts::linkUsed);
        Long id = link.accountId();
        if (id == null) {
            String clean = cleanName(name);
            if (db.sql("select exists (select from account where login = :login)").param("login", login(clean)).query(Boolean.class).single()) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Somebody already uses this name");   // the link stays usable
            }
            id = db.sql("insert into account (name, login, password) values (:name, :login, :password) returning id")
                    .param("name", clean).param("login", login(clean)).param("password", hashPassword(password)).query(Long.class).single();
        } else {
            db.sql("update account set password = :password where id = :id").param("password", hashPassword(password)).param("id", id).update();
            db.sql("delete from account_key where account_id = :id and kind = 'LOGIN'").param("id", id).update();
        }
        return newKey(id, Kind.LOGIN, "");
    }

    /** For an owner who forgot the password: whoever can start the app on this PC may choose a new one. */
    @EventListener(ApplicationReadyEvent.class)
    void offerReset() {
        if (!resetOwner || isNew()) return;
        String address = link(all().stream().filter(Account::owner).findFirst().orElseThrow().id());
        log.warn("To choose a new password, open http://localhost:{}/join#{}", port, address.substring(address.indexOf('#') + 1));
    }

    private String newKey(long id, Kind kind, String name) {
        String key = randomText();
        db.sql("insert into account_key (hash, account_id, kind, name) values (:hash, :id, :kind, :name)")
                .param("hash", hash(key)).param("id", id).param("kind", kind.name()).param("name", name).update();
        return key;
    }

    private String randomText() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String cleanName(String name) {
        String clean = name == null ? "" : normal(name);
        if (clean.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a name");
        return clean;
    }

    private static String login(String name) {
        return normal(name).toLowerCase(Locale.ROOT);
    }

    private String hashPassword(String password) {
        return passwords.encode(normal(password));
    }

    /** Keyboards write letters such as "ế" in different ways, which would be different passwords. */
    private static String normal(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFC).strip();
    }

    private static Timestamp old(Duration age) {
        return Timestamp.from(Instant.now().minus(age));
    }

    private static ResponseStatusException linkUsed() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "This link was already used or is too old. Ask for a new one.");
    }

    static String hash(String key) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
