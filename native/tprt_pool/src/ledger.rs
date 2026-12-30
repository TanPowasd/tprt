use std::collections::HashMap;

use crate::rules::{
    RuleEngine, TIER_BLACKLIST_IMMUNE, TIER_BLACKLIST_WASH, TIER_NORMAL, TIER_WHITELIST,
};

pub const FULL_HP_PAUSE: i32 = 0;
pub const FULL_HP_DRAIN_OVERFLOW: i32 = 1;
pub const FULL_HP_DECAY: i32 = 2;

pub const FLAG_PASSTHROUGH: i32 = 1 << 0;
pub const FLAG_CANCEL_ORIGINAL: i32 = 1 << 1;
pub const FLAG_SANITIZED_DROP: i32 = 1 << 2;
pub const FLAG_BLACKLIST_WASHED: i32 = 1 << 3;
pub const FLAG_NEUTRALIZED: i32 = 1 << 4;
pub const FLAG_EMERGENCY_HEALED: i32 = 1 << 5;

pub const GUARD_ALLOW: i32 = 0;
pub const GUARD_REVERT_ONLY: i32 = 1;
pub const GUARD_REVERT_AND_WASH: i32 = 2;

const CHECKSUM_SALT: u64 = 0x9E37_79B9_7F4A_7C15;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub struct EntityKey {
    pub hi: i64,
    pub lo: i64,
}

#[derive(Clone, Copy, Debug)]
pub struct PoolPolicy {
    pub sanitize_enabled: bool,
    pub defer_ratio: f32,
    pub damage_drain_rate: f32,
    pub damage_drain_floor: f32,
    pub damage_drain_interval: i32,
    pub heal_drain_rate: f32,
    pub heal_drain_floor: f32,
    pub heal_drain_interval: i32,
    pub emergency_heal_ratio: f32,
    pub full_hp_mode: i32,
    pub full_hp_decay_rate: f32,
    pub allow_neutralize: bool,
    pub damage_cap_per_hit: f32,
    pub blacklist_cap_per_hit: f32,
}

impl Default for PoolPolicy {
    fn default() -> Self {
        Self {
            sanitize_enabled: false,
            defer_ratio: 0.0,
            damage_drain_rate: 0.20,
            damage_drain_floor: 1.0,
            damage_drain_interval: 20,
            heal_drain_rate: 0.20,
            heal_drain_floor: 0.5,
            heal_drain_interval: 20,
            emergency_heal_ratio: 1.0,
            full_hp_mode: FULL_HP_PAUSE,
            full_hp_decay_rate: 0.05,
            allow_neutralize: true,
            damage_cap_per_hit: 0.0,
            blacklist_cap_per_hit: 0.0,
        }
    }
}

impl PoolPolicy {
    pub fn sanitized(mut self) -> Self {
        self.defer_ratio = sanitize_unit(self.defer_ratio, 0.0);
        self.damage_drain_rate = sanitize_unit(self.damage_drain_rate, 0.20);
        self.damage_drain_floor = sanitize_non_negative(self.damage_drain_floor, 1.0);
        self.damage_drain_interval = self.damage_drain_interval.max(1);
        self.heal_drain_rate = sanitize_unit(self.heal_drain_rate, 0.20);
        self.heal_drain_floor = sanitize_non_negative(self.heal_drain_floor, 0.5);
        self.heal_drain_interval = self.heal_drain_interval.max(1);
        self.emergency_heal_ratio = sanitize_unit(self.emergency_heal_ratio, 1.0);
        self.full_hp_mode = match self.full_hp_mode {
            FULL_HP_DRAIN_OVERFLOW | FULL_HP_DECAY => self.full_hp_mode,
            _ => FULL_HP_PAUSE,
        };
        self.full_hp_decay_rate = sanitize_unit(self.full_hp_decay_rate, 0.05);
        self.damage_cap_per_hit = sanitize_non_negative(self.damage_cap_per_hit, 0.0);
        self.blacklist_cap_per_hit = sanitize_non_negative(self.blacklist_cap_per_hit, 0.0);
        self
    }
}

#[derive(Clone, Debug, Default)]
pub struct PoolEntry {
    pub damage_pool: f64,
    pub heal_pool: f64,
    pub external_bridge_pool: f64,
    pub policy: PoolPolicy,
    pub token_depth: u32,
    pub is_player: bool,
    pub last_dmg_tick: i64,
    pub last_heal_tick: i64,
}

