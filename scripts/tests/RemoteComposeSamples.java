// SPDX-License-Identifier: Apache-2.0
// Host-only probe for the pinned AndroidX player-view demos. See docs/launcher-1029-p2.md.
import androidx.compose.remote.core.CoreDocument;
import androidx.compose.remote.core.RemoteClock;
import androidx.compose.remote.core.RemoteComposeBuffer;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.VariableSupport;
import androidx.compose.remote.core.operations.DataListFloat;
import androidx.compose.remote.core.operations.Theme;
import androidx.compose.remote.core.operations.utilities.ArrayAccess;
import androidx.compose.remote.core.testing.HeadlessRemoteContext;
import androidx.compose.remote.core.testing.SoftwareRasterPaintContext;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;
import java.util.TreeSet;

public final class RemoteComposeSamples {
    private static final String CLOCK = "clock.rc";
    private static final String SWEEP = "experimental_sweep_clock1.rc";
    private static final String STEPS = "step_progress_arc.rc";
    private static final String BATTERY = "battery_radial_gauge.rc";
    private static final String PARTICLES = "impulse_demo_confetti_demo.rc";
    private static final List<Integer> TIMES = List.of(0, 33, 999, 59999, 60001);

    private static final class Clock implements RemoteClock {
        long now = 55000;
        public long millis() { return now; }
        public long nanoTime() { return now * 1_000_000L; }
        public String getZoneId() { return "UTC"; }
        public TimeSnapshot snapshot(Long time) { return SYSTEM.snapshot(time == null ? now : time); }
    }

    private static final class Context extends HeadlessRemoteContext {
        final Set<Integer> ids = new TreeSet<>();
        DataListFloat steps;

        @Override public void listensTo(int id, VariableSupport listener) {
            ids.add(id);
            super.listensTo(id, listener);
        }

        @Override public void addCollection(int id, ArrayAccess data) {
            super.addCollection(id, data);
            if (data instanceof DataListFloat list && list.getLength() == 2 && list.getFloatValue(1) == 10000) {
                steps = list;
            }
        }
    }

    // Observe the values at the paint boundary. This renderer does not rasterize every operation.
    private static final class Trace extends SoftwareRasterPaintContext {
        final List<Float> rotations = new ArrayList<>();
        final List<Float> arcs = new ArrayList<>();
        int bitmaps;
        // This fixture translates each particle before drawing its local 50 x 50 bitmap.
        final List<Float> particleY = new ArrayList<>();
        float translationY;
        @Override public void matrixTranslate(float x, float y) {
            if (y != 0f) translationY = y;
            super.matrixTranslate(x, y);
        }

        Trace(Context context, CoreDocument doc) { super(context, doc.getWidth(), doc.getHeight()); }
        @Override public void matrixRotate(float angle, float x, float y) {
            rotations.add(angle);
            super.matrixRotate(angle, x, y);
        }
        @Override public void drawArc(float l, float t, float r, float b, float start, float sweep) {
            arcs.add(sweep);
        }
        @Override public void drawBitmap(int id, float l, float t, float r, float b) {
            particleY.add(translationY);
            translationY = 0f;
            bitmaps++;
        }
    }

    private static final class Player {
        final Clock clock = new Clock();
        final Context context = new Context();
        final CoreDocument doc = new CoreDocument(clock);
        final Trace trace;
        final String name;

        Player(String name, byte[] data) {
            this.name = name;
            context.setClock(clock);
            context.setDensity(1f);
            doc.initFromBuffer(RemoteComposeBuffer.fromInputStream(new ByteArrayInputStream(data)));
            doc.initializeContext(context);
            context.loadFloat(RemoteContext.ID_DENSITY, 1f);
            if (!doc.canBeDisplayed(1, 4, 0L)) throw new AssertionError(name);
            trace = new Trace(context, doc);
            context.setPaintContext(trace);
        }

