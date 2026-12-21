package app.queue.bookings.internal;

import app.queue.bookings.Booking;
import java.time.Instant;
import java.util.UUID;

/** A confirmed booking as the API shows it, to customers and the owner alike. */
record BookingView(UUID id, String serviceName, String staffName, Instant start, Instant end, long priceMinor,
		String currency) {

	static BookingView of(Booking booking) {
		return new BookingView(booking.id(), booking.serviceName(), booking.staffName(), booking.start(), booking.end(),
				booking.priceMinor(), booking.currency());
	}
}
