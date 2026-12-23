package com.knowledge.app.account;

import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import com.knowledge.app.account.CurrentAccount.Account;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * Tells the database whose library may be used, each time a connection is taken from the pool. Its row security does the
 * rest, so a query that forgets the account finds nothing instead of somebody else's notes.
 */
class AccountDataSource extends DelegatingDataSource {
    AccountDataSource(DataSource pool) {
        super(pool);
    }

    @Override
    public Connection getConnection() throws SQLException {
        Connection connection = super.getConnection();
        Account account = CurrentAccount.orNull();
        try (var set = connection.prepareStatement("select set_config('app.account', ?, false)")) {
            set.setString(1, account == null ? "" : Long.toString(account.id()));
            set.execute();
            return connection;
        } catch (SQLException | RuntimeException e) {
            connection.close();
            throw e;
        }
    }

    @Configuration
    static class Setup {
        @Bean
        static BeanPostProcessor accountDataSource() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String name) {
                    return bean instanceof DataSource pool && !(bean instanceof AccountDataSource) ? new AccountDataSource(pool) : bean;
                }
            };
        }
    }

    /** Some database roles ignore row security. With one of those everybody would see everything. */
    @Configuration
    static class Check {
        Check(JdbcClient db) {
            if (db.sql("select rolsuper or rolbypassrls from pg_roles where rolname = current_user").query(Boolean.class).single()) {
                throw new IllegalStateException("The database role must not be a superuser or have BYPASSRLS, "
                        + "because the database keeps the accounts apart. See \"One-time setup\" in docs/guide.md.");
            }
        }
    }
}
