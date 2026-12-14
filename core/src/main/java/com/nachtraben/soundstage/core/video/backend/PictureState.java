package com.nachtraben.soundstage.core.video.backend;

import com.nachtraben.soundstage.core.video.BandwidthRule;
import com.nachtraben.soundstage.core.video.HardwareCopy;
import com.nachtraben.soundstage.core.video.Lasting;
import com.nachtraben.soundstage.core.video.NoPictureReason;
import com.nachtraben.soundstage.core.video.PassWatch;
import com.nachtraben.soundstage.core.video.Passthrough;
import com.nachtraben.soundstage.core.video.PictureAdmission;
import com.nachtraben.soundstage.core.video.PictureCopy;
import com.nachtraben.soundstage.core.video.PictureSize;
import com.nachtraben.soundstage.core.video.PictureWatchers;
import com.nachtraben.soundstage.core.video.SlowRetry;
import com.nachtraben.soundstage.core.video.VideoStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;

// One track's picture across its runs: what each run carries, what the picture waits for and why there is none.
// The runs' threads and the viewers stay with the track, which answers through Outside.
public final class PictureState {

    private static final Logger LOGGER = LoggerFactory.getLogger("Soundstage");
    // Each refusal leaves one more copy out of a track's plans, this many a track: a card that claims all four codecs
    // may refuse each, then two of the processor's.
    static final int MAX_REFUSED_REPLANS = 6;
    // A copy lost with its decoder process is planned again as it was once a track, so one play crashes it at most
    // twice: three crashes in one mode turn the card's decoders off for every receiver.
    static final int MAX_PROCESS_REPLANS = 1;

    // Why the picture was given up for the track. A size or bandwidth refusal can come back; FOR_GOOD comes back only
    // when no copy kept pace, once the server has room again, and never after a copy failed.
    public enum GivenUp {
        NONE,
        FOR_GOOD,
        TOO_LARGE,
        OVER_BANDWIDTH
    }

    // A track on its library's own path waits for a screen linked part-way, then for a place on the server.
    public enum OwnPath {
        PLAYING,
        AWAITING_SCREEN,
        AWAITING_PLACE
    }

    // What a decision asks of the track's source, its viewers and the server, for the source it is about.
    public interface Outside {
        boolean hasVideo();

        boolean pictureOptional();

        int pictureLines();

        Passthrough.Decision passthrough();

        Plan plan(Passthrough.Decision decision);

        boolean settled();

        boolean pictureWanted();

        boolean takePlace();

        void releasePlace();

        void abandon(NoPictureReason why);

        // Nobody has been sent the picture for PictureWatchers.UNWATCHED_NANOS.
        default boolean unwatched() {
            return false;
        }

        // Some player has watched long enough to decide the picture's form.
        default boolean watched() {
            return true;
        }
    }

    // What a run carries: its plan, the stream it passes on, whether it has a picture at all, and whether its picture
    // waits for someone to watch (its sound plays and its displays wait, with no copy made).
    public record Run(Plan plan, VideoStream stream, boolean passes, boolean picture, boolean parked) {}

    private final String describes;

    private volatile GivenUp givenUp = GivenUp.NONE;
    private volatile OwnPath ownPath = OwnPath.PLAYING;
    private volatile boolean waitingForPlace;
    private volatile boolean waitingForCheck;
    // A run that passed its picture on before the server's check settled is made again as a copy if the check allows.
    private volatile boolean passedUnchecked;
    // A copy for one viewer that couldn't be made left the picture passed on; it stays so for the track, or every hold
    // would restart the film to try again.
    private volatile boolean fellBack;
    private volatile int bandwidthHeight;
    private final Lasting bandwidthOver = new Lasting(PassWatch.HOLD_NANOS);
    private volatile boolean heldOut;
    private volatile String heldReason = "";
    private volatile boolean givingUp;
    private volatile int stepHeight;
    private volatile NoPictureReason why = NoPictureReason.NONE;
    private volatile Plan.Refused refusedCopies = Plan.Refused.NONE;
    private volatile int refusedReplans;
    private volatile int processReplans;
    private volatile PictureAdmission.Kind lastRefusal = PictureAdmission.Kind.ADMITTED;
    private volatile boolean runPasses;
    private volatile boolean runCarriesPicture;
    // This run's copy was already asked to start again for an encoder switched off since it opened.
    private volatile boolean encoderRetaken;
    private volatile boolean parked;
    // Taken off for want of room (given up for falling behind, or held out): it asks again only with room for it.
    private volatile boolean returning;
    // Given up for falling behind: it tries again on the track's retry schedule, once the server has room.
    private volatile boolean retryWaits;
    private boolean retryWaitTold;
    private final PassWatch passWatch = new PassWatch();
    private boolean givenUpTold;
    private boolean refusalTold;
    private boolean checkWaitTold;

