package app.queue.bookings;

import java.time.Instant;
import java.util.UUID;

/**
 * A confirmed booking, as the customer sees it.
 *
 * @param end when the service itself ends; the clean-up buffer after it is left out
 * @param priceMinor the price agreed at booking time, in whole minor units of {@code currency}
 */
public record Booking(UUID id, String serviceName, UUID staffId, String staffName, Instant start, Instant end,
		long priceMinor, String currency) {
}
