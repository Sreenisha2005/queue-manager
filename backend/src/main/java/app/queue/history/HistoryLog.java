package app.queue.history;

import app.queue.shared.Actor;
import java.util.Map;
import java.util.UUID;

/**
 * The timeline of who did what. Entries are only ever added.
 *
 * <p>An entry belongs with the change it describes, so {@link #record} must run inside the
 * command's own transaction: called without one, it throws rather than saving an entry on its own.
 */
public interface HistoryLog {

	/**
	 * Adds an entry at the salon's current time.
	 *
	 * @param action what happened, such as {@code BOOKED}
	 * @param subjectId what it happened to, such as the appointment
	 * @param details facts worth keeping, saved as JSON. Never put a customer's email or phone here.
	 * @throws org.springframework.transaction.IllegalTransactionStateException if no transaction is active
	 */
	void record(UUID orgId, Actor actor, String action, UUID subjectId, Map<String, ?> details);
}
