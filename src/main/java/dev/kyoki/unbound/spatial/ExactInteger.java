package dev.kyoki.unbound.spatial;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.math.BigInteger;
import java.util.HashMap;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.Objects;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.charset.StandardCharsets;

/**
 * Exact signed integer with bounded leaves and a canonical, shared binary radix tree.
 * A tree's bit count is another exact integer: neither coordinates nor page positions
 * are restricted to Java's array indexes. Uniform zero/one spans are never expanded.
 * Dense arithmetic is an optimization, not the authoritative representation's limit.
 */
public final class ExactInteger extends Number implements Comparable<ExactInteger> {
    private static final long serialVersionUID = 1L;
    private static final int DENSE_BITS = 4096;
    private static final int PAGE_BITS = 256;
    private static final int RADIX_DECIMAL_EXPONENT = 4096;
    private static final int FINITE_ARITHMETIC_BITS = 1 << 16;
    private static final BigInteger WORD_MASK = BigInteger.ONE.shiftLeft(Integer.SIZE).subtract(BigInteger.ONE);
    public static final ExactInteger ZERO = new ExactInteger(BigInteger.ZERO);
    public static final ExactInteger ONE = new ExactInteger(BigInteger.ONE);
    public static final ExactInteger TWO = new ExactInteger(BigInteger.TWO);
    public static final ExactInteger TEN = new ExactInteger(BigInteger.TEN);
    private static final ExactInteger PAGE_WIDTH = of(PAGE_BITS);
    private final BigInteger dense;
    private final Node tree;
    private final TreeAddress named;
    private final DecimalPower decimal;
    private final int sign;
    private volatile byte[] digest;
    private volatile byte[] numericDigest;
    private volatile ExactInteger decimalBitLength;
    private volatile DecimalPowerBinary.Head decimalHead;
    private volatile int wideHash;

    private ExactInteger(BigInteger dense) { this.dense=dense; tree=null; named=null; decimal=null; sign=dense.signum(); }
    private ExactInteger(int sign,Node tree) { dense=null; this.tree=tree; named=null; decimal=null; this.sign=sign; }
    ExactInteger(TreeAddress named) { dense=null; tree=null; this.named=named; decimal=null; sign=named.numerator().signum(); }
    private ExactInteger(DecimalPower decimal) {
        dense=null; tree=null; named=null; this.decimal=decimal; sign=decimal.signum();
    }

    private static ExactInteger fromDecimal(DecimalPower value) {
        if (value.isOrdinary()) return of(value.ordinaryValue());
        var terms = value.terms();
        if (terms.exponent().compareTo(BigInteger.valueOf(RADIX_DECIMAL_EXPONENT)) <= 0) {
            return of(terms.coefficient().multiply(BigInteger.TEN.pow(terms.exponent().intValueExact()))
                    .add(terms.offset()).divide(terms.denominator()));
        }
        return new ExactInteger(value);
    }
    public static ExactInteger of(long value) { return of(BigInteger.valueOf(value)); }
    public static ExactInteger valueOf(long value) { return of(value); }
    public static ExactInteger of(BigInteger value) {
        Objects.requireNonNull(value);
        if(value.getClass()!=BigInteger.class)throw new IllegalArgumentException("Integer adapter requires an immutable native BigInteger");
        if(value.signum()==0)return ZERO;
        if(value.abs().bitLength()<=DENSE_BITS)return new ExactInteger(value);
        return new ExactInteger(value.signum(),fromDense(value.abs(),of(value.abs().bitLength())));
    }
    public static ExactInteger pow2(ExactInteger exponent) {
        exponent.requireDigits();
        if(exponent.signum()<0)throw new ArithmeticException("Negative integer power");
        if (exponent.dense != null && exponent.dense.compareTo(BigInteger.valueOf(DENSE_BITS)) < 0) {
            return of(BigInteger.ONE.shiftLeft(exponent.intValueExact()));
        }
        ExactInteger length=exponent.add(ONE);
        return fromNode(1,point(length,exponent));
    }
    public static ExactInteger parse(String text) {
        String s=Objects.requireNonNull(text).trim();
        while(s.startsWith("(")&&matchingOuter(s))s=s.substring(1,s.length()-1).trim();
        if(s.isEmpty())throw new NumberFormatException("Empty integer");
        int operator = lastBinary(s, "+-");
        if (operator < 0) operator = lastBinary(s, "*/%");
        if (operator >= 0) {
            if (s.charAt(operator) == '%' && ResidueExpression.needsReduction(s.substring(0, operator)))
                return ResidueExpression.evaluate(s.substring(0, operator), parse(s.substring(operator + 1)));
            var left = parse(s.substring(0, operator));
            var right = parse(s.substring(operator + 1));
            return switch (s.charAt(operator)) {
                case '+' -> left.add(right);
                case '-' -> left.subtract(right);
                case '*' -> left.multiply(right);
                case '/' -> left.exactQuotient(right);
                case '%' -> left.mod(right);
                default -> throw new AssertionError();
            };
        }
        if(s.charAt(0)=='-')return parse(s.substring(1)).negate();
        if(s.charAt(0)=='+')return parse(s.substring(1));
        if(s.equals(TreeAddress.NAME))return TreeAddress.of(ONE,ONE,ZERO);
        int depth=0;
        for(int i=0;i<s.length();i++) {
            char c=s.charAt(i);if(c=='(')depth++;else if(c==')')depth--;
            else if(c=='^'&&depth==0)return parse(s.substring(0,i)).pow(parse(s.substring(i+1)));
        }
        if (s.startsWith("sqrt(") && matchingOuter(s.substring(4))) return parse(s.substring(5, s.length() - 1)).exactRoot();
        if (s.startsWith("isqrt(") && matchingOuter(s.substring(5))) return parse(s.substring(6, s.length() - 1)).sqrt();
        ExactInteger out=ZERO;
        // Stream-sized digit groups avoid a single BigInteger constructor/string-size contract.
        for(int at=0;at<s.length();) {
            int end=Math.min(at+9,s.length());int part=0;
            for(int i=at;i<end;i++){char c=s.charAt(i);if(c<'0'||c>'9')throw new NumberFormatException("Invalid integer digit");part=part*10+c-'0';}
            out=out.multiply(of(BigInteger.TEN.pow(end-at))).add(of(part));at=end;
        }
        return out;
    }

    static int lastBinary(String expression, String operators) {
        int depth = 0;
        for (int i = expression.length() - 1; i > 0; i--) {
            char value = expression.charAt(i);
            if (value == ')') depth++;
            else if (value == '(') depth--;
            else if (depth == 0 && operators.indexOf(value) >= 0) {
                int previous = i - 1;
                while (previous >= 0 && Character.isWhitespace(expression.charAt(previous))) previous--;
                if (previous >= 0 && "(+-*/%^".indexOf(expression.charAt(previous)) < 0) return i;
            }
        }
        return -1;
    }

    private ExactInteger exactQuotient(ExactInteger divisor) {
        var parts = divideAndRemainder(divisor);
        if (parts[1].signum() != 0) throw new ArithmeticException("Division requires an exact whole-block quotient");
        return parts[0];
    }

    private ExactInteger exactRoot() {
        if (decimal != null && decimal.terms().offset().signum() == 0)
            return fromDecimal(decimal.sqrtExact());
        if (isPowerOfTwo()) {
            ExactInteger exponent = getLowestSetBit();
            if (exponent.testBit(0)) throw new ArithmeticException("Square root is not an integer");
            return pow2(exponent.shiftRight(1));
        }
        ExactInteger root = sqrt();
        if (!root.multiply(root).equals(this)) throw new ArithmeticException("Square root is not an integer");
        return root;
    }
    public static ExactInteger parse(Reader input) throws IOException {
        ExactInteger out=ZERO;int sign=1,c=input.read();
        if(c=='-'||c=='+'){if(c=='-')sign=-1;c=input.read();}
        boolean any=false;
        while(c!=-1){if(c<'0'||c>'9')throw new NumberFormatException("Invalid streamed integer digit");out=out.multiply(TEN).add(of(c-'0'));any=true;c=input.read();}
        if(!any)throw new NumberFormatException("Empty integer");return sign<0?out.negate():out;
    }
    static boolean matchingOuter(String s){int n=0;for(int i=0;i<s.length();i++){if(s.charAt(i)=='(')n++;if(s.charAt(i)==')'&&--n==0&&i<s.length()-1)return false;}return n==0;}
    public int signum(){return sign;}
    public ExactInteger abs(){return sign<0?negate():this;}
    public ExactInteger negate(){
        if (decimal != null) return fromDecimal(decimal.negate());
        return sign==0?this:dense!=null?of(dense.negate()):named!=null?named.negate():new ExactInteger(-sign,tree);
    }
    public ExactInteger min(ExactInteger other){return compareTo(other)<=0?this:other;}
    public ExactInteger max(ExactInteger other){return compareTo(other)>=0?this:other;}
    public ExactInteger add(BigInteger other){return add(of(other));}
    public ExactInteger subtract(BigInteger other){return subtract(of(other));}
    public ExactInteger multiply(BigInteger other){return multiply(of(other));}
    public ExactInteger divide(BigInteger other){return divide(of(other));}
    public int compareTo(BigInteger other){return compareTo(of(other));}
    public ExactInteger add(ExactInteger other) {
        if(sign==0)return other;if(other.sign==0)return this;
        if(named!=null)return other.named==null?named.addOffset(other):named.add(other.named);
        if(other.named!=null)return other.named.addOffset(this);
        if (decimal != null || other.decimal != null) {
            var a = asDecimal();
            var b = other.asDecimal();
            if (a != null && b != null) {
                var sum = a.tryAdd(b);
                if (sum.isPresent()) return fromDecimal(sum.get());
            }
            return radix().add(other.radix());
        }
        if(dense!=null&&other.dense!=null)return of(dense.add(other.dense));
        if (tree != null && smallOffset(other.dense)) {
            var offset = sign > 0 ? other.dense : other.dense.negate();
            if (offset.signum() < 0) {
                // A bounded borrow from 2^k is the k-bit complement of |offset| - 1.
                // A radix magnitude exceeds the dense cutoff, so the result keeps its sign.
                var k = tree.length.subtract(ONE);
                if (tree.lowest().equals(k))
                    return fromNode(sign, extendOffset(k, offset.negate().subtract(BigInteger.ONE), true));
            }
            var adjusted = addOffset(tree, offset);
            if (adjusted.carry == 0) return fromNode(sign, adjusted.value);
        } else if (other.tree != null && smallOffset(dense)) {
            return other.add(this);
        }
        if(sign!=other.sign)return sign>0?subtractMagnitude(this,other.abs()):subtractMagnitude(other,abs());
        ExactInteger width=bitLength().max(other.bitLength()).add(ONE);
        Add result=addNodes(resize(magnitude(),width),resize(other.magnitude(),width),0,new HashMap<>());
        return fromNode(sign,result.value);
    }

