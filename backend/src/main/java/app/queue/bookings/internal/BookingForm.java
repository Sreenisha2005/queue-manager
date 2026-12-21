package app.queue.bookings.internal;

import app.queue.bookings.BookingRequest;
import app.queue.shared.BusinessException;
import app.queue.shared.ErrorCode;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The body of a booking, the same for customers and the owner. It has no field for the salon:
 * that comes from the address or the sign-in, and anything else in the body is ignored.
 *
 * <p>Text is trimmed before it is checked, and an empty optional box counts as left out.
 *
 * @param staffId the chosen stylist, or left out for "anyone"
 */
record BookingForm(
		@NotNull(message = "Please choose a service") UUID serviceId,
		@Nullable UUID staffId,
		@NotNull(message = "Please choose a time") Instant start,
		@NotBlank(message = "Please enter a name")
		@Size(max = 100, message = "Please use at most 100 characters")
		@Pattern(regexp = PLAIN_TEXT, message = NOT_PLAIN_TEXT) String name,
		@Email(message = "Please enter a valid email address")
		@Size(max = 254, message = "Please enter a valid email address")
		@Pattern(regexp = PLAIN_TEXT, message = NOT_PLAIN_TEXT) @Nullable String email,
		@Size(max = 30, message = "Please use at most 30 characters")
		@Pattern(regexp = PLAIN_TEXT, message = NOT_PLAIN_TEXT) @Nullable String phone) {

	/** No control characters or broken halves of an emoji: PostgreSQL refuses some, and none belong here. */
	private static final String PLAIN_TEXT = "[^\\p{Cntrl}\\p{Cs}]*";

	private static final String NOT_PLAIN_TEXT = "Please use ordinary characters";

	/**
	 * Outside these the calendar and the database can't work with a date at all. Real dates outside
	 * the booking window get their own answers from Bookings (TOO_SOON, TOO_FAR, no free times).
	 */
	private static final Instant EARLIEST = Instant.parse("2000-01-01T00:00:00Z");
	private static final Instant LATEST = Instant.parse("9999-12-31T00:00:00Z");

	BookingForm {
		name = name == null ? null : name.strip();
		email = blankToNull(email);
		phone = blankToNull(phone);
	}

	BookingRequest toRequest() {
		if (start.isBefore(EARLIEST) || start.isAfter(LATEST)) {
			throw new BusinessException(ErrorCode.INVALID_INPUT, "That start time is not a real one");
		}
		return new BookingRequest(serviceId, staffId, start, name, email, phone);
	}

	private static @Nullable String blankToNull(@Nullable String text) {
		return text == null || text.isBlank() ? null : text.strip();
	}
}
