#include <math.h>
#include <stddef.h>
#include <stdint.h>

#if (defined(__x86_64__) || defined(_M_X64)) && (defined(__GNUC__) || defined(__clang__))
#include <immintrin.h>
#define TPRT_HAS_X86_SIMD_DISPATCH 1
#else
#define TPRT_HAS_X86_SIMD_DISPATCH 0
#endif

#ifndef M_PI
#define M_PI 3.14159265358979323846
#endif

static inline double clamp_unit(double v) {
    if (v > 1.0) return 1.0;
    if (v < -1.0) return -1.0;
    return v;
}

int32_t tprt_c_ops_capability_flags(void) {
    /* bit 0: C static kernels linked; bit 1: AVX2; bit 2: FMA */
    static volatile int32_t cached_flags = -1;
    int32_t current = cached_flags;
    if (current >= 0) {
        return current;
    }
    int32_t flags = 1;
#if TPRT_HAS_X86_SIMD_DISPATCH
    __builtin_cpu_init();
    if (__builtin_cpu_supports("avx2")) {
        flags |= 2;
    }
    if (__builtin_cpu_supports("fma")) {
        flags |= 4;
    }
#endif
    cached_flags = flags;
    return flags;
}

/* ==================== Scalar Baselines ==================== */

static int32_t cone_filter_indices_scalar(
        int32_t count,
        const double* px, const double* py, const double* pz,
        double tip_x, double tip_y, double tip_z,
        double dir_x, double dir_y, double dir_z,
        double min_dist, double max_dist, double cos_limit,
        int32_t* out_indices
) {
    double min_sq = min_dist * min_dist;
    double max_sq = max_dist * max_dist;
    int32_t matched = 0;
    for (int32_t i = 0; i < count; ++i) {
        double dx = px[i] - tip_x;
        double dy = py[i] - tip_y;
        double dz = pz[i] - tip_z;
        double len_sq = dx * dx + dy * dy + dz * dz;
        if (len_sq < min_sq || len_sq > max_sq) {
            continue;
        }
        double len = sqrt(len_sq);
        double dot = dx * dir_x + dy * dir_y + dz * dir_z;
        if (dot >= cos_limit * len) {
            out_indices[matched++] = i;
        }
    }
    return matched;
}

static int32_t cone_best_prioritized_scalar(
        int32_t count,
        const double* px, const double* py, const double* pz, const double* eye_y,
        double tip_x, double tip_y, double tip_z,
        double dir_x, double dir_y, double dir_z,
        double min_dist, double max_dist, double cos_limit,
        double angle_weight, double dist_weight
) {
    double min_sq = min_dist * min_dist;
    double max_sq = max_dist * max_dist;
    int32_t best_idx = -1;
    double best_score = INFINITY;

    for (int32_t i = 0; i < count; ++i) {
        double dx = px[i] - tip_x;
        double dy = py[i] - tip_y;
        double dz = pz[i] - tip_z;
        double len_sq = dx * dx + dy * dy + dz * dz;
        if (len_sq < min_sq || len_sq > max_sq) {
            continue;
        }
        double len = sqrt(len_sq);
        double dot_pos = dx * dir_x + dy * dir_y + dz * dir_z;
        if (dot_pos < cos_limit * len) {
            continue;
        }

        double edy = eye_y[i] - tip_y;
        double eye_sq = dx * dx + edy * edy + dz * dz;
        double eye_dot_norm = (eye_sq > 1e-12)
                ? clamp_unit((dx * dir_x + edy * dir_y + dz * dir_z) / sqrt(eye_sq))
                : 1.0;

        double total_score = (1.0 - eye_dot_norm) * angle_weight + (len / max_dist) * dist_weight;
        if (total_score < best_score) {
            best_score = total_score;
            best_idx = i;
        }
    }
    return best_idx;
}

