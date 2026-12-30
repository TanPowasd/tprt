use std::cell::RefCell;
use std::panic::{catch_unwind, AssertUnwindSafe};

use crate::jni_sys::{
    direct_buffer_ptr_and_len, jclass, jdouble, jdoubleArray, jfloat, jfloatArray, jint, jintArray,
    jobject, read_double_array_into, read_float_array_into, write_float_array, write_int_array,
    JNIEnv,
};

pub const OPS_ABI_VERSION: i32 = 1;

#[cfg(tprt_c_ops)]
mod c_ffi {
    extern "C" {
        pub fn tprt_c_ops_capability_flags() -> i32;
        pub fn tprt_c_cone_filter_indices(
            count: i32,
            px: *const f64,
            py: *const f64,
            pz: *const f64,
            tip_x: f64,
            tip_y: f64,
            tip_z: f64,
            dir_x: f64,
            dir_y: f64,
            dir_z: f64,
            min_dist: f64,
            max_dist: f64,
            cos_limit: f64,
            out_indices: *mut i32,
        ) -> i32;
        pub fn tprt_c_cone_best_prioritized(
            count: i32,
            px: *const f64,
            py: *const f64,
            pz: *const f64,
            eye_y: *const f64,
            tip_x: f64,
            tip_y: f64,
            tip_z: f64,
            dir_x: f64,
            dir_y: f64,
            dir_z: f64,
            min_dist: f64,
            max_dist: f64,
            cos_limit: f64,
            angle_weight: f64,
            dist_weight: f64,
        ) -> i32;
        pub fn tprt_c_aim_cone_best(
            count: i32,
            px: *const f64,
            mid_y: *const f64,
            pz: *const f64,
            eye_x: f64,
            eye_y: f64,
            eye_z: f64,
            look_x: f64,
            look_y: f64,
            look_z: f64,
            cos_aim_cone: f64,
            arrow_x: f64,
            arrow_y: f64,
            arrow_z: f64,
            flight_x: f64,
            flight_y: f64,
            flight_z: f64,
            cos_flight_cone: f64,
            max_track_range: f64,
        ) -> i32;
        pub fn tprt_c_batch_softcap_scale(
            count: i32,
            in_vals: *const f32,
            rate: f32,
            floor_val: f32,
            cap_val: f32,
            out_vals: *mut f32,
        );
    }
}

#[derive(Default)]
struct OpsScratch {
    px: Vec<f64>,
    py: Vec<f64>,
    pz: Vec<f64>,
    ey: Vec<f64>,
    indices: Vec<i32>,
    in_f32: Vec<f32>,
    out_f32: Vec<f32>,
}

thread_local! {
    static SCRATCH: RefCell<OpsScratch> = RefCell::new(OpsScratch::default());
}

pub fn capability_flags() -> i32 {
    #[cfg(tprt_c_ops)]
    {
        unsafe { c_ffi::tprt_c_ops_capability_flags() | 8 }
    }
    #[cfg(not(tprt_c_ops))]
    {
        8
    }
}

pub fn cone_filter_indices(
    px: &[f64],
    py: &[f64],
    pz: &[f64],
    tip_x: f64,
    tip_y: f64,
    tip_z: f64,
    dir_x: f64,
    dir_y: f64,
    dir_z: f64,
    min_dist: f64,
    max_dist: f64,
    cos_limit: f64,
    out_indices: &mut Vec<i32>,
) -> usize {
    let n = px.len().min(py.len()).min(pz.len());
    if n == 0 {
        out_indices.clear();
        return 0;
    }
    out_indices.resize(n, 0);

    #[cfg(tprt_c_ops)]
    let matched = unsafe {
        c_ffi::tprt_c_cone_filter_indices(
            n as i32,
            px.as_ptr(),
            py.as_ptr(),
            pz.as_ptr(),
            tip_x,
            tip_y,
            tip_z,
            dir_x,
            dir_y,
            dir_z,
            min_dist,
            max_dist,
            cos_limit,
            out_indices.as_mut_ptr(),
        )
        .max(0) as usize
    };

    #[cfg(not(tprt_c_ops))]
    let matched = {
        let min_sq = min_dist * min_dist;
        let max_sq = max_dist * max_dist;
        let mut m = 0usize;
        for i in 0..n {
            let dx = px[i] - tip_x;
            let dy = py[i] - tip_y;
            let dz = pz[i] - tip_z;
            let len_sq = dx * dx + dy * dy + dz * dz;
            if len_sq < min_sq || len_sq > max_sq {
                continue;
            }
            let len = len_sq.sqrt();
            let dot = dx * dir_x + dy * dir_y + dz * dir_z;
            if dot >= cos_limit * len {
                out_indices[m] = i as i32;
                m += 1;
            }
        }
        m
    };

    out_indices.truncate(matched);
    matched
}

