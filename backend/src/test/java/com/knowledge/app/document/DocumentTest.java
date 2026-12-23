package com.knowledge.app.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import com.jayway.jsonpath.JsonPath;
import com.knowledge.app.model.LocalModel;
import com.knowledge.app.model.LocalModel.ModelException;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** With a stand-in for the model. */
@SpringBootTest(properties = {
        "spring.datasource.url=${KNOWLEDGE_TEST_DB_URL:jdbc:postgresql://localhost:5433/knowledge_test}",
        "knowledge.speech.elevenlabs-key=test", "knowledge.speech.url=http://127.0.0.1:1",
        "knowledge.model.url=http://127.0.0.1:1", "knowledge.research.wikiquote=http://127.0.0.1:1"})
@ActiveProfiles("local")
@AutoConfigureMockMvc
class DocumentTest {
    private static final String STEPS = "Small steps add up when you repeat them.";
    private static final String REST = "Rest is part of the work, not a reward.";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired DocumentService service;
    @Autowired JsonMapper json;
    @MockitoBean LocalModel model;

    @BeforeEach
    void emptyTestDatabase() {
        assertThat(db.queryForObject("select current_database()", String.class)).endsWith("_test");
        TestAccount.only(db);
        TestAccount.empty(db, "document cascade");
        TestAccount.empty(db, "inbox_item cascade");
        // The same first letter means the same idea.
        when(model.embed(anyList())).thenAnswer(call -> call.<List<String>>getArgument(0).stream()
                .map(t -> t.startsWith("S") ? new float[] {1, 0} : new float[] {0, 1}).toList());
    }

    private void answers(String ideas) {
        // doAnswer, because when() would call a model that still throws.
        doAnswer(call -> json.readValue(ideas, call.<Class<?>>getArgument(3)))
                .when(model).ask(contains("pick out the principles"), any(), any(), any(), anyDouble(), anyInt());
    }

    private static MockHttpServletRequestBuilder upload(String name, String text) {
        return post("/api/documents").queryParam("name", name).contentType(DocumentController.FILE).content(text);
    }

