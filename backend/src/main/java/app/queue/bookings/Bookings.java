package app.queue.bookings;

import app.queue.shared.Actor;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Finding free times and booking them. Customers and the owner go through exactly the same rules.
 *
 * <p>Refusals are {@link app.queue.shared.BusinessException}s whose code says why: {@code NOT_FOUND},
 * {@code INVALID_INPUT}, {@code INVALID_START}, {@code TOO_SOON}, {@code TOO_FAR},
 * {@code STAFF_NOT_QUALIFIED}, {@code OUTSIDE_HOURS}, {@code SLOT_TAKEN}, {@code KEY_REUSED} or
 * {@code TRY_AGAIN}.
 */
public interface Bookings {

	/**
	 * Bookable start times on a day in the salon's time zone, earliest first. Only times inside the
	 * booking window (30 minutes to 30 days ahead) are offered.
	 *
	 * @param staffId one stylist, or null for "anyone": every qualified stylist's times, merged
	 */
	List<Slot> availableSlots(UUID orgId, UUID serviceId, UUID staffId, LocalDate day);

	/**
	 * Books a service. Sending the same request again with the same key returns the first booking,
	 * even once the time has been taken or is too close; the same key with different details is
	 * refused. Must not be called inside a transaction: each stylist is tried in a transaction of its own.
	 */
	Booking book(UUID orgId, BookingRequest request, UUID idempotencyKey, Actor actor);
}
