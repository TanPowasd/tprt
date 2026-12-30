mod jni_sys;
pub mod ledger;
pub mod ops;
pub mod rules;
mod tick_buffers;

use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::{Mutex, OnceLock};

use jni_sys::{
    get_array_len, jboolean, jbooleanArray, jclass, jfloat, jfloatArray, jint, jlong, jlongArray,
    jstring, jstring_to_string, read_boolean_region, read_float_region, read_long_region,
    write_float_array, write_long_array, JNIEnv, JNI_FALSE, JNI_TRUE,
};
use ledger::{EntityKey, LedgerState, PoolPolicy};

pub const ABI_VERSION: i32 = 1;

static LEDGER: OnceLock<Mutex<LedgerState>> = OnceLock::new();

fn ledger() -> &'static Mutex<LedgerState> {
    LEDGER.get_or_init(|| Mutex::new(LedgerState::default()))
}

fn with_ledger<T, F>(default: T, f: F) -> T
where
    F: FnOnce(&mut LedgerState) -> T,
{
    catch_unwind(AssertUnwindSafe(|| {
        let mut guard = ledger().lock().unwrap_or_else(|e| e.into_inner());
        f(&mut guard)
    }))
    .unwrap_or(default)
}

#[no_mangle]
pub extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeGetAbiVersion(
    _env: *mut JNIEnv,
    _cls: jclass,
) -> jint {
    ABI_VERSION
}

#[no_mangle]
pub extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeSetGlobalSanitize(
    _env: *mut JNIEnv,
    _cls: jclass,
    enabled: jboolean,
) {
    with_ledger((), |state| {
        state.set_global_sanitize_for_players(enabled != JNI_FALSE);
    });
}

#[no_mangle]
pub extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeResetRules(
    _env: *mut JNIEnv,
    _cls: jclass,
) {
    with_ledger((), |state| {
        state.rules.reset_rules();
    });
}

#[no_mangle]
pub unsafe extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeAddRule(
    env: *mut JNIEnv,
    _cls: jclass,
    tier: jint,
    kind: jint,
    pattern: jstring,
) {
    let pat = jstring_to_string(env, pattern);
    with_ledger((), |state| {
        state.rules.add_rule(tier, kind, &pat);
    });
}

#[no_mangle]
pub unsafe extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeInternSource(
    env: *mut JNIEnv,
    _cls: jclass,
    damage_type: jstring,
    source_class: jstring,
    attacker_id: jstring,
    caller_pkg: jstring,
) -> jint {
    let dt = jstring_to_string(env, damage_type);
    let sc = jstring_to_string(env, source_class);
    let aid = jstring_to_string(env, attacker_id);
    let cpkg = jstring_to_string(env, caller_pkg);
    with_ledger(0, |state| {
        state.rules.intern_source(&dt, &sc, &aid, &cpkg)
    })
}

#[no_mangle]
pub extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeClassifySource(
    _env: *mut JNIEnv,
    _cls: jclass,
    source_id: jint,
) -> jint {
    with_ledger(0, |state| state.rules.classify_source(source_id))
}

#[no_mangle]
pub extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeSetPolicy(
    _env: *mut JNIEnv,
    _cls: jclass,
    uuid_hi: jlong,
    uuid_lo: jlong,
    is_player: jboolean,
    sanitize_enabled: jboolean,
    defer_ratio: jfloat,
    damage_drain_rate: jfloat,
    damage_drain_floor: jfloat,
    damage_drain_interval: jint,
    heal_drain_rate: jfloat,
    heal_drain_floor: jfloat,
    heal_drain_interval: jint,
    emergency_heal_ratio: jfloat,
    full_hp_mode: jint,
    full_hp_decay_rate: jfloat,
    allow_neutralize: jboolean,
    damage_cap_per_hit: jfloat,
    blacklist_cap_per_hit: jfloat,
) {
    let key = EntityKey {
        hi: uuid_hi,
        lo: uuid_lo,
    };
    let policy = PoolPolicy {
        sanitize_enabled: sanitize_enabled != JNI_FALSE,
        defer_ratio,
        damage_drain_rate,
        damage_drain_floor,
        damage_drain_interval,
        heal_drain_rate,
        heal_drain_floor,
        heal_drain_interval,
        emergency_heal_ratio,
        full_hp_mode,
        full_hp_decay_rate,
        allow_neutralize: allow_neutralize != JNI_FALSE,
        damage_cap_per_hit,
        blacklist_cap_per_hit,
    };
    with_ledger((), |state| {
        state.set_policy(key, is_player != JNI_FALSE, policy);
    });
}

