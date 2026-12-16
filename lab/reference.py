"""Replay the three historical targeting scans offline with Python 3.12 and NumPy."""

from argparse import ArgumentParser
from dataclasses import asdict, dataclass
import gzip
from hashlib import sha256
from io import BytesIO
import json
from pathlib import Path
import struct
from zipfile import BadZipFile, ZipFile

import numpy as np


MANIFEST = Path(__file__).with_name("inputs.json")
POSE_FIELDS = (
    "frame_a", "frame_b", "blend", "scale", "yaw", "roll", "jaw", "stretch",
    "entity_x", "entity_y", "entity_z", "eye_x", "eye_y", "eye_z",
)


@dataclass(frozen=True)
class Metrics:
    tp: int
    fp: int
    fn: int
    tn: int
    p99_error: float | None
    max_error: float | None


def _pose_and_rays(rays: bytes):
    header, _, rows = rays.partition(b"\n")
    pose = tuple(float(value) for value in header.split(b","))
    if len(pose) != len(POSE_FIELDS) or not np.isfinite(pose).all():
        raise ValueError("Invalid ray pose header")
    directions_and_hits = np.loadtxt(BytesIO(rows), delimiter=",", ndmin=2)
    if directions_and_hits.shape[1] != 4 or not np.isfinite(directions_and_hits).all():
        raise ValueError("Expected finite dx, dy, dz and observed distance for each ray")
    return pose, directions_and_hits


def _posed_triangles(mesh: Path, pose):
    frame_a, frame_b, blend, scale, yaw, roll, jaw, stretch, *origins = pose
    with gzip.open(mesh, "rb") as source:
        vertex_count, frame_count = struct.unpack(">2i", source.read(8))
        if vertex_count <= 0 or any(
            frame != int(frame) or not 0 <= frame < frame_count for frame in (frame_a, frame_b)
        ):
            raise ValueError("Invalid mesh vertex count or pose frame index")

        groups = []
        for _ in range(3):
            corner_count, = struct.unpack(">i", source.read(4))
            if corner_count < 0 or corner_count % 3:
                raise ValueError("Expected complete triangles in each mesh group")
            corners = np.frombuffer(source.read(corner_count * 16), dtype=">i4")
            groups.append(corners.reshape(corner_count, 4))
        corners = np.concatenate(groups)
        indices = corners[:, 0]
        if not len(indices) or np.any((indices < 0) | (indices >= vertex_count)):
            raise ValueError("Invalid triangle indices")

        frame_start = source.tell()
        positions = []
        for frame in (int(frame_a), int(frame_b)):
            # After the position shorts, each frame stores three normal bytes per vertex.
            source.seek(frame_start + frame * vertex_count * 9)
            coordinates = np.frombuffer(source.read(vertex_count * 6), dtype=">i2")
            positions.append(coordinates.reshape(vertex_count, 3) / 640.0)

    vertices = (positions[0] * (1 - blend) + positions[1] * blend)[indices]
    if jaw:
        # The renderer uses Minecraft's 65536-sample sine table at the hinge.
        phase = np.float32(jaw) * np.float32(10430.378)
        s = np.sin(int(phase) * np.pi / 32768)
        c = np.sin(int(phase + np.float32(16384)) * np.pi / 32768)
        lower = (corners[:, 3] >> 24) == 2  # high byte before RGB, per corner
        dy, dz = (vertices[lower, 1:] - [1.6, 10.2]).T
        vertices[lower, 1] = 1.6 + c * dy - s * dz
        vertices[lower, 2] = 10.2 + s * dy + c * dz
    vertices[:, 2] *= stretch
    if roll:
        c, s = np.cos(roll), np.sin(roll)
        vertices[:, :2] = (vertices[:, :2] - [0, 6.6]) @ [[c, s], [-s, c]] + [0, 6.6]
    c, s = np.cos(yaw), np.sin(yaw)
    rotation = np.array(((c, 0, -s), (0, 1, 0), (s, 0, c)))
    entity, eye = np.asarray(origins).reshape(2, 3)
    vertices = vertices @ rotation * scale + (entity - eye)
    return vertices.reshape(-1, 3, 3)


def _nearest_distances(triangles, directions, reach):
    lengths = np.linalg.norm(directions, axis=1)
    if not np.all(np.isfinite(lengths) & (lengths > 0)):
        raise ValueError("Ray directions must have finite, nonzero lengths")
    directions = directions / lengths[:, None]
    a, b, c = triangles.transpose(1, 0, 2)
    normals = np.cross(b - a, c - a)
    plane_offsets = np.einsum("ij,ij->i", a, normals)

    # Every ray starts at the eye (the origin). Each plane through the eye and an
    # edge bounds the triangle's projection. Either winding is accepted.
    planes = np.array((np.cross(a, b), np.cross(b, c), np.cross(c, a)))
    nearest = np.empty(len(directions))
    block_size = 32
    edge_tolerance = 1e-10
    for start in range(0, len(directions), block_size):
        batch = directions[start:start + block_size].T
        edges = planes @ batch
        inside = (edges >= -edge_tolerance).all(axis=0) | (edges <= edge_tolerance).all(axis=0)
        denominators = normals @ batch
        distances = np.full(denominators.shape, np.inf)
        np.divide(plane_offsets[:, None], denominators, out=distances, where=denominators != 0)
        valid = inside & (distances > 0) & (distances <= reach)
        nearest[start:start + block_size] = np.where(valid, distances, np.inf).min(axis=0)
    return nearest


