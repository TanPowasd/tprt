"""P7 changes only two target kernels, the Rust ledger and internal pool iteration."""
import unittest

import contracts as c


class P7Contracts(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.baseline = c.parse(c.FIXTURE.read_bytes())
        cls.files = c.working()
        cls.end = c.REVIEWS.index('p7-batch.json') + 1
        cls.start = c.REVIEWS.index('p7-tracking.json')

    def test_reviewer_scope_and_p6_hooks_are_fixed(self):
        stages = c.REVIEWS[:self.start]
        prior = c.reviewed_reference(self.baseline, stages)
        allowed = {
            'p7-tracking.json': {'native/tprt_pool/src/ops.rs', 'native/tprt_pool/csrc/tprt_ops.c'},
            'p7-ledger.json': {'native/tprt_pool/src/ledger.rs', 'native/tprt_pool/src/lib.rs'},
            'p7-batch.json': {'pool/EntityPoolManager.java'},
        }
        self.assertEqual(tuple(allowed), c.REVIEWS[self.start:self.end])
        for review, paths in allowed.items():
            stages += (review,)
            step = c.reviewed_reference(self.baseline, stages)
            for key in prior.keys() - {'implementation'}:
                self.assertEqual(prior[key], step[key], key)
            old, new = prior['implementation'], step['implementation']
            self.assertEqual(old.keys(), new.keys())
            self.assertEqual(paths, {key for key in old if old[key] != new[key]})
            self.assertFalse(paths & {row.get('source') for row in step['modifiers'].values()})
            prior = step

    def test_changes_to_bounds_identity_and_event_conditions_are_detected(self):
        expected = c.reviewed_reference(self.baseline)['implementation']
        for file, old, altered in [
            ('native/tprt_pool/src/ops.rs', 'DEGREE_BOUND_SQ: f64 = 6400.0', 'DEGREE_BOUND_SQ: f64 = 6700.0'),
            ('native/tprt_pool/csrc/tprt_ops.c', 'degree_bound_sq = 6400.0', 'degree_bound_sq = 6700.0'),
            ('native/tprt_pool/src/ops.rs', 'eye_dot.acos() * rad_to_deg + arr_len * 0.25',
             'eye_dot.acos() * rad_to_deg + arr_len * 0.26'),
            ('native/tprt_pool/csrc/tprt_ops.c', 'best_idx = i + bit', 'best_idx = bit'),
            ('native/tprt_pool/src/ledger.rs', 'is_active || existing.is_none()', 'is_active'),
            ('native/tprt_pool/src/lib.rs', 'if state.entities.is_empty()', 'if state.entities.len() <= 1'),
            ('pool/EntityPoolManager.java', 'if (!(dmg > 0.0f || heal > 0.0f))', 'if (dmg <= 0.0f)'),
        ]:
            path = file if file.startswith('native/') else c.JAVA + file
            src = self.files[path]
            self.assertIn(old.encode(), src)
            self.assertEqual(expected[file], c.inventory({path: src})['implementation'][file])
            changed = c.inventory({path: src.replace(old.encode(), altered.encode(), 1)})
            self.assertNotEqual(expected[file], changed['implementation'][file])