#[no_mangle]
pub unsafe extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeGetPools(
    env: *mut JNIEnv,
    _cls: jclass,
    uuid_hi: jlong,
    uuid_lo: jlong,
    out_pools: jfloatArray,
) {
    let (d, h, ext) = with_ledger((0.0, 0.0, 0.0), |state| {
        state.get_pools(EntityKey {
            hi: uuid_hi,
            lo: uuid_lo,
        })
    });
    write_float_array(env, out_pools, &[d, h, ext]);
}

#[no_mangle]
pub unsafe extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeAddDamagePool(
    env: *mut JNIEnv,
    _cls: jclass,
    uuid_hi: jlong,
    uuid_lo: jlong,
    is_player: jboolean,
    amount: jfloat,
    out_result: jfloatArray,
) {
    let (neutralized, d, h) = with_ledger((0.0, 0.0, 0.0), |state| {
        state.add_damage_pool(
            EntityKey {
                hi: uuid_hi,
                lo: uuid_lo,
            },
            is_player != JNI_FALSE,
            amount,
        )
    });
    write_float_array(env, out_result, &[neutralized, d, h]);
}

#[no_mangle]
pub unsafe extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeAddHealPool(
    env: *mut JNIEnv,
    _cls: jclass,
    uuid_hi: jlong,
    uuid_lo: jlong,
    is_player: jboolean,
    amount: jfloat,
    out_result: jfloatArray,
) {
    let (neutralized, d, h) = with_ledger((0.0, 0.0, 0.0), |state| {
        state.add_heal_pool(
            EntityKey {
                hi: uuid_hi,
                lo: uuid_lo,
            },
            is_player != JNI_FALSE,
            amount,
        )
    });
    write_float_array(env, out_result, &[neutralized, d, h]);
}

#[no_mangle]
pub extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeSetExternalBridgePool(
    _env: *mut JNIEnv,
    _cls: jclass,
    uuid_hi: jlong,
    uuid_lo: jlong,
    is_player: jboolean,
    amount: jfloat,
) {
    with_ledger((), |state| {
        state.set_external_bridge_pool(
            EntityKey {
                hi: uuid_hi,
                lo: uuid_lo,
            },
            is_player != JNI_FALSE,
            amount,
        );
    });
}

#[no_mangle]
pub extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeBeginToken(
    _env: *mut JNIEnv,
    _cls: jclass,
    uuid_hi: jlong,
    uuid_lo: jlong,
) {
    with_ledger((), |state| {
        state.begin_token(EntityKey {
            hi: uuid_hi,
            lo: uuid_lo,
        });
    });
}

#[no_mangle]
pub extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeEndToken(
    _env: *mut JNIEnv,
    _cls: jclass,
    uuid_hi: jlong,
    uuid_lo: jlong,
) {
    with_ledger((), |state| {
        state.end_token(EntityKey {
            hi: uuid_hi,
            lo: uuid_lo,
        });
    });
}

#[no_mangle]
pub extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeClearEntity(
    _env: *mut JNIEnv,
    _cls: jclass,
    uuid_hi: jlong,
    uuid_lo: jlong,
) {
    with_ledger((), |state| {
        state.clear_entity(EntityKey {
            hi: uuid_hi,
            lo: uuid_lo,
        });
    });
}

#[no_mangle]
pub extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeClearAll(
    _env: *mut JNIEnv,
    _cls: jclass,
) {
    with_ledger((), |state| {
        state.clear_all();
    });
}