pub fn cone_best_prioritized(
    px: &[f64],
    py: &[f64],
    pz: &[f64],
    ey: &[f64],
    tip_x: f64,
    tip_y: f64,
    tip_z: f64,
    dir_x: f64,
    dir_y: f64,
    dir_z: f64,
    min_dist: f64,
    max_dist: f64,
    cos_limit: f64,
    angle_weight: f64,
    dist_weight: f64,
) -> i32 {
    let n = px.len().min(py.len()).min(pz.len()).min(ey.len());
    if n == 0 {
        return -1;
    }

    #[cfg(tprt_c_ops)]
    unsafe {
        c_ffi::tprt_c_cone_best_prioritized(
            n as i32,
            px.as_ptr(),
            py.as_ptr(),
            pz.as_ptr(),
            ey.as_ptr(),
            tip_x,
            tip_y,
            tip_z,
            dir_x,
            dir_y,
            dir_z,
            min_dist,
            max_dist,
            cos_limit,
            angle_weight,
            dist_weight,
        )
    }

    #[cfg(not(tprt_c_ops))]
    {
        let min_sq = min_dist * min_dist;
        let max_sq = max_dist * max_dist;
        let mut best_idx = -1i32;
        let mut best_score = f64::INFINITY;
        for i in 0..n {
            let dx = px[i] - tip_x;
            let dy = py[i] - tip_y;
            let dz = pz[i] - tip_z;
            let len_sq = dx * dx + dy * dy + dz * dz;
            if len_sq < min_sq || len_sq > max_sq {
                continue;
            }
            let len = len_sq.sqrt();
            let dot_pos = dx * dir_x + dy * dir_y + dz * dir_z;
            if dot_pos < cos_limit * len {
                continue;
            }
            let edy = ey[i] - tip_y;
            let eye_sq = dx * dx + edy * edy + dz * dz;
            let eye_dot_norm = if eye_sq > 1e-12 {
                ((dx * dir_x + edy * dir_y + dz * dir_z) / eye_sq.sqrt()).clamp(-1.0, 1.0)
            } else {
                1.0
            };
            let score = (1.0 - eye_dot_norm) * angle_weight + (len / max_dist) * dist_weight;
            if score < best_score {
                best_score = score;
                best_idx = i as i32;
            }
        }
        best_idx
    }
}