#[derive(Clone, Copy, Debug, Default)]
pub struct DamageOutcome {
    pub flags: i32,
    pub passthrough: f32,
    pub deferred: f32,
    pub neutralized: f32,
    pub damage_pool: f32,
    pub heal_pool: f32,
}

#[derive(Clone, Copy, Debug, Default)]
pub struct SetHealthOutcome {
    pub action: i32,
    pub target_hp: f32,
    pub washed: f32,
    pub neutralized: f32,
    pub damage_pool: f32,
    pub heal_pool: f32,
}

#[derive(Clone, Copy, Debug, Default)]
pub struct HealOutcome {
    pub passthrough_heal: f32,
    pub stored_to_pool: f32,
    pub neutralized: f32,
    pub damage_pool: f32,
    pub heal_pool: f32,
}

#[derive(Default)]
pub struct LedgerState {
    pub rules: RuleEngine,
    pub entities: HashMap<EntityKey, PoolEntry>,
    pub global_sanitize_for_players: bool,
}

impl LedgerState {
    pub fn set_global_sanitize_for_players(&mut self, enabled: bool) {
        self.global_sanitize_for_players = enabled;
    }

    pub fn set_policy(&mut self, key: EntityKey, is_player: bool, policy: PoolPolicy) {
        let entry = self.entities.entry(key).or_default();
        entry.is_player = is_player;
        entry.policy = policy.sanitized();
    }

    pub fn get_pools(&self, key: EntityKey) -> (f32, f32, f32) {
        pool_levels(self.entities.get(&key))
    }

    pub fn add_damage_pool(&mut self, key: EntityKey, is_player: bool, amount: f32) -> (f32, f32, f32) {
        if !amount.is_finite() || amount <= 0.0 {
            let (d, h, _) = self.get_pools(key);
            return (0.0, d, h);
        }
        let entry = self.entities.entry(key).or_default();
        entry.is_player = entry.is_player || is_player;
        entry.damage_pool += amount as f64;
        let neutralized = neutralize_entry(entry);
        (neutralized as f32, entry.damage_pool as f32, entry.heal_pool as f32)
    }

    pub fn add_heal_pool(&mut self, key: EntityKey, is_player: bool, amount: f32) -> (f32, f32, f32) {
        if !amount.is_finite() || amount <= 0.0 {
            let (d, h, _) = self.get_pools(key);
            return (0.0, d, h);
        }
        let entry = self.entities.entry(key).or_default();
        entry.is_player = entry.is_player || is_player;
        entry.heal_pool += amount as f64;
        let neutralized = neutralize_entry(entry);
        (neutralized as f32, entry.damage_pool as f32, entry.heal_pool as f32)
    }

    pub fn set_external_bridge_pool(&mut self, key: EntityKey, is_player: bool, amount: f32) {
        let safe = sanitize_non_negative(amount, 0.0) as f64;
        if let Some(entry) = self.entities.get_mut(&key) {
            entry.is_player = entry.is_player || is_player;
            entry.external_bridge_pool = safe;
        } else if safe > 0.0 || is_player {
            let entry = self.entities.entry(key).or_default();
            entry.is_player = is_player;
            entry.external_bridge_pool = safe;
        }
    }

    pub fn begin_token(&mut self, key: EntityKey) {
        let entry = self.entities.entry(key).or_default();
        entry.token_depth = entry.token_depth.saturating_add(1);
    }

    pub fn end_token(&mut self, key: EntityKey) {
        if let Some(entry) = self.entities.get_mut(&key) {
            entry.token_depth = entry.token_depth.saturating_sub(1);
        }
    }

    pub fn clear_entity(&mut self, key: EntityKey) {
        self.entities.remove(&key);
    }

    pub fn clear_all(&mut self) {
        self.entities.clear();
        self.rules.clear_all();
    }