#[no_mangle]
pub unsafe extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeProcessIncomingDamage(
    env: *mut JNIEnv,
    _cls: jclass,
    uuid_hi: jlong,
    uuid_lo: jlong,
    source_id: jint,
    raw_amount: jfloat,
    current_hp: jfloat,
    max_hp: jfloat,
    is_player: jboolean,
    bypass_all: jboolean,
    out_floats: jfloatArray,
) -> jint {
    let outcome = with_ledger(Default::default(), |state| {
        state.process_incoming_damage(
            EntityKey {
                hi: uuid_hi,
                lo: uuid_lo,
            },
            source_id,
            raw_amount,
            current_hp,
            max_hp,
            is_player != JNI_FALSE,
            bypass_all != JNI_FALSE,
        )
    });
    write_float_array(
        env,
        out_floats,
        &[
            outcome.passthrough,
            outcome.deferred,
            outcome.neutralized,
            outcome.damage_pool,
            outcome.heal_pool,
        ],
    );
    outcome.flags
}

#[no_mangle]
pub unsafe extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeProcessSetHealthGuard(
    env: *mut JNIEnv,
    _cls: jclass,
    uuid_hi: jlong,
    uuid_lo: jlong,
    caller_source_id: jint,
    old_hp: jfloat,
    new_hp: jfloat,
    max_hp: jfloat,
    is_player: jboolean,
    out_floats: jfloatArray,
) -> jint {
    let outcome = with_ledger(Default::default(), |state| {
        state.process_set_health_guard(
            EntityKey {
                hi: uuid_hi,
                lo: uuid_lo,
            },
            caller_source_id,
            old_hp,
            new_hp,
            max_hp,
            is_player != JNI_FALSE,
        )
    });
    write_float_array(
        env,
        out_floats,
        &[
            outcome.target_hp,
            outcome.washed,
            outcome.neutralized,
            outcome.damage_pool,
            outcome.heal_pool,
        ],
    );
    outcome.action
}

#[no_mangle]
pub unsafe extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeProcessIncomingHeal(
    env: *mut JNIEnv,
    _cls: jclass,
    uuid_hi: jlong,
    uuid_lo: jlong,
    raw_amount: jfloat,
    current_hp: jfloat,
    max_hp: jfloat,
    direct_to_pool_ratio: jfloat,
    overflow_to_pool_ratio: jfloat,
    is_player: jboolean,
    out_floats: jfloatArray,
) {
    let outcome = with_ledger(Default::default(), |state| {
        state.process_incoming_heal(
            EntityKey {
                hi: uuid_hi,
                lo: uuid_lo,
            },
            raw_amount,
            current_hp,
            max_hp,
            direct_to_pool_ratio,
            overflow_to_pool_ratio,
            is_player != JNI_FALSE,
        )
    });
    write_float_array(
        env,
        out_floats,
        &[
            outcome.passthrough_heal,
            outcome.stored_to_pool,
            outcome.neutralized,
            outcome.damage_pool,
            outcome.heal_pool,
        ],
    );
}

