use super::*;

#[test]
fn bounds_tails_and_invalid_data() {
    if !supported() {
        return;
    }
    for n in 1..=35 {
        let mut xyz = vec![1.; n * 3];
        xyz[n * 3 - 3] = -9.;
        xyz[n * 3 - 2] = 9.;
        xyz[2] = -8.;
        let mut out = [0.; 6];
        assert!(unsafe { bounds(&xyz, &mut out) });
        assert_eq!(
            out,
            [
                -9.,
                if n == 1 { 9. } else { 1. },
                -8.,
                if n == 1 { -9. } else { 1. },
                9.,
                if n == 1 { -8. } else { 1. }
            ]
        );
        for invalid in [f64::INFINITY, f64::NEG_INFINITY, f64::NAN] {
            xyz[0] = invalid;
            assert!(!unsafe { bounds(&xyz, &mut out) });
        }
    }
    for n in [0, 1, 2, 4, 8, 11, 13, 14] {
        assert!(!unsafe { bounds(&vec![1.; n], &mut [0.; 6]) });
    }
}
#[test]
fn malformed_indices() {
    let points = [-1., -1., 2., 1., -1., 2., 0., 1., 2.];
    let ray = [0., 0., 0., 0., 0., 1., 2., f64::INFINITY];
    for indices in [
        &[-1, 0, 1][..],
        &[0, 1, 3],
        &[0, 1, i32::MAX],
        &[0, 1],
        &[0, 1, 2, 0],
    ] {
        assert_eq!(nearest(&points, indices, &ray), Err(()));
    }
    assert_eq!(nearest(&points[..8], &[0, 1, 2], &ray), Err(()));
    assert_eq!(nearest(&points, &[0, 1, 2, 2, 1, 0], &ray), Ok((0, 2.)));
    assert_eq!(nearest(&points, &[1, 1, 2], &ray), Ok((-1, f64::INFINITY)));
}
