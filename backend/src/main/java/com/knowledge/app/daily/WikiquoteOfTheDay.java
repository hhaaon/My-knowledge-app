package com.knowledge.app.daily;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriUtils;
import tools.jackson.databind.JsonNode;

/**
 * Wikiquote's quote of the day. Some are a page long, so then the same date in the latest earlier year with a short
 * one is used. All years come in one request, because Wikimedia refuses several in a row.
 */
@Component
class WikiquoteOfTheDay {
    record Quote(String text, String person, String url) {}

    private static final Logger log = LoggerFactory.getLogger(WikiquoteOfTheDay.class);
    private static final String PAGE = "Wikiquote:Quote of the day/";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH);
    /** Before this, the pages had no fixed form. */
    private static final int FIRST_YEAR = 2012;
    private static final int MIN_LENGTH = 20;
    private static final int MAX_LENGTH = 280;
    private static final Pattern TEMPLATE =
            Pattern.compile("\\|\\s*quote\\s*=(.*?)\\|\\s*author\\s*=([^|}]*)", Pattern.DOTALL);

    private final RestClient http;
    private final String wikiquote;
    private LocalDate day;
    private Quote quote;

    WikiquoteOfTheDay(@Value("${knowledge.research.wikiquote}") String wikiquote,
                      @Value("${knowledge.research.user-agent}") String userAgent) {
        this.wikiquote = wikiquote;
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofSeconds(8));
        http = RestClient.builder().requestFactory(factory).defaultHeader("User-Agent", userAgent).build();
    }

    /** Asked for once a day, then remembered. */
    synchronized Quote on(LocalDate date) {
        if (!date.equals(day)) {
            quote = find(date);
            day = date;
        }
        return quote;
    }

    private Quote find(LocalDate date) {
        // 29 February becomes the 28th in other years.
        var titles = IntStream.iterate(date.getYear(), y -> y >= FIRST_YEAR, y -> y - 1)
                .mapToObj(y -> PAGE + date.withYear(y).format(DATE)).distinct().toList();
        Map<String, String> pages = new HashMap<>();
        try {
            JsonNode answer = http.get().uri(wikiquote + "?action=query&format=json&formatversion=2&prop=revisions"
                            + "&rvprop=content&rvslots=main&titles={titles}", String.join("|", titles))
                    .retrieve().body(JsonNode.class);
            for (JsonNode page : answer.path("query").path("pages")) {
                pages.put(page.path("title").asString(""),
                        page.path("revisions").path(0).path("slots").path("main").path("content").asString(""));
            }
        } catch (RestClientException e) {
            log.warn("No quote of the day from Wikiquote: {}", e.getMessage());
            throw unavailable("Wikiquote could not be reached. Check the PC's internet connection, or try again in a minute.");
        }
        return titles.stream().map(t -> parse(pages.getOrDefault(t, ""))).flatMap(Optional::stream).findFirst()
                .orElseThrow(() -> unavailable("Wikiquote has no short quote for today."));
    }

    /** Empty if the page has no quote in the usual form, or one that is too long or too short. */
    static Optional<Quote> parse(String page) {
        Matcher found = TEMPLATE.matcher(page.replaceAll("(?s)<!--.*?-->", ""));
        if (!found.find()) return Optional.empty();
        String text = plain(found.group(1));
        String person = plain(found.group(2)).replace('\n', ' ');
        // Signs left over mean something here was not understood.
        if (person.isEmpty() || (text + person).matches("(?s).*(\\[\\[|]]|\\{\\{|}}|<|>).*")) return Optional.empty();
        if (text.length() < MIN_LENGTH || text.length() > MAX_LENGTH) return Optional.empty();
        return Optional.of(new Quote(text, person,
                "https://en.wikiquote.org/wiki/" + UriUtils.encodePathSegment(person.replace(' ', '_'), "UTF-8")));
    }

    private static String plain(String wikitext) {
        String text = wikitext
                .replaceAll("(?i)\\[\\[(File|Image):[^\\[\\]]*]]", "")
                .replaceAll("\\[\\[(?:[^\\[\\]|]*\\|)?([^\\[\\]|]*)]]", "$1")
                .replaceAll("'{2,}", "")
                .replaceAll("(?i)<br\\s*/?>|</?p>", "\n")
                .replaceAll("(?i)</?(small|big|i|b|center|poem)>", "");
        return HtmlUtils.htmlUnescape(text).replace('\u00a0', ' ').lines().map(l -> l.strip().replaceAll("\\s+", " "))
                .filter(l -> !l.isEmpty()).collect(Collectors.joining("\n"));
    }

    private static ResponseStatusException unavailable(String reason) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, reason);
    }
}
