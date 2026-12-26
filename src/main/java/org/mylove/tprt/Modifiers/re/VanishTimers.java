package org.mylove.tprt.Modifiers.re;

import org.mylove.tprt.common.chtholly.ChthollyDataKeys;
import slimeknights.tconstruct.library.tools.nbt.IModDataView;
import slimeknights.tconstruct.library.tools.nbt.ModDataNBT;

import static org.mylove.tprt.Modifiers.re.before_i_vanish.VANISHING_COOLDOWN_TICKS;
import static org.mylove.tprt.Modifiers.re.before_i_vanish.VANISHING_DURATION_TICKS;

/** Timer storage for Before I Vanish. Every call works on the supplied tool or projectile, never global state. */
final class VanishTimers {
    private VanishTimers() {}

    static void startGrace(ModDataNBT data, long now) {
        ChthollyDataKeys.putLong(data, ChthollyDataKeys.BV_VANISH_UNTIL, now + VANISHING_DURATION_TICKS);
        ChthollyDataKeys.putLong(data, ChthollyDataKeys.BV_CD_UNTIL,
                now + VANISHING_DURATION_TICKS + VANISHING_COOLDOWN_TICKS);
        data.putInt(ChthollyDataKeys.BV_VANISHING_HITS, 0);
    }

    // Clearing a projectile copy after the real sword was repaired must not start another cooldown.
    static void clearGrace(ModDataNBT data) {
        data.remove(ChthollyDataKeys.BV_VANISH_UNTIL);
        data.remove(ChthollyDataKeys.BV_VANISHING_HITS);
    }

    static void finishGrace(ModDataNBT data, long now) {
        clearGrace(data);
        ChthollyDataKeys.putLong(data, ChthollyDataKeys.BV_CD_UNTIL, now + VANISHING_COOLDOWN_TICKS);
    }

    static boolean update(ModDataNBT data, long now) {
        migrateLegacy(data, now);

        long vanishUntil = ChthollyDataKeys.getLong(data, ChthollyDataKeys.BV_VANISH_UNTIL);
        boolean inGrace = ChthollyDataKeys.isTimerActive(now, vanishUntil, VANISHING_DURATION_TICKS);
        if (vanishUntil > 0L && !inGrace) {
            clearGrace(data);
        }

        long cdUntil = ChthollyDataKeys.getLong(data, ChthollyDataKeys.BV_CD_UNTIL);
        if (cdUntil > 0L && !ChthollyDataKeys.isTimerActive(now, cdUntil, VANISHING_COOLDOWN_TICKS + VANISHING_DURATION_TICKS)) {
            data.remove(ChthollyDataKeys.BV_CD_UNTIL);
        }
        return inGrace;
    }

    static void migrateLegacy(ModDataNBT data, long now) {
        int legacyGrace = data.getInt(ChthollyDataKeys.LEGACY_BV_VANISHING_TICKS);
        if (legacyGrace > 0) {
            data.remove(ChthollyDataKeys.LEGACY_BV_VANISHING_TICKS);
            ChthollyDataKeys.putLong(data, ChthollyDataKeys.BV_VANISH_UNTIL, now + legacyGrace);
        }
        int legacyCd = data.getInt(ChthollyDataKeys.LEGACY_BV_VANISHING_CD);
        if (legacyCd > 0) {
            data.remove(ChthollyDataKeys.LEGACY_BV_VANISHING_CD);
            ChthollyDataKeys.putLong(data, ChthollyDataKeys.BV_CD_UNTIL, now + legacyCd);
        }
        if (data.getBoolean(ChthollyDataKeys.LEGACY_BV_GUARDIAN_ACTIVE)) {
            data.remove(ChthollyDataKeys.LEGACY_BV_GUARDIAN_ACTIVE);
        }
    }

    // While grace is active the cooldown blocks a second trigger, but its HUD countdown is hidden.
    static boolean isGraceActive(IModDataView data, long now) {
        long until = ChthollyDataKeys.getLong(data, ChthollyDataKeys.BV_VANISH_UNTIL);
        return ChthollyDataKeys.isTimerActive(now, until, VANISHING_DURATION_TICKS);
    }

    static boolean isCooldownActive(IModDataView data, long now) {
        long until = ChthollyDataKeys.getLong(data, ChthollyDataKeys.BV_CD_UNTIL);
        return ChthollyDataKeys.isTimerActive(now, until, VANISHING_COOLDOWN_TICKS + VANISHING_DURATION_TICKS);
    }

    static int getGraceRemainingTicks(IModDataView data, long now) {
        long until = ChthollyDataKeys.getLong(data, ChthollyDataKeys.BV_VANISH_UNTIL);
        return ChthollyDataKeys.getRemainingTicks(now, until, VANISHING_DURATION_TICKS);
    }

    static int getGraceRemainingSeconds(IModDataView data, long now) {
        int ticks = getGraceRemainingTicks(data, now);
        return ticks > 0 ? (ticks + 19) / 20 : 0;
    }

    static int getCooldownRemainingTicks(IModDataView data, long now) {
        if (isGraceActive(data, now)) return 0;
        long until = ChthollyDataKeys.getLong(data, ChthollyDataKeys.BV_CD_UNTIL);
        return ChthollyDataKeys.getRemainingTicks(now, until, VANISHING_COOLDOWN_TICKS + VANISHING_DURATION_TICKS);
    }

    static int getCooldownRemainingSeconds(IModDataView data, long now) {
        int ticks = getCooldownRemainingTicks(data, now);
        return ticks > 0 ? (ticks + 19) / 20 : 0;
    }
}
