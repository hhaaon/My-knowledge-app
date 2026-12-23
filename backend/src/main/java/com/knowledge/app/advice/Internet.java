package com.knowledge.app.advice;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.knowledge.app.matching.LibrarySearch;
import com.knowledge.app.matching.Words;
import com.knowledge.app.account.CurrentAccount;
import com.knowledge.app.matching.TextVectors;
import com.knowledge.app.model.LocalModel;
import com.knowledge.app.model.LocalModel.ModelException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriUtils;
import tools.jackson.databind.JsonNode;

/** Looks up facts. Only a few search words leave the PC, never the question or anything from the library. */
@Component
class Internet {
    record Passage(String title, String url, String text) {}
    static class InternetException extends RuntimeException {
        InternetException(Throwable cause) {
            super(cause);
        }
    }

    private static final Logger log = LoggerFactory.getLogger(Internet.class);
    private static final int PASSAGES = 5;
    /** Comparing by meaning takes about half a second for each on the processor. */
    private static final int COMPARED = 9;
    private static final int LENGTH = 600;
    private static final int MIN_LENGTH = 80;

    private final RestClient http;
    private final String wikipedia;
    private final String tavily;
    private final String tavilyKey;
    private final LocalModel model;

    Internet(@Value("${knowledge.research.wikipedia}") String wikipedia,
             @Value("${knowledge.research.user-agent}") String userAgent,
             @Value("${knowledge.advice.tavily-url}") String tavily, @Value("${knowledge.advice.tavily-key}") String tavilyKey,
             LocalModel model) {
        this.wikipedia = wikipedia;
        this.tavily = tavily;
        this.tavilyKey = tavilyKey.strip();
        this.model = model;
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofSeconds(12));
        http = RestClient.builder().requestFactory(factory).defaultHeader("User-Agent", userAgent).build();
    }

    /** The key is the owner's, who pays for what goes beyond its free share. */
    private boolean usesTheWeb() {
        return !tavilyKey.isEmpty() && CurrentAccount.isOwner();
    }

    String name() {
        return usesTheWeb() ? "the web" : "Wikipedia";
    }

    /** @param question stays on the PC; it only helps to choose the passages */
    List<Passage> search(String query, String question) {
        if (usesTheWeb()) {
            try {
                return web(query);
            } catch (RestClientException e) {
                log.warn("Searching the web failed, using Wikipedia: {}", e.getClass().getSimpleName());
            }
        }
        try {
            return encyclopedia(query, question);
        } catch (RestClientException e) {
            throw new InternetException(e);
        }
    }

    private List<Passage> web(String query) {
        JsonNode answer = http.post().uri(tavily + "/search").header("Authorization", "Bearer " + tavilyKey)
                .body(Map.of("query", query, "max_results", PASSAGES)).retrieve().body(JsonNode.class);
        List<Passage> found = new ArrayList<>();
        for (JsonNode page : answer.path("results")) {
            String url = page.path("url").asString("");
            if (!url.matches("https?://.*")) continue;
            found.add(new Passage(page.path("title").asString(url), url,
                    LibrarySearch.shorten(page.path("content").asString("").replaceAll("\\[\\.\\.\\.]|[#*|]+", " "), LENGTH)));
        }
        return found;
    }

    /** The beginnings of three articles and the best parts of the first. Two requests, because Wikimedia refuses bursts. */
    private List<Passage> encyclopedia(String query, String question) {
        List<JsonNode> pages = new ArrayList<>();
        pages("&generator=search&gsrlimit=3&prop=extracts&exintro=1&explaintext=1&exlimit=3&gsrsearch={value}", query)
                .forEach(pages::add);
        pages.sort(Comparator.comparingInt(p -> p.path("index").asInt()));
        if (pages.isEmpty()) return List.of();

        List<Passage> found = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JsonNode page : pages) add(found, seen, page.path("title").asString(), page.path("extract").asString(""), 1);
        int beginnings = found.size();

        String title = pages.getFirst().path("title").asString();
        List<Passage> parts = new ArrayList<>();
        for (JsonNode page : pages("&prop=extracts&explaintext=1&titles={value}", title)) {
            String article = page.path("extract").asString("")
                    .split("\\n=+ (See also|References|Notes|External links|Further reading) ")[0];
            for (String paragraph : article.split("\n")) {
                if (paragraph.length() >= MIN_LENGTH && !paragraph.startsWith("=")) add(parts, seen, title, paragraph, 0);
            }
        }
        Set<String> words = Words.of(query + " " + question);
        parts.stream().sorted(Comparator.comparingLong((Passage p) -> Words.shared(words, p.text())).reversed())
                .limit(COMPARED - beginnings).forEach(found::add);
        return closest(found, question + " " + query);
    }

    private List<Passage> closest(List<Passage> passages, String question) {
        try {
            List<String> texts = new ArrayList<>(List.of(question));
            passages.forEach(p -> texts.add(p.title() + ": " + p.text()));
            List<float[]> vectors = model.embed(texts);
            record Ranked(Passage passage, double closeness) {}
            List<Ranked> ranked = new ArrayList<>();
            for (int i = 0; i < passages.size(); i++) {
                ranked.add(new Ranked(passages.get(i), TextVectors.similarity(vectors.getFirst(), vectors.get(i + 1))));
            }
            return ranked.stream().sorted(Comparator.comparingDouble(Ranked::closeness).reversed())
                    .limit(PASSAGES).map(Ranked::passage).toList();
        } catch (ModelException e) {
            return passages.stream().limit(PASSAGES).toList();
        }
    }

    private static void add(List<Passage> list, Set<String> seen, String title, String text, int minLength) {
        String shortened = LibrarySearch.shorten(text, LENGTH);
        // The article repeats its own beginning.
        if (shortened.length() < minLength || !seen.add(shortened.substring(0, Math.min(60, shortened.length())))) return;
        list.add(new Passage(title, "https://en.wikipedia.org/wiki/"
                + UriUtils.encodePathSegment(title.replace(' ', '_'), "UTF-8"), shortened));
    }

    private JsonNode pages(String query, String value) {
        try {
            return request(query, value);
        } catch (HttpClientErrorException.TooManyRequests e) {
            try {
                Thread.sleep(2000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw e;
            }
            return request(query, value);
        }
    }

    private JsonNode request(String query, String value) {
        return http.get().uri(wikipedia + "?action=query&format=json&formatversion=2&redirects=1" + query, value)
                .retrieve().body(JsonNode.class).path("query").path("pages");
    }
}