static int32_t aim_cone_best_scalar(
        int32_t count,
        const double* px, const double* mid_y, const double* pz,
        double eye_x, double eye_y, double eye_z,
        double look_x, double look_y, double look_z,
        double cos_aim_cone,
        double arrow_x, double arrow_y, double arrow_z,
        double flight_x, double flight_y, double flight_z,
        double cos_flight_cone,
        double max_track_range
) {
    double max_range_sq = max_track_range * max_track_range;
    const double rad_to_deg = 180.0 / M_PI;
    int32_t best_idx = -1;
    double best_score = INFINITY;

    for (int32_t i = 0; i < count; ++i) {
        double ex = px[i] - eye_x;
        double ey = mid_y[i] - eye_y;
        double ez = pz[i] - eye_z;
        double eye_len_sq = ex * ex + ey * ey + ez * ez;
        if (eye_len_sq < 1e-8) {
            continue;
        }
        double eye_len = sqrt(eye_len_sq);
        double eye_dot = clamp_unit((ex * look_x + ey * look_y + ez * look_z) / eye_len);
        if (eye_dot < cos_aim_cone) {
            continue;
        }

        double ax = px[i] - arrow_x;
        double ay = mid_y[i] - arrow_y;
        double az = pz[i] - arrow_z;
        double arrow_len_sq = ax * ax + ay * ay + az * az;
        if (arrow_len_sq < 1e-8 || arrow_len_sq > max_range_sq) {
            continue;
        }
        double arrow_len = sqrt(arrow_len_sq);
        double arrow_dot = clamp_unit((ax * flight_x + ay * flight_y + az * flight_z) / arrow_len);
        if (arrow_dot < cos_flight_cone) {
            continue;
        }

        double aim_angle_deg = acos(eye_dot) * rad_to_deg;
        double score = aim_angle_deg + arrow_len * 0.25;
        if (score < best_score) {
            best_score = score;
            best_idx = i;
        }
    }
    return best_idx;
}

static void batch_softcap_scale_scalar(
        int32_t count,
        const float* in_vals,
        float rate,
        float floor_val,
        float cap_val,
        float* out_vals
) {
    float max_cap = (cap_val > 0.0f) ? cap_val : 1e30f;
    for (int32_t i = 0; i < count; ++i) {
        float v = in_vals[i];
        if (!(v > 0.0f)) {
            out_vals[i] = 0.0f;
            continue;
        }
        float scaled = v * rate;
        if (scaled < floor_val) scaled = floor_val;
        if (scaled > v) scaled = v;
        if (scaled > max_cap) scaled = max_cap;
        out_vals[i] = scaled;
    }
}

/* ==================== x86_64 AVX2 + FMA Kernels ==================== */

#if TPRT_HAS_X86_SIMD_DISPATCH

