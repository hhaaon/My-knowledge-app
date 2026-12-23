package com.knowledge.app.research;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import com.knowledge.app.account.Accounts;
import com.knowledge.app.account.CurrentAccount;
import com.knowledge.app.account.CurrentAccount.Account;
import com.knowledge.app.common.NotFoundException;
import com.knowledge.app.expression.Expression;
import com.knowledge.app.expression.ExpressionRepository;
import com.knowledge.app.person.PersonRepository;
import com.knowledge.app.research.PersonResearcher.Candidate;
import com.knowledge.app.research.PersonResearcher.ResearchException;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Runs research in the background, one person at a time, because it outlasts a phone's request. */
@Service
class ResearchService {
    private static final Logger log = LoggerFactory.getLogger(ResearchService.class);
    private static final int MAX_QUOTES = 5;

    private final ProfileRepository profiles;
    private final PersonRepository people;
    private final ExpressionRepository expressions;
    private final PersonResearcher researcher;
    private final TransactionTemplate transaction;
    private final Accounts accounts;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("research").factory());

    ResearchService(ProfileRepository profiles, PersonRepository people, ExpressionRepository expressions,
                    PersonResearcher researcher, TransactionTemplate transaction, Accounts accounts) {
        this.accounts = accounts;
        this.profiles = profiles;
        this.people = people;
        this.expressions = expressions;
        this.researcher = researcher;
        this.transaction = transaction;
    }

    List<Candidate> candidates(Long personId) {
        return researcher.search(people.findById(personId)
                .orElseThrow(() -> new NotFoundException("Person", personId)).getName());
    }

    /** Does nothing if this person is already being researched. */
    void start(Long personId, String title) {
        List<String> quotes = transaction.execute(status -> {
            if (!people.existsById(personId)) throw new NotFoundException("Person", personId);
            PersonProfile profile = profiles.findById(personId).orElseGet(() -> new PersonProfile(personId));
            if (profile.getStatus() == ResearchStatus.RUNNING) return null;
            profile.running();
            profiles.save(profile);
            return expressions.findByPersonIdOrderByPrincipleTitleAscIdAsc(personId).stream()
                    .limit(MAX_QUOTES).map(Expression::getText).toList();
        });
        Account account = CurrentAccount.get();
        if (quotes != null) worker.execute(() -> CurrentAccount.run(account, () -> run(personId, title, quotes)));
    }

    private void run(Long personId, String title, List<String> quotes) {
        try {
            String summary = researcher.research(title, quotes,
                    part -> change(personId, p -> p.progress(part)));
            change(personId, p -> p.done(summary));
        } catch (ResearchException e) {
            log.warn("Research failed: {}", e.getMessage(), e.getCause());
            change(personId, p -> p.failed(e.getMessage()));
        } catch (RuntimeException e) {
            log.error("Research failed", e);
            change(personId, p -> p.failed("The research failed unexpectedly. The app's window shows the details."));
        }
    }

    /** Leaves a profile alone that was removed in the meantime. */
    private void change(Long personId, Consumer<PersonProfile> change) {
        transaction.executeWithoutResult(status -> profiles.findById(personId).ifPresent(change));
    }

    @EventListener(ApplicationReadyEvent.class)
    void failInterrupted() {
        accounts.all().forEach(a -> CurrentAccount.run(a, () -> transaction.executeWithoutResult(
                status -> profiles.findByStatus(ResearchStatus.RUNNING)
                        .forEach(p -> p.failed("The app was closed during the research. Start it again.")))));
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }
}
