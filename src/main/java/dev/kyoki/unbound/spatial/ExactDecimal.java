package dev.kyoki.unbound.spatial;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.Writer;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;

/** Exact floor plus sparse runs of fractional decimal digits. Run positions are exact integers. */
public final class ExactDecimal extends Number implements Comparable<ExactDecimal> {
    private static final long serialVersionUID = 1L;
    public static final ExactDecimal ZERO = new ExactDecimal(ExactInteger.ZERO, List.of());
    public static final ExactDecimal ONE = new ExactDecimal(ExactInteger.ONE, List.of());
    public static final ExactDecimal TEN = new ExactDecimal(ExactInteger.TEN, List.of());
    private static final ExactInteger IONE = ExactInteger.ONE;
    private final ExactInteger integer;
    private final List<Run> runs;
    /** Exact paged rational fallback for general arithmetic, including nonterminating quotients. */
    private final Rational rational;

    record Run(ExactInteger start, ExactInteger end, int digit) { }
    record Rational(ExactInteger numerator, ExactInteger denominator) { }

    List<Run> digitRuns() { return runs; }
    Rational explicitRatio() { return rational; }

    // Parsing, validated reads, translations and forward long division preserve
    // order. Multiplication coalesces in reverse and reverses once before freezing.
    private record OrderedRuns(List<Run> values) {
        OrderedRuns { values = List.copyOf(values); }
    }

    private ExactDecimal(ExactInteger integer, List<Run> runs) {
        this(integer, new OrderedRuns(canonical(runs)));
    }