__attribute__((target("avx2,fma")))
static int32_t cone_filter_indices_avx2(
        int32_t count,
        const double* px, const double* py, const double* pz,
        double tip_x, double tip_y, double tip_z,
        double dir_x, double dir_y, double dir_z,
        double min_dist, double max_dist, double cos_limit,
        int32_t* out_indices
) {
    __m256d v_tip_x = _mm256_set1_pd(tip_x);
    __m256d v_tip_y = _mm256_set1_pd(tip_y);
    __m256d v_tip_z = _mm256_set1_pd(tip_z);
    __m256d v_dir_x = _mm256_set1_pd(dir_x);
    __m256d v_dir_y = _mm256_set1_pd(dir_y);
    __m256d v_dir_z = _mm256_set1_pd(dir_z);
    __m256d v_min_sq = _mm256_set1_pd(min_dist * min_dist);
    __m256d v_max_sq = _mm256_set1_pd(max_dist * max_dist);
    __m256d v_cos = _mm256_set1_pd(cos_limit);

    int32_t matched = 0;
    int32_t i = 0;
    for (; i + 4 <= count; i += 4) {
        __m256d dx = _mm256_sub_pd(_mm256_loadu_pd(px + i), v_tip_x);
        __m256d dy = _mm256_sub_pd(_mm256_loadu_pd(py + i), v_tip_y);
        __m256d dz = _mm256_sub_pd(_mm256_loadu_pd(pz + i), v_tip_z);

        __m256d len_sq = _mm256_fmadd_pd(dx, dx, _mm256_fmadd_pd(dy, dy, _mm256_mul_pd(dz, dz)));
        __m256d in_range = _mm256_and_pd(
                _mm256_cmp_pd(len_sq, v_min_sq, _CMP_GE_OQ),
                _mm256_cmp_pd(len_sq, v_max_sq, _CMP_LE_OQ)
        );
        if (_mm256_movemask_pd(in_range) == 0) {
            continue;
        }

        __m256d len = _mm256_sqrt_pd(len_sq);
        __m256d dot = _mm256_fmadd_pd(dx, v_dir_x, _mm256_fmadd_pd(dy, v_dir_y, _mm256_mul_pd(dz, v_dir_z)));
        __m256d rhs = _mm256_mul_pd(v_cos, len);
        __m256d in_cone = _mm256_and_pd(in_range, _mm256_cmp_pd(dot, rhs, _CMP_GE_OQ));
        int mask = _mm256_movemask_pd(in_cone);
        while (mask != 0) {
            int bit = __builtin_ctz(mask);
            out_indices[matched++] = i + bit;
            mask &= mask - 1;
        }
    }

    double min_sq = min_dist * min_dist;
    double max_sq = max_dist * max_dist;
    for (; i < count; ++i) {
        double dx = px[i] - tip_x;
        double dy = py[i] - tip_y;
        double dz = pz[i] - tip_z;
        double len_sq = dx * dx + dy * dy + dz * dz;
        if (len_sq < min_sq || len_sq > max_sq) {
            continue;
        }
        double len = sqrt(len_sq);
        double dot = dx * dir_x + dy * dir_y + dz * dir_z;
        if (dot >= cos_limit * len) {
            out_indices[matched++] = i;
        }
    }
    return matched;
}