pub fn aim_cone_best(
    px: &[f64],
    mid_y: &[f64],
    pz: &[f64],
    eye_x: f64,
    eye_y: f64,
    eye_z: f64,
    look_x: f64,
    look_y: f64,
    look_z: f64,
    cos_aim_cone: f64,
    arrow_x: f64,
    arrow_y: f64,
    arrow_z: f64,
    flight_x: f64,
    flight_y: f64,
    flight_z: f64,
    cos_flight_cone: f64,
    max_track_range: f64,
) -> i32 {
    let n = px.len().min(mid_y.len()).min(pz.len());
    if n == 0 {
        return -1;
    }

    #[cfg(tprt_c_ops)]
    unsafe {
        c_ffi::tprt_c_aim_cone_best(
            n as i32,
            px.as_ptr(),
            mid_y.as_ptr(),
            pz.as_ptr(),
            eye_x,
            eye_y,
            eye_z,
            look_x,
            look_y,
            look_z,
            cos_aim_cone,
            arrow_x,
            arrow_y,
            arrow_z,
            flight_x,
            flight_y,
            flight_z,
            cos_flight_cone,
            max_track_range,
        )
    }

    #[cfg(not(tprt_c_ops))]
    {
        let mut max_range_sq = max_track_range * max_track_range;
        let rad_to_deg = 180.0 / std::f64::consts::PI;
        let mut best_idx = -1i32;
        let mut best_score = f64::INFINITY;
        // For an angle t in radians, 1 - cos(t) <= t*t/2. The squared angle in
        // degrees is >= 2*(180/pi)^2*(1-cos(t)). Use a conservative 6400 (<6565).
        // The squared projection test is only a prefilter. Widen it slightly for
        // rounding in the two products vs. the original square root and division.
        const DEGREE_BOUND_SQ: f64 = 6400.0;
        const WIDEN: f64 = 1.0 - 16.0 * f64::EPSILON;
        let mut cone_sq = if cos_aim_cone > 0.0 {
            cos_aim_cone.min(1.0).powi(2) * WIDEN
        } else {
            0.0
        };
        for i in 0..n {
            let ax = px[i] - arrow_x;
            let ay = mid_y[i] - arrow_y;
            let az = pz[i] - arrow_z;
            let arr_sq = ax * ax + ay * ay + az * az;
            let ex = px[i] - eye_x;
            let ey = mid_y[i] - eye_y;
            let ez = pz[i] - eye_z;
            let eye_sq = ex * ex + ey * ey + ez * ez;
            let projection = ex * look_x + ey * look_y + ez * look_z;
            // Evaluate both cheap tests together. Only survivors need the original normalizations.
            if (arr_sq > max_range_sq) | (projection.max(0.0).powi(2) < cone_sq * eye_sq) {
                continue;
            }
            if (eye_sq < 1e-8) | (arr_sq < 1e-8) {
                continue;
            }
            let eye_dot = (projection / eye_sq.sqrt()).clamp(-1.0, 1.0);
            if eye_dot < cos_aim_cone {
                continue;
            }
            let arr_len = arr_sq.sqrt();
            let arr_dot = ((ax * flight_x + ay * flight_y + az * flight_z) / arr_len)
                .clamp(-1.0, 1.0);
            if arr_dot < cos_flight_cone {
                continue;
            }
            // Subtract the exact distance penalty before deciding whether acos is needed.
            let budget = best_score - arr_len * 0.25;
            if budget <= 0.0 || (1.0 - eye_dot) * DEGREE_BOUND_SQ > budget * budget {
                continue;
            }
            let score = eye_dot.acos() * rad_to_deg + arr_len * 0.25;
            if score < best_score {
                best_score = score;
                best_idx = i as i32;
                // Any new winner must satisfy both bounds. Exact ties stay with the first index.
                let cutoff = (1.0 - (best_score * best_score) / DEGREE_BOUND_SQ).max(0.0);
                cone_sq = cutoff * cutoff * WIDEN;
                let radius = best_score * 4.0;
                let bound = radius * radius;
                if bound < max_range_sq {
                    max_range_sq = bound;
                }
            }
        }
        best_idx
    }
}

pub fn batch_softcap_scale(in_vals: &[f32], rate: f32, floor_val: f32, cap_val: f32, out_vals: &mut Vec<f32>) {
    let n = in_vals.len();
    out_vals.resize(n, 0.0f32);
    if n == 0 {
        return;
    }

    #[cfg(tprt_c_ops)]
    unsafe {
        c_ffi::tprt_c_batch_softcap_scale(n as i32, in_vals.as_ptr(), rate, floor_val, cap_val, out_vals.as_mut_ptr());
    }

    #[cfg(not(tprt_c_ops))]
    {
        let max_cap = if cap_val > 0.0 { cap_val } else { 1e30f32 };
        for i in 0..n {
            let v = in_vals[i];
            if !(v > 0.0) {
                out_vals[i] = 0.0;
                continue;
            }
            let mut scaled = (v * rate).max(floor_val).min(v);
            if scaled > max_cap {
                scaled = max_cap;
            }
            out_vals[i] = scaled;
        }
    }
}

