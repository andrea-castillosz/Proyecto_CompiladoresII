package microc;

import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.TerminalNode;
import java.nio.charset.StandardCharsets;
import java.util.*;

// genera el archivo .ll (llvm ir) recorriendo el arbol
// cada expresion devuelve donde quedo su valor, un numero ("8") o un temporal ("%t3")
// todas las variables (int y char) se guardan como i32
// las variables viven en memoria: alloca para crearlas, load para leerlas, store para escribirlas
// requiere llvm 15 o mas nuevo (usa "ptr")
public class GeneradorLLVM extends MicroCBaseVisitor<String> {

    // nodos que la optimizacion ya sabe cuanto valen
    private final Map<ParseTree, Integer> constantes;

    // partes del archivo, se unen al final
    private final StringBuilder defsCadenas = new StringBuilder();
    private final StringBuilder globales = new StringBuilder();
    private final StringBuilder funciones = new StringBuilder();

    private final Map<String, String> cadenas = new LinkedHashMap<>();
    private final Map<String, Boolean> retornaVoid = new HashMap<>();

    // variables y parametros de la funcion actual
    private final Set<String> locales = new HashSet<>();
    private boolean enFuncion = false;
    // true si el bloque actual ya termino con br o ret
    private boolean terminado = false;
    // ret que se agrega si la funcion no termina con return
    private String retDefecto = "ret i32 0";
    // pila de ciclos: {etiqueta de continue, etiqueta de break}
    private final Deque<String[]> ciclos = new ArrayDeque<>();

    private int contTemp = 0, contEtiqueta = 0, contCadena = 0;

    public GeneradorLLVM(Map<ParseTree, Integer> constantes) {
        this.constantes = constantes;
    }

    // recorre el arbol y devuelve el contenido del .ll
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

    // utilidades

    private void linea(String s) { funciones.append(s).append('\n'); }

    private String temp() { return "%t" + (++contTemp); }

    private String etiquetaNueva() { return "L" + (++contEtiqueta); }

    // escribe una instruccion
    // si el bloque ya habia terminado (codigo despues de un return) abre un bloque nuevo
    private void instr(String s) {
        if (terminado) { linea("dead" + (++contEtiqueta) + ":"); terminado = false; }
        linea("  " + s);
    }

    // escribe una instruccion que cierra el bloque (br o ret)
    private void terminador(String s) {
        if (terminado) { linea("dead" + (++contEtiqueta) + ":"); }
        linea("  " + s);
        terminado = true;
    }

    // empieza un bloque nuevo
    // si el anterior seguia abierto, lo cierra con un salto a esta etiqueta
    private void marcar(String etiqueta) {
        if (!terminado) linea("  br label %" + etiqueta);
        linea(etiqueta + ":");
        terminado = false;
    }

    // puntero a una variable, local o global
    private String ptr(String nombre) {
        return locales.contains(nombre) ? "%" + nombre + ".addr" : "@" + nombre;
    }

    // visita una expresion
    // si la optimizacion ya sabe su valor, devuelve el numero directo
    private String gen(ParseTree t) {
        Integer c = constantes.get(t);
        if (c != null) return String.valueOf(c);
        return visit(t);
    }

    // convierte un valor (0 o no 0) en i1 para usarlo en br
    private String comoCondicion(String valor) {
        String c = temp();
        instr(c + " = icmp ne i32 " + valor + ", 0");
        return c;
    }

    // declaraciones y funciones

    // int a, b;  ->  global: @a = global i32 0   local: alloca
    @Override
    public String visitVariableDeclaration(MicroCParser.VariableDeclarationContext ctx) {
        for (TerminalNode id : ctx.identifierList().ID()) {
            String n = id.getText();
            if (enFuncion) {
                locales.add(n);
                instr("%" + n + ".addr = alloca i32");
            } else {
                globales.append("@").append(n).append(" = global i32 0\n");
            }
        }
        return null;
    }

    // un prototipo no genera codigo, solo se anota si es void
    @Override
    public String visitFunctionDeclaration(MicroCParser.FunctionDeclarationContext ctx) {
        retornaVoid.put(ctx.ID().getText(), ctx.returnType().getText().equals("void"));
        return null;
    }

