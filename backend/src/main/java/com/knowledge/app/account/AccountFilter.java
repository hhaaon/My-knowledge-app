package com.knowledge.app.account;

import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Optional;

import com.knowledge.app.account.Accounts.Entry;
import com.knowledge.app.account.Accounts.Kind;
import com.knowledge.app.account.CurrentAccount.Account;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Finds out who is asking. The app's own pages use a cookie, which scripts cannot read and other websites cannot send.
 * Other apps use a key of their own, which can only add to the inbox.
 */
@Component
@Order(3)   // after the LocalHostFilter and the rules for connected apps
class AccountFilter extends OncePerRequestFilter {
    static final String COOKIE = "login";
    /** Names the account a page was opened for, so that it cannot save into another one that logged in since. */
    static final String EXPECTED = "X-Account";

    /** Bytes. Strangers cannot fill the memory. */
    private static final int MOST_WITHOUT_LOGIN = 10_000;

    private final Accounts accounts;

    AccountFilter(Accounts accounts) {
        this.accounts = accounts;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getServletPath() + (request.getPathInfo() == null ? "" : request.getPathInfo());
        if (!path.equals("/api") && !path.startsWith("/api/")) {
            chain.doFilter(request, response);
            return;
        }
        boolean open = path.equals("/api/session") || path.startsWith("/api/session/");
        if (open && request.getMethod().equals("POST") && (request.getContentLengthLong() < 0 || request.getContentLengthLong() > MOST_WITHOUT_LOGIN)) {
            response.sendError(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
            return;
        }
        Account account = account(request, response, path);
        if (!open && (account == null || isForAnother(request, account))) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/problem+json");
            response.getWriter().write("{\"status\":401,\"title\":\"Unauthorized\",\"detail\":\"Log in first\"}");
            return;
        }
        Account before = CurrentAccount.orNull();
        CurrentAccount.set(account);
        try {
            chain.doFilter(request, response);
        } finally {
            CurrentAccount.set(before);
        }
    }

    private Account account(HttpServletRequest request, HttpServletResponse response, String path) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null) {
            if (!header.startsWith("Bearer ") || !path.equals("/api/inbox") || !request.getMethod().equals("POST")) return null;
            return accounts.enter(header.substring(7).strip(), Kind.APP).map(Entry::account).orElse(null);
        }
        String key = key(request);
        if (key == null) return null;
        Optional<Entry> entry = accounts.enter(key, Kind.LOGIN);
        if (entry.isPresent() && entry.get().refresh()) keep(request, response, key);
        return entry.map(Entry::account).orElse(null);
    }

    private static boolean isForAnother(HttpServletRequest request, Account account) {
        String expected = request.getHeader(EXPECTED);
        return expected != null && !expected.equals(Long.toString(account.id()));
    }

    static String key(HttpServletRequest request) {
        return request.getCookies() == null ? null : Arrays.stream(request.getCookies())
                .filter(c -> c.getName().equals(COOKIE)).map(Cookie::getValue).findFirst().orElse(null);
    }

    /** @param key null to forget it */
    static void keep(HttpServletRequest request, HttpServletResponse response, String key) {
        // Tailscale forwards HTTPS as HTTP, so the name tells which it was.
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE, key == null ? "" : key).httpOnly(true)
                .secure(!isLocal(request)).sameSite("Strict").path("/api")
                .maxAge(key == null ? Duration.ZERO : Accounts.LOGIN_LASTS).build().toString());
    }

    static boolean isLocal(HttpServletRequest request) {
        return request.getServerName().equals("localhost") || request.getServerName().equals("127.0.0.1");
    }
}
