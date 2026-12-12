package org.mcfb.rescueroute.data;

/** Raised when an export is missing, empty or lacks required columns. Message is shown to staff as-is. */
public class DataLoadException extends RuntimeException {
    public DataLoadException(String message) { super(message); }
}
