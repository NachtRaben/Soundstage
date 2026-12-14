package com.nachtraben.soundstage.api;

/**
 * How a library stands. A {@link State#MISCONFIGURED} library is listed to operators alone, with its message saying
 * what to do; players never see it. {@link State#UNREACHABLE} libraries stay listed for everyone.
 */
public record LibraryStatus(State state, String message) {
    /** The most characters of a message an operator is shown; longer is cut, and web addresses are left out. */
    public static final int MAX_MESSAGE = 200;
    public static final LibraryStatus OK = new LibraryStatus(State.OK, "");

    /** Constants may be added within 1.x. */
    public enum State {
        /** Working. */
        OK,
        /** Needs setting up by an operator before it can list anything. */
        MISCONFIGURED,
        /** Set up, but its server does not answer now. */
        UNREACHABLE
    }

    public LibraryStatus {
        state = state == null ? State.OK : state;
        message = message == null ? "" : message;
    }

    /** A library an operator must set up; the message says what to do, in words an operator knows. */
    public static LibraryStatus misconfigured(String message) {
        return new LibraryStatus(State.MISCONFIGURED, message);
    }

    /** A library whose server does not answer; the message is shown to operators with a failed or empty page. */
    public static LibraryStatus unreachable(String message) {
        return new LibraryStatus(State.UNREACHABLE, message);
    }

    /** Whether the state is {@link State#OK}. */
    public boolean ok() {
        return state == State.OK;
    }
}
