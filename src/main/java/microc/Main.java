package microc;

import org.antlr.v4.runtime.*;
import java.nio.file.Files;
import java.nio.file.Path;

// punto de entrada del compilador
// etapas - lexer -> parser (arbol) -> chequeo semantico -> optimizacion -> generador llvm
// si no se da salida, usa el mismo nombre del fuente con extension .ll
public class Main {

    // reemplaza el manejo de errores de antlr: lanza una excepcion para detener el compilador
    static class ErroresListener extends BaseErrorListener {
        private final String fase;
        ErroresListener(String fase) { this.fase = fase; }

        @Override
        public void syntaxError(Recognizer<?, ?> r, Object sym, int line,
                                int col, String msg, RecognitionException e) {
            // comentario que nunca se cierra
            if (sym instanceof Token t && t.getType() == MicroCLexer.UNCLOSED_COMMENT) {
                throw new RuntimeException("Error LEXICO [" + t.getLine() + ":"
                        + (t.getCharPositionInLine() + 1) + "] comentario sin cerrar");
            }
            // antlr cuenta la columna desde 0, se suma 1
            throw new RuntimeException(
                    "Error " + fase + " [" + line + ":" + (col + 1) + "] " + msg);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("Uso: Main <archivo.c> [salida.ll]");
            System.exit(1);
        }
        String salida = args.length > 1
                ? args[1]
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

            // optimizacion - calcula lo que ya es constante
            PlegadoConstantes optimizador = new PlegadoConstantes();
            optimizador.visit(tree);

            // generacion de llvm ir
            String ll = new GeneradorLLVM(optimizador.getConstantes()).generar(tree);
            Files.writeString(Path.of(salida), ll);

            System.out.println("Exitoso");
        } catch (RuntimeException ex) {
            System.err.println(ex.getMessage());
            System.exit(1);
        }
    }
}