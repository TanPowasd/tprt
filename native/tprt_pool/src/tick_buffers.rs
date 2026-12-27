//! Temporary storage for the single JNI pool transaction. No Java pointers or ledger state live here.
use std::cell::RefCell;

// Limit retained payload per calling thread. Wider batches still settle together under one lock.
const RETAIN_ROWS: usize = 16_384;

#[derive(Default)]
pub(super) struct TickBuffers {
    pub hi: Vec<i64>,
    pub lo: Vec<i64>,
    pub hp: Vec<f32>,
    pub max_hp: Vec<f32>,
    pub flags: Vec<u8>,
    pub players: Vec<bool>,
    pub damage: Vec<f32>,
    pub heal: Vec<f32>,
    pub damage_pool: Vec<f32>,
    pub heal_pool: Vec<f32>,
}

thread_local! {
    static TICK: RefCell<TickBuffers> = RefCell::new(TickBuffers::default());
}

impl TickBuffers {
    fn prepare(&mut self, n: usize) {
        self.hi.resize(n, 0);
        self.lo.resize(n, 0);
        self.hp.resize(n, 0.);
        self.max_hp.resize(n, 0.);
        self.flags.resize(n, 0);
        self.players.clear();
        // Also match the old fresh buffers if the guarded ledger returns early.
        for column in [
            &mut self.damage,
            &mut self.heal,
            &mut self.damage_pool,
            &mut self.heal_pool,
        ] {
            column.clear();
            column.resize(n, 0.);
        }
    }

    pub fn decode_players(&mut self) {
        self.players.extend(self.flags.iter().map(|&x| x != 0));
    }
}

pub(super) fn with_buffers(n: usize, run: impl FnOnce(&mut TickBuffers)) {
    TICK.with(|local| {
        if n <= RETAIN_ROWS {
            if let Ok(mut buffers) = local.try_borrow_mut() {
                buffers.prepare(n);
                return run(&mut buffers);
            }
        }
        // Oversized batches and reentrant use must not replace the outer thread's columns.
        let mut temporary = TickBuffers::default();
        temporary.prepare(n);
        run(&mut temporary);
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    fn pointers(b: &TickBuffers) -> [usize; 10] {
        [
            b.hi.as_ptr() as usize,
            b.lo.as_ptr() as usize,
            b.hp.as_ptr() as usize,
            b.max_hp.as_ptr() as usize,
            b.flags.as_ptr() as usize,
            b.players.as_ptr() as usize,
            b.damage.as_ptr() as usize,
            b.heal.as_ptr() as usize,
            b.damage_pool.as_ptr() as usize,
            b.heal_pool.as_ptr() as usize,
        ]
    }

    #[test]
    fn reuses_all_columns_without_leaking_rows() {
        let mut warm = [0; 10];
        with_buffers(256, |b| {
            b.flags.fill(0xff);
            b.decode_players();
            assert!(b.players.iter().all(|&flag| flag));
            b.damage.fill(17.);
            b.heal.fill(19.);
            b.damage_pool.fill(29.);
            b.heal_pool.fill(31.);
            warm = pointers(b);
        });
        for n in [1, 32, 65, 256, 3] {
            with_buffers(n, |b| {
                b.flags.fill(0);
                b.decode_players();
                assert_eq!(pointers(b), warm);
                assert_eq!(b.players, vec![false; n]);
                for column in [&b.damage, &b.heal, &b.damage_pool, &b.heal_pool] {
                    assert_eq!(column, &vec![0.; n]);
                }
            });
        }
    }

    #[test]
    fn nested_and_oversized_batches_have_private_storage() {
        let mut first = 0;
        with_buffers(32, |outer| {
            first = outer.hi.as_ptr() as usize;
            outer.hi[0] = 42;
            with_buffers(32, |inner| {
                assert_ne!(inner.hi.as_ptr(), outer.hi.as_ptr());
                inner.hi[0] = 7;
            });
            assert_eq!(outer.hi[0], 42);
        });
        with_buffers(RETAIN_ROWS + 1, |wide| {
            assert_eq!(wide.hi.len(), RETAIN_ROWS + 1);
            assert_ne!(wide.hi.as_ptr() as usize, first);
        });
        with_buffers(32, |normal| assert_eq!(normal.hi.as_ptr() as usize, first));
    }
}
