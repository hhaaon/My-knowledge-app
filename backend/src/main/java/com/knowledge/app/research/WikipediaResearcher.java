package com.knowledge.app.research;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.knowledge.app.research.KeyPoints.Point;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriUtils;
import tools.jackson.databind.JsonNode;

/** Free sources only: Wikipedia for the facts, Wikiquote for the quotes, a model on this PC for the key points. */
@Component
class WikipediaResearcher implements PersonResearcher {
    private static final Logger log = LoggerFactory.getLogger(WikipediaResearcher.class);
    private static final int INTRO_LENGTH = 1200;
    /** What fits in the model's context together with its answer. */
    private static final int ARTICLE_LENGTH = 10_000;
    private static final int MIN_EVIDENCE = 20;
    private static final int MIN_QUOTE = 12;
    private static final Pattern HEADING = Pattern.compile("^(=+)\\s*(.*?)\\s*=+$");

    private final RestClient http;
    private final String wikipedia;
    private final String wikiquote;
    private final KeyPoints keyPoints;

    WikipediaResearcher(@Value("${knowledge.research.wikipedia}") String wikipedia,
                        @Value("${knowledge.research.wikiquote}") String wikiquote,
                        @Value("${knowledge.research.user-agent}") String userAgent, KeyPoints keyPoints) {
        this.wikipedia = wikipedia;
        this.wikiquote = wikiquote;
        this.keyPoints = keyPoints;
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofSeconds(8));
        http = RestClient.builder().requestFactory(factory).defaultHeader("User-Agent", userAgent).build();
    }

    @Override
    public List<Candidate> search(String name) {
        record Hit(int index, Candidate candidate) {}
        List<Hit> hits = new ArrayList<>();
        for (JsonNode page : pages(wikipedia, "&generator=search&gsrlimit=8&prop=description%7Cpageprops"
                + "&ppprop=disambiguation&gsrsearch={value}", name)) {
            if (page.path("pageprops").has("disambiguation")) continue;
            hits.add(new Hit(page.path("index").asInt(),
                    new Candidate(page.path("title").asString(), page.path("description").asString(""))));
        }
        return hits.stream().sorted(Comparator.comparingInt(Hit::index)).map(Hit::candidate).toList();
    }

    @Override
    public String research(String title, List<String> quotes, Consumer<String> progress) {
        String article = article(wikipedia, title);
        if (article.isBlank()) throw new ResearchException("Wikipedia has no article called " + title + ".", null);

        String about = intro(article) + "\n\n" + savedQuotes(title, quotes);
        String credit = credit(title);
        progress.accept(about + credit);

        try {
            List<Point> points = supported(keyPoints.of(title, shorten(article, ARTICLE_LENGTH)), article);
            if (points.isEmpty()) return about + credit;
            var text = new StringBuilder("### Key points\n\n");
            points.forEach(p -> text.append("- ").append(escape(p.point())).append("  \n  From the article: “")
                    .append(escape(p.evidence())).append("”\n"));
            return about + text + "\n" + credit;
        } catch (ResearchException e) {
            // The article alone is still worth having.
            log.warn("No key points: {}", e.getMessage(), e.getCause());
            return about + "*No key points: " + escape(e.getMessage()) + "*\n\n" + credit;
        }
    }

    /** Keeps only points whose evidence really is in the article, because small models invent things. */
    static List<Point> supported(List<Point> points, String article) {
        String text = normalize(article);
        return points.stream()
                .filter(p -> p.point() != null && !p.point().isBlank() && p.evidence() != null)
                .filter(p -> normalize(p.evidence()).length() >= MIN_EVIDENCE && text.contains(normalize(p.evidence())))
                .toList();
    }

    /** The Wikiquote heading a quote appears under, or null. */
    static String findQuote(String quote, String page) {
        String wanted = normalize(quote);
        if (wanted.length() < MIN_QUOTE) return null;
        List<String> path = new ArrayList<>();
        for (String line : page.split("\n")) {
            Matcher heading = HEADING.matcher(line.strip());
            if (heading.matches()) {
                int depth = Math.max(0, heading.group(1).length() - 2);
                while (path.size() > depth) path.removeLast();
                path.add(heading.group(2));
            } else if (normalize(line).contains(wanted)) {
                return path.isEmpty() ? "Quotes" : String.join(" › ", path);
            }
        }
        return null;
    }

    private String savedQuotes(String title, List<String> quotes) {
        if (quotes.isEmpty()) return "";
        String page;
        try {
            page = article(wikiquote, title);
        } catch (ResearchException e) {
            log.warn("Wikiquote was not available", e);
            return "";
        }
        var text = new StringBuilder("### Your saved quotes\n\n");
        for (String quote : quotes) {
            String place = findQuote(quote, page);
            text.append("- “").append(escape(shorten(quote.replaceAll("\\s+", " "), 100))).append("”: ")
                    .append(place == null ? "not found word for word on Wikiquote, which proves nothing either way"
                            : "on Wikiquote under **" + escape(place) + "**").append('\n');
        }
        return text.append('\n').toString();
    }

    private String credit(String title) {
        String path = UriUtils.encodePathSegment(title.replace(' ', '_'), "UTF-8");
        return """
                ### Sources

                - [Wikipedia: %1$s](<https://en.wikipedia.org/wiki/%2$s>)
                - [Wikiquote: %1$s](<https://en.wikiquote.org/wiki/%2$s>)

                Text from Wikipedia, shortened, under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/)."""
                .formatted(escape(title), path);
    }

    /** Whole paragraphs from before the first heading; at least one. */
    private static String intro(String article) {
        var text = new StringBuilder();
        for (String paragraph : article.split("\n")) {
            if (HEADING.matcher(paragraph.strip()).matches()) break;
            if (paragraph.isBlank()) continue;
            if (!text.isEmpty() && text.length() + paragraph.length() > INTRO_LENGTH) break;
            text.append(text.isEmpty() ? "" : "\n\n").append(escape(paragraph.strip()));
        }
        return text.toString();
    }

    private String article(String site, String title) {
        for (JsonNode page : pages(site, "&prop=extracts&explaintext=1&titles={value}", title)) {
            return page.path("extract").asString("");
        }
        return "";
    }

    private JsonNode pages(String site, String query, String value) {
        try {
            JsonNode answer = http.get()
                    .uri(site + "?action=query&format=json&formatversion=2&redirects=1" + query.replace("%7C", "|"), value)
                    .retrieve().body(JsonNode.class);
            return answer.path("query").path("pages");
        } catch (RestClientException e) {
            throw new ResearchException("Wikipedia could not be reached. Check the PC's internet connection.", e);
        }
    }

    private static String normalize(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }

    private static String shorten(String text, int length) {
        return text.length() <= length ? text : text.substring(0, length) + "…";
    }

    private static String escape(String text) {
        return text.replaceAll("([\\\\\\[\\]`*_<>#|~])", "\\\\$1");
    }
}
