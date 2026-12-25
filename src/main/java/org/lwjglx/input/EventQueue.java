package org.lwjglx.input;

/**
 * Internal utility class to keep track of event positions in an array. When the array is full the position will wrap to
 * the beginning.
 */
class EventQueue {

    private final int maxEvents;
    private int eventCount = 0;
    private volatile int volatileEventCount = 0;
    private int readEventPos = 0;
    private volatile int currentEventPos = 0;
    private int writeEventPos = 1;
    private long lastDroppedMessageMs = 0;

    EventQueue(int maxEvents) {
        this.maxEvents = Math.max(2, maxEvents);
    }

    /**
     * add event to the queue
     */
    synchronized void add() {
        addUnlocked();
    }

    /**
     * Add event to the queue. Caller must ensure exclusive access (e.g. holding {@code Mouse.MOUSE_LOCK}).
     */
    void addUnlocked() {
        eventCount++; // increment event count

        writeEventPos++; // increment next event position
        if (writeEventPos >= maxEvents) writeEventPos = 0; // wrap next event position

        if (writeEventPos == readEventPos) {
            readEventPos++;
            eventCount--;
            long ms = System.currentTimeMillis();
            if (ms - lastDroppedMessageMs > 1000) {
                lastDroppedMessageMs = ms;
                System.out.println("Dropping LWJGL input events due to not frequent enough polling");
            }
        } // skip oldest event is queue full
        if (readEventPos >= maxEvents) readEventPos = 0; // wrap current event position
        currentEventPos = readEventPos;
        volatileEventCount = eventCount;
    }

    /**
     * Increment the event queue
     *
     * @return - true if there is an event available
     */
    boolean next() {
        if (volatileEventCount == 0) return false;
        synchronized (this) {
            if (eventCount == 0) return false;

            eventCount--; // decrement event count
            readEventPos++; // increment current event position
            if (readEventPos >= maxEvents) readEventPos = 0; // wrap current event position
            currentEventPos = readEventPos;
            volatileEventCount = eventCount;

            return true;
        }
    }

    synchronized int getEventCount() {
        return eventCount;
    }

    int getEventCountUnlocked() {
        return eventCount;
    }

    int getMaxEvents() {
        return maxEvents;
    }

    int getCurrentPos() {
        return currentEventPos;
    }

    synchronized int getLastWrittenPos() {
        return getLastWrittenPosUnlocked();
    }

    int getLastWrittenPosUnlocked() {
        final int pos = writeEventPos - 1;
        return pos < 0 ? maxEvents - 1 : pos;
    }

    synchronized int getNextPos() {
        return writeEventPos;
    }

    int getNextPosUnlocked() {
        return writeEventPos;
    }
}
