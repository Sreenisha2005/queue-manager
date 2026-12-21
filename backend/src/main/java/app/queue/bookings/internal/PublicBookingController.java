package app.queue.bookings.internal;

import app.queue.bookings.Bookings;
import app.queue.salon.Salon;
import app.queue.salon.SalonDirectory;
import app.queue.shared.Actor;
import app.queue.shared.BusinessException;
import app.queue.shared.ErrorCode;
import app.queue.shared.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Booking without an account. The salon always comes from the slug in the address.
 *
 * <p>Anyone can read these answers, so they hold only what the booking page shows: stylists by
 * name, and never an email or another customer's details.
 */
@RestController
@RequestMapping("/api/public/salons/{slug}")
class PublicBookingController {

	private static final Duration BOOKING_WINDOW = Duration.ofHours(1);

	record SalonView(String slug, String name, String timeZone, String currency, List<ServiceView> services) {
	}

	record ServiceView(UUID id, String name, long durationMinutes, long priceMinor, List<StylistView> staff) {
	}

	record StylistView(UUID id, String name) {
	}

	record SlotsView(List<SlotView> slots) {
	}

	record SlotView(Instant start) {
	}

	private final SalonDirectory directory;

	private final Bookings bookings;

	private final RateLimiter rateLimiter;

	private final int bookingsPerHour;

	PublicBookingController(SalonDirectory directory, Bookings bookings, RateLimiter rateLimiter,
			@Value("${queue.limits.bookings-per-hour}") int bookingsPerHour) {
		this.directory = directory;
		this.bookings = bookings;
		this.rateLimiter = rateLimiter;
		this.bookingsPerHour = bookingsPerHour;
	}

	@GetMapping
	SalonView salon(@PathVariable String slug) {
		Salon salon = directory.bySlug(slug);
		List<ServiceView> services = directory.services(salon.orgId())
			.stream()
			.map(service -> new ServiceView(service.id(), service.name(), service.duration().toMinutes(),
					service.priceMinor(),
					directory.qualifiedStaff(salon.orgId(), service.id())
						.stream()
						.map(stylist -> new StylistView(stylist.id(), stylist.displayName()))
						.toList()))
			.toList();
		return new SalonView(salon.slug(), salon.name(), salon.zone().getId(), salon.currency(), services);
	}

	@GetMapping("/slots")
	SlotsView slots(@PathVariable String slug, @RequestParam UUID serviceId,
			@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day,
			@RequestParam(required = false) @Nullable UUID staffId) {
		if (day.getYear() < 2000 || day.getYear() > 9999) {
			throw new BusinessException(ErrorCode.INVALID_INPUT, "Please give the day as YYYY-MM-DD");
		}
		Salon salon = directory.bySlug(slug);
		return new SlotsView(bookings.availableSlots(salon.orgId(), serviceId, staffId, day)
			.stream()
			.map(slot -> new SlotView(slot.start()))
			.toList());
	}

	@PostMapping("/appointments")
	@ResponseStatus(HttpStatus.CREATED)
	BookingView book(@PathVariable String slug, @RequestHeader("Idempotency-Key") UUID key,
			@Valid @RequestBody BookingForm form, HttpServletRequest request) {
		// Behind the proxy this is the visitor's own address (server.forward-headers-strategy).
		rateLimiter.check("public-booking", request.getRemoteAddr(), bookingsPerHour, BOOKING_WINDOW);
		Salon salon = directory.bySlug(slug);
		return BookingView.of(bookings.book(salon.orgId(), form.toRequest(), key, Actor.customer()));
	}
}
