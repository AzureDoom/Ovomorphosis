package mod.azure.ovomorphosis.client.facehugger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public final class OffsetExpression {

    private final String source;

    private final List<Token> rpn;

    private OffsetExpression(String source, List<Token> rpn) {
        this.source = source;
        this.rpn = rpn;
    }

    public String source() {
        return source;
    }

    public double evaluate(OffsetContext ctx) {
        Deque<Double> stack = new ArrayDeque<>();
        for (Token t : rpn) {
            switch (t.kind) {
                case NUMBER:
                    stack.push(t.number);
                    break;
                case VARIABLE:
                    stack.push(resolve(t.text, ctx));
                    break;
                case OPERATOR: {
                    double b = stack.pop();
                    double a = stack.isEmpty() ? 0.0 : stack.pop();
                    stack.push(applyOp(t.text.charAt(0), a, b));
                    break;
                }
                case UNARY_MINUS: {
                    double v = stack.pop();
                    stack.push(-v);
                    break;
                }
            }
        }
        return stack.isEmpty() ? 0.0 : stack.pop();
    }

    private static double resolve(String name, OffsetContext ctx) {
        switch (name) {
            case "size_x":
                return ctx.sizeX();
            case "size_y":
                return ctx.sizeY();
            case "size_z":
                return ctx.sizeZ();
            case "pivot_x":
                return ctx.pivotX();
            case "pivot_y":
                return ctx.pivotY();
            case "pivot_z":
                return ctx.pivotZ();
            case "parasite_height":
                return ctx.parasiteHeight();
            case "parasite_width":
                return ctx.parasiteWidth();
            default:
                throw new IllegalArgumentException("Unknown variable: " + name);
        }
    }

    private static double applyOp(char op, double a, double b) {
        switch (op) {
            case '+':
                return a + b;
            case '-':
                return a - b;
            case '*':
                return a * b;
            case '/':
                return a / b;
            default:
                throw new IllegalArgumentException("Unknown operator: " + op);
        }
    }

    public static OffsetExpression parse(String expr) {
        List<Token> tokens = tokenize(expr);
        List<Token> output = new ArrayList<>();
        Deque<Token> ops = new ArrayDeque<>();

        Token prev = null;
        for (Token t : tokens) {
            switch (t.kind) {
                case NUMBER:
                case VARIABLE:
                    output.add(t);
                    break;
                case OPERATOR:
                    if (
                        t.text.equals("-") && (prev == null || prev.kind == TokenKind.OPERATOR
                            || prev.kind == TokenKind.LPAREN)
                    ) {
                        ops.push(new Token(TokenKind.UNARY_MINUS, "-", 0));
                    } else {
                        while (
                            !ops.isEmpty()
                                && (ops.peek().kind == TokenKind.OPERATOR || ops.peek().kind == TokenKind.UNARY_MINUS)
                                && precedence(ops.peek()) >= precedence(t)
                        ) {
                            output.add(ops.pop());
                        }
                        ops.push(t);
                    }
                    break;
                case LPAREN:
                    ops.push(t);
                    break;
                case RPAREN:
                    while (!ops.isEmpty() && ops.peek().kind != TokenKind.LPAREN) {
                        output.add(ops.pop());
                    }
                    if (ops.isEmpty()) {
                        throw new IllegalArgumentException("Mismatched parentheses");
                    }
                    ops.pop();
                    break;
                default:
                    throw new IllegalArgumentException("Unexpected token: " + t.text);
            }
            prev = t;
        }
        while (!ops.isEmpty()) {
            Token t = ops.pop();
            if (t.kind == TokenKind.LPAREN) {
                throw new IllegalArgumentException("Mismatched parentheses");
            }
            output.add(t);
        }

        return new OffsetExpression(expr, output);
    }

    private static int precedence(Token t) {
        if (t.kind == TokenKind.UNARY_MINUS)
            return 3;
        switch (t.text) {
            case "+":
            case "-":
                return 1;
            case "*":
            case "/":
                return 2;
            default:
                return 0;
        }
    }

    private static List<Token> tokenize(String expr) {
        List<Token> tokens = new ArrayList<>();
        int i = 0;
        int n = expr.length();
        while (i < n) {
            char c = expr.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (Character.isDigit(c) || c == '.') {
                int start = i;
                while (i < n && (Character.isDigit(expr.charAt(i)) || expr.charAt(i) == '.')) {
                    i++;
                }
                tokens.add(
                    new Token(
                        TokenKind.NUMBER,
                        expr.substring(start, i),
                        Double.parseDouble(expr.substring(start, i))
                    )
                );
            } else if (Character.isLetter(c) || c == '_') {
                int start = i;
                while (i < n && (Character.isLetterOrDigit(expr.charAt(i)) || expr.charAt(i) == '_')) {
                    i++;
                }
                tokens.add(new Token(TokenKind.VARIABLE, expr.substring(start, i), 0));
            } else if (c == '+' || c == '-' || c == '*' || c == '/') {
                tokens.add(new Token(TokenKind.OPERATOR, String.valueOf(c), 0));
                i++;
            } else if (c == '(') {
                tokens.add(new Token(TokenKind.LPAREN, "(", 0));
                i++;
            } else if (c == ')') {
                tokens.add(new Token(TokenKind.RPAREN, ")", 0));
                i++;
            } else {
                throw new IllegalArgumentException("Unexpected character '" + c + "' at index " + i);
            }
        }
        return tokens;
    }

    private enum TokenKind {
        NUMBER,
        VARIABLE,
        OPERATOR,
        LPAREN,
        RPAREN,
        UNARY_MINUS
    }

    private static final class Token {

        private final TokenKind kind;

        private final String text;

        private final double number;

        private Token(TokenKind kind, String text, double number) {
            this.kind = kind;
            this.text = text;
            this.number = number;
        }

        public TokenKind kind() {
            return kind;
        }

        public String text() {
            return text;
        }

        public double number() {
            return number;
        }
    }

    public static final class OffsetContext {

        private final double sizeX;

        private final double sizeY;

        private final double sizeZ;

        private final double pivotX;

        private final double pivotY;

        private final double pivotZ;

        private final double parasiteHeight;

        private final double parasiteWidth;

        public OffsetContext(
            double sizeX,
            double sizeY,
            double sizeZ,
            double pivotX,
            double pivotY,
            double pivotZ,
            double parasiteHeight,
            double parasiteWidth
        ) {
            this.sizeX = sizeX;
            this.sizeY = sizeY;
            this.sizeZ = sizeZ;
            this.pivotX = pivotX;
            this.pivotY = pivotY;
            this.pivotZ = pivotZ;
            this.parasiteHeight = parasiteHeight;
            this.parasiteWidth = parasiteWidth;
        }

        public double sizeX() {
            return sizeX;
        }

        public double sizeY() {
            return sizeY;
        }

        public double sizeZ() {
            return sizeZ;
        }

        public double pivotX() {
            return pivotX;
        }

        public double pivotY() {
            return pivotY;
        }

        public double pivotZ() {
            return pivotZ;
        }

        public double parasiteHeight() {
            return parasiteHeight;
        }

        public double parasiteWidth() {
            return parasiteWidth;
        }
    }
}
