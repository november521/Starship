package dev.starship.client;

import static org.junit.jupiter.api.Assertions.*;

import dev.starship.core.design.FlightLimits;
import dev.starship.core.geometry.Pose;
import dev.starship.cruise.SurfaceTile;
import org.junit.jupiter.api.Test;

final class FlightMotionTest {
    private static final double STEP = 12.8;
    private static final FlightLimits LIMITS = new FlightLimits(14, 5, 6, 12, 7.6, 7.2, 18);

    @Test void repeatedAndBatchedReportsDoNotDoubleTheHelmReadings() {
        for (int period : new int[]{1, 2, 3}) {
            var meter = new FlightMotion();
            for (int i = 0; i <= 40; i++) {
                int tick = i - i % period;
                meter.observe(new Pose(-.7 * tick, 328 - .3 * tick, -3, 0), 90, LIMITS);
                assertTrue(meter.forward() >= 0 && meter.forward() <= 14);
                assertTrue(meter.lift() >= -6 && meter.lift() <= 0);
                if (i >= 6) {
                    assertEquals(14, meter.forward());
                    assertEquals(-6, meter.lift());
                }
            }
        }
    }

    @Test void manualGaugeClearsOnStopCorrectionAndPilotChange() {
        var meter = new FlightMotion();
        for (int i = 0; i <= 10; i++) meter.observe(new Pose(0, 68 + .2*i, -.25*i, 0), 0, LIMITS);
        assertEquals(-5, meter.forward());
        assertEquals(4, meter.lift());
        var here = new Pose(0, 70, -2.5, 0);
        for (int i = 0; i < 6; i++) meter.observe(here, 0, LIMITS);
        assertEquals(0, meter.forward());
        assertEquals(0, meter.lift());
        meter.observe(new Pose(0, 328, 4200, 0), 0, LIMITS);
        assertEquals(0, meter.forward());
        assertEquals(0, meter.lift());
        meter.clearManual();
        meter.observe(new Pose(0, 325, 4199, 0), 0, LIMITS);
        assertEquals(0, meter.forward());
        assertEquals(0, meter.lift());
    }

    private static FlightMotion stable() {
        var track = new FlightMotion();
        track.step(0, 0, 0, false, 1, 0);
        for (int i = 1; i <= 120; i++) track.step(-STEP * i, 0, STEP, true, 1, 0);
        return track;
    }

    @Test void preservesSpeedAndSubtickContinuityInSteadyFlight() {
        var track = stable();
        for (int i = 121; i < 175; i++) {
            double previous = track.x(1);
            track.step(-STEP * i, 0, STEP, true, 1, 0);
            for (int frame = 0; frame <= 8; frame++)
                assertEquals(previous - STEP * frame / 8, track.x(frame / 8f), 1e-6);
            assertEquals(-(i-1)*STEP, track.x(1), 1e-6);
            assertEquals(0, track.z(1));
        }
    }

    @Test void oneMissedPacketAndOneCatchUpDoNotFreezeOrDoubleTheSpeed() {
        var track = stable();
        double x = track.x(1);
        for (int tick : new int[]{120,122,123,124,125,126,127}) {
            track.step(-STEP*tick, 0, STEP, true, 1, 0);
            double step = x - track.x(1);
            assertTrue(step > STEP * .79 && step < STEP * 1.08, () -> "step " + step);
            assertTrue(track.x(1) >= -STEP*tick - 1e-6);
            x = track.x(1);
        }
    }

    @Test void repeatedReportsAndABurstAfterALongFrameRemainContinuous() {
        var track = stable();
        for (int tick : new int[]{120,120,120,124,125,135,135,135,135,135,135,135,135,135,135,136}) {
            double previous = track.x(1);
            track.step(-STEP*tick, 0, STEP, true, 1, 0);
            assertEquals(previous,track.x(0),1e-9);
            assertTrue(track.x(1)<previous);
            assertTrue(previous-track.x(1) <= STEP*1.45+1e-6);
            assertTrue(track.x(1) >= -STEP*tick-1e-6);
        }
    }

    @Test void emergencyStopIsMonotonicAndNeverShowsGroundBeyondTheServer() {
        var track = stable();
        double p = track.x(1), end = -120 * STEP;
        for (int tick=0; tick<30; tick++) {
            track.step(end,0,0,true,1,0);
            for (int i=0; i<=8; i++) {
                double x = track.x(i/8f);
                assertTrue(x >= end - 1e-9 && x <= p + 1e-9);
                p = x;
            }
        }
        assertEquals(end,p,1e-9);
        assertTrue(track.power(1) < .003);
    }

