package io.github.mindbound.createaerospace.aero;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The designer's section: its curves, its limits, the drags and the NACA library against the formulas. */
class AirfoilTest {

    private static final int N = Airfoil.STATIONS;

    static Airfoil random(Random rnd) {
        double tail = rnd.nextInt(4) == 0 ? 0 : rnd.nextDouble() * 0.1;
        double nose = rnd.nextInt(4) == 0 ? 0 : rnd.nextDouble() * 0.1;
        double[] z = new double[N], t = new double[N];
        for (int k = 0; k < N; k++) {
            z[k] = (rnd.nextDouble() * 2 - 1) * 0.15;
            double min = Math.max(0.0051, Airfoil.station(k) * tail + 2 * Airfoil.STEP);
            t[k] = min + rnd.nextDouble() * (0.4 - min);
            if (rnd.nextInt(5) == 0) {
                t[k] = min; // at its floor
            }
        }
        Airfoil a = Airfoil.tryOf(z, t, nose, tail);
        assertNotNull(a);
        return a;
    }

    private static void assertValid(Airfoil a, String what) {
        assertEquals(a, Airfoil.tryOf(a.camber(), a.thickness(), a.nose(), a.tail()), what + ": reads back as itself");
        for (int i = 0; i <= 2000; i++) {
            double x = i / 2000.0, t = a.thickness(x);
            assertTrue(t >= x * a.tail() - 1e-15, what + ": the shape function below zero at " + x + " " + a);
            if (i > 0 && i < 2000) {
                assertTrue(t > 0, what + ": no thickness at " + x + " " + a);
            }
        }
    }

    @Test
    void theCurvesKeepTheirShape() {
        Random rnd = new Random(31);
        for (int n = 0; n < 1000; n++) {
            Airfoil a = random(rnd);
            double[] nodes = new double[N + 2], values = new double[N + 2];
            for (int k = 0; k < N; k++) {
                nodes[k + 1] = Airfoil.station(k);
                values[k + 1] = a.camberAt(k);
                assertEquals(a.camberAt(k), a.camber(Airfoil.station(k)), 0, "through its data");
            }
            nodes[N + 1] = 1;
            for (int i = 0; i + 1 < nodes.length; i++) {
                double lo = Math.min(values[i], values[i + 1]), hi = Math.max(values[i], values[i + 1]);
                for (int s = 0; s <= 50; s++) {
                    double x = nodes[i] + (nodes[i + 1] - nodes[i]) * s / 50, z = a.camber(x);
                    assertTrue(z >= lo - 1e-15 && z <= hi + 1e-15, "no overshoot at " + x + " " + a);
                }
            }
            // a continuous slope at the stations
            for (int k = 0; k < N; k++) {
                double x = Airfoil.station(k), e = 1e-7;
                double left = (a.camber(x) - a.camber(x - e)) / e, right = (a.camber(x + e) - a.camber(x)) / e;
                assertEquals(left, right, 2e-4 * (1 + Math.abs(left)), "slope at " + x);
            }
            assertValid(a, "random");
        }
        // monotone data, a monotone curve
        Airfoil rising = Airfoil.of(new double[] {0.01, 0.02, 0.03, 0.05, 0.08, 0.12}, new double[] {0.1, 0.1, 0.1, 0.1, 0.1, 0.1}, 0, 0);
        for (int i = 1; i <= 800; i++) {
            assertTrue(rising.camber(i / 1000.0) >= rising.camber((i - 1) / 1000.0), "monotone at " + i / 1000.0);
        }
        // a flat last interval of the shape function (S at 80 % repeated at the trailing edge) dips nowhere
        Airfoil steep = Airfoil.of(new double[N], new double[] {0.05, 0.2, 0.35, 0.4, 0.4, 0.005}, 0.01, 0.00625);
        assertValid(steep, "steep");
    }

    @Test
    void theHandlesLieOnTheOutline() {
        Random rnd = new Random(5);
        for (int n = 0; n < 200; n++) {
            Airfoil a = random(rnd);
            for (int k = 0; k < N; k++) {
                double x = Airfoil.station(k);
                assertEquals(a.camberAt(k) + a.thicknessAt(k) / 2, a.upper(x), 1e-15);
                assertEquals(a.camberAt(k) - a.thicknessAt(k) / 2, a.lower(x), 1e-15);
            }
            assertEquals(0, a.thickness(0));
            assertEquals(a.tail(), a.thickness(1), 1e-17);
            assertEquals(0, a.camber(0));
            assertEquals(0, a.camber(1));
            double x = 1e-6;
            if (a.nose() > 0) {
                assertEquals(1, a.thickness(x) / (2 * Math.sqrt(2 * a.nose() * x)), 0.01, "a round nose of its radius");
            } else {
                assertTrue(a.thickness(x) <= x * (a.tail() + 1), "a sharp nose: " + a.thickness(x));
            }
        }
    }

