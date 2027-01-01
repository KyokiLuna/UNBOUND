package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;

/** Evaluate a modular query before any non-materializable intermediate is built.
 * The same subexpression at a different lifted width is a different request. */
final class ResidueExpression {
    private record Request(String text, BigInteger width) { }
    private final GridResidues grids = new GridResidues();
    private final Map<Request, BigInteger> values = new HashMap<>();

    static boolean needsReduction(String text) {
        return text.contains("TREE(") || text.contains("tower(") || text.contains("graham(")
                || text.contains("factorial(");
    }

    static ExactInteger evaluate(String text, ExactInteger width) {
        var query = new ResidueExpression();
        return ExactInteger.of(query.reduce(text, query.grids.width(width)));
    }

    private BigInteger reduce(String expression, BigInteger width) {
        String s = expression.trim();
        while (s.startsWith("(") && ExactInteger.matchingOuter(s)) s = s.substring(1, s.length()-1).trim();
        if (s.isEmpty()) throw new NumberFormatException("Empty residue expression");
        var key = new Request(s, width);
        var value = values.get(key);
        if (value == null) {
            value = compute(s, width);
            values.put(key, value);
        }
        return value;
    }

    private BigInteger compute(String s, BigInteger m) {
        int op = ExactInteger.lastBinary(s, "+-");
        if (op < 0) op = ExactInteger.lastBinary(s, "*/%");
        if (op >= 0) {
            String left = s.substring(0, op);
            String right = s.substring(op + 1);
            return switch (s.charAt(op)) {
                case '+' -> reduce(left, m).add(reduce(right, m)).mod(m);
                case '-' -> reduce(left, m).subtract(reduce(right, m)).mod(m);
                case '*' -> reduce(left, m).multiply(reduce(right, m)).mod(m);
                case '%' -> reduce(left, grids.width(numerical(right))).mod(m);
                case '/' -> {
                    var divisor = numerical(right);
                    var d = grids.width(divisor.abs());
                    var qr = reduce(left, m.multiply(d)).divideAndRemainder(d);
                    if (qr[1].signum() != 0) throw new ArithmeticException("Division requires an exact whole-block quotient");
                    yield divisor.signum() < 0 ? qr[0].negate().mod(m) : qr[0];
                }
                default -> throw new AssertionError();
            };
        }
        if (s.startsWith("-")) return reduce(s.substring(1), m).negate().mod(m);
        if (s.startsWith("+")) return reduce(s.substring(1), m);
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(') depth++;
            else if (c == ')') depth--;
            else if (depth == 0 && c == '^')
                return grids.power(reduce(s.substring(0, i), m), numerical(s.substring(i + 1)), m);
        }
        int open = s.indexOf('(');
        if (open > 0 && ExactInteger.matchingOuter(s.substring(open))) {
            String args = s.substring(open + 1, s.length() - 1);
            switch (s.substring(0, open)) {
                case "TREE" -> {
                    var n = numerical(args);
                    if (n.signum() <= 0) throw new ArithmeticException("Expected a positive colour count");
                    if (n.equals(ExactInteger.ONE)) return BigInteger.ONE.mod(m);
                    if (n.equals(ExactInteger.TWO)) return BigInteger.valueOf(3).mod(m);
                    return grids.tree(m);
                }
                case "tower" -> {
                    int comma = ExactInteger.lastBinary(args, ",");
                    if (comma < 0) throw new NumberFormatException("Expected tower(base,height)");
                    return grids.tower(numerical(args.substring(0, comma)), numerical(args.substring(comma+1)), m);
                }
                case "graham" -> {
                    if (numerical(args).signum() <= 0) throw new ArithmeticException("Expected a positive Graham index");
                    return grids.graham(m);
                }
                case "factorial" -> { return grids.factorial(numerical(args), m); }
            }
        }
        return numerical(s).mod(m).toBigIntegerExact();
    }

    private static ExactInteger numerical(String argument) {
        var n = ExactInteger.parse(argument);
        if (n.isNamed()) throw new GridResidues.Unsupported("Unresolved numerical argument in residue expression");
        return n;
    }
}
