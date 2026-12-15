package com.example.sidefp.anim

enum class AnimStyle(val label: String, val baseDurationMs: Int, val painter: AnimationPainter) {
    CYBER_PULSE("Cyber Pulse", 1400, CyberPulsePainter),
    PLASMA_ARC("Plasma Arc", 1600, PlasmaArcPainter),
    LIQUID_RIPPLE("Liquid Ripple", 1800, LiquidRipplePainter),
    HEX_ORBIT("Hex Orbit", 1500, HexOrbitPainter),
    LASER_SWEEP("Laser Sweep", 1700, LaserSweepPainter),
    SUPERNOVA("Supernova", 1300, SupernovaPainter),
    AURORA_WAVE("Aurora Wave", 1700, AuroraWavePainter),
    WATER_DROP("Water Drop", 1900, WaterDropPainter)
}
