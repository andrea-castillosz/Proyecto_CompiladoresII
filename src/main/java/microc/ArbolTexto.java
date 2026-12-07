package microc;

import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.Token;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.TerminalNode;
import java.util.ArrayList;
import java.util.List;

public class ArbolTexto {

    public static String generar(String codigo) {
        MicroCLexer lexer = new MicroCLexer(CharStreams.fromString(codigo));
        lexer.removeErrorListeners();
        MicroCParser parser = new MicroCParser(new CommonTokenStream(lexer));
        parser.removeErrorListeners();
        ParseTree raiz = parser.translationUnit();

        StringBuilder sb = new StringBuilder();
        dibujar(raiz, "", "", sb);
        return sb.toString();
    }


    private static void dibujar(ParseTree nodo, String conector, String continuacion, StringBuilder sb) {

        while (!(nodo instanceof TerminalNode) && nodo.getChildCount() == 1) {
            nodo = nodo.getChild(0);
        }
        if (nodo instanceof TerminalNode t && t.getSymbol().getType() == Token.EOF) return;

        sb.append(conector).append(etiqueta(nodo)).append('\n');

        List<ParseTree> hijos = new ArrayList<>();
        for (int i = 0; i < nodo.getChildCount(); i++) {
            ParseTree h = nodo.getChild(i);
            if (h instanceof TerminalNode t && t.getSymbol().getType() == Token.EOF) continue;
            hijos.add(h);
        }
        for (int i = 0; i < hijos.size(); i++) {
            boolean ultimo = i == hijos.size() - 1;
            dibujar(hijos.get(i),
                    continuacion + (ultimo ? "└── " : "├── "),
                    continuacion + (ultimo ? "    " : "│   "),
                    sb);
        }
    }


    private static String etiqueta(ParseTree n) {
        if (n instanceof TerminalNode t) return "'" + t.getText() + "'";
        return n.getClass().getSimpleName().replace("Context", "");
    }
}