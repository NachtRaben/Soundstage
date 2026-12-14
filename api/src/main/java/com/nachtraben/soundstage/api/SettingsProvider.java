package com.nachtraben.soundstage.api;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * A group of lines on the Server settings page, which only operators open, registered with
 * {@link Registrar#settings} on the server side. An add-on implements it; methods added within 1.x are default methods.
 * An exception from any method is caught and logged, and counts as no answer.
 *
 * <p>Soundstage calls the methods that take a {@link Requester}: the operator who has the page open, made the change
 * or pressed the button. Their {@link Requester#language()} lets the add-on word every text in that operator's
 * language, from its own translations, since the operator's game may not have the add-on. Each of those methods calls
 * the one without a {@link Requester} unless the add-on overrides it, so an add-on that words its lines in one language
 * implements only those.
 *
 * <p>{@link #title(Requester)} and {@link #rows(Requester)} are read on the server thread whenever the page is drawn
 * for an operator, so they answer at once from memory. {@link #change(Requester, String, Object)} and
 * {@link #press(Requester, String)} run on Soundstage's add-on threads with a 10 second timeout. Every text is shown
 * as written.
 */
public interface SettingsProvider {
    /** The group's name on the page. */
    String title();

    /**
     * The group's name on the page, for one operator.
     *
     * @param operator the operator the page is drawn for
     */
    default String title(Requester operator) {
        return title();
    }

    /**
     * The lines as they are now, at most 40. Keys are 1 to 32 of {@code a-z}, {@code 0-9} and {@code _}, and unique
     * across the add-on.
     */
    List<SettingRow> rows();

    /**
     * The lines as they are now, for one operator. Only their words (title, help and note) may follow the operator's
     * language: each line's key, kind, range and options are the same for every operator, since a change is checked
     * against the line as that operator was shown it and arrives as one of its options.
     *
     * @param operator the operator the page is drawn for
     */
    default List<SettingRow> rows(Requester operator) {
        return rows();
    }

    /**
     * Applies a change already checked against its row: a {@code Boolean} for a switch, an {@code Integer} within the
     * row's range for a number, a {@code String} for text, an address, a secret or a choice, and a {@code List} of
     * strings for a list.
     *
     * @return null or "" when applied, else why not, shown to the operator as written
     */
    String change(String key, Object value);

    /**
     * Applies a change one operator made, as {@link #change(String, Object)} does.
     *
     * @param operator the operator who made the change
     * @return null or "" when applied, else why not, shown to that operator as written
     */
    default String change(Requester operator, String key, Object value) {
        return change(key, value);
    }

    /**
     * A {@link SettingRow.Kind#BUTTON} line was pressed.
     *
     * @return the answer, shown as the line's note
     */
    default CompletableFuture<String> press(String key) {
        return CompletableFuture.completedFuture("");
    }

    /**
     * A {@link SettingRow.Kind#BUTTON} line was pressed by one operator.
     *
     * @param operator the operator who pressed it
     * @return the answer, shown as the line's note to every operator with the page open
     */
    default CompletableFuture<String> press(Requester operator, String key) {
        return press(key);
    }
}