    // define i32 @nombre(i32 %arg.a) { ... }
    // los parametros llegan como %arg.a y se copian a memoria para usarlos como variables
    @Override
    public String visitFunctionDefinition(MicroCParser.FunctionDefinitionContext ctx) {
        var h = ctx.functionDefHeader();
        String nombre = h.ID().getText();
        boolean esVoid = h.returnType().getText().equals("void");
        retornaVoid.put(nombre, esVoid);

        enFuncion = true;
        locales.clear();
        terminado = false;
        retDefecto = esVoid ? "ret void" : "ret i32 0";

        List<String> nombres = new ArrayList<>();
        // es null si el parametro es void
        var lista = h.parametersDef().parameterDefList();
        if (lista != null) for (var id : lista.ID()) nombres.add(id.getText());

        StringBuilder firma = new StringBuilder();
        for (int i = 0; i < nombres.size(); i++) {
            if (i > 0) firma.append(", ");
            firma.append("i32 %arg.").append(nombres.get(i));
        }

        linea("define " + (esVoid ? "void" : "i32") + " @" + nombre + "(" + firma + ") {");
        linea("entry:");
        // espacio que usa scanf para leer un valor
        instr("%scanf.tmp = alloca i32");
        for (String n : nombres) {
            locales.add(n);
            instr("%" + n + ".addr = alloca i32");
            instr("store i32 %arg." + n + ", ptr %" + n + ".addr");
        }

        visit(ctx.functionBody());

        // si no termino con return, se agrega uno
        if (!terminado) terminador(retDefecto);
        linea("}");
        linea("");

        enFuncion = false;
        return null;
    }

