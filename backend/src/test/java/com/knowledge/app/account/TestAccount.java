package com.knowledge.app.account;

import com.knowledge.app.account.CurrentAccount.Account;
import jakarta.servlet.http.Cookie;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.ConfigurableMockMvcBuilder;

/** Logs every test request in as the owner, unless it brings its own cookie. */
@Component
public class TestAccount implements MockMvcBuilderCustomizer {
    private static final String KEY = "test-key";

    @Override
    public void customize(ConfigurableMockMvcBuilder<?> builder) {
        builder.defaultRequest(MockMvcRequestBuilders.get("/").cookie(new Cookie(AccountFilter.COOKIE, KEY)));
    }

    /** Leaves only the owner, whose library is empty, and lets the test itself look into it. */
    public static void only(JdbcTemplate db) {
        CurrentAccount.set(null);
        if (!db.queryForObject("select current_database()", String.class).endsWith("_test")) throw new IllegalStateException("Not a test database");
        empty(db, "account restart identity cascade");
        db.update("insert into account (name, login, password, owner) values ('Owner', 'owner', 'none', true)");
        db.update("insert into account_key (hash, account_id, kind) select ?, id, 'LOGIN' from account", Accounts.hash(KEY));
        CurrentAccount.set(new Account(1, "Owner", true));
    }

    /** The background workers may be reading the same tables in another order, and PostgreSQL then stops one of the two. */
    public static void empty(JdbcTemplate db, String tables) {
        for (int tries = 1; ; tries++) {
            try {
                db.execute("truncate " + tables);
                return;
            } catch (PessimisticLockingFailureException e) {
                if (tries == 5) throw e;
            }
        }
    }
}
