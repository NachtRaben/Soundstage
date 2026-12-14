package com.nachtraben.soundstage.core.acoustics.model;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

// The chains a planner has met and the coherence tables of their pairs, each built once off the tick; the pairs least
// recently asked for go past a bound, and a receiver keeps the tables it holds.
public final class ChainTables {
    private static final int MAX_PAIRS = 128;

    private final GroupCoherence law;
    private final Propagation propagation;
    private final Map<Chain.Key, Chain> chains = new HashMap<>();
    private final Map<Long, double[]> pairs = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, double[]> eldest) {
            return size() > MAX_PAIRS;
        }
    };
    private int nextId;

    public ChainTables(GroupCoherence law, Propagation propagation) {
        this.law = law;
        this.propagation = propagation;
    }

    public GroupCoherence law() {
        return law;
    }

    // The part's chain, built the first time it is met: off the tick, when a member's kind or crossover changes.
    public Chain chain(Part p) {
        Chain.Key key = Chain.Key.of(p);
        Chain chain = chains.get(key);
        if (chain == null) {
            chain = new Chain(key, nextId++, law.programme(), propagation.ground(), propagation.air());
            chains.put(key, chain);
        }
        return chain;
    }

    // The pair's table, built for the chain met first against the other.
    double[] table(Chain a, Chain b) {
        Chain first = a.id() <= b.id() ? a : b;
        Chain second = first == a ? b : a;
        long key = ((long) first.id() << 32) | second.id();
        double[] table = pairs.get(key);
        if (table == null) {
            table = law.table(first, second);
            pairs.put(key, table);
        }
        return table;
    }
}