/* Match the original scalar evaluation tree. An FMA or a different sum order can change a tie. */
__attribute__((target("avx2,no-fma")))
static int32_t cone_best_prioritized_avx2(
        int32_t count,
        const double* px, const double* py, const double* pz, const double* eye_y,
        double tip_x, double tip_y, double tip_z,
        double dir_x, double dir_y, double dir_z,
        double min_dist, double max_dist, double cos_limit,
        double angle_weight, double dist_weight
) {
    const __m256d one = _mm256_set1_pd(1.0);
    const __m256d min_sq = _mm256_set1_pd(min_dist * min_dist);
    const __m256d max_sq = _mm256_set1_pd(max_dist * max_dist);
    const __m256d vx = _mm256_set1_pd(dir_x);
    const __m256d vy = _mm256_set1_pd(dir_y);
    const __m256d vz = _mm256_set1_pd(dir_z);
    int32_t best_idx = -1;
    double best_score = INFINITY;

    for (int32_t next = 0; next < count;) {
        /* For a partial last group, load the last four valid elements and mask earlier lanes. */
        const int32_t i = next <= count - 4 ? next : count - 4;
        const int fresh = 15 << (next - i);
        next = i + 4;
        const __m256d dx = _mm256_sub_pd(_mm256_loadu_pd(px + i), _mm256_set1_pd(tip_x));
        const __m256d dy = _mm256_sub_pd(_mm256_loadu_pd(py + i), _mm256_set1_pd(tip_y));
        const __m256d dz = _mm256_sub_pd(_mm256_loadu_pd(pz + i), _mm256_set1_pd(tip_z));
        const __m256d xx = _mm256_mul_pd(dx, dx);
        const __m256d zz = _mm256_mul_pd(dz, dz);
        const __m256d len_sq = _mm256_add_pd(_mm256_add_pd(xx, _mm256_mul_pd(dy, dy)), zz);
        /* Ordered rejection, as in the scalar '< min || > max' and '< cos * len' checks. */
        __m256d valid = _mm256_and_pd(_mm256_cmp_pd(len_sq, min_sq, _CMP_NLT_UQ),
                                      _mm256_cmp_pd(len_sq, max_sq, _CMP_NGT_UQ));
        if (!(_mm256_movemask_pd(valid) & fresh)) continue;

        const __m256d xdot = _mm256_mul_pd(dx, vx);
        const __m256d zdot = _mm256_mul_pd(dz, vz);
        const __m256d dot = _mm256_add_pd(_mm256_add_pd(xdot, _mm256_mul_pd(dy, vy)), zdot);
        const __m256d len = _mm256_sqrt_pd(len_sq);
        const __m256d limit = _mm256_mul_pd(_mm256_set1_pd(cos_limit), len);
        valid = _mm256_and_pd(valid, _mm256_cmp_pd(dot, limit, _CMP_NLT_UQ));
        if (!(_mm256_movemask_pd(valid) & fresh)) continue;

        const __m256d edy = _mm256_sub_pd(_mm256_loadu_pd(eye_y + i), _mm256_set1_pd(tip_y));
        const __m256d eye_sq = _mm256_add_pd(_mm256_add_pd(xx, _mm256_mul_pd(edy, edy)), zz);
        const __m256d large = _mm256_cmp_pd(eye_sq, _mm256_set1_pd(1e-12), _CMP_GT_OQ);
        const __m256d denom = _mm256_sqrt_pd(_mm256_blendv_pd(one, eye_sq, large));
        const __m256d eye_dot = _mm256_add_pd(_mm256_add_pd(xdot, _mm256_mul_pd(edy, vy)), zdot);
        __m256d norm = _mm256_div_pd(eye_dot, denom);
        norm = _mm256_max_pd(_mm256_set1_pd(-1.0), _mm256_min_pd(one, norm));
        norm = _mm256_blendv_pd(one, norm, large);

        const __m256d angle = _mm256_mul_pd(_mm256_sub_pd(one, norm), _mm256_set1_pd(angle_weight));
        const __m256d distance = _mm256_div_pd(len, _mm256_set1_pd(max_dist));
        const __m256d scores = _mm256_add_pd(angle, _mm256_mul_pd(distance, _mm256_set1_pd(dist_weight)));
        const __m256d better = _mm256_cmp_pd(scores, _mm256_set1_pd(best_score), _CMP_LT_OQ);
        int mask = _mm256_movemask_pd(_mm256_and_pd(valid, better)) & fresh;
        if (mask) {
            double lanes[4];
            _mm256_storeu_pd(lanes, scores);
            /* Scan winning lanes in input order, preserving strict first-wins ties. */
            do {
                const int bit = __builtin_ctz((unsigned)mask);
                if (lanes[bit] < best_score) {
                    best_score = lanes[bit];
                    best_idx = i + bit;
                }
                mask &= mask - 1;
            } while (mask);
        }
    }
    return best_idx;
}