def _replay(mesh: Path, rays: bytes, reach: float):
    if not np.isfinite(reach) or reach < 0:
        raise ValueError("Reach must be finite and nonnegative")
    pose, records = _pose_and_rays(rays)
    nearest = _nearest_distances(_posed_triangles(mesh, pose), records[:, :3], reach)
    observed = records[:, 3]
    found = observed > 0
    expected = np.isfinite(nearest)
    matched = found & expected
    errors = abs(observed[matched] - nearest[matched])
    metrics = Metrics(
        tp=int(matched.sum()),
        fp=int((found & ~expected).sum()),
        fn=int((~found & expected).sum()),
        tn=int((~found & ~expected).sum()),
        p99_error=float(np.quantile(errors, 0.99)) if errors.size else None,
        max_error=float(errors.max()) if errors.size else None,
    )
    return metrics, pose, records, nearest


def replay(mesh: Path, rays: bytes, reach: float) -> Metrics:
    """Compare recorded observations to the first geometric hit, in blocks."""
    return _replay(mesh, rays, reach)[0]


def _require_hash(data: bytes, expected: str, label: str):
    if sha256(data).hexdigest() != expected:
        raise ValueError(f"SHA-256 mismatch: {label}")


def _compare_scan(mesh: Path, source: ZipFile, scan):
    rays = source.read(scan["rays"]["member"])
    _require_hash(rays, scan["rays"]["sha256"], scan["rays"]["member"])
    metrics, pose, records, nearest = _replay(mesh, rays, scan["reach"])
    counts = [metrics.tp, metrics.fp, metrics.fn, metrics.tn]
    if dict(zip(POSE_FIELDS, pose)) != scan["pose"] or len(records) != scan["count"]:
        raise ValueError(f"{scan['id']}: pose or ray count differs")
    if counts != scan["counts"]:
        raise ValueError(f"{scan['id']}: counts {counts}, expected {scan['counts']}")
    if "max_error" in scan and (metrics.max_error is None or metrics.max_error >= scan["max_error"]):
        raise ValueError(f"{scan['id']}: max error {metrics.max_error} blocks")

    checked = source.read(scan["checked"]["member"])
    _require_hash(checked, scan["checked"]["sha256"], scan["checked"]["member"])
    historical = np.loadtxt(BytesIO(checked), delimiter=",", skiprows=1, ndmin=2)
    if historical.shape != (len(records), 5) or not np.array_equal(historical[:, :4], records):
        raise ValueError(f"{scan['id']}: recorded rays differ from verified CSV")
    # The CSV stored the ray parameter. Convert it to blocks using the recorded
    # directions, whose lengths differ slightly from one.
    archived = historical[:, 4]
    lengths = np.linalg.norm(records[:, :3], axis=1)
    archived_distances = np.where(archived > 0, archived * lengths, -1.0)
    distances = np.where(np.isfinite(nearest), nearest, -1.0)
    if not np.allclose(archived_distances, distances, rtol=0, atol=1e-8):
        raise ValueError(f"{scan['id']}: rows differ from verified CSV")
    return {"id": scan["id"], "reach": scan["reach"], "count": len(records), **asdict(metrics)}


def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("--mesh", type=Path, help="Override the local compressed mesh path")
    parser.add_argument("--archive", type=Path, help="Override the local benchmark archive path")
    args = parser.parse_args()
    manifest = json.loads(MANIFEST.read_text(encoding="utf-8"))
    mesh = args.mesh or MANIFEST.parent / manifest["mesh"]["path"]
    archive = args.archive or MANIFEST.parent / manifest["archive"]["path"]
    try:
        for path in (mesh, archive):
            if not path.is_file():
                raise FileNotFoundError(path)
        with ZipFile(archive) as source:
            names = set(source.namelist())
            for scan in manifest["scans"]:
                for key in ("rays", "checked"):
                    member = scan[key]["member"]
                    if member not in names:
                        raise FileNotFoundError(f"{archive} / {member}")
            _require_hash(mesh.read_bytes(), manifest["mesh"]["sha256"], str(mesh))
            _require_hash(archive.read_bytes(), manifest["archive"]["sha256"], str(archive))
            results = [_compare_scan(mesh, source, scan) for scan in manifest["scans"]]
    except FileNotFoundError as error:
        parser.exit(1, f"MISSING: {error}\n")
    except (ValueError, BadZipFile) as error:
        parser.exit(1, f"{error}\n")
    print(json.dumps(results, indent=2))


if __name__ == "__main__":
    main()