#[no_mangle]
pub unsafe extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeTickBatch(
    env: *mut JNIEnv,
    _cls: jclass,
    current_tick: jlong,
    count: jint,
    uuid_hi: jlongArray,
    uuid_lo: jlongArray,
    hp: jfloatArray,
    max_hp: jfloatArray,
    is_player: jbooleanArray,
    out_dmg_to_apply: jfloatArray,
    out_heal_to_apply: jfloatArray,
    out_dmg_pool: jfloatArray,
    out_heal_pool: jfloatArray,
) {
    let n = (count.max(0) as usize)
        .min(get_array_len(env, uuid_hi))
        .min(get_array_len(env, uuid_lo))
        .min(get_array_len(env, hp))
        .min(get_array_len(env, max_hp))
        .min(get_array_len(env, is_player));
    if n == 0 {
        return;
    }

    tick_buffers::with_buffers(n, |b| {
        // The five length checks above cover the entire input prefix. Copy before locking,
        // so a Java caller may also reuse an input array as an output destination.
        read_long_region(env, uuid_hi, &mut b.hi);
        read_long_region(env, uuid_lo, &mut b.lo);
        read_float_region(env, hp, &mut b.hp);
        read_float_region(env, max_hp, &mut b.max_hp);
        read_boolean_region(env, is_player, &mut b.flags);
        b.decode_players();

        with_ledger((), |state| {
            // prepare() has already cleared all four output columns. An empty ledger cannot
            // create rows during settlement. Still copy every requested output prefix below.
            if state.entities.is_empty() {
                return;
            }
            state.tick_batch(
                current_tick,
                &b.hi,
                &b.lo,
                &b.hp,
                &b.max_hp,
                &b.players,
                &mut b.damage,
                &mut b.heal,
                &mut b.damage_pool,
                &mut b.heal_pool,
            );
        });

        // v1 clips each output independently. A short destination never changes the transaction.
        write_float_array(env, out_dmg_to_apply, &b.damage);
        write_float_array(env, out_heal_to_apply, &b.heal);
        write_float_array(env, out_dmg_pool, &b.damage_pool);
        write_float_array(env, out_heal_pool, &b.heal_pool);
    });
}

#[no_mangle]
pub unsafe extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeExportSnapshot(
    env: *mut JNIEnv,
    _cls: jclass,
    uuid_hi: jlong,
    uuid_lo: jlong,
    out_floats: jfloatArray,
    out_checksum: jlongArray,
) {
    let (dmg, heal, checksum) = with_ledger((0.0, 0.0, 0), |state| {
        state.export_snapshot(EntityKey {
            hi: uuid_hi,
            lo: uuid_lo,
        })
    });
    write_float_array(env, out_floats, &[dmg, heal]);
    write_long_array(env, out_checksum, &[checksum]);
}

