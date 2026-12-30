/* A challenger off the centre line must still beat a more distant aligned target.
   Both sides use the original score. Stay outside known Java/FMA rounding ties. */
static int tracking_bound_vectors(void) {
    enum { LIMIT = 259 };
    double x[LIMIT] = {0}, y[LIMIT] = {0}, z[LIMIT];
    for (int i = 0; i < LIMIT; ++i) z[i] = 48.0;
    int checks = 0;
    for (int n = 4; n <= LIMIT; ++n) {
        for (int k = 1; k <= 32; ++k) {
            double px = k / 128.0;
            double len = sqrt(px * px + 16.0);
            double tied = len + 4.0 * acos(4.0 / len) * (180.0 / M_PI);
            int challenger = (k & 1) ? n - 1 : (n > 8 ? 4 + k % (n - 4) : n - 1);
            x[challenger] = px;
            z[challenger] = 4.0;
            for (int sign = -1; sign <= 1; sign += 2) {
                z[0] = tied + sign * 0.0001;
                int expected = sign > 0 ? challenger : 0;
                int scalar = aim_cone_best_scalar(n, x, y, z, 0, 0, 0, 0, 0, 1, .9, 0, 0, 0, 0, 0, 1, .25, 32);
                int actual = tprt_c_aim_cone_best(n, x, y, z, 0, 0, 0, 0, 0, 1, .9, 0, 0, 0, 0, 0, 1, .25, 32);
                if (expected != scalar || actual != expected) {
                    fprintf(stderr, "angle n=%d k=%d sign=%d scalar=%d actual=%d expected=%d\n",
                            n, k, sign, scalar, actual, expected);
                    return 1;
                }
                ++checks;
            }
            x[challenger] = 0.0;
            z[challenger] = 48.0;
        }
    }
    /* With a nonzero angle the second equal candidate survives the distance-only test.
       This also catches a strict comparison accidentally becoming <= in the lane loop. */
    z[0] = 48.0;
    for (int first = 0; first < 7; ++first) {
        for (int second = first + 1; second < 8; ++second) {
            x[first] = x[second] = 1.0;
            z[first] = z[second] = 4.0;
            int scalar = aim_cone_best_scalar(8, x, y, z, 0, 0, 0, 0, 0, 1, .9, 0, 0, 0, 0, 0, 1, .25, 32);
            int actual = tprt_c_aim_cone_best(8, x, y, z, 0, 0, 0, 0, 0, 1, .9, 0, 0, 0, 0, 0, 1, .25, 32);
            if (actual != first || scalar != first) {
                fprintf(stderr, "off-axis tie %d/%d scalar=%d actual=%d\n", first, second, scalar, actual);
                return 1;
            }
            x[first] = x[second] = 0.0;
            z[first] = z[second] = 48.0;
            ++checks;
        }
    }
    /* P6 compares raw projections but clamps the score. Both have a 180-degree
       angle. The closer target in the next group must win even for a wide threshold. */
    x[0] = 2.0;
    x[4] = 1.0;
    z[0] = z[4] = 0.0;
    for (int k = 0; k < 2; ++k) {
        double look = k == 0 ? -32.0 : -INFINITY;
        int scalar = aim_cone_best_scalar(8, x, y, z, 0, 0, 0, look, 0, 0, look, 0, 0, 0, 1, 0, 0, .9, 32);
        int actual = tprt_c_aim_cone_best(8, x, y, z, 0, 0, 0, look, 0, 0, look, 0, 0, 0, 1, 0, 0, .9, 32);
        if (scalar != 4 || actual != 4) {
            fprintf(stderr, "clamped projection case=%d scalar=%d actual=%d\n", k, scalar, actual);
            return 1;
        }
        ++checks;
    }
    printf("P7 C tracking: %d boundary and tie comparisons\n", checks);
    return 0;
}
