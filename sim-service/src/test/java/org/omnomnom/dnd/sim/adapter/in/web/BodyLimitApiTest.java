package org.omnomnom.dnd.sim.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/** The size limit of a simulation request, against a real server: only there is a body sent in chunks. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BodyLimitApiTest {

    private static final int LIMIT = 65_536;
    private static final String REQUEST =
            "{\"level\":3,\"party\":[{\"type\":\"filler\",\"role\":\"tank\"}],"
                    + "\"enemies\":[{\"monsterSlug\":\"goblin-warrior\",\"count\":1}],\"runs\":1,\"seed\":7}";

    @LocalServerPort
    int port;

    /** A request that would be answered, padded with white space to {@code size} bytes. */
    private static byte[] padded(int size) {
        return (REQUEST + " ".repeat(size - REQUEST.length())).getBytes(StandardCharsets.UTF_8);
    }

    private HttpResponse<String> send(String path, BodyPublisher body) throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build()) {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                    .header("Content-Type", "application/json")
                    .POST(body)
                    .build();
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    /** A publisher that states no length makes the client send the body in chunks. */
    private static BodyPublisher body(String how, byte[] bytes) {
        return "chunked".equals(how)
                ? BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(bytes))
                : BodyPublishers.ofByteArray(bytes);
    }

    @ParameterizedTest
    @CsvSource({"stated", "chunked"})
    void aBodyUpToTheLimitIsAnswered(String how) throws Exception {
        HttpResponse<String> response = send("/api/v1/simulate/encounter", body(how, padded(LIMIT)));

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.body()).contains("\"winRate\"");
    }

    @ParameterizedTest
    @CsvSource({
        "stated,/api/v1/simulate/encounter",
        "chunked,/api/v1/simulate/encounter",
        "chunked,/api/v1/simulate/eval",
        "stated,/api/v1/%73imulate/encounter",
        "stated,/api/v1/simulate;x=1/encounter",
    })
    void aBodyAboveTheLimitIsRefused(String how, String path) throws Exception {
        HttpResponse<String> response = send(path, body(how, padded(LIMIT + 1)));

        assertThat(response.statusCode()).as(response.body()).isEqualTo(413);
        assertThat(response.body()).contains("\"code\":\"payload-too-large\"");
    }
}