    public PictureState(String describes) {
        this.describes = describes;
    }

    // What the next run carries: the picture passed on, a copy, or sound alone while the picture waits or is refused.
    public Run decide(Outside outside) {
        waitingForCheck = false;
        encoderRetaken = false;
        boolean copiedLast = parked || runCarriesPicture && !runPasses;
        Passthrough.Decision decision = outside.hasVideo() && outside.pictureWanted() && givenUp == GivenUp.NONE
                ? outside.passthrough() : null;
        // Planned as each copy starts; a change in who watches is acted on only once it has lasted ten seconds.
        Plan plan = outside.hasVideo() ? outside.plan(decision) : null;
        if (plan != null && decision != null && decision.fallback() != null
                && (fellBack || !copyPossible(plan, outside))) {
            Plan sent = outside.plan(decision.fallback());
            if (sent.kind() == Plan.Kind.PASS) {
                if (!fellBack) {
                    LOGGER.info("{} sends its picture as it is: {}, and no copy can be made for them now, "
                            + "so they see what is playing instead.", describes, decision.detail());
                }
                decision = decision.fallback();
                plan = sent;
                fellBack = true;
            }
        }
        boolean forBandwidth = decision != null && decision.forBandwidth();
        if (forBandwidth && decision.fitHeight() > 0) {
            bandwidthHeight = bandwidthHeight > 0 ? Math.min(bandwidthHeight, decision.fitHeight())
                    : decision.fitHeight();
        }
        boolean nothingFits = forBandwidth && plan != null && plan.why() != Plan.Why.CHECKING
                && (decision.fitHeight() == BandwidthRule.NOTHING_FITS || plan.why() == Plan.Why.NEEDS_CARD);
        boolean parks = parks(outside, plan, nothingFits, copiedLast);
        boolean pass = !parks && plan != null && plan.kind() == Plan.Kind.PASS;
        boolean picture;
        if (parks) {
            park(outside);
            picture = false;
        } else if (pass) {
            outside.releasePlace();
            takeHeldOut();
            waitingForPlace = false;
            picture = true;
        } else if (nothingFits && outside.hasVideo() && (!outside.pictureOptional() || outside.pictureWanted())) {
            refuseBandwidth(outside);
            picture = false;
        } else {
            picture = pictureFor(outside, plan);
            if (picture && plan != null && plan.why() == Plan.Why.NO_ENCODER) {
                outside.releasePlace();
                why = NoPictureReason.NO_ENCODER;
                picture = false;
                if (!refusalTold) {
                    refusalTold = true;
                    LOGGER.info("{} plays with sound only: {}.", describes, plan.detail());
                }
                outside.abandon(why);
            }
        }
        if (parked && !parks) {
            LOGGER.info("{} plans its picture again: someone watches its displays.", describes);
        }
        parked = parks;
        runPasses = pass;
        passedUnchecked = pass && !outside.settled();
        if (picture) {
            why = NoPictureReason.NONE;
            returning = false;
        }
        passWatch.startRun(pass, !picture);
        return new Run(plan, pass ? decision.stream() : null, pass, picture, parks);
    }

