package com.knowledge.app.picture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.imageio.ImageIO;

import com.knowledge.app.model.LocalModel.ModelException;
import com.knowledge.app.picture.PictureEngine.PictureException;
import com.knowledge.app.account.TestAccount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** With stand-ins for the text model and the image engine. */
@SpringBootTest(properties = {
        "spring.datasource.url=${KNOWLEDGE_TEST_DB_URL:jdbc:postgresql://localhost:5433/knowledge_test}",
        "knowledge.speech.elevenlabs-key=test", "knowledge.speech.url=http://127.0.0.1:1",
        "knowledge.model.url=http://127.0.0.1:1", "knowledge.research.wikiquote=http://127.0.0.1:1"})
@ActiveProfiles("local")
@AutoConfigureMockMvc
class PictureTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired PictureService service;
    @MockitoBean PictureEngine engine;
    @MockitoBean SceneWriter scenes;

    private long id;

    @BeforeEach
    void onePrinciple() {
        assertThat(db.queryForObject("select current_database()", String.class)).endsWith("_test");
        TestAccount.only(db);
        TestAccount.empty(db, "principle cascade");
        id = db.queryForObject("insert into principle (title, statement, created_at, updated_at) "
                + "values ('Rest', 'Sleep.', now(), now() - interval '1 hour') returning id", Long.class);
        when(scenes.scene(anyString(), anyString())).thenReturn("A sleeping cat");
        when(engine.draw("A sleeping cat")).thenReturn(new byte[] {1, 2, 3});
        // The background worker calls it too, so tests must not depend on who comes first.
        when(engine.installed()).thenReturn(true);
    }

    private String address() {
        return "/api/principles/" + id + "/picture";
    }

    @Test
    void drawsByItselfOnceAndNotAgainAfterRemoval() throws Exception {
        service.drawNext();
        mvc.perform(get(address())).andExpect(status().isOk()).andExpect(content().contentType("image/jpeg"))
                .andExpect(content().bytes(new byte[] {1, 2, 3}));
        mvc.perform(get("/api/pictures")).andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.pictures[0].principleId").value(id))
                .andExpect(jsonPath("$.pictures[0].status").value("DONE"))
                .andExpect(jsonPath("$.pictures[0].version").isNumber());
        mvc.perform(delete(address())).andExpect(status().isNoContent());
        service.drawNext();
        mvc.perform(get(address())).andExpect(status().isNotFound());
        verify(engine, times(1)).draw(any());

        mvc.perform(post(address())).andExpect(status().isAccepted());
        service.drawNext();
        mvc.perform(get(address())).andExpect(status().isOk());

        mvc.perform(delete("/api/principles/" + id)).andExpect(status().isNoContent());
        assertThat(db.queryForObject("select count(*) from principle_picture", Long.class)).isZero();
        mvc.perform(post(address())).andExpect(status().isNotFound());
    }

    @Test
    void aFailureKeepsTheOldPictureAndExplainsItself() throws Exception {
        db.update("insert into principle_picture (principle_id, status, jpeg) values (?, 'DONE', ?)", id, new byte[] {9});
        when(engine.draw(any())).thenThrow(new PictureException("Out of memory", null));
        mvc.perform(post(address())).andExpect(status().isAccepted());
        service.drawNext();
        mvc.perform(get("/api/pictures")).andExpect(jsonPath("$.pictures[0].status").value("FAILED"))
                .andExpect(jsonPath("$.pictures[0].error").value("Out of memory"));
        mvc.perform(get(address())).andExpect(content().bytes(new byte[] {9}));

        ModelException off = mock();
        when(off.getMessage()).thenReturn("Ollama is not running.");
        when(scenes.scene(any(), any())).thenThrow(off);
        mvc.perform(post(address())).andExpect(status().isAccepted());
        service.drawNext();
        mvc.perform(get("/api/pictures")).andExpect(jsonPath("$.pictures[0].error", containsString("No picture: Ollama")));
    }

    @Test
    void saysWhenPicturesAreNotSetUp() throws Exception {
        when(engine.installed()).thenReturn(false);
        mvc.perform(post(address())).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail", containsString("not set up")));
        mvc.perform(get("/api/pictures")).andExpect(jsonPath("$.available").value(false));
    }

    @Test
    void preparesTheCommandAndTheFile(@TempDir Path folder) throws Exception {
        var real = new PictureEngine(folder);
        assertThat(real.installed()).isFalse();
        List<String> command = real.command("A \"cat\"\n& a dög | calc", folder.resolve("x.png"), 7);
        assertThat(command.get(command.indexOf("-p") + 1)).startsWith("A cat a d g calc Minimalist");
        assertThat(command).contains("--offload-to-cpu", "7", folder.toAbsolutePath().resolve("x.png").toString());

        Path png = folder.resolve("a.png");
        ImageIO.write(new BufferedImage(30, 20, BufferedImage.TYPE_INT_ARGB), "png", png.toFile());
        byte[] jpeg = PictureEngine.jpeg(png.toFile());
        assertThat(jpeg).startsWith(0xFF, 0xD8);
        assertThat(Files.size(png)).isPositive();
    }
}
