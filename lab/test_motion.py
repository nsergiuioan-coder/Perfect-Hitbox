import unittest

import numpy as np

from motion import metrics, check_order


class MotionTest(unittest.TestCase):
    def test_missing_is_not_a_measured_miss(self):
        actual = np.array([3, np.inf, np.inf, 2])
        self.assertEqual(metrics(actual, None), {"unavailable": 4})
        result = metrics(actual, np.array([3.005, np.inf, 4, np.inf]))
        self.assertEqual([result[k] for k in ("tp", "tn", "fp", "fn")], [1, 1, 1, 1])
        self.assertAlmostEqual(result["p99_error"], 0.005)

    def test_stale_after_teleport_or_reload(self):
        key = dict(entity="a", frame=12, resourceEpoch=1, worldEpoch=1)
        for reason in ("teleport", "reload"):
            next_key = dict(key, frame=13, resourceEpoch=2 if reason == "reload" else 1)
            with self.assertRaises(ValueError):
                check_order(reason, key, next_key, dict(status="READY", key=key))
            check_order(reason, key, next_key, dict(status="MISSING"))
        check_order("wing", key, dict(key, frame=13), dict(status="READY", key=key))
        with self.assertRaises(ValueError):
            check_order("wing", key, dict(key, frame=13), dict(status="READY", key=dict(key, frame=10)))
