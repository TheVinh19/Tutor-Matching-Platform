package vn.giasu.common.time;

/**
 * Work that belongs to the demo time shown now but runs in the background: events to send, events to read, emails to deliver. A jump of
 * the demo clock waits for it at every step, because a deadline that such an event sets would otherwise be jumped over.
 */
public interface DemoBacklog {
    /** Does what it can right away; how much is still on its way. */
    long waiting();

    /** Failed at least once and waiting to be tried again: reported, but the clock does not stop for it. */
    default long delayed() { return 0; }
}