    @Test
    void dragsStayValidAndLocal() {
        Random rnd = new Random(77);
        Airfoil.Handle[] handles = Airfoil.Handle.values();
        for (int seq = 0; seq < 200; seq++) {
            Airfoil a = random(rnd);
            for (int step = 0; step < 20; step++) {
                Airfoil.Handle h = handles[rnd.nextInt(handles.length)];
                int k = rnd.nextInt(N);
                double delta = (rnd.nextDouble() * 2 - 1) * (rnd.nextBoolean() ? 0.02 : 0.5);
                boolean sym = rnd.nextBoolean(), snap = rnd.nextInt(3) == 0;
                Airfoil b = a.moved(h, k, delta, sym, snap);
                String what = h + " " + k + " " + delta + (sym ? " sym" : "") + (snap ? " snap" : "");
                assertValid(b, what);
                switch (h) {
                    case NOSE -> {
                        assertArrayEquals(a.camber(), b.camber(), 0);
                        assertArrayEquals(a.thickness(), b.thickness(), 0);
                        assertEquals(a.tail(), b.tail());
                    }
                    case TAIL -> {
                        assertArrayEquals(a.camber(), b.camber(), 0);
                        assertArrayEquals(a.thickness(), b.thickness(), 0);
                        assertEquals(a.nose(), b.nose());
                    }
                    default -> {
                        assertEquals(a.nose(), b.nose());
                        assertEquals(a.tail(), b.tail());
                        for (int j = 0; j < N; j++) {
                            if (j != k) {
                                assertEquals(a.camberAt(j), b.camberAt(j), 0, what);
                                assertEquals(a.thicknessAt(j), b.thicknessAt(j), 0, what);
                            }
                        }
                                        if (sym) {
                            assertEquals(a.camberAt(k), b.camberAt(k), 0, what + ": the camber stays");
                        } else if (h == Airfoil.Handle.UPPER) { // exact in steps: 2 z - t, 2 z + t
                            assertEquals(2 * a.camberAt(k) - a.thicknessAt(k), 2 * b.camberAt(k) - b.thicknessAt(k), 0, what + ": the lower surface stays");
                        } else if (h == Airfoil.Handle.LOWER) {
                            assertEquals(2 * a.camberAt(k) + a.thicknessAt(k), 2 * b.camberAt(k) + b.thicknessAt(k), 0, what + ": the upper surface stays");
                        } else {
                            assertEquals(a.thicknessAt(k), b.thicknessAt(k), 0, what + ": the thickness stays");
                        }
                        // nothing moves more than two stations away
                        double from = k >= 2 ? Airfoil.station(k - 2) : 0, to = k + 2 < N ? Airfoil.station(k + 2) : 1;
                        for (int i = 0; i <= 1000; i++) {
                            double x = i / 1000.0;
                            if (x < from || x > to) {
                                assertEquals(a.upper(x), b.upper(x), 0, what + " at " + x);
                                assertEquals(a.lower(x), b.lower(x), 0, what + " at " + x);
                            }
                        }
                        if (!sym && h == Airfoil.Handle.CAMBER) {
                            for (int i = 0; i <= 1000; i++) {
                                assertEquals(a.thickness(i / 1000.0), b.thickness(i / 1000.0), 0, what);
                            }
                        }
                        if (sym) {
                            for (int i = 0; i <= 1000; i++) {
                                assertEquals(a.camber(i / 1000.0), b.camber(i / 1000.0), 0, what);
                            }
                        }
                    }
                }
                a = b;
            }
        }
    }

