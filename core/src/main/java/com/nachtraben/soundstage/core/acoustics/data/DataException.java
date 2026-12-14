package com.nachtraben.soundstage.core.acoustics.data;

// A data file the model refuses, naming the file, the line and what is wrong with it.
public final class DataException extends RuntimeException {
    public DataException(String file, int line, String message) {
        super(line > 0 ? file + " line " + line + ": " + message : file + ": " + message);
    }
}
