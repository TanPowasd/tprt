/* Also included by the P0 C driver, so the dispatch result is compared with the original scalar loop. */
#include <stdio.h>
#include <stdint.h>
#include <math.h>

static uint32_t seed_p5 = UINT32_C(0x71507254);
static double sample_p5(void) {
    seed_p5 ^= seed_p5 << 13;
    seed_p5 ^= seed_p5 >> 17;
    seed_p5 ^= seed_p5 << 5;
    return (double)seed_p5 / 2147483648.0 - 1.0;
}

static int priority_vectors(void) {
    enum { MAX_POINTS = 519, ROUNDS = 32768 };
    double x[MAX_POINTS], y[MAX_POINTS], z[MAX_POINTS], eye[MAX_POINTS];
    for (int trial = 0; trial < ROUNDS; ++trial) {
        const int n = 1 + trial % MAX_POINTS;
        double min = .5, max = 32., cos_limit = .75;
        double vx = .36, vy = -.48, vz = .8;
        double angle = trial % 3 ? .75 : -.5;
        double distance = trial % 5 ? .25 : 0.;
        for (int i = 0; i < n; ++i) {
            x[i] = sample_p5() * 18.;
            y[i] = sample_p5() * 20.;
            z[i] = sample_p5() * 40.;
            eye[i] = y[i] + 1.6;
        }
        int k = trial % n;
        switch (trial % 13) {
            case 0: // A tie between two different lanes, with no other candidates.
            case 1: // A candidate exactly on both boundaries and one immediately outside.
                min = max = 5.;
                cos_limit = .8;
                vx = vy = 0.; vz = 1.;
                for (int i = 0; i < n; ++i) {
                    x[i] = 3.; y[i] = eye[i] = 0.; z[i] = nextafter(4., 0.);
                }
                z[k] = z[n - 1] = 4.;
                break;
            case 2: // A strict one-ULP score difference between otherwise identical entries.
                vx = vy = 0.; vz = 1.;
                for (int i = 0; i < n; ++i) {
                    x[i] = 0.; y[i] = eye[i] = 0.; z[i] = 16.;
                }
                z[k] = nextafter(16., 0.);
                break;
            case 3: x[k] = 0.; y[k] = -1.; z[k] = 0.; eye[k] = 1.e-6; cos_limit = .0; break;
            case 4: x[k] = NAN; break;
            case 5: eye[k] = NAN; break;
            case 6: x[k] = INFINITY; break;
            case 7: min = max = 0.; break;
            case 8: cos_limit = nextafter(.8, 1.); break;
            case 9: min = -5.; max = -32.; break;
            case 10: angle = distance = 0.; break;
            case 11: vx = vy = vz = 1.; cos_limit = -.35; break;
            default: break;
        }
        int scalar = cone_best_prioritized_scalar(n, x, y, z, eye, 0, 0, 0, vx, vy, vz,
                                                    min, max, cos_limit, angle, distance);
        int actual = tprt_c_cone_best_prioritized(n, x, y, z, eye, 0, 0, 0, vx, vy, vz,
                                                   min, max, cos_limit, angle, distance);
        if (actual != scalar) {
            fprintf(stderr, "priority trial %d n=%d scalar=%d actual=%d\n", trial, n, scalar, actual);
            return 1;
        }
    }
    // Compare the shipping homing dispatcher against the unchanged scalar implementation.
    // Use non-borderline random geometry here. The P4 comparison separately preserves existing FMA edges.
    for (int trial = 0; trial < ROUNDS; ++trial) {
        const int n = 1 + trial % MAX_POINTS;
        for (int i = 0; i < n; ++i) {
            const double d = 1.5 + 34. * (1. + sample_p5()) / 2.;
            x[i] = sample_p5() * d * (trial % 2 ? .24 : 1.);
            y[i] = sample_p5() * d * .15;
            z[i] = d;
        }
        if (trial % 3 == 0) {
            int a = trial % n;
            x[a] = y[a] = x[n-1] = y[n-1] = 0.;
            z[a] = z[n-1] = 1.125; // Equal scores can straddle a four-lane boundary.
        }
        int scalar = aim_cone_best_scalar(n, x, y, z, 0, 0, 0, 0, 0, 1, cos(22. * M_PI / 180.),
                                          0, 0, 1, 0, 0, 1, cos(75. * M_PI / 180.), 32.);
        int actual = tprt_c_aim_cone_best(n, x, y, z, 0, 0, 0, 0, 0, 1, cos(22. * M_PI / 180.),
                                          0, 0, 1, 0, 0, 1, cos(75. * M_PI / 180.), 32.);
        if (actual != scalar) {
            fprintf(stderr, "homing trial %d n=%d scalar=%d actual=%d\n", trial, n, scalar, actual);
            return 1;
        }
    }
    printf("P5 C homing: %d scalar/dispatch comparisons\n", ROUNDS);
    printf("P5 C priority: %d scalar/dispatch comparisons\n", ROUNDS);
    return 0;
}
