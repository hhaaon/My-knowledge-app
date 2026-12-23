package com.knowledge.app.document;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import com.knowledge.app.account.Accounts;
import com.knowledge.app.account.CurrentAccount;
import com.knowledge.app.account.CurrentAccount.Account;
import com.knowledge.app.common.NotFoundException;
import com.knowledge.app.common.Text;
import com.knowledge.app.document.Chapters.Chapter;
import com.knowledge.app.document.Chapters.Contents;
import com.knowledge.app.document.DocumentReader.Content;
import com.knowledge.app.document.DocumentReader.Mark;
import com.knowledge.app.document.DocumentReader.UnreadableException;
import com.knowledge.app.document.IdeaFinder.Found;
import com.knowledge.app.document.IdeaFinder.Ranking;
import com.knowledge.app.document.Section.Surroundings;
import com.knowledge.app.document.Section.Whole;
import com.knowledge.app.model.LocalModel.ModelException;
import com.knowledge.app.source.SourceType;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;

/**
 * Looks through documents for principles, one section at a time in the background. What is still to be read is kept in
 * the database, so closing the app loses nothing. Found ideas stay with the document until the user keeps them.
 */
@Service
class DocumentService {
    /** @param read sections finished, whether or not that worked */
    record Overview(long id, String title, String author, SourceType type, String status, int sections, int read,
                    int failed, int ideas, int kept, Instant createdAt) {}
    /** @param main its place among the main ideas, or null
     *  @param sameAs the earlier idea that says the same, or null
     *  @param inText whether the passage can be shown where it stands; earlier versions did not keep the text */
    record Idea(long id, String title, String statement, String passage, String locator, Integer main, Long sameAs,
                boolean kept, boolean inText) {}
    /** @param problem why reading is paused, or null
     *  @param minutesLeft null until it is known */
    record Detail(Overview document, List<Idea> ideas, String problem, Integer minutesLeft, String contents,
                  List<ChapterView> chapters) {}
    /** @param place where it starts, such as a page, or null
     *  @param status OPEN if it was not chosen, else READING or DONE */
    record ChapterView(int number, String title, String place, String status) {}
    private record Waiting(long documentId, int number, String text, int[] offsets, String[] labels) {}
    private record Wording(long id, String text) {}
    private record Place(String previous, String text, String next, int startsAt, int endsAt) {}

