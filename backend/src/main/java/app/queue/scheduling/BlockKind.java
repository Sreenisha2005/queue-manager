package app.queue.scheduling;

/** What a stretch of reserved staff time is for. */
public enum BlockKind {
	/** A booked appointment; the only kind that points at an appointment. */
	APPOINTMENT,
	/** A walk-in who has been called. */
	TICKET,
	/** Time held for a walk-in who has waited too long. */
	WAIT_LIMIT,
	BREAK
}
