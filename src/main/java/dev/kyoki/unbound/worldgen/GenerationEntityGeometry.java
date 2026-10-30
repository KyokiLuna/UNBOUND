package dev.kyoki.unbound.worldgen;

import net.minecraft.util.math.Vec3d;

/** Fresh template entity geometry is selected before its frame-dependent integer translation. */
public final class GenerationEntityGeometry {
    static final int FRACTION_BITS=24;
    static final double STEP=0x1.0p-24;
    private static final double SCALE=0x1.0p24,BOUND=0x1.0p25;

    private GenerationEntityGeometry() { }

    public static Vec3d translate(Vec3d local,double x,double y,double z) {
        if(!EntityGeneration.active())return local.add(x,y,z);
        return new Vec3d(axis(local.x,x),axis(local.y,y),axis(local.z,z));
    }

    static double axis(double local,double offset) {
        if(!Double.isFinite(local)||!Double.isFinite(offset)||Math.abs(local)>=BOUND
                ||Math.abs(offset)>=BOUND||offset!=Math.rint(offset))
            throw new IllegalArgumentException("Template generation requires bounded local coordinates and an integer chart offset");
        double block=Math.floor(local);
        // Select the nearest lattice point in the original voxel. Near its upper face, ordinary
        // nearest rounding could otherwise put an authored entity into the following block.
        double selected=Math.max(block,Math.min(block+1.0-STEP,Math.rint(local*SCALE)/SCALE));
        double translated=selected+offset;
        if(Math.abs(translated)>=BOUND)
            throw new IllegalArgumentException("Generated template entity lies outside its finite chart");
        // |coordinate| < 2^25 and a 2^-24 lattice need at most 49 significant binary bits.
        // Native doubles provide 53, so this addition is exact throughout the +/-30M window
        // and the separately bounded private source halo. No logical coordinate is narrowed.
        return translated;
    }
}
