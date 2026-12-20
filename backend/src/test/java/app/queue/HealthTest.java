package app.queue;

import static org.assertj.core.api.Assertions.assertThat;

import app.queue.support.IntegrationTest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.json.JsonMapper;

@IntegrationTest
class HealthTest {

	@LocalServerPort
	int port;

	@Autowired
	JsonMapper json;

	@Test
	void reportsHealthyWithDatabase() throws Exception {
		HttpResponse<String> response = get("/actuator/health");

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(json.readTree(response.body()).path("status").asString()).isEqualTo("UP");
	}

	@Test
	void otherActuatorEndpointsAreNotOpen() throws Exception {
		assertThat(get("/actuator/env").statusCode()).isIn(401, 403, 404);
		assertThat(get("/actuator").statusCode()).isIn(401, 403, 404);
	}

	@Test
	void everythingElseIsClosedUntilSignInExists() throws Exception {
		assertThat(get("/api/owner/board").statusCode()).isIn(401, 403);
		assertThat(get("/").statusCode()).isIn(401, 403);
	}

	private HttpResponse<String> get(String path) throws Exception {
		try (HttpClient client = HttpClient.newHttpClient()) {
			HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
			return client.send(request, HttpResponse.BodyHandlers.ofString());
		}
	}
}
