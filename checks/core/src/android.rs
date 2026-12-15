#![allow(non_snake_case)]
use std::{
    ffi::{CStr, c_char, c_void},
    slice,
};
type Ptr = *mut c_void;
#[link(name = "Live2DCubismCoreJNI")]
unsafe extern "C" {
    fn csmReviveMocInPlace(p: Ptr, size: u32) -> Ptr;
    fn csmGetSizeofModel(m: Ptr) -> u32;
    fn csmInitializeModelInPlace(m: Ptr, p: Ptr, size: u32) -> Ptr;
    fn csmGetParameterCount(m: Ptr) -> i32;
    fn csmGetParameterIds(m: Ptr) -> *const *const c_char;
    fn csmGetParameterValues(m: Ptr) -> *mut f32;
    fn csmUpdateModel(m: Ptr);
    fn csmGetDrawableCount(m: Ptr) -> i32;
    fn csmGetDrawableVertexCounts(m: Ptr) -> *const i32;
    fn csmGetDrawableVertexPositions(m: Ptr) -> *const *const [f32; 2];
    fn csmGetDrawableOpacities(m: Ptr) -> *const f32;
    fn csmGetRenderOrders(m: Ptr) -> *const i32;
}
#[repr(C, align(64))]
#[derive(Clone)]
struct Block([u8; 64]);
// Standalone comparison only. Core points into these aligned allocations until return.
pub fn compare(data: &[u8]) {
    let mut r = super::load(data).unwrap();
    let mut base = super::original(data).unwrap();
    let mut bytes = vec![Block([0; 64]); data.len().div_ceil(64)];
    unsafe {
        std::ptr::copy_nonoverlapping(data.as_ptr(), bytes.as_mut_ptr().cast(), data.len());
        let moc = csmReviveMocInPlace(bytes.as_mut_ptr().cast(), data.len() as u32);
        assert!(!moc.is_null());
        let size = csmGetSizeofModel(moc);
        let mut mem = vec![Block([0; 64]); (size as usize).div_ceil(64)];
        let m = csmInitializeModelInPlace(moc, mem.as_mut_ptr().cast(), size);
        assert!(!m.is_null());
        let n = csmGetParameterCount(m) as usize;
        assert_eq!(n, r.parameter_ids().len());
        for i in 0..n {
            assert_eq!(
                CStr::from_ptr(*csmGetParameterIds(m).add(i))
                    .to_str()
                    .unwrap(),
                r.parameter_ids()[i]
            );
        }
        for scenario in ["face", "dense"] {
            let mut samples = [[0u128; 280]; 3];
            let mut errors = [0usize; 3];
            let mut worst = 0.0f32;
            for frame in 0..301 {
                let t = frame as f32 * 0.15;
                if scenario == "face" {
                    r.set_parameter("ParamAngleX", t.sin() * 25.);
                    r.set_parameter("ParamAngleY", t.cos() * 15.);
                    r.set_parameter("ParamEyeLOpen", t.sin().abs());
                    r.set_parameter("ParamMouthOpenY", t.cos().abs());
                } else {
                    for i in 0..n {
                        r.set_parameter_normalized_by_index(i, (t + i as f32 * 0.37).sin() * 0.8);
                    }
                }
                for (i, &v) in r.parameter_values().iter().enumerate() {
                    base.set_parameter_by_index(i, v);
                }
                assert_eq!(base.parameter_values(), r.parameter_values());
                std::ptr::copy_nonoverlapping(
                    r.parameter_values().as_ptr(),
                    csmGetParameterValues(m),
                    n,
                );
                // Rotate the first implementation to distribute cache and clock effects.
                for offset in 0..3 {
                    let which = (frame + offset) % 3;
                    let start = std::time::Instant::now();
                    match which {
                        0 => csmUpdateModel(m),
                        1 => base.update_meshes().unwrap(),
                        _ => r.update_meshes().unwrap(),
                    }
                    if frame > 20 {
                        samples[which][frame - 21] = start.elapsed().as_nanos();
                    }
                }
                assert_eq!(csmGetDrawableCount(m) as usize, r.meshes().len());
                let mut max = 0f32;
                let mut bad = 0;
                let mut opacity = 0;
                let mut order = 0;
                for (i, mesh) in r.meshes().iter().enumerate() {
                    let old = &base.meshes()[i];
                    let len = *csmGetDrawableVertexCounts(m).add(i) as usize;
                    assert_eq!(len, mesh.vertices().len());
                    let difference = (*csmGetDrawableOpacities(m).add(i) - mesh.opacity()).abs();
                    assert!(difference.is_finite());
                    if difference > 0.0001 {
                        opacity += 1;
                    }
                    if *csmGetRenderOrders(m).add(i) != mesh.render_order() {
                        order += 1;
                    }
                    if len == 0 {
                        continue;
                    }
                    let xy = slice::from_raw_parts(*csmGetDrawableVertexPositions(m).add(i), len);
                    for ((a, b), c) in xy.iter().zip(mesh.vertices()).zip(old.vertices()) {
                        assert_eq!(b.position(), c.position());
                        let [x, y] = b.position();
                        assert!(
                            x.is_finite() && y.is_finite() && a[0].is_finite() && a[1].is_finite()
                        );
                        let delta = (a[0] - x).abs().max((a[1] - y).abs());
                        assert!(delta.is_finite());
                        max = max.max(delta);
                        if delta > 0.0001 {
                            bad += 1;
                        }
                    }
                }
                worst = worst.max(max);
                errors[0] += bad;
                errors[1] += opacity;
                errors[2] += order;
            }
            let [core, upstream, local] = samples.map(|mut ns| {
                ns.sort_unstable();
                (ns[139] + ns[140]) / 2
            });
            println!(
                "{scenario} frames=301 max={worst} mismatches[vertex,opacity,order]={errors:?} median_ns core={core} upstream={upstream} local={local}"
            );
            assert_eq!(errors, [0; 3]);
        }
    }
}
