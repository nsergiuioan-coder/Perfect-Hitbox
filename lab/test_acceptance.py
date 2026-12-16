from hashlib import sha256
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import numpy as np

import acceptance
import motion
from acceptance import evaluate, map_inputs, projected_reference, seal_maps, verify_maps, view_grid
from motion import fixture_origin
from reference import _nearest_distances
from server_probe import check_core


def trial(**changes):
    return dict(dict(scene="boss", frame=9, requested=9, owners=1,
                     status="READY", reference=2., actual=2., reach=3., wall=np.inf), **changes)


class AcceptanceTest(unittest.TestCase):
    def test_mixed_inventory_builds(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for name in ("vanilla", "holdout"):
                path = root / (name + ".json")
                path.write_text('{"product_sha256":"v1"}')
                self.assertEqual(acceptance.read_inventory(root, name, "v1")["product_sha256"], "v1")
                for other in ({"product_sha256": "v2"}, {}):
                    path.write_text(json.dumps(other))
                    with self.assertRaisesRegex(ValueError, "provenance"):
                        acceptance.read_inventory(root, name, "v1")

    def test_mixed_motion_builds(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            game = root / "game"
            (game / "mods").mkdir(parents=True)
            (game / "mods/perfecthitbox.jar").write_bytes(b"v1")
            for case in ("wing", "bite"):
                for stage in ("before", "after"):
                    for suffix in (".json", "-0.json", "-1.json", "-0.tri", "-1.tri"):
                        (game / f"{case}-{stage}{suffix}").write_bytes(b"sample v1")
            digest = sha256(b"v1").hexdigest()
            out = root / "motion"
            (root / "build").mkdir()
            with (patch.object(motion, "ROOT", root), patch.object(motion, "OUTPUT", out),
                  patch.object(motion, "prepare", return_value=game), patch.object(motion, "hidden"),
                  patch.object(motion, "command"), patch.object(motion, "verify")):
                cases = ["wing", "bite"]
                motion.capture(cases)
                motion.verify_capture(out, cases, digest)
                with self.assertRaisesRegex(ValueError, "provenance"):
                    motion.verify_capture(out, cases, sha256(b"v2").hexdigest())
                for name in ("wing-before.json", "wing-after-0.json", "bite-before-1.tri"):
                    (out / name).write_bytes(b"sample v2")
                    with self.assertRaisesRegex(ValueError, "provenance"):
                        motion.verify_capture(out, cases, digest)
                    (out / name).write_bytes(b"sample v1")
                motion.capture(["wing"])
                with self.assertRaisesRegex(ValueError, "provenance"):
                    motion.verify_capture(out, cases, digest)
                (game / "wing-after-1.tri").unlink()
                with self.assertRaises(FileNotFoundError):
                    motion.capture(["wing"])
                with self.assertRaisesRegex(ValueError, "unverified"):
                    motion.verify_capture(out, ["wing"], digest)

    def test_motion_uses_packaged_product(self):
        with patch("motion.subprocess.run") as run:
            run.return_value.stdout = np.array([1.], dtype=">f8").tobytes()
            motion.direct({"test": (np.zeros((1, 8)), np.zeros(3))})
            cmd = run.call_args.args[0]
            self.assertEqual(Path(cmd[cmd.index("-cp")+1]), acceptance.product())

    def test_map_provenance(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            poses = root / "poses"
            poses.mkdir()
            jar = root / "product.jar"
            jar.write_bytes(b"v1")
            maps = root / "maps.npz"
            maps.write_bytes(b"one ray map")
            for name in ("pose-0", "pose-1"):
                (poses / (name+".json")).write_text('{"frame":9}')
                (poses / (name+".tri")).write_text(name)
            summary = poses / "results.json"
            summary.write_text('{"pose-0":{"frame":9},"pose-1":{"frame":9}}')
            with self.assertRaisesRegex(ValueError, "unverified"):
                map_inputs(root, jar)
            source = root / "game"
            poses.rename(source)
            poses.mkdir()
            acceptance.capture.save_recording(source, poses, [p.name for p in source.iterdir()],
                                              sha256(jar.read_bytes()).hexdigest())
            inputs = map_inputs(root, jar)
            seal_maps(root, jar, inputs)
            verify_maps(root, jar)
            for path in (jar, summary, poses / "pose-1.json", poses / "pose-0.tri", maps):
                with self.subTest(path=path):
                    original = path.read_bytes()
                    path.write_bytes(original + b" ")
                    with self.assertRaisesRegex(ValueError, "provenance"):
                        verify_maps(root, jar)
                    path.write_bytes(original)
            jar.write_bytes(b"v2")
            with self.assertRaisesRegex(ValueError, "changed|provenance"):
                seal_maps(root, jar, inputs)

    def test_fallback_is_not_success(self):
        rows = [trial()] * 10000 + [trial(status="NATIVE")] * 100
        report = evaluate(rows)["boss"]
        self.assertFalse(report["passed"])
        self.assertEqual(report["unavailable"], 100)
        self.assertEqual(report["tp"], 10000)

    def test_missing_frame_fails(self):
        record = trial()
        del record["frame"]
        self.assertFalse(evaluate([record])["boss"]["passed"])
        for frame in (None, 8):
            self.assertFalse(evaluate([trial(frame=frame)])["boss"]["passed"])

    def test_invalid_reference(self):
        for ref in (np.nan, -1.):
            with self.assertRaises(ValueError):
                evaluate([trial(), trial(reference=ref, actual=np.inf)])

    def test_stale_pose_is_not_automatic_coverage(self):
        self.assertEqual(evaluate([trial(frame=8)])["boss"]["coverage"], 0)

    def test_empty_denominator(self):
        self.assertFalse(evaluate([trial(reference=np.inf, actual=np.inf)])["boss"]["passed"])
        with self.assertRaises(ValueError):
            evaluate([])

    def test_duplicate_owner(self):
        self.assertFalse(evaluate([trial(owners=2)])["boss"]["passed"])

    def test_no_client_dependency(self):
        self.assertEqual(check_core(), {"java.base"})

    def test_scene_separation(self):
        rows = [trial(), trial(scene="roll", actual=2.02), trial(scene="limit", reach=1.99),
                trial(scene="wall", wall=2.)]
        report = evaluate(rows)
        self.assertTrue(report["boss"]["passed"])
        for scene in ("roll", "limit", "wall"):
            self.assertFalse(report[scene]["passed"])

    def test_projected_rays(self):
        mesh = np.random.default_rng(42).uniform(-4, 4, (17, 3, 3))
        for view in range(6):
            rays, uv = view_grid(mesh, view)
            truth = _nearest_distances(mesh-rays[0,:3], rays[:,3:6], rays[0,6])
            self.assertGreater(np.isfinite(truth).sum(), 0)
            np.testing.assert_allclose(projected_reference(mesh, rays, uv), truth, atol=1e-8)

    def test_independent_motion_origin(self):
        np.testing.assert_array_equal(fixture_origin("teleport-after", 0, [-14, 83, 0]), [-14, 83, 0])
        for i in [0, 1]:
            with self.assertRaises(ValueError):
                fixture_origin("wing-before", i, [0.1, 83, 0])
