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
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineNode;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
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
    /** @param offset where it starts in the text of the part */
    record Mark(int part, int offset, String title) {}
    /** @param chapters the table of contents of the file, or empty
     *  @param lines short lines, in a long document without a table of contents
     *  @param headings those of them that look like headings */
    record Content(String title, String author, List<Part> parts, List<Mark> chapters, List<Mark> lines, List<Mark> headings) {
        Content(String title, String author, List<Part> parts) {
            this(title, author, parts, List.of(), List.of(), List.of());
        }

        boolean isLong() {
            return parts.stream().mapToInt(p -> p.text().length()).sum() > LONG;
        }
    }
    /** A line of a PDF page. */
    private record Line(String text, float size) {}

    /** Shorter documents are read as a whole, without a choice of chapters. */
    static final int LONG = 3 * Section.LENGTH;
    private static final int MAX_HEADING = 90;
    /** How much larger than the rest a line is printed when it is a heading. */
    private static final double LARGER = 1.12;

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
                case "txt" -> new Content(null, null, List.of(new Part(null, plain(file))));
                case "md", "markdown" -> markdown(plain(file));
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
            Content whole = new Content(title.isBlank() ? "Untitled" : title,
                    content.author() != null ? content.author() : named ? author.group(2) : null, content.parts(),
                    content.chapters(), content.lines(), content.headings());
            // A PDF brings its own, because only it knows how large they are printed.
            if (!whole.chapters().isEmpty() || !whole.headings().isEmpty() || !whole.isLong()) return whole;
            return withHeadings(whole, extension.equals("txt") ? standingAlone(file) : null);
        } catch (InvalidPasswordException e) {
            throw new UnreadableException("This PDF is protected with a password.", e);
        } catch (UnreadableException e) {
            throw e;
        } catch (IOException | RuntimeException e) {   // damaged files go wrong in many ways
            throw new UnreadableException("This file cannot be read. It may be damaged.", e);
        }
    }

    private static String plain(Path file) throws IOException {
        return clean(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
    }

    private static Content markdown(String text) {
        List<Mark> marks = new ArrayList<>();
        List<Integer> levels = new ArrayList<>();
        boolean code = false;
        for (Matcher line = Pattern.compile("(?m)^(?:(```)|(#{1,6}) +(.+?)[ #]*$)").matcher(text); line.find(); ) {
            if (line.group(1) != null) code = !code;
            else if (!code) {
                levels.add(line.group(2).length());
                marks.add(new Mark(0, line.start(), line.group(3).replaceAll("[*_`]|\\[\\[|]]", "")));
            }
        }
        return new Content(null, null, List.of(new Part(null, text)), highest(marks, levels), List.of(), List.of());
    }

    /** The headings of the highest level that has several; a single one is the title of the document. */
    private static List<Mark> highest(List<Mark> marks, List<Integer> levels) {
        for (int level = 1; level <= 9; level++) {
            List<Mark> found = new ArrayList<>();
            for (int i = 0; i < marks.size(); i++) if (levels.get(i) <= level) found.add(marks.get(i));
            if (found.size() > 2 || (found.size() == 2 && level > 1)) return found;
        }
        return List.of();
    }

    /** Lines with an empty one before and after them, or null if the text has no empty lines to go by. */
    private static Set<String> standingAlone(Path file) throws IOException {
        String[] lines = new String(Files.readAllBytes(file), StandardCharsets.UTF_8).split("\\R", -1);
        Set<String> alone = new HashSet<>();
        int empty = 0;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].isBlank()) empty++;
            else if ((i == 0 || lines[i - 1].isBlank()) && (i == lines.length - 1 || lines[i + 1].isBlank())) alone.add(clean(lines[i]));
        }
        return empty * 20 < lines.length ? null : alone;
    }

    /**
     * Lines that stand between finished sentences.
     * @param alone the only ones that can be headings, or null if that is not known
     */
    private static Content withHeadings(Content content, Set<String> alone) {
        List<Mark> lines = new ArrayList<>(), headings = new ArrayList<>();
        for (int part = 0; part < content.parts().size(); part++) {
            String text = content.parts().get(part).text();
            String previous = "";
            for (int start = 0; start < text.length(); ) {
                int end = text.indexOf('\n', start) < 0 ? text.length() : text.indexOf('\n', start);
                String line = text.substring(start, end).strip();
                int nextEnd = end >= text.length() ? end : text.indexOf('\n', end + 1) < 0 ? text.length() : text.indexOf('\n', end + 1);
                String next = end >= text.length() ? "" : text.substring(end + 1, nextEnd).strip();
                if (line.length() <= MAX_HEADING) {
                    lines.add(new Mark(part, start, line));
                    if ((alone == null || alone.contains(line)) && isHeading(previous, line, next)) headings.add(lines.getLast());
                }
                previous = line;
                start = end + 1;
            }
        }
        return new Content(content.title(), content.author(), content.parts(), List.of(), lines, headings);
    }

    private static boolean isHeading(String previous, String line, String next) {
        if (Chapters.NUMBERED.matcher(line).find()) return true;
        return line.matches("[\\p{Lu}\\d].*\\p{L}.*") && !line.matches(".*[.,;:]")
                && (previous.length() <= MAX_HEADING / 2 || previous.matches(".*[.!?…:\"”’'»*_)\\]]"))
                && next.matches("[^\\p{Ll}].*");
    }

    private static Content pdf(Path file) throws IOException {
        List<String> pages = new ArrayList<>();
        List<List<Line>> printed = new ArrayList<>();
        List<Mark> chapters;
        try (PDDocument pdf = Loader.loadPDF(file.toFile())) {
            var stripper = new SizeStripper();
            stripper.setLineSeparator("\n");
            for (int page = 1; page <= pdf.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                pages.add(clean(stripper.getText(pdf)));
                printed.add(stripper.takeLines());
            }
            chapters = bookmarks(pdf);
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
        chapters = chapters.stream().map(c -> new Mark(c.part(), offset(parts.get(c.part()).text(), c.title()), c.title())).toList();
        Content content = new Content(null, null, parts, chapters, List.of(), List.of());
        return chapters.size() > 1 || !content.isLong() ? content : withHeadings(content, printed);
    }

    /** Where a title stands on its page; on some pages it is a picture. */
    private static int offset(String page, String title) {
        int found = page.toLowerCase(Locale.ROOT).indexOf(Chapters.oneLine(title).toLowerCase(Locale.ROOT));
        return Math.max(0, found);
    }

    private static List<Mark> bookmarks(PDDocument pdf) {
        try {
            PDOutlineNode node = pdf.getDocumentCatalog().getDocumentOutline();
            if (node == null) return List.of();
            List<PDOutlineItem> items = children(node);
            while (items.size() == 1 && items.getFirst().hasChildren()) items = children(items.getFirst());
            // A book in a few parts: its chapters are one level down.
            if (items.size() <= 6 && items.stream().anyMatch(PDOutlineItem::hasChildren)) {
                items = items.stream().flatMap(i -> Stream.concat(Stream.of(i), children(i).stream())).toList();
            }
            List<Mark> marks = new ArrayList<>();
            for (PDOutlineItem item : items) {
                PDPage page = item.findDestinationPage(pdf);
                int number = page == null ? -1 : pdf.getPages().indexOf(page);
                if (number >= 0 && item.getTitle() != null) marks.add(new Mark(number, 0, clean(item.getTitle())));
            }
            return marks;
        } catch (IOException | RuntimeException e) {   // damaged bookmarks are no reason to refuse the book
            return List.of();
        }
    }

    private static List<PDOutlineItem> children(PDOutlineNode node) {
        List<PDOutlineItem> items = new ArrayList<>();
        // Some files are linked in a circle.
        for (PDOutlineItem i = node.getFirstChild(); i != null && items.size() < 1000; i = i.getNextSibling()) items.add(i);
        return items;
    }

    /** In a PDF, headings are the lines in larger print. */
    private static Content withHeadings(Content content, List<List<Line>> printed) {
        Map<Integer, Integer> letters = new HashMap<>();
        printed.forEach(page -> page.forEach(l -> letters.merge(Math.round(l.size() * 2), l.text().length(), Integer::sum)));
        double usual = letters.isEmpty() ? 0 : Collections.max(letters.entrySet(), Map.Entry.comparingByValue()).getKey() / 2.0;
        Map<String, Integer> seen = new HashMap<>();
        printed.forEach(page -> page.stream().map(l -> withoutNumbers(l.text())).distinct().forEach(t -> seen.merge(t, 1, Integer::sum)));

        List<Mark> lines = new ArrayList<>(), headings = new ArrayList<>(), plain = new ArrayList<>();
        for (int page = 0; page < printed.size(); page++) {
            String text = content.parts().get(page).text();
            List<Line> all = printed.get(page);
            for (int i = 0; i < all.size(); i++) {
                Line line = all.get(i);
                boolean large = line.size() >= usual * LARGER;
                var title = new StringBuilder(line.text());
                // A long heading takes several lines.
                while (large && i + 1 < all.size() && Math.abs(all.get(i + 1).size() - line.size()) < 0.5
                        && title.length() + all.get(i + 1).text().length() < MAX_HEADING) title.append(' ').append(all.get(++i).text());
                if (title.length() > MAX_HEADING || title.chars().noneMatch(Character::isLetter)) continue;
                var mark = new Mark(page, offset(text, title.toString()), title.toString());
                lines.add(mark);
                // Not the ones at the top of every page.
                if (!large && seen.get(withoutNumbers(line.text())) >= MIN_REPEATS) continue;
                if (large || Chapters.NUMBERED.matcher(title).find()) headings.add(mark);
                else if (isHeading(i == 0 ? "" : all.get(i - 1).text(), title.toString(), i + 1 < all.size() ? all.get(i + 1).text() : "")) plain.add(mark);
            }
        }
        return new Content(null, null, content.parts(), List.of(), lines, headings.size() > 2 ? headings : plain);
    }

    /** Also notes how large each line is printed. */
    private static class SizeStripper extends PDFTextStripper {
        private List<Line> lines = new ArrayList<>();
        private final StringBuilder line = new StringBuilder();
        private float size;

        @Override
        protected void writeString(String text, List<TextPosition> positions) throws IOException {
            line.append(text);
            for (TextPosition p : positions) if (!p.getUnicode().isBlank()) size = Math.max(size, p.getFontSizeInPt());
            super.writeString(text, positions);
        }

        @Override
        protected void writeWordSeparator() throws IOException {
            line.append(' ');
            super.writeWordSeparator();
        }

        @Override
        protected void writeLineSeparator() throws IOException {
            endLine();
            super.writeLineSeparator();
        }

        private void endLine() {
            String text = clean(line.toString());
            if (!text.isEmpty()) lines.add(new Line(text, size));
            line.setLength(0);
            size = 0;
        }

        List<Line> takeLines() {
            endLine();
            List<Line> taken = lines;
            lines = new ArrayList<>();
            return taken;
        }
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
            Map<String, Integer> places = new HashMap<>();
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
                places.putIfAbsent(path, parts.size());
                parts.add(new Part(chapter, clean(body.wholeText())));
            }
            String title = first(book, "dc|title, title");
            // Some converters write their own code there; the file name says more.
            if (title != null && title.matches("[0-9a-fA-F-]{16,}")) title = null;
            return new Content(title, first(book, "dc|creator, creator"), parts, contents(zip, book, packagePath, places, parts),
                    List.of(), List.of());
        } catch (ZipException e) {
            throw new UnreadableException("This is not a valid EPUB file.", e);
        }
    }

    /** The table of contents that a reading app shows, in the newer form or the older one. */
    private static List<Mark> contents(ZipFile zip, Document book, String packagePath, Map<String, Integer> places, List<Part> parts) {
        Element newer = book.selectFirst("manifest > item[properties~=(^|\\s)nav(\\s|$)]");
        Element older = book.selectFirst("manifest > item[media-type=application/x-dtbncx+xml]");
        for (Element item : Arrays.asList(newer, older)) {
            if (item == null) continue;
            try {
                String path = resolve(packagePath, item.attr("href"));
                Document file = xml(zip, path);
                boolean isNewer = item == newer;
                List<Element> entries = isNewer ? file.select("nav").stream()
                        .filter(n -> n.attr("epub:type").isEmpty() || n.attr("epub:type").contains("toc")).findFirst()
                        .map(n -> entries(n.selectFirst("ol"), "li")).orElse(List.of()) : entries(file.selectFirst("navMap"), "navPoint");
                List<Mark> marks = new ArrayList<>();
                for (Element entry : entries) {
                    Element link = isNewer ? entry.selectFirst("> a[href]") : entry.selectFirst("> content[src]");
                    Element title = isNewer ? link : entry.selectFirst("> navLabel");
                    if (link == null || title == null || title.text().isBlank()) continue;
                    String href = link.attr(isNewer ? "href" : "src");
                    Integer part = places.get(resolve(path, href));
                    if (part == null) continue;
                    String name = clean(title.text());
                    int offset = href.contains("#") ? offset(parts.get(part).text().replace('\n', ' '), name) : 0;
                    // Several chapters in one file, and this one's title is not in the text.
                    if (offset == 0 && !marks.isEmpty() && marks.getLast().part() == part) continue;
                    marks.add(new Mark(part, offset, name));
                }
                if (marks.size() > 1) return marks;
            } catch (IOException | RuntimeException e) {
                // Damaged; the other form may be fine, and otherwise the model makes one.
            }
        }
        return List.of();
    }

    /** One level, or also the next one in a book that has only a few parts. */
    private static List<Element> entries(Element list, String tag) {
        if (list == null) return List.of();
        List<Element> top = list.children().stream().filter(e -> e.tagName().equalsIgnoreCase(tag)).toList();
        if (top.size() > 6) return top;
        return top.stream().flatMap(e -> Stream.concat(Stream.of(e), (tag.equals("li")
                ? e.children().stream().filter(c -> c.tagName().equals("ol")).flatMap(c -> c.children().stream())
                : e.children().stream()).filter(c -> c.tagName().equalsIgnoreCase(tag)))).toList();
    }

    private static Content word(Path file) throws IOException {
        try (var zip = new ZipFile(file.toFile())) {
            Document document = xml(zip, "word/document.xml");
            Map<String, Integer> styles = headingStyles(zip);
            var text = new StringBuilder();
            List<Mark> marks = new ArrayList<>();
            List<Integer> levels = new ArrayList<>();
            for (Element p : document.select("w|p")) {
                String line = clean(p.select("w|t, w|br, w|cr, w|tab").stream()
                        .map(e -> e.tagName().equals("w:t") ? e.wholeText() : " ").collect(Collectors.joining()));
                if (line.isEmpty()) continue;
                Element style = p.selectFirst("> w|pPr > w|pStyle");
                Integer level = style == null ? null : styles.get(style.attr("w:val"));
                if (level != null) {
                    marks.add(new Mark(0, text.length(), line));
                    levels.add(level);
                }
                text.append(line).append('\n');
            }
            return new Content(null, null, List.of(new Part(null, text.toString().strip())), highest(marks, levels), List.of(), List.of());
        } catch (ZipException e) {
            throw new UnreadableException("This is not a valid Word file. Older .doc files must be saved as .docx first.", e);
        }
    }

    /** The level of each heading style. Their ids depend on the language of Word, but not their names. */
    private static Map<String, Integer> headingStyles(ZipFile zip) throws IOException {
        Map<String, Integer> styles = new HashMap<>();
        if (zip.getEntry("word/styles.xml") == null) return styles;
        for (Element style : xml(zip, "word/styles.xml").select("w|style")) {
            Element name = style.selectFirst("> w|name");
            Matcher heading = Pattern.compile("(?i)heading ([1-9])").matcher(name == null ? "" : name.attr("w:val"));
            if (heading.matches()) styles.put(style.attr("w:styleId"), Integer.parseInt(heading.group(1)));
        }
        return styles;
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
