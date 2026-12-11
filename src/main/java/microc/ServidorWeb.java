package microc;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class ServidorWeb {

    private static final int PUERTO = 8081;

    private static final String CLANG = "C:\\Program Files\\LLVM\\bin\\clang.exe";

    private record Resultado(String texto, int codigo) {}

    public static void main(String[] args) throws IOException {
        HttpServer servidor = HttpServer.create(new InetSocketAddress("localhost", PUERTO), 0);

        servidor.createContext("/", ex -> {
            byte[] pagina = Files.readAllBytes(Path.of("web", "index.html"));
            ex.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
            responder(ex, 200, pagina);
        });

        servidor.createContext("/ejecutar", ex -> {
            try {
                String cuerpo = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Map<String, String> campos = formulario(cuerpo);
                String[] r = correr(campos.getOrDefault("codigo", ""),
                        campos.getOrDefault("stdin", ""),
                        "1".equals(campos.get("plegar")),
                        campos.getOrDefault("nombre", "programa.c"));
                String json = "{\"output\":" + json(r[0])
                        + ",\"llvm\":" + json(r[1])
                        + ",\"ast\":" + json(r[2]) + "}";
                ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
                responder(ex, 200, json.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                String json = "{\"output\":" + json("Error del servidor: " + e)
                        + ",\"llvm\":\"\",\"ast\":\"\"}";
                ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
                responder(ex, 500, json.getBytes(StandardCharsets.UTF_8));
            }
        });

        servidor.start();
        System.out.println("Abre http://localhost:" + PUERTO + " en el navegador");
    }


    private static String[] correr(String codigo, String stdin, boolean plegarCte, String nombre) throws Exception {
        String ast = ArbolTexto.generar(codigo);

        Path dir = Files.createTempDirectory("microc");
        Path fuente = dir.resolve("programa.c");
        Files.writeString(fuente, codigo, StandardCharsets.UTF_8);

        // 1. compilador: genera programa.ll o imprime los errores
        List<String> cmd = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"),
                "microc.Main", fuente.toString()));
        if (!plegarCte) cmd.add("--sin-plegar");
        Resultado comp = proceso(cmd, null);

        Path ll = dir.resolve("programa.ll");
        if (!Files.exists(ll)) {
            return new String[]{comp.texto(), "", ast};
        }
        String llTexto = Files.readString(ll, StandardCharsets.UTF_8);


        Path carpetaPruebas = Path.of("pruebas");
        Files.createDirectories(carpetaPruebas);
        String base = nombreSeguro(nombre);
        Files.writeString(carpetaPruebas.resolve(base + ".c"), codigo, StandardCharsets.UTF_8);
        Files.copy(ll, carpetaPruebas.resolve(base + ".ll"), StandardCopyOption.REPLACE_EXISTING);

        //clang: convierte el .ll en ejecutable
        Path exe = dir.resolve("programa.exe");
        Resultado enlace = proceso(List.of(CLANG, ll.toString(), "-o", exe.toString(),
                "-Xlinker", "/defaultlib:legacy_stdio_definitions.lib"), null);
        if (enlace.codigo() != 0) {
            return new String[]{"Error al generar el ejecutable:\n" + enlace.texto(), llTexto, ast};
        }


        Resultado corrida = proceso(List.of(exe.toString()), stdin);
        return new String[]{corrida.texto() + "Código de salida: " + corrida.codigo() + "\n", llTexto, ast};
    }


    private static String nombreSeguro(String nombre) {
        String base = nombre.replaceAll("\\.c$", "").replaceAll("[^A-Za-z0-9_-]", "_");
        return base.isBlank() ? "programa" : base;
    }

    private static Resultado proceso(List<String> cmd, String stdin) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        try (Writer w = new OutputStreamWriter(p.getOutputStream(), StandardCharsets.UTF_8)) {
            if (stdin != null) w.write(stdin);
        }
        String texto = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new Resultado(texto, p.waitFor());
    }


    private static Map<String, String> formulario(String cuerpo) {
        Map<String, String> m = new HashMap<>();
        for (String par : cuerpo.split("&")) {
            int i = par.indexOf('=');
            if (i < 0) continue;
            m.put(URLDecoder.decode(par.substring(0, i), StandardCharsets.UTF_8),
                    URLDecoder.decode(par.substring(i + 1), StandardCharsets.UTF_8));
        }
        return m;
    }


    private static String json(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"'  -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
                }
            }
        }
        return b.append('"').toString();
    }

    private static void responder(HttpExchange ex, int codigo, byte[] cuerpo) throws IOException {
        ex.sendResponseHeaders(codigo, cuerpo.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(cuerpo);
        }
    }
}