    // A copy nobody has watched for five minutes stops, and the picture is planned again once someone watches; a run
    // starting so waits likewise rather than start a copy. A refusal keeps its own card.
    private boolean parks(Outside outside, Plan plan, boolean nothingFits, boolean copiedLast) {
        if (plan == null || nothingFits || givenUp != GivenUp.NONE || !outside.hasVideo()) return false;
        if (outside.pictureOptional() && !outside.pictureWanted()) return false;
        boolean copies = plan.kind() == Plan.Kind.COPY || copiedLast && plan.kind() == Plan.Kind.PASS;
        return copies && outside.unwatched();
    }

    // No place is needed while nothing is made, so a hold-out is moot too; the displays wait with no reason given.
    private void park(Outside outside) {
        outside.releasePlace();
        takeHeldOut();
        waitingForPlace = false;
        why = NoPictureReason.NONE;
        if (parked) return;
        LOGGER.info("{} makes no picture for now: nobody has watched its displays for {} minutes. Its "
                + "sound plays on, and the picture starts when someone watches.", describes,
                PictureWatchers.UNWATCHED_NANOS / 60_000_000_000L);
    }

    // Set once the run has started, which is when the viewers' questions start reading it.
    public void runCarries(boolean picture) {
        runCarriesPicture = picture;
    }

    // Whether a copy planned for one viewer can be made now: a refusal or a busy server leaves the room's picture
    // as it is.
    private static boolean copyPossible(Plan plan, Outside outside) {
        if (plan.why() == Plan.Why.CHECKING) return true;
        if (plan.kind() != Plan.Kind.COPY) return false;
        return outside.takePlace();
    }

    private boolean pictureFor(Outside outside, Plan plan) {
        boolean wanted = !outside.pictureOptional() || outside.pictureWanted() && givenUp == GivenUp.NONE;
        if (outside.hasVideo() && wanted && plan != null && plan.why() == Plan.Why.CHECKING) {
            waitForCheck(outside);
            return false;
        }
        if (outside.hasVideo() && wanted && plan != null && plan.why() == Plan.Why.NEEDS_CARD) {
            refuseLarge(outside);
            return false;
        }
        // A picture its sound cannot be had without plays whatever the answer; asking counts it among the places.
        if (!outside.pictureOptional()) {
            outside.takePlace();
            return outside.hasVideo();
        }
        if (!outside.hasVideo() || !outside.pictureWanted() || givenUp != GivenUp.NONE) {
            outside.releasePlace();
            if (givenUp != GivenUp.NONE && !givenUpTold) {
                givenUpTold = true;
                outside.abandon(why);
            }
            return false;
        }
        if (heldOutNow(outside)) return false;
        if (outside.takePlace()) {
            waitingForPlace = false;
            return true;
        }
        waitForPlace(outside);
        return false;
    }

    // Over what the server's bandwidth allows and no copy can bring it within: sound only, and the displays say so.
    private void refuseBandwidth(Outside outside) {
        outside.releasePlace();
        why = NoPictureReason.BANDWIDTH;
        givenUp = GivenUp.OVER_BANDWIDTH;
        if (givenUpTold) return;
        givenUpTold = true;
        LOGGER.info("{} plays with sound only for now: its picture is more than the server's video "
                + "bandwidth allows, and no copy can be made small enough{}.", describes,
                outside.pictureLines() > HardwareCopy.ABOVE_LINES ? " without graphics hardware" : "");
        outside.abandon(why);
    }

    private void refuseLarge(Outside outside) {
        outside.releasePlace();
        why = NoPictureReason.TOO_LARGE;
        if (givenUp != GivenUp.OVER_BANDWIDTH) givenUp = GivenUp.TOO_LARGE;
        if (givenUpTold) return;
        givenUpTold = true;
        if (!refusalTold) {
            refusalTold = true;
            LOGGER.info("{} plays with sound only: its picture is {} lines, and this server has no "
                    + "graphics hardware to copy a picture of more than {} lines with.", describes,
                    outside.pictureLines(), HardwareCopy.ABOVE_LINES);
        }
        outside.abandon(why);
    }

