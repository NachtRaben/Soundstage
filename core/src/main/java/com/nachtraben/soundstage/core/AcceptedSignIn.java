package com.nachtraben.soundstage.core;

import java.util.function.Predicate;

// The sign-in code a page shows: taken as it first arrives at an address the game accepts, and shown only while the
// server's state names that same code at that same address, so a later state cannot point the line elsewhere.
public final class AcceptedSignIn {

    private String code = "";
    private String address = "";

    public synchronized void cleared() {
        code = "";
        address = "";
    }

    public synchronized void received(String code, String address, Predicate<String> accepts) {
        if (code == null || code.isEmpty() || code.equals(this.code) || address == null || !accepts.test(address)) {
            return;
        }
        this.code = code;
        this.address = address;
    }

    public synchronized boolean shows(String code, String address) {
        return code != null && !code.isEmpty() && code.equals(this.code) && this.address.equals(address);
    }
}
