use std::collections::HashMap;

pub const TIER_NORMAL: i32 = 0;
pub const TIER_WHITELIST: i32 = 1;
pub const TIER_BLACKLIST_WASH: i32 = 2;
pub const TIER_BLACKLIST_IMMUNE: i32 = 3;

pub const KIND_DAMAGE_TYPE_ID: i32 = 0;
pub const KIND_MOD_NAMESPACE: i32 = 1;
pub const KIND_SOURCE_CLASS: i32 = 2;
pub const KIND_ATTACKER_ID: i32 = 3;
pub const KIND_CALLER_PACKAGE: i32 = 4;

const INTERNAL_POOL_DAMAGE_TYPE: &str = "tprt:damage_pool";

#[derive(Clone, Debug, PartialEq, Eq, Hash)]
struct SourceKey {
    damage_type: String,
    source_class: String,
    attacker_id: String,
    caller_pkg: String,
}

#[derive(Clone, Debug)]
struct InternedSource {
    key: SourceKey,
    tier: i32,
}

#[derive(Clone, Debug)]
struct RuleEntry {
    tier: i32,
    kind: i32,
    pattern: String,
}

#[derive(Default)]
pub struct RuleEngine {
    rules: Vec<RuleEntry>,
    intern_map: HashMap<SourceKey, i32>,
    sources: Vec<InternedSource>,
}

impl RuleEngine {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn reset_rules(&mut self) {
        self.rules.clear();
        self.recompute_all_tiers();
    }

    pub fn add_rule(&mut self, tier: i32, kind: i32, pattern: &str) {
        let norm = pattern.trim().to_ascii_lowercase();
        if norm.is_empty() {
            return;
        }
        let valid_tier = match tier {
            TIER_WHITELIST | TIER_BLACKLIST_WASH | TIER_BLACKLIST_IMMUNE => tier,
            _ => return,
        };
        if !(KIND_DAMAGE_TYPE_ID..=KIND_CALLER_PACKAGE).contains(&kind) {
            return;
        }
        self.rules.push(RuleEntry {
            tier: valid_tier,
            kind,
            pattern: norm,
        });
        self.recompute_all_tiers();
    }

    /// Intern a source descriptor into a stable `i32` handle (`>= 1`) for zero-alloc hot paths.
    pub fn intern_source(
        &mut self,
        damage_type: &str,
        source_class: &str,
        attacker_id: &str,
        caller_pkg: &str,
    ) -> i32 {
        let key = SourceKey {
            damage_type: damage_type.trim().to_ascii_lowercase(),
            source_class: source_class.trim().to_ascii_lowercase(),
            attacker_id: attacker_id.trim().to_ascii_lowercase(),
            caller_pkg: caller_pkg.trim().to_ascii_lowercase(),
        };
        if let Some(&id) = self.intern_map.get(&key) {
            return id;
        }
        let tier = self.evaluate_tier(&key);
        let id = (self.sources.len() + 1) as i32;
        self.sources.push(InternedSource {
            key: key.clone(),
            tier,
        });
        self.intern_map.insert(key, id);
        id
    }

    pub fn classify_source(&self, source_id: i32) -> i32 {
        if source_id <= 0 {
            return TIER_NORMAL;
        }
        self.sources
            .get((source_id - 1) as usize)
            .map(|entry| entry.tier)
            .unwrap_or(TIER_NORMAL)
    }

    pub fn clear_all(&mut self) {
        self.rules.clear();
        self.intern_map.clear();
        self.sources.clear();
    }

    fn recompute_all_tiers(&mut self) {
        let rules = &self.rules;
        for entry in &mut self.sources {
            entry.tier = evaluate_tier_with_rules(rules, &entry.key);
        }
    }

    fn evaluate_tier(&self, key: &SourceKey) -> i32 {
        evaluate_tier_with_rules(&self.rules, key)
    }
}

fn evaluate_tier_with_rules(rules: &[RuleEntry], key: &SourceKey) -> i32 {
    if key.damage_type == INTERNAL_POOL_DAMAGE_TYPE {
        return TIER_WHITELIST;
    }

    if matches_any_rule_of_tier(rules, TIER_WHITELIST, key) {
        return TIER_WHITELIST;
    }
    if matches_any_rule_of_tier(rules, TIER_BLACKLIST_IMMUNE, key) {
        return TIER_BLACKLIST_IMMUNE;
    }
    if matches_any_rule_of_tier(rules, TIER_BLACKLIST_WASH, key) {
        return TIER_BLACKLIST_WASH;
    }
    TIER_NORMAL
}

fn matches_any_rule_of_tier(rules: &[RuleEntry], target_tier: i32, key: &SourceKey) -> bool {
    rules
        .iter()
        .any(|rule| rule.tier == target_tier && rule_matches(rule, key))
}

fn rule_matches(rule: &RuleEntry, key: &SourceKey) -> bool {
    match rule.kind {
        KIND_DAMAGE_TYPE_ID => match_wildcard_or_exact(&rule.pattern, &key.damage_type),
        KIND_MOD_NAMESPACE => {
            extract_namespace(&key.damage_type) == Some(rule.pattern.as_str())
                || extract_namespace(&key.attacker_id) == Some(rule.pattern.as_str())
        }
        KIND_SOURCE_CLASS => match_prefix_or_wildcard(&rule.pattern, &key.source_class),
        KIND_ATTACKER_ID => match_wildcard_or_exact(&rule.pattern, &key.attacker_id),
        KIND_CALLER_PACKAGE => match_prefix_or_wildcard(&rule.pattern, &key.caller_pkg),
        _ => false,
    }
}

fn extract_namespace(id: &str) -> Option<&str> {
    id.split_once(':').map(|(ns, _)| ns).filter(|ns| !ns.is_empty())
}

fn match_wildcard_or_exact(pattern: &str, value: &str) -> bool {
    if value.is_empty() {
        return false;
    }
    if let Some(prefix) = pattern.strip_suffix('*') {
        value.starts_with(prefix)
    } else {
        value == pattern
    }
}

fn match_prefix_or_wildcard(pattern: &str, value: &str) -> bool {
    if value.is_empty() {
        return false;
    }
    if let Some(prefix) = pattern.strip_suffix('*') {
        value.starts_with(prefix)
    } else {
        value == pattern || value.starts_with(pattern)
    }
}
