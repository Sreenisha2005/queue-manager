package app.queue.bookings.internal;

import app.queue.bookings.Bookings;
import app.queue.identity.SignedInUser;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The owner booking for a customer, by exactly the same rules. The salon is the one the owner is
 * signed in to. SecurityConfig lets only owners reach {@code /api/owner/**}.
 */
@RestController
@RequestMapping("/api/owner/appointments")
class OwnerBookingController {

	private final Bookings bookings;

	OwnerBookingController(Bookings bookings) {
		this.bookings = bookings;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	BookingView book(@AuthenticationPrincipal SignedInUser owner, @RequestHeader("Idempotency-Key") UUID key,
			@Valid @RequestBody BookingForm form) {
		return BookingView.of(bookings.book(owner.orgId(), form.toRequest(), key, owner.actor()));
	}
}
