package dev.kyoki.unbound.spatial;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigInteger;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** P1.8: rebase planning is pure, exact arithmetic. Composition is associative and plan . inverse = identity. */
class RebasePlanAlgebraTest {
    private static final SpaceId SPACE = new SpaceId("minecraft:overworld");
    private static final int PLANS = 100_000;
    private static final int S = FrameConstants.SECTOR_BLOCKS;

    private static SimulationOrigin randomOrigin(Random random) {
        int bits = switch (random.nextInt(5)) { case 0 -> 0; case 1 -> 20; case 2 -> 100; case 3 -> 333; default -> 700; };
        BigInteger x = bits == 0 ? BigInteger.ZERO : new BigInteger(bits, random);
        BigInteger z = bits == 0 ? BigInteger.ZERO : new BigInteger(bits, random);
        return new SimulationOrigin(SPACE, random.nextBoolean() ? x : x.negate(), random.nextBoolean() ? z : z.negate());
    }

    private static RebasePlan randomPlan(Random random, SimulationOrigin from) {
        int sx = random.nextInt(9) - 4, sz = random.nextInt(9) - 4;
        if (sx == 0 && sz == 0) return RebasePlan.stationary(from);
        return new RebasePlan(from, from.shifted(sx * S, sz * S), sx * S, sz * S);
    }

    @Test void planThenInverseIsTheIdentityOverRandomPlans() {
        var random = new Random(0x52454241L);
        for (int i = 0; i < PLANS; i++) {
            var origin = randomOrigin(random);
            var plan = randomPlan(random, origin);
            assertEquals(RebasePlan.stationary(origin), plan.then(plan.inverse()));
            assertEquals(RebasePlan.stationary(plan.after()), plan.inverse().then(plan));
            assertEquals(plan, plan.inverse().inverse());
            assertEquals(plan.stationaryMember(), plan.inverse().stationaryMember());
        }
    }

    @Test void compositionIsAssociativeOverRandomChains() {
        var random = new Random(0x41535343L);
        int moving = 0, cancelling = 0;
        for (int i = 0; i < PLANS; i++) {
            var a = randomPlan(random, randomOrigin(random));
            var b = randomPlan(random, a.after());
            var c = randomPlan(random, b.after());
            var left = a.then(b).then(c);
            var right = a.then(b.then(c));
            assertEquals(left, right);
            assertEquals(a.before(), left.before());
            assertEquals(c.after(), left.after());
            assertEquals(a.deltaX() + b.deltaX() + c.deltaX(), left.deltaX());
            assertEquals(a.deltaZ() + b.deltaZ() + c.deltaZ(), left.deltaZ());
            if (left.stationaryMember()) cancelling++; else moving++;
        }
        assertTrue(moving > 1000 && cancelling > 100, "generator must exercise both outcomes: " + moving + "/" + cancelling);
    }

    @Test void stationaryPlanIsTheTwoSidedIdentityElement() {
        var random = new Random(0x4944454eL);
        for (int i = 0; i < 20_000; i++) {
            var plan = randomPlan(random, randomOrigin(random));
            assertEquals(plan, RebasePlan.stationary(plan.before()).then(plan));
            assertEquals(plan, plan.then(RebasePlan.stationary(plan.after())));
        }
    }

    @Test void compositionAgreesWithSequentialProjectionExactly() {
        var random = new Random(0x50524f4aL);
        for (int i = 0; i < 20_000; i++) {
            var a = randomPlan(random, randomOrigin(random));
            var b = randomPlan(random, a.after());
            var both = a.then(b);
            // Dyadic positions (k/1024) are exact in double, and deltas are small, so no rounding can hide a mistake.
            var p = new PhysicalPosition(random.nextInt(2_000_000) - 1_000_000 + random.nextInt(1024) / 1024.0, 64.25,
                    random.nextInt(2_000_000) - 1_000_000 + random.nextInt(1024) / 1024.0);
            var viaA = a.project(p);
            var viaB = b.project(viaA.physical());
            var direct = both.project(p);
            assertEquals(viaA.logical(), direct.logical());
            assertEquals(viaB.physical(), direct.physical());
            assertEquals(direct.logical(), both.after().toLogical(direct.physical()));
        }
    }

    @Test void mismatchedOrCrossSpaceOrNullChainsAreRefused() {
        var origin = SimulationOrigin.zero(SPACE);
        var plan = new RebasePlan(origin, origin.shifted(S, 0), S, 0);
        assertThrows(IllegalArgumentException.class, () -> plan.then(plan)); // plan ends at +S, starts at 0
        assertThrows(IllegalArgumentException.class, () -> plan.then(null));
        var other = SimulationOrigin.zero(new SpaceId("minecraft:the_end"));
        assertThrows(IllegalArgumentException.class, () -> plan.then(RebasePlan.stationary(other)));
        assertDoesNotThrow(() -> plan.then(plan.inverse()));
    }

    @Test void overflowingCompositionIsRefusedNotWrapped() {
        var origin = SimulationOrigin.zero(SPACE);
        int big = Integer.MAX_VALUE / S * S; // largest sector multiple that fits an int
        var first = new RebasePlan(origin, origin.shifted(big, 0), big, 0);
        var second = new RebasePlan(first.after(), first.after().shifted(big, 0), big, 0);
        assertThrows(IllegalArgumentException.class, () -> first.then(second));
    }
}
