package app.queue.scheduling;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Only the scheduling module may change reserved time; every other module asks it to. This reads
 * the production sources, so a write slipped in anywhere else fails the build.
 */
class OnlySchedulingWritesTimeBlocksTest {

	private static final Path SOURCES = Path.of("src/main/java");
	private static final Path SCHEDULING = SOURCES.resolve("app/queue/scheduling");
	private static final Pattern WRITE = Pattern.compile(
			"(?i)\\b(insert\\s+into|update|delete\\s+from|merge\\s+into|truncate(\\s+table)?)\\s+(queue\\.)?time_block\\b");

	@Test
	void onlyTheSchedulingModuleWritesTimeBlocks() {
		List<Path> writers = javaFiles().filter(this::writesTimeBlocks).toList();

		assertThat(writers).isNotEmpty().allSatisfy(file -> assertThat(file).startsWith(SCHEDULING));
	}

	private boolean writesTimeBlocks(Path file) {
		try {
			return WRITE.matcher(Files.readString(file)).find();
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static Stream<Path> javaFiles() {
		try (Stream<Path> files = Files.walk(SOURCES)) {
			return files.filter(f -> f.toString().endsWith(".java")).toList().stream();
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
