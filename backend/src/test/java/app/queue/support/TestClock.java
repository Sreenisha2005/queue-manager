package app.queue.support;

import app.queue.shared.SalonClock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** A clock the tests set by hand. Every salon sees the same time. */
public class TestClock implements SalonClock {

	/** Monday 11 January 2027, 10:00 in Kolkata. */
	public static final Instant DEFAULT = Instant.parse("2027-01-11T04:30:00Z");

	private volatile Instant now = DEFAULT;

	@Override
	public Instant now(UUID orgId) {
		return now;
	}

	public void set(Instant instant) {
		this.now = Objects.requireNonNull(instant);
	}

	public void reset() {
		set(DEFAULT);
	}
}
