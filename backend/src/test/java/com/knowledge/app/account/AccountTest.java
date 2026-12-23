package com.knowledge.app.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.List;

import com.jayway.jsonpath.JsonPath;
import com.knowledge.app.model.LocalModel;
import com.knowledge.app.model.LocalModel.ModelException;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = {
        "spring.datasource.url=${KNOWLEDGE_TEST_DB_URL:jdbc:postgresql://localhost:5433/knowledge_test}",
        "knowledge.allowed-host=pc.example.ts.net", "knowledge.connected-apps=http://localhost:3000",
        "knowledge.speech.elevenlabs-key=test", "knowledge.speech.url=http://127.0.0.1:1", "knowledge.pictures.folder=target/no-pictures",
        "knowledge.research.wikiquote=http://127.0.0.1:1"})
@ActiveProfiles("local")
@AutoConfigureMockMvc
class AccountTest {
    private static final List<String> SHARED = List.of("account", "account_key", "account_link", "embedding", "report",
            "push_device", "push_key", "flyway_schema_history");
    private static final Cookie NOBODY = new Cookie("login", "wrong");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @MockitoBean LocalModel model;

    @BeforeEach
    void onlyTheOwner() {
        TestAccount.only(db);
        when(model.embeddingModel()).thenReturn("test-embedding");
        when(model.ask(any(), any(), any(), any(), org.mockito.ArgumentMatchers.anyDouble(), org.mockito.ArgumentMatchers.anyInt()))
                .thenThrow(new LocalModel.ModelException("off", null));
    }

    @AfterEach
    void nobody() {
        CurrentAccount.set(null);
    }

    /** Also for tables added later: each must keep the accounts apart, or be named above. */
    @Test
    void theDatabaseSeparatesEveryTable() {
        assertThat(db.queryForList("""
                select c.relname from pg_class c where c.relkind = 'r' and c.relnamespace = 'public'::regnamespace
                  and not (c.relrowsecurity and c.relforcerowsecurity
                           and exists (select from pg_attribute a where a.attrelid = c.oid and a.attname = 'account_id' and a.attnotnull)
                           and exists (select from pg_policy p where p.polrelid = c.oid and p.polname = 'own_account'))""", String.class))
                .containsExactlyInAnyOrderElementsOf(SHARED);
    }

    @Test
    void nothingWorksWithoutLoggingIn() throws Exception {
        for (String path : List.of("/api/principles", "/api/inbox", "/api/people", "/api/documents", "/api/pictures", "/api/daily",
                "/api/connections", "/api/accounts", "/api/account/keys", "/api/speech/principle/1", "/api")) {
            mvc.perform(get(path).cookie(NOBODY)).andExpect(status().isUnauthorized());
        }
        send(post("/api/inbox").cookie(NOBODY), "{\"text\": \"x\"}").andExpect(status().isUnauthorized());
        send(post("/api/advice").cookie(NOBODY), "{\"question\": \"x\", \"earlier\": []}").andExpect(status().isUnauthorized());
        mvc.perform(get("/api/session").cookie(NOBODY)).andExpect(jsonPath("$.account").isEmpty()).andExpect(jsonPath("$.setup").value(false));
        CurrentAccount.set(null);
        assertThatThrownBy(() -> db.update("insert into tag (name) values ('x')")).isNotNull();
    }

