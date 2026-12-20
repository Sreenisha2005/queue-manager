package app.queue.bookings;

import static app.queue.bookings.Glow.at;
import static org.assertj.core.api.Assertions.assertThat;

import app.queue.demo.SampleSalon;
import app.queue.shared.Actor;
import app.queue.shared.BusinessException;
import app.queue.shared.ErrorCode;
import app.queue.support.IntegrationTest;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Many people booking the same time at once, through the whole booking flow. Each race runs
 * several rounds, because a race that goes wrong only sometimes is still wrong.
 *
 * <p>A deadlock is a failure here, even one the service retried successfully: writers for one
 * stylist queue on that stylist, so these races must never deadlock in the first place. The
 * service counts its retries in {@value #RETRIES}; it must stay where it was.
 */
@IntegrationTest
class BookingRaceTest {

	private static final String RETRIES = "queue.bookings.retries";
	private static final int PEOPLE = 100;

	@Autowired
	Bookings bookings;

	@Autowired
	SampleSalon sampleSalon;

	@Autowired
	JdbcClient jdbc;

	@Autowired
	MeterRegistry meters;

	private final Queue<Throwable> unexpected = new ConcurrentLinkedQueue<>();

	private Glow glow;
	private double retriesBefore;

	@BeforeEach
	void newSalon() {
		glow = Glow.create(sampleSalon, jdbc);
		retriesBefore = retries();
	}

	@AfterEach
	void neverDeadlocked() {
		assertThat(unexpected).as("unexpected failures").isEmpty();
		assertThat(retries() - retriesBefore).as("deadlocks retried").isZero();
	}

	@RepeatedTest(5)
	void oneHundredPeopleBookOnePriyaSlot() throws Exception {
		List<Object> outcomes = race(PEOPLE, person -> () -> bookings.book(glow.orgId(),
				request(glow.priya(), "Person " + person), UUID.randomUUID(), Actor.customer()));

		assertThat(outcomes).filteredOn(Booking.class::isInstance).hasSize(1);
		assertThat(outcomes).filteredOn(o -> o == ErrorCode.SLOT_TAKEN).hasSize(PEOPLE - 1);
		assertThat(appointments()).isEqualTo(1);
		assertThat(activeBlocks()).isEqualTo(1);
	}

	@RepeatedTest(5)
	void oneHundredPeopleBookAnyoneForOneHaircutSlot() throws Exception {
		List<Object> outcomes = race(PEOPLE, person -> () -> bookings.book(glow.orgId(),
				request(null, "Person " + person), UUID.randomUUID(), Actor.customer()));

		assertThat(outcomes).filteredOn(Booking.class::isInstance)
			.extracting(o -> ((Booking) o).staffName())
			.containsExactlyInAnyOrder("Priya", "Ravi");
		assertThat(outcomes).filteredOn(o -> o == ErrorCode.SLOT_TAKEN).hasSize(PEOPLE - 2);
		assertThat(appointments()).isEqualTo(2);
		assertThat(activeBlocks()).isEqualTo(2);
	}

	@RepeatedTest(5)
	void sameKeySentTenTimesAtOnceMakesOneBooking() throws Exception {
		UUID key = UUID.randomUUID();
		BookingRequest request = request(null, "Asha");

		List<Object> outcomes = race(10, person -> () -> bookings.book(glow.orgId(), request, key, Actor.customer()));

		assertThat(outcomes).hasSize(10).allSatisfy(o -> assertThat(o).isInstanceOf(Booking.class));
		assertThat(outcomes).containsOnly(outcomes.getFirst());
		assertThat(appointments()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM customer WHERE org_id = ?").param(glow.orgId()).query(Long.class)
			.single()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM history_entry WHERE org_id = ?").param(glow.orgId())
			.query(Long.class).single()).isEqualTo(1);
	}

	private BookingRequest request(UUID staffId, String name) {
		return new BookingRequest(glow.haircut(), staffId, at("15:00"), name, null, null);
	}

	interface Attempt {
		Booking run();
	}

	/** Releases everyone at once. Each outcome is a Booking, or the refusal's ErrorCode. */
	private List<Object> race(int people, IntFunction<Attempt> attempts) throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		List<Future<Object>> results = new ArrayList<>();
		try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
			for (int i = 0; i < people; i++) {
				Attempt attempt = attempts.apply(i);
				results.add(threads.submit(() -> {
					start.await();
					return outcome(attempt);
				}));
			}
			start.countDown();
		}
		List<Object> outcomes = new ArrayList<>();
		for (Future<Object> result : results) {
			outcomes.add(result.get(1, TimeUnit.MINUTES));
		}
		return outcomes;
	}

	private Object outcome(Attempt attempt) {
		try {
			return attempt.run();
		}
		catch (BusinessException e) {
			if (e.code() != ErrorCode.SLOT_TAKEN) {
				unexpected.add(e);
			}
			return e.code();
		}
		catch (RuntimeException e) {
			unexpected.add(e);
			return e;
		}
	}

	private double retries() {
		return meters.counter(RETRIES).count();
	}

	private long appointments() {
		return jdbc.sql("SELECT count(*) FROM appointment WHERE org_id = ?").param(glow.orgId()).query(Long.class)
			.single();
	}

	private long activeBlocks() {
		return jdbc.sql("SELECT count(*) FROM time_block WHERE org_id = ? AND active").param(glow.orgId())
			.query(Long.class)
			.single();
	}
}