    @Test
    void dragsFollowTheMouseAndStopAtTheLimits() {
        Airfoil a = Airfoil.naca("2412");
        double x = Airfoil.station(2);
        assertEquals(a.upper(x) + 0.01, a.moved(Airfoil.Handle.UPPER, 2, 0.01, false, false).upper(x), 2 * Airfoil.STEP);
        assertEquals(a.lower(x) - 0.01, a.moved(Airfoil.Handle.LOWER, 2, -0.01, false, false).lower(x), 2 * Airfoil.STEP);
        assertEquals(a.camberAt(2) + 0.01, a.moved(Airfoil.Handle.CAMBER, 2, 0.01, false, false).camberAt(2), Airfoil.STEP);
        assertEquals(a.thicknessAt(2) + 0.02, a.moved(Airfoil.Handle.UPPER, 2, 0.01, true, false).thicknessAt(2), Airfoil.STEP);
        assertEquals(a.thicknessAt(2) + 0.02, a.moved(Airfoil.Handle.LOWER, 2, -0.01, true, false).thicknessAt(2), Airfoil.STEP);
        assertEquals(a.thicknessAt(2) + 0.02, a.moved(Airfoil.Handle.CAMBER, 2, 0.01, true, false).thicknessAt(2), Airfoil.STEP);
        // snapping: a surface to 0.5 %, a thickness to whole percent
        assertEquals(0.09, a.moved(Airfoil.Handle.UPPER, 2, 0.0123, false, true).upper(x), 2 * Airfoil.STEP);
        assertEquals(0.14, a.moved(Airfoil.Handle.UPPER, 2, 0.0123, true, true).thicknessAt(2), Airfoil.STEP);
        // every handle to every limit, and valid there
        for (Airfoil.Handle h : Airfoil.Handle.values()) {
            for (int k = 0; k < N; k++) {
                for (double d : new double[] {-2, 2}) {
                    for (boolean sym : new boolean[] {false, true}) {
                        assertValid(a.moved(h, k, d, sym, false), h + " " + k + " " + d);
                    }
                }
            }
        }
        assertEquals(0.4, a.moved(Airfoil.Handle.UPPER, 2, 1, true, false).thicknessAt(2), 2 * Airfoil.STEP);
        assertEquals(0.005, a.moved(Airfoil.Handle.UPPER, 2, -1, true, false).thicknessAt(2), 2 * Airfoil.STEP);
        assertEquals(0.15, a.moved(Airfoil.Handle.CAMBER, 2, 1, false, false).camberAt(2), Airfoil.STEP);
        assertEquals(0.1, a.moved(Airfoil.Handle.NOSE, 0, 1, false, false).nose(), Airfoil.STEP);
        assertEquals(0, a.moved(Airfoil.Handle.NOSE, 0, -0.0145, false, false).nose(), "below 0.2 %, sharp");
        assertEquals(0, a.moved(Airfoil.Handle.TAIL, 0, -1, false, false).tail(), "closed");
        // the tail opens until a station would be thinner than its share of it
        Airfoil open = a.moved(Airfoil.Handle.TAIL, 0, 1, false, false);
        assertEquals(Math.min(0.1, a.thicknessAt(5) / 0.8), open.tail(), 2 * Airfoil.STEP);
        // a round nose on a 40 % section: held to the limit, valid
        Airfoil fat = Airfoil.naca("0021").moved(Airfoil.Handle.UPPER, 2, 1, true, false);
        Airfoil round = fat.withNose(Airfoil.roundNose(fat.largestThickness()[0]));
        assertEquals(0.1, round.nose(), Airfoil.STEP);
        assertValid(round, "round");
    }

    @Test
    void aDragThatDoesNotMoveChangesNothing() {
        Random rnd = new Random(3);
        java.util.List<Airfoil> sections = new java.util.ArrayList<>();
        Airfoil.LIBRARY.forEach(e -> sections.add(e.airfoil()));
        for (int n = 0; n < 50; n++) {
            sections.add(random(rnd));
        }
        for (Airfoil a : sections) {
            for (Airfoil.Handle h : Airfoil.Handle.values()) {
                for (int k = 0; k < N; k++) {
                    for (boolean sym : new boolean[] {false, true}) {
                        assertEquals(a, a.moved(h, k, 0, sym, false), h + " " + k + " on " + a);
                    }
                }
            }
        }
        // NACA 0006's and 0009's trailing edges lie under the cut for closed: they stay until dragged lower
        Airfoil thin = Airfoil.naca("0009");
        assertTrue(thin.tail() > 0 && thin.tail() < 0.002);
        assertEquals(0, thin.moved(Airfoil.Handle.TAIL, 0, -Airfoil.STEP, false, false).tail());
        // and from none, a drag that ends under the cut stays none, snapped or not
        Airfoil sharp = Airfoil.naca("2412").withNose(0);
        for (boolean snap : new boolean[] {false, true}) {
            for (double d : new double[] {0.0004, 0.0006, 0.0012}) {
                assertEquals(0, sharp.moved(Airfoil.Handle.NOSE, 0, d, false, snap).nose(), "nose up " + d + (snap ? " snapped" : ""));
            }
            for (double d : new double[] {0.0002, 0.0003, 0.0007}) {
                assertEquals(0, Airfoil.naca("0012").moved(Airfoil.Handle.TAIL, 0, -1, false, false).moved(Airfoil.Handle.TAIL, 0, d, false, snap).tail(),
                        "tail up " + d + (snap ? " snapped" : ""));
            }
        }
        assertTrue(sharp.moved(Airfoil.Handle.NOSE, 0, 0.01, false, false).nose() > 0.009, "past the cut it opens");
    }