    static final long MAX_FILE = 300_000_000;
    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);
    private static final Duration PAUSE = Duration.ofMinutes(1);
    private static final String OVERVIEW = """
            select d.id, d.title, d.author, d.type, d.status, d.sections, d.created_at,
                   d.sections - (select count(*) from document_section s
                                 where s.document_id = d.id and s.wanted and not s.read and not s.failed) as read,
                   (select count(*) from document_section s where s.document_id = d.id and s.failed) as failed,
                   (select count(*) from document_idea i where i.document_id = d.id and i.same_as is null) as ideas,
                   (select count(*) from document_idea i where i.document_id = d.id and i.kept) as kept
            from document d""";

    private final JdbcClient db;
    private final Accounts accounts;
    private final IdeaFinder finder;
    private final Chapters chapters;
    private final TransactionTemplate transaction;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("documents").factory());
    private volatile String problem;
    /** Average of the sections read lately; 0 before the first. */
    private volatile double secondsPerSection;
    /** How many people's documents are being read in turn. */
    private volatile int readers;

    DocumentService(JdbcClient db, Accounts accounts, IdeaFinder finder, Chapters chapters, TransactionTemplate transaction) {
        this.db = db;
        this.accounts = accounts;
        this.finder = finder;
        this.chapters = chapters;
        this.transaction = transaction;
    }

    List<Overview> list() {
        return db.sql(OVERVIEW + " order by d.id desc").query(Overview.class).list();
    }

    Detail get(long id) {
        Overview document = db.sql(OVERVIEW + " where d.id = :id").param("id", id).query(Overview.class).optional()
                .orElseThrow(() -> new NotFoundException("Document", id));
        List<Idea> ideas = db.sql("""
                select id, title, statement, passage, locator, main_rank as main, same_as, kept, starts_at is not null as in_text
                from document_idea where document_id = :id order by section, id""").param("id", id).query(Idea.class).list();
        boolean reading = document.status().equals("READING");
        // Documents are read in turn, so the earlier ones come first.
        int before = !reading || secondsPerSection == 0 ? 0 : db.sql(
                """
                select count(*) from document_section s join document d on d.id = s.document_id
                where d.status = 'READING' and s.wanted and not s.read and not s.failed and d.id <= :id""")
                .param("id", id).query(Integer.class).single();
        List<ChapterView> chapters = db.sql("""
                select c.number, c.title, nullif((array_agg(s.labels[1] order by s.number))[1], '') as place,
                       case when not bool_or(s.wanted) then 'OPEN' when bool_and(s.read or s.failed) then 'DONE' else 'READING' end as status
                from document_chapter c join document_section s on s.document_id = c.document_id and s.chapter = c.number
                where c.document_id = :id group by c.number, c.title order by c.number""")
                .param("id", id).query(ChapterView.class).list();
        String contents = db.sql("select coalesce(contents, '') from document where id = :id").param("id", id)
                .query(String.class).optional().filter(c -> !c.isEmpty()).orElse(null);
        return new Detail(document, ideas, reading || document.status().equals("PREPARING") ? problem : null,
                before == 0 ? null : (int) Math.ceil(before * secondsPerSection * Math.max(1, readers) / 60), contents, chapters);
    }

    /** What stands around the passage of an idea in the document. */
    Surroundings surroundings(long id, long idea) {
        // With the sections next to it, because a passage may be at the edge of its own.
        Place place = db.sql("""
                select coalesce(p.text, '') as previous, s.text, coalesce(n.text, '') as next, i.starts_at, i.ends_at
                from document_idea i join document_section s on s.document_id = i.document_id and s.number = i.section
                left join document_section p on p.document_id = i.document_id and p.number = i.section - 1
                left join document_section n on n.document_id = i.document_id and n.number = i.section + 1
                where i.id = :idea and i.document_id = :id and i.starts_at is not null""")
                .param("idea", idea).param("id", id).query(Place.class).optional()
                .orElseThrow(() -> new NotFoundException("Passage", idea));
        int before = place.previous().length();
        return Section.around(place.previous() + place.text() + place.next(), before + place.startsAt(), before + place.endsAt());
    }

    /** Takes the text out at once, so that a file that cannot be read is reported while the user is still there. */
    long add(InputStream file, String fileName) throws IOException {
        Path copy = Files.createTempFile("document", null);
        Content content;
        try {
            try (var out = Files.newOutputStream(copy)) {
                byte[] buffer = new byte[64 * 1024];
                long size = 0;
                for (int n = file.read(buffer); n >= 0; n = file.read(buffer)) {
                    // To the end even if it is too large, or the browser would only report a broken connection.
                    if ((size += n) <= MAX_FILE) out.write(buffer, 0, n);
                }
                if (size > MAX_FILE) throw new UnreadableException("This file is larger than 300 MB.", null);
            }
            content = DocumentReader.read(copy, fileName);
        } finally {
            Files.deleteIfExists(copy);
        }
        Whole whole = Section.join(content.parts());
        int length = whole.text().length();
        // A short document is read at once. There is nothing to choose.
        List<Chapter> fromFile = content.isLong() ? Chapters.tidy(chapters(whole, content.chapters()), length, false) : List.of();
        List<Chapter> known = fromFile.isEmpty() ? Chapters.fromContentsPage(chapters(whole, content.lines()), length) : fromFile;
        String state = !content.isLong() ? "READING" : known.isEmpty() ? "PREPARING" : "CHOOSING";
        long id = transaction.execute(status -> {
            long document = db.sql("""
                    insert into document (title, author, type, status, sections)
                    values (:title, :author, 'BOOK', :status, 0) returning id""")
                    .param("title", content.title()).param("author", content.author()).param("status", state)
                    .query(Long.class).single();
            if (known.isEmpty()) {
                addSections(document, 0, null, Section.split(content.parts()));
                db.sql("update document set sections = (select count(*) from document_section where document_id = :id) where id = :id")
                        .param("id", document).update();
            } else {
                saveChapters(document, whole, new Contents(fromFile.isEmpty() ? "HEADINGS" : "FILE", known));
            }
            if (state.equals("PREPARING")) {
                for (Chapter h : chapters(whole, content.headings())) {
                    db.sql("insert into document_heading values (:id, :position, :title) on conflict do nothing")
                            .param("id", document).param("position", h.start()).param("title", h.title()).update();
                }
            }
            return document;
        });
        wake();
        return id;
    }

    private static List<Chapter> chapters(Whole whole, List<Mark> marks) {
        return marks.stream().map(m -> new Chapter(whole.parts()[m.part()] + m.offset(), m.title())).toList();
    }

    /** Splits the text again, so that every section belongs to one chapter, and waits for the user to choose. */
    private void saveChapters(long id, Whole whole, Contents contents) {
        db.sql("delete from document_section where document_id = :id").param("id", id).update();
        db.sql("delete from document_heading where document_id = :id").param("id", id).update();
        db.sql("update document set status = 'CHOOSING', contents = :from, sections = 0 where id = :id")
                .param("from", contents.from()).param("id", id).update();
        List<List<Section>> sections = Section.split(whole, contents.chapters());
        int before = 0;
        for (int i = 0; i < sections.size(); i++) {
            db.sql("insert into document_chapter (document_id, number, title) values (:id, :number, :title)")
                    .param("id", id).param("number", i + 1).param("title", contents.chapters().get(i).title()).update();
            addSections(id, before, i + 1, sections.get(i));
            before += sections.get(i).size();
        }
    }

    /** @param chapter null in a document without chapters, all of which is read */
    private void addSections(long document, int before, Integer chapter, List<Section> sections) {
        for (int i = 0; i < sections.size(); i++) {
            Section s = sections.get(i);
            db.sql("""
                    insert into document_section (document_id, number, text, offsets, labels, chapter, wanted)
                    values (:document, :number, :text, :offsets, :labels, :chapter, :wanted)""")
                    .param("document", document).param("number", before + i + 1).param("text", s.text())
                    .param("offsets", s.offsets()).param("labels", s.labels()).param("chapter", chapter)
                    .param("wanted", chapter == null).update();
        }
    }

    /**
     * Starts reading chapters. More can be added at any time.
     * @param numbers null for the whole document, which need not wait for the table of contents
     */
    void choose(long id, List<Integer> numbers) {
        transaction.executeWithoutResult(status -> {
            String state = db.sql("select status from document where id = :id for update").param("id", id)
                    .query(String.class).optional().orElseThrow(() -> new NotFoundException("Document", id));
            if (numbers != null && state.equals("PREPARING")) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The table of contents is not ready yet");
            }
            db.sql("update document_section set wanted = true where document_id = :id and (:all or chapter in (:numbers))")
                    .param("id", id).param("all", numbers == null).param("numbers", numbers == null ? List.of(0) : numbers).update();
            db.sql("""
                    update document set status = 'READING',
                        sections = (select count(*) from document_section where document_id = :id and wanted)
                    where id = :id and exists (select from document_section
                                               where document_id = :id and wanted and not read and not failed)""")
                    .param("id", id).update();
        });
        wake();
    }

    void describe(long id, String title, String author, SourceType type) {
        int found = db.sql("update document set title = :title, author = :author, type = :type where id = :id")
                .param("title", title.strip()).param("author", Text.blankToNull(author)).param("type", type.name())
                .param("id", id).update();
        if (found == 0) throw new NotFoundException("Document", id);
    }

    void delete(long id) {
        db.sql("delete from document where id = :id").param("id", id).update();
    }

    /** Tries the sections again that could not be read. */
    void retry(long id) {
        transaction.executeWithoutResult(status -> {
            int failed = db.sql("update document_section set failed = false where document_id = :id and failed")
                    .param("id", id).update();
            if (failed > 0) db.sql("update document set status = 'READING' where id = :id").param("id", id).update();
        });
        wake();
    }

    /** Puts ideas in the inbox, where the user files them. Doing it again changes nothing. */
    int keep(long id, List<Long> ideas) {
        if (ideas.isEmpty()) return 0;
        return db.sql("""
                with chosen as (
                    update document_idea set kept = true where document_id = :id and id in (:ideas) and not kept returning *)
                insert into inbox_item (text, person_name, status, created_at, locator, source_type, source_title,
                                        principle_title, principle_statement)
                select c.passage, d.author, 'OPEN', now(), c.locator, d.type, d.title, c.title, c.statement
                from chosen c join document d on d.id = c.document_id
                -- The inbox shows the newest first, so the first idea goes in last.
                order by c.section desc, c.id desc""").param("id", id).param("ideas", ideas).update();
    }

    @EventListener(ApplicationReadyEvent.class)
    void wake() {
        worker.execute(this::work);
    }

    private void work() {
        try {
            boolean more = true;
            while (more && !Thread.currentThread().isInterrupted()) {
                more = readNext();
                problem = null;
            }
        } catch (RuntimeException e) {
            // Usually Ollama is only not running. Nothing is lost, so try again later.
            if (!(e instanceof ModelException)) log.error("Reading a document failed", e);
            problem = e instanceof ModelException ? e.getMessage() : "something went wrong. The app's window shows the details.";
            worker.schedule(this::work, PAUSE.toSeconds(), TimeUnit.SECONDS);
        }
    }

    /** Takes one step for everybody, so that nobody waits for another's whole book. Returns false if there is nothing to do. */
    synchronized boolean readNext() {
        int steps = 0;
        RuntimeException failure = null;
        for (Account account : accounts.all()) {
            try {
                if (CurrentAccount.call(account, this::step)) steps++;
            } catch (RuntimeException e) {
                failure = e;
            }
        }
        readers = steps;
        if (failure != null) {
            if (steps == 0) throw failure;
            log.warn("One document cannot be read; the others go on", failure);
        }
        return steps > 0;
    }

    /** Makes one table of contents, reads one section or finishes one document. */
    private boolean step() {
        // First, because the user is waiting for it.
        Optional<Long> unprepared = db.sql("select id from document where status = 'PREPARING' order by id limit 1")
                .query(Long.class).optional();
        if (unprepared.isPresent()) {
            prepare(unprepared.get());
            return true;
        }
        Optional<Long> next = db.sql("select id from document where status = 'READING' order by id limit 1")
                .query(Long.class).optional();
        if (next.isEmpty()) return false;
        db.sql("""
                select document_id, number, text, offsets, labels from document_section
                where document_id = :id and wanted and not read and not failed order by number limit 1""").param("id", next.get())
                .query((row, n) -> new Waiting(row.getLong(1), row.getInt(2), row.getString(3),
                        ints((Integer[]) row.getArray(4).getArray()), (String[]) row.getArray(5).getArray())).optional()
                .ifPresentOrElse(this::read, () -> finish(next.get()));
        return true;
    }

    private void prepare(long id) {
        Whole whole = Section.rejoin(db.sql("select text, offsets, labels from document_section where document_id = :id order by number")
                .param("id", id).query((row, n) -> new Section(row.getString(1), ints((Integer[]) row.getArray(2).getArray()),
                        (String[]) row.getArray(3).getArray())).list());
        List<Chapter> headings = db.sql("select position as start, title from document_heading where document_id = :id order by position")
                .param("id", id).query(Chapter.class).list();
        Contents contents;
        try {
            contents = chapters.make(whole.text(), headings);
        } catch (RuntimeException e) {
            if (worthWaiting(e)) throw e;
            log.warn("No table of contents for document {}", id, e);
            contents = new Contents("MODEL", List.of());
        }
        // One chapter then stands for all of it, so that the user is still asked before a long document is read.
        Contents made = contents.chapters().isEmpty()
                ? new Contents(contents.from(), List.of(new Chapter(0, "The whole document"))) : contents;
        transaction.executeWithoutResult(status -> {
            boolean still = db.sql("select id from document where id = :id and status = 'PREPARING' for update").param("id", id)
                    .query(Long.class).optional().isPresent();
            if (still) saveChapters(id, whole, made);   // else the user already wants all of it, or deleted it
        });
    }

    private void read(Waiting w) {
        Instant start = Instant.now();
        try {
            save(w, finder.find(new Section(w.text(), w.offsets(), w.labels())));
        } catch (RuntimeException e) {
            if (worthWaiting(e)) throw e;
            log.warn("Section {} of document {} could not be read", w.number(), w.documentId(), e);
            db.sql("update document_section set failed = true where document_id = :id and number = :number")
                    .param("id", w.documentId()).param("number", w.number()).update();
            return;
        }
        double seconds = Duration.between(start, Instant.now()).toMillis() / 1000.0;
        secondsPerSection = secondsPerSection == 0 ? seconds : secondsPerSection * 0.8 + seconds * 0.2;
    }

    /** The model being away is worth waiting for. Anything else, such as an answer that makes no sense, would happen again. */
    private static boolean worthWaiting(RuntimeException e) {
        return e instanceof ModelException && !(e.getCause() instanceof JacksonException);
    }

    private void save(Waiting w, List<Found> found) {
        transaction.executeWithoutResult(status -> {
            int still = db.sql("update document_section set read = true where document_id = :id and number = :number")
                    .param("id", w.documentId()).param("number", w.number()).update();
            if (still == 0) return;   // the document was deleted in the meantime
            for (Found f : found) {
                db.sql("""
                        insert into document_idea (document_id, title, statement, passage, locator, section, starts_at, ends_at)
                        values (:id, :title, :statement, :passage, :locator, :section, :start, :end)""")
                        .param("id", w.documentId()).param("title", f.title()).param("statement", f.statement())
                        .param("passage", f.passage().text()).param("locator", f.passage().locator())
                        .param("section", w.number())
                        .param("start", f.passage().start()).param("end", f.passage().end()).update();
            }
        });
    }

    /** Groups repeats and chooses the main ideas, now that all are known. */
    private void finish(long id) {
        List<Wording> ideas = db.sql("""
                select id, title || '. ' || statement as text from document_idea where document_id = :id order by section, id""")
                .param("id", id).query(Wording.class).list();
        Ranking ranking;
        try {
            ranking = finder.rank(ideas.stream().map(Wording::text).toList());
        } catch (RuntimeException e) {
            if (worthWaiting(e)) throw e;
            log.warn("No main ideas for document {}", id, e);   // the ideas are worth having without them
            ranking = new Ranking(IntStream.range(0, ideas.size()).toArray(), List.of());
        }
        int[] first = ranking.first();
        List<Integer> main = ranking.main();
        transaction.executeWithoutResult(status -> {
            db.sql("update document_idea set main_rank = null, same_as = null where document_id = :id").param("id", id).update();
            for (int i = 0; i < first.length; i++) {
                if (first[i] == i) continue;
                db.sql("update document_idea set same_as = :first where id = :id")
                        .param("first", ideas.get(first[i]).id()).param("id", ideas.get(i).id()).update();
            }
            for (int rank = 0; rank < main.size(); rank++) {
                db.sql("update document_idea set main_rank = :rank where id = :id")
                        .param("rank", rank + 1).param("id", ideas.get(main.get(rank)).id()).update();
            }
            // Not if the user asked in the meantime to try failed sections again.
            db.sql("""
                    update document set status = 'DONE' where id = :id
                      and not exists (select from document_section where document_id = :id and wanted and not read and not failed)""")
                    .param("id", id).update();
        });
    }

    private static int[] ints(Integer[] values) {
        return Arrays.stream(values).mapToInt(i -> i).toArray();
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }
}
