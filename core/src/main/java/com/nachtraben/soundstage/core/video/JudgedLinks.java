package com.nachtraben.soundstage.core.video;

import java.net.URI;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

// A source's link rule as one reader applies it: an address that passed is not judged again while the server's rules
// stay the same, so a file's pieces and a stream's playlist run no pattern and take no lock after the first.
public final class JudgedLinks implements Predicate<URI> {

    private static final int MAX_REMEMBERED = 512;

    private record Judged(Object rules, Set<URI> passed) {}

    private final Predicate<URI> rule;
    private final Supplier<Object> rules;
    private volatile Judged judged = new Judged(new Object(), Set.of());

    // rules: a value that changes whenever the rule's answers may; null from it means judge every time.
    public JudgedLinks(Predicate<URI> rule, Supplier<Object> rules) {
        this.rule = rule;
        this.rules = rules;
    }

    @Override
    public boolean test(URI address) {
        Object now = rules.get();
        if (now == null) return rule.test(address);
        Judged current = judged;
        if (current.rules() != now) {
            current = new Judged(now, ConcurrentHashMap.newKeySet());
            judged = current;
        }
        if (current.passed().contains(address)) return true;
        if (!rule.test(address)) return false;
        if (current.passed().size() < MAX_REMEMBERED) current.passed().add(address);
        return true;
    }
}
