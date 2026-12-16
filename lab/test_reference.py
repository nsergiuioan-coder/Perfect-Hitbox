import gzip
import json
import os
from pathlib import Path
import struct
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZipFile

from reference import replay, _posed_triangles


MANIFEST = Path(__file__).with_name("inputs.json")


class HistoricalReplayTest(unittest.TestCase):
    def setUp(self):
        manifest = json.loads(MANIFEST.read_text(encoding="utf-8"))
        self.mesh = Path(os.environ.get(
            "PERFECTHITBOX_MESH", MANIFEST.parent / manifest["mesh"]["path"]
        ))
        self.archive = Path(os.environ.get(
            "PERFECTHITBOX_ARCHIVE", MANIFEST.parent / manifest["archive"]["path"]
        ))
        self.scans = {scan["id"]: scan for scan in manifest["scans"]}

    def scan(self, name):
        scan = self.scans[name]
        for path in (self.mesh, self.archive):
            self.assertTrue(path.is_file(), f"MISSING: {path}")
        with ZipFile(self.archive) as source:
            self.assertIn(scan["rays"]["member"], source.namelist(), "MISSING rays")
            return source.read(scan["rays"]["member"]), scan["reach"]

    def assert_counts(self, expected, metrics):
        self.assertEqual(expected, (metrics.tp, metrics.fp, metrics.fn, metrics.tn))

    def test_original_pose(self):
        rays, reach = self.scan("boss_c")
        metrics = replay(self.mesh, rays, reach)
        self.assert_counts((970, 0, 0, 2351), metrics)
        self.assertLess(metrics.max_error, 0.002)

        pose, *rows = rays.splitlines()
        hit = next(row for row in rows if float(row.rsplit(b",", 1)[1]) > 0)
        x, y, z, distance = hit.decode().split(",")
        reversed_ray = f"{-float(x)},{-float(y)},{-float(z)},{distance}".encode()
        self.assert_counts((1, 0, 0, 0), replay(self.mesh, pose + b"\n" + hit, reach))
        self.assert_counts(
            (0, 1, 0, 0), replay(self.mesh, pose + b"\n" + reversed_ray, reach)
        )

    def test_box_and_countered(self):
        for name in ("off_b", "ctoff_a"):
            with self.subTest(scan=name):
                rays, reach = self.scan(name)
                self.assert_counts((313, 35, 631, 2342), replay(self.mesh, rays, reach))

    def test_limit(self):
        with TemporaryDirectory() as directory:
            mesh = Path(directory) / "triangle.mesh.gz"
            header = struct.pack(">iii", 3, 1, 3)
            corners = b"".join(struct.pack(">i12x", index) for index in range(3))
            vertices = struct.pack(">9h", -640, -640, 0, 640, -640, 0, 0, 640, 0)
            mesh.write_bytes(gzip.compress(header + corners + bytes(8) + vertices + bytes(9)))
            rays = b"0,0,0,1,0,0,0,1,0,0,64.01,0,0,0\n0,0,1,64.01\n"

            self.assert_counts((0, 1, 0, 0), replay(mesh, rays, 64))
            self.assert_counts((1, 0, 0, 0), replay(mesh, rays, 64.01))
            doubled = rays.replace(b'0,0,1,64.01', b'0,0,2,64.01')
            self.assert_counts((0, 1, 0, 0), replay(mesh, doubled, 64))
            self.assert_counts((1, 0, 0, 0), replay(mesh, doubled, 64.01))

    def test_jaw_flag_is_per_corner_before_roll_and_stretch(self):
        import math
        import numpy as np
        with TemporaryDirectory() as directory:
            mesh = Path(directory) / 'triangle.mesh.gz'
            header = struct.pack('>iii', 2, 2, 3)
            corners = b''.join(struct.pack('>i8xB3x', i, flag) for i, flag in [(0,2), (0,1), (1,0)])
            def frame(z):
                return struct.pack('>6h6x', 640, 1024, 640*z, 0, 0, 0)
            mesh.write_bytes(gzip.compress(header + corners + bytes(8) + frame(11) + frame(12)))
            pose = [0, 1, .2, 2, math.pi/2, math.pi/2, math.pi/2, 3] + [0]*6
            result = _posed_triangles(mesh, pose)
            np.testing.assert_allclose(result[0, :2], [[61.2,15.2,-12], [67.2,15.2,-10]], atol=1e-5)


if __name__ == "__main__":
    unittest.main()
