package microc;

import microc.Paso.Op;
import org.antlr.v4.runtime.tree.ParseTree;
import java.util.*;

public class GeneradorIR extends MicroCBaseVisitor<String> {

    private final List<Paso> codigo = new ArrayList<>();
    private int contTemp = 0;
    private int contLabel = 0;

    private final Deque<String[]> ciclos = new ArrayDeque<>();

    public List<Paso> generar(MicroCParser.TranslationUnitContext ctx) {
        visit(ctx);
        return codigo;
    }

    private String nuevaTemp()     { return "%t" + (++contTemp); }
    private String nuevaEtiqueta() { return "@L" + (++contLabel); }

    private void emitir(Op op, String a1, String a2, String res) {
        codigo.add(new Paso(op, a1, a2, res));
    }

    /** Genera el código de las dos izquierda y derecha, y luego la operación. */
    private String binario(Op op, ParseTree izq, ParseTree der) {
        String a = visit(izq);
        String b = visit(der);
        String t = nuevaTemp();
        emitir(op, a, b, t);
        return t;
    }



    @Override
    public String visitFunctionDefinition(MicroCParser.FunctionDefinitionContext ctx) {
        String nombre = ctx.functionDefHeader().ID().getText();
        emitir(Op.FUNC_BEGIN, null, null, nombre);
        visit(ctx.functionBody());
        emitir(Op.FUNC_END, null, null, nombre);
        return null;
    }


    @Override
    public String visitExprStmt(MicroCParser.ExprStmtContext ctx) {
        visit(ctx.expression());
        return null;
    }

    @Override
    public String visitReturnVoid(MicroCParser.ReturnVoidContext ctx) {
        emitir(Op.RETURN, null, null, null);
        return null;
    }

    @Override
    public String visitReturnValue(MicroCParser.ReturnValueContext ctx) {
        String v = visit(ctx.expression());
        emitir(Op.RETURN, v, null, null);
        return null;
    }

    @Override
    public String visitIfNoElse(MicroCParser.IfNoElseContext ctx) {
        String fin = nuevaEtiqueta();
        String c = visit(ctx.expression());
        emitir(Op.JUMP_FALSE, c, null, fin);
        visit(ctx.statement());
        emitir(Op.LABEL, null, null, fin);
        return null;
    }

    @Override
    public String visitIfElse(MicroCParser.IfElseContext ctx) {
        String sino = nuevaEtiqueta();
        String fin = nuevaEtiqueta();
        String c = visit(ctx.expression());
        emitir(Op.JUMP_FALSE, c, null, sino);
        visit(ctx.statement(0));
        emitir(Op.JUMP, null, null, fin);
        emitir(Op.LABEL, null, null, sino);
        visit(ctx.statement(1));
        emitir(Op.LABEL, null, null, fin);
        return null;
    }

    @Override
    public String visitWhile(MicroCParser.WhileContext ctx) {
        String inicio = nuevaEtiqueta();
        String fin = nuevaEtiqueta();
        emitir(Op.LABEL, null, null, inicio);
        String c = visit(ctx.expression());
        emitir(Op.JUMP_FALSE, c, null, fin);
        ciclos.push(new String[]{inicio, fin});
        visit(ctx.statement());
        ciclos.pop();
        emitir(Op.JUMP, null, null, inicio);
        emitir(Op.LABEL, null, null, fin);
        return null;
    }

    @Override
    public String visitBreak(MicroCParser.BreakContext ctx) {
        emitir(Op.JUMP, null, null, ciclos.peek()[1]);
        return null;
    }

    @Override
    public String visitContinue(MicroCParser.ContinueContext ctx) {
        emitir(Op.JUMP, null, null, ciclos.peek()[0]);
        return null;
    }



    @Override
    public String visitAssign(MicroCParser.AssignContext ctx) {
        String destino = ctx.equalityExpression(0).getText();
        String v = visit(ctx.equalityExpression(1));
        emitir(Op.ASSIGN, v, null, destino);
        return destino;
    }

    @Override
    public String visitEquality(MicroCParser.EqualityContext ctx) {
        Op op = ctx.eqOp().getText().equals("==") ? Op.EQ : Op.NE;
        return binario(op, ctx.relationalExpression(0), ctx.relationalExpression(1));
    }

    @Override
    public String visitRelational(MicroCParser.RelationalContext ctx) {
        Op op = switch (ctx.relOp().getText()) {
            case "<"  -> Op.LT;
            case "<=" -> Op.LE;
            case ">"  -> Op.GT;
            default   -> Op.GE;
        };
        return binario(op, ctx.simpleExpression(0), ctx.simpleExpression(1));
    }

    @Override
    public String visitAddSub(MicroCParser.AddSubContext ctx) {
        Op op = ctx.addOp().getText().equals("+") ? Op.ADD : Op.SUB;
        return binario(op, ctx.simpleExpression(), ctx.term());
    }

    @Override
    public String visitMulDiv(MicroCParser.MulDivContext ctx) {
        Op op = ctx.mulOp().getText().equals("*") ? Op.MUL : Op.DIV;
        return binario(op, ctx.term(), ctx.factor());
    }

    @Override
    public String visitUnaryFactor(MicroCParser.UnaryFactorContext ctx) {
        String a = visit(ctx.factor());
        if (ctx.addOp().getText().equals("+")) return a;
        String t = nuevaTemp();
        emitir(Op.NEG, a, null, t);
        return t;
    }

    // Reglas que solo pasan el valor hacia abajo
    @Override public String visitExprEq(MicroCParser.ExprEqContext ctx)       { return visit(ctx.equalityExpression()); }
    @Override public String visitEqPass(MicroCParser.EqPassContext ctx)       { return visit(ctx.relationalExpression()); }
    @Override public String visitRelPass(MicroCParser.RelPassContext ctx)     { return visit(ctx.simpleExpression()); }
    @Override public String visitSimplePass(MicroCParser.SimplePassContext ctx) { return visit(ctx.term()); }
    @Override public String visitTermPass(MicroCParser.TermPassContext ctx)   { return visit(ctx.factor()); }
    @Override public String visitParenFactor(MicroCParser.ParenFactorContext ctx) { return visit(ctx.expression()); }
    @Override public String visitConstFactor(MicroCParser.ConstFactorContext ctx) { return visit(ctx.constant()); }

    // Operandos: no generan código, solo devuelven su texto
    @Override public String visitNumConst(MicroCParser.NumConstContext ctx)   { return ctx.getText(); }
    @Override public String visitCharConst(MicroCParser.CharConstContext ctx) { return ctx.getText(); }
    @Override public String visitStringConst(MicroCParser.StringConstContext ctx) { return ctx.getText(); }
    @Override public String visitIdFactor(MicroCParser.IdFactorContext ctx)   { return ctx.ID().getText(); }



    @Override
    public String visitCallArgs(MicroCParser.CallArgsContext ctx) {
        List<String> args = new ArrayList<>();
        for (var e : ctx.expressionList().expression()) args.add(visit(e));
        return emitirLlamada(ctx.ID().getText(), args);
    }

    @Override
    public String visitCallNoArgs(MicroCParser.CallNoArgsContext ctx) {
        return emitirLlamada(ctx.ID().getText(), List.of());
    }

    /** Primero se calculan todos los argumentos; luego se emiten los PARAM y el CALL. */
    private String emitirLlamada(String funcion, List<String> args) {
        for (String a : args) emitir(Op.PARAM, a, null, null);
        String t = nuevaTemp();
        emitir(Op.CALL, funcion, String.valueOf(args.size()), t);
        return t;
    }
}