    @Test void aWarmStopCanReturnManualControlBeforeTheScenerySettles() {
        var track = stable();
        double end = -120 * STEP;
        track.step(end,0,0,true,1,0);
        double last = track.x(1);
        track.step(end,0,0,false,1,0);
        assertEquals(last,end + track.residualX(0),1e-8);
        assertTrue(end + track.residualX(1) < last && track.residualX(1) > 0);
        for (int i=0; i<14; i++) {
            double before = track.residualX(1);
            track.step(end, i, 0, false, 1, 0);
            assertTrue(track.residualX(1) <= before && track.residualX(1) >= 0);
            assertEquals(0,track.residualZ(1));
        }
        assertEquals(0,track.residualX(1));
    }

    @Test void correctionsDoNotCreateAFalseFlightThroughTheWorld() {
        var track = stable();
        track.step(19000,-2_000_000,STEP,true,1,0);
        for (float f : new float[]{0,.23f,.5f,.93f,1}) {
            assertEquals(19000,track.x(f));
            assertEquals(-2_000_000,track.z(f));
        }
        track.reset();
        assertEquals(0,track.coverage(.5f));
        assertEquals(0,track.power(.5f));
        assertEquals(0,track.bank(.5f));
    }

    @Test void opacityAndBankEaseInAndOutIndependentlyOfPower() {
        var track = new FlightMotion();
        for (int tick=0; tick<60; tick++) {
            track.step(0,0,0,false,1,4);
            assertTrue(track.coverage(1) >= track.coverage(0));
            assertTrue(track.coverage(1)-track.coverage(0) < .055);
            assertTrue(track.bank(1) <= 1);
        }
        assertEquals(1, track.coverage(1));
        assertEquals(0, track.power(1));
        for (int tick=0; tick<80; tick++) {
            track.step(0,0,0,false,0,0);
            assertTrue(track.coverage(1)<=track.coverage(0));
            assertTrue(track.coverage(0)-track.coverage(1)<.043);
        }
        assertEquals(0,track.coverage(1));
        assertEquals(0,track.bank(1));
    }

    @Test void bothGridsKeepAFullRingThroughWorldBorderAndNegativeTileCrossings() {
        for (double x : new double[]{-29999984, -16384.125, -512.1, -128, -.01, 0, 127.999, 512, 29999984}) {
            int centre = FlightGrid.centre(x);
            assertTrue(centre <= x && centre > x - 32 && (centre & 31) == 0);
            assertEquals(FlightGrid.phase(x), FlightGrid.phase(x + FlightGrid.WRAP),.002f);
            for (int f : new int[]{1,SurfaceTile.FAR}) {
                int left = FlightGrid.origin(x, f) * f * SurfaceTile.SIZE;
                int right = left + f * FlightGrid.WIDTH * SurfaceTile.STEP;
                double span = f == 1 ? 520 : 1984;
                assertTrue(centre - span > left);
                assertTrue(centre + span < right - 32);
            }
        }
    }

    @Test void courseStripStaysBehindTheReportedPointAndClearsBetweenLegs() {
        var track = new FlightMotion();
        track.remaining(-1);
        assertEquals(-1, track.progress(1));
        track.remaining(4000);
        assertEquals(0, track.progress(1));
        for (int left : new int[]{3900, 3900, 3820, 3820, 3200, 1000, 500, 40}) {
            float before = track.progress(1);
            track.remaining(left);
            assertEquals(before, track.progress(0));
            assertTrue(track.progress(1) >= before && track.progress(1) <= 1 - left/4000f);
        }
        track.remaining(0);
        assertEquals(1, track.progress(1));
        track.reset();
        assertEquals(-1, track.progress(1));
    }

    @Test void texturesOnlyUploadTheirOwnChangedAreaAndResetWhenMoved() {
        var window = new FlightGrid.Window();
        window.move(-14, -4);
        assertTrue(window.dirty());
        assertEquals(FlightGrid.TILES,window.right);
        window.clean();
        window.changed(-15,-3);
        window.changed(-14,-5);
        window.changed(-14,-4+FlightGrid.TILES);
        window.changed(-14+FlightGrid.TILES,-4);
        assertFalse(window.dirty());
        window.changed(-10,0);
        window.changed(-11,2);
        window.move(-14,-4);
        assertEquals(3,window.left);
        assertEquals(4,window.top);
        assertEquals(5,window.right);
        assertEquals(7,window.bottom);
        window.move(-13,-4);
        assertEquals(0,window.left);
        assertEquals(0,window.top);
        assertEquals(FlightGrid.TILES,window.bottom);
    }

    @Test void nestedRingsShareTheSameVertexLattice() {
        int previous = 0;
        for (int i=1;i<=FlightGrid.HALF;i++) {
            int value = FlightGrid.offset(i);
            assertEquals(-value, FlightGrid.offset(-i));
            assertEquals(0,value%8);
            assertEquals(i<=40 ? 8 : i<=56 ? 16 : 32,value-previous);
            previous = value;
        }
        assertTrue(previous > 1830 + 32);
    }
}
