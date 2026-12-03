package org.mylove.tprt.pool;

/**
 * Immutable client-side snapshot of the local player's generic Damage Pool & Recovery Pool state.
 */
public record PoolSyncData(
        boolean active,
        int damagePoolTenths,
        int healPoolTenths,
        int externalBridgeTenths
) {
    public static final PoolSyncData EMPTY = new PoolSyncData(false, 0, 0, 0);

    private static volatile PoolSyncData clientData = EMPTY;

    public static PoolSyncData getClient() {
        return clientData;
    }

    public static void setClient(PoolSyncData data) {
        clientData = data != null ? data : EMPTY;
    }

    public static void clearClient() {
        clientData = EMPTY;
    }

    public float damagePool() {
        return damagePoolTenths / 10.0f;
    }

    public float healPool() {
        return healPoolTenths / 10.0f;
    }

    public float externalBridgePool() {
        return externalBridgeTenths / 10.0f;
    }
}