    @Test
    void aRoundNoseIsTheLibrarysOwn() {
        for (Airfoil.Entry e : Airfoil.LIBRARY) {
            assertEquals(e.airfoil(), e.airfoil().withNose(0).withRoundNose(), e.id() + ": sharp, then round again");
        }
        Airfoil custom = Airfoil.naca("2412").moved(Airfoil.Handle.UPPER, 2, 0.02, true, false);
        assertEquals(Math.max(0.002, Airfoil.roundNose(custom.largestThickness()[0])), custom.withNose(0).withRoundNose().nose(), Airfoil.STEP);
    }

    @Test
    void tryOfRefusesWhatIsWrong() {
        double[] z = new double[N], t = {0.1, 0.1, 0.1, 0.1, 0.1, 0.1};
        assertNotNull(Airfoil.tryOf(z, t, 0, 0));
        assertNull(Airfoil.tryOf(new double[5], t, 0, 0));
        assertNull(Airfoil.tryOf(z, new double[7], 0, 0));
        assertNull(Airfoil.tryOf(z, t, Double.NaN, 0));
        assertNull(Airfoil.tryOf(z, t, 0, Double.POSITIVE_INFINITY));
        assertNull(Airfoil.tryOf(z, t, -Airfoil.STEP, 0));
        assertNull(Airfoil.tryOf(z, t, 0.1001, 0));
        assertNull(Airfoil.tryOf(z, t, 0, 0.1001));
        assertNull(Airfoil.tryOf(new double[] {0.16, 0, 0, 0, 0, 0}, t, 0, 0));
        assertNull(Airfoil.tryOf(new double[] {0, 0, 0, 0, 0, -0.16}, t, 0, 0));
        assertNull(Airfoil.tryOf(z, new double[] {0.1, 0.1, 0.41, 0.1, 0.1, 0.1}, 0, 0));
        assertNull(Airfoil.tryOf(z, new double[] {0.1, 0.004, 0.1, 0.1, 0.1, 0.1}, 0, 0));
        assertNull(Airfoil.tryOf(z, new double[] {0.1, 0.1, 0.1, 0.1, 0.1, 0.05}, 0, 0.07), "thinner than 0.8 t_TE");
        assertNotNull(Airfoil.tryOf(z, new double[] {0.1, 0.1, 0.1, 0.1, 0.1, 0.057}, 0, 0.07));
        assertNull(Airfoil.tryOf(new double[] {0, Double.NaN, 0, 0, 0, 0}, t, 0, 0));
        assertNull(Airfoil.tryOf(null, t, 0, 0));
    }

    /** The exact formulas' section at n even points (230 mean line when {@code five}). */
    private static Section exact(double m, double p, double t, boolean five, int n) {
        double[] x = new double[n], z = new double[n], th = new double[n];
        for (int k = 0; k < n; k++) {
            x[k] = k / (double) (n - 1);
            z[k] = five ? Airfoil.mean230(x[k]) : m == 0 ? 0 : ThinAirfoilTest.naca4(m, p, x[k]);
            th[k] = SectionTest.naca4Thickness(t, x[k]);
        }
        return Section.fromShape(x, z, th);
    }

