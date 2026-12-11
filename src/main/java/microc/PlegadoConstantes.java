package microc;

import org.antlr.v4.runtime.tree.ParseTree;
import java.util.IdentityHashMap;
import java.util.Map;


public class PlegadoConstantes extends MicroCBaseVisitor<Integer> {


    private final Map<ParseTree, Integer> constantes = new IdentityHashMap<>();
    private int plegadas = 0;

    public Map<ParseTree, Integer> getConstantes() { return constantes; }

    public int getPlegadas() { return plegadas; }


    private Integer marcar(ParseTree nodo, Integer valor) {
        if (valor != null) constantes.put(nodo, valor);
        return valor;
    }

    private static int w(int v) { return (short) v; }

    public static int valorEntero(String txt) {
        if (txt.startsWith("0x") || txt.startsWith("0X")) {
            return Integer.parseInt(txt.substring(2), 16);
        }
        return Integer.parseInt(txt);
    }


    public static int valorChar(String txt) {
        if (txt.charAt(1) == '\\') {
            char c = txt.charAt(2);
            return switch (c) {
                case 'n' -> 10;
                case 't' -> 9;
                case '0' -> 0;
                default -> c;
            };
        }
        return txt.charAt(1);
    }



    @Override
    public Integer visitNumConst(MicroCParser.NumConstContext ctx) {
        return marcar(ctx, w(valorEntero(ctx.getText())));
    }

    @Override
    public Integer visitCharConst(MicroCParser.CharConstContext ctx) {
        return marcar(ctx, valorChar(ctx.getText()));
    }

    @Override
    public Integer visitStringConst(MicroCParser.StringConstContext ctx) { return null; }


    @Override
    public Integer visitIdFactor(MicroCParser.IdFactorContext ctx) { return null; }


    @Override
    public Integer visitConstFactor(MicroCParser.ConstFactorContext ctx) {
        return marcar(ctx, visit(ctx.constant()));
    }

    @Override
    public Integer visitParenFactor(MicroCParser.ParenFactorContext ctx) {
        return marcar(ctx, visit(ctx.expression()));
    }

    @Override
    public Integer visitTermPass(MicroCParser.TermPassContext ctx) {
        return marcar(ctx, visit(ctx.factor()));
    }

    @Override
    public Integer visitSimplePass(MicroCParser.SimplePassContext ctx) {
        return marcar(ctx, visit(ctx.term()));
    }

    @Override
    public Integer visitRelPass(MicroCParser.RelPassContext ctx) {
        return marcar(ctx, visit(ctx.simpleExpression()));
    }

    @Override
    public Integer visitEqPass(MicroCParser.EqPassContext ctx) {
        return marcar(ctx, visit(ctx.relationalExpression()));
    }

    @Override
    public Integer visitExprEq(MicroCParser.ExprEqContext ctx) {
        return marcar(ctx, visit(ctx.equalityExpression()));
    }


    @Override
    public Integer visitUnaryFactor(MicroCParser.UnaryFactorContext ctx) {
        Integer v = visit(ctx.factor());
        if (v == null) return null;
        plegadas++;
        return marcar(ctx, w(ctx.addOp().getText().equals("-") ? -v : v));
    }

    @Override
    public Integer visitAddSub(MicroCParser.AddSubContext ctx) {
        Integer a = visit(ctx.simpleExpression());
        Integer b = visit(ctx.term());
        if (a == null || b == null) return null;
        plegadas++;
        return marcar(ctx, w(ctx.addOp().getText().equals("+") ? a + b : a - b));
    }

    @Override
    public Integer visitMulDiv(MicroCParser.MulDivContext ctx) {
        Integer a = visit(ctx.term());
        Integer b = visit(ctx.factor());
        if (a == null || b == null) return null;
        if (ctx.mulOp().getText().equals("/")) {
            // division entre cero no se pliega, que falle al correr
            if (b == 0) return null;
            plegadas++;
            return marcar(ctx, w(a / b));
        }
        plegadas++;
        return marcar(ctx, w(a * b));
    }

    @Override
    public Integer visitRelational(MicroCParser.RelationalContext ctx) {
        Integer a = visit(ctx.simpleExpression(0));
        Integer b = visit(ctx.simpleExpression(1));
        if (a == null || b == null) return null;
        boolean r = switch (ctx.relOp().getText()) {
            case "<"  -> a < b;
            case "<=" -> a <= b;
            case ">"  -> a > b;
            default   -> a >= b;
        };
        plegadas++;
        return marcar(ctx, r ? 1 : 0);
    }

    @Override
    public Integer visitEquality(MicroCParser.EqualityContext ctx) {
        Integer a = visit(ctx.relationalExpression(0));
        Integer b = visit(ctx.relationalExpression(1));
        if (a == null || b == null) return null;
        boolean r = ctx.eqOp().getText().equals("==") ? a.equals(b) : !a.equals(b);
        plegadas++;
        return marcar(ctx, r ? 1 : 0);
    }


    @Override
    public Integer visitAssign(MicroCParser.AssignContext ctx) {
        visit(ctx.equalityExpression(0));
        visit(ctx.equalityExpression(1));
        return null;
    }

    @Override
    public Integer visitCallArgs(MicroCParser.CallArgsContext ctx) {
        for (var e : ctx.expressionList().expression()) visit(e);
        return null;
    }

    @Override
    public Integer visitCallNoArgs(MicroCParser.CallNoArgsContext ctx) { return null; }
}