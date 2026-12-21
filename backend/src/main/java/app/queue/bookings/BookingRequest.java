package app.queue.bookings;

import java.time.Instant;
import java.util.UUID;

/**
 * What a customer (or the owner, for them) asks to book.
 *
 * @param staffId the chosen stylist, or null for "anyone"
 * @param email optional; never logged
 * @param phone optional; never logged
 */
public record BookingRequest(UUID serviceId, UUID staffId, Instant start, String customerName, String email,
		String phone) {
}
