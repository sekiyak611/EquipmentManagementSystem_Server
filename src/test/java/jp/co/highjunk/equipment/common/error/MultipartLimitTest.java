package jp.co.highjunk.equipment.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * アップロードの大きさの上限（詳細設計 common.md 3.25）。上限は、本物のサーバーでしか働かないので、サーバーを起動して確かめる。
 * 送り先は、テストの中だけにある ErrorTestController（/api の外なので、ログインは要らない）。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("アップロードの大きさの上限")
class MultipartLimitTest {

	private static final int ONE_MB = 1024 * 1024;

	private static final String BOUNDARY = "----equipment-test";

	@LocalServerPort
	int port;

	@Test
	@DisplayName("5MB のファイルは、API まで届く（画面設計の 1MB のチェックは、@CsvFile がする）")
	void reachesTheApi() throws Exception {
		HttpResponse<String> response = upload(5 * ONE_MB);

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.body()).contains("\"data\":" + 5 * ONE_MB);
	}

	@Test
	@DisplayName("Spring が受け付ける上限（10MB）を超えたファイルは、400。file の欄に E00047 の文")
	void tooLarge() throws Exception {
		HttpResponse<String> response = upload(10 * ONE_MB + 1);

		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(response.body())
				.contains("\"message\":\"入力内容に誤りがあります。\"")
				.contains("\"errors\":[{\"field\":\"file\",\"message\":\"ファイルが大きすぎます（1MBまで）\"}]");
	}

	@Test
	@DisplayName("長い日本語のファイル名（Windows で付けられる 255 文字）でも、大きすぎるとは返さない")
	void longJapaneseFileName() throws Exception {
		HttpResponse<String> response = upload("あ".repeat(251) + ".csv", 10);

		assertThat(response.statusCode()).isEqualTo(200);
	}

	private HttpResponse<String> upload(int size) throws IOException, InterruptedException {
		return upload("a.csv", size);
	}

	private HttpResponse<String> upload(String fileName, int size) throws IOException, InterruptedException {
		HttpClient client = HttpClient.newHttpClient();
		String base = "http://localhost:" + port;
		// 画面と同じやり方で、なりすまし対策の合言葉（CSRF）を受け取る
		HttpResponse<Void> health = client.send(HttpRequest.newBuilder(URI.create(base + "/api/health")).build(),
				HttpResponse.BodyHandlers.discarding());
		String token = health.headers().allValues("Set-Cookie").stream()
				.filter(cookie -> cookie.startsWith("XSRF-TOKEN="))
				.map(cookie -> cookie.substring("XSRF-TOKEN=".length(), cookie.indexOf(';')))
				.findFirst().orElseThrow();

		ByteArrayOutputStream body = new ByteArrayOutputStream();
		body.write(("--" + BOUNDARY + "\r\n"
				+ "Content-Disposition: form-data; name=\"file\"; filename=\"" + fileName + "\"\r\n"
				+ "Content-Type: text/csv\r\n\r\n").getBytes(StandardCharsets.UTF_8));
		body.write(new byte[size]);
		body.write(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));

		return client.send(HttpRequest.newBuilder(URI.create(base + "/test-errors/upload"))
				.header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
				.header("Cookie", "XSRF-TOKEN=" + token)
				.header("X-XSRF-TOKEN", token)
				.POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
				.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
	}
}