    private static boolean smallOffset(BigInteger value) { return value != null && value.bitLength() <= Long.SIZE; }

    /** An ordinary coefficient fitting this fast path stays bounded by already available data. */
    private BigInteger finiteOperand() {
        if (dense != null) return dense;
        if (tree != null && tree.length.compareTo(of(FINITE_ARITHMETIC_BITS)) <= 0) return toBigIntegerExact();
        return null;
    }

    DecimalPower asDecimal() {
        if (decimal != null) return decimal;
        var ordinary = finiteOperand();
        return ordinary == null ? null : DecimalPower.ordinary(ordinary);
    }

    /** Operations outside the compact affine family can still use the exact paged arithmetic. */
    private ExactInteger radix() {
        if (decimal == null) return this;
        var finite = decimal.tryMaterialize(FINITE_ARITHMETIC_BITS);
        if (finite.isPresent()) return of(finite.get());
        var terms = decimal.terms();
        return radixPower(TEN, of(terms.exponent())).multiply(of(terms.coefficient()))
                .add(of(terms.offset())).divide(of(terms.denominator()));
    }

    /** Patch the low limb and follow only the actual carry or borrow. Untouched subtrees stay shared. */
    private static Add addOffset(Node node, BigInteger offset) {
        if (node.length.compareTo(PAGE_WIDTH) <= 0) {
            int width = node.length.intValueExact();
            BigInteger value = collect(node).add(offset);
            BigInteger mask = BigInteger.ONE.shiftLeft(width).subtract(BigInteger.ONE);
            return new Add(leaf(node.length, value.and(mask)), value.shiftRight(width).intValueExact());
        }
        if (node.kind == 0) {
            if (offset.signum() > 0) return new Add(extendOffset(node.length, offset, false), 0);
            return new Add(extendOffset(node.length, offset.negate().subtract(BigInteger.ONE), true), -1);
        }
        if (node.kind == 1) {
            if (offset.signum() > 0) return new Add(extendOffset(node.length, offset.subtract(BigInteger.ONE), false), 1);
            return new Add(extendOffset(node.length, offset.negate(), true), 0);
        }
        var low = addOffset(node.low, offset);
        if (low.carry == 0) return new Add(branch(low.value, node.high), 0);
        var high = addOffset(node.high, BigInteger.valueOf(low.carry));
        return new Add(branch(low.value, high.value), high.carry);
    }

    /** Pad a small value inside a canonical dyadic span with uniform high limbs. */
    private static Node extendOffset(ExactInteger length, BigInteger value, boolean complement) {
        if (value.signum() == 0) return fill(length, complement);
        if (length.compareTo(PAGE_WIDTH) <= 0) {
            BigInteger bits = complement ? BigInteger.ONE.shiftLeft(length.intValueExact()).subtract(BigInteger.ONE).xor(value) : value;
            return leaf(length, bits);
        }
        ExactInteger low = splitLength(length);
        return offsetBranch(length, offsetPage(low, value, complement), fill(length.subtract(low), complement));
    }

    /** Every low child is a power-of-two span. Its two halves have the same width. */
    private static Node offsetPage(ExactInteger length, BigInteger value, boolean complement) {
        if (length.compareTo(PAGE_WIDTH) <= 0) return extendOffset(length, value, complement);
        var half = length.shiftRight(ONE);
        return offsetBranch(length, offsetPage(half, value, complement), fill(half, complement));
    }

    private static Node offsetBranch(ExactInteger length, Node low, Node high) {
        // A nonzero bounded limb changes at least one bit of the low page.
        // The uniform high child therefore cannot merge with it.
        var node = intern(3, length, null, low, high);
        if (high.kind == 1) node.bits = node.length;
        return node;
    }
    public ExactInteger subtract(ExactInteger other){return add(other.negate());}
    private static ExactInteger subtractMagnitude(ExactInteger a,ExactInteger b) {
        int compared=a.compareTo(b);if(compared==0)return ZERO;if(compared<0)return subtractMagnitude(b,a).negate();
        ExactInteger width=a.bitLength();
        Add result=addNodes(a.magnitude(),complement(resize(b.magnitude(),width)),1,new HashMap<>());
        return fromNode(1,result.value);
    }
    public ExactInteger multiply(ExactInteger other) {
        if(sign==0||other.sign==0)return ZERO;
        if(named!=null) {
            other.requireDigits();
            return TreeAddress.of(named.numerator().multiply(other), named.denominator(), named.offset().multiply(other));
        }
        if(other.named!=null)return other.multiply(this);
        if (decimal != null || other.decimal != null) {
            var a = asDecimal();
            var b = other.asDecimal();
            if (a != null && b != null) {
                var product = a.tryMultiply(b);
                if (product.isPresent()) return fromDecimal(product.get());
            }
            return radix().multiply(other.radix());
        }
        if(dense!=null&&other.dense!=null)return of(dense.multiply(other.dense));
        ExactInteger a=abs(),b=other.abs(),out;
        if(a.dense != null && a.dense.bitLength() < Integer.SIZE) out=multiplySmall(b, a.dense.intValueExact());
        else if(b.dense != null && b.dense.bitLength() < Integer.SIZE) out=multiplySmall(a, b.dense.intValueExact());
        else if(a.isPowerOfTwo())out=b.shiftLeft(a.getLowestSetBit());
        else if(b.isPowerOfTwo())out=a.shiftLeft(b.getLowestSetBit());
        else if(a.tree!=null&&a.tree.kind==1)out=b.shiftLeft(a.bitLength()).subtract(b);
        else if(b.tree!=null&&b.tree.kind==1)out=a.shiftLeft(b.bitLength()).subtract(a);
        else if(a.dense!=null)out=multiplyDense(b,a.dense);
        else if(b.dense!=null)out=multiplyDense(a,b.dense);
        else {
            Node n=a.tree;
            ExactInteger low=fromNode(1,n.low),high=fromNode(1,n.high);
            out=low.multiply(b).add(high.multiply(b).shiftLeft(n.low.length));
        }
        return sign==other.sign?out:out.negate();
    }
    private static ExactInteger multiplySmall(ExactInteger value, int factor) {
        if (factor == 1) return value;
        BigInteger limb = BigInteger.valueOf(factor);
        ExactInteger width = value.bitLength().add(of(limb.bitLength()));
        return fromNode(1, multiplySmall(resize(value.magnitude(), width), 0, limb, new HashMap<>()).value());
    }

    /** Carry across the existing shared pages, without realigning a whole periodic dyadic value. */
    private static Add multiplySmall(Node source, int carry, BigInteger factor, Map<SmallKey, Add> cache) {
        var key = new SmallKey(source, carry);
        var known = cache.get(key);
        if (known != null) return known;
        BigInteger incoming = BigInteger.valueOf(carry);
        Add result;
        if (source.length.compareTo(PAGE_WIDTH) <= 0) {
            int width = source.length.intValueExact();
            BigInteger product = collect(source).multiply(factor).add(incoming);
            var mask = BigInteger.ONE.shiftLeft(width).subtract(BigInteger.ONE);
            result = new Add(leaf(source.length, product.and(mask)), product.shiftRight(width).intValueExact());
        } else if (source.kind == 0) {
            result = new Add(extendOffset(source.length, incoming, false), 0);
        } else if (source.kind == 1) {
            result = new Add(extendOffset(source.length, factor.subtract(incoming).subtract(BigInteger.ONE), true), factor.intValueExact() - 1);
        } else {
            var low = multiplySmall(source.low, carry, factor, cache);
            var high = multiplySmall(source.high, low.carry, factor, cache);
            result = new Add(branch(low.value, high.value), high.carry);
        }
        cache.put(key, result);
        return result;
    }

