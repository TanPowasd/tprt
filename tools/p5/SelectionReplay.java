import org.mylove.tprt.perf.ops.NativeOpsBridge;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.util.SplittableRandom;

import static org.mylove.tprt.perf.ops.TprtNativeOps.*;

/** Replay identical adversarial inputs on each build. Compare P4/P5 by route, including old FMA rounding. */
public final class SelectionReplay {
    private static final int[] SIZES = {11, 12, 13, 15, 16, 17, 18, 19, 63, 64, 65, 126, 127, 128, 129,
            130, 131, 255, 256, 511, 512, 513, 2048};
    private static final int ROUNDS = 512;

    private static double shift(double x, int mode) {
        return switch (mode % 3) {
            case 1 -> Math.nextUp(x);
            case 2 -> Math.nextDown(x);
            default -> x;
        };
    }

    public static void main(String[] args) throws Exception {
        int flags = Integer.parseInt(args[0]);
        if (flags != NativeOpsBridge.getCapabilityFlags()) throw new AssertionError(NativeOpsBridge.describeCapabilities());
        setMode(flags == 0 ? ExecutionMode.FORCE_JAVA : ExecutionMode.FORCE_NATIVE);
        var random = new SplittableRandom(0x545052545035L);
        var b = new SpatialScratch();
        b.ensureCapacity(2048);
        var out = new DataOutputStream(new BufferedOutputStream(System.out));
        for (int n : SIZES) {
            for (int r = 0; r < ROUNDS; r++) {
                boolean axis = r % 4 == 0;
                double x = axis ? 0 : random.nextDouble(-1, 1);
                double y = axis ? 0 : random.nextDouble(-1, 1);
                double z = axis ? 1 : random.nextDouble(-1, 1);
                double len = Math.sqrt(x * x + y * y + z * z);
                x /= len;
                y /= len;
                z /= len;
                int first = random.nextInt(Math.min(n - 1, 32));
                double edge = switch ((r / 4) % 5) {
                    case 0 -> .0001;
                    case 1 -> .5;
                    case 2 -> 32;
                    case 3 -> 48;
                    default -> random.nextDouble(.6, 31.9);
                };
                double cos = (r & 2) == 0 ? shift(1, r) : Math.cos(Math.toRadians(22));
                for (int i = 0; i < n; i++) {
                    double d = random.nextDouble(-12, 50);
                    double px = x * d + random.nextDouble(-3, 3);
                    double py = y * d + random.nextDouble(-3, 3);
                    double pz = z * d + random.nextDouble(-3, 3);
                    if (i == first || i == n - 1 || i == n - 5) {
                        d = i == first ? edge : shift(edge, r + (i == n - 1 ? 0 : 1));
                        px = x * d;
                        py = y * d;
                        pz = z * d;
                    }
                    double eye = i == first || i >= n - 5 ? py : py + 1.65;
                    b.setPointWithEye(i, b.px[i] = px, b.py[i] = py, b.pz[i] = pz, b.ey[i] = eye);
                }
                double offset = r % 7 == 0 ? .375 : 0;
                int aim = aimConeBest(n, b, 0, 0, 0, x, y, z, cos, offset, 0, 0, x, y, z, .25, 32);
                int arrayAim = aimConeBest(n, b.px, b.py, b.pz, 0, 0, 0, x, y, z, cos,
                        offset, 0, 0, x, y, z, .25, 32);
                int priority = coneBestPrioritized(n, b, 0, 0, 0, x, y, z, .5, 48, cos, .75, .25);
                int arrayPriority = coneBestPrioritized(n, b.px, b.py, b.pz, b.ey,
                        0, 0, 0, x, y, z, .5, 48, cos, .75, .25);
                if (aim != arrayAim || priority != arrayPriority) throw new AssertionError(n + "/" + r);
                out.writeInt(aim);
                out.writeInt(priority);
            }
        }
        int calls = SIZES.length * ROUNDS * 2;
        for (var op : new OperatorHandle[]{AIM_CONE_BEST, CONE_BEST_PRIORITIZED}) {
            if (op.metrics().totalCalls() != calls || op.metrics().nativeCalls() != (flags == 0 ? 0 : calls)) {
                throw new AssertionError("wrong execution path");
            }
        }
        out.flush();
    }
}
