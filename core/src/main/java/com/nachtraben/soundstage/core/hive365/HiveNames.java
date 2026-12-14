package com.nachtraben.soundstage.core.hive365;

import java.util.List;
import java.util.Locale;
import java.util.Random;

// The app's random display names ("gentle-loon"), from the same word lists.
public final class HiveNames {
    private static final List<String> ADJECTIVES = List.of(
        "happy", "funky", "groovy", "mellow", "bouncy", "cosmic", "sunny", "jazzy", "fuzzy", "swift", "lucky",
        "brave", "chill", "snappy", "electric", "golden", "wild", "cheeky", "dizzy", "zesty", "amber", "ample",
        "bright", "bubbly", "calm", "candid", "cheery", "clever", "cozy", "crisp", "curious", "dandy", "daring",
        "dapper", "dreamy", "eager", "earnest", "fancy", "fearless", "festive", "fiery", "fluffy", "frosty",
        "gentle", "giddy", "glad", "gleeful", "glossy", "graceful", "grand", "hearty", "honest", "humble", "jolly",
        "jovial", "keen", "kind", "lively", "loyal", "lunar", "merry", "mighty", "minty", "misty", "modest", "nifty",
        "nimble", "noble", "peppy", "perky", "playful", "plucky", "polite", "proud", "quick", "quiet", "radiant",
        "rapid", "regal", "rosy", "royal", "rustic", "savvy", "serene", "shiny", "silky", "sleek", "smooth",
        "snazzy", "snug", "soft", "sparky", "speedy", "spicy", "spry", "steady", "stellar", "stormy", "sturdy",
        "sweet", "tidy", "tiny", "toasty", "topaz", "tranquil", "trusty", "velvet", "vibrant", "vivid", "warm",
        "whimsical", "witty", "woolly", "youthful", "zany", "zippy", "agile", "alpine", "breezy", "buzzy", "comfy",
        "crafty", "cuddly", "dazzling", "dusty", "ember", "fresh", "gallant", "glowing", "hazel", "indigo",
        "lavender", "lemony", "magnetic", "marble", "mossy", "neon", "nutty", "opal", "peachy", "pixel", "plush",
        "quirky", "rhythmic", "scarlet", "solar", "tropical", "twilight", "velvety", "peaceful"
    );

    private static final List<String> ANIMALS = List.of(
        "otter", "badger", "fox", "panda", "falcon", "koala", "lynx", "gecko", "walrus", "heron", "moose", "newt",
        "owl", "puffin", "raven", "seal", "tiger", "whale", "yak", "zebra", "alpaca", "antelope", "armadillo",
        "baboon", "bat", "beaver", "bison", "bobcat", "buffalo", "butterfly", "camel", "capybara", "caribou", "cat",
        "cheetah", "chinchilla", "chipmunk", "cobra", "cockatoo", "condor", "cougar", "coyote", "crane", "crow",
        "deer", "dingo", "dolphin", "donkey", "dove", "dragonfly", "duck", "eagle", "eel", "egret", "elk", "emu",
        "ermine", "ferret", "finch", "firefly", "flamingo", "frog", "gazelle", "gibbon", "giraffe", "goat", "goose",
        "gopher", "gorilla", "grouse", "hamster", "hare", "hawk", "hedgehog", "hippo", "hornet", "horse",
        "hummingbird", "ibex", "ibis", "iguana", "impala", "jackal", "jaguar", "jay", "kangaroo", "kingfisher",
        "kiwi", "kookaburra", "ladybug", "lark", "lemur", "leopard", "lion", "lizard", "llama", "lobster", "loon",
        "macaw", "magpie", "manatee", "marmot", "meerkat", "mink", "mole", "mongoose", "mouse", "narwhal", "ocelot",
        "octopus", "okapi", "orca", "ostrich", "oyster", "parrot", "peacock", "pelican", "penguin", "pheasant",
        "pigeon", "platypus", "pony", "porcupine", "possum", "quail", "quokka", "rabbit", "raccoon", "reindeer",
        "rhino", "robin", "salamander", "sparrow", "squirrel", "starling", "stoat", "swan", "swallow", "tapir",
        "toucan", "turtle", "viper", "vulture", "weasel", "wolf", "wombat", "woodpecker", "wren", "stingray",
        "seahorse"
    );

    private HiveNames() {
    }

    public static String generate(Random random) {
        return ADJECTIVES.get(random.nextInt(ADJECTIVES.size())) + "-" + ANIMALS.get(random.nextInt(ANIMALS.size()));
    }

    // The first letters of the name's first two words, as the app's avatar shows; "?" for none.
    public static String initials(String name) {
        StringBuilder sb = new StringBuilder();
        int words = 0;
        for (String part : name.split("[-\\s_]+")) {
            if (part.isEmpty() || words == 2) continue;
            sb.appendCodePoint(part.codePointAt(0));
            words++;
        }
        return sb.length() == 0 ? "?" : sb.toString().toUpperCase(Locale.ROOT);
    }
}