    private static ExactInteger multiplyDense(ExactInteger value,BigInteger factor) {
        ExactInteger out=ZERO;
        for(int i=0;i<factor.bitLength();i++)if(factor.testBit(i))out=out.add(value.shiftLeft(i));
        return out;
    }
    public ExactInteger[] divideAndRemainder(ExactInteger divisor) {
        if(divisor.sign==0)throw new ArithmeticException("Division by zero");
        if(sign==0)return new ExactInteger[]{ZERO,ZERO};
        if(divisor.named!=null)return divideByChart(divisor);
        if(named!=null)return named.divide(divisor);
        if (decimal != null) {
            BigInteger finite = divisor.finiteOperand();
            if (finite != null) {
                var qr = decimal.divideAndRemainder(finite);
                return new ExactInteger[]{fromDecimal(qr.quotient()), of(qr.remainder())};
            }
        }
        if(dense!=null&&divisor.dense!=null){BigInteger[] qr=dense.divideAndRemainder(divisor.dense);return new ExactInteger[]{of(qr[0]),of(qr[1])};}
        ExactInteger d=divisor.abs();int comparison=abs().compareTo(d);
        if(comparison<0)return new ExactInteger[]{ZERO,this};
        if(comparison==0)return new ExactInteger[]{sign==divisor.sign?ONE:ONE.negate(),ZERO};
        if(decimal==null&&d.isPowerOfTwo()) {
            ExactInteger shift=d.getLowestSetBit(),q=abs().shiftRight(shift);
            // A power-of-two remainder is only the retained low interval. Reconstructing
            // quotient<<shift realigns the entire enormous value to obtain a few bits.
            ExactInteger r=fromNode(1,range(magnitude(),ZERO,shift));
            return new ExactInteger[]{sign==divisor.sign?q:q.negate(),sign<0?r.negate():r};
        }
        // Near-sized enormous operands can have a tiny quotient. Iterate its
        // bounded digits, never all the dividend's logical bit positions.
        ExactInteger quotientBits=bitLength().subtract(d.bitLength());
        if(quotientBits.compareTo(of(64))<=0) {
            BigInteger quotient=BigInteger.ZERO;ExactInteger remainder=abs();
            for(int bit=quotientBits.intValueExact();bit>=0&&remainder.sign!=0;bit--) {
                ExactInteger aligned=d.shiftLeft(bit);
                if(remainder.compareTo(aligned)>=0){remainder=remainder.subtract(aligned);quotient=quotient.setBit(bit);}
            }
            ExactInteger q=of(quotient);
            return new ExactInteger[]{sign==divisor.sign?q:q.negate(),sign<0?remainder.negate():remainder};
        }
        if (decimal != null || d.decimal != null) return radix().divideAndRemainder(divisor.radix());
        Node quotient;ExactInteger remainder;
        if(d.dense!=null&&d.dense.bitLength()<31){SmallDivision qr=divideSmall(magnitude(),0,d.dense.intValueExact(),new HashMap<>());quotient=qr.value;remainder=of(qr.remainder);}
        else {Division qr=divideNode(magnitude(),ZERO,d,new HashMap<>());quotient=qr.value;remainder=qr.remainder;}
        return new ExactInteger[]{fromNode(sign==divisor.sign?1:-1,quotient),sign<0?remainder.negate():remainder};
    }

    private ExactInteger[] divideByChart(ExactInteger divisor) {
        if (named == null) return new ExactInteger[]{ZERO, this};
        ExactInteger quotient = named.numerator().abs().multiply(divisor.named.denominator())
                .divide(divisor.named.numerator().abs().multiply(named.denominator()));
        ExactInteger residual = abs().subtract(divisor.abs().multiply(quotient));
        if (residual.signum() < 0) {
            quotient = quotient.subtract(ONE);
            residual = residual.add(divisor.abs());
        }
        return new ExactInteger[]{sign == divisor.sign ? quotient : quotient.negate(), sign > 0 ? residual : residual.negate()};
    }
    public ExactInteger[] divideAndRemainder(BigInteger divisor){return divideAndRemainder(of(divisor));}
    public ExactInteger divide(ExactInteger divisor){return divideAndRemainder(divisor)[0];}
    public ExactInteger remainder(ExactInteger divisor) {
        if (decimal != null) {
            var finite = divisor.finiteOperand();
            if (finite != null) return of(decimal.remainder(finite));
        }
        if (tree != null && tree.length.dense != null && divisor.dense != null && divisor.sign != 0) {
            // Compose each distinct radix span modulo the divisor without allocating a quotient.
            BigInteger modulus = divisor.dense.abs();
            BigInteger residue = residue(tree, modulus, new HashMap<>());
            return of(sign < 0 ? residue.negate() : residue);
        }
        return divideAndRemainder(divisor)[1];
    }
    public ExactInteger mod(ExactInteger positive) {
        if (named != null) {
            var grids = new GridResidues();
            var parts = grids.phase(named, grids.width(positive));
            if (parts.numerator().signum() != 0)
                throw new ArithmeticException("Numerical remainder needs an integral coordinate");
            return of(parts.block());
        }
        positive.requireDigits();
        if(positive.sign<=0)throw new ArithmeticException("Nonpositive modulus");
        ExactInteger r=remainder(positive);
        return r.sign<0?r.add(positive):r;
    }
    private static BigInteger residue(Node node, BigInteger modulus, Map<Node, BigInteger> memo) {
        if (node.kind == 0) return BigInteger.ZERO;
        BigInteger known = memo.get(node);
        if (known != null) return known;
        BigInteger value = switch (node.kind) {
            case 1 -> BigInteger.TWO.modPow(node.length.dense, modulus).subtract(BigInteger.ONE).mod(modulus);
            case 2 -> node.leaf.mod(modulus);
            case 3 -> residue(node.high, modulus, memo).multiply(BigInteger.TWO.modPow(node.low.length.dense, modulus))
                    .add(residue(node.low, modulus, memo)).mod(modulus);
            default -> throw new AssertionError("Unexpected radix kind");
        };
        memo.put(node, value);
        return value;
    }
    /** A bounded positive grid residue. No quotient is needed for native grid widths. */
    public int floorRemainder(int positive) {
        requireDigits();
        if (positive <= 0) throw new ArithmeticException("Nonpositive grid size");
        if (dense != null) return dense.mod(BigInteger.valueOf(positive)).intValueExact();
        if (decimal != null) return decimal.mod(BigInteger.valueOf(positive)).intValueExact();
        int binaryDigits = Integer.numberOfTrailingZeros(positive);
        int odd = positive >>> binaryDigits;
        if (odd != 1 && odd != 3) {
            if (positive <= 32768 && tree.length.dense != null) {
                int offset = new GridWeights(positive, tree.length.dense.bitLength()).offset(tree);
                return sign < 0 && offset != 0 ? positive - offset : offset;
            }
            return mod(of(positive)).intValueExact();
        }
        int stride = 1 << binaryDigits;
        int low = extract(tree, ZERO, binaryDigits).intValueExact();
        if (sign < 0 && low != 0) low = stride - low;
        if (odd == 1) return low;
        int ternary = residue3(tree, new java.util.IdentityHashMap<>());
        if (sign < 0 && ternary != 0) ternary = 3 - ternary;
        // 2^b is either +1 or -1 mod 3 and is its own multiplicative inverse.
        int inverse = (binaryDigits & 1) == 0 ? 1 : -1;
        return low + stride * Math.floorMod((ternary - low % 3) * inverse, 3);
    }

    /** Query-local place values for a small grid. The table indexes bits of
     * page lengths, never the expanded coordinate. At width <= 2^15 even a
     * product of two residues plus a third is below Integer.MAX_VALUE. */
    private static final class GridWeights {
        private final int width;
        private final int[] weights;
        private final Map<Node, Integer> offsets = new java.util.IdentityHashMap<>();

        GridWeights(int width, int bits) {
            this.width = width;
            weights = new int[bits];
            weights[0] = 2 % width;
            for (int i = 1; i < bits; i++) weights[i] = weights[i - 1] * weights[i - 1] % width;
        }

        private int place(BigInteger length) {
            // Canonical low children have power-of-two lengths. A fill at
            // the high end may instead span an arbitrary number of bits.
            if (length.bitCount() == 1) return weights[length.bitLength() - 1];
            int result = 1;
            for (int i = 0; i < length.bitLength(); i++)
                if (length.testBit(i)) result = result * weights[i] % width;
            return result;
        }

        int offset(Node node) {
            if (node.kind == 0) return 0;
            var known = offsets.get(node);
            if (known != null) return known;
            int value = switch (node.kind) {
                case 1 -> Math.floorMod(place(node.length.dense) - 1, width);
                case 2 -> node.leaf.mod(BigInteger.valueOf(width)).intValueExact();
                case 3 -> (offset(node.low) + place(node.low.length.dense) * offset(node.high)) % width;
                default -> throw new AssertionError("Unexpected radix kind");
            };
            offsets.put(node, value);
            return value;
        }
    }

    private static int residue3(Node node, Map<Node, Integer> memo) {
        if (node.kind == 0) return 0;
        Integer known = memo.get(node);
        if (known != null) return known;
        int result = switch (node.kind) {
            case 1 -> node.length.testBit(0) ? 1 : 0; // (2^length - 1) mod 3
            case 2 -> node.leaf.mod(BigInteger.valueOf(3)).intValueExact();
            case 3 -> (residue3(node.low, memo)
                    + (node.low.length.testBit(0) ? 2 : 1) * residue3(node.high, memo)) % 3;
            default -> throw new AssertionError("Unexpected radix kind");
        };
        memo.put(node, result);
        return result;
    }

