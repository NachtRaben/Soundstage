package com.nachtraben.soundstage.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import com.nachtraben.soundstage.SoundstageInit;
import com.nachtraben.soundstage.client.armaweave.ArmaWeaveScreens;
import com.nachtraben.soundstage.client.armaweave.LevelMeterModel;
import com.nachtraben.soundstage.client.audio.AudioDecoder;
import com.nachtraben.soundstage.client.audio.LevelsHere;
import com.nachtraben.soundstage.config.MeterPlace;
import com.nachtraben.soundstage.config.SoundstageAppearance;
import com.nachtraben.soundstage.core.acoustics.MeterScale.Marks;
import com.nachtraben.soundstage.core.acoustics.model.Bands;
import dev.armadeus.armalib.platform.client.ClientRegistration;
import dev.armadeus.armalib.platform.client.event.ClientTickEvents;
import dev.armadeus.armalib.ui.UiHud;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

// The level meter any player can switch on: an ArmaWeave page on the HUD. Its bars and numbers read the latest levels
// every frame by themselves; this class opens it, and tells the page only when a mark or what is heard changes.
public final class LevelMeterHud {
    // 26.3 moved input to SDL, where the key type is KEYBOARD; a category is a registered object from 1.21.11.
    //? if >=26.3 {
    /*public static final KeyMapping KEY = new KeyMapping("key.soundstage.level_meter", InputConstants.Type.KEYBOARD,
            InputConstants.UNKNOWN.getValue(), ClientRegistration.keyCategory(
                    ResourceLocation.fromNamespaceAndPath(SoundstageInit.MODID, "main")));
    *///?} else if >=1.21.11 {
    /*public static final KeyMapping KEY = new KeyMapping("key.soundstage.level_meter", InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(), ClientRegistration.keyCategory(
                    ResourceLocation.fromNamespaceAndPath(SoundstageInit.MODID, "main")));
    *///?} else {
    public static final KeyMapping KEY = new KeyMapping("key.soundstage.level_meter", InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(), "key.categories.soundstage");
    //?}

    // It stays under open screens so a receiver's volume can be moved while watching it. Its place is the player's.
    private static final UiHud METER = UiHud.builder(ArmaWeaveScreens.cards(), "level_meter.html").build();

    private static MeterPlace place;
    private static int placeX, placeY;
    private static boolean on;
    private static boolean heard;
    private static Marks[] marks;

    private LevelMeterHud() {
    }

    public static void init() {
        ClientRegistration.keyMapping(KEY);
        ClientTickEvents.POST.register(LevelMeterHud::tick);
    }

    private static void tick(Minecraft minecraft) {
        while (KEY.consumeClick()) SoundstageAppearance.get().setLevelMeter(!SoundstageAppearance.get().levelMeter());
        follow(SoundstageAppearance.get().levelMeter());
        if (!on) return;
        place();
        LevelsHere here = AudioDecoder.levelsHere();
        if (here == null) return;
        Marks[] now = new Marks[Bands.COUNT];
        boolean moved = !METER.shown() || here.heard() != heard;
        for (int b = 0; b < Bands.COUNT; b++) {
            now[b] = Marks.of(here.floorDb()[b], here.peakDb()[b], here.fastDb()[b]);
            moved |= now[b].differs(marks == null ? null : marks[b]);
        }
        if (!moved) return;
        heard = here.heard();
        marks = now;
        LevelMeterModel model = LevelMeterModel.of(AudioDecoder::levelsHere,
                key -> Component.translatable(key).getString(),
                heard, now);
        if (METER.shown()) METER.publish(model);
        else METER.show(model);
    }

    // Read each tick, so a reloaded settings file moves the meter.
    private static void place() {
        MeterPlace p = SoundstageAppearance.get().meterPlace();
        int x = SoundstageAppearance.get().meterOffsetX(), y = SoundstageAppearance.get().meterOffsetY();
        if (p == place && x == placeX && y == placeY) return;
        place = p;
        placeX = x;
        placeY = y;
        METER.anchor(anchor(p), x, y);
    }

    private static UiHud.Anchor anchor(MeterPlace p) {
        return switch (p) {
            case TOP_LEFT -> UiHud.Anchor.TOP_LEFT;
            case TOP -> UiHud.Anchor.TOP;
            case TOP_RIGHT -> UiHud.Anchor.TOP_RIGHT;
            case LEFT -> UiHud.Anchor.LEFT;
            case CENTRE -> UiHud.Anchor.CENTRE;
            case RIGHT -> UiHud.Anchor.RIGHT;
            case BOTTOM_LEFT -> UiHud.Anchor.BOTTOM_LEFT;
            case BOTTOM -> UiHud.Anchor.BOTTOM;
            case BOTTOM_RIGHT -> UiHud.Anchor.BOTTOM_RIGHT;
        };
    }

    // The setting decides, whether the key or the receiver page's switch changed it.
    private static void follow(boolean want) {
        if (want == on) return;
        on = want;
        AudioDecoder.watchLevels(on);
        if (!on) {
            METER.hide();
            marks = null;
        }
    }
}
