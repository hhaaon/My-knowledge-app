package com.knowledge.app.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.knowledge.app.document.Chapters.Chapter;
import com.knowledge.app.document.Chapters.Contents;
import com.knowledge.app.document.DocumentReader.Content;
import com.knowledge.app.document.DocumentReader.Mark;
import com.knowledge.app.document.DocumentReader.Part;
import com.knowledge.app.document.Section.Whole;
import com.knowledge.app.model.LocalModel;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

class ChaptersTest {
    private static final String BODY = "A plain sentence stands here. ".repeat(40);
    @TempDir Path folder;

    private final LocalModel model = mock();

    private void answers(String part, String json) {
        doAnswer(call -> new JsonMapper().readValue(json, call.<Class<?>>getArgument(3)))
                .when(model).ask(contains(part), any(), any(), any(), anyDouble(), anyInt());
    }

    @Test
    void usesBookmarksOfAPdf() throws IOException {
        Path file = folder.resolve("b.pdf");
        try (var pdf = new PDDocument()) {
            var outline = new PDDocumentOutline();
            pdf.getDocumentCatalog().setDocumentOutline(outline);
            var book = new PDOutlineItem();
            book.setTitle("The book");
            outline.addLast(book);
            for (String title : List.of("First steps", "Going on")) {
                PDPage page = page(pdf, title, 12);
                var item = new PDOutlineItem();
                item.setTitle(title);
                item.setDestination(page);
                book.addLast(item);
            }
            pdf.save(file.toFile());
        }
        assertThat(DocumentReader.read(file, "b.pdf").chapters()).extracting(Mark::part, Mark::title)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(0, "First steps"), org.assertj.core.groups.Tuple.tuple(1, "Going on"));
    }

    @Test
    void findsLargerPrintInAPdfWithoutBookmarks() throws IOException {
        Path file = folder.resolve("l.pdf");
        try (var pdf = new PDDocument()) {
            for (int i = 0; i < 12; i++) page(pdf, i % 4 == 0 ? "On Topic " + (char) ('A' + i) : "Some words", i % 4 == 0 ? 20 : 11);
            pdf.save(file.toFile());
        }
        Content content = DocumentReader.read(file, "l.pdf");
        assertThat(content.isLong()).isTrue();
        assertThat(content.headings()).extracting(Mark::title).containsExactly("On Topic A", "On Topic E", "On Topic I");
        assertThat(content.headings()).extracting(Mark::part).containsExactly(0, 4, 8);
    }

    private static PDPage page(PDDocument pdf, String title, int size) throws IOException {
        var page = new PDPage();
        pdf.addPage(page);
        try (var out = new PDPageContentStream(pdf, page)) {
            out.beginText();
            out.setLeading(15);
            out.newLineAtOffset(40, 740);
            out.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), size);
            out.showText(title);
            out.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 11);
            for (int i = 0; i < 40; i++) {
                out.newLine();
                out.showText("the text of line " + i + " goes on and on for some time without a break");
            }
            out.endText();
        }
        return page;
    }

    @Test
    void usesTheContentsOfAnEpub() throws IOException {
        String package_ = """
                <package><metadata/><manifest>%s<item id="a" href="a.xhtml"/><item id="b" href="b.xhtml"/></manifest>
                <spine><itemref idref="a"/><itemref idref="b"/></spine></package>""";
        Map<String, String> text = Map.of(
                "META-INF/container.xml", "<container><rootfiles><rootfile full-path='book.opf'/></rootfiles></container>",
                "a.xhtml", "<html><body><h2>One</h2><p>Text.</p><h2 id='two'>Two</h2><p>More.</p></body></html>",
                "b.xhtml", "<html><body><p>Last.</p></body></html>");
        String nav = "<html><body><nav epub:type='landmarks'><ol><li><a href='a.xhtml'>Cover</a></li></ol></nav><nav epub:type='toc'><ol>"
                + "<li><a href='a.xhtml'>One</a></li><li><a href='a.xhtml#two'>Two</a></li><li><a href='b.xhtml'>Three</a></li></ol></nav></body></html>";
        String ncx = "<ncx><navMap><navPoint><navLabel><text>One</text></navLabel><content src='a.xhtml'/><navPoint><navLabel><text>Two</text></navLabel>"
                + "<content src='a.xhtml#two'/></navPoint></navPoint><navPoint><navLabel><text>Three</text></navLabel><content src='b.xhtml'/></navPoint></navMap></ncx>";
        for (var contents : Map.of("<item id='n' properties='nav' href='n.x'/>", nav,
                "<item id='n' media-type='application/x-dtbncx+xml' href='n.x'/>", ncx).entrySet()) {
            var files = new java.util.HashMap<>(text);
            files.put("book.opf", package_.formatted(contents.getKey()));
            files.put("n.x", contents.getValue());
            assertThat(DocumentReader.read(zip(files), "b.epub").chapters())
                    .containsExactly(new Mark(0, 0, "One"), new Mark(0, "One\nText.\n".length(), "Two"), new Mark(1, 0, "Three"));
        }
    }

    @Test
    void usesHeadingsOfWordAndMarkdown() throws IOException {
        // Vietnamese Word calls the style "u1", but its name stays English.
        Path word = zip(Map.of("word/styles.xml", "<w:styles><w:style w:styleId='u1'><w:name w:val='heading 1'/></w:style></w:styles>",
                "word/document.xml", "<w:document><w:body>" + heading("Một") + "<w:p><w:r><w:t>Chữ.</w:t></w:r></w:p>" + heading("Hai") + heading("Ba") + "</w:body></w:document>"));
        assertThat(DocumentReader.read(word, "a.docx").chapters())
                .containsExactly(new Mark(0, 0, "Một"), new Mark(0, 9, "Hai"), new Mark(0, 13, "Ba"));

        Path notes = Files.writeString(folder.resolve("n"), "# My notes\n## First\nText.\n```\n# no heading\n```\n## Second **one**\nText.");
        assertThat(DocumentReader.read(notes, "n.md").chapters()).extracting(Mark::title).containsExactly("My notes", "First", "Second one");
    }

    private static String heading(String text) {
        return "<w:p><w:pPr><w:pStyle w:val='u1'/></w:pPr><w:r><w:t>" + text + "</w:t></w:r></w:p>";
    }

    @Test
    void findsTheChaptersNamedOnThePrintedContentsPage() {
        var text = new StringBuilder("My Book\nContents\nMorning ..... 3\nNoon ..... 9\nEvening ..... 12\nNight ..... 20\n");
        for (String title : List.of("Morning", "Noon", "Evening", "Night")) text.append(title).append('\n').append(BODY.repeat(5)).append('\n');
        Content content = content(text.toString());
        Whole whole = Section.join(content.parts());
        assertThat(Chapters.fromContentsPage(chapters(content), whole.text().length())).extracting(Chapter::title)
                .containsExactly("Morning", "Noon", "Evening", "Night");
    }

    @Test
    void theModelChoosesOnlyAmongRealLinesAndNamesTheRest() {
        String text = "Start\n" + BODY + "\nThe Sea\n" + BODY + "\nChapter 3\nThe Land\n" + BODY;
        List<Chapter> headings = List.of(new Chapter(0, "Start"), new Chapter(text.indexOf("The Sea"), "The Sea"),
                new Chapter(text.indexOf("Chapter 3"), "Chapter 3"), new Chapter(text.indexOf("The Land"), "The Land"));
        // Without number 3, which it forgot, and with one that does not exist.
        answers("Return the numbers", "{\"chapters\": [1, 2, 4, 99]}");
        assertThat(new Chapters(model).make(text, headings)).isEqualTo(new Contents("HEADINGS", List.of(headings.get(0),
                headings.get(1), new Chapter(text.indexOf("Chapter 3"), "Chapter 3. The Land"))));

        answers("Return the numbers", "{\"chapters\": []}");
        answers("that has no headings", "{\"chapters\": [{\"start\": 2, \"title\": \"Rest\"}, {\"start\": 4, \"title\": \"Work\"}, {\"start\": 50, \"title\": \"No\"}]}");
        String plain = BODY.repeat(25);
        Contents made = new Chapters(model).make(plain, headings.subList(0, 2));
        assertThat(made.from()).isEqualTo("MODEL");
        assertThat(made.chapters()).extracting(Chapter::title).containsExactly("Rest", "Work");
        assertThat(made.chapters().getFirst().start()).isZero();
        assertThat(plain.substring(made.chapters().getLast().start())).startsWith("A plain sentence");
    }

    @Test
    void chaptersCoverTheWholeTextWithoutOverlapping() {
        String text = "Thanks. " + BODY + BODY.repeat(8) + "End of it.";
        Whole whole = Section.join(List.of(new Part("p", text)));
        List<Chapter> chapters = Chapters.tidy(List.of(new Chapter(5000, "B"), new Chapter(1000, "A"), new Chapter(5000, "B again"),
                new Chapter(99_999, "Beyond")), whole.text().length(), false);
        assertThat(chapters).extracting(Chapter::title).containsExactly(Chapters.BEGINNING, "A", "B");
        List<List<Section>> sections = Section.split(whole, chapters);
        assertThat(sections.stream().flatMap(List::stream).map(Section::text).reduce("", String::concat)).isEqualTo(whole.text());
        assertThat(Section.rejoin(sections.stream().flatMap(List::stream).toList()).text()).isEqualTo(whole.text());
        assertThat(sections.get(1).getFirst().text()).isEqualTo(whole.text().substring(1000, 5000));
    }

    private Content content(String text) {
        try {
            return DocumentReader.read(Files.writeString(folder.resolve("t" + System.nanoTime()), text), "t.txt");
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static List<Chapter> chapters(Content content) {
        return content.lines().stream().map(m -> new Chapter(m.offset(), m.title())).toList();
    }

    private Path zip(Map<String, String> files) throws IOException {
        Path file = folder.resolve("z" + System.nanoTime());
        try (var out = new ZipOutputStream(Files.newOutputStream(file))) {
            for (var f : files.entrySet()) {
                out.putNextEntry(new ZipEntry(f.getKey()));
                out.write(f.getValue().getBytes(StandardCharsets.UTF_8));
            }
        }
        return file;
    }
}
