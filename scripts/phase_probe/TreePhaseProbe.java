package dev.kyoki.unbound.spatial;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.math.BigInteger;
import java.util.function.IntFunction;

/** Standalone Java 17 diagnostic. Compile outside the production and GameTest source sets. */
public final class TreePhaseProbe {
    static final int COUNT = 2000, M = 3 << 20;
    static final int[] WIDTHS = {8,16,192,256,512,1536,2048,12288,131072,1048576};
    static final SpaceId WORLD = new SpaceId("test:phase");
    static final ThreadMXBean BEAN = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    static volatile Object sink;
    record Case(ExactInteger coordinate, int width, GridMath.Phase expected) {
        GridMath.Phase evaluate() { return GridMath.numericalPhase(coordinate, width); }
    }

    static void check(boolean valid, String name) {
        if (!valid) throw new AssertionError(name);
    }

    static void refuse(Runnable test, String reason) {
        try { test.run(); }
        catch (ArithmeticException | IllegalArgumentException failure) {
            check(failure.getMessage().contains(reason), failure.toString());
            return;
        }
        throw new AssertionError("expected refusal " + reason);
    }

    // This finite tower analogue is sufficient ONLY for these dyadic and 3*dyadic widths.
    static final BigInteger FINITE = BigInteger.ONE.shiftLeft(65538).subtract(BigInteger.ONE);
    static Case fixture(int width, int sign, int d, int k) {
        var block = TreeAddress.of(ExactInteger.of(sign), ExactInteger.of(d), ExactInteger.of(k));
        var n = FINITE.multiply(BigInteger.valueOf(sign)).add(BigInteger.valueOf((long)k*d));
        var parts = n.mod(BigInteger.valueOf((long)width*d)).divideAndRemainder(BigInteger.valueOf(d));
        var expected = new GridMath.Phase(parts[0].intValueExact(), ExactDecimal.of(parts[1]).divideSmall(d));
        return new Case(block, width, expected);
    }

    static void controls() {
        for (int k=0; k<=20; k++) for (int factor : new int[]{1,3}) {
            int w = factor << k;
            var m = BigInteger.valueOf(w);
            check(new GridResidues().tree(m).equals(FINITE.mod(m)), "divisor " + w);
        }
        for (int k=21; k<=29; k++) {
            var m = BigInteger.ONE.shiftLeft(k);
            check(new GridResidues().tree(m).equals(FINITE.mod(m)), "fallback " + k);
        }
        for (int sign : new int[]{1,-1}) for (int k : new int[]{-1,0,1,0,-1}) {
            var c = fixture(16, sign, 1, k);
            check(c.evaluate().block()==Math.floorMod(k-sign,16), "numerical step");
            check(GridMath.floorOffset(c.coordinate(),16)==Math.floorMod(k,16), "legacy step");
        }
        for (int w : new int[]{16,1536,1048576}) for (int sign : new int[]{1,-1}) {
            var c = fixture(w, sign, 8, 0);
            check(c.evaluate().equals(c.expected()), "lifted width " + w);
        }
        var half = ExactInteger.parse("TREE(3)/2");
        check(GridMath.numericalPhase(half,16).equals(new GridMath.Phase(15,ExactDecimal.parse("0.5"))),"half");
        check(GridMath.numericalPhase(half,ExactDecimal.parse("0.5"),16).equals(
                new GridMath.Phase(0,ExactDecimal.ZERO)), "residual carry");
        for (int width : new int[]{-1,0}) refuse(() -> GridMath.numericalPhase(half,width), "Nonpositive");
        refuse(() -> ExactInteger.parse("TREE(3)/2%1"),"whole-block");
        refuse(() -> ExactInteger.parse("TREE(3)/2%16"),"whole-block");
        refuse(() -> ExactInteger.parse("factorial(TREE(3))%16"),"Unresolved");
        refuse(() -> ExactInteger.parse("TREE(3)%(2^127-1)"),"budget");
        check(ExactInteger.parse("((TREE(3)+1)/8)%16").equals(ExactInteger.ZERO), "lift before divide");
        refuse(() -> ExactInteger.parse("(TREE(3)+1)/8"),"");
        check(ExactInteger.parse("TREE(3)%(10^20)").equals(ExactInteger.parse("94460301413731794943")), "suffix");
        check(ExactInteger.parse("(TREE(1)+TREE(2))%16").equals(ExactInteger.of(4)), "small cases");
        check(ExactInteger.parse("(TREE(3)+TREE(3)+TREE(4))%16").equals(ExactInteger.of(13)), "memoized");
        check(ExactInteger.parse("tower(2,3)%31").equals(ExactInteger.of(16)), "first occurrence trap");
        check(command().equals(GameplayPosition.blocks(WORLD,ExactInteger.of(15),ExactInteger.of(83),ExactInteger.ONE)), "dispatch args");

        // The outer width costs 21, the distinct periods 2+...+21=230. A nested
        // 2^n modulus needs n+1 more units even if the dividend is zero.
        for (int n : new int[]{261891,261892}) {
            var expression="(TREE(3)+TREE(4)-TREE(3)+(0%(2^"+n+")))%1048576";
            check(ExactInteger.parse(expression).equals(ExactInteger.of(1048575)), "accepted " + n);
        }
        refuse(() -> ExactInteger.parse("(TREE(3)+TREE(4)-TREE(3)+(0%(2^261893)))%1048576"),"budget");
        System.out.println("control checks passed");
    }

    // Arguments from GameplayTeleportGameTest. This times the parser, excluding Brigadier and travel.
    static GameplayPosition command() {
        return CoordinateText.parse(WORLD, "(TREE(3)-7)/8%16", "80+(graham(64)%8)", "-TREE(3)%16");
    }

    static void batches(String label, IntFunction<?> call) {
        for (int batch=-20; batch<15; batch++) {
            long before=BEAN.getCurrentThreadAllocatedBytes(), start=System.nanoTime();
            for (int i=0; i<COUNT; i++) sink=call.apply(i);
            long ns=System.nanoTime()-start, bytes=BEAN.getCurrentThreadAllocatedBytes()-before;
            System.out.println(label+","+batch+","+ns+","+bytes);
        }
    }

    public static void main(String[] args) {
        check(Runtime.version().feature()==17 && BEAN.isThreadAllocatedMemoryEnabled(),"Java 17 and allocation counters");
        long start=System.nanoTime();
        var first=command();
        System.out.println("first-command-ns="+(System.nanoTime()-start));
        sink=first;
        controls();
        for (boolean fallback : new boolean[]{false,true}) {
            var cases=new Case[COUNT];
            int hits=0;
            for (int i=0;i<COUNT;i++) {
                int w=fallback && i%10>0 ? 1 << (20+i%10) : WIDTHS[i%10];
                int d=1 << (i/20%4);
                var c=cases[i]=fixture(w, i/10%2==0?1:-1, d, 37*i%257-128);
                check(c.evaluate().equals(c.expected()), "signed case "+i);
                if (M%((long)w*d)==0) hits++;
            }
            check(hits==(fallback?200:1850), "eligible "+hits);
            System.out.println("checked="+COUNT+" eligible="+hits);
            if (args.length==0) batches(fallback?"fallback":"mix", i -> cases[i].evaluate());
        }
        if (args.length==0) batches("command", i -> command());
    }
}
