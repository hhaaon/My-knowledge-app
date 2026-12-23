package com.knowledge.app.account;

import com.knowledge.app.account.CurrentAccount.Account;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Logging in and out. The only part of the API that needs no login. */
@RestController
@RequestMapping("/api/session")
class SessionController {
    static final String SHORT = "must have at least 8 characters";
    /** @param setup whether the owner still has to choose a name and password
     *  @param here  whether that is possible from this device
     *  @param account null when nobody is logged in */
    record Session(boolean setup, boolean here, Account account) {}
    record Login(@NotNull @Size(max = 60) String name, @NotNull @Size(max = 200) String password) {}
    record Setup(@NotNull @Size(max = 60) String name, @NotNull @Size(min = 8, max = 200, message = SHORT) String password) {}
    record Join(@NotNull String token, @Size(max = 60) String name,
                @NotNull @Size(min = 8, max = 200, message = SHORT) String password) {}
    record Token(@NotNull String token) {}
    /** @param name whose password the link changes; empty when it is an invitation */
    record Linked(String name) {}

    private final Accounts accounts;

    SessionController(Accounts accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    Session session(HttpServletRequest request) {
        return new Session(accounts.isNew(), isAtThePc(request), CurrentAccount.orNull());
    }

    @PostMapping("/setup")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setUp(@Valid @RequestBody Setup input, HttpServletRequest request, HttpServletResponse response) {
        // Everything stored so far goes to whoever does this.
        if (!isAtThePc(request)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Set up the app on the PC first");
        AccountFilter.keep(request, response, accounts.setUp(input.name(), input.password()));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logIn(@Valid @RequestBody Login input, HttpServletRequest request, HttpServletResponse response) {
        AccountFilter.keep(request, response, accounts.logIn(input.name(), input.password()));
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logOut(HttpServletRequest request, HttpServletResponse response) {
        String key = AccountFilter.key(request);
        if (key != null) accounts.logOut(key);
        AccountFilter.keep(request, response, null);
    }

    @PostMapping("/link")
    Linked link(@Valid @RequestBody Token input) {
        return new Linked(accounts.linkedName(input.token()));
    }

    @PostMapping("/join")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void join(@Valid @RequestBody Join input, HttpServletRequest request, HttpServletResponse response) {
        AccountFilter.keep(request, response, accounts.join(input.token(), input.name(), input.password()));
    }

    /** Tailscale also reaches the app through localhost, but always says for whom. */
    private static boolean isAtThePc(HttpServletRequest request) {
        return AccountFilter.isLocal(request) && request.getHeader("X-Forwarded-For") == null;
    }
}