        void update(long time, int steps) {
            clock.now = time;
            if (name.equals(STEPS)) {
                DataListFloat data = context.steps;
                data.update(new DataListFloat(data.getId(), new float[] {steps, 10000}));
            }
        }

        float paint() {
            trace.rotations.clear();
            trace.arcs.clear();
            trace.bitmaps = 0;
            trace.particleY.clear();
            trace.translationY = 0f;
            doc.paint(context, Theme.UNSPECIFIED);
            return switch (name) {
                case CLOCK -> trace.rotations.get(2);
                case SWEEP -> context.getFloat(107); // second-hand angle expression in this fixture
                case BATTERY, STEPS -> trace.arcs.get(1);
                case PARTICLES -> trace.bitmaps;
                default -> throw new AssertionError(name);
            };
        }
    }

    private static void check(float actual, float expected) {
        if (!Float.isFinite(actual) || Math.abs(actual - expected) > 0.001f) {
            throw new AssertionError(actual + " expected " + expected);
        }
    }

    // Compare each particle with itself. The two instances have independent random seeds.
    private static void checkParticleMotion(Player player, boolean skipFrames) {
        player.context.setAnimationEnabled(true);
        if (skipFrames) player.update(player.clock.now + 2000, 0);
        for (int elapsed : skipFrames ? List.of(16, 0, 32) : List.of(0, 16, 32)) {
            var before = List.copyOf(player.trace.particleY);
            player.clock.now += 16;
            player.context.loadFloat(RemoteContext.ID_ANIMATION_DELTA_TIME, elapsed / 1000f);
            check(player.paint(), 100f);
            int matching = 0;
            for (int i = 0; i < before.size(); i++) {
                float dy = player.trace.particleY.get(i) - before.get(i);
                if (Math.abs(dy - elapsed * (100 + 5 * i) / 1000f) < 0.001f) matching++;
            }
            // The first 48 ms keep all particles clear of the respawn boundary.
            if (matching != 100) throw new AssertionError(elapsed + "ms: " + matching + " matching particles");
        }
    }

    private static String sample(Path root, String name) throws Exception {
        byte[] data = Files.readAllBytes(root.resolve(name));
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        Player reference = new Player(name, data);
        Player hidden = new Player(name, data);
        Context context = reference.context;
        var deadlines = TIMES.stream().map(ms -> context.mRemoteComposeState.getOpsToUpdate(context, ms)).toList();
        var values = new ArrayList<Float>();
        values.add(reference.paint());
        check(hidden.paint(), values.get(0));
        for (int time : List.of(59500, 60001, 63333)) {
            int steps = time == 59500 ? 8000 : 9500;
            reference.update(time, steps);
            hidden.update(time, steps);
            values.add(reference.paint());
        }
        float resumed = hidden.paint();
        check(resumed, values.get(3));
        switch (name) {
            case CLOCK -> check(resumed, 378f);
            case SWEEP -> check(resumed, 19.998f);
            case BATTERY -> check(resumed, 180.9f);
            case STEPS -> {
                check(values.get(0), 130.5f);
                check(values.get(1), 144f);
                check(resumed, 171f);
            }
            case PARTICLES -> {
                check(resumed, 100f);
                checkParticleMotion(reference, false);
                checkParticleMotion(hidden, true);
            }
        }
        return "{\"name\":\"" + name + "\",\"sha256\":\"" + digest + "\",\"size\":[" + reference.doc.getWidth()
                + "," + reference.doc.getHeight() + "],\"listeners\":" + context.ids + ",\"times_ms\":" + TIMES
                + ",\"deadlines_ms\":" + deadlines + ",\"reference\":" + values + ",\"resumed\":" + resumed + "}";
    }

    public static void main(String[] args) throws Exception {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        List<String> rows = new ArrayList<>();
        for (String name : List.of(CLOCK, SWEEP, STEPS, BATTERY, PARTICLES)) {
            rows.add(sample(Path.of(args[0]), name));
        }
        System.out.println("[" + String.join(",\n", rows) + "]");
    }
}
