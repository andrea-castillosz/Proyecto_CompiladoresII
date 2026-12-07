package microc;

import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.TerminalNode;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class GeneradorLLVM extends MicroCBaseVisitor<String> {


    private static final String T = "i16";


    private final Map<ParseTree, Integer> constantes;

    private final Map<ParseTree, ParseTree> reemplazos;


    private final StringBuilder defsCadenas = new StringBuilder();
    private final StringBuilder globales = new StringBuilder();
    private final StringBuilder funciones = new StringBuilder();

    private final Map<String, String> cadenas = new LinkedHashMap<>();

    private final Map<String, String> retTipo = new HashMap<>();


    private final Set<String> locales = new HashSet<>();
    private boolean enFuncion = false;
    private boolean terminado = false;
    private String retDefecto = "ret void";
    private String tipoRetActual = "void";
    private final Deque<String[]> ciclos = new ArrayDeque<>();

    private int contTemp = 0, contEtiqueta = 0, contCadena = 0;

    public GeneradorLLVM(Map<ParseTree, Integer> constantes, Map<ParseTree, ParseTree> reemplazos) {
        this.constantes = constantes;
        this.reemplazos = reemplazos;
    }


    public String generar(MicroCParser.TranslationUnitContext tree) {
        visit(tree);

        StringBuilder out = new StringBuilder();
        out.append("; Codigo generado por el compilador Micro-C\n\n");
        if (defsCadenas.length() > 0) out.append(defsCadenas).append("\n");
        if (globales.length() > 0) out.append(globales).append("\n");
        out.append("declare i32 @printf(ptr, ...)\n");
        out.append("declare i32 @scanf(ptr, ...)\n\n");
        out.append(funciones);
        return out.toString();
    }



    private void linea(String s) { funciones.append(s).append('\n'); }

    private String temp() { return "%t" + (++contTemp); }

    private String etiquetaNueva() { return "L" + (++contEtiqueta); }


    private void instr(String s) {
        if (terminado) { linea("dead" + (++contEtiqueta) + ":"); terminado = false; }
        linea("  " + s);
    }


    private void terminador(String s) {
        if (terminado) { linea("dead" + (++contEtiqueta) + ":"); }
        linea("  " + s);
        terminado = true;
    }


    private void marcar(String etiqueta) {
        if (!terminado) linea("  br label %" + etiqueta);
        linea(etiqueta + ":");
        terminado = false;
    }

    private String ptr(String nombre) {
        return locales.contains(nombre) ? "%" + nombre + ".addr" : "@" + nombre;
    }

    private String tipoRetorno(String nombre, boolean esVoid) {
        if (esVoid) return "void";
        return nombre.equals("main") ? "i32" : T;
    }

    private String aI32(String v) {
        if (!v.startsWith("%")) return v;
        String t = temp();
        instr(t + " = sext " + T + " " + v + " to i32");
        return t;
    }


    private boolean reemplazado(ParseTree nodo) {
        if (!reemplazos.containsKey(nodo)) return false;
        ParseTree r = reemplazos.get(nodo);
        if (r != null) visit(r);
        return true;
    }


    private String gen(ParseTree t) {
        Integer c = constantes.get(t);
        if (c != null) return String.valueOf(c);
        return visit(t);
    }

    private String comoCondicion(String valor) {
        String c = temp();
        instr(c + " = icmp ne " + T + " " + valor + ", 0");
        return c;
    }

    @Override
    public String visitVariableDeclaration(MicroCParser.VariableDeclarationContext ctx) {
        for (TerminalNode id : ctx.identifierList().ID()) {
            String n = id.getText();
            if (enFuncion) {
                locales.add(n);
                instr("%" + n + ".addr = alloca " + T);
            } else {
                globales.append("@").append(n).append(" = global ").append(T).append(" 0\n");
            }
        }
        return null;
    }

    @Override
    public String visitFunctionDeclaration(MicroCParser.FunctionDeclarationContext ctx) {
        String nombre = ctx.ID().getText();
        boolean esVoid = ctx.returnType().getText().equals("void");
        retTipo.put(nombre, tipoRetorno(nombre, esVoid));
        return null;
    }

    @Override
    public String visitFunctionDefinition(MicroCParser.FunctionDefinitionContext ctx) {
        var h = ctx.functionDefHeader();
        String nombre = h.ID().getText();
        boolean esVoid = h.returnType().getText().equals("void");
        String tr = tipoRetorno(nombre, esVoid);
        retTipo.put(nombre, tr);

        enFuncion = true;
        locales.clear();
        terminado = false;
        tipoRetActual = tr;
        retDefecto = esVoid ? "ret void" : "ret " + tr + " 0";

        List<String> nombres = new ArrayList<>();
        // es null si el parametro es void
        var lista = h.parametersDef().parameterDefList();
        if (lista != null) for (var id : lista.ID()) nombres.add(id.getText());

        StringBuilder firma = new StringBuilder();
        for (int i = 0; i < nombres.size(); i++) {
            if (i > 0) firma.append(", ");
            firma.append(T).append(" %arg.").append(nombres.get(i));
        }

        linea("define " + tr + " @" + nombre + "(" + firma + ") {");
        linea("entry:");
        // espacio que usa scanf para leer un valor (scanf escribe un int de 32 bits)
        instr("%scanf.tmp = alloca i32");
        for (String n : nombres) {
            locales.add(n);
            instr("%" + n + ".addr = alloca " + T);
            instr("store " + T + " %arg." + n + ", ptr %" + n + ".addr");
        }

        visit(ctx.functionBody());

        // si no termino con return, se agrega uno
        if (!terminado) terminador(retDefecto);
        linea("}");
        linea("");

        enFuncion = false;
        return null;
    }


    @Override
    public String visitExprStmt(MicroCParser.ExprStmtContext ctx) {
        gen(ctx.expression());
        return null;
    }

    @Override
    public String visitReturnVoid(MicroCParser.ReturnVoidContext ctx) {
        terminador("ret void");
        return null;
    }

    @Override
    public String visitReturnValue(MicroCParser.ReturnValueContext ctx) {
        String v = gen(ctx.expression());
        if (tipoRetActual.equals("i32")) {
            terminador("ret i32 " + aI32(v));
        } else {
            terminador("ret " + tipoRetActual + " " + v);
        }
        return null;
    }

    @Override
    public String visitIfNoElse(MicroCParser.IfNoElseContext ctx) {
        if (reemplazado(ctx)) return null;
        String c = comoCondicion(gen(ctx.expression()));
        String si = etiquetaNueva(), fin = etiquetaNueva();
        terminador("br i1 " + c + ", label %" + si + ", label %" + fin);
        marcar(si);
        visit(ctx.statement());
        marcar(fin);
        return null;
    }

    @Override
    public String visitIfElse(MicroCParser.IfElseContext ctx) {
        if (reemplazado(ctx)) return null;
        String c = comoCondicion(gen(ctx.expression()));
        String si = etiquetaNueva(), sino = etiquetaNueva(), fin = etiquetaNueva();
        terminador("br i1 " + c + ", label %" + si + ", label %" + sino);
        marcar(si);
        visit(ctx.statement(0));
        if (!terminado) terminador("br label %" + fin);
        marcar(sino);
        visit(ctx.statement(1));
        marcar(fin);
        return null;
    }

    @Override
    public String visitWhile(MicroCParser.WhileContext ctx) {
        if (reemplazado(ctx)) return null;
        String cond = etiquetaNueva(), cuerpo = etiquetaNueva(), fin = etiquetaNueva();
        marcar(cond);
        String c = comoCondicion(gen(ctx.expression()));
        terminador("br i1 " + c + ", label %" + cuerpo + ", label %" + fin);
        marcar(cuerpo);
        ciclos.push(new String[]{cond, fin});
        visit(ctx.statement());
        ciclos.pop();
        if (!terminado) terminador("br label %" + cond);
        marcar(fin);
        return null;
    }

    @Override
    public String visitBreak(MicroCParser.BreakContext ctx) {
        terminador("br label %" + ciclos.peek()[1]);
        return null;
    }

    @Override
    public String visitContinue(MicroCParser.ContinueContext ctx) {
        terminador("br label %" + ciclos.peek()[0]);
        return null;
    }


    @Override
    public String visitAssign(MicroCParser.AssignContext ctx) {
        String v = gen(ctx.equalityExpression(1));
        String destino = ctx.equalityExpression(0).getText();
        instr("store " + T + " " + v + ", ptr " + ptr(destino));
        return v;
    }

    @Override public String visitExprEq(MicroCParser.ExprEqContext ctx)           { return gen(ctx.equalityExpression()); }
    @Override public String visitEqPass(MicroCParser.EqPassContext ctx)           { return gen(ctx.relationalExpression()); }
    @Override public String visitRelPass(MicroCParser.RelPassContext ctx)         { return gen(ctx.simpleExpression()); }
    @Override public String visitSimplePass(MicroCParser.SimplePassContext ctx)   { return gen(ctx.term()); }
    @Override public String visitTermPass(MicroCParser.TermPassContext ctx)       { return gen(ctx.factor()); }
    @Override public String visitParenFactor(MicroCParser.ParenFactorContext ctx) { return gen(ctx.expression()); }
    @Override public String visitConstFactor(MicroCParser.ConstFactorContext ctx) { return gen(ctx.constant()); }

    private String binaria(String op, ParseTree izq, ParseTree der) {
        String a = gen(izq);
        String b = gen(der);
        String t = temp();
        instr(t + " = " + op + " " + T + " " + a + ", " + b);
        return t;
    }

    private String comparacion(String cond, ParseTree izq, ParseTree der) {
        String a = gen(izq);
        String b = gen(der);
        String c = temp();
        instr(c + " = icmp " + cond + " " + T + " " + a + ", " + b);
        String t = temp();
        instr(t + " = zext i1 " + c + " to " + T);
        return t;
    }

    @Override
    public String visitAddSub(MicroCParser.AddSubContext ctx) {
        return binaria(ctx.addOp().getText().equals("+") ? "add" : "sub",
                ctx.simpleExpression(), ctx.term());
    }

    @Override
    public String visitMulDiv(MicroCParser.MulDivContext ctx) {
        return binaria(ctx.mulOp().getText().equals("*") ? "mul" : "sdiv",
                ctx.term(), ctx.factor());
    }

    @Override
    public String visitRelational(MicroCParser.RelationalContext ctx) {
        String cond = switch (ctx.relOp().getText()) {
            case "<"  -> "slt";
            case "<=" -> "sle";
            case ">"  -> "sgt";
            default   -> "sge";
        };
        return comparacion(cond, ctx.simpleExpression(0), ctx.simpleExpression(1));
    }

    @Override
    public String visitEquality(MicroCParser.EqualityContext ctx) {
        return comparacion(ctx.eqOp().getText().equals("==") ? "eq" : "ne",
                ctx.relationalExpression(0), ctx.relationalExpression(1));
    }


    @Override
    public String visitUnaryFactor(MicroCParser.UnaryFactorContext ctx) {
        String v = gen(ctx.factor());
        if (ctx.addOp().getText().equals("+")) return v;
        String t = temp();
        instr(t + " = sub " + T + " 0, " + v);
        return t;
    }


    @Override
    public String visitIdFactor(MicroCParser.IdFactorContext ctx) {
        String t = temp();
        instr(t + " = load " + T + ", ptr " + ptr(ctx.ID().getText()));
        return t;
    }

    @Override
    public String visitNumConst(MicroCParser.NumConstContext ctx) {
        return String.valueOf((short) PlegadoConstantes.valorEntero(ctx.getText()));
    }

    @Override
    public String visitCharConst(MicroCParser.CharConstContext ctx) {
        return String.valueOf(PlegadoConstantes.valorChar(ctx.getText()));
    }


    @Override
    public String visitStringConst(MicroCParser.StringConstContext ctx) {
        return globalDeCadena(ctx.getText());
    }



    @Override
    public String visitCallArgs(MicroCParser.CallArgsContext ctx) {
        return llamada(ctx.ID().getText(), ctx.expressionList().expression());
    }

    @Override
    public String visitCallNoArgs(MicroCParser.CallNoArgsContext ctx) {
        return llamada(ctx.ID().getText(), List.of());
    }

    private String llamada(String f, List<MicroCParser.ExpressionContext> args) {

        if (f.equals("printf")) {
            String fmt = globalDeCadena(args.get(0).getText());
            String t32 = temp();
            if (args.size() == 1) {
                instr(t32 + " = call i32 (ptr, ...) @printf(ptr " + fmt + ")");
            } else {
                String v = aI32(gen(args.get(1)));
                instr(t32 + " = call i32 (ptr, ...) @printf(ptr " + fmt + ", i32 " + v + ")");
            }
            String t = temp();
            instr(t + " = trunc i32 " + t32 + " to " + T);
            return t;
        }

        if (f.equals("scanf")) {
            String fmt = globalDeCadena(args.get(0).getText());
            // se limpia primero para que %c deje el resto en 0
            instr("store i32 0, ptr %scanf.tmp");
            instr("call i32 (ptr, ...) @scanf(ptr " + fmt + ", ptr %scanf.tmp)");
            String t32 = temp();
            instr(t32 + " = load i32, ptr %scanf.tmp");
            String t = temp();
            instr(t + " = trunc i32 " + t32 + " to " + T);
            return t;
        }

        List<String> vals = new ArrayList<>();
        for (var e : args) vals.add(T + " " + gen(e));
        String lista = String.join(", ", vals);

        String tr = retTipo.getOrDefault(f, T);
        if (tr.equals("void")) {
            instr("call void @" + f + "(" + lista + ")");
            return "0";
        }
        String t = temp();
        if (tr.equals("i32")) {
            String t32 = temp();
            instr(t32 + " = call i32 @" + f + "(" + lista + ")");
            instr(t + " = trunc i32 " + t32 + " to " + T);
        } else {
            instr(t + " = call " + T + " @" + f + "(" + lista + ")");
        }
        return t;
    }


    private String globalDeCadena(String literal) {
        String existente = cadenas.get(literal);
        if (existente != null) return existente;

        String nombre = "@.str." + (++contCadena);
        cadenas.put(literal, nombre);

        StringBuilder real = new StringBuilder();
        for (int i = 1; i < literal.length() - 1; i++) {
            char c = literal.charAt(i);
            if (c == '\\') {
                char s = literal.charAt(++i);
                real.append(s == 'n' ? '\n' : s);
            } else {
                real.append(c);
            }
        }

        byte[] bytes = real.toString().getBytes(StandardCharsets.UTF_8);
        StringBuilder cod = new StringBuilder();
        for (byte b : bytes) {
            int v = b & 0xFF;
            if (v >= 32 && v <= 126 && v != '"' && v != '\\') cod.append((char) v);
            else cod.append(String.format("\\%02X", v));
        }
        cod.append("\\00");

        defsCadenas.append(nombre)
                .append(" = private unnamed_addr constant [")
                .append(bytes.length + 1).append(" x i8] c\"").append(cod).append("\"\n");
        return nombre;
    }

    @Override
    public String visitRepeatUntil(MicroCParser.RepeatUntilContext ctx) {
        String cuerpo = etiquetaNueva(), cond = etiquetaNueva(), fin = etiquetaNueva();
        marcar(cuerpo);
        ciclos.push(new String[]{cond, fin});
        visit(ctx.statementList());
        ciclos.pop();
        marcar(cond);
        String c = comoCondicion(gen(ctx.expression()));
        terminador("br i1 " + c + ", label %" + fin + ", label %" + cuerpo);
        marcar(fin);
        return null;
    }
}