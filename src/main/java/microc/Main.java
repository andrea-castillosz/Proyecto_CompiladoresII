package microc;

import org.antlr.v4.runtime.*;
import java.nio.file.Path;
import java.util.List;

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
            System.err.println("Uso: Main <archivo.c>");
            System.exit(1);
        }
        CharStream input = CharStreams.fromPath(Path.of(args[0]));

        MicroCLexer lexer = new MicroCLexer(input);
        lexer.removeErrorListeners();
        lexer.addErrorListener(new ErroresListener("LEXICO"));

        CommonTokenStream tokens = new CommonTokenStream(lexer);
        MicroCParser parser = new MicroCParser(tokens);
        parser.removeErrorListeners();
        parser.addErrorListener(new ErroresListener("SINTACTICO"));

        try {
            var tree = parser.translationUnit();
            new ChequeoSemantico().visit(tree);
            System.out.println("Chequeo semántico OK");

            List<Paso> codigo = new GeneradorIR().generar(tree);
            for (Paso p : codigo) System.out.println(p);
        } catch (RuntimeException ex) {
            System.err.println(ex.getMessage());
            System.exit(1);
        }
    }
}