    pub fn process_incoming_damage(
        &mut self,
        key: EntityKey,
        source_id: i32,
        raw_amount: f32,
        _current_hp: f32,
        max_hp: f32,
        is_player: bool,
        bypass_all: bool,
    ) -> DamageOutcome {
        if !raw_amount.is_finite() || raw_amount <= 0.0 {
            let (d, h, _) = self.get_pools(key);
            return DamageOutcome {
                flags: FLAG_CANCEL_ORIGINAL | FLAG_SANITIZED_DROP,
                passthrough: 0.0,
                deferred: 0.0,
                neutralized: 0.0,
                damage_pool: d,
                heal_pool: h,
            };
        }

        if bypass_all {
            let (d, h, _) = self.get_pools(key);
            return DamageOutcome {
                flags: FLAG_PASSTHROUGH,
                passthrough: raw_amount,
                deferred: 0.0,
                neutralized: 0.0,
                damage_pool: d,
                heal_pool: h,
            };
        }

        let tier = self.rules.classify_source(source_id);
        if tier == TIER_WHITELIST {
            let (d, h, _) = self.get_pools(key);
            return DamageOutcome {
                flags: FLAG_PASSTHROUGH,
                passthrough: raw_amount,
                deferred: 0.0,
                neutralized: 0.0,
                damage_pool: d,
                heal_pool: h,
            };
        }

        // Read the balance and policy from the same lookup that will receive the damage.
        // A rejected event must never create a previously absent entry.
        let existing = self.entities.get_mut(&key);
        let is_active = existing.as_ref().is_some_and(|e| e.policy.sanitize_enabled)
            || (is_player && self.global_sanitize_for_players);

        if tier == TIER_BLACKLIST_IMMUNE && (is_active || existing.is_none()) {
            let (d, h, _) = pool_levels(existing.as_deref());
            return DamageOutcome {
                flags: FLAG_CANCEL_ORIGINAL | FLAG_SANITIZED_DROP,
                passthrough: 0.0,
                deferred: 0.0,
                neutralized: 0.0,
                damage_pool: d,
                heal_pool: h,
            };
        }

        if !is_active && tier == TIER_NORMAL {
            let (d, h, _) = pool_levels(existing.as_deref());
            return DamageOutcome {
                flags: FLAG_PASSTHROUGH,
                passthrough: raw_amount,
                deferred: 0.0,
                neutralized: 0.0,
                damage_pool: d,
                heal_pool: h,
            };
        }

        let entry = match existing {
            Some(entry) => entry,
            None => self.entities.entry(key).or_default(),
        };
        entry.is_player = entry.is_player || is_player;
        let policy = entry.policy;
        let safe_max_hp = sanitize_non_negative(max_hp, 20.0).max(1.0);

        let mut clean_amount = raw_amount as f64;
        let mut flags = 0;

        let effective_defer = if tier == TIER_BLACKLIST_WASH {
            let cap = if policy.blacklist_cap_per_hit > 0.0 {
                policy.blacklist_cap_per_hit as f64
            } else {
                (safe_max_hp as f64).max(20.0)
            };
            clean_amount = clean_amount.min(cap);
            flags |= FLAG_CANCEL_ORIGINAL | FLAG_BLACKLIST_WASHED;
            1.0_f64
        } else {
            if policy.damage_cap_per_hit > 0.0 {
                clean_amount = clean_amount.min(policy.damage_cap_per_hit as f64);
            }
            policy.defer_ratio as f64
        };

        let deferred = clean_amount * effective_defer;
        let mut passthrough = (clean_amount - deferred).max(0.0);

        if passthrough > 0.0 && policy.emergency_heal_ratio > 0.0 && entry.heal_pool > 0.0 {
            let max_emergency = passthrough * (policy.emergency_heal_ratio as f64);
            let absorbed = max_emergency.min(entry.heal_pool);
            if absorbed > 0.0 {
                entry.heal_pool -= absorbed;
                passthrough -= absorbed;
                flags |= FLAG_EMERGENCY_HEALED;
            }
        }

        if deferred > 0.0 {
            entry.damage_pool += deferred;
        }

        let neutralized = neutralize_entry(entry);
        if neutralized > 0.0 {
            flags |= FLAG_NEUTRALIZED;
        }

        if passthrough > 1e-6 {
            flags |= FLAG_PASSTHROUGH;
        } else {
            passthrough = 0.0;
            flags |= FLAG_CANCEL_ORIGINAL;
        }

        DamageOutcome {
            flags,
            passthrough: passthrough as f32,
            deferred: deferred as f32,
            neutralized: neutralized as f32,
            damage_pool: entry.damage_pool as f32,
            heal_pool: entry.heal_pool as f32,
        }
    }