    // statements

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
        terminador("ret i32 " + v);
        return null;
    }

    // if sin else
    @Override
    public String visitIfNoElse(MicroCParser.IfNoElseContext ctx) {
        String c = comoCondicion(gen(ctx.expression()));
        String si = etiquetaNueva(), fin = etiquetaNueva();
        terminador("br i1 " + c + ", label %" + si + ", label %" + fin);
        marcar(si);
        visit(ctx.statement());
        marcar(fin);
        return null;
    }

    // if con else
    @Override
    public String visitIfElse(MicroCParser.IfElseContext ctx) {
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

    // while: condicion, cuerpo y salto de vuelta a la condicion
    // continue salta a la condicion y break salta al fin
    @Override
    public String visitWhile(MicroCParser.WhileContext ctx) {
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

    // expresiones

    // x = v;  ->  store
    @Override
    public String visitAssign(MicroCParser.AssignContext ctx) {
        String v = gen(ctx.equalityExpression(1));
        String destino = ctx.equalityExpression(0).getText();
        instr("store i32 " + v + ", ptr " + ptr(destino));
        return v;
    }

    // reglas que solo pasan el valor hacia arriba
    @Override public String visitExprEq(MicroCParser.ExprEqContext ctx)           { return gen(ctx.equalityExpression()); }
    @Override public String visitEqPass(MicroCParser.EqPassContext ctx)           { return gen(ctx.relationalExpression()); }
    @Override public String visitRelPass(MicroCParser.RelPassContext ctx)         { return gen(ctx.simpleExpression()); }
    @Override public String visitSimplePass(MicroCParser.SimplePassContext ctx)   { return gen(ctx.term()); }
    @Override public String visitTermPass(MicroCParser.TermPassContext ctx)       { return gen(ctx.factor()); }
    @Override public String visitParenFactor(MicroCParser.ParenFactorContext ctx) { return gen(ctx.expression()); }
    @Override public String visitConstFactor(MicroCParser.ConstFactorContext ctx) { return gen(ctx.constant()); }

    // operacion aritmetica: add, sub, mul o sdiv
    private String binaria(String op, ParseTree izq, ParseTree der) {
        String a = gen(izq);
        String b = gen(der);
        String t = temp();
        instr(t + " = " + op + " i32 " + a + ", " + b);
        return t;
    }

    // comparacion: icmp da un i1 y zext lo vuelve i32 (0 o 1)
    private String comparacion(String cond, ParseTree izq, ParseTree der) {
        String a = gen(izq);
        String b = gen(der);
        String c = temp();
        instr(c + " = icmp " + cond + " i32 " + a + ", " + b);
        String t = temp();
        instr(t + " = zext i1 " + c + " to i32");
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

    // -x es 0 - x, +x no hace nada
    @Override
    public String visitUnaryFactor(MicroCParser.UnaryFactorContext ctx) {
        String v = gen(ctx.factor());
        if (ctx.addOp().getText().equals("+")) return v;
        String t = temp();
        instr(t + " = sub i32 0, " + v);
        return t;
    }

    // usar una variable: leerla de memoria
    @Override
    public String visitIdFactor(MicroCParser.IdFactorContext ctx) {
        String t = temp();
        instr(t + " = load i32, ptr " + ptr(ctx.ID().getText()));
        return t;
    }

    // constantes que la optimizacion no pliego
    @Override
    public String visitNumConst(MicroCParser.NumConstContext ctx) {
        return String.valueOf(PlegadoConstantes.valorEntero(ctx.getText()));
    }

    @Override
    public String visitCharConst(MicroCParser.CharConstContext ctx) {
        return String.valueOf(PlegadoConstantes.valorChar(ctx.getText()));
    }

    // un string se vuelve una constante global, el valor es su direccion
    @Override
    public String visitStringConst(MicroCParser.StringConstContext ctx) {
        return globalDeCadena(ctx.getText());
    }

    // llamadas, incluye printf y scanf

    @Override
    public String visitCallArgs(MicroCParser.CallArgsContext ctx) {
        return llamada(ctx.ID().getText(), ctx.expressionList().expression());
    }

    @Override
    public String visitCallNoArgs(MicroCParser.CallNoArgsContext ctx) {
        return llamada(ctx.ID().getText(), List.of());
    }

    private String llamada(String f, List<MicroCParser.ExpressionContext> args) {
        // printf("formato") o printf("formato", valor)
        if (f.equals("printf")) {
            String fmt = globalDeCadena(args.get(0).getText());
            String t = temp();
            if (args.size() == 1) {
                instr(t + " = call i32 (ptr, ...) @printf(ptr " + fmt + ")");
            } else {
                String v = gen(args.get(1));
                instr(t + " = call i32 (ptr, ...) @printf(ptr " + fmt + ", i32 " + v + ")");
            }
            return t;
        }

        // scanf: lee en un espacio temporal y devuelve el valor
        if (f.equals("scanf")) {
            String fmt = globalDeCadena(args.get(0).getText());
            // se limpia primero para que %c deje el resto en 0
            instr("store i32 0, ptr %scanf.tmp");
            instr("call i32 (ptr, ...) @scanf(ptr " + fmt + ", ptr %scanf.tmp)");
            String t = temp();
            instr(t + " = load i32, ptr %scanf.tmp");
            return t;
        }

        // funcion del programa: primero se calculan los argumentos
        List<String> vals = new ArrayList<>();
        for (var e : args) vals.add("i32 " + gen(e));
        String lista = String.join(", ", vals);

        if (retornaVoid.getOrDefault(f, false)) {
            instr("call void @" + f + "(" + lista + ")");
            // una llamada void no tiene valor
            return "0";
        }
        String t = temp();
        instr(t + " = call i32 @" + f + "(" + lista + ")");
        return t;
    }

    // strings

    // crea (una vez por texto) la constante global del string
    // @.str.1 = private unnamed_addr constant [N x i8] c"...\00"
    // un string termina en \00 (el caracter nulo)
    private String globalDeCadena(String literal) {
        String existente = cadenas.get(literal);
        if (existente != null) return existente;

        String nombre = "@.str." + (++contCadena);
        cadenas.put(literal, nombre);

        // quitar las comillas y resolver los escapes \n \" \\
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

        // lo imprimible va tal cual, el resto como \XX en hexadecimal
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
}