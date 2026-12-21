package app.queue.bookings.internal;

import app.queue.bookings.Booking;
import app.queue.bookings.BookingRequest;
import app.queue.bookings.Bookings;
import app.queue.bookings.Slot;
import app.queue.history.HistoryLog;
import app.queue.salon.Salon;
import app.queue.salon.SalonDirectory;
import app.queue.salon.ServiceOffering;
import app.queue.salon.StaffMember;
import app.queue.scheduling.BlockKind;
import app.queue.scheduling.SlotCalculator;
import app.queue.scheduling.StaffCalendar;
import app.queue.shared.Actor;
import app.queue.shared.BusinessException;
import app.queue.shared.ErrorCode;
import app.queue.shared.SalonClock;
import app.queue.shared.TimeRange;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The booking rules of design section 4.2, checked at the moment of saving.
 *
 * <p>Who gets a contested time is decided by the database: {@link StaffCalendar#reserve} lets one
 * request through and refuses the rest with {@code SLOT_TAKEN}. Each stylist is tried in a
 * transaction of its own, because PostgreSQL abandons a transaction after a refused write. The
 * request key is inserted first in that transaction, so a simultaneous request with the same key
 * waits for the first one and then returns its booking instead of making a second.
 *
 * <p>Customers' email and phone are saved with the customer, and nowhere else: never logged, never
 * in the history or an error message. The request hash that guards a key is one-way (SHA-256).
 */
@Service
class BookingService implements Bookings {

	static final Duration MIN_AHEAD = Duration.ofMinutes(30);
	static final Duration MAX_AHEAD = Duration.ofDays(30);
	/** Design section 7: a deadlock is retried up to 3 times, then the answer is TRY_AGAIN. */
	static final int MAX_RETRIES = 3;

	private static final String DEADLOCK = "40P01";
	private static final String SERIALIZATION_FAILURE = "40001";

	private final SalonDirectory directory;
	private final StaffCalendar calendar;
	private final HistoryLog history;
	private final SalonClock clock;
	private final JdbcClient jdbc;
	private final TransactionTemplate transactions;
	private final Counter retries;

	BookingService(SalonDirectory directory, StaffCalendar calendar, HistoryLog history, SalonClock clock,
			JdbcClient jdbc, PlatformTransactionManager transactionManager, MeterRegistry meters) {
		this.directory = directory;
		this.calendar = calendar;
		this.history = history;
		this.clock = clock;
		this.jdbc = jdbc;
		this.transactions = new TransactionTemplate(transactionManager);
		this.retries = Counter.builder("queue.bookings.retries")
			.description("Booking attempts retried after a database deadlock")
			.register(meters);
	}

	@Override
	public List<Slot> availableSlots(UUID orgId, UUID serviceId, UUID staffId, LocalDate day) {
		Objects.requireNonNull(orgId);
		Objects.requireNonNull(serviceId);
		Objects.requireNonNull(day);
		ServiceOffering service = directory.service(orgId, serviceId);
		Salon salon = directory.byOrg(orgId);
		List<StaffMember> stylists = qualified(orgId, serviceId, staffId, day);

		Map<UUID, List<TimeRange>> working = new LinkedHashMap<>();
		for (StaffMember stylist : stylists) {
			working.put(stylist.id(), directory.workingTimes(orgId, stylist.id(), day));
		}
		Optional<TimeRange> span = span(working.values().stream().flatMap(List::stream).toList());
		if (span.isEmpty()) {
			return List.of();
		}
		Map<UUID, List<TimeRange>> reserved = calendar.reserved(orgId, working.keySet(), span.get());

		Instant now = clock.now(orgId);
		Duration needed = service.duration().plus(service.buffer());
		TreeMap<Instant, List<UUID>> byStart = new TreeMap<>();
		// Stylists are in name order, so each slot lists them by name.
		for (StaffMember stylist : stylists) {
			for (Instant start : SlotCalculator.slots(working.get(stylist.id()), reserved.get(stylist.id()), needed,
					salon.zone(), now.plus(MIN_AHEAD), now.plus(MAX_AHEAD))) {
				byStart.computeIfAbsent(start, s -> new ArrayList<>()).add(stylist.id());
			}
		}
		return byStart.entrySet().stream().map(e -> new Slot(e.getKey(), e.getValue())).toList();
	}

	@Override
	public Booking book(UUID orgId, BookingRequest request, UUID idempotencyKey, Actor actor) {
		Objects.requireNonNull(orgId);
		Objects.requireNonNull(request);
		Objects.requireNonNull(idempotencyKey);
		Objects.requireNonNull(actor);
		if (TransactionSynchronizationManager.isActualTransactionActive()) {
			throw new IllegalStateException("Booking runs its own transactions; call it outside one");
		}
		String requestHash = hash(request);

		// A repeated key is answered before any other check, so a retry still gets its booking
		// after the time has been taken (by that booking) or has slipped inside 30 minutes.
		Optional<Booking> earlier = earlierBooking(orgId, idempotencyKey, requestHash);
		if (earlier.isPresent()) {
			return earlier.get();
		}

		if (request.serviceId() == null || request.start() == null || request.customerName() == null
				|| request.customerName().isBlank()) {
			throw new BusinessException(ErrorCode.INVALID_INPUT, "A booking needs a service, a start time and a name");
		}
		ServiceOffering service = directory.service(orgId, request.serviceId());
		Salon salon = directory.byOrg(orgId);
		Instant start = request.start();
		if (!SlotCalculator.isOnGrid(start, salon.zone())) {
			throw new BusinessException(ErrorCode.INVALID_START, "Bookings start on the quarter hour");
		}
		Instant now = clock.now(orgId);
		if (start.isBefore(now.plus(MIN_AHEAD))) {
			throw new BusinessException(ErrorCode.TOO_SOON, "That time is less than 30 minutes away");
		}
		if (start.isAfter(now.plus(MAX_AHEAD))) {
			throw new BusinessException(ErrorCode.TOO_FAR, "Bookings open 30 days ahead");
		}

		LocalDate day = start.atZone(salon.zone()).toLocalDate();
		TimeRange during = new TimeRange(start, start.plus(service.duration()).plus(service.buffer()));
		List<StaffMember> candidates = qualified(orgId, service.id(), request.staffId(), day).stream()
			.filter(stylist -> directory.workingTimes(orgId, stylist.id(), day).stream().anyMatch(w -> w.contains(during)))
			.toList();
		if (candidates.isEmpty()) {
			throw new BusinessException(ErrorCode.OUTSIDE_HOURS, "Nobody works then");
		}
		if (request.staffId() == null) {
			candidates = leastBookedFirst(orgId, candidates, salon, day);
		}

		Attempt attempt = new Attempt(orgId, salon, service, request, idempotencyKey, requestHash, actor, during);
		for (StaffMember stylist : candidates) {
			try {
				return withRetries(() -> transactions.execute(tx -> bookWith(attempt, stylist)));
			}
			catch (BusinessException e) {
				if (e.code() != ErrorCode.SLOT_TAKEN) {
					throw e;
				}
				// Rolled back; try the next stylist.
			}
		}
		throw new BusinessException(ErrorCode.SLOT_TAKEN, "That time has just been taken");
	}

	/** Everything one booking needs, tried with one stylist at a time. */
	private record Attempt(UUID orgId, Salon salon, ServiceOffering service, BookingRequest request, UUID key,
			String requestHash, Actor actor, TimeRange during) {
	}

	private Booking bookWith(Attempt a, StaffMember stylist) {
		UUID appointmentId = UUID.randomUUID();
		Instant now = clock.now(a.orgId());
		// First, so a simultaneous request with the same key waits here for this one to finish.
		int claimed = jdbc.sql("""
				INSERT INTO idempotency_key (org_id, key, request_hash, appointment_id, created_at)
				VALUES (:org, :key, :hash, :appointment, :now)
				ON CONFLICT (org_id, key) DO NOTHING""")
			.param("org", a.orgId())
			.param("key", a.key())
			.param("hash", a.requestHash())
			.param("appointment", appointmentId)
			.param("now", utc(now))
			.update();
		if (claimed == 0) {
			// The same key was used by a request that has committed meanwhile.
			return earlierBooking(a.orgId(), a.key(), a.requestHash())
				.orElseThrow(() -> new IllegalStateException("A claimed request key has no booking"));
		}

		UUID customerId = UUID.randomUUID();
		BookingRequest request = a.request();
		jdbc.sql("INSERT INTO customer (id, org_id, name, email, phone) VALUES (:id, :org, :name, :email, :phone)")
			.param("id", customerId)
			.param("org", a.orgId())
			.param("name", request.customerName().strip())
			.param("email", request.email())
			.param("phone", request.phone())
			.update();
		ServiceOffering service = a.service();
		jdbc.sql("""
				INSERT INTO appointment (id, org_id, branch_id, customer_id, service_id, requested_staff_id,
				                         price_minor, currency, duration_min, buffer_min, created_at)
				VALUES (:id, :org, :branch, :customer, :service, :requested, :price, :currency, :duration, :buffer, :now)""")
			.param("id", appointmentId)
			.param("org", a.orgId())
			.param("branch", a.salon().branchId())
			.param("customer", customerId)
			.param("service", service.id())
			.param("requested", request.staffId())
			.param("price", service.priceMinor())
			.param("currency", a.salon().currency())
			.param("duration", service.duration().toMinutes())
			.param("buffer", service.buffer().toMinutes())
			.param("now", utc(now))
			.update();
		calendar.reserve(a.orgId(), stylist.id(), a.during(), BlockKind.APPOINTMENT, appointmentId);

		Booking booking = new Booking(appointmentId, service.name(), stylist.id(), stylist.displayName(),
				a.during().start(), a.during().start().plus(service.duration()), service.priceMinor(), a.salon().currency());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("serviceId", service.id().toString());
		details.put("serviceName", service.name());
		details.put("staffId", stylist.id().toString());
		details.put("requestedStaffId", request.staffId() == null ? null : request.staffId().toString());
		details.put("start", booking.start().toString());
		details.put("end", booking.end().toString());
		details.put("priceMinor", booking.priceMinor());
		details.put("currency", booking.currency());
		history.record(a.orgId(), a.actor(), "BOOKED", appointmentId, details);
		return booking;
	}

	/** The stylists who may do the service: the one asked for, or everyone qualified, by name. */
	private List<StaffMember> qualified(UUID orgId, UUID serviceId, UUID staffId, LocalDate day) {
		List<StaffMember> qualified = directory.qualifiedStaff(orgId, serviceId);
		if (staffId == null) {
			if (qualified.isEmpty()) {
				throw new BusinessException(ErrorCode.STAFF_NOT_QUALIFIED, "Nobody offers that service");
			}
			return qualified;
		}
		Optional<StaffMember> chosen = qualified.stream().filter(s -> s.id().equals(staffId)).findFirst();
		if (chosen.isPresent()) {
			return List.of(chosen.get());
		}
		// Not qualified, or not a stylist of this salon at all: the directory tells which
		// (NOT_FOUND for a stranger), so a stylist of another salon looks like no stylist.
		directory.workingTimes(orgId, staffId, day);
		throw new BusinessException(ErrorCode.STAFF_NOT_QUALIFIED, "That stylist doesn't offer this service");
	}

	/**
	 * Fewest booked minutes on that local day first (design 4.2); ties keep the name order.
	 * Booked means appointments: breaks and other reserved time don't count.
	 */
	private List<StaffMember> leastBookedFirst(UUID orgId, List<StaffMember> stylists, Salon salon, LocalDate day) {
		record Booked(UUID staffId, long minutes) {
		}
		Map<UUID, Long> minutes = new HashMap<>();
		jdbc.sql("""
				SELECT staff_id, sum(extract(epoch FROM upper(during) - lower(during)))::bigint / 60 AS minutes
				FROM time_block
				WHERE org_id = :org AND staff_id IN (:staff) AND active AND kind = 'APPOINTMENT'
				  AND during && tstzrange(:from, :to, '[)')
				GROUP BY staff_id""")
			.param("org", orgId)
			.param("staff", stylists.stream().map(StaffMember::id).toList())
			.param("from", utc(day.atStartOfDay(salon.zone()).toInstant()))
			.param("to", utc(day.plusDays(1).atStartOfDay(salon.zone()).toInstant()))
			.query((rs, n) -> new Booked(rs.getObject("staff_id", UUID.class), rs.getLong("minutes")))
			.list()
			.forEach(booked -> minutes.put(booked.staffId(), booked.minutes()));
		List<StaffMember> ordered = new ArrayList<>(stylists);
		ordered.sort(Comparator.comparingLong(s -> minutes.getOrDefault(s.id(), 0L)));
		return ordered;
	}

	/**
	 * The booking an earlier request with this key made, if there is one.
	 *
	 * @throws BusinessException {@code KEY_REUSED} if the key was used for a different request
	 */
	private Optional<Booking> earlierBooking(UUID orgId, UUID key, String requestHash) {
		record Claimed(String hash, UUID appointmentId) {
		}
		Optional<Claimed> claimed = jdbc.sql("SELECT request_hash, appointment_id FROM idempotency_key WHERE org_id = ? AND key = ?")
			.params(orgId, key)
			.query((rs, n) -> new Claimed(rs.getString("request_hash"), rs.getObject("appointment_id", UUID.class)))
			.optional();
		if (claimed.isEmpty()) {
			return Optional.empty();
		}
		if (!claimed.get().hash().equals(requestHash)) {
			throw new BusinessException(ErrorCode.KEY_REUSED, "That request key was already used for a different booking");
		}
		// The stylist and time live in the plan (time_block), which only scheduling writes; reading is fine.
		return Optional.of(jdbc.sql("""
				SELECT a.id, s.name AS service_name, b.staff_id, m.display_name, lower(b.during) AS starts,
				       a.duration_min, a.price_minor, a.currency
				FROM appointment a
				JOIN service s ON s.org_id = a.org_id AND s.id = a.service_id
				JOIN LATERAL (SELECT staff_id, during FROM time_block t
				              WHERE t.org_id = a.org_id AND t.appointment_id = a.id
				              ORDER BY t.active DESC LIMIT 1) b ON true
				JOIN staff_member m ON m.org_id = a.org_id AND m.id = b.staff_id
				WHERE a.org_id = ? AND a.id = ?""")
			.params(orgId, claimed.get().appointmentId())
			.query((rs, n) -> {
				Instant start = rs.getObject("starts", OffsetDateTime.class).toInstant();
				return new Booking(rs.getObject("id", UUID.class), rs.getString("service_name"),
						rs.getObject("staff_id", UUID.class), rs.getString("display_name"), start,
						start.plus(Duration.ofMinutes(rs.getInt("duration_min"))), rs.getLong("price_minor"),
						rs.getString("currency"));
			})
			.single());
	}

	interface Work<T> {
		T run();
	}

	/** Runs one stylist's transaction, again after a deadlock, up to {@value #MAX_RETRIES} more times. */
	private <T> T withRetries(Work<T> work) {
		for (int retry = 0;; retry++) {
			try {
				return work.run();
			}
			catch (RuntimeException e) {
				if (!isTransient(e)) {
					throw e;
				}
				if (retry == MAX_RETRIES) {
					throw new BusinessException(ErrorCode.TRY_AGAIN, "The salon is busy; please try again");
				}
				retries.increment();
			}
		}
	}

	private static boolean isTransient(Throwable e) {
		for (Throwable cause = e; cause != null; cause = cause.getCause()) {
			if (cause instanceof SQLException sql
					&& (DEADLOCK.equals(sql.getSQLState()) || SERIALIZATION_FAILURE.equals(sql.getSQLState()))) {
				return true;
			}
		}
		return false;
	}

	/** One-way: tells requests apart without keeping their details readable. */
	private static String hash(BookingRequest request) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			for (Object field : new Object[] { request.serviceId(), request.staffId(), request.start(),
					request.customerName(), request.email(), request.phone() }) {
				// Length-prefixed, so ("ab", "c") and ("a", "bc") differ; null differs from "".
				String text = field == null ? "" : field.toString();
				digest.update((field == null ? "-" : text.length() + ":").getBytes(StandardCharsets.UTF_8));
				digest.update(text.getBytes(StandardCharsets.UTF_8));
				digest.update((byte) 0);
			}
			return HexFormat.of().formatHex(digest.digest());
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private static Optional<TimeRange> span(List<TimeRange> ranges) {
		return ranges.stream()
			.reduce((a, b) -> new TimeRange(a.start().isBefore(b.start()) ? a.start() : b.start(),
					a.end().isAfter(b.end()) ? a.end() : b.end()));
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}
}
