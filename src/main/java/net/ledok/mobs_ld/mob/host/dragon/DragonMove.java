package net.ledok.mobs_ld.mob.host.dragon;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;

/**
 * What a {@code dragon_phase} event asks the dragon to do, each one a vanilla phase of its phase manager, so it flies
 * and looks exactly like the vanilla dragon doing it (see {@link DragonAdapter#move}).
 */
public enum DragonMove implements StringRepresentable {
    /** Circle the arena on its path nodes (vanilla HOLDING_PATTERN). */
    HOLDING("holding"),
    /** Strafe the event's target and spit a fireball at it once lined up (STRAFE_PLAYER). */
    STRAFE("strafe"),
    /** Dive straight through where the target stands now (CHARGING_PLAYER). */
    CHARGE("charge"),
    /** Approach the exit portal and land on it (LANDING_APPROACH, then LANDING and its sitting phases). */
    LAND("land"),
    /** Take off from the portal back into its holding pattern (TAKEOFF). */
    TAKEOFF("takeoff"),
    /** While it sits on the portal: breathe a lingering breath cloud in front of it (SITTING_FLAMING). */
    BREATH("breath");

    public static final Codec<DragonMove> CODEC = StringRepresentable.fromEnum(DragonMove::values);
    private final String name;

    DragonMove(String name) {
        this.name = name;
    }

    /** Whether the move needs a target (strafe, charge). */
    public boolean needsTarget() {
        return this == STRAFE || this == CHARGE;
    }

    @Override
    public String getSerializedName() {
        return name;
    }
}
