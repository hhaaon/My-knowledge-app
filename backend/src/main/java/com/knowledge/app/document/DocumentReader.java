package com.knowledge.app.document;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.TextNode;
import org.jsoup.parser.Parser;

/** Takes the text out of a file, with the page or chapter each piece is on. */
final class DocumentReader {
    /** The message is meant for the user. */
    static class UnreadableException extends RuntimeException {
        UnreadableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** @param label where to find the text again, such as a page; null when the file has no such places */
    record Part(String label, String text) {}
    record Content(String title, String author, List<Part> parts) {}

    /** Against small files made to unpack into enormous ones. */
    private static final int MAX_ENTRY = 50_000_000;
    /** Fewer letters than this on a page, on average, means that the pages are pictures. */
    private static final int MIN_LETTERS_PER_PAGE = 30;
    /** Page headers and footers are looked for in this many lines at the top and at the bottom. */
    private static final int EDGE = 3;
    private static final int MIN_REPEATS = 4;
    /** "(z-library.sk, 1lib.sk)" and the like, which download sites add to file names. */
    private static final Pattern SITE = Pattern.compile("\\s*[(\\[][^()\\[\\]]*(?i:z-?lib|1lib|pdfdrive|libgen|\\.(?:com|org|net|sk|vn))[^()\\[\\]]*[)\\]]");
    /** Those sites put the author before their own name. Elsewhere, brackets can hold anything, such as "(demo)". */
    private static final Pattern AUTHOR = Pattern.compile("^(.+?)\\s*\\(([^()]+)\\)$");
    private static final Pattern LINE_END_HYPHEN = Pattern.compile("([\\p{L}\\p{N}]+)([-\u2010\u00AD])\\n(\\p{Ll}[\\p{L}\\p{N}]*)");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");

    private DocumentReader() {}

    static Content read(Path file, String fileName) {
        int dot = fileName.lastIndexOf('.');
        String extension = dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
        try {
            Content content = switch (extension) {
                case "pdf" -> pdf(file);
                case "epub" -> epub(file);
                case "docx" -> word(file);
                case "txt", "md", "markdown" -> new Content(null, null,
                        List.of(new Part(null, clean(new String(Files.readAllBytes(file), StandardCharsets.UTF_8)))));
                case "azw", "azw3", "mobi" -> throw new UnreadableException(
                        "Kindle files cannot be read. Convert it to EPUB first, for example with the free program Calibre.", null);
                default -> throw new UnreadableException("Choose a PDF, EPUB, Word (.docx), text or Markdown file.", null);
            };
            if (content.parts().stream().allMatch(p -> p.text().isBlank())) {
                throw new UnreadableException("There is no text in this file.", null);
            }
            Matcher site = SITE.matcher(dot < 0 ? fileName : fileName.substring(0, dot));
            boolean fromSite = site.find();
            String name = site.replaceAll("").replace('_', ' ').replaceAll("\\s+", " ").strip();
            Matcher author = AUTHOR.matcher(name);
            boolean named = author.matches() && fromSite;
            String title = content.title() != null ? content.title() : named ? author.group(1) : name;
            return new Content(title.isBlank() ? "Untitled" : title,
                    content.author() != null ? content.author() : named ? author.group(2) : null, content.parts());
        } catch (InvalidPasswordException e) {
            throw new UnreadableException("This PDF is protected with a password.", e);
        } catch (UnreadableException e) {
            throw e;
        } catch (IOException | RuntimeException e) {   // damaged files go wrong in many ways
            throw new UnreadableException("This file cannot be read. It may be damaged.", e);
        }
    }

