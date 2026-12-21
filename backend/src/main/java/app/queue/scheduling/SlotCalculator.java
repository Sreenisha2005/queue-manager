package app.queue.scheduling;

import app.queue.shared.TimeRange;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Bookable start times. Pure: it reads no database and no clock, so callers pass in everything.
 *
 * <p>A start is offered when it is on the salon's local quarter hour (:00, :15, :30, :45 on the
 * wall clock), lies inside the booking window, and the whole of {@code needed} from that start fits
 * inside one working stretch without touching any reserved time. Ranges include their start and
 * exclude their end, so a service may finish exactly at closing, or start the moment a reservation ends.
 */
public final class SlotCalculator {

	private static final int GRID_MINUTES = 15;

	private SlotCalculator() {
	}

	/**
	 * @param working when the stylist can take customers
	 * @param reserved time already taken
	 * @param needed the service plus its buffer
	 * @param zone the salon's time zone, which decides the quarter-hour grid
	 * @param earliest the earliest allowed start
	 * @param latest the latest allowed start (itself allowed)
	 * @return start times, earliest first, without duplicates
	 */
	public static List<Instant> slots(List<TimeRange> working, List<TimeRange> reserved, Duration needed, ZoneId zone,
			Instant earliest, Instant latest) {
		Objects.requireNonNull(zone);
		Objects.requireNonNull(earliest);
		Objects.requireNonNull(latest);
		if (needed.isNegative() || needed.isZero()) {
			throw new IllegalArgumentException("A service needs some time: " + needed);
		}
		List<TimeRange> stretches = new ArrayList<>(working);
		stretches.sort(Comparator.comparing(TimeRange::start));

		List<Instant> starts = new ArrayList<>();
		for (TimeRange stretch : stretches) {
			Instant from = stretch.start().isAfter(earliest) ? stretch.start() : earliest;
			for (Instant start = nextOnGrid(from, zone); !start.isAfter(latest); start = nextOnGrid(start.plus(Duration.ofMinutes(GRID_MINUTES)), zone)) {
				TimeRange service = new TimeRange(start, start.plus(needed));
				if (service.end().isAfter(stretch.end())) {
					break;
				}
				if (reserved.stream().noneMatch(service::overlaps) && (starts.isEmpty() || start.isAfter(starts.getLast()))) {
					starts.add(start);
				}
			}
		}
		return List.copyOf(starts);
	}

	/** True when the instant is exactly on a local quarter hour in the zone. */
	public static boolean isOnGrid(Instant instant, ZoneId zone) {
		LocalTime local = instant.atZone(zone).toLocalTime();
		return local.getMinute() % GRID_MINUTES == 0 && local.getSecond() == 0 && local.getNano() == 0;
	}

	/**
	 * The first local quarter hour at or after the instant. Walks whole minutes rather than doing
	 * offset arithmetic, so it stays right for any zone offset and across clock changes.
	 */
	private static Instant nextOnGrid(Instant instant, ZoneId zone) {
		Instant minute = instant.truncatedTo(ChronoUnit.MINUTES);
		if (minute.isBefore(instant)) {
			minute = minute.plus(Duration.ofMinutes(1));
		}
		for (int step = 0; step < GRID_MINUTES; step++) {
			if (isOnGrid(minute, zone)) {
				return minute;
			}
			minute = minute.plus(Duration.ofMinutes(1));
		}
		// Only an offset with seconds in it (local mean time before 1900 or so) gets here.
		throw new IllegalArgumentException("No quarter-hour grid in " + zone + " at " + instant);
	}
}