// ==================== JNI Exports for org.mylove.tprt.perf.ops.NativeOpsBridge ====================

#[no_mangle]
pub extern "system" fn Java_org_mylove_tprt_perf_ops_NativeOpsBridge_nativeGetOpsAbiVersion(
    _env: *mut JNIEnv,
    _cls: jclass,
) -> jint {
    OPS_ABI_VERSION
}

#[no_mangle]
pub extern "system" fn Java_org_mylove_tprt_perf_ops_NativeOpsBridge_nativeGetCapabilityFlags(
    _env: *mut JNIEnv,
    _cls: jclass,
) -> jint {
    catch_unwind(AssertUnwindSafe(capability_flags)).unwrap_or(0)
}

#[no_mangle]
pub unsafe extern "system" fn Java_org_mylove_tprt_perf_ops_NativeOpsBridge_nativeConeFilterIndices(
    env: *mut JNIEnv,
    _cls: jclass,
    count: jint,
    px: jdoubleArray,
    py: jdoubleArray,
    pz: jdoubleArray,
    tip_x: jdouble,
    tip_y: jdouble,
    tip_z: jdouble,
    dir_x: jdouble,
    dir_y: jdouble,
    dir_z: jdouble,
    min_dist: jdouble,
    max_dist: jdouble,
    cos_limit: jdouble,
    out_indices: jintArray,
) -> jint {
    let n = count.max(0) as usize;
    if n == 0 {
        return 0;
    }
    catch_unwind(AssertUnwindSafe(|| {
        SCRATCH.with(|cell| {
            let mut buf = cell.borrow_mut();
            let OpsScratch { px: bpx, py: bpy, pz: bpz, indices, .. } = &mut *buf;
            let actual = read_double_array_into(env, px, n, bpx)
                .min(read_double_array_into(env, py, n, bpy))
                .min(read_double_array_into(env, pz, n, bpz));
            if actual == 0 {
                return 0;
            }
            let matched = cone_filter_indices(
                &bpx[..actual],
                &bpy[..actual],
                &bpz[..actual],
                tip_x,
                tip_y,
                tip_z,
                dir_x,
                dir_y,
                dir_z,
                min_dist,
                max_dist,
                cos_limit,
                indices,
            );
            write_int_array(env, out_indices, &indices[..matched]);
            matched as jint
        })
    }))
    .unwrap_or(0)
}

#[no_mangle]
pub unsafe extern "system" fn Java_org_mylove_tprt_perf_ops_NativeOpsBridge_nativeConeBestPrioritized(
    env: *mut JNIEnv,
    _cls: jclass,
    count: jint,
    px: jdoubleArray,
    py: jdoubleArray,
    pz: jdoubleArray,
    eye_y: jdoubleArray,
    tip_x: jdouble,
    tip_y: jdouble,
    tip_z: jdouble,
    dir_x: jdouble,
    dir_y: jdouble,
    dir_z: jdouble,
    min_dist: jdouble,
    max_dist: jdouble,
    cos_limit: jdouble,
    angle_weight: jdouble,
    dist_weight: jdouble,
) -> jint {
    let n = count.max(0) as usize;
    if n == 0 {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        SCRATCH.with(|cell| {
            let mut buf = cell.borrow_mut();
            let OpsScratch { px: bpx, py: bpy, pz: bpz, ey: bey, .. } = &mut *buf;
            let actual = read_double_array_into(env, px, n, bpx)
                .min(read_double_array_into(env, py, n, bpy))
                .min(read_double_array_into(env, pz, n, bpz))
                .min(read_double_array_into(env, eye_y, n, bey));
            if actual == 0 {
                return -1;
            }
            cone_best_prioritized(
                &bpx[..actual],
                &bpy[..actual],
                &bpz[..actual],
                &bey[..actual],
                tip_x,
                tip_y,
                tip_z,
                dir_x,
                dir_y,
                dir_z,
                min_dist,
                max_dist,
                cos_limit,
                angle_weight,
                dist_weight,
            )
        })
    }))
    .unwrap_or(-1)
}

