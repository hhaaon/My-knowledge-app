package com.knowledge.app.account;

import java.util.List;

import com.knowledge.app.account.Accounts.AppKey;
import com.knowledge.app.account.Accounts.Member;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** One's own account, and for the owner everybody's. Nobody, not even the owner, sees another library here. */
@RestController
class AccountController {
    record PasswordInput(@NotNull String present, @NotNull @Size(min = 8, max = 200, message = SessionController.SHORT) String next) {}
    record LeaveInput(@NotNull @Size(max = 200) String password) {}
    record KeyInput(@NotBlank @Size(max = 60) String name) {}
    /** @param key shown this once */
    record NewKey(String key) {}
    /** @param accountId null to invite somebody new */
    record LinkInput(Long accountId) {}
    record Link(String address) {}

    private final Accounts accounts;

    AccountController(Accounts accounts) {
        this.accounts = accounts;
    }

    @PutMapping("/api/account/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changePassword(@Valid @RequestBody PasswordInput input, HttpServletRequest request) {
        accounts.changePassword(CurrentAccount.get().id(), input.present(), input.next(), AccountFilter.key(request));
    }

    /** Deletes one's own account and library. */
    @DeleteMapping("/api/account")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void leave(@Valid @RequestBody LeaveInput input, HttpServletRequest request, HttpServletResponse response) {
        if (CurrentAccount.isOwner()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The owner's account cannot be deleted, because the app belongs to it");
        }
        accounts.leave(CurrentAccount.get().id(), input.password());
        AccountFilter.keep(request, response, null);
    }

    @GetMapping("/api/account/keys")
    List<AppKey> keys() {
        return accounts.appKeys(CurrentAccount.get().id());
    }

    @PostMapping("/api/account/keys")
    @ResponseStatus(HttpStatus.CREATED)
    NewKey newKey(@Valid @RequestBody KeyInput input) {
        return new NewKey(accounts.newAppKey(CurrentAccount.get().id(), input.name()));
    }

    @DeleteMapping("/api/account/keys/{key}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteKey(@PathVariable long key) {
        accounts.deleteAppKey(CurrentAccount.get().id(), key);
    }

    @GetMapping("/api/accounts")
    List<Member> members() {
        onlyOwner();
        return accounts.members();
    }

    @PostMapping("/api/accounts/links")
    @ResponseStatus(HttpStatus.CREATED)
    Link link(@RequestBody LinkInput input) {
        onlyOwner();
        return new Link(accounts.link(input.accountId()));
    }

    @DeleteMapping("/api/accounts/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable long id) {
        onlyOwner();
        accounts.remove(id);
    }

    private static void onlyOwner() {
        if (!CurrentAccount.isOwner()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the owner of the PC can do this");
    }
}