__attribute__((target("avx2,fma"), always_inline))
static inline int32_t aim_cone_best_groups(
        int tighten_range, int32_t count,
        const double* px, const double* mid_y, const double* pz,
        double eye_x, double eye_y, double eye_z,
        double look_x, double look_y, double look_z,
        double cos_aim_cone,
        double arrow_x, double arrow_y, double arrow_z,
        double flight_x, double flight_y, double flight_z,
        double cos_flight_cone,
        double max_track_range
) {
    __m256d v_eye_x = _mm256_set1_pd(eye_x);
    __m256d v_eye_y = _mm256_set1_pd(eye_y);
    __m256d v_eye_z = _mm256_set1_pd(eye_z);
    __m256d v_look_x = _mm256_set1_pd(look_x);
    __m256d v_look_y = _mm256_set1_pd(look_y);
    __m256d v_look_z = _mm256_set1_pd(look_z);
    __m256d v_cos_aim = _mm256_set1_pd(cos_aim_cone);

    __m256d v_arr_x = _mm256_set1_pd(arrow_x);
    __m256d v_arr_y = _mm256_set1_pd(arrow_y);
    __m256d v_arr_z = _mm256_set1_pd(arrow_z);
    __m256d v_flt_x = _mm256_set1_pd(flight_x);
    __m256d v_flt_y = _mm256_set1_pd(flight_y);
    __m256d v_flt_z = _mm256_set1_pd(flight_z);
    __m256d v_cos_flt = _mm256_set1_pd(cos_flight_cone);

    __m256d v_eps_sq = _mm256_set1_pd(1e-8);
    __m256d v_max_range_sq = _mm256_set1_pd(max_track_range * max_track_range);
    const double rad_to_deg = 180.0 / M_PI;

    int32_t best_idx = -1;
    double best_score = INFINITY;
    int32_t i = 0;

    for (; i + 4 <= count; i += 4) {
        __m256d vx = _mm256_loadu_pd(px + i);
        __m256d vy = _mm256_loadu_pd(mid_y + i);
        __m256d vz = _mm256_loadu_pd(pz + i);

        __m256d ax = _mm256_sub_pd(vx, v_arr_x);
        __m256d ay = _mm256_sub_pd(vy, v_arr_y);
        __m256d az = _mm256_sub_pd(vz, v_arr_z);
        __m256d arr_sq = _mm256_fmadd_pd(ax, ax, _mm256_fmadd_pd(ay, ay, _mm256_mul_pd(az, az)));

        __m256d ex = _mm256_sub_pd(vx, v_eye_x);
        __m256d ey = _mm256_sub_pd(vy, v_eye_y);
        __m256d ez = _mm256_sub_pd(vz, v_eye_z);
        __m256d eye_sq = _mm256_fmadd_pd(ex, ex, _mm256_fmadd_pd(ey, ey, _mm256_mul_pd(ez, ez)));

        __m256d dist_ok = _mm256_and_pd(
                _mm256_and_pd(_mm256_cmp_pd(arr_sq, v_eps_sq, _CMP_GE_OQ),
                              _mm256_cmp_pd(arr_sq, v_max_range_sq, _CMP_LE_OQ)),
                _mm256_cmp_pd(eye_sq, v_eps_sq, _CMP_GE_OQ)
        );
        if (_mm256_movemask_pd(dist_ok) == 0) {
            continue;
        }

        __m256d eye_len = _mm256_sqrt_pd(eye_sq);
        __m256d arr_len = _mm256_sqrt_pd(arr_sq);
        __m256d eye_dot = _mm256_fmadd_pd(ex, v_look_x, _mm256_fmadd_pd(ey, v_look_y, _mm256_mul_pd(ez, v_look_z)));
        __m256d arr_dot = _mm256_fmadd_pd(ax, v_flt_x, _mm256_fmadd_pd(ay, v_flt_y, _mm256_mul_pd(az, v_flt_z)));

        __m256d cones_ok = _mm256_and_pd(
                dist_ok,
                _mm256_and_pd(
                        _mm256_cmp_pd(eye_dot, _mm256_mul_pd(v_cos_aim, eye_len), _CMP_GE_OQ),
                        _mm256_cmp_pd(arr_dot, _mm256_mul_pd(v_cos_flt, arr_len), _CMP_GE_OQ)
                )
        );
        int mask = _mm256_movemask_pd(cones_ok);
        if (mask == 0) {
            continue;
        }

        double eye_dot_arr[4], eye_len_arr[4], arr_len_arr[4];
        _mm256_storeu_pd(eye_dot_arr, eye_dot);
        _mm256_storeu_pd(eye_len_arr, eye_len);
        _mm256_storeu_pd(arr_len_arr, arr_len);
        while (mask != 0) {
            int bit = __builtin_ctz(mask);
            double norm_dot = clamp_unit(eye_dot_arr[bit] / eye_len_arr[bit]);
            double score = acos(norm_dot) * rad_to_deg + arr_len_arr[bit] * 0.25;
            if (score < best_score) {
                best_score = score;
                best_idx = i + bit;
                if (tighten_range) {
                    /* acos is nonnegative, so a strict win requires arrow_len < 4 * best_score.
                       Keep equality eligible, including rounding on the squared boundary. */
                    const double radius = best_score * 4.0;
                    v_max_range_sq = _mm256_min_pd(v_max_range_sq, _mm256_set1_pd(radius * radius));
                }
            }
            mask &= mask - 1;
        }
    }

    if (i < count) {
        int32_t tail_idx = aim_cone_best_scalar(
                count - i,
                px + i, mid_y + i, pz + i,
                eye_x, eye_y, eye_z,
                look_x, look_y, look_z, cos_aim_cone,
                arrow_x, arrow_y, arrow_z,
                flight_x, flight_y, flight_z, cos_flight_cone,
                max_track_range
        );
        if (tail_idx >= 0) {
            int32_t abs_idx = i + tail_idx;
            double ex = px[abs_idx] - eye_x;
            double ey = mid_y[abs_idx] - eye_y;
            double ez = pz[abs_idx] - eye_z;
            double eye_dot = clamp_unit((ex * look_x + ey * look_y + ez * look_z) / sqrt(ex * ex + ey * ey + ez * ez));
            double ax = px[abs_idx] - arrow_x;
            double ay = mid_y[abs_idx] - arrow_y;
            double az = pz[abs_idx] - arrow_z;
            double arr_len = sqrt(ax * ax + ay * ay + az * az);
            double tail_score = acos(eye_dot) * rad_to_deg + arr_len * 0.25;
            if (tail_score < best_score) {
                best_idx = abs_idx;
            }
        }
    }
    return best_idx;
}

