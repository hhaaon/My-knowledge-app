package com.knowledge.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

import com.jayway.jsonpath.JsonPath;
import com.knowledge.app.research.PersonResearcher;
import com.knowledge.app.account.TestAccount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The "local" profile supplies the password. What is set here always wins over it, so no real key is ever used. */
@SpringBootTest(properties = {
        "spring.datasource.url=${KNOWLEDGE_TEST_DB_URL:jdbc:postgresql://localhost:5433/knowledge_test}",
        "knowledge.allowed-host=pc.example.ts.net", "knowledge.connected-apps=http://localhost:3000",
        "knowledge.speech.elevenlabs-key=test", "knowledge.speech.url=http://127.0.0.1:1",
        "knowledge.speech.recordings=target/test-recordings",
        "knowledge.model.url=http://127.0.0.1:1", "knowledge.pictures.folder=target/no-pictures",
        "knowledge.research.wikiquote=http://127.0.0.1:1"})
@ActiveProfiles("local")
@AutoConfigureMockMvc
class ApiTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    /** Never the real one: it needs the internet and Ollama. */
    @MockitoBean PersonResearcher researcher;

    @BeforeEach
    void emptyTestDatabase() {
        assertThat(db.queryForObject("select current_database()", String.class)).endsWith("_test");
        TestAccount.only(db);
        TestAccount.empty(db, "category, person, tag, source, principle, principle_tag, principle_connection, "
                + "inbox_item, expression, person_profile, daily_quote, principle_picture, embedding");
    }

    @Test
    void threeVersionsOfOneIdeaStayOnePrinciple() throws Exception {
        int first = capture("You become what you repeat");
        int principle = read(send(post("/api/inbox/" + first + "/file"), """
                {"newPrinciple": {"title": "Habits compound", "statement": "Small actions add up", "category": "Growth",
                                  "tags": ["habits", "Habits", " "]},
                 "expression": {"text": "You become what you repeat", "person": "Ann",
                                "source": {"type": "BOOK", "title": "Book A"}, "locator": "p. 12"},
                 "markDone": true}""").andExpect(status().isOk()), "$.principleId");
        for (String person : new String[] {"Ben", "Cy"}) {
            int item = capture("Version by " + person);
            send(post("/api/inbox/" + item + "/file"), """
                    {"principleId": %d, "expression": {"text": "Version by %s", "person": "%s"}, "markDone": true}"""
                    .formatted(principle, person, person)).andExpect(status().isOk());
        }

        mvc.perform(get("/api/principles")).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].expressionCount").value(3))
                .andExpect(jsonPath("$[0].people", contains("Ann", "Ben", "Cy")))
                .andExpect(jsonPath("$[0].category").value("Growth"))
                .andExpect(jsonPath("$[0].tags", contains("habits")));
        mvc.perform(get("/api/principles/" + principle))
                .andExpect(jsonPath("$.expressions[*].person", contains("Ann", "Ben", "Cy")))
                .andExpect(jsonPath("$.expressions[0].source.title").value("Book A"));
        mvc.perform(get("/api/people")).andExpect(jsonPath("$[*].principleCount", contains(1, 1, 1)));
        int ben = read(mvc.perform(get("/api/people")), "$[1].id");
        mvc.perform(get("/api/people/" + ben)).andExpect(jsonPath("$.principles", hasSize(1)))
                .andExpect(jsonPath("$.principles[0].expressions[*].text", contains("Version by Ben")));
        mvc.perform(get("/api/inbox")).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/api/inbox?status=DONE")).andExpect(jsonPath("$", hasSize(3)));
    }

    @Test
    void oneItemCanBeFiledTwiceAndKeepsItsText() throws Exception {
        int item = capture("Idea one. Idea two.");
        for (String idea : new String[] {"one", "two"}) {
            send(post("/api/inbox/" + item + "/file"), """
                    {"newPrinciple": {"title": "%s"}, "expression": {"text": "Idea %s."}}""".formatted(idea, idea))
                    .andExpect(status().isOk());
        }
        mvc.perform(get("/api/principles")).andExpect(jsonPath("$", hasSize(2)));
        mvc.perform(get("/api/inbox/" + item)).andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.text").value("Idea one. Idea two."));
    }

    @Test
    void mergingLosesNoText() throws Exception {
        int keep = principle("Habits compound", "Small actions add up", "Growth", "habits");
        int gone = principle("Repeat it daily", "You are what you repeat", "Life", "daily");
        int third = principle("Start small", "", "", "small");
        int fourth = principle("Be patient", "", "", "time");
        send(post("/api/principles/" + keep + "/expressions"), "{\"text\": \"One percent\", \"person\": \"Ann\"}");
        send(post("/api/principles/" + gone + "/expressions"), """
                {"text": "Excellence is a habit", "person": "Ben", "comment": "Mine", "locator": "p. 3",
                 "source": {"type": "BOOK", "title": "Book B"}}""");
        for (Object[] c : new Object[][] {{keep, third, "first reason"}, {third, gone, "second reason"},
                {gone, fourth, "takes time"}, {gone, keep, "nearly the same"}}) {
            send(put("/api/connections/" + c[0] + "/" + c[1]), "{\"note\": \"" + c[2] + "\"}").andExpect(status().isNoContent());
        }
        db.update("insert into principle_picture (principle_id, status, jpeg) values (?, 'DONE', 'x'::bytea)", gone);

        send(post("/api/principles/" + keep + "/merge"), "{\"other\": " + gone + "}").andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Habits compound")).andExpect(jsonPath("$.category").value("Growth"))
                .andExpect(jsonPath("$.tags", contains("daily", "habits")))
                .andExpect(jsonPath("$.expressions[*].text", contains("One percent", "Excellence is a habit",
                        "Repeat it daily\n\nYou are what you repeat")))
                .andExpect(jsonPath("$.expressions[1].person").value("Ben"))
                .andExpect(jsonPath("$.expressions[1].comment").value("Mine"))
                .andExpect(jsonPath("$.expressions[1].source.title").value("Book B"))
                .andExpect(jsonPath("$.expressions[2].comment", containsString("nearly the same")));
        mvc.perform(get("/api/principles/" + gone)).andExpect(status().isNotFound());
        mvc.perform(get("/api/connections")).andExpect(jsonPath("$", hasSize(2)));
        assertThat(db.queryForList("select note from principle_connection where a_id = ? order by b_id", String.class, keep))
                .containsExactly("first reason\nsecond reason", "takes time");
        assertThat(db.queryForList("select principle_id from principle_picture", Integer.class)).containsExactly(keep);

        // A principle without a category takes over the other one's; the higher id can be the one that stays.
        send(post("/api/principles/" + third + "/merge"), "{\"other\": " + keep + "}").andExpect(status().isOk())
                .andExpect(jsonPath("$.category").value("Growth")).andExpect(jsonPath("$.expressions", hasSize(4)));
    }

    @Test
    void aFailedMergeChangesNothing() throws Exception {
        int one = principle("One", "", "", "a");
        send(post("/api/principles/" + one + "/merge"), "{\"other\": " + one + "}").andExpect(status().isBadRequest());
        send(post("/api/principles/" + one + "/merge"), "{\"other\": 999999}").andExpect(status().isNotFound());
        send(post("/api/principles/999999/merge"), "{\"other\": " + one + "}").andExpect(status().isNotFound());
        send(post("/api/principles/" + one + "/merge"), "{}").andExpect(status().isBadRequest());
        mvc.perform(get("/api/principles/" + one)).andExpect(jsonPath("$.expressions", hasSize(0)));
    }

    private int principle(String title, String statement, String category, String tag) throws Exception {
        return read(send(post("/api/principles"), """
                {"title": "%s", "statement": "%s", "category": "%s", "tags": ["%s"]}""".formatted(title, statement, category, tag))
                .andExpect(status().isCreated()), "$.id");
    }

    @Test
    void failedFilingSavesNothing() throws Exception {
        int item = capture("Text");
        send(post("/api/inbox/" + item + "/file"), """
                {"principleId": 999999, "expression": {"text": "Text", "person": "Ann"}, "markDone": true}""")
                .andExpect(status().isNotFound());
        send(post("/api/inbox/" + item + "/file"), """
                {"expression": {"text": "Text"}}""").andExpect(status().isBadRequest());
        mvc.perform(get("/api/people")).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/api/inbox")).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void peopleAndSourcesAreReusedIgnoringCase() throws Exception {
        int principle = principle("P", "", null);
        for (String name : new String[] {"Ann Lee", " ann lee "}) {
            send(post("/api/principles/" + principle + "/expressions"), """
                    {"text": "x", "person": "%s", "source": {"type": "VIDEO", "title": "Talk", "url": "https://a.example/1"}}"""
                    .formatted(name)).andExpect(status().isCreated());
        }
        mvc.perform(get("/api/people")).andExpect(jsonPath("$[*].name", contains("Ann Lee")));
        mvc.perform(get("/api/sources")).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void searchMatchesWordFormsInExpressionsAndFilters() throws Exception {
        int a = principle("Repetition", "Daily habits matter", "Growth");
        principle("Saving", "Spend less", "Money");
        send(post("/api/principles/" + a + "/expressions"), "{\"text\": \"He was running every morning\"}");

        for (String q : new String[] {"habit", "run", "repet"}) {
            mvc.perform(get("/api/principles").param("q", q))
                    .andExpect(jsonPath("$[*].title", contains("Repetition")));
        }
        int money = read(mvc.perform(get("/api/categories")), "$[1].id");
        mvc.perform(get("/api/principles?categoryId=" + money)).andExpect(jsonPath("$[*].title", contains("Saving")));

        mvc.perform(delete("/api/categories/" + money)).andExpect(status().isNoContent());
        mvc.perform(get("/api/principles?q=saving")).andExpect(jsonPath("$[0].category").isEmpty());
    }

    @Test
    void editsAndDeletes() throws Exception {
        int p = principle("Old", "", "Growth");
        send(post("/api/principles/" + p + "/expressions"), "{\"text\": \"first\"}");
        int e = read(mvc.perform(get("/api/principles/" + p)), "$.expressions[0].id");
        send(put("/api/expressions/" + e), "{\"text\": \"second\", \"person\": \"Ann\"}")
                .andExpect(status().isNoContent());
        send(put("/api/principles/" + p), "{\"title\": \"New\", \"tags\": [\"t\"]}")
                .andExpect(jsonPath("$.title").value("New")).andExpect(jsonPath("$.category").isEmpty())
                .andExpect(jsonPath("$.expressions[0].text").value("second"));
        mvc.perform(get("/api/principles?tag=T")).andExpect(jsonPath("$", hasSize(1)));

        mvc.perform(delete("/api/principles/" + p)).andExpect(status().isNoContent());
        assertThat(db.queryForObject("select count(*) from expression", Long.class)).isZero();
    }

    @Test
    void peopleLeaveWithTheirLastQuote() throws Exception {
        int p = principle("P", "", null);
        int q = principle("Q", "", null);
        for (int principle : new int[] {p, p, q}) {
            send(post("/api/principles/" + principle + "/expressions"), "{\"text\": \"x\", \"person\": \"Ann\"}");
        }
        send(post("/api/principles/" + q + "/expressions"), "{\"text\": \"y\", \"person\": \"Ben\"}");
        db.update("insert into person_profile (person_id, status, updated_at) select id, 'DONE', now() from person");
        int first = read(mvc.perform(get("/api/principles/" + p)), "$.expressions[0].id");
        int second = read(mvc.perform(get("/api/principles/" + p)), "$.expressions[1].id");

        // Ann still has quotes, also after one goes to somebody else.
        mvc.perform(delete("/api/expressions/" + first)).andExpect(status().isNoContent());
        send(put("/api/expressions/" + second), "{\"text\": \"x\", \"person\": \"Cy\"}").andExpect(status().isNoContent());
        mvc.perform(get("/api/people")).andExpect(jsonPath("$[*].name", contains("Ann", "Ben", "Cy")));

        send(put("/api/expressions/" + second), "{\"text\": \"x\", \"person\": \"Dee\"}").andExpect(status().isNoContent());
        mvc.perform(get("/api/people")).andExpect(jsonPath("$[*].name", contains("Ann", "Ben", "Dee")));
        mvc.perform(delete("/api/principles/" + q)).andExpect(status().isNoContent());
        mvc.perform(get("/api/people")).andExpect(jsonPath("$[*].name", contains("Dee")));
        mvc.perform(delete("/api/expressions/" + second)).andExpect(status().isNoContent());
        mvc.perform(get("/api/people")).andExpect(jsonPath("$", hasSize(0)));
        assertThat(db.queryForObject("select count(*) from person_profile", Long.class)).isZero();
    }

    @Test
    void connectionsHaveNoDirectionAndGoWithTheirPrinciple() throws Exception {
        int a = principle("A", "", null);
        int b = principle("B", "", null);
        send(put("/api/connections/" + b + "/" + a), "{\"note\": \" first \"}").andExpect(status().isNoContent());
        send(put("/api/connections/" + a + "/" + b), "{\"note\": \"second\"}").andExpect(status().isNoContent());
        mvc.perform(get("/api/connections")).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].a").value(a)).andExpect(jsonPath("$[0].b").value(b))
                .andExpect(jsonPath("$[0].note").value("second"));

        send(put("/api/connections/" + a + "/" + a), "{}").andExpect(status().isBadRequest());
        send(put("/api/connections/" + a + "/999999"), "{}").andExpect(status().isNotFound());

        mvc.perform(delete("/api/connections/" + b + "/" + a)).andExpect(status().isNoContent());
        mvc.perform(get("/api/connections")).andExpect(jsonPath("$", hasSize(0)));
        send(put("/api/connections/" + a + "/" + b), "{}").andExpect(status().isNoContent());
        mvc.perform(delete("/api/principles/" + b)).andExpect(status().isNoContent());
        mvc.perform(get("/api/connections")).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void readsAsPlainTextAndFailsClearlyWithoutElevenLabs() throws Exception {
        int p = principle("Why?", "Ask **twice**. See [this](https://a.example/x_y).", null);
        send(post("/api/principles/" + p + "/expressions"), "{\"text\": \"- snake_case and _stress_\", \"person\": \"Ann\"}");
        int e = read(mvc.perform(get("/api/principles/" + p)), "$.expressions[0].id");

        mvc.perform(get("/api/speech/principle/" + p + "/text"))
                .andExpect(jsonPath("$.text").value("Why?\n\nAsk twice. See this."));
        mvc.perform(get("/api/speech/expression/" + e + "/text"))
                .andExpect(jsonPath("$.text").value("Ann.\n\nsnake_case and stress"));
        mvc.perform(get("/api/speech/profile/1/text")).andExpect(status().isNotFound());
        mvc.perform(get("/api/speech/other/1/text")).andExpect(status().isNotFound());
        mvc.perform(get("/api/speech/principle/" + p)).andExpect(status().isServiceUnavailable());
    }

    @Test
    void theDailyQuoteStaysAllDayAndEveryQuoteHasItsTurn() throws Exception {
        mvc.perform(get("/api/daily")).andExpect(status().isNoContent());
        mvc.perform(get("/api/daily/world")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail", containsString("Wikiquote could not be reached")));

        int principle = principle("Habits compound", "", null);
        for (String text : new String[] {"one", "two", "three"}) {
            send(post("/api/principles/" + principle + "/expressions"), """
                    {"text": "%s", "person": "Ann"}""".formatted(text)).andExpect(status().is2xxSuccessful());
        }
        List<Integer> shown = new java.util.ArrayList<>();
        for (int day = 0; day < 4; day++) {
            int id = read(mvc.perform(get("/api/daily")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.person").value("Ann"))
                    .andExpect(jsonPath("$.principle").value("Habits compound")), "$.expressionId");
            mvc.perform(get("/api/daily")).andExpect(jsonPath("$.expressionId").value(id));
            shown.add(id);
            // A night passes. In two steps, because the days must stay unique at every moment.
            db.update("update daily_quote set day = day - 1001");
            db.update("update daily_quote set day = day + 1000");
        }
        assertThat(shown.subList(0, 3)).doesNotHaveDuplicates();
        assertThat(shown.get(3)).isEqualTo(shown.get(0));

        // Deleting today's quote brings another one at once.
        int today = read(mvc.perform(get("/api/daily")), "$.expressionId");
        mvc.perform(delete("/api/expressions/" + today)).andExpect(status().isNoContent());
        int other = read(mvc.perform(get("/api/daily")).andExpect(status().isOk()), "$.expressionId");
        assertThat(other).isNotEqualTo(today);
    }

    @Test
    void suggestionsFailClearlyWithoutOllama() throws Exception {
        send(post("/api/suggestions"), "{\"text\": \"A quote\"}").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value(containsString("Ollama is not running")));
        send(post("/api/suggestions"), "{\"text\": \" \"}").andExpect(status().isBadRequest());

        int one = read(send(post("/api/principles"), "{\"title\": \"One\"}"), "$.id");
        String suggestions = "/api/principles/" + one + "/connection-suggestions";
        mvc.perform(post(suggestions)).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        send(post("/api/principles"), "{\"title\": \"Two\"}");
        mvc.perform(post(suggestions)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value(containsString("You can still connect ideas yourself")));
        mvc.perform(post("/api/principles/999999/connection-suggestions")).andExpect(status().isNotFound());
    }

    @Test
    void resendingACaptureStoresItOnce() throws Exception {
        String json = "{\"text\": \"From phone\", \"clientId\": \"6f1c1f0e-3a55-4d0e-9d3b-0d8a5b6c7d8e\"}";
        int first = read(send(post("/api/inbox"), json), "$.id");
        assertThat(read(send(post("/api/inbox"), json), "$.id")).isEqualTo(first);
        mvc.perform(get("/api/inbox")).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void anotherAppCanSendWhatItKnowsAboutAnIdea() throws Exception {
        int item = read(send(post("/api/inbox"), """
                {"text": "The obstacle is the way.", "person": "Ann", "comment": "Like chapter 1", "locator": "p. 42",
                 "source": {"type": "BOOK", "title": " Book A ", "url": "https://a.example/book"},
                 "principle": {"title": "Use obstacles"}}""").andExpect(status().isCreated()), "$.id");
        mvc.perform(get("/api/inbox/" + item)).andExpect(jsonPath("$.comment").value("Like chapter 1"))
                .andExpect(jsonPath("$.locator").value("p. 42")).andExpect(jsonPath("$.source.title").value("Book A"))
                .andExpect(jsonPath("$.source.type").value("BOOK")).andExpect(jsonPath("$.principle.title").value("Use obstacles"));
        // Proposed only: nothing reaches the library before the user files it.
        mvc.perform(get("/api/principles")).andExpect(jsonPath("$", hasSize(0)));
        send(post("/api/inbox"), "{\"text\": \"x\", \"source\": {\"type\": \"BOOK\"}}").andExpect(status().isBadRequest());
    }

    @Test
    void onlyChosenAppsMaySendFromTheirPages() throws Exception {
        String idea = "{\"text\": \"From a book app\"}";
        send(post("/api/inbox").header("Origin", "http://localhost:3000"), idea).andExpect(status().isCreated())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"));
        send(post("/api/inbox").header("Origin", "https://evil.example"), idea).andExpect(status().isForbidden());
        mvc.perform(get("/api/inbox").header("Origin", "http://localhost:3000")).andExpect(status().isForbidden());
        mvc.perform(get("/api/principles").header("Origin", "http://localhost:3000"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
        // The phone's own page, whose HTTPS arrives here as HTTP.
        send(post("/api/inbox").header("Origin", "https://pc.example.ts.net")
                .with(r -> { r.setServerName("pc.example.ts.net"); return r; }), idea).andExpect(status().isCreated());
    }

    @Test
    void aSharedLinkNeedsNoText() throws Exception {
        send(post("/api/inbox"), "{\"url\": \"https://a.example/1\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.text").value("https://a.example/1"));
        send(post("/api/inbox"), "{\"text\": \"https://a.example/2\"}")
                .andExpect(jsonPath("$.url").value("https://a.example/2"));
        send(post("/api/inbox"), "{\"text\": \"see https://a.example/3\"}")
                .andExpect(jsonPath("$.url").isEmpty());
    }

    @Test
    void allowsOnlyTheConfiguredExtraHost() throws Exception {
        mvc.perform(get("/api/principles").with(r -> { r.setServerName("pc.example.ts.net"); return r; }))
                .andExpect(status().isOk());
        mvc.perform(get("/api/principles").with(r -> { r.setServerName("other.example.ts.net"); return r; }))
                .andExpect(status().isForbidden());
    }

    @Test
    void researchRunsOnceInTheBackgroundAndKeepsTheOldProfileOnFailure() throws Exception {
        int principle = principle("P", "", null);
        send(post("/api/principles/" + principle + "/expressions"), """
                {"text": "Wise words", "person": "Ann", "comment": "private",
                 "source": {"type": "BOOK", "title": "Book A"}}""");
        String profile = "/api/people/" + read(mvc.perform(get("/api/people")), "$[0].id") + "/profile";
        mvc.perform(get(profile)).andExpect(jsonPath("$.status").value("NONE"));

        String choice = "{\"title\": \"Ann (author)\"}";
        var release = new CountDownLatch(1);
        when(researcher.search("Ann")).thenReturn(List.of(new PersonResearcher.Candidate("Ann (author)", "writer")));
        mvc.perform(get(profile + "/candidates")).andExpect(jsonPath("$[0].title").value("Ann (author)"));
        when(researcher.research(any(), any(), any())).thenAnswer(call -> {
                    call.<Consumer<String>>getArgument(2).accept("Part");
                    release.await();
                    return "About Ann";
                })
                .thenThrow(new PersonResearcher.ResearchException("No access", null));
        send(post(profile), choice).andExpect(status().isAccepted());
        send(post(profile), choice).andExpect(status().isAccepted());
        for (int i = 0; i < 100 && read(profile).contains("null,\"error"); i++) Thread.sleep(20);
        mvc.perform(get(profile)).andExpect(jsonPath("$.status").value("RUNNING"))
                .andExpect(jsonPath("$.summary").value("Part"));
        release.countDown();
        awaitStatus(profile, "DONE").andExpect(jsonPath("$.summary").value("About Ann"));
        verify(researcher, times(1)).research(eq("Ann (author)"), eq(List.of("Wise words")), any());

        send(post(profile), choice).andExpect(status().isAccepted());
        awaitStatus(profile, "FAILED").andExpect(jsonPath("$.summary").value("About Ann"))
                .andExpect(jsonPath("$.error").value("No access"));

        mvc.perform(delete(profile)).andExpect(status().isNoContent());
        mvc.perform(get(profile)).andExpect(jsonPath("$.status").value("NONE"));
        send(post("/api/people/999999/profile"), choice).andExpect(status().isNotFound());
    }

    private String read(String path) throws Exception {
        return mvc.perform(get(path)).andReturn().getResponse().getContentAsString();
    }

    private ResultActions awaitStatus(String profile, String status) throws Exception {
        for (int i = 0; i < 100; i++) {
            ResultActions result = mvc.perform(get(profile));
            if (result.andReturn().getResponse().getContentAsString().contains("\"" + status + "\"")) return result;
            Thread.sleep(50);
        }
        throw new AssertionError("Status never became " + status);
    }

    @Test
    void rejectsBadInputAndForeignHosts() throws Exception {
        send(post("/api/inbox"), "{\"text\": \"  \"}").andExpect(status().isBadRequest());
        send(post("/api/inbox"), "{\"text\": \"x\", \"url\": \"javascript:alert(1)\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("url must start with http")));
        mvc.perform(get("/api/principles").with(r -> { r.setServerName("evil.example"); return r; }))
                .andExpect(status().isForbidden());

        principle("P", "", "One");
        principle("Q", "", "Two");
        int one = read(mvc.perform(get("/api/categories")), "$[0].id");
        send(put("/api/categories/" + one), "{\"name\": \"two\"}").andExpect(status().isConflict());
    }

    private int capture(String text) throws Exception {
        return read(send(post("/api/inbox"), "{\"text\": \"" + text + "\"}").andExpect(status().isCreated()), "$.id");
    }

    private int principle(String title, String statement, String category) throws Exception {
        String json = "{\"title\": \"%s\", \"statement\": \"%s\", \"category\": %s}"
                .formatted(title, statement, category == null ? "null" : "\"" + category + "\"");
        return read(send(post("/api/principles"), json).andExpect(status().isCreated()), "$.id");
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String json) throws Exception {
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static int read(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }
}
