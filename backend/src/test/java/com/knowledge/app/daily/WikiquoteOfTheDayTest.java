package com.knowledge.app.daily;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.knowledge.app.daily.WikiquoteOfTheDay.Quote;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

class WikiquoteOfTheDayTest {
    @Test
    void readsBothFormsOfThePageAsPlainText() {
        assertThat(WikiquoteOfTheDay.parse("""
                {{Wikiquote:Quote of the day/Template
                 | image1 = A.jpg
                 | quote = <!-- x <br/> --> Any [[talented]] person can make [[Falsehood|unreality]] ''believable''&nbsp;&amp; more.
                 | author = Kenneth Rexroth
                }}""")).contains(new Quote("Any talented person can make unreality believable & more.", "Kenneth Rexroth",
                "https://en.wikiquote.org/wiki/Kenneth_Rexroth"));
        assertThat(WikiquoteOfTheDay.parse("""
                {| style="x" | [[File:B.jpg|2px]] | {{quote of the day | quote = [[File:Monad.svg|11px]]<br />\
                <p> I am only one,<br>but still I am one.</p> | author = [[Edward Hale]] }} | |}""").orElseThrow().text())
                .isEqualTo("I am only one,\nbut still I am one.");
    }

    @Test
    void leavesOutWhatIsTooLongOrNotUnderstood() {
        String page = "{{quote of the day | quote = %s | author = Ann }}";
        assertThat(WikiquoteOfTheDay.parse(page.formatted("long ".repeat(100)))).isEmpty();
        assertThat(WikiquoteOfTheDay.parse(page.formatted("A quote with a {{template}} inside it"))).isEmpty();
        assertThat(WikiquoteOfTheDay.parse(page.formatted("<!-- a comment that is never closed"))).isEmpty();
        assertThat(WikiquoteOfTheDay.parse("Free text. ~ [[Ann]] ~")).isEmpty();
    }

    @Test
    void asksOnceADayAndUsesTheLatestYearWithAShortQuote() throws Exception {
        List<String> asked = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            asked.add(URLDecoder.decode(exchange.getRequestURI().getRawQuery(), StandardCharsets.UTF_8));
            byte[] body = new JsonMapper().writeValueAsBytes(Map.of("query", Map.of("pages", List.of(
                    page("February 28, 2026", "Words from the year 2026"), page("February 28, 2027", "Words from the year 2027"),
                    page("February 29, 2028", "long ".repeat(100))))));
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(asked.size() > 1 ? 429 : 200, body.length);
            try (var out = exchange.getResponseBody()) { out.write(body); }
        });
        server.start();
        try {
            var wikiquote = new WikiquoteOfTheDay("http://127.0.0.1:" + server.getAddress().getPort() + "/", "test/1");
            LocalDate day = LocalDate.of(2028, 2, 29);
            assertThat(wikiquote.on(day).text()).isEqualTo("Words from the year 2027");
            assertThat(wikiquote.on(day).text()).isEqualTo("Words from the year 2027");
            assertThat(asked).hasSize(1);
            assertThat(asked.getFirst()).contains("Quote of the day/February 29, 2028|", "February 28, 2013|", "February 29, 2012");

            assertThatThrownBy(() -> wikiquote.on(day.plusDays(1))).isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("could not be reached");
        } finally {
            server.stop(0);
        }
    }

    private static Map<String, Object> page(String date, String quote) {
        return Map.of("title", "Wikiquote:Quote of the day/" + date, "revisions", List.of(Map.of("slots", Map.of("main",
                Map.of("content", "{{quote of the day | quote = " + quote + " | author = Ann }}")))));
    }
}