/* Two specializations keep the small-batch loop free of dynamic range checks. */
__attribute__((target("avx2,fma")))
static int32_t aim_cone_best_avx2(
        int32_t count,
        const double* px, const double* mid_y, const double* pz,
        double eye_x, double eye_y, double eye_z,
        double look_x, double look_y, double look_z,
        double cos_aim_cone,
        double arrow_x, double arrow_y, double arrow_z,
        double flight_x, double flight_y, double flight_z,
        double cos_flight_cone,
        double max_track_range
) {
    if (count < 128) {
        return aim_cone_best_groups(0, count, px, mid_y, pz, eye_x, eye_y, eye_z,
                look_x, look_y, look_z, cos_aim_cone, arrow_x, arrow_y, arrow_z,
                flight_x, flight_y, flight_z, cos_flight_cone, max_track_range);
    }
    return aim_cone_best_groups(1, count, px, mid_y, pz, eye_x, eye_y, eye_z,
            look_x, look_y, look_z, cos_aim_cone, arrow_x, arrow_y, arrow_z,
            flight_x, flight_y, flight_z, cos_flight_cone, max_track_range);
}

__attribute__((target("avx2,fma")))
static void batch_softcap_scale_avx2(
        int32_t count,
        const float* in_vals,
        float rate,
        float floor_val,
        float cap_val,
        float* out_vals
) {
    float max_cap = (cap_val > 0.0f) ? cap_val : 1e30f;
    __m256 v_zero = _mm256_setzero_ps();
    __m256 v_rate = _mm256_set1_ps(rate);
    __m256 v_floor = _mm256_set1_ps(floor_val);
    __m256 v_cap = _mm256_set1_ps(max_cap);

    int32_t i = 0;
    for (; i + 8 <= count; i += 8) {
        __m256 v = _mm256_loadu_ps(in_vals + i);
        __m256 positive = _mm256_cmp_ps(v, v_zero, _CMP_GT_OQ);
        __m256 scaled = _mm256_mul_ps(v, v_rate);
        scaled = _mm256_max_ps(scaled, v_floor);
        scaled = _mm256_min_ps(scaled, v);
        scaled = _mm256_min_ps(scaled, v_cap);
        scaled = _mm256_and_ps(scaled, positive);
        _mm256_storeu_ps(out_vals + i, scaled);
    }
    if (i < count) {
        batch_softcap_scale_scalar(count - i, in_vals + i, rate, floor_val, cap_val, out_vals + i);
    }
}

#endif /* TPRT_HAS_X86_SIMD_DISPATCH */

/* ==================== Public C ABI Dispatchers ==================== */