    @Test
    void everyoneHasALibraryOfTheirOwn() throws Exception {
        Cookie ann = invite("Ann");
        String idea = """
                {"title": "Habits compound", "statement": "s", "category": "Growth", "tags": ["habits"]}""";
        int mine = read(send(post("/api/principles"), idea).andExpect(status().isCreated()), "$.id");
        send(post("/api/principles/" + mine + "/expressions"), """
                {"text": "secret words", "person": "Ben", "source": {"type": "BOOK", "title": "B"}}""").andExpect(status().isCreated());
        int quote = read(mvc.perform(get("/api/principles/" + mine)), "$.expressions[0].id");
        int person = read(mvc.perform(get("/api/people")), "$[0].id");
        int category = read(mvc.perform(get("/api/categories")), "$[0].id");
        String captured = "{\"text\": \"secret note\", \"clientId\": \"6f1c1f0e-3a55-4d0e-9d3b-0d8a5b6c7d8e\"}";
        int item = read(send(post("/api/inbox"), captured), "$.id");
        int document = read(mvc.perform(post("/api/documents").queryParam("name", "a.txt").contentType("application/x-document")
                .content("A secret text that is long enough to be read as a document.")).andExpect(status().isCreated()), "$.id");
        db.update("insert into principle_picture (principle_id, status, jpeg) values (?, 'DONE', ?)", mine, new byte[] {1});
        mvc.perform(get("/api/daily")).andExpect(status().isOk());

        for (String list : List.of("/api/principles", "/api/principles?q=secret", "/api/people", "/api/categories", "/api/tags",
                "/api/sources", "/api/inbox", "/api/documents", "/api/connections")) {
            mvc.perform(get(list)).andExpect(list.endsWith("connections") ? jsonPath("$", hasSize(0)) : jsonPath("$", hasSize(1)));
            mvc.perform(get(list).cookie(ann)).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        }
        mvc.perform(get("/api/pictures").cookie(ann)).andExpect(jsonPath("$.pictures", hasSize(0)));
        mvc.perform(get("/api/daily").cookie(ann)).andExpect(status().isNoContent());
        for (String one : List.of("/api/principles/" + mine, "/api/principles/" + mine + "/picture", "/api/people/" + person,
                "/api/people/" + person + "/profile/candidates", "/api/inbox/" + item, "/api/documents/" + document,
                "/api/speech/principle/" + mine + "/text", "/api/speech/expression/" + quote + "/text")) {
            mvc.perform(get(one).cookie(ann)).andExpect(status().isNotFound());
        }

        // The same names and even the same capture are possible for both.
        int hers = read(send(post("/api/principles").cookie(ann), idea).andExpect(status().isCreated()), "$.id");
        assertThat(JsonPath.<Integer>read(body(send(post("/api/inbox").cookie(ann), captured).andExpect(status().isCreated())), "$.id")).isNotEqualTo(item);

        // Nor can she change anything, or tie her ideas to what is not hers.
        send(put("/api/principles/" + mine).cookie(ann), idea).andExpect(status().isNotFound());
        send(put("/api/expressions/" + quote).cookie(ann), "{\"text\": \"x\"}").andExpect(status().isNotFound());
        send(post("/api/principles/" + mine + "/expressions").cookie(ann), "{\"text\": \"x\"}").andExpect(status().isNotFound());
        send(put("/api/connections/" + hers + "/" + mine).cookie(ann), "{}").andExpect(status().isNotFound());
        send(post("/api/principles/" + hers + "/merge").cookie(ann), "{\"other\": " + mine + "}").andExpect(status().isNotFound());
        send(post("/api/principles/" + mine + "/merge").cookie(ann), "{\"other\": " + hers + "}").andExpect(status().isNotFound());
        ModelException off = mock();
        doThrow(off).when(model).embed(any());
        send(post("/api/matches").cookie(ann), "{\"texts\": [\"secret words on habits\"]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.principles", hasSize(1))).andExpect(jsonPath("$.principles[0].id").value(hers));
        send(post("/api/inbox/" + item + "/file").cookie(ann), "{\"principleId\": " + hers + ", \"expression\": {\"text\": \"x\"}}")
                .andExpect(status().isNotFound());
        send(put("/api/categories/" + category).cookie(ann), "{\"name\": \"x\"}").andExpect(status().isNotFound());
        for (String one : List.of("/api/principles/" + mine, "/api/expressions/" + quote, "/api/categories/" + category,
                "/api/documents/" + document, "/api/principles/" + mine + "/picture", "/api/people/" + person + "/profile")) {
            mvc.perform(delete(one).cookie(ann));
        }
        mvc.perform(get("/api/principles/" + mine)).andExpect(jsonPath("$.category").value("Growth"))
                .andExpect(jsonPath("$.expressions[0].text").value("secret words"));
        mvc.perform(get("/api/documents/" + document)).andExpect(status().isOk());
        mvc.perform(get("/api/principles/" + mine + "/picture")).andExpect(status().isOk());

