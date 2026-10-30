package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.util.math.Vec3d;
import org.junit.jupiter.api.Test;

class GenerationEntityGeometryTest {
    @Test void authoredFractionsHaveIdenticalBitsAfterEveryBoundedIntegerChartTranslation() {
        for(double local:new double[]{1.5734280153046711,3.6564686467754655,-1.5734280153046711,-3.6564686467754655,0.5,-0.5}) {
            double canonical=GenerationEntityGeometry.axis(local,0);
            for(int offset:new int[]{-29_999_900,-131072,-16416,0,16416,131072,29_999_900}) {
                double translated=GenerationEntityGeometry.axis(local,offset);
                assertEquals(Double.doubleToRawLongBits(canonical),Double.doubleToRawLongBits(translated-offset));
                assertEquals(Math.floor(local)+offset,Math.floor(translated));
                assertEquals(Math.rint(Math.scalb(translated,24)),Math.scalb(translated,24));
            }
        }
    }

    @Test void tiesAndVoxelFacesRetainTheAuthoredVoxelWithinOneLatticeUnit() {
        double step=GenerationEntityGeometry.STEP;
        for(double local:new double[]{0.5*step,1.5*step,-0.5*step,-1.5*step,Math.nextDown(1.0),Math.nextDown(0.0),
                Math.nextUp(0.0),Math.nextUp(-1.0),Math.nextDown(-1.0),1.0,-1.0}) {
            double result=GenerationEntityGeometry.axis(local,0);
            assertEquals(Math.floor(local),Math.floor(result));
            assertTrue(Math.abs(result-local)<=step);
            assertEquals(result,GenerationEntityGeometry.axis(result,0),"the selected geometry is idempotent");
        }
        assertEquals(0.0,GenerationEntityGeometry.axis(0.5*step,0));
        assertEquals(2*step,GenerationEntityGeometry.axis(1.5*step,0));
    }

    @Test void invalidOrUnboundedPrimitiveOffsetsFailBeforePublication() {
        for(double invalid:new double[]{Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY,0x1.0p25}) {
            assertThrows(IllegalArgumentException.class,()->GenerationEntityGeometry.axis(invalid,0));
            assertThrows(IllegalArgumentException.class,()->GenerationEntityGeometry.axis(0,invalid));
        }
        assertThrows(IllegalArgumentException.class,()->GenerationEntityGeometry.axis(0.25,0.5));
        assertThrows(IllegalArgumentException.class,()->GenerationEntityGeometry.axis(2,0x1.0p25-1));
    }

    @Test void ordinaryTemplatePlacementRetainsVanillasOriginalDoubleArithmetic() {
        var local=new Vec3d(1.5734280153046711,0,3.6564686467754655);
        assertFalse(EntityGeneration.active());
        assertEquals(local.add(16416,42,16480),GenerationEntityGeometry.translate(local,16416,42,16480));
        assertNotEquals(GenerationEntityGeometry.axis(local.x,16416),GenerationEntityGeometry.translate(local,16416,42,16480).x);
    }
}