    // Sound plays and the displays wait as for any picture to come, with no reason given: none is known yet.
    private void waitForCheck(Outside outside) {
        outside.releasePlace();
        waitingForCheck = true;
        why = NoPictureReason.NONE;
        if (checkWaitTold) return;
        checkWaitTold = true;
        LOGGER.info("{} plays with sound for now: the server is still checking how it can make pictures; "
                + "its picture comes when the check is done.", describes);
    }

    private void waitForPlace(Outside outside) {
        if (waitingForPlace) return;
        waitingForPlace = true;
        why = refusalReason();
        LOGGER.info("{} plays with sound only for now: this server has no room for another picture "
                + "yet; its picture comes when there is.", describes);
        outside.abandon(why);
    }

    private boolean heldOutNow(Outside outside) {
        if (!takeHeldOut()) return false;
        outside.releasePlace();
        waitingForPlace = true;
        why = NoPictureReason.BUSY;
        outside.abandon(why);
        return true;
    }

    // True once the viewers want another form of the picture for long enough: a copy nobody watches stops, a parked
    // picture starts once watched, and a run refused for size, bandwidth or encoder once a picture can be made.
    public boolean changed(Outside outside, PictureSize.Copy runPicture, long nowNanos) {
        if (parked) return outside.watched();
        if (runCarriesPicture && !runPasses && outside.unwatched()) return true;
        if (waitingForCheck) return outside.settled();
        boolean refused = refused();
        if (!refused && !runCarriesPicture && why != NoPictureReason.NO_ENCODER) return false;
        Passthrough.Decision decision = outside.passthrough();
        if (decision == null) return false;
        if (shrinksForBandwidth(decision, runPicture, nowNanos)) return true;
        if (passedUnchecked && outside.settled()) {
            passedUnchecked = false;
            if (copyOnceChecked(runPasses, outside.plan(decision))) return true;
        }
        if (fellBack && runPasses && decision.fallback() != null) return false;
        Plan plan = outside.plan(decision);
        if (keepsPassing(decision, plan, runPasses)) {
            fellBack = true;
            passWatch.changed(true, true, nowNanos);
            LOGGER.info("{} keeps sending its picture as it is: {}, and no copy can be made for them, "
                    + "so they see what is playing instead.", describes, decision.detail());
            return false;
        }
        // A bandwidth refusal holds until a picture fits: planned again, it would only be refused and told again.
        if (givenUp == GivenUp.OVER_BANDWIDTH) {
            if (!fitsNow(decision, plan)) return false;
            forgetRefusal();
            return true;
        }
        if (!passWatch.changed(plan.kind() == Plan.Kind.PASS, plan.kind() != Plan.Kind.NONE, nowNanos)) return false;
        if (refused) forgetRefusal();
        return true;
    }

    // A copy made too large for what its viewers may now be sent is made smaller once that has lasted the hold, and
    // never larger again within the track.
    private boolean shrinksForBandwidth(Passthrough.Decision decision, PictureSize.Copy picture, long nowNanos) {
        boolean smaller = picture != null && !runPasses && decision.forBandwidth() && decision.fitHeight() > 0
                && decision.fitHeight() < picture.equivalentHeight();
        if (!bandwidthOver.held(smaller, nowNanos)) return false;
        bandwidthHeight = decision.fitHeight();
        LOGGER.info("{} is made smaller, to no more than {} lines, so its viewers together stay within "
                + "the server's video bandwidth.", describes, decision.fitHeight());
        return true;
    }

    public static boolean copyOnceChecked(boolean runPasses, Plan plan) {
        return runPasses && plan.kind() == Plan.Kind.COPY;
    }

    // A copy wanted for one viewer that the server can't make leaves the picture passed on to the others, with no
    // restart.
    public static boolean keepsPassing(Passthrough.Decision decision, Plan plan, boolean runPasses) {
        return runPasses && decision.fallback() != null && plan.kind() == Plan.Kind.NONE
                && plan.why() != Plan.Why.CHECKING;
    }