        // The owner's paid voice is not for guests.
        mvc.perform(get("/api/speech/principle/" + mine + "/text")).andExpect(jsonPath("$.recorded").value(true));
        mvc.perform(get("/api/speech/principle/" + hers + "/text").cookie(ann)).andExpect(jsonPath("$.recorded").value(false));
    }

    @Test
    void theFirstVisitOnThePcMakesTheOwnerWhoKeepsWhatIsStored() throws Exception {
        db.update("insert into tag (name) values ('old')");
        db.update("delete from account_key");
        db.update("update account set name = '', login = '', password = null");
        String owner = "{\"name\": \"Hao\", \"password\": \"long enough\"}";
        mvc.perform(get("/api/session")).andExpect(jsonPath("$.setup").value(true)).andExpect(jsonPath("$.here").value(true));
        send(post("/api/session/setup").with(r -> { r.setServerName("pc.example.ts.net"); return r; }), owner).andExpect(status().isForbidden());
        send(post("/api/session/setup").header("X-Forwarded-For", "100.1.1.1"), owner).andExpect(status().isForbidden());
        send(post("/api/session/setup"), "{\"name\": \"Hao\", \"password\": \"short\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("at least 8")));
        send(post("/api/session"), "{\"name\": \"\", \"password\": \"\"}").andExpect(status().isForbidden());
        Cookie cookie = cookie(send(post("/api/session/setup"), owner).andExpect(status().isNoContent()));
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getAttribute("SameSite")).isEqualTo("Strict");
        mvc.perform(get("/api/tags").cookie(cookie)).andExpect(jsonPath("$[*].name", contains("old")));
        send(post("/api/session/setup"), owner).andExpect(status().isConflict());
        assertThat(db.queryForObject("select password from account", String.class)).doesNotContain("long enough");
    }

    @Test
    void logsInAndOut() throws Exception {
        invite("Ánh");
        String login = "{\"name\": \" ánh \", \"password\": \"%s\"}";
        // The same letters, typed on another keyboard.
        String apart = java.text.Normalizer.normalize(login.formatted("password of Ánh"), java.text.Normalizer.Form.NFD);
        Cookie phone = cookie(send(post("/api/session").with(r -> { r.setServerName("pc.example.ts.net"); return r; }), apart)
                .andExpect(status().isNoContent()));
        assertThat(phone.getSecure()).isTrue();
        Cookie pc = cookie(send(post("/api/session"), login.formatted("password of Ánh")).andExpect(status().isNoContent()));

        send(put("/api/account/password").cookie(pc), "{\"present\": \"no\", \"next\": \"another one\"}").andExpect(status().isForbidden());
        send(put("/api/account/password").cookie(pc), "{\"present\": \"password of Ánh\", \"next\": \"another one\"}").andExpect(status().isNoContent());
        mvc.perform(get("/api/inbox").cookie(phone)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/inbox").cookie(pc)).andExpect(status().isOk());
        mvc.perform(delete("/api/session").cookie(pc)).andExpect(status().isNoContent());
        mvc.perform(get("/api/inbox").cookie(pc)).andExpect(status().isUnauthorized());

        // Only the place that guesses has to wait.
        String anywhere = "203.0.113.%d";
        for (int i = 0; i < 5; i++) send(post("/api/session").header("X-Forwarded-For", anywhere.formatted(1)), login.formatted("wrong")).andExpect(status().isForbidden());
        send(post("/api/session").header("X-Forwarded-For", anywhere.formatted(1)), login.formatted("another one")).andExpect(status().isTooManyRequests());
        send(post("/api/session").header("X-Forwarded-For", anywhere.formatted(2)), login.formatted("another one")).andExpect(status().isNoContent());

        // A login that is not used runs out; one in use is renewed.
        db.update("update account_key set used_at = now() - interval '2 days'");
        assertThat(mvc.perform(get("/api/inbox")).andReturn().getResponse().getCookie("login").getMaxAge()).isPositive();
        assertThat(mvc.perform(get("/api/inbox")).andReturn().getResponse().getCookie("login")).isNull();
        db.update("update account_key set used_at = now() - interval '181 days'");
        mvc.perform(get("/api/inbox")).andExpect(status().isUnauthorized());
    }

    @Test
    void guessingGetsSlowFromOnePlaceAndFromMany() {
        var now = java.time.Instant.parse("2026-01-01T00:00:00Z");
        var tries = new Tries();
        for (int i = 0; i < 4; i++) tries.wrong("a", null, now);
        assertThat(tries.blocked("a", null, now)).isFalse();
        tries.wrong("a", null, now);
        assertThat(tries.blocked("a", null, now)).isTrue();
        assertThat(tries.blocked("b", null, now)).isFalse();
        now = now.plusSeconds(61);
        assertThat(tries.blocked("a", null, now)).isFalse();
        tries.wrong("a", null, now);
        assertThat(tries.blocked("a", null, now.plusSeconds(61))).isTrue();   // twice as long

        for (int i = 0; i < 30; i++) tries.wrong("place " + i, 7L, now);
        assertThat(tries.blocked("elsewhere", 7L, now)).isTrue();
        assertThat(tries.blocked("elsewhere", 8L, now)).isFalse();
        int right = 0;
        for (int hour = 0; hour < 24 * 60; hour++) {   // a day of trying each minute
            now = now.plusSeconds(60);
            if (tries.blocked("p" + hour, 7L, now)) continue;
            tries.wrong("p" + hour, 7L, now);
            right++;
        }
        assertThat(right).isLessThan(40);
    }

    @Test
    void strangersOnTheInternetGetLittle() throws Exception {
        mvc.perform(get("/api/session").cookie(NOBODY).with(r -> { r.setServerName("pc.example.ts.net"); return r; }))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
                .andExpect(header().string("X-Robots-Tag", containsString("noindex"))).andExpect(header().exists("Strict-Transport-Security"));
        mvc.perform(get("/api/session")).andExpect(header().doesNotExist("Strict-Transport-Security"));
        send(post("/api/session"), "{\"name\": \"a\", \"password\": \"" + "x".repeat(20_000) + "\"}").andExpect(status().isContentTooLarge());
        mvc.perform(get("/actuator/health").header("X-Forwarded-For", "203.0.113.1")).andExpect(status().isForbidden());
    }

    @Test
    void linksWorkOnceAndOnlyTheOwnerMakesThem() throws Exception {
        Cookie ann = invite("Ann");
        for (var request : List.of(get("/api/accounts"), delete("/api/accounts/1"), post("/api/accounts/links").contentType(MediaType.APPLICATION_JSON).content("{}"))) {
            mvc.perform(request.cookie(ann)).andExpect(status().isForbidden());
        }
        String token = link("{}");
        send(post("/api/session/join"), join(token, "ann")).andExpect(status().isConflict());
        send(post("/api/session/join"), join(token, " ")).andExpect(status().isBadRequest());
        send(post("/api/session/join"), join(token, "Ben")).andExpect(status().isNoContent());
        send(post("/api/session/join"), join(token, "Cy")).andExpect(status().isNotFound());
        String late = link("{}");
        db.update("update account_link set expires_at = now()");
        send(post("/api/session/join"), join(late, "Cy")).andExpect(status().isNotFound());
        send(post("/api/session/link"), "{\"token\": \"" + late + "\"}").andExpect(status().isNotFound());

        // A forgotten password: the library stays.
        send(post("/api/inbox").cookie(ann), "{\"text\": \"hers\"}");
        String reset = link("{\"accountId\": 2}");
        send(post("/api/session/link"), "{\"token\": \"" + reset + "\"}").andExpect(jsonPath("$.name").value("Ann"));
        Cookie again = cookie(send(post("/api/session/join"), join(reset, "ignored")).andExpect(status().isNoContent()));
        mvc.perform(get("/api/inbox").cookie(ann)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/inbox").cookie(again)).andExpect(jsonPath("$[0].text").value("hers"));
        mvc.perform(get("/api/accounts")).andExpect(jsonPath("$[*].name", contains("Owner", "Ann", "Ben")));

        // Leaving takes everything along, and the owner cannot be removed.
        mvc.perform(delete("/api/accounts/2")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/accounts/1")).andExpect(status().isNotFound());
        mvc.perform(get("/api/inbox").cookie(again)).andExpect(status().isUnauthorized());
        db.queryForList("select set_config('app.all_accounts', 'on', false)");
        try {
            assertThat(db.queryForObject("select count(*) from inbox_item", Long.class)).isZero();
        } finally {
            db.queryForList("select set_config('app.all_accounts', '', false)");
        }
    }

    @Test
    void aKeyForAnotherAppOnlyAddsToOnesOwnInbox() throws Exception {
        Cookie ann = invite("Ann");
        String key = JsonPath.read(body(send(post("/api/account/keys").cookie(ann), "{\"name\": \"Book reader\"}").andExpect(status().isCreated())), "$.key");
        String idea = "{\"text\": \"From a book\"}";
        send(post("/api/inbox").cookie(NOBODY).header("Origin", "http://localhost:3000").header("Authorization", "Bearer " + key), idea)
                .andExpect(status().isCreated()).andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"));
        mvc.perform(get("/api/inbox").cookie(ann)).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(get("/api/inbox")).andExpect(jsonPath("$", hasSize(0)));
        for (String path : List.of("/api/inbox", "/api/principles", "/api/account/keys")) {
            mvc.perform(get(path).header("Authorization", "Bearer " + key)).andExpect(status().isUnauthorized());
        }
        mvc.perform(get("/api/inbox").cookie(new Cookie("login", key))).andExpect(status().isUnauthorized());
        // The page of the other app can read why.
        send(post("/api/inbox").cookie(NOBODY).header("Origin", "http://localhost:3000"), idea).andExpect(status().isUnauthorized())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"));
        mvc.perform(options("/api/inbox").cookie(NOBODY).header("Origin", "http://localhost:3000").header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,content-type")).andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Headers", containsStringIgnoringCase("authorization")));

        int id = read(mvc.perform(get("/api/account/keys").cookie(ann)), "$[0].id");
        mvc.perform(delete("/api/account/keys/" + id));   // the owner's request, so it changes nothing
        send(post("/api/inbox").header("Authorization", "Bearer " + key), idea).andExpect(status().isCreated());
        mvc.perform(delete("/api/account/keys/" + id).cookie(ann)).andExpect(status().isNoContent());
        send(post("/api/inbox").header("Authorization", "Bearer " + key), idea).andExpect(status().isUnauthorized());
    }

    @Test
    void peopleDeleteTheirOwnAccount() throws Exception {
        Cookie ann = invite("Ann");
        Cookie ben = invite("Ben");
        Cookie phone = cookie(send(post("/api/session"), "{\"name\": \"Ann\", \"password\": \"password of Ann\"}"));
        send(post("/api/inbox").cookie(ann), "{\"text\": \"Of Ann\"}").andExpect(status().isCreated());
        send(post("/api/inbox").cookie(ben), "{\"text\": \"Of Ben\"}").andExpect(status().isCreated());

        send(delete("/api/account").cookie(ann), "{\"password\": \"password of Ben\"}").andExpect(status().isForbidden());
        send(delete("/api/account").cookie(ann), "{}").andExpect(status().isBadRequest());
        mvc.perform(get("/api/inbox").cookie(ann)).andExpect(jsonPath("$.length()").value(1));

        assertThat(cookie(send(delete("/api/account").cookie(ann), "{\"password\": \"password of Ann\"}")
                .andExpect(status().isNoContent())).getMaxAge()).isZero();
        mvc.perform(get("/api/inbox").cookie(ann)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/inbox").cookie(phone)).andExpect(status().isUnauthorized());
        send(post("/api/session"), "{\"name\": \"Ann\", \"password\": \"password of Ann\"}").andExpect(status().isForbidden());
        db.queryForList("select set_config('app.all_accounts', 'on', false)");
        try {
            assertThat(db.queryForList("select text from inbox_item", String.class)).containsExactly("Of Ben");
        } finally {
            db.queryForList("select set_config('app.all_accounts', '', false)");
        }
        // The app would have no owner left.
        send(delete("/api/account"), "{\"password\": \"x\"}").andExpect(status().isConflict());
    }

    @Test
    void onlyTheOwnerReadsReports() throws Exception {
        Cookie ann = invite("Ann");
        send(post("/api/reports").cookie(ann), "{\"kind\": \"ANSWER\", \"content\": \"Q and A\", \"comment\": \" Rude \"}").andExpect(status().isCreated());
        send(post("/api/reports").cookie(ann), "{\"kind\": \"ANSWER\", \"content\": \" \", \"comment\": \"\"}").andExpect(status().isBadRequest());
        send(post("/api/reports").cookie(ann), "{\"kind\": \"OTHER\", \"content\": \"x\", \"comment\": \"\"}").andExpect(status().isBadRequest());
        send(post("/api/reports"), "{\"kind\": \"PICTURE\", \"content\": \"P\", \"comment\": \"\"}").andExpect(status().isCreated());
        mvc.perform(get("/api/reports").cookie(ann)).andExpect(status().isForbidden());
        // Errors in the app and suggestions need words of their own instead.
        for (String kind : List.of("PROBLEM", "SUGGESTION")) {
            send(post("/api/reports").cookie(ann), "{\"kind\": \"" + kind + "\", \"content\": \"Page: /graph\", \"comment\": \" \"}").andExpect(status().isBadRequest());
            int sent = read(sendAndList(ann, "{\"kind\": \"" + kind + "\", \"content\": \"\", \"comment\": \"The map is empty\"}"), "$[0].id");
            mvc.perform(delete("/api/reports/" + sent)).andExpect(status().isNoContent());
        }
        mvc.perform(get("/api/notifications").cookie(ann)).andExpect(status().isForbidden());
        send(post("/api/notifications").cookie(ann), "{\"endpoint\": \"https://127.0.0.1:1/x\"}").andExpect(status().isForbidden());
        mvc.perform(delete("/api/reports/1").cookie(ann)).andExpect(status().isForbidden());

        ResultActions all = mvc.perform(get("/api/reports")).andExpect(jsonPath("$[*].person", contains("Owner", "Ann")))
                .andExpect(jsonPath("$[1].comment").value("Rude")).andExpect(jsonPath("$[1].content").value("Q and A"));
        mvc.perform(delete("/api/reports/" + read(all, "$[0].id"))).andExpect(status().isNoContent());
        mvc.perform(delete("/api/accounts/2")).andExpect(status().isNoContent());   // her report goes with her
        mvc.perform(get("/api/reports")).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void aPageOpenedForOneAccountCannotSaveIntoAnother() throws Exception {
        Cookie ann = invite("Ann");
        send(post("/api/inbox").cookie(ann).header("X-Account", "1"), "{\"text\": \"x\"}").andExpect(status().isUnauthorized());
        send(post("/api/inbox").cookie(ann).header("X-Account", "2"), "{\"text\": \"x\"}").andExpect(status().isCreated());
    }

    private ResultActions sendAndList(Cookie from, String report) throws Exception {
        send(post("/api/reports").cookie(from), report).andExpect(status().isCreated());
        return mvc.perform(get("/api/reports")).andExpect(jsonPath("$[0].comment").value("The map is empty"));
    }

    private Cookie invite(String name) throws Exception {
        return cookie(send(post("/api/session/join"), join(link("{}"), name)).andExpect(status().isNoContent()));
    }

    private static String join(String token, String name) {
        return "{\"token\": \"%s\", \"name\": \"%s\", \"password\": \"password of %s\"}".formatted(token, name, name);
    }

    private String link(String json) throws Exception {
        String address = JsonPath.read(body(send(post("/api/accounts/links"), json).andExpect(status().isCreated())), "$.address");
        assertThat(address).startsWith("https://pc.example.ts.net/join#");
        return address.substring(address.indexOf('#') + 1);
    }

    private static Cookie cookie(ResultActions result) {
        return result.andReturn().getResponse().getCookie("login");
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String json) throws Exception {
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).characterEncoding("UTF-8").content(json));
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    private static int read(ResultActions result, String path) throws Exception {
        return JsonPath.read(body(result), path);
    }
}
