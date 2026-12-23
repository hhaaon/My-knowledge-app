package com.knowledge.app.research;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.knowledge.app.model.LocalModel;
import com.knowledge.app.research.PersonResearcher.Candidate;
import com.knowledge.app.research.PersonResearcher.ResearchException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Runs against local stand-ins for Wikipedia, Wikiquote and Ollama. */
class WikipediaResearcherTest {
    private static final JsonMapper JSON = new JsonMapper();
    private static final String ARTICLE = """
            Ann Lee is an *author*.
            She studies habits.
            == Ideas ==
            Lee argues that small actions, repeated daily, shape character.""";
    private static final String QUOTES = """
            == Quotes ==
            === Book A (2019) ===
            You become – what you repeat!
            == Misattributed ==
            Fortune favours the bold ones.""";

    private final List<String> asked = new ArrayList<>();
    private Object wikipedia = page(ARTICLE);
    private Object points = Map.of("points", List.of(
            Map.of("evidence", "Lee argues that small actions, repeated daily, shape character.", "point", "She believes small habits form character."),
            Map.of("evidence", "Lee won the Nobel Prize in Literature in 2020.", "point", "She won a Nobel Prize.")));
    private int ollamaStatus = 200;
    private HttpServer server;
    private WikipediaResearcher researcher;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        answer("/wikipedia", () -> wikipedia, () -> 200);
        answer("/wikiquote", () -> page(QUOTES), () -> 200);
        answer("/api/chat", () -> Map.of("message", Map.of("content", JSON.writeValueAsString(points))), () -> ollamaStatus);
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        researcher = new WikipediaResearcher(url + "/wikipedia", url + "/wikiquote", "test/1",
                new KeyPoints(new LocalModel(url, "test-model", "test-embedding", JSON)));
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void keepsOnlyPointsFoundInTheArticleAndLooksUpQuotes() {
        var progress = new ArrayList<String>();
        String profile = researcher.research("Ann Lee", List.of("You become what you repeat",
                "Fortune favours the bold ones", "I never said this one"), progress::add);

        assertThat(profile).startsWith("Ann Lee is an \\*author\\*.\n\nShe studies habits.\n\n")
                .contains("She believes small habits form character.").doesNotContain("Nobel")
                .contains("“You become what you repeat”: on Wikiquote under **Quotes › Book A (2019)**")
                .contains("“Fortune favours the bold ones”: on Wikiquote under **Misattributed**")
                .contains("“I never said this one”: not found")
                .contains("<https://en.wikipedia.org/wiki/Ann_Lee>", "CC BY-SA 4.0");
        assertThat(progress).singleElement().asString().contains("She studies habits.").doesNotContain("Key points");
        assertThat(asked).anyMatch(r -> r.contains("test-model") && r.contains("\"think\":false"));
    }

    @Test
    void keepsTheArticleWhenTheModelIsMissing() {
        ollamaStatus = 404;
        assertThat(researcher.research("Ann Lee", List.of(), p -> {})).contains("She studies habits.")
                .contains("test-model is not installed").contains("CC BY-SA");
    }

    @Test
    void listsCandidatesInOrderWithoutDisambiguationPages() {
        wikipedia = Map.of("query", Map.of("pages", List.of(
                Map.of("title", "Ann Lee (actor)", "index", 3, "description", "American actor"),
                Map.of("title", "Ann Lee", "index", 1, "pageprops", Map.of("disambiguation", "")),
                Map.of("title", "Ann Lee (author)", "index", 2))));
        assertThat(researcher.search("Ann & Lee"))
                .containsExactly(new Candidate("Ann Lee (author)", ""), new Candidate("Ann Lee (actor)", "American actor"));
        assertThat(asked).singleElement().asString().endsWith("gsrsearch=Ann & Lee");

        wikipedia = Map.of("batchcomplete", true);
        assertThat(researcher.search("Nobody")).isEmpty();
    }

    @Test
    void reportsAMissingArticle() {
        wikipedia = Map.of("query", Map.of("pages", List.of(Map.of("title", "X", "missing", true))));
        assertThatThrownBy(() -> researcher.research("X", List.of(), p -> {}))
                .isInstanceOf(ResearchException.class).hasMessageContaining("no article called X");
    }

    private interface Body { Object get(); }
    private interface Status { int get(); }

    private void answer(String path, Body body, Status status) {
        server.createContext(path, exchange -> {
            String sent = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String query = exchange.getRequestURI().getRawQuery();
            asked.add(sent + (query == null ? "" : URLDecoder.decode(query, StandardCharsets.UTF_8)));
            byte[] bytes = JSON.writeValueAsBytes(body.get());
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status.get(), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
    }

    private static Object page(String extract) {
        return Map.of("query", Map.of("pages", List.of(Map.of("title", "Ann Lee", "extract", extract))));
    }
}