    pub fn process_set_health_guard(
        &mut self,
        key: EntityKey,
        caller_source_id: i32,
        old_hp: f32,
        new_hp: f32,
        max_hp: f32,
        is_player: bool,
    ) -> SetHealthOutcome {
        let safe_old = sanitize_non_negative(old_hp, 0.0);
        let existing = self.entities.get_mut(&key);
        let (d, h, _) = pool_levels(existing.as_deref());
        if existing.as_ref().is_some_and(|e| e.token_depth > 0) {
            return SetHealthOutcome {
                action: GUARD_ALLOW,
                target_hp: new_hp,
                washed: 0.0,
                neutralized: 0.0,
                damage_pool: d,
                heal_pool: h,
            };
        }

        if !new_hp.is_finite() {
            return SetHealthOutcome {
                action: GUARD_REVERT_ONLY,
                target_hp: safe_old,
                washed: 0.0,
                neutralized: 0.0,
                damage_pool: d,
                heal_pool: h,
            };
        }

        if new_hp >= safe_old {
            return SetHealthOutcome {
                action: GUARD_ALLOW,
                target_hp: new_hp,
                washed: 0.0,
                neutralized: 0.0,
                damage_pool: d,
                heal_pool: h,
            };
        }

        let is_active = existing.as_ref().is_some_and(|e| e.policy.sanitize_enabled)
            || (is_player && self.global_sanitize_for_players);

        let tier = self.rules.classify_source(caller_source_id);
        if tier == TIER_WHITELIST || (!is_active && tier == TIER_NORMAL) {
            return SetHealthOutcome {
                action: GUARD_ALLOW,
                target_hp: new_hp,
                washed: 0.0,
                neutralized: 0.0,
                damage_pool: d,
                heal_pool: h,
            };
        }

        if tier == TIER_BLACKLIST_IMMUNE {
            return SetHealthOutcome {
                action: GUARD_REVERT_ONLY,
                target_hp: safe_old,
                washed: 0.0,
                neutralized: 0.0,
                damage_pool: d,
                heal_pool: h,
            };
        }

        let raw_drop = (safe_old - new_hp.max(0.0)) as f64;
        let entry = match existing {
            Some(entry) => entry,
            None => self.entities.entry(key).or_default(),
        };
        entry.is_player = entry.is_player || is_player;
        let policy = entry.policy;
        let safe_max_hp = sanitize_non_negative(max_hp, 20.0).max(1.0) as f64;

        let cap = if tier == TIER_BLACKLIST_WASH {
            if policy.blacklist_cap_per_hit > 0.0 {
                policy.blacklist_cap_per_hit as f64
            } else {
                safe_max_hp.max(20.0)
            }
        } else if policy.damage_cap_per_hit > 0.0 {
            policy.damage_cap_per_hit as f64
        } else {
            f64::INFINITY
        };

        let washed = raw_drop.min(cap).max(0.0);
        entry.damage_pool += washed;
        let neutralized = neutralize_entry(entry);

        SetHealthOutcome {
            action: GUARD_REVERT_AND_WASH,
            target_hp: safe_old,
            washed: washed as f32,
            neutralized: neutralized as f32,
            damage_pool: entry.damage_pool as f32,
            heal_pool: entry.heal_pool as f32,
        }
    }