    public ExactInteger mod(BigInteger positive){return mod(of(positive));}
    public ExactInteger[] floorDivRem(int positive) {
        if(positive<=0)throw new ArithmeticException("Nonpositive grid size");
        if (decimal != null) {
            var qr = decimal.floorDivMod(BigInteger.valueOf(positive));
            return new ExactInteger[]{fromDecimal(qr.quotient()),of(qr.remainder())};
        }
        ExactInteger d=of(positive);ExactInteger[] qr=divideAndRemainder(d);
        if(qr[1].sign<0){qr[0]=qr[0].subtract(ONE);qr[1]=qr[1].add(d);}return qr;
    }
    public ExactInteger shiftLeft(int count){return shiftLeft(of(count));}
    public ExactInteger shiftLeft(ExactInteger count) {
        count.requireDigits();
        if(count.sign<0)return shiftRight(count.negate());if(sign==0||count.sign==0)return this;
        if(named!=null)return multiply(pow2(count));
        if (decimal != null) {
            if (count.compareTo(of(FINITE_ARITHMETIC_BITS)) <= 0)
                return fromDecimal(decimal.scale(BigInteger.ONE.shiftLeft(count.intValueExact())));
            return radix().shiftLeft(count);
        }
        if(dense!=null&&count.compareTo(of(DENSE_BITS))<=0&&bitLength().add(count).compareTo(of(DENSE_BITS))<=0)return of(dense.shiftLeft(count.intValueExact()));
        // Moving a periodic quotient by one bit misaligns every dyadic span.
        // Keep the input pages aligned and move the bits with a bounded carry.
        // 2^30 is the largest power that fits multiplySmall's positive int factor.
        if (tree != null && count.compareTo(of(Integer.SIZE - 2)) <= 0) {
            var width = tree.length.add(count);
            var factor = BigInteger.ONE.shiftLeft(count.intValueExact());
            return fromNode(sign, multiplySmall(resize(tree, width), 0, factor, new HashMap<>()).value());
        }
        return fromNode(sign,range(magnitude(),count.negate(),bitLength().add(count)));
    }
    public ExactInteger shiftRight(int count){return shiftRight(of(count));}
    public ExactInteger shiftRight(ExactInteger count) {
        count.requireDigits();
        if(count.sign<0)return shiftLeft(count.negate());if(sign==0||count.sign==0)return this;
        if(named!=null) {
            var qr = named.divide(pow2(count));
            return qr[1].signum() < 0 ? qr[0].subtract(ONE) : qr[0];
        }
        if(count.compareTo(bitLength())>=0)return sign<0?ONE.negate():ZERO;
        if (decimal != null) {
            if (count.compareTo(of(FINITE_ARITHMETIC_BITS)) <= 0)
                return fromDecimal(decimal.floorDivMod(BigInteger.ONE.shiftLeft(count.intValueExact())).quotient());
            return radix().shiftRight(count);
        }
        if(dense!=null)return of(dense.shiftRight(count.intValueExact()));
        ExactInteger q=fromNode(1,range(tree,count,bitLength().subtract(count)));
        if(sign<0){if(range(tree,ZERO,count).bits().signum()!=0)q=q.add(ONE);return q.negate();}return q;
    }
    public ExactInteger pow(int exponent){return pow(of(exponent));}
    public ExactInteger pow(ExactInteger exponent) {
        exponent.requireDigits();
        if(exponent.sign<0)throw new ArithmeticException("Negative integer exponent");
        if(equals(TWO))return pow2(exponent);
        if (dense != null && dense.equals(BigInteger.TEN)) {
            if (exponent.compareTo(of(RADIX_DECIMAL_EXPONENT)) <= 0)
                return of(BigInteger.TEN.pow(exponent.intValueExact()));
            var finite = exponent.finiteOperand();
            if (finite != null) return fromDecimal(DecimalPower.powerOfTen(finite));
        }
        return radixPower(this, exponent);
    }
    private static ExactInteger radixPower(ExactInteger base, ExactInteger exponent) {
        ExactInteger out=ONE,remaining=exponent;
        while(remaining.sign!=0){if(remaining.testBit(0))out=out.multiply(base);remaining=remaining.shiftRight(1);if(remaining.sign!=0)base=base.multiply(base);}return out;
    }
    public ExactInteger sqrt() {
        requireDigits();
        if(sign<0)throw new ArithmeticException("Square root of negative integer");if(dense!=null)return of(dense.sqrt());
        if (decimal != null && decimal.terms().offset().signum() == 0) {
            try {
                return fromDecimal(decimal.sqrtExact());
            } catch (ArithmeticException nonIntegralRoot) {
                return radix().sqrt();
            }
        }
        if(isPowerOfTwo()&&!getLowestSetBit().testBit(0))return pow2(getLowestSetBit().shiftRight(1));
        ExactInteger x=pow2(bitLength().add(ONE).shiftRight(1));
        while(true){ExactInteger next=x.add(divide(x)).shiftRight(1);if(next.compareTo(x)>=0)return x;x=next;}
    }
    public ExactInteger bitLength(){
        requireDigits();
        if (decimal == null) return dense!=null?of(dense.abs().bitLength()):tree.length;
        var length = decimalBitLength;
        if (length == null) {
            var head = decimalHead;
            length = of(head == null ? decimal.bitLength() : head.bitLength());
            decimalBitLength = length;
        }
        return length;
    }
    private DecimalPowerBinary.Head decimalHead() {
        var head = decimalHead;
        if (head == null) {
            head = DecimalPowerBinary.leadingMagnitude(decimal, PAGE_BITS);
            decimalHead = head;
        }
        return head;
    }
    public ExactInteger getLowestSetBit(){
        requireDigits();
        if (decimal != null) return of(decimal.lowestSetBit());
        return sign==0?of(-1):dense!=null?of(dense.abs().getLowestSetBit()):lowest(tree);
    }
    public boolean isPowerOfTwo(){return named==null&&sign>0&&getLowestSetBit().equals(bitLength().subtract(ONE));}
    public boolean testBit(int bit){return testBit(of(bit));}
    public boolean testBit(ExactInteger bit){
        requireDigits();bit.requireDigits();
        if(bit.sign<0)throw new ArithmeticException("Negative bit index");
        if(sign<0)return !negate().subtract(ONE).testBit(bit);
        if(sign==0||bit.compareTo(bitLength())>=0)return false;
        if (decimal == null) return bit(magnitude(),bit);
        var first = bitLength().subtract(PAGE_WIDTH).max(ZERO);
        if (bit.compareTo(first) >= 0) return decimalHead().bits().testBit(bit.subtract(first).intValueExact());
        var slice = decimal.tryBitSlice(bit.toBigIntegerExact(), 1, FINITE_ARITHMETIC_BITS);
        if (slice.isPresent()) return slice.get().signum() != 0;
        return radix().testBit(bit);
    }
    public int boundedDifference(ExactInteger other,int minInclusive,int maxInclusive) {
        int candidate = lowWord() - other.lowWord();
        if (!matchesDifference(other, candidate, minInclusive, maxInclusive)) {
            throw new ArithmeticException("Difference outside checked local interval");
        }
        return candidate;
    }

    public boolean hasBoundedDifference(ExactInteger other, int minInclusive, int maxInclusive) {
        return matchesDifference(other, lowWord() - other.lowWord(), minInclusive, maxInclusive);
    }

    private boolean matchesDifference(ExactInteger other, int candidate, int min, int max) {
        return candidate >= min && candidate <= max && equals(other.add(of(candidate)));
    }

    /** Only a residue fits in the word. A caller must establish equality before treating it as a displacement. */
    private int lowWord() {
        if (named != null) return named.offset().lowWord();
        if (decimal != null) return decimal.lowWord();
        if (dense != null) return dense.bitLength() < Integer.SIZE
                ? dense.intValueExact() : (int)dense.and(WORD_MASK).longValueExact();
        return sign * tree.lowWord();
    }
    @Override public int compareTo(ExactInteger other){
        if (this == other) return 0;
        if (named != null) return other.named == null ? sign : named.compare(other.named);
        if (other.named != null) return -other.sign;
        if (sign != other.sign) return Integer.compare(sign, other.sign);
        if (sign == 0) return 0;
        if (dense != null && other.dense != null) return dense.compareTo(other.dense);
        if (decimal != null && other.decimal != null) return decimal.compareTo(other.decimal);
        if (decimal != null) return compareDecimalToRadix(other);
        if (other.decimal != null) return -other.compareDecimalToRadix(this);
        int length = bitLength().compareTo(other.bitLength());
        return sign * (length == 0 ? compareNodes(magnitude(), other.magnitude()) : length);
    }

    private int compareDecimalToRadix(ExactInteger other) {
        int width = bitLength().compareTo(other.bitLength());
        if (width != 0) return sign * width;
        var ordinary = other.finiteOperand();
        if (ordinary != null) return decimal.compareTo(DecimalPower.ordinary(ordinary));
        var head = decimalHead();
        var length = bitLength();
        var radixHead = extract(other.magnitude(), length.subtract(of(head.width())), head.width());
        int prefix = head.bits().compareTo(radixHead);
        if (prefix != 0) return sign * prefix;
        if (length.equals(of(head.width()))) return 0;

        // The two endpoints of a radix width have cheap, exact equality tests.
        if (other.getLowestSetBit().equals(length.subtract(ONE)))
            return getLowestSetBit().equals(length.subtract(ONE)) ? 0 : sign;
        if (other.magnitude().kind == 1) {
            var above = abs().add(ONE);
            return above.bitLength().equals(length.add(ONE)) ? 0 : -sign;
        }
        // A matching prefix leaves equality undecided. Fall through to exact paged comparison.
        return radix().compareTo(other);
    }
    @Override public boolean equals(Object other){return this==other||other instanceof ExactInteger value&&compareTo(value)==0;}
    @Override public int hashCode(){
        if (named != null) return named.hashCode();
        if (dense != null) return dense.hashCode();
        int hash = wideHash;
        if (hash == 0) {
            // Java collections need the same hash for equal values with different encodings.
            hash = 31 * bitLength().hashCode() + lowWord();
            wideHash = hash;
        }
        return hash;
    }
    public int intValueExact(){if(dense!=null)return dense.intValueExact();throw new ArithmeticException("Integer is outside checked int adapter");}
    public long longValueExact(){if(dense!=null)return dense.longValueExact();throw new ArithmeticException("Integer is outside checked long adapter");}
    /** Dense storage is a bounded optimization; callers must use the stream beyond it. */
    public boolean isDense(){return dense!=null;}
    public boolean isNamed(){return named!=null;}
    public boolean usesCompactDecimal() {
        if (decimal != null) return true;
        if (named != null)
            return named.numerator().usesCompactDecimal() || named.denominator().usesCompactDecimal() || named.offset().usesCompactDecimal();
        return tree != null && tree.usesCompactDecimal;
    }
    /** Offsets in a shared chart can be subtracted without leaving a named origin term. */
    boolean sharesChart(ExactInteger other) {
        if (named == null) return other.named == null;
        return other.named != null && named.numerator().equals(other.named.numerator())
                && named.denominator().equals(other.named.denominator());
    }
    GridMath.Phase numericalPhase(int width) {
        if (named == null) return new GridMath.Phase(floorRemainder(width), ExactDecimal.ZERO);
        var parts = new GridResidues().phase(named, BigInteger.valueOf(width));
        var fractional = ExactDecimal.of(of(parts.numerator())).divide(ExactDecimal.of(named.denominator()));
        return new GridMath.Phase(parts.block().intValueExact(), fractional);
    }
    public ExactInteger chartOffset(){return named==null?this:named.offset();}
    String chartLabel(int budget){return named.label(budget);}
    private void requireDigits(){if(named!=null)throw new ArithmeticException("TREE(3) digits are unavailable; use the exact chart offset");}
    public byte[] denseBytes(){if(dense==null)throw new ArithmeticException("Use canonical digest or paged integer stream");return dense.toByteArray();}

