package app.queue.shared;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/** A stretch of time that includes its start and excludes its end, like PostgreSQL's {@code [)}. */
public record TimeRange(Instant start, Instant end) {

	public TimeRange {
		if (start == null || end == null) {
			throw new IllegalArgumentException("A time range needs a start and an end");
		}
		if (!end.isAfter(start)) {
			throw new IllegalArgumentException("A time range must end after it starts: " + start + " to " + end);
		}
	}

	/** True when the two ranges share any instant. Ranges that only touch do not overlap. */
	public boolean overlaps(TimeRange other) {
		Objects.requireNonNull(other);
		return start.isBefore(other.end) && other.start.isBefore(end);
	}

	/** True when {@code other} lies wholly inside this range. */
	public boolean contains(TimeRange other) {
		Objects.requireNonNull(other);
		return !other.start.isBefore(start) && !other.end.isAfter(end);
	}

	public Duration length() {
		return Duration.between(start, end);
	}
}
