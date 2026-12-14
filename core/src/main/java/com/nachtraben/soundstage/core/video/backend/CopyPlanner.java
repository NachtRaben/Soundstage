package com.nachtraben.soundstage.core.video.backend;

import com.nachtraben.soundstage.core.video.Passthrough;

// How the server plans one picture with the encoders it has; until they have answered, a refusal waits for them.
public final class CopyPlanner {
    private final EncoderFacts facts;

    // Where copies are made: the media module's encoders, as the server tells the planner of them.
    public CopyPlanner(EncoderFacts facts) {
        this.facts = facts == null ? EncoderFacts.NONE : facts;
    }

    public EncoderFacts facts() {
        return facts;
    }

    public Plan.Server server() {
        return new Plan.Server(facts);
    }

    public boolean settled() {
        return facts.settled();
    }

    public Plan plan(Passthrough.Decision pass, Plan.Source source) {
        Plan plan = Plan.decide(pass, source, server());
        return settled() ? plan : plan.awaitingCheck();
    }
}