    // A picture refused for bandwidth comes back as soon as it, or a copy of it, fits.
    private static boolean fitsNow(Passthrough.Decision decision, Plan plan) {
        if (plan.kind() == Plan.Kind.PASS) return true;
        return plan.kind() == Plan.Kind.COPY && (!decision.forBandwidth() || decision.fitHeight() > 0);
    }

    private void forgetRefusal() {
        givenUp = GivenUp.NONE;
        givenUpTold = false;
    }

    // A run playing without the picture it may have: true when a place is had now, else it waits for one.
    public boolean pending(Outside outside) {
        if (parked || waitingForPlace || givenUp != GivenUp.NONE || waitingForCheck) return false;
        if (outside.takePlace()) return true;
        waitForPlace(outside);
        return false;
    }

    public boolean placeFreed(Outside outside) {
        if (!waitingForPlace || givenUp != GivenUp.NONE || !outside.pictureWanted()) return false;
        return outside.takePlace();
    }

    // The answer to the last place asked for, which the card names when it was a refusal.
    public void answered(PictureAdmission.Kind kind) {
        if (kind != PictureAdmission.Kind.GONE) lastRefusal = kind;
    }

    // True when the height is below the step the track's copies are made at, which it then becomes.
    public boolean lowerStep(int height) {
        if (height <= 0 || stepHeight != 0 && height >= stepHeight) return false;
        stepHeight = height;
        return true;
    }

    public void stepTo(int height) {
        stepHeight = height;
    }

    public void holdOut(String reason) {
        heldReason = reason;
        heldOut = true;
        returning = true;
        why = NoPictureReason.BUSY;
    }

    public boolean takeHeldOut() {
        boolean was = heldOut;
        heldOut = false;
        return was;
    }

    // A copy of `target` failed. One its encoder refused is planned again without that choice, one the decoder process
    // was lost under as it was; each a few times a track, apart. False gives the picture up.
    public boolean copyFailed(PictureCopy.Lost lost, PictureCopy.Target target) {
        if (lost == PictureCopy.Lost.REFUSED && refusedReplans < MAX_REFUSED_REPLANS) {
            refusedReplans++;
            refusedCopies = refusedCopies.and(target.stream(), target.card());
            return true;
        }
        if (lost == PictureCopy.Lost.PROCESS && processReplans < MAX_PROCESS_REPLANS) {
            processReplans++;
            return true;
        }
        why = NoPictureReason.COPY_FAILED;
        return false;
    }

    // A copy whose encoder the server's switches no longer leave on starts again under them, once a run. It is no
    // failure, so neither re-plan cap counts it.
    public boolean encoderSwitchedOff(String encoder, EncoderFacts facts) {
        if (encoderRetaken || !runCarriesPicture || runPasses || encoder.isEmpty() || facts.switchedOn(encoder)) {
            return false;
        }
        encoderRetaken = true;
        LOGGER.info("{} makes its copy again: its encoder, {}, was switched off.", describes, encoder);
        return true;
    }

    // The copies whose encoder refused for this track, which every plan of it leaves out.
    public Plan.Refused refusedCopies() {
        return refusedCopies;
    }

    // No copy kept pace even at the smallest size; one made small for the bandwidth says so. The picture tries again
    // on the retry's schedule, once the server has room for it.
    public void tooSlow(SlowRetry retry, long nowNanos) {
        why = bandwidthHeight > 0 ? NoPictureReason.BANDWIDTH : NoPictureReason.CONVERTING;
        returning = true;
        retryWaits = true;
        retryWaitTold = false;
        retry.stopped(nowNanos);
    }

    // Asked each second after such a give-up: once the wait is over, true when the server gives the picture a place,
    // which starts its try. A refusal leaves it waiting and asking.
    public boolean retryTaken(Outside outside, SlowRetry retry, long nowNanos) {
        if (!retryWaits || parked || refused() || !retry.ready(nowNanos) || !outside.pictureWanted()) return false;
        if (!outside.takePlace()) {
            if (!retryWaitTold) {
                retryWaitTold = true;
                LOGGER.info("{} waits for room on the server before its picture tries again.", describes);
            }
            return false;
        }
        retry.due(nowNanos);
        retryWaits = false;
        if (givenUp == GivenUp.FOR_GOOD) forgetRefusal();
        LOGGER.info("{} tries its picture again{}, now that the server has room for it.", describes,
                stepHeight > 0 ? " at no more than " + stepHeight + " lines" : "");
        return true;
    }

