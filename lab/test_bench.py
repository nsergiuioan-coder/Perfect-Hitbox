import json
from pathlib import Path
from types import SimpleNamespace
import tempfile
import unittest
from unittest.mock import patch

import bench
import bench_summary


class BenchmarkTest(unittest.TestCase):
    def test_crossing_ends_at_five_pairs(self):
        losses = [1, 3, 5, 6, 8]
        args = SimpleNamespace(seed=424242, warmup=15, seconds=60, scenes="boss", pairs=5)
        def fake_pair(folder, scene, number, args, config):
            return dict(fps_loss_pct=losses[(number-1)%5], p99_increase_pct=0, A={}, B={"ready_end":1})
        with (tempfile.TemporaryDirectory() as tmp, patch.object(bench, "OUT", Path(tmp)),
              patch.object(bench, "manifest", return_value={}),
              patch.object(bench, "measure_pair", side_effect=fake_pair) as run):
            bench.suite(args)
            self.assertEqual(run.call_count, 5)
            summary = json.loads((Path(tmp)/"full/boss/summary.json").read_bytes())
            self.assertTrue(summary["complete"])
            self.assertEqual(summary["required"], 5)
            self.assertEqual(summary["fps_loss_pct"], losses)

    def test_verify_runner_provenance(self):
        archived = "1b06afb5a23d3da836f6a320fe41ad5a6d96d2f8e7aa89a6fecb0a4c4fec4363"
        bench_summary.verify_runner(archived)
        bench_summary.verify_runner(bench.digest(Path(bench.__file__)))
        with self.assertRaises(ValueError):
            bench_summary.verify_runner("0"*64)
        with patch.object(bench_summary, "ARCHIVE", Path(__file__)), self.assertRaises(ValueError):
            bench_summary.verify_runner(archived)

    def test_crossing_requires_near_median_and_both_sides(self):
        self.assertTrue(bench.crossing([1, 3, 5, 6, 8]))
        self.assertFalse(bench.crossing([0, 0, 1, 1, 6]))
        self.assertFalse(bench.crossing([6, 6, 6, 6, 6]))
        self.assertFalse(bench.crossing([1, 9, 9, 9, 9]))

    def test_retry_relaunches_both_legs_and_resume_checks_raw_data(self):
        runs = []
        def launch(folder, scene, product, config):
            runs.append(folder.name)
            folder.mkdir()
            (folder/"client.log").write_text("ok")
            if len(runs)==2:
                raise RuntimeError("overlay")
            return dict(fps=90 if product else 100, frame_p99_ms=2 if product else 1)

        with (tempfile.TemporaryDirectory() as tmp, patch.object(bench, "launch", launch),
              patch.object(bench, "manifest", return_value={}), patch.object(bench, "validate_pair"),
              patch.object(bench.time, "sleep")):
            root = Path(tmp)
            def resume():
                return bench.measure_pair(root,"boss",2,None,{})
            self.assertAlmostEqual(resume()["fps_loss_pct"],10)
            self.assertEqual(resume()["p99_increase_pct"],100)
            self.assertEqual(runs,list("BABA"))
            (root/"pair-02/A/client.log").write_text("changed")
            with self.assertRaises(ValueError):
                resume()

    def test_incomplete_measurement(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            info = dict(scene="boss", product=False, count=1, warmup_ns=10**9, frames=1, ticks=1)
            (root/"run.json").write_text(json.dumps(info))
            (root/"frames.csv").write_text("elapsed_ns,frame_ns\n500,500\n")
            (root/"ticks.csv").write_text("elapsed_ns,tick_ns\n300,50\n")
            with self.assertRaisesRegex(ValueError, "incomplete"):
                bench.load_trace(root,"boss",False,dict(seconds=60,warmup=1))

    def test_camera_changed(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for leg in "AB":
                (root/leg).mkdir()
                run = dict(camera=leg, count=1, scene="boss")
                (root/leg/"run.json").write_text(json.dumps(run))
            with self.assertRaisesRegex(ValueError, "camera"):
                bench.validate_pair(root)
