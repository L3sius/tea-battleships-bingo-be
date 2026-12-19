package com.teaclan.battleships.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.teaclan.battleships.TestData;

/**
 * Dink's post through a real server, which MockMvc skips: a pet's screenshot can pass Spring's 1 MB default, and the
 * container then refuses the whole post before payload_json is read, so it never reaches the inbox.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DinkUploadTest {
	@DynamicPropertySource
	static void props(DynamicPropertyRegistry r) throws IOException {
		Path db = Files.createDirectories(Path.of("build/test-data")).resolve("upload-" + System.nanoTime() + ".db");
		r.add("battleships.database", db::toString);
		r.add("battleships.admin-code", () -> "test-admin");
		r.add("battleships.dink-token", () -> "dink-secret");
		r.add("battleships.config-dir", TestData.CONFIG::toString);
	}

	@LocalServerPort
	int port;

	@Test
	void takesAPostWithALargeScreenshot() throws Exception {
		String boundary = "dink-boundary";
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"payload_json\"\r\n\r\n"
				+ "{\"type\": \"PET\", \"playerName\": \"Alice\", \"extra\": {\"petName\": \"Scurry\"}}\r\n")
				.getBytes(StandardCharsets.UTF_8));
		body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"image.png\"\r\n"
				+ "Content-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8));
		body.write(new byte[6 * 1024 * 1024]);
		body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

		HttpResponse<String> response = HttpClient.newHttpClient().send(
				HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/dink?token=dink-secret"))
						.header("Content-Type", "multipart/form-data; boundary=" + boundary)
						.POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
						.build(),
				HttpResponse.BodyHandlers.ofString());

		assertThat(response.statusCode()).isEqualTo(200);
	}
}