    private ExactDecimal(ExactInteger integer, OrderedRuns runs) {
        this.integer = integer;
        this.runs = runs.values();
        this.rational = null;
    }
    private ExactDecimal(Rational rational) {
        if (rational.denominator.signum() == 0) throw new ArithmeticException("Division by zero");
        if (rational.denominator.signum() < 0) rational = new Rational(rational.numerator.negate(), rational.denominator.negate());
        ExactInteger common = gcd(rational.numerator.abs(), rational.denominator);
        this.rational = new Rational(rational.numerator.divide(common), rational.denominator.divide(common));
        var qr = this.rational.numerator.divideAndRemainder(this.rational.denominator);
        integer = qr[1].signum() < 0 ? qr[0].subtract(IONE) : qr[0];
        runs = List.of();
    }
    private ExactDecimal(ExactDecimal value) { integer=value.integer; runs=value.runs; rational=value.rational; }
    public ExactDecimal(String value) { this(parse(value)); }
    /** As with new BigDecimal(double), retain the exact binary floating-point value. */
    public ExactDecimal(double value) { this(of(value)); }
    public ExactDecimal(ExactInteger value) { this(value, List.of()); }
    public ExactDecimal(ExactInteger unscaled, int scale) { this(of(unscaled).scaleByPowerOfTen(ExactInteger.of(scale).negate())); }
    public static ExactDecimal of(ExactInteger value) { return value.signum()==0 ? ZERO : new ExactDecimal(value,List.of()); }
    public static ExactDecimal of(BigInteger value) { return of(ExactInteger.of(value)); }
    public static ExactDecimal of(long value) { return of(ExactInteger.of(value)); }
    public static ExactDecimal valueOf(long value) { return of(value); }
    public static ExactDecimal valueOf(double value) { return parse(Double.toString(value)); }
    public static ExactDecimal of(BigDecimal value) { return parse(value.toString()); }
    public static ExactDecimal of(double value) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException("Non-finite decimal");
        return of(new BigDecimal(value));
    }
    public static ExactDecimal parse(String value) {
        Objects.requireNonNull(value);
        if (value.contains(TreeAddress.NAME)) return of(ExactInteger.parse(value));
        int e = Math.max(value.indexOf('e'),value.indexOf('E'));
        // Compact symbolic exponents use the same exact integer grammar as logical commands.
        if (e >= 0 && (value.substring(e+1).indexOf('^')>=0 || value.substring(e+1).indexOf('(')>=0))
            return parse(value.substring(0,e)).scaleByPowerOfTen(ExactInteger.parse(value.substring(e+1)));
        try { return parse(new StringReader(value.trim())); }
        catch (IOException impossible) { throw new AssertionError(impossible); }
    }
    public static ExactDecimal parse(Reader input) throws IOException {
        int c=input.read(), sign=1;
        if(c=='-'||c=='+'){if(c=='-')sign=-1;c=input.read();}
        ExactInteger whole=ExactInteger.ZERO, position=IONE;
        var fraction=new ArrayList<Run>();
        boolean point=false, any=false;
        while(c!=-1 && c!='e' && c!='E') {
            if(c=='.'&&!point){point=true;c=input.read();continue;}
            if(c<'0'||c>'9')throw new NumberFormatException("Invalid decimal digit");
            any=true;int digit=c-'0';
            if (point) {
                var next = position.add(IONE);
                append(fraction, position, next, digit);
                position = next;
            } else whole=whole.multiply(ExactInteger.TEN).add(ExactInteger.of(digit));
            c=input.read();
        }
        if(!any)throw new NumberFormatException("Empty decimal");
        ExactDecimal result=new ExactDecimal(whole, new OrderedRuns(fraction));
        if(c!=-1) {
            c=input.read();int exponentSign=1;
            if(c=='-'||c=='+'){if(c=='-')exponentSign=-1;c=input.read();}
            ExactInteger exponent=ExactInteger.ZERO;boolean digits=false;
            while(c!=-1){if(c<'0'||c>'9')throw new NumberFormatException("Invalid decimal exponent");exponent=exponent.multiply(ExactInteger.TEN).add(ExactInteger.of(c-'0'));digits=true;c=input.read();}
            if(!digits)throw new NumberFormatException("Empty decimal exponent");
            result=result.scaleByPowerOfTen(exponentSign<0?exponent.negate():exponent);
        }
        return sign<0?result.negate():result;
    }

    public ExactInteger floor() { return integer; }
    public ExactInteger toBigIntegerExact() {
        if(rational!=null && rational.numerator.remainder(rational.denominator).signum()!=0 || rational==null&&!runs.isEmpty())
            throw new ArithmeticException("Decimal has a fractional part");
        return integer;
    }
    public int signum() { return rational!=null?rational.numerator.signum():integer.signum()!=0?integer.signum():runs.isEmpty()?0:1; }
    public ExactDecimal min(ExactDecimal other) { return compareTo(other)<=0?this:other; }
    public ExactDecimal max(ExactDecimal other) { return compareTo(other)>=0?this:other; }
    public ExactDecimal abs() { return signum()<0?negate():this; }
    public ExactDecimal negate() { return rational!=null?new ExactDecimal(new Rational(rational.numerator.negate(),rational.denominator)):ZERO.subtract(this); }
    public ExactDecimal add(ExactDecimal other) { return combine(other,1); }
    public ExactDecimal subtract(ExactDecimal other) { return combine(other,-1); }
    public ExactDecimal add(BigDecimal other) { return add(of(other)); }
    public ExactDecimal subtract(BigDecimal other) { return subtract(of(other)); }
    private ExactDecimal combine(ExactDecimal other,int sign) {
        if(rational!=null||other.rational!=null) {
            Rational a=ratio(),b=other.ratio();
            return rational(a.numerator.multiply(b.denominator).add(b.numerator.multiply(a.denominator).multiply(ExactInteger.of(sign))),a.denominator.multiply(b.denominator));
        }
        // Integer translation cannot move a decimal point or change a fractional run.
        if (other.runs.isEmpty()) {
            var whole = sign > 0 ? integer.add(other.integer) : integer.subtract(other.integer);
            return new ExactDecimal(whole, new OrderedRuns(runs));
        }
        if (sign > 0 && runs.isEmpty()) return new ExactDecimal(integer.add(other.integer), new OrderedRuns(other.runs));
        var boundaries=boundaries(this,other);var points=new ArrayList<>(boundaries);var out=new ArrayList<Run>();int carry=0;
        for(int i=points.size()-2;i>=0;i--) {
            ExactInteger start=points.get(i),end=points.get(i+1),last=end.subtract(IONE);
            int a=digit(start),b=other.digit(start),sum=a+sign*b+carry;
            append(out,last,end,Math.floorMod(sum,10));carry=Math.floorDiv(sum,10);
            if(last.compareTo(start)>0){sum=a+sign*b+carry;append(out,start,last,Math.floorMod(sum,10));carry=Math.floorDiv(sum,10);}
        }
        return new ExactDecimal(integer.add(other.integer.multiply(ExactInteger.of(sign))).add(ExactInteger.of(carry)),out);
    }

    public ExactDecimal multiplySmall(int factor) {
        if(factor==0||signum()==0)return ZERO;
        if(rational!=null)return rational(rational.numerator.multiply(ExactInteger.of(factor)),rational.denominator);
        // Multiply from the least significant digit. Use the same cursor at
        // adjacent spans, including any implicit zero gap between stored runs.
        var out = new ArrayList<Run>(runs.size());
        long carry = 0;
        ExactInteger cursor = runs.isEmpty() ? IONE : runs.get(runs.size() - 1).end;
        for (int i = runs.size() - 1; i >= 0; i--) {
            Run run = runs.get(i);
            if (cursor.compareTo(run.end) > 0) {
                if (carry != 0) carry = multiplySpan(out, run.end, cursor, 0, carry);
                cursor = run.end;
            }
            carry = multiplySpan(out, run.start, cursor, (long)run.digit * factor, carry);
            cursor = run.start;
        }
        if (carry != 0 && cursor.compareTo(IONE) > 0)
            carry = multiplySpan(out, IONE, cursor, 0, carry);
        java.util.Collections.reverse(out);
        var whole = integer.multiply(ExactInteger.of(factor)).add(ExactInteger.of(carry));
        return new ExactDecimal(whole, new OrderedRuns(out));
    }

    private static long multiplySpan(List<Run> out, ExactInteger start, ExactInteger end, long product, long carry) {
        do {
            // A negative factor borrows from the next position to the left.
            // The carry is bounded by the factor's magnitude, even at MIN_VALUE.
            long value = product + carry;
            long next = Math.floorDiv(value, 10);
            int digit = (int)(value - 10 * next);
            // If the carry repeats, the rest of this constant span emits the same digit.
            var before = next == carry || ExactInteger.knownAdjacentDigits(start, end)
                    ? start : end.subtract(IONE);
            append(out, before, end, digit);
            end = before;
            carry = next;
        } while (end.compareTo(start) > 0);
        return carry;
    }

    public ExactDecimal divideSmall(int divisor) {
        if(divisor==0)throw new ArithmeticException("Division by zero");
        if(divisor==Integer.MIN_VALUE)return divideSmall(1<<30).divideSmall(-2);
        if(divisor<0)return divideSmall(-divisor).negate();
        if(rational!=null)return rational(rational.numerator,rational.denominator.multiply(ExactInteger.of(divisor)));
        int remaining=divisor;while(remaining%2==0)remaining/=2;while(remaining%5==0)remaining/=5;
        if(remaining!=1){Rational value=ratio();return rational(value.numerator,value.denominator.multiply(ExactInteger.of(divisor)));}
        var qr = integer.floorDivRem(divisor);
        return divideTerminating(divisor, qr[0], qr[1].longValueExact());
    }

    /** (whole + this) / 8 for a block remainder and a canonical axis fraction. */
    ExactDecimal eighthWithRemainder(int whole) {
        if (whole < 0 || whole >= 8 || integer.signum() != 0)
            throw new IllegalArgumentException("Expected an eighth and a unit fraction");
        if (rational != null) return of(whole).add(this).divideSmall(8);
        // The whole quotient is already known. Start the scan with the three low bits.
        return divideTerminating(8, ExactInteger.ZERO, whole);
    }

    private ExactDecimal divideTerminating(int divisor, ExactInteger quotient, long remainder) {
        // Long division consumes one ordered stream. Advance through implicit
        // zeros before each run and retain the same cursor across boundaries.
        var out = new ArrayList<Run>(Math.max(4, runs.size()));
        ExactInteger cursor = IONE;
        for (int index = 0; index < runs.size();) {
            Run run = runs.get(index);
            boolean gap = cursor.compareTo(run.start) < 0;
            ExactInteger end = gap ? run.start : run.end;
            int digit = gap ? 0 : run.digit;
            if (!gap) index++;
            do {
                long value = remainder * 10 + digit;
                long next = value % divisor;
                // An unchanged remainder repeats the same output for the
                // entire constant input span, even across a sparse gap.
                ExactInteger after = next == remainder || ExactInteger.knownAdjacentDigits(cursor, end)
                        ? end : cursor.add(IONE);
                append(out, cursor, after, (int)(value / divisor));
                cursor = after;
                remainder = next;
            } while (cursor.compareTo(end) < 0);
        }
        while (remainder != 0) {
            long value = remainder * 10;
            var after = cursor.add(IONE);
            append(out, cursor, after, (int)(value / divisor));
            cursor = after;
            remainder = value % divisor;
        }
        return new ExactDecimal(quotient, new OrderedRuns(out));
    }
    public ExactDecimal multiply(ExactDecimal other) {
        if(signum()==0||other.signum()==0)return ZERO;
        if(other.rational==null&&other.runs.isEmpty())try{return multiplySmall(other.integer.intValueExact());}catch(ArithmeticException ignored){}
        if(rational==null&&runs.isEmpty())try{return other.multiplySmall(integer.intValueExact());}catch(ArithmeticException ignored){}
        var small=other.smallRatio();if(small!=null)return multiplySmall(small[0]).divideSmall(small[1]);
        small=smallRatio();if(small!=null)return other.multiplySmall(small[0]).divideSmall(small[1]);
        if(rational==null&&other.rational==null&&integer.signum()==0&&other.integer.signum()==0&&pointRuns()&&other.pointRuns()) {
            ExactDecimal result=ZERO;
            for(var a:runs)for(var b:other.runs)result=result.add(of((long)a.digit*b.digit).scaleByPowerOfTen(a.start.add(b.start).negate()));
            return result;
        }
        Rational a=ratio(),b=other.ratio();return rational(a.numerator.multiply(b.numerator),a.denominator.multiply(b.denominator));
    }
    public ExactDecimal divide(ExactDecimal other) {
        if(other.signum()==0)throw new ArithmeticException("Division by zero");
        if(compareTo(other)==0)return ONE;
        if(other.rational==null&&other.runs.isEmpty())try{return divideSmall(other.integer.intValueExact());}catch(ArithmeticException ignored){}
        var small=other.smallRatio();if(small!=null)return multiplySmall(small[1]).divideSmall(small[0]);
        Rational a=ratio(),b=other.ratio();return rational(a.numerator.multiply(b.denominator),a.denominator.multiply(b.numerator));
    }
    public ExactDecimal multiply(BigDecimal other){return multiply(of(other));}
    public ExactDecimal divide(BigDecimal other){return divide(of(other));}
    private boolean pointRuns(){for(var run:runs)if(!run.end.subtract(run.start).equals(IONE))return false;return true;}
    private int[] smallRatio() {
        if(rational!=null)return null;
        if(scaleExact().compareTo(ExactInteger.of(8))>0)return null;
        try {
            BigDecimal value=toBigDecimalExact();BigInteger n=value.unscaledValue(),d=BigInteger.TEN.pow(Math.max(0,value.scale()));
            BigInteger common=n.abs().gcd(d);return new int[]{n.divide(common).intValueExact(),d.divide(common).intValueExact()};
        }catch(ArithmeticException notSmall){return null;}
    }

    public ExactDecimal scaleByPowerOfTen(ExactInteger exponent) {
        if(exponent.isNamed())throw new ArithmeticException("Decimal exponents require concrete digits");
        if(exponent.signum()==0||signum()==0)return this;
        if(signum()<0)return negate().scaleByPowerOfTen(exponent).negate();
        if(rational!=null)return exponent.signum()>0?rational(rational.numerator.multiply(ExactInteger.TEN.pow(exponent)),rational.denominator):rational(rational.numerator,rational.denominator.multiply(ExactInteger.TEN.pow(exponent.negate())));
        if(integer.isNamed()&&exponent.signum()<0) {
            Rational value=ratio();
            return rational(value.numerator,value.denominator.multiply(ExactInteger.TEN.pow(exponent.negate())));
        }
        // Decimal fractions shift by exact run positions; enormous zero spans are never materialized.
        if(exponent.signum()<0) {
            ExactInteger shift=exponent.negate();var out=new ArrayList<Run>();
            for(var run:runs)append(out,run.start.add(shift),run.end.add(shift),run.digit);
            if(integer.signum()!=0) {
                // Stream the finite significant integer digits. Sparse binary integers remain symbolic
                // until an operation actually requests their (potentially noncompact) decimal expansion.
                ExactInteger n=integer,position=shift;
                while(n.signum()!=0){var qr=n.divideAndRemainder(ExactInteger.TEN);append(out,position,position.add(IONE),qr[1].intValueExact());n=qr[0];position=position.subtract(IONE);}
            }
            ExactInteger whole=ExactInteger.ZERO;var fraction=new ArrayList<Run>();
            for(var run:canonical(out)) {
                if(run.start.signum()<=0){ExactInteger end=run.end.min(IONE);whole=whole.add(runInteger(run.start,end,run.digit));if(run.end.compareTo(IONE)>0)append(fraction,IONE,run.end,run.digit);}
                else append(fraction,run.start,run.end,run.digit);
            }
            return new ExactDecimal(whole,fraction);
        }
        ExactInteger whole=integer.signum()==0?ExactInteger.ZERO:integer.multiply(ExactInteger.TEN.pow(exponent));var fraction=new ArrayList<Run>();
        for(var run:runs){ExactInteger start=run.start.subtract(exponent),end=run.end.subtract(exponent);if(start.signum()<=0)whole=whole.add(runInteger(start,end.min(IONE),run.digit));if(end.compareTo(IONE)>0)append(fraction,start.max(IONE),end,run.digit);}
        return new ExactDecimal(whole,fraction);
    }
    private static ExactInteger runInteger(ExactInteger start,ExactInteger end,int digit) {
        if(start.compareTo(end)>=0)return ExactInteger.ZERO;
        ExactInteger length=end.subtract(start),nines=ExactInteger.TEN.pow(length).subtract(IONE).divide(ExactInteger.of(9));
        return nines.multiply(ExactInteger.of(digit)).multiply(ExactInteger.TEN.pow(IONE.subtract(end)));
    }
    public ExactDecimal stripTrailingZeros(){return this;}
    public ExactInteger scaleExact(){if(rational!=null)return terminatingScale(rational.denominator);return runs.isEmpty()?ExactInteger.ZERO:runs.get(runs.size()-1).end.subtract(IONE);}
    public int scale(){return scaleExact().intValueExact();}
    public ExactInteger unscaledValue(){return scaleByPowerOfTen(scaleExact()).toBigIntegerExact();}
    public ExactDecimal setScale(int scale,RoundingMode rounding) {
        if(scale<0){ExactDecimal shifted=this;for(int i=0;i>scale;i--)shifted=shifted.divideSmall(10);shifted=shifted.setScale(0,rounding);for(int i=0;i>scale;i--)shifted=shifted.multiplySmall(10);return shifted;}
        if(rational!=null){Rational value=ratio();ExactInteger power=ExactInteger.TEN.pow(scale);var qr=value.numerator.multiply(power).divideAndRemainder(value.denominator);ExactInteger q=roundedQuotient(qr[0],qr[1],value.denominator,rounding);return of(q).scaleByPowerOfTen(ExactInteger.of(scale).negate());}
        ExactInteger end=ExactInteger.of((long)scale+1);var kept=new ArrayList<Run>();
        for(var run:runs)if(run.start.compareTo(end)<0)append(kept,run.start,run.end.min(end),run.digit);
        ExactDecimal truncated=new ExactDecimal(integer,kept),discarded=subtract(truncated);
        if(discarded.signum()==0)return this;
        boolean up=switch(rounding){case FLOOR->false;case CEILING->true;case DOWN->signum()<0;case UP->signum()>0;case UNNECESSARY->throw new ArithmeticException("Rounding necessary");default->{ExactDecimal half=new ExactDecimal(ExactInteger.ZERO,List.of(new Run(end,end.add(IONE),5)));int cmp=discarded.compareTo(half);yield cmp>0||cmp==0&&(rounding==RoundingMode.HALF_UP?signum()>0:rounding==RoundingMode.HALF_DOWN?signum()<0:truncated.scaleByPowerOfTen(ExactInteger.of(scale)).integer.chartOffset().testBit(0));}};
        return up?truncated.add(of(IONE).scaleByPowerOfTen(ExactInteger.of(scale).negate())):truncated;
    }
    private static ExactInteger roundedQuotient(ExactInteger q,ExactInteger remainder,ExactInteger denominator,RoundingMode mode) {
        if(remainder.signum()==0)return q;
        int sign=remainder.signum(),half=remainder.abs().multiply(ExactInteger.TWO).compareTo(denominator);
        boolean add=switch(mode){case DOWN->false;case UP->true;case FLOOR->sign<0;case CEILING->sign>0;case UNNECESSARY->throw new ArithmeticException("Rounding necessary");case HALF_UP->half>=0;case HALF_DOWN->half>0;case HALF_EVEN->half>0||half==0&&q.chartOffset().testBit(0);};
        return add?q.add(ExactInteger.of(sign)):q;
    }

    /** Truncate toward zero into a caller-selected bounded native direction grid. */
    public int ratioScaledTo(ExactDecimal positiveDenominator,int scale) {
        if(positiveDenominator.signum()<=0||scale<0)throw new IllegalArgumentException("Positive denominator and nonnegative scale required");
        ExactDecimal value=abs();if(value.compareTo(positiveDenominator)>0)throw new IllegalArgumentException("Ratio outside native unit interval");
        ExactDecimal numerator=value.multiplySmall(scale);long lo=0,hi=(long)scale+1;
        while(hi-lo>1){long mid=(lo+hi)>>>1;if(numerator.compareTo(positiveDenominator.multiplySmall((int)mid))>=0)lo=mid;else hi=mid;}
        return signum()<0?-(int)lo:(int)lo;
    }

    @Override public int compareTo(ExactDecimal other) {
        if(this==other)return 0;int whole=integer.compareTo(other.integer);if(whole!=0)return whole;
        if(rational!=null&&other.rational==null)return compareRationalFinite(other);
        if(rational==null&&other.rational!=null)return -other.compareRationalFinite(this);
        if(rational!=null){Rational a=ratio(),b=other.ratio();return a.numerator.multiply(b.denominator).compareTo(b.numerator.multiply(a.denominator));}
        // Canonical nonzero runs are ordered and adjacent equal digits are merged.
        // At a shorter run's exclusive end its next digit is different or zero.
        if (runs == other.runs) return 0;
        for (int i = 0, n = Math.min(runs.size(), other.runs.size()); i < n; i++) {
            Run a = runs.get(i), b = other.runs.get(i);
            int first = b.start.compareTo(a.start);
            if (first != 0) return first;
            if (a.digit != b.digit) return Integer.compare(a.digit, b.digit);
            int last = a.end.compareTo(b.end);
            if (last < 0) return Integer.compare(digit(a.end), b.digit);
            if (last > 0) return Integer.compare(a.digit, other.digit(b.end));
        }
        return Integer.compare(runs.size(), other.runs.size());
    }
    private int compareRationalFinite(ExactDecimal finite) {
        ExactInteger remainder=rational.numerator.subtract(integer.multiply(rational.denominator));
        var points=new ArrayList<>(boundaries(finite));
        for(int i=0;i<points.size()-1;i++) {
            ExactInteger cursor=points.get(i),end=points.get(i+1);int wanted=finite.digit(cursor);
            while(cursor.compareTo(end)<0) {
                var qr=remainder.multiply(ExactInteger.TEN).divideAndRemainder(rational.denominator);
                int comparison=Integer.compare(qr[0].intValueExact(),wanted);if(comparison!=0)return comparison;
                if(qr[1].equals(remainder))break;
                remainder=qr[1];cursor=cursor.add(IONE);
            }
        }
        return remainder.signum();
    }
    public int compareTo(BigDecimal other){return compareTo(of(other));}
    @Override public boolean equals(Object other){return this==other||other instanceof ExactDecimal value&&compareTo(value)==0;}
    @Override public int hashCode(){return integer.hashCode();}
    @Override public int intValue(){return setScale(0,RoundingMode.DOWN).integer.intValueExact();}
    @Override public long longValue(){return setScale(0,RoundingMode.DOWN).integer.longValueExact();}
    public int intValueExact(){return toBigIntegerExact().intValueExact();}
    public long longValueExact(){return toBigIntegerExact().longValueExact();}
    @Override public float floatValue(){return (float)doubleValue();}
    @Override public double doubleValue() {
        if(rational!=null)return rationalDouble();
        int whole=integer.intValueExact();
        boolean finitePrefix=scaleExact().compareTo(ExactInteger.of(1100))<=0;
        int places=finitePrefix?scaleExact().intValueExact():1100;
        BigDecimal prefix=BigDecimal.valueOf(whole).add(new BigDecimal(fractionPrefix(places),places));
        double candidate=prefix.doubleValue(); /* UNBOUND-ALLOW: checked native-local integer above; prefix has at most1100 fractional digits */ if(!Double.isFinite(candidate))throw new ArithmeticException("Project a bounded native-local decimal");
        if(finitePrefix)return candidate;
        double up=Math.nextUp(candidate),down=Math.nextDown(candidate);
        if(Double.isFinite(up)) {
            ExactDecimal midpoint=of(new BigDecimal(candidate).add(new BigDecimal(up)).divide(BigDecimal.valueOf(2)));
            int cmp=compareTo(midpoint);if(cmp>0||cmp==0&&(Double.doubleToRawLongBits(candidate)&1)!=0)candidate=up;
        }
        if(Double.isFinite(down)) {
            ExactDecimal midpoint=of(new BigDecimal(candidate).add(new BigDecimal(down)).divide(BigDecimal.valueOf(2)));
            int cmp=compareTo(midpoint);if(cmp<0||cmp==0&&(Double.doubleToRawLongBits(candidate)&1)!=0)candidate=down;
        }
        return candidate;
    }
    private double rationalDouble() {
        // A bounded 1100-digit quotient provides the same midpoint guard as a finite run expansion.
        ExactDecimal prefix=setScale(1100,RoundingMode.FLOOR);double candidate=prefix.doubleValue(); // UNBOUND-ALLOW: finite prefix calls the checked native-local adapter above
        double up=Math.nextUp(candidate),down=Math.nextDown(candidate);
        if(Double.isFinite(up)){int cmp=compareTo(of(new BigDecimal(candidate).add(new BigDecimal(up)).divide(BigDecimal.valueOf(2))));if(cmp>0||cmp==0&&(Double.doubleToRawLongBits(candidate)&1)!=0)return up;}
        if(Double.isFinite(down)){int cmp=compareTo(of(new BigDecimal(candidate).add(new BigDecimal(down)).divide(BigDecimal.valueOf(2))));if(cmp<0||cmp==0&&(Double.doubleToRawLongBits(candidate)&1)!=0)return down;}
        return candidate;
    }
    private BigInteger fractionPrefix(int places) {
        if(places==0)return BigInteger.ZERO;
        var text=new StringBuilder(places);for(int i=1;i<=places;i++)text.append((char)('0'+digit(ExactInteger.of(i))));return new BigInteger(text.toString());
    }
    public BigDecimal toBigDecimalExact() {
        if(rational!=null)return new BigDecimal(rational.numerator.toBigIntegerExact()).divide(new BigDecimal(rational.denominator.toBigIntegerExact()));
        int scale=scale();return new BigDecimal(integer.toBigIntegerExact()).add(new BigDecimal(fractionPrefix(scale),scale));
    }
    public String toPlainString(){return toBigDecimalExact().toPlainString();}
    public String summary(int maxChars) {
        if(maxChars<=0)return "";
        String result;
        if(rational!=null)result="("+rational.numerator.summary(Math.max(1,maxChars/2))+"/"+rational.denominator.summary(Math.max(1,maxChars/2))+")";
        else if(runs.isEmpty())return integer.summary(maxChars);
        else if(integer.isNamed()) {
            String origin=integer.chartLabel(maxChars);
            ExactDecimal offset=new ExactDecimal(integer.chartOffset(),runs);
            result=origin+(offset.signum()>0?"+":"")+offset.summary(Math.max(1,maxChars-origin.length()));
        }
        else if(scaleExact().compareTo(ExactInteger.of(Math.min(maxChars,120)))<=0&&integer.bitLength().compareTo(ExactInteger.of(maxChars*4L))<=0)result=toBigDecimalExact().toPlainString();
        else result=integer.summary(Math.max(1,maxChars/2))+"+fraction[scale="+scaleExact().summary(Math.max(1,maxChars/3))+"]";
        return result.length()<=maxChars?result:result.substring(0,Math.max(0,maxChars-1))+"…";
    }
    @Override public String toString(){return summary(256);}

    /** Text export uses exact decimals, reduced fractions, or named origins with exact offsets. */
    public void writeExactText(Writer out) throws IOException {
        if (rational != null) {
            rational.numerator.writeExactText(out);
            out.write('/');
            rational.denominator.writeExactText(out);
        } else if (integer.isNamed()) {
            integer.writeChartOrigin(out);
            var offset = new ExactDecimal(integer.chartOffset(), runs);
            if (offset.signum() > 0) out.write('+');
            if (offset.signum() != 0) offset.writeExactText(out);
        } else {
            if (signum() < 0) out.write('-');
            var magnitude = abs();
            magnitude.integer.writeExactText(out);
            if (magnitude.runs.isEmpty()) return;
            out.write('.');
            var at = IONE;
            for (var run : magnitude.runs) {
                ExactInteger.writeDigits(out, '0', run.start.subtract(at));
                ExactInteger.writeDigits(out, (char)('0' + run.digit), run.end.subtract(run.start));
                at = run.end;
            }
        }
    }

    public ExactInteger textSizeBound() {
        return rational != null ? rational.numerator.textSizeBound().add(rational.denominator.textSizeBound()).add(IONE)
                : integer.textSizeBound().add(scaleExact()).add(ExactInteger.of(4));
    }

    public ExactInteger minimumTextSize() {
        return rational != null ? rational.numerator.minimumTextSize().add(rational.denominator.minimumTextSize())
                : integer.minimumTextSize().add(scaleExact());
    }

    public void writeTo(DataOutput out)throws IOException {
        out.writeByte(rational==null?0:1);
        if(rational!=null){rational.numerator.writeTo(out);rational.denominator.writeTo(out);return;}
        integer.writeTo(out);
        for(var run:runs){out.writeBoolean(true);run.start.writeTo(out);run.end.writeTo(out);out.writeByte(run.digit);}out.writeBoolean(false);
    }
    public static ExactDecimal readFrom(DataInput in)throws IOException {
        int kind=in.readUnsignedByte();if(kind==1){ExactInteger n=ExactInteger.readFrom(in),d=ExactInteger.readFrom(in);if(d.signum()<=0)throw new IOException("Invalid rational denominator");return rational(n,d);}
        if(kind!=0)throw new IOException("Unknown decimal tag");
        ExactInteger integer=ExactInteger.readFrom(in);var runs=new ArrayList<Run>();Run previous=null;
        while(in.readBoolean()) {
            var start = ExactInteger.readRunStart(in, previous == null ? null : previous.end);
            Run run = new Run(start, ExactInteger.readFrom(in), in.readUnsignedByte());
            if(run.start.isNamed()||run.end.isNamed()||run.start.signum()<=0||run.start.compareTo(run.end)>=0||run.digit<1||run.digit>9
                    ||previous!=null&&(previous.end.compareTo(run.start)>0||previous.end.equals(run.start)&&previous.digit==run.digit))throw new IOException("Noncanonical decimal run");
            runs.add(run);previous=run;
        }
        return new ExactDecimal(integer, new OrderedRuns(runs));
    }

    private Rational ratio() {
        if(rational!=null)return rational;
        ExactInteger scale=scaleExact(),denominator=ExactInteger.TEN.pow(scale),numerator=integer.multiply(denominator);
        for(var run:runs){ExactInteger count=run.end.subtract(run.start);ExactInteger digits=ExactInteger.TEN.pow(count).subtract(IONE).divide(ExactInteger.of(9)).multiply(ExactInteger.of(run.digit));numerator=numerator.add(digits.multiply(ExactInteger.TEN.pow(scale.add(IONE).subtract(run.end))));}
        return new Rational(numerator,denominator);
    }
    private static ExactDecimal rational(ExactInteger numerator,ExactInteger denominator) {
        if(denominator.signum()==0)throw new ArithmeticException("Division by zero");if(numerator.signum()==0)return ZERO;
        if(denominator.equals(IONE))return of(numerator);
        return new ExactDecimal(new Rational(numerator,denominator));
    }
    private static ExactInteger gcd(ExactInteger a,ExactInteger b){while(b.signum()!=0){ExactInteger next=a.remainder(b);a=b;b=next;}return a;}
    private static ExactInteger terminatingScale(ExactInteger denominator) {
        ExactInteger twos=denominator.getLowestSetBit();ExactInteger remaining=denominator.shiftRight(twos),fives=ExactInteger.ZERO;
        while(remaining.mod(ExactInteger.of(5)).signum()==0){remaining=remaining.divide(ExactInteger.of(5));fives=fives.add(IONE);}
        if(!remaining.equals(IONE))throw new ArithmeticException("Non-terminating decimal expansion");return twos.max(fives);
    }
    private int digit(ExactInteger position) {
        int low=0,high=runs.size()-1;
        while(low<=high){int middle=(low+high)>>>1;Run run=runs.get(middle);if(position.compareTo(run.start)<0)high=middle-1;else if(position.compareTo(run.end)>=0)low=middle+1;else return run.digit;}return 0;
    }
    private static TreeSet<ExactInteger> boundaries(ExactDecimal... values) {
        var points=new TreeSet<ExactInteger>();points.add(IONE);
        for(var value:values)for(var run:value.runs){points.add(run.start);points.add(run.end);}return points;
    }
    private static void append(List<Run> out,ExactInteger start,ExactInteger end,int digit) {
        if(digit==0||start.compareTo(end)>=0)return;
        if(!out.isEmpty()){
            var previous=out.get(out.size()-1);
            if(previous.digit==digit&&previous.end.equals(start)){out.set(out.size()-1,new Run(previous.start,end,digit));return;}
            if(previous.digit==digit&&end.equals(previous.start)){out.set(out.size()-1,new Run(start,previous.end,digit));return;}
        }
        out.add(new Run(start,end,digit));
    }
    private static List<Run> canonical(List<Run> input) {
        if(input.isEmpty())return List.of();var sorted=new ArrayList<>(input);sorted.sort(Comparator.comparing(Run::start));var out=new ArrayList<Run>();
        for(var run:sorted){if(run.digit==0||run.start.compareTo(run.end)>=0)continue;if(!out.isEmpty()){Run prior=out.get(out.size()-1);if(prior.end.compareTo(run.start)>0)throw new IllegalArgumentException("Overlapping decimal runs");if(prior.end.equals(run.start)&&prior.digit==run.digit){out.set(out.size()-1,new Run(prior.start,run.end,run.digit));continue;}}out.add(run);}return List.copyOf(out);
    }
}