#[no_mangle]
pub extern "system" fn Java_org_mylove_tprt_pool_NativePoolBridge_nativeImportSnapshot(
    _env: *mut JNIEnv,
    _cls: jclass,
    uuid_hi: jlong,
    uuid_lo: jlong,
    is_player: jboolean,
    dmg: jfloat,
    heal: jfloat,
    checksum: jlong,
    verify_checksum: jboolean,
) -> jboolean {
    let ok = with_ledger(false, |state| {
        state.import_snapshot(
            EntityKey {
                hi: uuid_hi,
                lo: uuid_lo,
            },
            is_player != JNI_FALSE,
            dmg,
            heal,
            checksum,
            verify_checksum != JNI_FALSE,
        )
    });
    if ok {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[cfg(test)]
mod tests {
    use super::ledger::*;
    use super::rules::*;

    fn player_key(id: i64) -> EntityKey {
        EntityKey { hi: 1, lo: id }
    }

    #[test]
    fn test_rule_classification_and_hot_reload() {
        let mut engine = RuleEngine::new();
        let pool_id = engine.intern_source("tprt:damage_pool", "", "", "");
        assert_eq!(engine.classify_source(pool_id), TIER_WHITELIST);

        let ms_id = engine.intern_source(
            "msmod:void_kill",
            "com.msmod.CursedDamageSource",
            "msmod:boss",
            "com.msmod.Hack",
        );
        assert_eq!(engine.classify_source(ms_id), TIER_NORMAL);

        engine.add_rule(TIER_BLACKLIST_WASH, KIND_MOD_NAMESPACE, "msmod");
        assert_eq!(engine.classify_source(ms_id), TIER_BLACKLIST_WASH);
        assert_eq!(engine.classify_source(pool_id), TIER_WHITELIST);

        engine.add_rule(TIER_BLACKLIST_IMMUNE, KIND_CALLER_PACKAGE, "com.msmod.");
        assert_eq!(engine.classify_source(ms_id), TIER_BLACKLIST_IMMUNE);

        engine.add_rule(TIER_WHITELIST, KIND_DAMAGE_TYPE_ID, "msmod:void_kill");
        assert_eq!(engine.classify_source(ms_id), TIER_WHITELIST);

        engine.reset_rules();
        assert_eq!(engine.classify_source(ms_id), TIER_NORMAL);
        assert_eq!(engine.classify_source(pool_id), TIER_WHITELIST);
    }

    #[test]
    fn test_sanitize_nan_inf_and_blacklist_wash() {
        let mut state = LedgerState::default();
        let key = player_key(42);
        state.set_policy(
            key,
            true,
            PoolPolicy {
                sanitize_enabled: true,
                defer_ratio: 0.5,
                blacklist_cap_per_hit: 50.0,
                ..Default::default()
            },
        );
        state
            .rules
            .add_rule(TIER_BLACKLIST_WASH, KIND_MOD_NAMESPACE, "ms");
        let ms_src = state.rules.intern_source("ms:erase", "", "", "");

        // NaN and Infinity dropped cleanly
        let nan_out = state.process_incoming_damage(key, ms_src, f32::NAN, 20.0, 20.0, true, false);
        assert_ne!(nan_out.flags & FLAG_SANITIZED_DROP, 0);
        assert_eq!(nan_out.passthrough, 0.0);
        assert_eq!(nan_out.damage_pool, 0.0);

        let inf_out =
            state.process_incoming_damage(key, ms_src, f32::INFINITY, 20.0, 20.0, true, false);
        assert_ne!(inf_out.flags & FLAG_SANITIZED_DROP, 0);

        // Huge blacklist damage clamped to 50 and 100% washed into damage_pool
        let wash_out =
            state.process_incoming_damage(key, ms_src, 99999.0, 20.0, 20.0, true, false);
        assert_ne!(wash_out.flags & FLAG_BLACKLIST_WASHED, 0);
        assert_ne!(wash_out.flags & FLAG_CANCEL_ORIGINAL, 0);
        assert_eq!(wash_out.passthrough, 0.0);
        assert!((wash_out.deferred - 50.0).abs() < 1e-4);
        assert!((wash_out.damage_pool - 50.0).abs() < 1e-4);
    }

    #[test]
    fn test_neutralization_and_emergency_heal() {
        let mut state = LedgerState::default();
        let key = player_key(7);
        state.set_policy(
            key,
            true,
            PoolPolicy {
                sanitize_enabled: true,
                defer_ratio: 0.5,
                emergency_heal_ratio: 1.0,
                allow_neutralize: true,
                ..Default::default()
            },
        );
        let norm_src = state.rules.intern_source("minecraft:mob_attack", "", "", "");

        // Put 30 into heal pool
        let (_, _, h) = state.add_heal_pool(key, true, 30.0);
        assert!((h - 30.0).abs() < 1e-4);

        // Incoming 40 dmg: 20 deferred, 20 passthrough -> emergency heal absorbs 20 passthrough (heal_pool = 10),
        // then 1:1 neutralization cancels 10 damage_pool with remaining 10 heal_pool -> damage_pool = 10, heal_pool = 0!
        let out = state.process_incoming_damage(key, norm_src, 40.0, 20.0, 20.0, true, false);
        assert_eq!(out.passthrough, 0.0);
        assert!((out.deferred - 20.0).abs() < 1e-4);
        assert!((out.neutralized - 10.0).abs() < 1e-4);
        assert!((out.damage_pool - 10.0).abs() < 1e-4);
        assert!((out.heal_pool - 0.0).abs() < 1e-4);
    }

    #[test]
    fn test_set_health_guard_tokens_and_wash() {
        let mut state = LedgerState::default();
        let key = player_key(99);
        state.set_policy(
            key,
            true,
            PoolPolicy {
                sanitize_enabled: true,
                blacklist_cap_per_hit: 40.0,
                ..Default::default()
            },
        );
        state
            .rules
            .add_rule(TIER_BLACKLIST_WASH, KIND_CALLER_PACKAGE, "com.evil.");
        let evil_caller = state.rules.intern_source("", "", "", "com.evil.KillUtil");

        // Unlicensed drop from 20 -> 0 gets reverted and washed (capped at 40)
        let g1 = state.process_set_health_guard(key, evil_caller, 20.0, 0.0, 20.0, true);
        assert_eq!(g1.action, GUARD_REVERT_AND_WASH);
        assert!((g1.target_hp - 20.0).abs() < 1e-4);
        assert!((g1.washed - 20.0).abs() < 1e-4);
        assert!((g1.damage_pool - 20.0).abs() < 1e-4);

        // Licensed internal token allows direct setHealth
        state.begin_token(key);
        let g2 = state.process_set_health_guard(key, evil_caller, 20.0, 12.0, 20.0, true);
        assert_eq!(g2.action, GUARD_ALLOW);
        assert!((g2.target_hp - 12.0).abs() < 1e-4);
        state.end_token(key);
    }

    #[test]
    fn test_batch_tick_and_full_hp_modes() {
        let mut state = LedgerState::default();
        let k1 = player_key(1);
        let k2 = player_key(2);

        state.set_policy(
            k1,
            true,
            PoolPolicy {
                sanitize_enabled: true,
                damage_drain_rate: 0.25,
                damage_drain_floor: 2.0,
                damage_drain_interval: 20,
                heal_drain_rate: 0.50,
                heal_drain_floor: 1.0,
                heal_drain_interval: 20,
                full_hp_mode: FULL_HP_PAUSE,
                allow_neutralize: false,
                ..Default::default()
            },
        );
        state.add_damage_pool(k1, true, 10.0);
        state.add_heal_pool(k1, true, 10.0);

        state.set_policy(
            k2,
            false,
            PoolPolicy {
                sanitize_enabled: true,
                heal_drain_rate: 0.50,
                heal_drain_floor: 1.0,
                heal_drain_interval: 20,
                full_hp_mode: FULL_HP_DRAIN_OVERFLOW,
                ..Default::default()
            },
        );
        state.add_heal_pool(k2, false, 10.0);

        let mut d_apply = [0.0f32; 2];
        let mut h_apply = [0.0f32; 2];
        let mut d_pool = [0.0f32; 2];
        let mut h_pool = [0.0f32; 2];

        state.tick_batch(
            20,
            &[1, 1],
            &[1, 2],
            &[20.0, 20.0],
            &[20.0, 20.0],
            &[true, false],
            &mut d_apply,
            &mut h_apply,
            &mut d_pool,
            &mut h_pool,
        );

        // k1: damage_pool drains max(2, 10*0.25)=2.5 -> 7.5 remaining; heal_pool paused at 10.0 because full HP
        assert!((d_apply[0] - 2.5).abs() < 1e-4);
        assert!((d_pool[0] - 7.5).abs() < 1e-4);
        assert_eq!(h_apply[0], 0.0);
        assert!((h_pool[0] - 10.0).abs() < 1e-4);

        // k2: full_hp_mode=DRAIN_OVERFLOW drains 5.0 even at full HP
        assert!((h_apply[1] - 5.0).abs() < 1e-4);
        assert!((h_pool[1] - 5.0).abs() < 1e-4);
    }

    #[test]
    fn test_snapshot_checksum_roundtrip() {
        let mut state = LedgerState::default();
        let key = player_key(55);
        state.add_damage_pool(key, true, 12.5);
        state.add_heal_pool(key, true, 4.0);
        // 12.5 - 4.0 = 8.5 damage pool, 0.0 heal pool
        let (dmg, heal, sum) = state.export_snapshot(key);
        assert!((dmg - 8.5).abs() < 1e-4);
        assert_eq!(heal, 0.0);

        let mut restored = LedgerState::default();
        assert!(!restored.import_snapshot(key, true, dmg, heal, sum ^ 1, true));
        assert!(restored.import_snapshot(key, true, dmg, heal, sum, true));
        let (rd, rh, _) = restored.get_pools(key);
        assert!((rd - 8.5).abs() < 1e-4);
        assert_eq!(rh, 0.0);
    }
}
