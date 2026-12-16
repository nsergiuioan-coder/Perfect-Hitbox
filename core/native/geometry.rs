use std::{arch::x86_64::*, slice};

#[cfg(test)]
mod tests;

#[unsafe(no_mangle)]
pub extern "C" fn supported() -> bool {
    is_x86_feature_detected!("avx2")
}

// SAFETY: the C entry point checks hardware and OS register support before pinning.
#[target_feature(enable = "avx2")]
unsafe fn bounds(xyz: &[f64], out: &mut [f64; 6]) -> bool {
    if xyz.is_empty() || xyz.len() % 3 != 0 {
        return false;
    }
    let mut lo = [_mm256_set1_pd(f64::INFINITY); 3];
    let mut hi = [_mm256_set1_pd(f64::NEG_INFINITY); 3];
    let mut quads = xyz.chunks_exact(12);
    // Keep x y z x | y z x y | z x y z separate until the final reduction.
    // MINPD/MAXPD choose the second operand for unordered values. Remember
    // invalid exponents independently, even if a later vertex hides a NaN.
    let mut invalid = _mm256_setzero_si256();
    let exponent = _mm256_set1_epi64x(0x7ff0000000000000);
    for quad in &mut quads {
        for lane in 0..3 {
            // SAFETY: all three loads of four doubles are within a complete quad.
            let v = unsafe { _mm256_loadu_pd(quad.as_ptr().add(4 * lane)) };
            lo[lane] = _mm256_min_pd(lo[lane], v);
            hi[lane] = _mm256_max_pd(hi[lane], v);
            let e = _mm256_and_si256(exponent, _mm256_castpd_si256(v));
            invalid = _mm256_or_si256(invalid, _mm256_cmpeq_epi64(e, exponent));
        }
    }
    if _mm256_testz_si256(invalid, invalid) == 0 {
        return false;
    }
    out[..3].fill(f64::INFINITY);
    out[3..].fill(f64::NEG_INFINITY);
    for lane in 0..3 {
        let mut l = [0.; 4];
        let mut h = [0.; 4];
        // SAFETY: both arrays have space for exactly one vector.
        unsafe {
            _mm256_storeu_pd(l.as_mut_ptr(), lo[lane]);
            _mm256_storeu_pd(h.as_mut_ptr(), hi[lane]);
        }
        for j in 0..4 {
            let axis = (4 * lane + j) % 3;
            out[axis] = out[axis].min(l[j]);
            out[axis + 3] = out[axis + 3].max(h[j]);
        }
    }
    for (i, &v) in quads.remainder().iter().enumerate() {
        if !v.is_finite() {
            return false;
        }
        out[i % 3] = out[i % 3].min(v);
        out[i % 3 + 3] = out[i % 3 + 3].max(v);
    }
    true
}

// Same order of operations and strict upper wall limit as Direct.first.
// Only reached after a successful finite bounds scan of the immutable XYZ.
fn nearest(xyz: &[f64], ids: &[i32], ray: &[f64; 8]) -> Result<(i32, f64), ()> {
    let (vertices, tail) = xyz.as_chunks::<3>();
    if !tail.is_empty() || ids.len() % 3 != 0 {
        return Err(());
    }
    let [ox, oy, oz, dx, dy, dz, reach, mut best] = *ray;
    let mut face = -1;
    for (i, tri) in ids.chunks_exact(3).enumerate() {
        let &[x, y, z] = vertices.get(tri[0] as usize).ok_or(())?;
        let &[bx, by, bz] = vertices.get(tri[1] as usize).ok_or(())?;
        let &[cx, cy, cz] = vertices.get(tri[2] as usize).ok_or(())?;
        let (ex, ey, ez) = (bx - x, by - y, bz - z);
        let (fx, fy, fz) = (cx - x, cy - y, cz - z);
        let (px, py, pz) = (dy * fz - dz * fy, dz * fx - dx * fz, dx * fy - dy * fx);
        let det = ex * px + ey * py + ez * pz;
        if det == 0. {
            continue;
        }
        let (x, y, z) = (ox - x, oy - y, oz - z);
        let u = (x * px + y * py + z * pz) / det;
        if u < 0. || u > 1. {
            continue;
        }
        let (qx, qy, qz) = (y * ez - z * ey, z * ex - x * ez, x * ey - y * ex);
        let v = (dx * qx + dy * qy + dz * qz) / det;
        if v < 0. || u + v > 1. {
            continue;
        }
        let t = (fx * qx + fy * qy + fz * qz) / det;
        if t >= 0. && t <= reach && t < best {
            face = i as i32;
            best = t;
        }
    }
    Ok((face, best))
}

// SAFETY: bridge.c checks lengths and AVX2. JVM arrays are immutable Surface
// storage pinned for this call only. Ray and output refer to disjoint C locals.
#[unsafe(no_mangle)]
unsafe extern "C" fn ph_bounds(p: *const f64, n: usize, out: &mut [f64; 6]) -> bool {
    unsafe { bounds(slice::from_raw_parts(p, n), out) }
}
#[unsafe(no_mangle)]
unsafe extern "C" fn ph_nearest(
    p: *const f64,
    n: usize,
    ids: *const i32,
    m: usize,
    ray: &[f64; 8],
    out: &mut f64,
) -> i32 {
    let hit = unsafe {
        nearest(
            slice::from_raw_parts(p, n),
            slice::from_raw_parts(ids, m),
            ray,
        )
    };
    match hit {
        Ok((face, t)) => {
            *out = t;
            face
        }
        Err(()) => -2,
    }
}