    private int add(String text) throws Exception {
        return JsonPath.read(mvc.perform(upload("Habits.txt", text)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.id");
    }

    private String detail(int id) throws Exception {
        return mvc.perform(get("/api/documents/" + id)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    @Test
    void findsIdeasAndSendsOnlyChosenOnesToTheInbox() throws Exception {
        answers("""
                {"principles": [
                  {"title": "Small steps add up.", "statement": "Repeat them.", "passage": "%s"},
                  {"title": "Steps add up", "statement": "Over time.", "passage": "%s"},
                  {"title": "Rest while working", "statement": "It helps.", "passage": "%s"},
                  {"title": "Never give up", "statement": "Go on.", "passage": "A sentence that is not in there at all."}]}"""
                .formatted(STEPS, STEPS, REST));
        int id = add(STEPS + " " + REST);
        while (service.readNext()) { }

        String detail = detail(id);
        assertThat(JsonPath.<String>read(detail, "$.document.status")).isEqualTo("DONE");
        assertThat(JsonPath.<Integer>read(detail, "$.document.ideas")).isEqualTo(2);
        assertThat(JsonPath.<List<String>>read(detail, "$.ideas[*].title"))
                .containsExactly("Small steps add up", "Steps add up", "Rest while working");
        assertThat(JsonPath.<List<Integer>>read(detail, "$.ideas[*].main")).containsExactly(1, null, 2);
        List<Integer> ids = JsonPath.read(detail, "$.ideas[*].id");
        assertThat(JsonPath.<Integer>read(detail, "$.ideas[1].sameAs")).isEqualTo(ids.getFirst());
        assertThat(JsonPath.<Integer>read(detail, "$.document.read")).isOne();
        assertThat(db.queryForObject("select count(*) from inbox_item", Long.class)).isZero();
        mvc.perform(get("/api/documents/" + id + "/ideas/" + ids.getLast() + "/text"))
                .andExpect(jsonPath("$.before").value(STEPS + " ")).andExpect(jsonPath("$.after").value(""));

        mvc.perform(put("/api/documents/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\": \"Good habits\", \"author\": \"Ann\", \"type\": \"BOOK\"}")).andExpect(status().isNoContent());
        for (int count : new int[] {1, 0}) {
            mvc.perform(post("/api/documents/" + id + "/inbox").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("ideas", List.of(ids.getLast()))))).andExpect(jsonPath("$.count").value(count));
        }
        mvc.perform(get("/api/inbox")).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].text").value(REST)).andExpect(jsonPath("$[0].person").value("Ann"))
                .andExpect(jsonPath("$[0].source.title").value("Good habits"))
                .andExpect(jsonPath("$[0].principle.title").value("Rest while working"));

        mvc.perform(delete("/api/documents/" + id)).andExpect(status().isNoContent());
        mvc.perform(get("/api/documents/" + id)).andExpect(status().isNotFound());
        assertThat(db.queryForObject("select count(*) from document_section", Long.class)).isZero();
        assertThat(db.queryForObject("select count(*) from inbox_item", Long.class)).isOne();
    }

    @Test
    void showsEachPassageWhereItStands() throws Exception {
        answers("{\"principles\": [{\"title\": \"Small steps\", \"statement\": \"Repeat.\", \"passage\": \"" + STEPS + "\"}]}");
        // Exactly so much text that the passage starts the second section, and what stands before it ends the first.
        String other = "Something else is said here. ";
        int id = add(other.repeat(206) + STEPS + " " + other.repeat(100));
        while (service.readNext()) { }
        assertThat(db.queryForList("select section from document_idea", Integer.class)).containsExactly(2);
        assertThat(db.queryForList("select starts_at from document_idea", Integer.class)).containsExactly(0);

        int idea = JsonPath.read(detail(id), "$.ideas[0].id");
        assertThat(JsonPath.<Boolean>read(detail(id), "$.ideas[0].inText")).isTrue();
        String place = "/api/documents/" + id + "/ideas/" + idea + "/text";
        String around = mvc.perform(get(place)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String side = other.repeat(Section.AROUND / other.length());
        assertThat(JsonPath.<String>read(around, "$.before")).isEqualTo(side);
        assertThat(JsonPath.<String>read(around, "$.after")).isEqualTo(" " + side.strip());
        mvc.perform(get("/api/documents/" + (id + 1) + "/ideas/" + idea + "/text")).andExpect(status().isNotFound());

        // As left behind by earlier versions.
        db.execute("update document_idea set starts_at = null, ends_at = null");
        db.execute("delete from document_section");
        assertThat(JsonPath.<Boolean>read(detail(id), "$.ideas[0].inText")).isFalse();
        assertThat(JsonPath.<Integer>read(detail(id), "$.document.read")).isEqualTo(2);
        mvc.perform(get(place)).andExpect(status().isNotFound());
    }

    @Test
    void waitsForTheModelButNotForAnAnswerThatMakesNoSense() throws Exception {
        doThrow(new ModelException("Ollama is not running.", null))
                .when(model).ask(any(), any(), any(), any(), anyDouble(), anyInt());
        int id = add(STEPS);
        for (Instant end = Instant.now().plus(Duration.ofSeconds(10));
                JsonPath.read(detail(id), "$.problem") == null && Instant.now().isBefore(end); ) Thread.sleep(50);
        assertThat(JsonPath.<String>read(detail(id), "$.problem")).isEqualTo("Ollama is not running.");
        assertThat(JsonPath.<Integer>read(detail(id), "$.document.read")).isZero();

        JacksonException nonsense = assertThrows(JacksonException.class, () -> json.readTree("{"));
        doThrow(new ModelException("No sense.", nonsense)).when(model).ask(any(), any(), any(), any(), anyDouble(), anyInt());
        while (service.readNext()) { }
        assertThat(JsonPath.<Integer>read(detail(id), "$.document.failed")).isOne();

        answers("{\"principles\": [{\"title\": \"Small steps\", \"statement\": \"Repeat.\", \"passage\": \"" + STEPS + "\"}]}");
        mvc.perform(post("/api/documents/" + id + "/retry")).andExpect(status().isAccepted());
        while (service.readNext()) { }
        assertThat(JsonPath.<Integer>read(detail(id), "$.document.failed")).isZero();
        assertThat(JsonPath.<Integer>read(detail(id), "$.document.ideas")).isOne();
    }

    @Test
    void readsSectionsThatAreTriedAgainWhileItFinishes() throws Exception {
        answers("{\"principles\": [{\"title\": \"Small steps\", \"statement\": \"Repeat.\", \"passage\": \"" + STEPS + "\"}]}");
        JacksonException nonsense = assertThrows(JacksonException.class, () -> json.readTree("{"));
        var retried = new AtomicBoolean();
        doAnswer(call -> {
            if (!retried.get()) throw new ModelException("No sense.", nonsense);
            return json.readValue("{\"principles\": [{\"title\": \"Rest\", \"statement\": \"Sleep.\", \"passage\": \"" + REST + "\"}]}",
                    call.<Class<?>>getArgument(3));
        }).when(model).ask(contains("pick out the principles"), contains(REST), any(), any(), anyDouble(), anyInt());
        when(model.embed(anyList())).thenAnswer(call -> {
            if (!retried.getAndSet(true)) service.retry(db.queryForObject("select id from document", Long.class));
            return call.<List<String>>getArgument(0).stream().map(t -> t.startsWith("S") ? new float[] {1, 0} : new float[] {0, 1}).toList();
        });
        int id = add(STEPS + " Something else is said here.".repeat(300) + " " + REST);
        while (service.readNext()) { }

        String detail = detail(id);
        assertThat(JsonPath.<Integer>read(detail, "$.document.sections")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(detail, "$.document.read")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(detail, "$.document.failed")).isZero();
        assertThat(JsonPath.<String>read(detail, "$.document.status")).isEqualTo("DONE");
        assertThat(JsonPath.<List<String>>read(detail, "$.ideas[*].title")).containsExactly("Small steps", "Rest");
    }

    @Test
    void showsTheIdeasEvenIfTheyCannotBeRanked() throws Exception {
        answers("{\"principles\": [{\"title\": \"Small steps\", \"statement\": \"Repeat.\", \"passage\": \"" + STEPS + "\"}]}");
        when(model.embed(anyList())).thenThrow(new IllegalStateException("Unexpected"));
        int id = add(STEPS);
        while (service.readNext()) { }
        assertThat(JsonPath.<String>read(detail(id), "$.document.status")).isEqualTo("DONE");
        assertThat(JsonPath.<Integer>read(detail(id), "$.document.ideas")).isOne();
    }

    @Test
    void readsOnlyTheChosenChaptersAndMoreLater() throws Exception {
        answers("{\"principles\": [{\"title\": \"Small steps\", \"statement\": \"Repeat.\", \"passage\": \"" + STEPS + "\"}]}");
        String filler = "Something else is said here. ".repeat(300);
        String body = JsonPath.<Integer>read(mvc.perform(upload("Notes.md", "# One\n" + STEPS + " " + filler + "\n# Two\n" + STEPS + " " + filler
                + "\n# Three\n" + REST + " " + filler)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id").toString();
        int id = Integer.parseInt(body);
        while (service.readNext()) { }
        String detail = detail(id);
        assertThat(JsonPath.<String>read(detail, "$.document.status")).isEqualTo("CHOOSING");
        assertThat(JsonPath.<String>read(detail, "$.contents")).isEqualTo("FILE");
        assertThat(JsonPath.<List<String>>read(detail, "$.chapters[*].title")).containsExactly("One", "Two", "Three");
        assertThat(JsonPath.<List<Integer>>read(detail, "$.ideas")).isEmpty();

        read(id, "[]").andExpect(status().isBadRequest());
        read(id, "[2]").andExpect(status().isAccepted());
        while (service.readNext()) { }
        detail = detail(id);
        assertThat(JsonPath.<String>read(detail, "$.document.status")).isEqualTo("DONE");
        assertThat(JsonPath.<List<String>>read(detail, "$.chapters[*].status")).containsExactly("OPEN", "DONE", "OPEN");
        assertThat(JsonPath.<Integer>read(detail, "$.document.sections")).isEqualTo(JsonPath.<Integer>read(detail, "$.document.read")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(detail, "$.ideas.length()")).isOne();

        read(id, "null").andExpect(status().isAccepted());
        while (service.readNext()) { }
        detail = detail(id);
        assertThat(JsonPath.<List<String>>read(detail, "$.chapters[*].status")).containsOnly("DONE");
        assertThat(JsonPath.<Integer>read(detail, "$.ideas.length()")).isEqualTo(2);
        read(id + 1, "null").andExpect(status().isNotFound());
    }

    @Test
    void makesATableOfContentsUnlessTheUserDoesNotWait() throws Exception {
        answers("{\"principles\": []}");
        doAnswer(call -> json.readValue("{\"chapters\": [{\"start\": 1, \"title\": \"Beginnings\"}, {\"start\": 3, \"title\": \"Endings\"}]}",
                call.<Class<?>>getArgument(3))).when(model).ask(contains("has no headings"), any(), any(), any(), anyDouble(), anyInt());
        String text = "Something else is said here. ".repeat(900);
        int id = add(text);
        while (service.readNext()) { }
        assertThat(JsonPath.<String>read(detail(id), "$.contents")).isEqualTo("MODEL");
        assertThat(JsonPath.<List<String>>read(detail(id), "$.chapters[*].title")).containsExactly("Beginnings", "Endings");
        assertThat(db.queryForObject("select string_agg(text, '' order by number) from document_section", String.class).strip()).isEqualTo(text.strip());

        // Impatient, or without the model.
        TestAccount.empty(db, "document cascade");
        doThrow(new ModelException("Ollama is not running.", null)).when(model).ask(any(), any(), any(), any(), anyDouble(), anyInt());
        int other = add(text);
        assertThat(JsonPath.<String>read(detail(other), "$.document.status")).isEqualTo("PREPARING");
        read(other, "[1]").andExpect(status().isConflict());
        read(other, "null").andExpect(status().isAccepted());
        assertThat(JsonPath.<String>read(detail(other), "$.document.status")).isEqualTo("READING");
        assertThat(JsonPath.<Integer>read(detail(other), "$.document.sections")).isGreaterThan(3);
    }

    private org.springframework.test.web.servlet.ResultActions read(int id, String chapters) throws Exception {
        return mvc.perform(post("/api/documents/" + id + "/read").contentType(MediaType.APPLICATION_JSON).content("{\"chapters\": " + chapters + "}"));
    }

    @Test
    void refusesOtherFilesAndFormsFromOtherWebsites() throws Exception {
        mvc.perform(upload("book.azw3", "x")).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail", containsString("EPUB")));
        // All that a website can send without asking first, which includes no type at all.
        var untyped = post("/api/documents").queryParam("name", "a.txt").content(STEPS);
        mvc.perform(untyped).andExpect(status().isUnsupportedMediaType());
        for (String type : List.of("text/plain", "multipart/form-data", "application/x-www-form-urlencoded", "application/octet-stream")) {
            mvc.perform(post("/api/documents").queryParam("name", "a.txt").contentType(type).content(STEPS))
                    .andExpect(status().isUnsupportedMediaType());
        }
        assertThat(db.queryForObject("select count(*) from document", Long.class)).isZero();
    }
}
