package microc;

import org.antlr.v4.runtime.*;
import org.antlr.v4.runtime.tree.ParseTree;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.Map;


public class Main {


    static class ErroresListener extends BaseErrorListener {
        private final String fase;
        ErroresListener(String fase) { this.fase = fase; }

        @Override
        public void syntaxError(Recognizer<?, ?> r, Object sym, int line,
                                int col, String msg, RecognitionException e) {

            if (sym instanceof Token t && t.getType() == MicroCLexer.UNCLOSED_COMMENT) {
                throw new RuntimeException("Error LEXICO [" + t.getLine() + ":"
                        + (t.getCharPositionInLine() + 1) + "] comentario sin cerrar");
            }

            throw new RuntimeException(
                    "Error " + fase + " [" + line + ":" + (col + 1) + "] " + msg);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("Uso: Main <archivo.c> [salida.ll] [--sin-plegar]");
            System.exit(1);
        }


        boolean sinPlegar = false;
        String salidaArg = null;
        for (int i = 1; i < args.length; i++) {
            if (args[i].equals("--sin-plegar")) sinPlegar = true;
            else salidaArg = args[i];
        }
        String salida = salidaArg != null
                ? salidaArg
                : args[0].replaceAll("\\.[^.\\\\/]+$", "") + ".ll";

        CharStream input = CharStreams.fromPath(Path.of(args[0]));

        MicroCLexer lexer = new MicroCLexer(input);
        lexer.removeErrorListeners();
        lexer.addErrorListener(new ErroresListener("LEXICO"));

        CommonTokenStream tokens = new CommonTokenStream(lexer);
        MicroCParser parser = new MicroCParser(tokens);
        parser.removeErrorListeners();
        parser.addErrorListener(new ErroresListener("SINTACTICO"));

        try {
            // arbol de parseo
            var tree = parser.translationUnit();

            // analisis semantico
            new ChequeoSemantico().visit(tree);

            // optimizacion de constantes
            Map<ParseTree, Integer> constantes = new IdentityHashMap<>();
            if (!sinPlegar) {
                PlegadoConstantes optimizador = new PlegadoConstantes();
                optimizador.visit(tree);
                constantes = optimizador.getConstantes();
            }

            // generacion de llvm ir
            String ll = new GeneradorLLVM(constantes, new IdentityHashMap<>()).generar(tree);
            Files.writeString(Path.of(salida), ll);

            System.out.println("Exitoso");
        } catch (RuntimeException ex) {
            System.err.println(ex.getMessage());
            System.exit(1);
        }
    }
}