package com.knowledge.app.advice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;

import com.knowledge.app.matching.LibrarySearch;
import com.knowledge.app.advice.Internet.InternetException;
import com.knowledge.app.advice.Internet.Passage;
import com.knowledge.app.matching.LibrarySearch.Idea;
import com.knowledge.app.matching.LibrarySearch.Match;
import com.knowledge.app.matching.LibrarySearch.Quote;
import com.knowledge.app.model.LocalModel;
import com.knowledge.app.model.LocalModel.ModelException;
import com.knowledge.app.account.TestAccount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

/** With stand-ins for the models and the internet. */
@SpringBootTest(properties = {
        "spring.datasource.url=${KNOWLEDGE_TEST_DB_URL:jdbc:postgresql://localhost:5433/knowledge_test}",
        "knowledge.speech.elevenlabs-key=test", "knowledge.speech.url=http://127.0.0.1:1", "knowledge.advice.tavily-key=",
        "knowledge.research.wikiquote=http://127.0.0.1:1", "knowledge.pictures.folder=target/no-pictures"})
@ActiveProfiles("local")
@AutoConfigureMockMvc
class AdviceTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired LibrarySearch library;
    @MockitoBean LocalModel model;
    @MockitoBean Internet internet;

    private long rest;
    private long ruin;

    @BeforeEach
    void twoPrinciples() {
        assertThat(db.queryForObject("select current_database()", String.class)).endsWith("_test");
        TestAccount.only(db);
        TestAccount.empty(db, "category, person, tag, source, principle, principle_tag, inbox_item, expression, embedding cascade");
        when(model.embeddingModel()).thenReturn("test-embedding");
        library.prepare();   // forgets what earlier tests left in memory
        rest = principle("Rest is part of the work");
        ruin = principle("Avoid ruin");
        db.update("insert into expression (principle_id, text, created_at) values (?, 'Stay in the game.', now())", ruin);
        when(internet.name()).thenReturn("Wikipedia");
        // Texts about risk point one way, all others the other way.
        when(model.embed(any())).thenAnswer(call -> call.<List<String>>getArgument(0).stream()
                .map(t -> t.matches("(?s).*(risk|game).*") ? new float[] {1, 0} : new float[] {0, 1}).toList());
        doAnswer(call -> {
            Consumer<String> out = call.getArgument(4);
            out.accept("Be careful ");
            out.accept("[1].");
            return null;
        }).when(model).stream(any(), any(), anyDouble(), anyInt(), any());
    }

    private long principle(String title) {
        return db.queryForObject("insert into principle (title, statement, created_at, updated_at) "
                + "values (?, '', now(), now()) returning id", Long.class, title);
    }

    private void plan(String kind, String query) {
        doAnswer(call -> new JsonMapper().readValue("""
                {"themes": ["risk"], "kind": "%s", "query": "%s"}""".formatted(kind, query), call.<Class<?>>getArgument(3)))
                .when(model).ask(any(), any(), any(), any(), anyDouble(), anyInt());
    }

    private String ask(String question, String earlier, boolean online) throws Exception {
        MvcResult started = mvc.perform(post("/api/advice").contentType(MediaType.APPLICATION_JSON).content("""
                {"question": "%s", "earlier": %s, "internet": %s}""".formatted(question, earlier, online)))
                .andExpect(request().asyncStarted()).andReturn();
        return mvc.perform(asyncDispatch(started)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String notes() {
        ArgumentCaptor<String> input = ArgumentCaptor.forClass(String.class);
        verify(model).stream(any(), input.capture(), anyDouble(), anyInt(), any());
        return input.getValue();
    }

    @Test
    void answersFromTheClosestIdeaAndStoresNothing() throws Exception {
        plan("LIFE", "");
        String answer = ask("Is a cafe a risk?", "[]", true);
        // Found through its quote, because the title says nothing about a game.
        assertThat(answer).contains("\"number\":1,\"principleId\":" + ruin).contains("Be careful ").contains("\"type\":\"done\"");
        assertThat(notes()).contains("[1] library: Avoid ruin.").contains("\"Stay in the game.\"");
        verify(internet, never()).search(any(), any());
        assertThat(db.queryForObject("select count(*) from inbox_item", Long.class)).isZero();
        // Only the library's own texts: two principles and a quote.
        assertThat(db.queryForObject("select count(*) from embedding", Long.class)).isEqualTo(3);
    }

    @Test
    void healthQuestionsUseTheInternetAndNeverThePrinciples() throws Exception {
        plan("HEALTH_OR_LAW", "headache");
        when(internet.search("headache", "Is this risk?")).thenReturn(List.of(new Passage("Headache", "https://x.org/h", "Pain.")));
        assertThat(ask("Is this risk?", "[]", true)).contains("https://x.org/h").contains("“headache”").doesNotContain("Avoid ruin");
        assertThat(notes()).contains("[1] internet, \"Headache\": Pain.").contains("do not mention the library");
    }

    @Test
    void saysWhenFactsAreNotChecked() throws Exception {
        plan("WORLD", "tap repair");
        assertThat(ask("How do I fix a tap?", "[]", false)).contains("turned off");
        verify(internet, never()).search(any(), any());
        when(internet.search(any(), any())).thenThrow(new InternetException(null));
        assertThat(ask("How do I fix a tap?", "[]", true)).contains("could not be searched").contains("Be careful");
    }

    @Test
    void understandsFollowUpsWithoutTheirOldNumbers() throws Exception {
        plan("LIFE", "");
        ask("And if it fails?", "[{\"question\": \"Open a cafe?\", \"answer\": \"Wait [4], then test [1, 2].\"}]", true);
        assertThat(notes()).contains("Question: Open a cafe?\nAnswer: Wait, then test.");
        verify(model).embed(argThat(texts -> texts.getFirst().equals("Open a cafe? And if it fails?")));
    }

    @Test
    void explainsAMissingModelAndRefusesEmptyQuestions() throws Exception {
        ModelException off = mock();
        when(off.getMessage()).thenReturn("Ollama is not running.");
        doThrow(off).when(model).ask(any(), any(), any(), any(), anyDouble(), anyInt());
        assertThat(ask("Why?", "[]", true)).contains("\"type\":\"error\"").contains("Ollama is not running.").doesNotContain("done");
        mvc.perform(post("/api/advice").contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\": \" \", \"earlier\": [], \"internet\": true}")).andExpect(status().isBadRequest());
    }

    @Test
    void noticesWordsGivenToTheWrongPerson() {
        var early = new Match(new Idea(1, "Ship early", "", "", List.of(new Quote("Version one is a question.", "Dan"))), 1);
        var control = new Match(new Idea(2, "Control", "", "", List.of(new Quote("Row your own boat.", "Ann"))), 1);
        var ideas = List.of(early, control);
        assertThat(Adviser.misattributed("Start small, as Ann says [1]. Dan calls it \"a question\" [1].", ideas)).containsExactly("Ann");
        assertThat(Adviser.misattributed("Ann said \"Row your own boat.\" [2]\nKeep going [1, 2].", ideas)).isEmpty();
    }

    @Test
    void showsThePrinciplesClosestToAnIdea() throws Exception {
        String idea = """
                {"texts": ["Never take a risk that ends it all", " "], "except": %s}""";
        mvc.perform(post("/api/matches").contentType(MediaType.APPLICATION_JSON).content(idea.formatted("null")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.byMeaning").value(true))
                .andExpect(jsonPath("$.principles.length()").value(2))
                .andExpect(jsonPath("$.principles[0].id").value(ruin))
                .andExpect(jsonPath("$.principles[0].quote.text").value("Stay in the game."))
                .andExpect(jsonPath("$.principles[1].quote").isEmpty());
        mvc.perform(post("/api/matches").contentType(MediaType.APPLICATION_JSON).content(idea.formatted(ruin)))
                .andExpect(jsonPath("$.principles.length()").value(1)).andExpect(jsonPath("$.principles[0].id").value(rest));
        // The idea itself is not kept: only the library's two principles and a quote.
        assertThat(db.queryForObject("select count(*) from embedding", Long.class)).isEqualTo(3);
        mvc.perform(post("/api/matches").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/matches").contentType(MediaType.APPLICATION_JSON).content("{\"texts\": [\" \"]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.principles").isEmpty());
    }

    @Test
    void saysWhenSomePrinciplesAreTooNewToBeCompared() throws Exception {
        for (int i = 0; i < 40; i++) principle("New idea " + i);
        long latest = principle("Another risk");
        String idea = "{\"texts\": [\"A risk\"]}";
        // 32 texts are prepared at once, of 43 principles and a quote.
        mvc.perform(post("/api/matches").contentType(MediaType.APPLICATION_JSON).content(idea)).andExpect(status().isOk())
                .andExpect(jsonPath("$.waiting").value(12)).andExpect(jsonPath("$.principles[0].id").value(ruin));
        library.prepare();
        mvc.perform(post("/api/matches").contentType(MediaType.APPLICATION_JSON).content(idea))
                .andExpect(jsonPath("$.waiting").value(0))
                .andExpect(jsonPath("$.principles[?(@.id == " + latest + ")]").isNotEmpty());
    }

    @Test
    void comparesAnIdeaByWordsWhenTheModelIsOff() throws Exception {
        principle("The work of others");
        ModelException off = mock();
        doThrow(off).when(model).embed(any());
        mvc.perform(post("/api/matches").contentType(MediaType.APPLICATION_JSON)
                .content("{\"texts\": [\"Work needs a rest\"]}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.byMeaning").value(false)).andExpect(jsonPath("$.principles[0].id").value(rest))
                .andExpect(jsonPath("$.principles.length()").value(2));   // "Avoid ruin" shares no word
    }

    @Test
    void comparesWordsWithoutTheSearchModelAndForgetsDeletedTexts() {
        library.prepare();
        assertThat(db.queryForObject("select count(*) from embedding", Long.class)).isEqualTo(3);
        db.update("delete from principle where id = ?", ruin);
        library.prepare();
        assertThat(db.queryForObject("select count(*) from embedding", Long.class)).isEqualTo(1);

        principle("Ship early");
        ModelException missing = mock();
        doThrow(missing).when(model).embed(any());
        assertThat(library.find("How much rest?", List.of("work")).getFirst().idea().id()).isEqualTo(rest);
    }
}