#[no_mangle]
pub unsafe extern "system" fn Java_org_mylove_tprt_perf_ops_NativeOpsBridge_nativeAimConeBest(
    env: *mut JNIEnv,
    _cls: jclass,
    count: jint,
    px: jdoubleArray,
    mid_y: jdoubleArray,
    pz: jdoubleArray,
    eye_x: jdouble,
    eye_y: jdouble,
    eye_z: jdouble,
    look_x: jdouble,
    look_y: jdouble,
    look_z: jdouble,
    cos_aim_cone: jdouble,
    arrow_x: jdouble,
    arrow_y: jdouble,
    arrow_z: jdouble,
    flight_x: jdouble,
    flight_y: jdouble,
    flight_z: jdouble,
    cos_flight_cone: jdouble,
    max_track_range: jdouble,
) -> jint {
    let n = count.max(0) as usize;
    if n == 0 {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        SCRATCH.with(|cell| {
            let mut buf = cell.borrow_mut();
            let OpsScratch { px: bpx, py: bmy, pz: bpz, .. } = &mut *buf;
            let actual = read_double_array_into(env, px, n, bpx)
                .min(read_double_array_into(env, mid_y, n, bmy))
                .min(read_double_array_into(env, pz, n, bpz));
            if actual == 0 {
                return -1;
            }
            aim_cone_best(
                &bpx[..actual],
                &bmy[..actual],
                &bpz[..actual],
                eye_x,
                eye_y,
                eye_z,
                look_x,
                look_y,
                look_z,
                cos_aim_cone,
                arrow_x,
                arrow_y,
                arrow_z,
                flight_x,
                flight_y,
                flight_z,
                cos_flight_cone,
                max_track_range,
            )
        })
    }))
    .unwrap_or(-1)
}

#[no_mangle]
pub unsafe extern "system" fn Java_org_mylove_tprt_perf_ops_NativeOpsBridge_nativeBatchSoftcapScale(
    env: *mut JNIEnv,
    _cls: jclass,
    count: jint,
    in_vals: jfloatArray,
    rate: jfloat,
    floor_val: jfloat,
    cap_val: jfloat,
    out_vals: jfloatArray,
) {
    let n = count.max(0) as usize;
    if n == 0 {
        return;
    }
    let _ = catch_unwind(AssertUnwindSafe(|| {
        SCRATCH.with(|cell| {
            let mut buf = cell.borrow_mut();
            let OpsScratch { in_f32, out_f32, .. } = &mut *buf;
            let actual = read_float_array_into(env, in_vals, n, in_f32);
            if actual == 0 {
                return;
            }
            batch_softcap_scale(&in_f32[..actual], rate, floor_val, cap_val, out_f32);
            write_float_array(env, out_vals, &out_f32[..actual]);
        });
    }));
}

unsafe fn slice_direct_soas<'a>(
    env: *mut JNIEnv,
    direct_buf: jobject,
    stride: usize,
    count: usize,
) -> Option<(&'a [f64], &'a [f64], &'a [f64], &'a [f64], &'a mut [i32])> {
    if count == 0 || stride < count {
        return None;
    }
    let required_bytes = stride.checked_mul(36)?;
    let (base, cap_bytes) = direct_buffer_ptr_and_len(env, direct_buf)?;
    if cap_bytes < required_bytes || (base as usize) % 8 != 0 {
        return None;
    }
    let f64_base = base as *const f64;
    let px = std::slice::from_raw_parts(f64_base, count);
    let py = std::slice::from_raw_parts(f64_base.add(stride), count);
    let pz = std::slice::from_raw_parts(f64_base.add(stride * 2), count);
    let ey = std::slice::from_raw_parts(f64_base.add(stride * 3), count);
    let out = std::slice::from_raw_parts_mut(base.add(stride * 32) as *mut i32, count);
    Some((px, py, pz, ey, out))
}

