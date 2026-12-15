//! One Java-owned direct buffer per motion. No handles, threads or frame allocations.
mod mesh;
use jni_sys::{jboolean, jclass, jint, jobject, JNIEnv};

// Header: result, first segment, exclusive end, cursor (word offsets).
// Segment: start/end time, start/end value, two controls, type.
const HEADER: usize = 4;
const SEG: usize = 7;

#[inline]
fn lerp(a: f32, b: f32, t: f32) -> f32 {
    a + (b - a) * t
}

#[inline]
fn sample(s: &[u32], time: f32) -> f32 {
    let f = f32::from_bits;
    let (a, b) = (f(s[2]), f(s[3]));
    let dt = f(s[1]) - f(s[0]);
    match s[6] {
        2 => return a,
        3 => return b,
        _ if dt <= 0.0 => return a,
        _ => {}
    }
    let t = ((time - f(s[0])) / dt).max(0.0);
    if s[6] == 0 {
        return lerp(a, b, t);
    }
    // Preserve Cubism's de Casteljau operation order, including f32 rounding.
    let (c, d) = (f(s[4]), f(s[5]));
    let mid = lerp(c, d, t);
    lerp(lerp(lerp(a, c, t), mid, t), lerp(mid, lerp(d, b, t), t), t)
}

fn evaluate(words: &mut [u32], count: usize, time: f32, correction: bool, duration: f32) -> bool {
    if count > words.len() / HEADER {
        return false;
    }
    let f = f32::from_bits;
    for i in 0..count {
        let h = i * HEADER;
        let first = words[h + 1] as usize;
        let end = words[h + 2] as usize;
        let mut pos = words[h + 3] as usize;
        if first < count * HEADER
            || end > words.len()
            || first >= end
            || !(end - first).is_multiple_of(SEG)
            || pos < first
            || pos >= end
            || !(pos - first).is_multiple_of(SEG)
        {
            return false;
        }
        // Most frames stay in this segment or advance by one. Seek on wrap/jump.
        if time >= f(words[pos + 1]) && pos + SEG < end {
            pos += SEG;
        }
        if time < f(words[pos]) || (time >= f(words[pos + 1]) && pos + SEG < end) {
            let mut lo = 0;
            let mut hi = (end - first) / SEG;
            while lo < hi {
                let mid = (lo + hi) / 2;
                if f(words[first + mid * SEG + 1]) > time {
                    hi = mid;
                } else {
                    lo = mid + 1;
                }
            }
            pos = (first + lo * SEG).min(end - SEG);
        }
        let s = &words[pos..pos + SEG];
        let value = if time < f(s[1]) {
            sample(s, time)
        } else if correction && time < duration {
            let last = f(s[3]);
            let begin = f(words[first + 2]);
            match s[6] {
                2 => last,
                3 => begin,
                _ => lerp(
                    last,
                    begin,
                    ((time - f(s[1])) / (duration - f(s[1]))).max(0.0),
                ),
            }
        } else {
            f(s[3])
        };
        words[h] = value.to_bits();
        words[h + 3] = pos as u32;
    }
    true
}

/// # Safety
/// Called by RearMotion with its private, aligned direct ByteBuffer. The animation
/// thread owns it exclusively for this call. No pointer survives the JNI return.
#[no_mangle]
pub unsafe extern "system" fn Java_com_live2d_sdk_cubism_framework_motion_RearMotion_run(
    env: *mut JNIEnv,
    _: jclass,
    buffer: jobject,
    count: jint,
    time: f32,
    correction: jboolean,
    duration: f32,
) -> jboolean {
    let jni = &**env;
    let bytes = jni.GetDirectBufferCapacity.unwrap()(env, buffer);
    let ptr = jni.GetDirectBufferAddress.unwrap()(env, buffer).cast::<u32>();
    if bytes <= 0 || bytes > i32::MAX as i64 || bytes % 4 != 0 || ptr.is_null() || !ptr.is_aligned()
    {
        return 0;
    }
    let words = std::slice::from_raw_parts_mut(ptr, bytes as usize / 4);
    evaluate(words, count as usize, time, correction != 0, duration) as jboolean
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn steps_seek_wrap_and_boundary() {
        let mut words = vec![0, 4, 25, 4];
        for i in 0..3u32 {
            let a = i as f32;
            words.extend([
                a.to_bits(),
                (a + 1.).to_bits(),
                a.to_bits(),
                (a + 1.).to_bits(),
                0,
                0,
                [2, 3, 0][i as usize],
            ]);
        }
        for (t, v) in [
            (0.9, 0.),
            (1., 2.),
            (2.5, 2.5),
            (3.5, 1.5),
            (4., 3.),
            (0., 0.),
            (2.9, 2.9),
        ] {
            assert!(evaluate(&mut words, 1, t, true, 4.));
            assert_eq!(f32::from_bits(words[0]), v);
        }
        assert!(evaluate(&mut words, 1, 3.5, false, 4.));
        assert_eq!(f32::from_bits(words[0]), 3.);
    }

    #[test]
    fn cubic_and_invalid_cursor() {
        let one = 1f32.to_bits();
        let mut words = [0, 4, 11, 4, 0, one, 0, 0, one, one, 1];
        assert!(evaluate(&mut words, 1, 0.5, false, 1.));
        assert_eq!(f32::from_bits(words[0]), 0.75);
        words[3] = 10;
        assert!(!evaluate(&mut words, 1, 0.5, false, 1.));
        assert!(!evaluate(&mut words, usize::MAX, 0.5, false, 1.));
    }
}
