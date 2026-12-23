package com.knowledge.app.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.knowledge.app.account.TestAccount;
import com.sun.net.httpserver.HttpServer;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = {
        "spring.datasource.url=${KNOWLEDGE_TEST_DB_URL:jdbc:postgresql://localhost:5433/knowledge_test}",
        "knowledge.speech.elevenlabs-key=test", "knowledge.speech.url=http://127.0.0.1:1", "knowledge.model.url=http://127.0.0.1:1",
        "knowledge.research.wikiquote=http://127.0.0.1:1", "knowledge.pictures.folder=target/no-pictures"})
@ActiveProfiles("local")
@AutoConfigureMockMvc
class PushTest {
    record Received(String path, String authorization, String ttl, int length) {}

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired PushSender sender;
    private final BlockingQueue<Received> received = new LinkedBlockingQueue<>();
    private HttpServer browserMaker;
    private String address;

    @BeforeEach
    void start() throws Exception {
        TestAccount.only(db);
        browserMaker = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        browserMaker.createContext("/", exchange -> {
            var headers = exchange.getRequestHeaders();
            received.add(new Received(exchange.getRequestURI().getPath(), headers.getFirst("Authorization"), headers.getFirst("TTL"),
                    exchange.getRequestBody().readAllBytes().length));
            exchange.sendResponseHeaders(exchange.getRequestURI().getPath().equals("/gone") ? 410 : 201, -1);
            exchange.close();
        });
        browserMaker.start();
        address = "http://127.0.0.1:" + browserMaker.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        browserMaker.stop(0);
    }

    @Test
    void feedbackReachesTheOwnersDevicesWithoutItsText() throws Exception {
        db.update("insert into push_device (endpoint, account_id) values (?, 1), (?, 1)", address + "/gone", address + "/phone");
        mvc.perform(post("/api/reports").contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\": \"PROBLEM\", \"content\": \"\", \"comment\": \"Secret words\"}")).andExpect(status().isCreated());

        assertThat(received.poll(10, TimeUnit.SECONDS)).isNotNull();
        Received phone = received.poll(10, TimeUnit.SECONDS);
        assertThat(phone.path()).isEqualTo("/phone");
        assertThat(phone.length()).isZero();
        assertThat(Long.parseLong(phone.ttl())).isPositive();
        assertThat(db.queryForList("select endpoint from push_device", String.class)).containsExactly(address + "/phone");

        // Signed as the browser makers demand, with the key the page gave the browser.
        String key = sender.publicKey();
        assertThat(phone.authorization()).startsWith("vapid t=").endsWith(", k=" + key);
        String[] token = phone.authorization().substring("vapid t=".length()).split(",")[0].split("\\.");
        byte[] point = Base64.getUrlDecoder().decode(key);
        assertThat(point).hasSize(65).startsWith(4);
        AlgorithmParameters curve = AlgorithmParameters.getInstance("EC");
        curve.init(new ECGenParameterSpec("secp256r1"));
        Signature check = Signature.getInstance("SHA256withECDSAinP1363Format");
        check.initVerify(KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(
                new BigInteger(1, Arrays.copyOfRange(point, 1, 33)), new BigInteger(1, Arrays.copyOfRange(point, 33, 65))),
                curve.getParameterSpec(ECParameterSpec.class))));
        check.update((token[0] + "." + token[1]).getBytes());
        assertThat(check.verify(Base64.getUrlDecoder().decode(token[2]))).isTrue();
        JsonNode claims = JsonMapper.shared().readTree(Base64.getUrlDecoder().decode(token[1]));
        assertThat(claims.path("aud").asString()).isEqualTo(address);
        assertThat(claims.path("sub").asString()).startsWith("https://");
        assertThat(claims.path("exp").asLong()).isBetween(Instant.now().getEpochSecond(), Instant.now().getEpochSecond() + 86_400);
    }

    @Test
    void takesOnlyAddressesOfBrowserMakers() throws Exception {
        mvc.perform(get("/api/notifications")).andExpect(jsonPath("$.key").value(sender.publicKey())).andExpect(jsonPath("$.devices").isEmpty());
        for (String bad : new String[] {address + "/phone", "file:///c:/x", "nonsense"}) {
            mvc.perform(post("/api/notifications").contentType(MediaType.APPLICATION_JSON).content("{\"endpoint\": \"" + bad + "\"}"))
                    .andExpect(status().isBadRequest());
        }
        assertThat(received).isEmpty();
    }
}