#[no_mangle]
pub unsafe extern "system" fn Java_org_mylove_tprt_perf_ops_NativeOpsBridge_nativeConeFilterDirect(
    env: *mut JNIEnv,
    _cls: jclass,
    direct_buf: jobject,
    stride_doubles: jint,
    count: jint,
    tip_x: jdouble,
    tip_y: jdouble,
    tip_z: jdouble,
    dir_x: jdouble,
    dir_y: jdouble,
    dir_z: jdouble,
    min_dist: jdouble,
    max_dist: jdouble,
    cos_limit: jdouble,
) -> jint {
    let n = count.max(0) as usize;
    let stride = stride_doubles.max(0) as usize;
    if n == 0 {
        return 0;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let Some((px, py, pz, _ey, out)) = slice_direct_soas(env, direct_buf, stride, n) else {
            return 0;
        };
        #[cfg(tprt_c_ops)]
        {
            c_ffi::tprt_c_cone_filter_indices(
                n as i32,
                px.as_ptr(),
                py.as_ptr(),
                pz.as_ptr(),
                tip_x,
                tip_y,
                tip_z,
                dir_x,
                dir_y,
                dir_z,
                min_dist,
                max_dist,
                cos_limit,
                out.as_mut_ptr(),
            )
            .max(0)
        }
        #[cfg(not(tprt_c_ops))]
        {
            let min_sq = min_dist * min_dist;
            let max_sq = max_dist * max_dist;
            let mut m = 0usize;
            for i in 0..n {
                let dx = px[i] - tip_x;
                let dy = py[i] - tip_y;
                let dz = pz[i] - tip_z;
                let len_sq = dx * dx + dy * dy + dz * dz;
                if len_sq < min_sq || len_sq > max_sq {
                    continue;
                }
                let len = len_sq.sqrt();
                let dot = dx * dir_x + dy * dir_y + dz * dir_z;
                if dot >= cos_limit * len {
                    out[m] = i as i32;
                    m += 1;
                }
            }
            m as jint
        }
    }))
    .unwrap_or(0)
}

#[no_mangle]
pub unsafe extern "system" fn Java_org_mylove_tprt_perf_ops_NativeOpsBridge_nativeConeBestPrioritizedDirect(
    env: *mut JNIEnv,
    _cls: jclass,
    direct_buf: jobject,
    stride_doubles: jint,
    count: jint,
    tip_x: jdouble,
    tip_y: jdouble,
    tip_z: jdouble,
    dir_x: jdouble,
    dir_y: jdouble,
    dir_z: jdouble,
    min_dist: jdouble,
    max_dist: jdouble,
    cos_limit: jdouble,
    angle_weight: jdouble,
    dist_weight: jdouble,
) -> jint {
    let n = count.max(0) as usize;
    let stride = stride_doubles.max(0) as usize;
    if n == 0 {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let Some((px, py, pz, ey, _out)) = slice_direct_soas(env, direct_buf, stride, n) else {
            return -1;
        };
        cone_best_prioritized(
            px, py, pz, ey, tip_x, tip_y, tip_z, dir_x, dir_y, dir_z,
            min_dist, max_dist, cos_limit, angle_weight, dist_weight,
        )
    }))
    .unwrap_or(-1)
}

