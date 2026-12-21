package app.queue.support;

import app.queue.QueueApplication;
import app.queue.demo.SampleSalon;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The real app on port 8080 with a throwaway embedded PostgreSQL and a fresh Glow Salon at
 * {@code /s/glow}, for the browser tests in {@code client/e2e}. Run it with
 * {@code ./gradlew bootTestRun}.
 *
 * <p>It lives among the tests, so the {@code e2e} profile and the embedded database are not in the
 * jar we deploy. {@link EmbeddedDatabase} overrides every other database setting, so this can't
 * reach Supabase even when {@code .env} is filled in. The data is gone when it stops.
 */
public final class E2eServer {

	private E2eServer() {
	}

	public static void main(String[] args) {
		StopWithServer.watch(ProcessHandle.current(), databaseProcess(start(args)));
	}

	static ConfigurableApplicationContext start(String... args) {
		ConfigurableApplicationContext app = new SpringApplicationBuilder(QueueApplication.class).profiles("e2e")
			.initializers(new EmbeddedDatabase())
			.run(args);
		app.getBean(SampleSalon.class).create("glow");
		return app;
	}

	/** The PostgreSQL server behind this app, from the process id it writes in its data folder. */
	static ProcessHandle databaseProcess(ConfigurableApplicationContext app) {
		String folder = app.getBean(JdbcClient.class).sql("SHOW data_directory").query(String.class).single();
		try (Stream<String> lines = Files.lines(Path.of(folder, "postmaster.pid"))) {
			return ProcessHandle.of(Long.parseLong(lines.findFirst().orElseThrow().strip())).orElseThrow();
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