    /** One spare magnitude bit guarantees that adding any signed int still uses dense encoding. */
    boolean staysDenseForIntOffset() {
        return dense != null && dense.abs().bitLength() < DENSE_BITS;
    }
    /** Cached canonical value identity for routing/seeding, never an equality proof. */
    public byte[] canonicalDigest(){
        byte[] value=digest;
        if(value==null){MessageDigest hash=sha256();hash.update("UNBOUND exact integer 1\0".getBytes(StandardCharsets.UTF_8));
            if(dense!=null){hash.update((byte)0);hash.update(dense.toByteArray());}
            else if(named!=null) {
                hash.update((byte)3);
                hash.update(named.numerator().canonicalDigest());
                hash.update(named.denominator().canonicalDigest());
                hash.update(named.offset().canonicalDigest());
            } else if (decimal != null) {
                hash.update((byte)4);
                var terms = decimal.terms();
                for (var part : new BigInteger[]{terms.coefficient(), terms.exponent(), terms.offset(), terms.denominator()}) {
                    byte[] bytes = part.toByteArray();
                    hash.update(java.nio.ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
                    hash.update(bytes);
                }
            } else {hash.update((byte)(sign>0?1:2));hash.update(tree.canonicalDigest());}
            value=hash.digest();digest=value;
        }
        return value.clone();
    }

    private static final byte[] NUMERIC_DOMAIN = "UNBOUND numeric integer 2\0".getBytes(StandardCharsets.UTF_8);
    private static final BigInteger MOD_256 = BigInteger.ONE.shiftLeft(256).subtract(BigInteger.ONE);
    private static final BigInteger MOD_192 = BigInteger.ONE.shiftLeft(192).subtract(BigInteger.ONE);

    /**
     * Encoding-independent routing token. Region and section owners still compare
     * the complete coordinates before accepting a candidate in a digest bucket.
     */
    byte[] numericDigest() {
        if (dense != null) return canonicalDigest();
        byte[] value = numericDigest;
        if (value == null) {
            var hash = sha256();
            hash.update(NUMERIC_DOMAIN);
            if (named != null) {
                hash.update((byte)3);
                hash.update(named.numerator().numericDigest());
                hash.update(named.denominator().numericDigest());
                hash.update(named.offset().numericDigest());
            } else {
                hash.update((byte)sign);
                hash.update(bitLength().numericDigest());
                updateResidue(hash, 256, magnitudeResidue(256, MOD_256));
                updateResidue(hash, 192, magnitudeResidue(192, MOD_192));
            }
            value = hash.digest();
            numericDigest = value;
        }
        return value.clone();
    }

    private BigInteger magnitudeResidue(int cycle, BigInteger modulus) {
        var remainder = decimal != null ? decimal.mod(modulus)
                : mersenneResidue(tree, cycle, modulus, new java.util.IdentityHashMap<>());
        return decimal != null && sign < 0 && remainder.signum() != 0 ? modulus.subtract(remainder) : remainder;
    }

    private static void updateResidue(MessageDigest hash, int cycle, BigInteger remainder) {
        // Each hashed residue is a fixed, unsigned fingerprint field, independent of the encoded value's size.
        byte[] bytes = remainder.toByteArray();
        int start = bytes.length > cycle / Byte.SIZE ? 1 : 0;
        for (int missing = cycle / Byte.SIZE - (bytes.length - start); missing > 0; missing--) hash.update((byte)0);
        hash.update(bytes, start, bytes.length - start);
    }

    /**
     * Immutable inputs for the numeric generation seed field only. The signed
     * integer interval is monotone. If both endpoints have the same sign and
     * wide magnitude length, every interior coordinate uses that same header.
     * Keep the ordinary exact path at all marker, sign or length transitions.
     */
    static final class NumericOffsets {
        private final int sign;
        private final byte[] length;
        private final BigInteger residue256, residue192;

        private NumericOffsets(ExactInteger base, ExactInteger width) {
            sign = base.sign;
            length = width.numericDigest();
            residue256 = base.magnitudeResidue(256, MOD_256);
            residue192 = base.magnitudeResidue(192, MOD_192);
        }

        static NumericOffsets capture(ExactInteger base) {
            if (base.isDense() || base.isNamed()) return null;
            var low = base.add(of(Integer.MIN_VALUE));
            var high = base.add(of(Integer.MAX_VALUE));
            if (low.sign != high.sign || low.isDense() || high.isDense()) return null;
            var width = low.bitLength();
            if (!width.equals(high.bitLength())) return null;
            return new NumericOffsets(base, width);
        }

        byte[] digest(int offset, MessageDigest hash) {
            // |base + offset| = |base| + sign(base) * offset throughout this interval.
            var delta = BigInteger.valueOf(sign * (long)offset);
            hash.reset();
            hash.update(NUMERIC_DOMAIN);
            hash.update((byte)sign);
            hash.update(length);
            updateResidue(hash, 256, shifted(residue256, delta, MOD_256));
            updateResidue(hash, 192, shifted(residue192, delta, MOD_192));
            return hash.digest();
        }

        // Both moduli exceed the entire physical offset domain. One correction suffices.
        private static BigInteger shifted(BigInteger residue, BigInteger delta, BigInteger modulus) {
            var sum = residue.add(delta);
            if (sum.signum() < 0) return sum.add(modulus);
            return sum.compareTo(modulus) >= 0 ? sum.subtract(modulus) : sum;
        }
    }

    private static BigInteger mersenneResidue(Node node, int cycle, BigInteger modulus, Map<Node, BigInteger> memo) {
        var cached = memo.get(node);
        if (cached != null) return cached;
        // 2^cycle is 1 modulo the modulus. Even a symbolic radix span needs only a bounded shift.
        var value = switch (node.kind) {
            case 0 -> BigInteger.ZERO;
            case 1 -> BigInteger.ONE.shiftLeft(node.length.floorRemainder(cycle)).subtract(BigInteger.ONE);
            case 2 -> node.leaf.mod(modulus);
            case 3 -> mersenneResidue(node.high, cycle, modulus, memo).shiftLeft(node.low.length.floorRemainder(cycle))
                    .add(mersenneResidue(node.low, cycle, modulus, memo)).mod(modulus);
            default -> throw new AssertionError("Unexpected radix kind");
        };
        memo.put(node, value);
        return value;
    }
    private static MessageDigest sha256(){try{return MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException failure){throw new AssertionError("SHA-256 is mandatory",failure);}}
    public BigInteger toBigIntegerExact() {
        if (dense != null) return dense;
        if (decimal != null) {
            var finite = decimal.tryMaterialize(FINITE_ARITHMETIC_BITS);
            if (finite.isPresent()) return finite.get();
        }
        if (bitLength().compareTo(of(Integer.MAX_VALUE - 1L)) > 0)
            throw new ArithmeticException("Use paged integer access rather than BigInteger");
        if (decimal != null) return radix().toBigIntegerExact();
        var magnitude = collect(magnitude());
        return sign < 0 ? magnitude.negate() : magnitude;
    }
    @Override public int intValue(){return intValueExact();}
    @Override public long longValue(){return longValueExact();}
    @Override public float floatValue(){throw new ArithmeticException("Project a checked local difference before floating conversion");}
    @Override public double doubleValue(){throw new ArithmeticException("Project a checked local difference before floating conversion");}
    public String summary(int maxChars){
        if(maxChars<1)return "";
        String text;
        if(named!=null) {
            String label = named.label(maxChars);
            ExactInteger offset = named.offset();
            text = offset.signum() == 0 ? label : label + (offset.signum() > 0 ? "+" : "")
                    + offset.summary(Math.max(1, maxChars - label.length()));
        } else if(decimal!=null)text=decimal.toString();else if(dense!=null)text=dense.toString();else if(isPowerOfTwo())text="2^("+getLowestSetBit().summary(Math.max(1,maxChars-6))+")";else text=(sign<0?"-":"")+"integer[bits="+bitLength().summary(Math.max(1,maxChars-17))+"]";
        return text.length()<=maxChars?text:text.substring(0,Math.max(0,maxChars-1))+"…";
    }
    @Override public String toString(){return summary(256);}

    ExactInteger textSizeBound() {
        if (named == null) return bitLength().add(TWO);
        return named.numerator().textSizeBound().add(named.denominator().textSizeBound())
                .add(named.offset().textSizeBound()).add(of(12));
    }

    ExactInteger minimumTextSize() {
        if (named != null) return named.numerator().minimumTextSize().add(named.denominator().minimumTextSize())
                .add(named.offset().minimumTextSize());
        // A rational lower bound on log10(2) avoids estimating magnitude with floating point.
        return bitLength().multiply(of(30102)).divide(of(100000));
    }

    void writeChartOrigin(Writer out) throws IOException {
        if (named.numerator().signum() < 0) out.write('-');
        if (!named.numerator().abs().equals(ONE)) {
            writeMagnitude(out, named.numerator().abs(), ZERO);
            out.write('*');
        }
        out.write(TreeAddress.NAME);
        if (!named.denominator().equals(ONE)) {
            out.write('/');
            writeMagnitude(out, named.denominator(), ZERO);
        }
    }

    void writeExactText(Writer out) throws IOException {
        if (named != null) {
            writeChartOrigin(out);
            if (named.offset().signum() > 0) out.write('+');
            if (named.offset().signum() != 0) named.offset().writeExactText(out);
        } else {
            if (sign < 0) out.write('-');
            writeMagnitude(out, abs(), ZERO);
        }
    }

    private static void writeMagnitude(Writer out, ExactInteger value, ExactInteger width) throws IOException {
        if (value.decimal != null && width.signum() == 0) {
            writeCompactMagnitude(out, value.decimal.terms());
            return;
        }
        var bits = value.bitLength();
        if (bits.compareTo(of(1 << 20)) <= 0) {
            // Use native decimal conversion for bounded leaves. Large output is split into decimal
            // intervals, so neither token length nor logical magnitude has to fit a Java array.
            String digits = value.toBigIntegerExact().toString();
            writeDigits(out, '0', width.subtract(of(digits.length())).max(ZERO));
            out.write(digits);
            return;
        }
        ExactInteger lowWidth = bits.divide(of(6));
        var parts = value.divideAndRemainder(radixPower(TEN, lowWidth));
        writeMagnitude(out, parts[0], width.subtract(lowWidth).max(ZERO));
        writeMagnitude(out, parts[1], lowWidth);
    }

    private static void writeCompactMagnitude(Writer out, DecimalPower.Terms terms) throws IOException {
        if (terms.denominator().equals(BigInteger.ONE)) {
            writeCompactNumerator(out, terms);
            return;
        }
        var quotient = new DecimalQuotientWriter(out, terms.denominator());
        writeCompactNumerator(quotient, terms);
        if (quotient.remainder.signum() != 0) throw new IOException("Nonintegral compact value");
    }

    private static void writeCompactNumerator(Writer out, DecimalPower.Terms terms) throws IOException {
        var exponent = of(terms.exponent());
        if (terms.offset().signum() >= 0) {
            String offset = terms.offset().signum() == 0 ? "" : terms.offset().toString();
            out.write(terms.coefficient().toString());
            writeDigits(out, '0', exponent.subtract(of(offset.length())));
            out.write(offset);
            return;
        }
        var prefix = terms.coefficient().subtract(BigInteger.ONE);
        if (prefix.signum() > 0) out.write(prefix.toString());
        String suffix = terms.offset().negate().subtract(BigInteger.ONE).toString();
        writeDigits(out, '9', exponent.subtract(of(suffix.length())));
        for (int i = 0; i < suffix.length(); i++) out.write('9' - (suffix.charAt(i) - '0'));
    }

    /** Decimal long division of a streamed numerator, with state the size of the divisor. */
    private static final class DecimalQuotientWriter extends Writer {
        private final Writer target;
        private final BigInteger divisor;
        private BigInteger remainder = BigInteger.ZERO;
        private boolean started;

        DecimalQuotientWriter(Writer target, BigInteger divisor) {
            this.target = target;
            this.divisor = divisor;
        }

        @Override public void write(char[] digits, int offset, int count) throws IOException {
            for (int i = offset; i < offset + count; i++) {
                var qr = remainder.multiply(BigInteger.TEN).add(BigInteger.valueOf(digits[i] - '0')).divideAndRemainder(divisor);
                remainder = qr[1];
                int digit = qr[0].intValueExact();
                if (started || digit != 0) {
                    target.write('0' + digit);
                    started = true;
                }
            }
        }

        @Override public void flush() throws IOException { target.flush(); }
        @Override public void close() throws IOException { target.close(); }
    }

    static void writeDigits(Writer out, char digit, ExactInteger count) throws IOException {
        if (count.signum() <= 0) return;
        var buffer = new char[count.min(of(4096)).intValueExact()];
        java.util.Arrays.fill(buffer, digit);
        var page = of(buffer.length);
        while (count.compareTo(page) >= 0) {
            if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
            out.write(buffer);
            count = count.subtract(page);
        }
        out.write(buffer, 0, count.intValueExact());
    }

    /** Canonical compact DAG stream; bounded leaf sizes never bound the total coordinate. */
    public void writeTo(DataOutput out)throws IOException {
        if(named!=null){out.writeByte(3);named.numerator().writeTo(out);named.denominator().writeTo(out);named.offset().writeTo(out);return;}
        if (decimal != null) {
            out.writeByte(4);
            var terms = decimal.terms();
            of(terms.coefficient()).writeTo(out);
            of(terms.exponent()).writeTo(out);
            of(terms.offset()).writeTo(out);
            of(terms.denominator()).writeTo(out);
            return;
        }
        if (dense != null) {
            out.writeByte(0);
            // BigInteger.bitLength excludes the sign bit, including for negative powers of two.
            int width = 1 + dense.bitLength() / Byte.SIZE;
            out.writeShort(width);
            if (width <= Integer.BYTES) writeSignedWord(out, width, dense.intValueExact());
            else out.write(dense.toByteArray());
            return;
        }
        out.writeByte(sign>0?1:2);writeNode(out,tree,new HashMap<>(),new ExactInteger[]{ZERO});
    }

    // Same minimal big-endian two's complement payload as BigInteger.toByteArray().
    private static void writeSignedWord(DataOutput out, int width, int word) throws IOException {
        switch (width) {
            case 1 -> out.writeByte(word);
            case 2 -> out.writeShort(word);
            case 3 -> { out.writeByte(word >> 16); out.writeShort(word); }
            case 4 -> out.writeInt(word);
            default -> throw new AssertionError("Invalid signed word width");
        }
    }

    private static ExactInteger readSignedWord(DataInput in, int width, ExactInteger previousEnd) throws IOException {
        int word = switch (width) {
            case 1 -> in.readByte();
            case 2 -> in.readShort();
            case 3 -> (in.readByte() << 16) | in.readUnsignedShort();
            case 4 -> in.readInt();
            default -> throw new AssertionError("Invalid signed word width");
        };
        // Reject redundant sign bytes before considering a shared run endpoint.
        int bits = Integer.SIZE - Integer.numberOfLeadingZeros(word < 0 ? ~word : word);
        if (width != 1 + bits / Byte.SIZE) throw new IOException("Noncanonical dense leaf");
        if (previousEnd != null && previousEnd.dense != null && previousEnd.dense.bitLength() < Integer.SIZE
                && previousEnd.dense.intValueExact() == word) return previousEnd;
        return of(word);
    }

    public static ExactInteger readFrom(DataInput in)throws IOException {
        return readFrom(in, true);
    }
    private static ExactInteger readFrom(DataInput in, boolean allowNamed)throws IOException {
        return readFrom(in, allowNamed, true);
    }

    private static ExactInteger readFrom(DataInput in, boolean allowNamed, boolean allowDecimal)throws IOException {
        return readFrom(in, allowNamed, allowDecimal, null);
    }

    /** Decimal scans already own both endpoints. A one-digit span needs no new cursor. */
    static boolean knownAdjacentDigits(ExactInteger lower, ExactInteger upper) {
        if (lower.dense != null && upper.dense != null && lower.sign > 0 && upper.sign > 0
                && lower.dense.bitLength() < Integer.SIZE && upper.dense.bitLength() < Integer.SIZE)
            return upper.dense.intValueExact() - 1 == lower.dense.intValueExact();
        // Otherwise let the caller take one exact step with its existing cursor.
        return false;
    }

    /** Adjacent fractional runs often encode the same dense endpoint twice.
     * Share only byte-identical dense values. Other encodings retain their own identity. */
    static ExactInteger readRunStart(DataInput in, ExactInteger previousEnd) throws IOException {
        return readFrom(in, true, true, previousEnd);
    }

    private static ExactInteger readFrom(DataInput in, boolean allowNamed, boolean allowDecimal,
                                         ExactInteger previousEnd) throws IOException {
        int kind = in.readUnsignedByte();
        if (kind == 0) {
            int length = in.readUnsignedShort();
            if (length == 0 || length > (DENSE_BITS+8)/8) throw new IOException("Invalid dense leaf");
            if (length <= Integer.BYTES) return readSignedWord(in, length, previousEnd);
            byte[] bytes = new byte[length];
            in.readFully(bytes);
            if (previousEnd != null && previousEnd.dense != null
                    && java.util.Arrays.equals(bytes, previousEnd.dense.toByteArray())) return previousEnd;
            BigInteger n = new BigInteger(bytes);
            if (!java.util.Arrays.equals(bytes, n.toByteArray()) || n.abs().bitLength() > DENSE_BITS)
                throw new IOException("Noncanonical dense leaf");
            return of(n);
        }
        if(kind==3&&allowNamed) {
            var numerator=readFrom(in,false);var denominator=readFrom(in,false);var offset=readFrom(in,false);
            if(numerator.signum()==0||denominator.signum()<=0)throw new IOException("Invalid named chart scale");
            var value=TreeAddress.of(numerator,denominator,offset);
            if(!value.named.denominator().equals(denominator))throw new IOException("Noncanonical named chart scale");
            return value;
        }
        if (kind == 4 && allowDecimal) {
            try {
                var coefficient = readFrom(in, false, false).toBigIntegerExact();
                var exponent = readFrom(in, false, false).toBigIntegerExact();
                var offset = readFrom(in, false, false).toBigIntegerExact();
                var denominator = readFrom(in, false, false).toBigIntegerExact();
                var value = fromDecimal(DecimalPower.of(coefficient, exponent, offset, denominator));
                if (value.decimal == null || !value.decimal.terms().equals(new DecimalPower.Terms(coefficient, exponent, offset, denominator)))
                    throw new IOException("Noncanonical compact decimal integer");
                return value;
            } catch (ArithmeticException | IllegalArgumentException invalid) {
                throw new IOException("Invalid compact decimal integer", invalid);
            }
        }
        if(kind!=1&&kind!=2)throw new IOException("Unknown exact integer tag");
        Node n=readNode(in,new HashMap<>(),new HashMap<>(),new ExactInteger[]{ZERO});ExactInteger value=fromNode(kind==1?1:-1,n);if(value.dense!=null||!value.tree.equals(n))throw new IOException("Noncanonical radix integer");return value;
    }
    private static void writeNode(DataOutput out,Node node,Map<Node,ExactInteger> seen,ExactInteger[] next)throws IOException {
        ExactInteger previous=seen.get(node);if(previous!=null){out.writeByte(4);previous.writeTo(out);return;}
        seen.put(node,next[0]);next[0]=next[0].add(ONE);out.writeByte(node.kind);node.length.writeTo(out);
        if(node.kind==2){byte[] bytes=node.leaf.toByteArray();out.writeByte(bytes.length);out.write(bytes);}
        else if(node.kind==3){writeNode(out,node.low,seen,next);writeNode(out,node.high,seen,next);}
    }
    private static Node readNode(DataInput in,Map<ExactInteger,Node> seen,Map<Node,ExactInteger> canonical,ExactInteger[] next)throws IOException {
        int kind=in.readUnsignedByte();if(kind==4){Node n=seen.get(readFrom(in,false));if(n==null)throw new IOException("Forward or missing radix reference");return n;}
        ExactInteger id=next[0];next[0]=next[0].add(ONE);ExactInteger length=readFrom(in,false);if(length.sign<=0)throw new IOException("Nonpositive radix span");Node node;
        if(kind==0||kind==1)node=fill(length,kind==1);
        else if(kind==2){int n=in.readUnsignedByte();if(n==0||n>PAGE_BITS/8+1||length.compareTo(PAGE_WIDTH)>0)throw new IOException("Invalid bit page");byte[] bytes=new byte[n];in.readFully(bytes);BigInteger b=new BigInteger(bytes);if(b.signum()<0||b.bitLength()>length.intValueExact()||!java.util.Arrays.equals(bytes,b.toByteArray()))throw new IOException("Invalid unsigned bit page");node=leaf(length,b);if(node.kind!=2)throw new IOException("Redundant bit page");}
        else if(kind==3){Node low=readNode(in,seen,canonical,next),high=readNode(in,seen,canonical,next);if(!low.length.equals(splitLength(length))||!high.length.equals(length.subtract(low.length))||length.compareTo(PAGE_WIDTH)<=0)throw new IOException("Invalid radix split");node=branch(low,high);if(node.kind!=3)throw new IOException("Redundant radix branch");}
        else throw new IOException("Unknown radix node");
        if(canonical.putIfAbsent(node,id)!=null)throw new IOException("Duplicate radix definition must use a backward reference");
        seen.put(id,node);return node;
    }
    private Node magnitude(){return dense!=null?fromDense(dense.abs(),of(dense.abs().bitLength())):tree;}
    private static ExactInteger fromNode(int sign, Node node) {
        var bits = node.bits();
        if (bits.sign == 0) return ZERO;
        node = trimHighZeros(node, bits);
        if (bits.compareTo(of(DENSE_BITS)) <= 0) {
            var n = collect(node);
            return of(sign < 0 ? n.negate() : n);
        }
        return new ExactInteger(sign, node);
    }

    /** Keep the nonzero prefix of a magnitude in little-endian order. If any high
     * bit survives, the canonical split is unchanged. Otherwise discard that half. */
    private static Node trimHighZeros(Node node, ExactInteger bits) {
        if (bits.equals(node.length)) return node;
        if (node.kind == 2) return leaf(bits, node.leaf);
        if (bits.compareTo(node.low.length) <= 0) return trimHighZeros(node.low, bits);
        return branch(node.low, trimHighZeros(node.high, bits.subtract(node.low.length)));
    }

    private static Node fromDense(BigInteger value,ExactInteger length){if(length.sign==0)return fill(ZERO,false);if(value.signum()==0)return fill(length,false);if(length.compareTo(PAGE_WIDTH)<=0)return leaf(length,value);ExactInteger lowLength=splitLength(length);int shift=lowLength.intValueExact();BigInteger mask=BigInteger.ONE.shiftLeft(shift).subtract(BigInteger.ONE);return branch(fromDense(value.and(mask),lowLength),fromDense(value.shiftRight(shift),length.subtract(lowLength)));}
    private static Node point(ExactInteger length,ExactInteger index){if(length.compareTo(PAGE_WIDTH)<=0)return leaf(length,BigInteger.ONE.shiftLeft(index.intValueExact()));ExactInteger low=splitLength(length),high=length.subtract(low);return index.compareTo(low)<0?branch(point(low,index),fill(high,false)):branch(fill(low,false),point(high,index.subtract(low)));}
    /** Canonical dyadic spans preserve aligned pages when local offsets shift a huge value. */
    private static ExactInteger splitLength(ExactInteger length) {
        if (length.dense != null) {
            int bit = length.dense.subtract(BigInteger.ONE).bitLength() - 1;
            return of(BigInteger.ONE.shiftLeft(bit));
        }
        return pow2(length.subtract(ONE).bitLength().subtract(ONE));
    }
    private static Node fill(ExactInteger length,boolean ones){return intern(ones?1:0,length,null,null,null);}
    private static Node leaf(ExactInteger length,BigInteger value){if(value.signum()==0)return fill(length,false);if(value.bitLength()==length.intValueExact()&&value.bitCount()==length.intValueExact())return fill(length,true);return intern(2,length,value,null,null);}
    private static Node branch(Node low,Node high){ExactInteger length=low.length.add(high.length);if(low.kind<=1&&low.kind==high.kind)return fill(length,low.kind==1);if(length.compareTo(PAGE_WIDTH)<=0)return leaf(length,collect(low).or(collect(high).shiftLeft(low.length.intValueExact())));return intern(3,length,null,low,high);}
    /** Padding a canonical span at its high end never shifts a low page.
     * If the root split grows, the old span fits entirely below the new split. */
    private static Node resize(Node n, ExactInteger length) {
        if (n.length.equals(length)) return n;
        if (n.kind == 0) return fill(length, false);
        if (n.kind != 3 || length.compareTo(n.length) < 0) return range(n, ZERO, length);
        var lowLength = splitLength(length);
        var highLength = length.subtract(lowLength);
        if (lowLength.equals(n.low.length)) return branch(n.low, resize(n.high, highLength));
        return branch(resize(n, lowLength), fill(highLength, false));
    }
    private record RangeKey(Node source,ExactInteger start,ExactInteger length){}
    private static Node range(Node source,ExactInteger start,ExactInteger length){return range(source,start,length,new HashMap<>());}
    private static Node range(Node source,ExactInteger start,ExactInteger length,Map<RangeKey,Node> cache){
        if(length.sign==0)return fill(ZERO,false);
        RangeKey key=new RangeKey(source,start,length);Node known=cache.get(key);if(known!=null)return known;
        ExactInteger end=start.add(length);boolean inside=start.sign>=0&&end.compareTo(source.length)<=0;
        Node result;
        if(source.kind==0||start.compareTo(source.bits())>=0||end.sign<=0||end.compareTo(lowest(source))<=0)result=fill(length,false);
        else if(inside&&start.sign==0&&length.equals(source.length))result=source;
        else if(inside&&source.kind<=1)result=fill(length,source.kind==1);
        else if(inside&&(start.compareTo(source.zeroBits())>=0||end.compareTo(source.lowestZero())<=0))result=fill(length,true);
        else if(start.compareTo(source.length)>=0||end.sign<=0)result=fill(length,false);
        else if(inside&&source.kind==3&&start.compareTo(source.low.length)>=0)
            result=range(source.high,start.subtract(source.low.length),length,cache);
        else if(inside&&source.kind==3&&end.compareTo(source.low.length)<=0)
            result=range(source.low,start,length,cache);
        else if(length.compareTo(PAGE_WIDTH)<=0)result=leaf(length,extract(source,start,length.intValueExact()));
        else {ExactInteger half=splitLength(length);result=branch(range(source,start,half,cache),range(source,start.add(half),length.subtract(half),cache));}
        cache.put(key,result);return result;
    }
    /** Read one bounded page interval, descending each contributing radix branch once. */
    private static BigInteger extract(Node source,ExactInteger start,int length) {
        if(length==0||start.compareTo(source.length)>=0||start.add(of(length)).signum()<=0)return BigInteger.ZERO;
        if(start.signum()<0){int padding=start.negate().intValueExact();return extract(source,ZERO,length-padding).shiftLeft(padding);}
        if(source.kind==0)return BigInteger.ZERO;
        if(source.kind==1){ExactInteger available=source.length.subtract(start);int count=available.compareTo(of(length))>=0?length:available.intValueExact();return BigInteger.ONE.shiftLeft(count).subtract(BigInteger.ONE);}
        if(source.kind==2)return source.leaf.shiftRight(start.intValueExact()).and(BigInteger.ONE.shiftLeft(length).subtract(BigInteger.ONE));
        ExactInteger boundary=source.low.length;
        if(start.compareTo(boundary)>=0)return extract(source.high,start.subtract(boundary),length);
        ExactInteger lowAvailable=boundary.subtract(start);
        if(lowAvailable.compareTo(of(length))>=0)return extract(source.low,start,length);
        int lower=lowAvailable.intValueExact();
        return extract(source.low,start,lower).or(extract(source.high,ZERO,length-lower).shiftLeft(lower));
    }
    private static boolean bit(Node n,ExactInteger index){if(n.kind<=1)return n.kind==1;if(n.kind==2)return n.leaf.testBit(index.intValueExact());return index.compareTo(n.low.length)<0?bit(n.low,index):bit(n.high,index.subtract(n.low.length));}
    private static BigInteger collect(Node n){if(n.kind==0)return BigInteger.ZERO;if(n.kind==1)return BigInteger.ONE.shiftLeft(n.length.intValueExact()).subtract(BigInteger.ONE);if(n.kind==2)return n.leaf;return collect(n.low).or(collect(n.high).shiftLeft(n.low.length.intValueExact()));}
    private static ExactInteger lowest(Node n){return n.lowest();}
    private static Node complement(Node n){return complement(n,new HashMap<>());}
    private static Node complement(Node n,Map<Node,Node> cache){Node known=cache.get(n);if(known!=null)return known;Node result;if(n.kind<=1)result=fill(n.length,n.kind==0);else if(n.kind==2)result=leaf(n.length,n.leaf.xor(BigInteger.ONE.shiftLeft(n.length.intValueExact()).subtract(BigInteger.ONE)));else result=branch(complement(n.low,cache),complement(n.high,cache));cache.put(n,result);return result;}
    private static int compareNodes(Node a,Node b){if(a==b||a.equals(b))return 0;if(a.kind==0)return -1;if(b.kind==0)return 1;if(a.kind==1)return 1;if(b.kind==1)return -1;if(a.kind==2)return a.leaf.compareTo(b.leaf);int high=compareNodes(a.high,b.high);return high!=0?high:compareNodes(a.low,b.low);}
    private static Node low(Node n){return n.kind==3?n.low:range(n,ZERO,splitLength(n.length));}
    private static Node high(Node n){if(n.kind==3)return n.high;ExactInteger half=splitLength(n.length);return range(n,half,n.length.subtract(half));}
    private record Add(Node value,int carry){}
    private record AddKey(Node a,Node b,int carry){}
    private static Add addNodes(Node a,Node b,int carry,Map<AddKey,Add> cache){AddKey key=new AddKey(a,b,carry);Add known=cache.get(key);if(known!=null)return known;Add result;
        if(carry==0&&a.kind==0)result=new Add(b,0);
        else if(carry==0&&b.kind==0)result=new Add(a,0);
        else if(carry==1&&a.kind==1)result=new Add(b,1);
        else if(carry==1&&b.kind==1)result=new Add(a,1);
        else if(a.length.compareTo(PAGE_WIDTH)<=0){int bits=a.length.intValueExact();BigInteger n=collect(a).add(collect(b)).add(BigInteger.valueOf(carry));result=new Add(leaf(a.length,n.and(BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE))),n.testBit(bits)?1:0);}
        else if(a.kind<=1&&b.kind<=1){int sum=a.kind+b.kind;Node n;if(sum==0)n=carry==0?fill(a.length,false):point(a.length,ZERO);else if(sum==1)n=fill(a.length,carry==0);else n=carry==1?fill(a.length,true):complement(point(a.length,ZERO));result=new Add(n,sum==2||sum==1&&carry==1?1:0);}
        else {Add lo=addNodes(low(a),low(b),carry,cache),hi=addNodes(high(a),high(b),lo.carry,cache);result=new Add(branch(lo.value,hi.value),hi.carry);}cache.put(key,result);return result;}
    private record SmallDivision(Node value,int remainder){}
    private record SmallKey(Node node,int remainder){}
    private static SmallDivision divideSmall(Node n,int remainder,int divisor,Map<SmallKey,SmallDivision> cache){SmallKey key=new SmallKey(n,remainder);SmallDivision known=cache.get(key);if(known!=null)return known;SmallDivision result;
        if(n.kind==0&&remainder==0)result=new SmallDivision(n,0);
        else if(n.length.compareTo(PAGE_WIDTH)<=0){BigInteger value=BigInteger.valueOf(remainder).shiftLeft(n.length.intValueExact()).add(collect(n));BigInteger[] qr=value.divideAndRemainder(BigInteger.valueOf(divisor));result=new SmallDivision(leaf(n.length,qr[0]),qr[1].intValueExact());}
        else {SmallDivision hi=divideSmall(high(n),remainder,divisor,cache),lo=divideSmall(low(n),hi.remainder,divisor,cache);result=new SmallDivision(branch(lo.value,hi.value),lo.remainder);}cache.put(key,result);return result;}
    private record Division(Node value,ExactInteger remainder){}
    private record DivisionKey(Node node,ExactInteger remainder){}
    private static Division divideNode(Node n,ExactInteger remainder,ExactInteger divisor,Map<DivisionKey,Division> cache){DivisionKey key=new DivisionKey(n,remainder);Division known=cache.get(key);if(known!=null)return known;Division result;
        if(n.kind==0&&remainder.sign==0)result=new Division(n,ZERO);
        else if(n.length.compareTo(PAGE_WIDTH)<=0){BigInteger q=BigInteger.ZERO;ExactInteger r=remainder;for(int i=n.length.intValueExact()-1;i>=0;i--){r=r.shiftLeft(1);if(bit(n,of(i)))r=r.add(ONE);if(r.compareTo(divisor)>=0){r=r.subtract(divisor);q=q.setBit(i);}}result=new Division(leaf(n.length,q),r);}
        else {Division hi=divideNode(high(n),remainder,divisor,cache),lo=divideNode(low(n),hi.remainder,divisor,cache);result=new Division(branch(lo.value,hi.value),lo.remainder);}cache.put(key,result);return result;}
    private static final ReferenceQueue<Node> COLLECTED_NODES=new ReferenceQueue<>();
    private static final Map<NodeKey,NodeReference> NODES=new HashMap<>();
    // A single dense width can label thousands of distinct pages. Never hold either
    // end strongly. Only the synchronized interner uses this table.
    private static final Map<ExactInteger, WeakReference<ExactInteger>> WIDTHS = new java.util.WeakHashMap<>();
    private static synchronized Node intern(int kind,ExactInteger length,BigInteger leaf,Node low,Node high) {
        try {
            NodeReference collected;
            while((collected=(NodeReference)COLLECTED_NODES.poll())!=null)NODES.remove(collected.key,collected);
            WeakReference<ExactInteger> width = length.dense == null ? null : WIDTHS.get(length);
            var canonical = width == null ? null : width.get();
            if (canonical != null) {
                length = canonical;
            } else {
                width = new WeakReference<>(length);
                if (length.dense != null) WIDTHS.put(length, width);
            }
            NodeKey key=new NodeKey(kind,length,width,leaf,low,high);
            NodeReference reference=NODES.get(key);Node existing=reference==null?null:reference.get();
            if(existing!=null)return existing;
            Node created=new Node(kind,length,leaf,low,high,key);
            NODES.put(key,created.reference);
            return created;
        } finally {
            // A temporary lookup key is weak too. Keep its arguments alive until the
            // live canonical node has been recovered or constructed and owns them.
            Reference.reachabilityFence(length);Reference.reachabilityFence(low);Reference.reachabilityFence(high);
        }
    }
    private static final class NodeReference extends WeakReference<Node> {
        final NodeKey key;
        NodeReference(Node node,NodeKey key){super(node,COLLECTED_NODES);this.key=key;}
    }
    // Same five-field hash as Objects.hash without an array and two boxed child IDs per lookup.
    private static int pageHash(int kind, ExactInteger length, BigInteger leaf, int low, int high) {
        int h = 31 * (31 + kind) + length.hashCode();
        h = 31 * h + Objects.hashCode(leaf);
        return 31 * (31 * h + low) + high;
    }