    @Test
    void theLibraryFollowsTheFormulas() {
        for (Airfoil.Entry e : Airfoil.LIBRARY) {
            if (e.id().startsWith("reflex")) {
                continue;
            }
            boolean five = e.id().length() == 5;
            double t = Integer.parseInt(e.id().substring(e.id().length() - 2)) / 100.0;
            double m = five ? 0 : (e.id().charAt(0) - '0') / 100.0, p = five ? 0 : (e.id().charAt(1) - '0') / 10.0;
            Airfoil a = e.airfoil();
            for (int i = 0; i <= 400; i++) {
                double x = i / 400.0;
                double z = five ? Airfoil.mean230(x) : m == 0 ? 0 : ThinAirfoilTest.naca4(m, p, x);
                assertEquals(SectionTest.naca4Thickness(t, x), a.thickness(x), 0.0015, e.id() + " thickness at " + x);
                assertEquals(z, a.camber(x), 0.001, e.id() + " camber at " + x);
            }
            assertEquals(1.1019 * t * t, a.nose(), Airfoil.STEP, e.id());
            assertEquals(0.021 * t, a.tail(), Airfoil.STEP, e.id());
            for (int n : new int[] {9, 17, 33}) {
                Section mine = a.section(n), ref = exact(m, p, t, five, n);
                String what = e.id() + " on " + n;
                assertEquals(Math.toDegrees(ref.zeroLiftAngle()), Math.toDegrees(mine.zeroLiftAngle()), 0.03, what + " alpha0");
                assertEquals(ref.zeroLiftMoment(), mine.zeroLiftMoment(), 0.001, what + " cm");
                assertEquals(ref.maxLift(), mine.maxLift(), 0.005, what + " cl max");
                assertEquals(ref.minDrag(), mine.minDrag(), 1e-4, what + " cd min");
            }
        }
        assertEquals(16, Airfoil.LIBRARY.size());
        assertEquals("0012", Airfoil.entryOf(Airfoil.naca("0012")).id());
        assertNull(Airfoil.entryOf(Airfoil.naca("0012").moved(Airfoil.Handle.CAMBER, 3, 0.001, false, false)));
    }

    @Test
    void the230ConstantsCheckThemselves() {
        double[][] line = ThinAirfoilTest.sample(Airfoil::mean230, 4001, true);
        double[] thin = Section.thinAirfoil(line[0], line[1]);
        assertEquals(0.300, thin[2], 0.002, "design lift");
        assertEquals(-1.09, Math.toDegrees(thin[0]), 0.02, "zero-lift angle");
        assertEquals(-0.0128, thin[1], 0.0005, "moment");
        double r = 0.2025;
        assertEquals(0.150, r * (1 - Math.sqrt(r / 3)), 0.001, "maximum camber at 15 %");
    }

    @Test
    void theReflexSectionHasNoMoment() {
        Airfoil reflex = Airfoil.LIBRARY.getLast().airfoil();
        double[][] line = ThinAirfoilTest.sample(reflex::camber, 4001, true);
        assertEquals(0, Section.thinAirfoil(line[0], line[1])[1], 0.001);
        assertEquals(Airfoil.naca("0012").thickness()[2], reflex.thickness()[2]);
    }

    @Test
    void theReadoutsAreExact() {
        Airfoil a = Airfoil.naca("2412");
        assertEquals(0.02, a.largestCamber()[0], 0.0005);
        assertEquals(0.40, a.largestCamber()[1], 1e-12);
        assertEquals(0.12, a.largestThickness()[0], 0.0005);
        assertEquals(0.30, a.largestThickness()[1], 0.02);
        Airfoil b = Airfoil.naca("23012");
        assertEquals(0.0184, b.largestCamber()[0], 0.0001);
        assertEquals(0.15, b.largestCamber()[1], 1e-12);
        assertArrayEquals(new double[] {0, 0}, Airfoil.naca("0012").largestCamber());
    }

    @Test
    void valuesAreHeldToTheStep() {
        Random rnd = new Random(9);
        for (int n = 0; n < 100; n++) {
            Airfoil a = random(rnd);
            for (int s = 0; s < 10; s++) {
                a = a.moved(Airfoil.Handle.values()[rnd.nextInt(5)], rnd.nextInt(N), rnd.nextDouble() - 0.5, rnd.nextBoolean(), rnd.nextBoolean());
            }
            double[] all = new double[2 * N + 2];
            System.arraycopy(a.camber(), 0, all, 0, N);
            System.arraycopy(a.thickness(), 0, all, N, N);
            all[2 * N] = a.nose();
            all[2 * N + 1] = a.tail();
            for (double v : all) {
                assertEquals(Math.rint(v / Airfoil.STEP), v / Airfoil.STEP, 0, "a whole number of steps: " + v);
            }
            assertEquals(a, Airfoil.tryOf(a.camber(), a.thickness(), a.nose(), a.tail()));
            assertEquals(a.hashCode(), Airfoil.tryOf(a.camber(), a.thickness(), a.nose(), a.tail()).hashCode());
        }
        assertEquals(Airfoil.naca("4415"), Airfoil.naca("4415"));
    }
}
