package com.knowledge.app.account;

import java.util.function.Supplier;

import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Whose library the present thread works with. Set for each request by the AccountFilter. Work handed to another thread
 * must take it along: read it with get() first, then use run() there.
 */
public final class CurrentAccount {
    /** @param owner the one whose PC this is */
    public record Account(long id, String name, boolean owner) {}

    private static final ThreadLocal<Account> CURRENT = new ThreadLocal<>();

    private CurrentAccount() {}

    public static Account get() {
        Account account = CURRENT.get();
        if (account == null) throw new IllegalStateException("No account in this thread");
        return account;
    }

    /** Services that cost money are paid by the owner, so only they use them. */
    public static boolean isOwner() {
        Account account = CURRENT.get();
        return account != null && account.owner();
    }

    static Account orNull() {
        return CURRENT.get();
    }

    static void set(Account account) {
        if (account == null) CURRENT.remove();
        else CURRENT.set(account);
    }

    public static void run(Account account, Runnable work) {
        call(account, () -> {
            work.run();
            return null;
        });
    }

    public static <T> T call(Account account, Supplier<T> work) {
        // Its connection already belongs to an account.
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("The account cannot change within a transaction");
        }
        Account before = CURRENT.get();
        set(account);
        try {
            return work.get();
        } finally {
            set(before);
        }
    }
}