    private static final class NodeKey {
        final int kind;final WeakReference<ExactInteger> length;final BigInteger leaf;
        final WeakReference<Node> low,high;final int hash;
        NodeKey(int kind,ExactInteger length,WeakReference<ExactInteger> width,BigInteger leaf,Node low,Node high){
            this.kind=kind;this.length=width;this.leaf=leaf;
            this.low=low==null?null:low.reference;
            this.high=high==null?null:high.reference;
            hash=pageHash(kind,length,leaf,System.identityHashCode(low),System.identityHashCode(high));
        }
        @Override public int hashCode(){return hash;}
        @Override public boolean equals(Object other){
            if(this==other)return true; // Queued removal must still work after referents clear.
            if(!(other instanceof NodeKey key)||kind!=key.kind||hash!=key.hash||!Objects.equals(leaf,key.leaf))return false;
            ExactInteger a=length.get(),b=key.length.get();
            return a!=null&&b!=null&&a.equals(b)&&sameChild(low,key.low)&&sameChild(high,key.high);
        }
        private static boolean sameChild(WeakReference<Node> a,WeakReference<Node> b){
            if(a==null||b==null)return a==b;
            Node child=a.get();return child!=null&&child==b.get();
        }
    }
    private static final class Node {
        final int kind;final ExactInteger length;final BigInteger leaf;final Node low,high;private final int hash;private volatile ExactInteger bits,lowest,zeroBits,lowestZero;private volatile byte[] digest;
        final boolean usesCompactDecimal;
        private volatile long cachedWord;
        final NodeReference reference;
        Node(int kind, ExactInteger length, BigInteger leaf, Node low, Node high, NodeKey key) {
            this.kind = kind;
            this.length = length;
            this.leaf = leaf;
            this.low = low;
            this.high = high;
            hash = pageHash(kind, length, leaf, Objects.hashCode(low), Objects.hashCode(high));
            usesCompactDecimal = length.usesCompactDecimal()
                    || kind == 3 && (low.usesCompactDecimal || high.usesCompactDecimal);
            reference = new NodeReference(this, key);
        }
        int lowWord() {
            long encoded = cachedWord;
            if (encoded == 0) {
                encoded = extract(this, ZERO, Integer.SIZE).longValueExact() + 1;
                cachedWord = encoded;
            }
            return (int)(encoded - 1);
        }
        ExactInteger bits(){if(bits==null)bits=kind==0?ZERO:kind==1?length:kind==2?of(leaf.bitLength()):high.bits().sign==0?low.bits():low.length.add(high.bits());return bits;}
        ExactInteger lowest(){if(lowest==null){if(kind==0)lowest=of(-1);else if(kind==1)lowest=ZERO;else if(kind==2)lowest=of(leaf.getLowestSetBit());else{ExactInteger lower=low.lowest();lowest=lower.sign>=0?lower:low.length.add(high.lowest());}}return lowest;}
        // Occupancy of the complement within this span. A small borrow often
        // leaves a huge all-ones interval even though this node is a branch.
        ExactInteger zeroBits(){if(zeroBits==null)zeroBits=kind==0?length:kind==1?ZERO:kind==2?of(leaf.xor(BigInteger.ONE.shiftLeft(length.intValueExact()).subtract(BigInteger.ONE)).bitLength()):high.zeroBits().sign==0?low.zeroBits():low.length.add(high.zeroBits());return zeroBits;}
        ExactInteger lowestZero(){if(lowestZero==null){if(kind==0)lowestZero=ZERO;else if(kind==1)lowestZero=of(-1);else if(kind==2)lowestZero=of(leaf.xor(BigInteger.ONE.shiftLeft(length.intValueExact()).subtract(BigInteger.ONE)).getLowestSetBit());else{ExactInteger lower=low.lowestZero();lowestZero=lower.sign>=0?lower:low.length.add(high.lowestZero());}}return lowestZero;}
        byte[] canonicalDigest(){
            byte[] value=digest;
            if(value==null){MessageDigest hash=sha256();hash.update((byte)kind);hash.update(length.canonicalDigest());
                if(kind==2)hash.update(leaf.toByteArray());
                else if(kind==3){hash.update(low.canonicalDigest());hash.update(high.canonicalDigest());}
                value=hash.digest();digest=value;
            }
            return value;
        }
        @Override public int hashCode(){return hash;}
        // Every construction passes through intern. Equal live subtrees have one identity;
        // operation memoization never walks a logically enormous repeated digit sequence.
        @Override public boolean equals(Object other){return this==other;}
    }
}