    // What a place asked for now is weighed as: a picture taken off for want of room needs room, even alone.
    public boolean returning() {
        return returning;
    }

    public void givePictureUp() {
        if (givenUp != GivenUp.OVER_BANDWIDTH) givenUp = GivenUp.FOR_GOOD;
    }

    public void giveCopyUp() {
        givingUp = true;
    }

    public void noPictureBecause(NoPictureReason reason) {
        why = reason;
    }

    public void awaitScreen() {
        ownPath = OwnPath.AWAITING_SCREEN;
    }

    public void awaitPlace() {
        if (ownPath != OwnPath.AWAITING_SCREEN) ownPath = OwnPath.AWAITING_PLACE;
    }

    // A screen came but the server had no place: the track waits for one.
    public void screenRefused() {
        ownPath = OwnPath.AWAITING_PLACE;
    }

    // Why the last place asked for was refused, for a card that says so.
    public NoPictureReason refusalReason() {
        return lastRefusal == PictureAdmission.Kind.CEILING ? NoPictureReason.LIMIT : NoPictureReason.BUSY;
    }

    public String waitingReason() {
        if (parked) return "gui.soundstage.page.decoders.reason_unwatched";
        String given = givenUpReason();
        if (given != null) return given;
        PictureAdmission.Kind refusal = lastRefusal;
        return refusal == null || refusal == PictureAdmission.Kind.ADMITTED
                ? "gui.soundstage.page.decoders.reason_waiting"
                : "gui.soundstage.page.decoders.reason_waiting_" + refusal.name().toLowerCase(Locale.ROOT);
    }

    private String givenUpReason() {
        return switch (givenUp) {
            case NONE -> null;
            case TOO_LARGE -> "gui.soundstage.page.decoders.reason_given_up_too_large";
            case OVER_BANDWIDTH -> "gui.soundstage.page.decoders.reason_given_up_bandwidth";
            case FOR_GOOD -> why == NoPictureReason.COPY_FAILED
                    ? "gui.soundstage.page.decoders.reason_given_up_failed"
                    : "gui.soundstage.page.decoders.reason_given_up";
        };
    }

    public GivenUp givenUp() {
        return givenUp;
    }

    public boolean pictureGivenUp() {
        return givenUp != GivenUp.NONE;
    }

    // A copy failed, or none kept pace even at the smallest size; the latter tries again once the server has room.
    public boolean pictureGivenUpForGood() {
        return givenUp == GivenUp.FOR_GOOD;
    }

    public boolean refused() {
        GivenUp now = givenUp;
        return now == GivenUp.TOO_LARGE || now == GivenUp.OVER_BANDWIDTH;
    }

    // Sound only until a place frees, the picture comes back or someone watches.
    public boolean waiting() {
        return waitingForPlace || givenUp != GivenUp.NONE || parked;
    }

    public boolean parked() {
        return parked;
    }

    public boolean waitingForPlace() {
        return waitingForPlace;
    }

    public boolean waitingForCheck() {
        return waitingForCheck;
    }

    public OwnPath ownPath() {
        return ownPath;
    }

    public boolean runPasses() {
        return runPasses;
    }

    public boolean runCarriesPicture() {
        return runCarriesPicture;
    }

    public boolean fellBack() {
        return fellBack;
    }

    public boolean heldOut() {
        return heldOut;
    }

    public String heldReason() {
        return heldReason;
    }

    public boolean givingUp() {
        return givingUp;
    }

    public int stepHeight() {
        return stepHeight;
    }

    public int bandwidthHeight() {
        return bandwidthHeight;
    }

    public NoPictureReason why() {
        return why;
    }
}
