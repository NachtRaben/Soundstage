package com.nachtraben.soundstage.core.acoustics.model;

// The cone law's constants: air density in kg/m3; a port or radiator leaves the cone 1/boxLossQ of its travel at its
// tuning; an active speaker's protective high-pass sits at protectionRatio of its box's lowest note.
public record ConeLaw(double airDensity, double boxLossQ, double protectionRatio) {
}