    pub fn process_incoming_heal(
        &mut self,
        key: EntityKey,
        raw_amount: f32,
        current_hp: f32,
        max_hp: f32,
        direct_to_pool_ratio: f32,
        overflow_to_pool_ratio: f32,
        is_player: bool,
    ) -> HealOutcome {
        if !raw_amount.is_finite() || raw_amount <= 0.0 {
            let (d, h, _) = self.get_pools(key);
            return HealOutcome {
                passthrough_heal: 0.0,
                stored_to_pool: 0.0,
                neutralized: 0.0,
                damage_pool: d,
                heal_pool: h,
            };
        }

        let direct_ratio = sanitize_unit(direct_to_pool_ratio, 0.0) as f64;
        let overflow_ratio = sanitize_unit(overflow_to_pool_ratio, 0.0) as f64;
        let safe_hp = sanitize_non_negative(current_hp, 0.0) as f64;
        let safe_max = sanitize_non_negative(max_hp, 20.0).max(1.0) as f64;

        let amount = raw_amount as f64;
        let direct_to_pool = amount * direct_ratio;
        let direct_heal = (amount - direct_to_pool).max(0.0);
        let overflow = (safe_hp + direct_heal - safe_max).max(0.0);
        let overflow_stored = overflow * overflow_ratio;
        let passthrough_heal = (direct_heal - overflow_stored).max(0.0);
        let total_stored = direct_to_pool + overflow_stored;

        let entry = if total_stored <= 0.0 {
            // No deposit: a lookup can stop immediately on an empty ledger. An existing
            // balance still has to run through the usual neutralization and player update.
            let Some(existing) = self.entities.get_mut(&key) else {
                return HealOutcome {
                    passthrough_heal: passthrough_heal as f32,
                    stored_to_pool: 0.0,
                    neutralized: 0.0,
                    damage_pool: 0.0,
                    heal_pool: 0.0,
                };
            };
            existing
        } else {
            self.entities.entry(key).or_default()
        };
        entry.is_player = entry.is_player || is_player;
        entry.heal_pool += total_stored;
        let neutralized = neutralize_entry(entry);

        HealOutcome {
            passthrough_heal: passthrough_heal as f32,
            stored_to_pool: total_stored as f32,
            neutralized: neutralized as f32,
            damage_pool: entry.damage_pool as f32,
            heal_pool: entry.heal_pool as f32,
        }
    }

    pub fn tick_batch(
        &mut self,
        current_tick: i64,
        uuid_hi: &[i64],
        uuid_lo: &[i64],
        hp: &[f32],
        max_hp: &[f32],
        is_player: &[bool],
        out_dmg_to_apply: &mut [f32],
        out_heal_to_apply: &mut [f32],
        out_dmg_pool: &mut [f32],
        out_heal_pool: &mut [f32],
    ) {
        let count = uuid_hi
            .len()
            .min(uuid_lo.len())
            .min(hp.len())
            .min(max_hp.len())
            .min(is_player.len())
            .min(out_dmg_to_apply.len())
            .min(out_heal_to_apply.len())
            .min(out_dmg_pool.len())
            .min(out_heal_pool.len());

        for i in 0..count {
            out_dmg_to_apply[i] = 0.0;
            out_heal_to_apply[i] = 0.0;
            out_dmg_pool[i] = 0.0;
            out_heal_pool[i] = 0.0;

            let key = EntityKey {
                hi: uuid_hi[i],
                lo: uuid_lo[i],
            };
            let Some(entry) = self.entities.get_mut(&key) else {
                continue;
            };
            entry.is_player = entry.is_player || is_player[i];
            let policy = entry.policy;

            let _ = neutralize_entry(entry);

            if entry.damage_pool > 0.0 {
                let interval = policy.damage_drain_interval.max(1) as i64;
                if entry.last_dmg_tick == 0 || current_tick - entry.last_dmg_tick >= interval {
                    entry.last_dmg_tick = current_tick;
                    let step = (entry.damage_pool * (policy.damage_drain_rate as f64))
                        .max(policy.damage_drain_floor as f64)
                        .min(entry.damage_pool);
                    entry.damage_pool = (entry.damage_pool - step).max(0.0);
                    if entry.damage_pool < 1e-4 {
                        entry.damage_pool = 0.0;
                    }
                    out_dmg_to_apply[i] = step as f32;
                }
            } else {
                entry.last_dmg_tick = 0;
            }

            if entry.heal_pool > 0.0 {
                let interval = policy.heal_drain_interval.max(1) as i64;
                if entry.last_heal_tick == 0 || current_tick - entry.last_heal_tick >= interval {
                    entry.last_heal_tick = current_tick;
                    let safe_hp = sanitize_non_negative(hp[i], 0.0) as f64;
                    let safe_max = sanitize_non_negative(max_hp[i], 20.0).max(1.0) as f64;
                    let missing = (safe_max - safe_hp).max(0.0);

                    if missing <= 1e-4 {
                        match policy.full_hp_mode {
                            FULL_HP_DRAIN_OVERFLOW => {
                                let step = (entry.heal_pool * (policy.heal_drain_rate as f64))
                                    .max(policy.heal_drain_floor as f64)
                                    .min(entry.heal_pool);
                                entry.heal_pool = (entry.heal_pool - step).max(0.0);
                                out_heal_to_apply[i] = step as f32;
                            }
                            FULL_HP_DECAY => {
                                let decay = (entry.heal_pool * (policy.full_hp_decay_rate as f64))
                                    .min(entry.heal_pool);
                                entry.heal_pool = (entry.heal_pool - decay).max(0.0);
                            }
                            _ => {}
                        }
                    } else {
                        let raw_step = (entry.heal_pool * (policy.heal_drain_rate as f64))
                            .max(policy.heal_drain_floor as f64)
                            .min(entry.heal_pool);
                        let step = if policy.full_hp_mode == FULL_HP_DRAIN_OVERFLOW {
                            raw_step
                        } else {
                            raw_step.min(missing)
                        };
                        entry.heal_pool = (entry.heal_pool - step).max(0.0);
                        out_heal_to_apply[i] = step as f32;
                    }

                    if entry.heal_pool < 1e-4 {
                        entry.heal_pool = 0.0;
                    }
                }
            } else {
                entry.last_heal_tick = 0;
            }

            out_dmg_pool[i] = entry.damage_pool as f32;
            out_heal_pool[i] = entry.heal_pool as f32;

            if !entry.is_player
                && entry.damage_pool <= 0.0
                && entry.heal_pool <= 0.0
                && entry.external_bridge_pool <= 0.0
                && !entry.policy.sanitize_enabled
                && entry.token_depth == 0
            {
                self.entities.remove(&key);
            }
        }
    }

