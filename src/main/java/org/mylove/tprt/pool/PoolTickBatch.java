package org.mylove.tprt.pool;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** One server-thread batch. Only primitive columns cross JNI, in the same order as the entity list. */
final class PoolTickBatch {
    private long[] batchHi = new long[32];
    private long[] batchLo = new long[32];
    private float[] batchHp = new float[32];
    private float[] batchMaxHp = new float[32];
    private boolean[] batchIsPlayer = new boolean[32];
    private float[] batchDmgApply = new float[32];
    private float[] batchHealApply = new float[32];
    private float[] batchDmgPool = new float[32];
    private float[] batchHealPool = new float[32];
    private final List<LivingEntity> entities = new ArrayList<>(32);

    void add(LivingEntity entity) {
        entities.add(entity);
    }

    LivingEntity entity(int index) {
        return entities.get(index);
    }

    float damage(int index) {
        return batchDmgApply[index];
    }

    float heal(int index) {
        return batchHealApply[index];
    }

    void clear() {
        entities.clear();
    }

    int settle(long serverGameTick) {
        int count = entities.size();
        if (count == 0) {
            return 0;
        }
        ensureBatchCapacity(count);

        for (int i = 0; i < count; i++) {
            LivingEntity e = entities.get(i);
            UUID id = e.getUUID();
            batchHi[i] = id.getMostSignificantBits();
            batchLo[i] = id.getLeastSignificantBits();
            batchHp[i] = e.getHealth();
            batchMaxHp[i] = e.getMaxHealth();
            batchIsPlayer[i] = e instanceof Player;
        }

        PoolEngine.backend().tickBatch(
                serverGameTick,
                count,
                batchHi,
                batchLo,
                batchHp,
                batchMaxHp,
                batchIsPlayer,
                batchDmgApply,
                batchHealApply,
                batchDmgPool,
                batchHealPool
        );
        return count;
    }

    private void ensureBatchCapacity(int required) {
        if (batchHi.length >= required) {
            return;
        }
        int next = Math.max(required, batchHi.length * 2);
        batchHi = new long[next];
        batchLo = new long[next];
        batchHp = new float[next];
        batchMaxHp = new float[next];
        batchIsPlayer = new boolean[next];
        batchDmgApply = new float[next];
        batchHealApply = new float[next];
        batchDmgPool = new float[next];
        batchHealPool = new float[next];
    }
}