#[no_mangle]
pub unsafe extern "system" fn Java_org_mylove_tprt_perf_ops_NativeOpsBridge_nativeAimConeBestDirect(
    env: *mut JNIEnv,
    _cls: jclass,
    direct_buf: jobject,
    stride_doubles: jint,
    count: jint,
    eye_x: jdouble,
    eye_y: jdouble,
    eye_z: jdouble,
    look_x: jdouble,
    look_y: jdouble,
    look_z: jdouble,
    cos_aim_cone: jdouble,
    arrow_x: jdouble,
    arrow_y: jdouble,
    arrow_z: jdouble,
    flight_x: jdouble,
    flight_y: jdouble,
    flight_z: jdouble,
    cos_flight_cone: jdouble,
    max_track_range: jdouble,
) -> jint {
    let n = count.max(0) as usize;
    let stride = stride_doubles.max(0) as usize;
    if n == 0 {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let Some((px, my, pz, _ey, _out)) = slice_direct_soas(env, direct_buf, stride, n) else {
            return -1;
        };
        aim_cone_best(
            px, my, pz,
            eye_x, eye_y, eye_z, look_x, look_y, look_z, cos_aim_cone,
            arrow_x, arrow_y, arrow_z, flight_x, flight_y, flight_z, cos_flight_cone,
            max_track_range,
        )
    }))
    .unwrap_or(-1)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_cone_filter_and_prioritized() {
        // origin (0,0,0), looking along +Z (0,0,1), cone angle = atan2(2, 10)
        let cos_limit = 10.0f64 / (10.0f64 * 10.0f64 + 2.0f64 * 2.0f64).sqrt();
        let px = [0.0, 0.2, 5.0, 0.0, 0.0, 0.1];
        let py = [0.0, 0.0, 0.0, 0.0, 0.0, 0.0];
        let pz = [5.0, 6.0, 6.0, 0.1, 25.0, 4.0];
        let ey = [0.0, 0.0, 0.0, 0.0, 0.0, 0.0];

        let mut out = Vec::new();
        let matched = cone_filter_indices(
            &px, &py, &pz,
            0.0, 0.0, 0.0,
            0.0, 0.0, 1.0,
            0.5, 10.0, cos_limit,
            &mut out,
        );
        // idx 0 (0,0,5), idx 1 (0.2,0,6), idx 5 (0.1,0,4) are inside cone; idx 2 outside cone, idx 3 too close, idx 4 too far
        assert_eq!(matched, 3);
        assert_eq!(out, vec![0, 1, 5]);

        let best_weighted = cone_best_prioritized(
            &px, &py, &pz, &ey,
            0.0, 0.0, 0.0,
            0.0, 0.0, 1.0,
            0.5, 10.0, cos_limit,
            0.7, 0.3,
        );
        // idx 5 (score ~0.1202) beats idx 0 (score 0.1500) under (0.7 angle, 0.3 distance) weights
        assert_eq!(best_weighted, 5);

        let best_angle_only = cone_best_prioritized(
            &px, &py, &pz, &ey,
            0.0, 0.0, 0.0,
            0.0, 0.0, 1.0,
            0.5, 10.0, cos_limit,
            1.0, 0.0,
        );
        // Pure angle weight picks idx 0 (dead-center)
        assert_eq!(best_angle_only, 0);
    }

    #[test]
    fn test_aim_cone_and_softcap_simd() {
        let px = [0.0, 0.5, 4.0, 0.1, 0.2, 0.0];
        let my = [1.0, 1.0, 1.0, 1.0, 1.0, 1.0];
        let pz = [8.0, 8.0, 8.0, 4.0, 5.0, -5.0];
        let cos_30 = 30.0f64.to_radians().cos();
        let cos_45 = 45.0f64.to_radians().cos();

        let best = aim_cone_best(
            &px, &my, &pz,
            0.0, 1.0, 0.0,
            0.0, 0.0, 1.0, cos_30,
            0.0, 1.0, 0.5,
            0.0, 0.0, 1.0, cos_45,
            24.0,
        );
        // idx 3 is at x=0.1, z=4 -> ~1.43 deg + 3.5*0.25=0.875 ~ 2.30 vs idx 0 at 0 deg + 7.5*0.25=1.875 -> idx 0 wins!
        assert_eq!(best, 0);

        let inputs = [0.0f32, 1.0, 10.0, 25.0, 50.0, 100.0, 200.0, 500.0, 1000.0, -5.0];
        let mut out = Vec::new();
        batch_softcap_scale(&inputs, 0.2, 1.0, 60.0, &mut out);
        assert_eq!(out, vec![0.0, 1.0, 2.0, 5.0, 10.0, 20.0, 40.0, 60.0, 60.0, 0.0]);
    }
}