    pub fn export_snapshot(&self, key: EntityKey) -> (f32, f32, i64) {
        let (dmg, heal, _) = self.get_pools(key);
        let checksum = compute_checksum(key, dmg, heal);
        (dmg, heal, checksum)
    }

    pub fn import_snapshot(
        &mut self,
        key: EntityKey,
        is_player: bool,
        dmg: f32,
        heal: f32,
        checksum: i64,
        verify_checksum: bool,
    ) -> bool {
        let safe_dmg = sanitize_non_negative(dmg, 0.0);
        let safe_heal = sanitize_non_negative(heal, 0.0);
        if verify_checksum && compute_checksum(key, safe_dmg, safe_heal) != checksum {
            return false;
        }
        let entry = self.entities.entry(key).or_default();
        entry.is_player = entry.is_player || is_player;
        entry.damage_pool = safe_dmg as f64;
        entry.heal_pool = safe_heal as f64;
        let _ = neutralize_entry(entry);
        true
    }
}

fn pool_levels(entry: Option<&PoolEntry>) -> (f32, f32, f32) {
    match entry {
        Some(e) => (e.damage_pool as f32, e.heal_pool as f32, e.external_bridge_pool as f32),
        None => (0.0, 0.0, 0.0),
    }
}

fn neutralize_entry(entry: &mut PoolEntry) -> f64 {
    if !entry.policy.allow_neutralize || entry.damage_pool <= 0.0 || entry.heal_pool <= 0.0 {
        return 0.0;
    }
    let neutralized = entry.damage_pool.min(entry.heal_pool);
    entry.damage_pool = (entry.damage_pool - neutralized).max(0.0);
    entry.heal_pool = (entry.heal_pool - neutralized).max(0.0);
    if entry.damage_pool < 1e-4 {
        entry.damage_pool = 0.0;
    }
    if entry.heal_pool < 1e-4 {
        entry.heal_pool = 0.0;
    }
    neutralized
}

fn sanitize_unit(val: f32, default: f32) -> f32 {
    if val.is_finite() {
        val.clamp(0.0, 1.0)
    } else {
        default
    }
}

fn sanitize_non_negative(val: f32, default: f32) -> f32 {
    if val.is_finite() && val >= 0.0 {
        val
    } else {
        default
    }
}

pub fn compute_checksum(key: EntityKey, dmg: f32, heal: f32) -> i64 {
    let mut h = CHECKSUM_SALT;
    h ^= key.hi as u64;
    h = h.wrapping_mul(0xBF58_476D_1CE4_E5B9);
    h ^= key.lo as u64;
    h = h.wrapping_mul(0x94D0_49BB_1331_11EB);
    h ^= dmg.to_bits() as u64;
    h = h.wrapping_mul(0xBF58_476D_1CE4_E5B9);
    h ^= heal.to_bits() as u64;
    h ^= h >> 31;
    h as i64
}