int32_t tprt_c_cone_filter_indices(
        int32_t count,
        const double* px, const double* py, const double* pz,
        double tip_x, double tip_y, double tip_z,
        double dir_x, double dir_y, double dir_z,
        double min_dist, double max_dist, double cos_limit,
        int32_t* out_indices
) {
    if (count <= 0 || !px || !py || !pz || !out_indices) {
        return 0;
    }
#if TPRT_HAS_X86_SIMD_DISPATCH
    if ((tprt_c_ops_capability_flags() & 6) == 6 && count >= 4) {
        return cone_filter_indices_avx2(
                count, px, py, pz, tip_x, tip_y, tip_z, dir_x, dir_y, dir_z,
                min_dist, max_dist, cos_limit, out_indices
        );
    }
#endif
    return cone_filter_indices_scalar(
            count, px, py, pz, tip_x, tip_y, tip_z, dir_x, dir_y, dir_z,
            min_dist, max_dist, cos_limit, out_indices
    );
}

int32_t tprt_c_cone_best_prioritized(
        int32_t count,
        const double* px, const double* py, const double* pz, const double* eye_y,
        double tip_x, double tip_y, double tip_z,
        double dir_x, double dir_y, double dir_z,
        double min_dist, double max_dist, double cos_limit,
        double angle_weight, double dist_weight
) {
    if (count <= 0 || !px || !py || !pz || !eye_y) {
        return -1;
    }
#if TPRT_HAS_X86_SIMD_DISPATCH
    if (count >= 16 && (tprt_c_ops_capability_flags() & 2) != 0) {
        return cone_best_prioritized_avx2(
                count, px, py, pz, eye_y, tip_x, tip_y, tip_z, dir_x, dir_y, dir_z,
                min_dist, max_dist, cos_limit, angle_weight, dist_weight
        );
    }
#endif
    return cone_best_prioritized_scalar(
            count, px, py, pz, eye_y, tip_x, tip_y, tip_z, dir_x, dir_y, dir_z,
            min_dist, max_dist, cos_limit, angle_weight, dist_weight
    );
}

int32_t tprt_c_aim_cone_best(
        int32_t count,
        const double* px, const double* mid_y, const double* pz,
        double eye_x, double eye_y, double eye_z,
        double look_x, double look_y, double look_z,
        double cos_aim_cone,
        double arrow_x, double arrow_y, double arrow_z,
        double flight_x, double flight_y, double flight_z,
        double cos_flight_cone,
        double max_track_range
) {
    if (count <= 0 || !px || !mid_y || !pz) {
        return -1;
    }
#if TPRT_HAS_X86_SIMD_DISPATCH
    if ((tprt_c_ops_capability_flags() & 6) == 6 && count >= 4) {
        return aim_cone_best_avx2(
                count, px, mid_y, pz,
                eye_x, eye_y, eye_z, look_x, look_y, look_z, cos_aim_cone,
                arrow_x, arrow_y, arrow_z, flight_x, flight_y, flight_z, cos_flight_cone,
                max_track_range
        );
    }
#endif
    return aim_cone_best_scalar(
            count, px, mid_y, pz,
            eye_x, eye_y, eye_z, look_x, look_y, look_z, cos_aim_cone,
            arrow_x, arrow_y, arrow_z, flight_x, flight_y, flight_z, cos_flight_cone,
            max_track_range
    );
}

void tprt_c_batch_softcap_scale(
        int32_t count,
        const float* in_vals,
        float rate,
        float floor_val,
        float cap_val,
        float* out_vals
) {
    if (count <= 0 || !in_vals || !out_vals) {
        return;
    }
#if TPRT_HAS_X86_SIMD_DISPATCH
    if ((tprt_c_ops_capability_flags() & 2) != 0 && count >= 8) {
        batch_softcap_scale_avx2(count, in_vals, rate, floor_val, cap_val, out_vals);
        return;
    }
#endif
    batch_softcap_scale_scalar(count, in_vals, rate, floor_val, cap_val, out_vals);
}