    private static Content pdf(Path file) throws IOException {
        List<String> pages = new ArrayList<>();
        try (PDDocument pdf = Loader.loadPDF(file.toFile())) {
            var stripper = new PDFTextStripper();
            stripper.setLineSeparator("\n");
            for (int page = 1; page <= pdf.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                pages.add(clean(stripper.getText(pdf)));
            }
        }
        long letters = pages.stream().flatMapToInt(String::codePoints).filter(Character::isLetter).count();
        if (letters < (long) MIN_LETTERS_PER_PAGE * pages.size()) {
            throw new UnreadableException("This PDF holds pictures of pages, not text, so it cannot be read. "
                    + "Look for another version of it, such as an EPUB.", null);
        }
        pages = withoutHeaders(pages);
        Set<String> words = pages.stream().flatMap(p -> WORD.matcher(p).results()).map(w -> w.group().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        List<Part> parts = new ArrayList<>();
        for (int i = 0; i < pages.size(); i++) {
            // Lines end where the paper did, which means nothing here.
            parts.add(new Part("PDF p. " + (i + 1), joinHyphens(pages.get(i), words).replaceAll("\\s+", " ").strip()));
        }
        return new Content(null, null, parts);
    }

    /** Drops lines that stand at the edge of several pages, or they end up in the middle of quoted sentences. */
    static List<String> withoutHeaders(List<String> pages) {
        Map<String, Integer> seen = new HashMap<>();
        List<List<String>> lines = pages.stream().map(p -> p.lines().filter(l -> !l.isBlank()).toList()).toList();
        for (List<String> page : lines) {
            Set<String> edge = new HashSet<>();
            for (int i = 0; i < page.size(); i++) if (atEdge(i, page.size())) edge.add(withoutNumbers(page.get(i)));
            edge.forEach(line -> seen.merge(line, 1, Integer::sum));
        }
        List<String> result = new ArrayList<>();
        for (List<String> page : lines) {
            var kept = new StringJoiner("\n");
            for (int i = 0; i < page.size(); i++) {
                String line = withoutNumbers(page.get(i));
                if (!atEdge(i, page.size()) || (!line.isEmpty() && seen.get(line) < MIN_REPEATS)) kept.add(page.get(i));
            }
            result.add(kept.toString());
        }
        return result;
    }

    private static boolean atEdge(int line, int lines) {
        return line < EDGE || line >= lines - EDGE;
    }

    private static String withoutNumbers(String line) {
        return line.replaceAll("[\\d\\s|–—-]+", " ").strip();
    }

    /** Joins a word split over two lines, but keeps the hyphen of a word like "well-known" that happened to end one. */
    private static String joinHyphens(String page, Set<String> words) {
        return LINE_END_HYPHEN.matcher(page).replaceAll(m -> {
            String joined = m.group(1) + m.group(3);
            boolean split = !m.group(2).equals("-") || words.contains(joined.toLowerCase(Locale.ROOT));
            return split ? joined : m.group(1) + "-" + m.group(3);
        });
    }

    private static Content epub(Path file) throws IOException {
        try (var zip = new ZipFile(file.toFile())) {
            Element root = xml(zip, "META-INF/container.xml").selectFirst("rootfile");
            if (root == null) throw new IOException("No package file");
            String packagePath = root.attr("full-path");
            Document book = xml(zip, packagePath);
            Map<String, String> files = new HashMap<>();
            book.select("manifest > item").forEach(i -> files.put(i.id(), i.attr("href")));
            List<Part> parts = new ArrayList<>();
            String chapter = null;
            for (Element item : book.select("spine > itemref")) {
                String href = files.get(item.attr("idref"));
                String path = href == null ? null : resolve(packagePath, href);
                if (path == null || zip.getEntry(path) == null) continue;
                Element body = Jsoup.parse(new String(bytes(zip, path), StandardCharsets.UTF_8)).body();
                Element heading = body.selectFirst("h1, h2, h3");
                if (heading != null && !heading.text().isBlank()) chapter = shorten(clean(heading.text()));
                body.select("script, style, sup").remove();
                // Line breaks in the file mean nothing; those of a page come from its elements.
                body.nodeStream(TextNode.class).toList().forEach(t -> t.text(t.getWholeText().replaceAll("\\s+", " ")));
                body.select("br, p, div, li, h1, h2, h3, h4, h5, h6, blockquote, tr").before("\n").after("\n");
                parts.add(new Part(chapter, clean(body.wholeText())));
            }
            String title = first(book, "dc|title, title");
            // Some converters write their own code there; the file name says more.
            if (title != null && title.matches("[0-9a-fA-F-]{16,}")) title = null;
            return new Content(title, first(book, "dc|creator, creator"), parts);
        } catch (ZipException e) {
            throw new UnreadableException("This is not a valid EPUB file.", e);
        }
    }

    private static Content word(Path file) throws IOException {
        try (var zip = new ZipFile(file.toFile())) {
            Document text = xml(zip, "word/document.xml");
            return new Content(null, null, List.of(new Part(null, clean(text.select("w|p").stream()
                    .map(p -> p.select("w|t, w|br, w|cr, w|tab").stream()
                            .map(e -> e.tagName().equals("w:t") ? e.wholeText() : " ").collect(Collectors.joining()))
                    .collect(Collectors.joining("\n"))))));
        } catch (ZipException e) {
            throw new UnreadableException("This is not a valid Word file. Older .doc files must be saved as .docx first.", e);
        }
    }

    private static Document xml(ZipFile zip, String path) throws IOException {
        return Jsoup.parse(new String(bytes(zip, path), StandardCharsets.UTF_8), "", Parser.xmlParser());
    }

    private static byte[] bytes(ZipFile zip, String path) throws IOException {
        ZipEntry entry = zip.getEntry(path);
        if (entry == null) throw new IOException("Missing " + path);
        try (var in = zip.getInputStream(entry)) {
            byte[] bytes = in.readNBytes(MAX_ENTRY + 1);
            if (bytes.length > MAX_ENTRY) throw new IOException("Too large: " + path);
            return bytes;
        }
    }

    /** Addresses inside a book are relative to its package file. */
    private static String resolve(String base, String href) {
        String path = URLDecoder.decode(href.replaceAll("#.*", "").replace("+", "%2B"), StandardCharsets.UTF_8);
        var steps = new ArrayDeque<String>();
        for (String step : (base.substring(0, base.lastIndexOf('/') + 1) + path).split("/")) {
            if (step.equals("..")) steps.pollLast();
            else if (!step.isEmpty() && !step.equals(".")) steps.add(step);
        }
        return String.join("/", steps);
    }

    private static String first(Document book, String selector) {
        Element found = book.selectFirst(selector);
        return found == null || found.text().isBlank() ? null : clean(found.text());
    }

    private static String shorten(String heading) {
        return heading.length() <= 80 ? heading : heading.substring(0, 80) + "…";
    }

    /** One way to write each letter, and no characters that cannot be seen or stored. */
    private static String clean(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFC)
                // Some Vietnamese PDFs hold the wrong letter for ư, which looks right only in their own font.
                .replace('ƣ', 'ư').replace('Ƣ', 'Ư')
                .replace("\r\n", "\n").replace('\r', '\n')
                .replaceAll("[\\p{Cc}\\p{Co}\\p{Cs}\uFEFF\u200B&&[^\\n\\t]]", "")
                .replaceAll("[\\p{Zs}\\t]+", " ").replaceAll(" ?\\n[ \\n]*", "\n").strip();
    }
}
