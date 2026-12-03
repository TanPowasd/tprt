package org.mylove.tprt.common.modifier;


/**
 * 摧壁 trait marker. Has no levels; the excavation itself is driven from the charge tick
 * via {@link LanceWallBreak}, so this class only supplies the level-less modifier identity.
 */
public class WallBreakerModifier extends TprtAllInOneModifier {
    @Override
    public boolean isNoLevels() {
        return true;
    }

}
