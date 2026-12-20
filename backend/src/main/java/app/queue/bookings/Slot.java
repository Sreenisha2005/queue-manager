package app.queue.bookings;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A start time that can be booked, and the stylists free for it, by name. */
public record Slot(Instant start, List<UUID> staffIds) {

	public Slot {
		staffIds = List.copyOf(staffIds);
	}
}
