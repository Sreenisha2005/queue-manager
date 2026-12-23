package app.queue.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Stops the e2e server's PostgreSQL once the server is gone, however it ended. Playwright and
 * Gradle kill the server and every process below it without letting it clean up, which would leave
 * a database running after every run. This is a separate small process outside that tree.
 */
final class StopWithServer {

	static final String JAVA = Path.of(System.getProperty("java.home"), "bin", "java").toString();

	private StopWithServer() {
	}

	static void watch(ProcessHandle server, ProcessHandle database) {
		try {
			// Started by a go-between that ends at once, so the watcher isn't the server's descendant.
			run("detach", server.pid(), database.pid()).waitFor();
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	public static void main(String[] args) throws IOException {
		long server = Long.parseLong(args[1]);
		long database = Long.parseLong(args[2]);
		if (args[0].equals("detach")) {
			run("watch", server, database);
			return;
		}
		// Looked up first, so the process id can't have passed to another program in the meantime.
		Optional<ProcessHandle> postgres = ProcessHandle.of(database);
		ProcessHandle.of(server).ifPresent(running -> running.onExit().join());
		postgres.ifPresent(ProcessHandle::destroy);
	}

	private static Process run(String task, long server, long database) throws IOException {
		return new ProcessBuilder(JAVA, "-Xmx16m", "-cp", System.getProperty("java.class.path"),
				StopWithServer.class.getName(), task, Long.toString(server), Long.toString(database))
			.redirectOutput(ProcessBuilder.Redirect.DISCARD)
			.redirectError(ProcessBuilder.Redirect.DISCARD)
			.start();
	}
}
